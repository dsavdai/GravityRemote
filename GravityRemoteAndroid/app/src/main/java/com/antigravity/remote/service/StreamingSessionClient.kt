package com.antigravity.remote.service

import com.antigravity.remote.model.StreamEventPayload
import com.antigravity.remote.model.UploadedAttachmentRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

@Serializable
private data class StreamRequestBody(
    val prompt: String,
    val model: String,
    val permissionPreset: String,
    val clientMessageId: String,
    val resumeOnly: Boolean,
    val attachments: List<UploadedAttachmentRef> = emptyList()
)

data class SSEFrame(
    val id: String? = null,
    val event: String? = null,
    val data: String
)

/**
 * 逐字节 UTF-8 安全的 SSE 帧解析器，确保多字节中文跨分片读取不被拆坏，
 * 完整支持 \r\n / \n 行结束与多行 data: 拼接。
 */
class SSEFrameParser {
    private val lineBuffer = ByteArrayOutputStream(256)
    private var currentEvent: String? = null
    private var currentId: String? = null
    private val dataLines = mutableListOf<String>()

    fun append(byte: Int): SSEFrame? {
        if (byte == 0x0A) { // \n
            val raw = lineBuffer.toByteArray()
            val len = if (raw.isNotEmpty() && raw[raw.size - 1] == 0x0D.toByte()) raw.size - 1 else raw.size
            val line = String(raw, 0, len, Charsets.UTF_8)
            lineBuffer.reset()
            return processLine(line)
        } else {
            lineBuffer.write(byte)
            return null
        }
    }

    fun flush(): SSEFrame? {
        if (lineBuffer.size() > 0) {
            val raw = lineBuffer.toByteArray()
            val line = String(raw, Charsets.UTF_8)
            lineBuffer.reset()
            val frame = processLine(line)
            if (frame != null) return frame
        }
        return finalizeFrame()
    }

    private fun processLine(line: String): SSEFrame? {
        if (line.isEmpty()) return finalizeFrame()
        if (line.startsWith(":")) return null

        val colonIdx = line.indexOf(':')
        val field: String
        val value: String
        if (colonIdx >= 0) {
            field = line.substring(0, colonIdx)
            val rest = line.substring(colonIdx + 1)
            value = if (rest.startsWith(" ")) rest.substring(1) else rest
        } else {
            field = line
            value = ""
        }

        when (field) {
            "event" -> currentEvent = value
            "id" -> currentId = value
            "data" -> dataLines.add(value)
        }
        return null
    }

    private fun finalizeFrame(): SSEFrame? {
        if (dataLines.isEmpty() && currentEvent == null) {
            currentEvent = null
            currentId = null
            return null
        }
        val frame = SSEFrame(
            id = currentId,
            event = currentEvent,
            data = dataLines.joinToString("\n")
        )
        currentEvent = null
        currentId = null
        dataLines.clear()
        return frame
    }
}

class StreamingSessionClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun streamMessage(
        baseURL: String,
        token: String?,
        conversationId: String,
        prompt: String,
        model: String,
        permissionPreset: String,
        clientMessageId: String? = null,
        initialLastEventId: String? = null,
        resumeOnly: Boolean = false,
        attachments: List<UploadedAttachmentRef> = emptyList()
    ): Flow<StreamEventPayload> = flow {
        val endpoint = ConversationServiceClient.joinUrl(
            baseURL,
            "api/v1/conversations/$conversationId/stream"
        ) ?: throw AntigravityApiException.InvalidEndpoint()

        val effectiveClientMessageId = clientMessageId ?: UUID.randomUUID().toString()
        var lastEventId = initialLastEventId
        var highestSeq = -1
        var activeRunId: String? = null
        var attempt = 0
        val maxRetries = 2
        var didEstablishConnection = false

        while (currentCoroutineContext().isActive) {
            val isResume = resumeOnly || didEstablishConnection || initialLastEventId != null
            val bodyJson = json.encodeToString(
                StreamRequestBody(
                    prompt = prompt,
                    model = model,
                    permissionPreset = permissionPreset,
                    clientMessageId = effectiveClientMessageId,
                    resumeOnly = isResume,
                    attachments = if (isResume) emptyList() else attachments
                )
            )

            val reqBuilder = Request.Builder()
                .url(endpoint)
                .post(bodyJson.toRequestBody(jsonMediaType))
                .header("Accept", "text/event-stream")
                .header("Cache-Control", "no-cache")
            ConversationServiceClient.applyAuthHeaders(reqBuilder, token)
            val safeLastEventId = ConversationServiceClient.sanitizeHeaderValue(lastEventId)
            if (safeLastEventId.isNotEmpty()) {
                reqBuilder.header("Last-Event-ID", safeLastEventId)
            }

            val call = client.newCall(reqBuilder.build())
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
                call.cancel()
            }

            try {
                val response = call.execute()
                val streamOutcome = response.use { resp ->
                    if (!resp.isSuccessful) {
                        val errStr = try {
                            resp.body?.string()?.take(512).orEmpty()
                        } catch (_: Exception) {
                            ""
                        }
                        throw AntigravityApiException.HttpStatus(resp.code, errStr)
                    }

                    if (!didEstablishConnection) {
                        didEstablishConnection = true
                        emit(StreamEventPayload(type = "stream_connected"))
                    }

                    val bodyStream = resp.body?.byteStream()
                        ?: throw AntigravityApiException.NetworkFailure("流式响应体为空")

                    val parser = SSEFrameParser()
                    var receivedDone = false
                    var stopReading = false
                    val buf = ByteArray(1024)

                    while (currentCoroutineContext().isActive && !stopReading) {
                        val readCount = bodyStream.read(buf)
                        if (readCount == -1) break
                        for (idx in 0 until readCount) {
                            val b = buf[idx].toInt() and 0xFF
                            val frame = parser.append(b) ?: continue
                            if (!frame.id.isNullOrEmpty()) {
                                lastEventId = frame.id
                            }
                            if (frame.event == "ping" || frame.data.isEmpty()) continue
                            if (frame.data == "[DONE]") {
                                receivedDone = true
                                stopReading = true
                                break
                            }
                            val payload = try {
                                json.decodeFromString<StreamEventPayload>(frame.data)
                            } catch (_: Exception) {
                                null
                            } ?: continue

                            val rid = payload.runId?.takeIf { it.isNotBlank() }
                            if (rid != null) {
                                if (activeRunId != null && activeRunId != rid) {
                                    highestSeq = -1
                                }
                                activeRunId = rid
                            }
                            val seq = payload.seq
                            if (seq != null) {
                                if (seq <= highestSeq) continue
                                highestSeq = seq
                            }
                            attempt = 0
                            emit(payload)
                            if (payload.type == "done") {
                                receivedDone = true
                                stopReading = true
                                break
                            }
                        }
                    }

                    if (!receivedDone && currentCoroutineContext().isActive) {
                        val trailing = parser.flush()
                        if (trailing != null) {
                            if (!trailing.id.isNullOrEmpty()) {
                                lastEventId = trailing.id
                            }
                            if (trailing.data == "[DONE]") {
                                receivedDone = true
                            } else if (trailing.event != "ping" && trailing.data.isNotEmpty()) {
                                val payload = try {
                                    json.decodeFromString<StreamEventPayload>(trailing.data)
                                } catch (_: Exception) {
                                    null
                                }
                                if (payload != null) {
                                    val seq = payload.seq
                                    if (seq == null || seq > highestSeq) {
                                        if (seq != null) highestSeq = seq
                                        emit(payload)
                                    }
                                    if (payload.type == "done") {
                                        receivedDone = true
                                    }
                                }
                            }
                        }
                    }

                    receivedDone
                }

                if (streamOutcome || !currentCoroutineContext().isActive) {
                    return@flow
                }
                if (attempt < maxRetries) {
                    attempt += 1
                    delay(500L * attempt)
                    continue
                }
                throw AntigravityApiException.NetworkFailure("流式连接提前中断，请刷新查看最新结果")
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("流式连接已取消", e)
                }
                if (e is AntigravityApiException.HttpStatus && e.code in 400..499) {
                    throw e
                }
                if (didEstablishConnection || resumeOnly) {
                    if (attempt < maxRetries) {
                        attempt += 1
                        delay(600L * attempt)
                        continue
                    }
                    throw e
                } else {
                    if (attempt < 1) {
                        attempt += 1
                        delay(1500L)
                        continue
                    }
                    throw e
                }
            } finally {
                cancelHandle?.dispose()
            }
        }
    }.flowOn(Dispatchers.IO)
}
