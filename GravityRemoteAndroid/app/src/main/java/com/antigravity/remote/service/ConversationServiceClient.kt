package com.antigravity.remote.service

import android.util.Base64
import com.antigravity.remote.model.QuestionSubmission
import com.antigravity.remote.model.QuestionReceipt
import com.antigravity.remote.model.ApprovalDecision
import com.antigravity.remote.model.BridgeHealthResponse
import com.antigravity.remote.model.BridgeHistoryResponse
import com.antigravity.remote.model.ConversationAnnotations
import com.antigravity.remote.model.ConversationTelemetry
import com.antigravity.remote.model.CreateConversationRequest
import com.antigravity.remote.model.CreateConversationResponse
import com.antigravity.remote.model.CreateProjectRequest
import com.antigravity.remote.model.DeleteConversationRequest
import com.antigravity.remote.model.DeleteProjectResponse
import com.antigravity.remote.model.DiffDocumentResponse
import com.antigravity.remote.model.FilePreviewResponse
import com.antigravity.remote.model.FsBrowseResponse
import com.antigravity.remote.model.GetConversationRequest
import com.antigravity.remote.model.ListConversationsRequest
import com.antigravity.remote.model.ListConversationsResponse
import com.antigravity.remote.model.MkdirRequest
import com.antigravity.remote.model.MkdirResponse
import com.antigravity.remote.model.ProjectSummary
import com.antigravity.remote.model.ProjectsResponse
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.model.RemoteModelCatalog
import com.antigravity.remote.model.StudioOverview
import com.antigravity.remote.model.StudioQuotaRefreshResponse
import com.antigravity.remote.model.StudioTimeRange
import com.antigravity.remote.model.UpdateConversationRequest
import com.antigravity.remote.model.UpdateProjectRequest
import com.antigravity.remote.model.UploadedAttachmentRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class AntigravityApiException(message: String) : Exception(message) {
    class InvalidEndpoint : AntigravityApiException("主机地址格式无效")
    class HttpStatus(val code: Int, val detail: String) :
        AntigravityApiException(if (detail.isBlank()) "服务返回状态码 $code" else "服务错误 ($code)：$detail")
    class DecodingFailed(detail: String) : AntigravityApiException("响应数据解析失败：$detail")
    class NetworkFailure(detail: String) : AntigravityApiException("网络连接异常：$detail")
}

sealed interface StudioFetchResult {
    data class Updated(val overview: StudioOverview) : StudioFetchResult
    data object NotModified : StudioFetchResult
}

sealed interface HistoryFetchResult {
    data class Updated(val response: BridgeHistoryResponse, val etag: String?) : HistoryFetchResult
    data object NotModified : HistoryFetchResult
}

@Serializable
private data class ApprovalBody(
    val approvalId: String,
    val decision: String
)

@Serializable
private data class QueueMessageBody(
    val prompt: String,
    val model: String,
    val permissionPreset: String,
    val clientMessageId: String,
    val attachments: List<UploadedAttachmentRef> = emptyList()
)

@Serializable
private data class UploadAttachmentBody(
    val fileName: String,
    val mimeType: String,
    val dataBase64: String
)

@Serializable
data class QueueMessageResponse(
    val status: String = "queued",
    val conversationId: String? = null,
    val clientMessageId: String? = null,
    val hasActiveStream: Boolean = true,
    val deduplicated: Boolean = false
)

class ConversationServiceClient {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val uploadClient = baseClient.newBuilder()
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    internal suspend fun pushRequest(
        baseURL: String, token: String, action: String, payload: org.json.JSONObject? = null
    ): org.json.JSONObject {
        val url = joinUrl(baseURL, "api/v1/push/$action") ?: throw AntigravityApiException.InvalidEndpoint()
        val builder = Request.Builder().url(url)
        if (payload != null) builder.post(payload.toString().toRequestBody(jsonMediaType))
        applyAuthHeaders(builder, token)
        val (status, body) = execute(baseClient, builder.build())
        validateHttp(status, body)
        return org.json.JSONObject(body)
    }

    suspend fun checkHealth(
        baseURL: String,
        token: String?,
        timeoutSeconds: Double = 3.0
    ): Pair<BridgeHealthResponse, Int> {
        val startNs = System.nanoTime()
        val endpoint = joinUrl(baseURL, "health") ?: throw AntigravityApiException.InvalidEndpoint()
        val requestBuilder = Request.Builder()
            .url(endpoint)
            .get()
            .header("Cache-Control", "no-cache")
        applyAuthHeaders(requestBuilder, token)

        val timeoutMs = maxOf(500L, (timeoutSeconds * 1000.0).toLong())
        val client = baseClient.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 500L, TimeUnit.MILLISECONDS)
            .build()

        val (status, body) = execute(client, requestBuilder.build())
        val ms = maxOf(1, ((System.nanoTime() - startNs) / 1_000_000L).toInt())

        if (status == 401 || status == 403) {
            throw AntigravityApiException.HttpStatus(status, body.take(200))
        }
        if (status in 200..299) {
            try {
                val decoded = json.decodeFromString<BridgeHealthResponse>(body)
                return decoded to ms
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 回退到 ListConversations 验证兼容老版本 Bridge
            }
        }

        listConversations(baseURL, token, ListConversationsRequest(pageSize = 1), customClient = client)
        val fallback = BridgeHealthResponse(
            status = "ok",
            hostname = baseURL.toHttpUrlOrNull()?.host,
            languageServerConnected = true,
            antigravityOnline = true,
            sdkAvailable = false
        )
        return fallback to ms
    }

    suspend fun listConversations(
        baseURL: String,
        token: String?,
        requestBody: ListConversationsRequest = ListConversationsRequest(),
        customClient: OkHttpClient? = null
    ): ListConversationsResponse {
        return callRpc(baseURL, "ListConversations", token, json.encodeToString(requestBody), customClient) {
            json.decodeFromString(it)
        }
    }

    suspend fun getConversation(
        baseURL: String,
        token: String?,
        conversationId: String
    ): RemoteConversation {
        val payload = json.encodeToString(GetConversationRequest(conversationId))
        return callRpc(baseURL, "GetConversation", token, payload) {
            json.decodeFromString(it)
        }
    }

    suspend fun createConversation(
        baseURL: String,
        token: String?,
        requestBody: CreateConversationRequest
    ): RemoteConversation {
        val payload = json.encodeToString(requestBody)
        val resp: CreateConversationResponse = callRpc(baseURL, "CreateConversation", token, payload) {
            json.decodeFromString(it)
        }
        return resp.conversation
    }

    suspend fun updateConversation(
        baseURL: String,
        token: String?,
        conversationId: String,
        annotations: ConversationAnnotations
    ): RemoteConversation {
        val payload = json.encodeToString(UpdateConversationRequest(conversationId, annotations))
        return callRpc(baseURL, "UpdateConversation", token, payload) {
            json.decodeFromString(it)
        }
    }

    suspend fun deleteConversation(
        baseURL: String,
        token: String?,
        conversationId: String
    ) {
        val payload = json.encodeToString(DeleteConversationRequest(conversationId))
        callRpc(baseURL, "DeleteConversation", token, payload) { Unit }
    }

    // MARK: - 项目管理与安全远程目录浏览

    suspend fun fetchProjects(
        baseURL: String,
        token: String?,
        includeSidecars: Boolean = false,
        includeArchived: Boolean = true,
        force: Boolean = false
    ): ProjectsResponse {
        val parsed = joinUrl(baseURL, "api/v1/projects")?.toHttpUrlOrNull()
            ?: throw AntigravityApiException.InvalidEndpoint()
        val url = parsed.newBuilder()
            .addQueryParameter("includeSidecars", if (includeSidecars) "1" else "0")
            .addQueryParameter("includeArchived", if (includeArchived) "1" else "0")
            .addQueryParameter("force", if (force) "1" else "0")
            .build()
        val reqBuilder = Request.Builder().url(url).get().header("Cache-Control", "no-cache")
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "Projects 解析异常")
        }
    }

    suspend fun createProject(
        baseURL: String,
        token: String?,
        request: CreateProjectRequest
    ): ProjectSummary {
        val url = joinUrl(baseURL, "api/v1/projects")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val payload = json.encodeToString(request)
        val reqBuilder = Request.Builder().url(url).post(payload.toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "创建项目响应解析异常")
        }
    }

    suspend fun updateProject(
        baseURL: String,
        token: String?,
        projectId: String,
        request: UpdateProjectRequest
    ): ProjectSummary {
        val encodedId = URLEncoder.encode(projectId, "UTF-8").replace("+", "%20")
        val url = joinUrl(baseURL, "api/v1/projects/$encodedId/update")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val payload = json.encodeToString(request)
        val reqBuilder = Request.Builder().url(url).post(payload.toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "更新项目响应解析异常")
        }
    }

    suspend fun deleteProject(
        baseURL: String,
        token: String?,
        projectId: String
    ): DeleteProjectResponse {
        val encodedId = URLEncoder.encode(projectId, "UTF-8").replace("+", "%20")
        val url = joinUrl(baseURL, "api/v1/projects/$encodedId/delete")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder().url(url).post("{}".toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (_: Exception) {
            DeleteProjectResponse(deleted = true, id = projectId)
        }
    }

    suspend fun browseRemoteDirectory(
        baseURL: String,
        token: String?,
        path: String? = null,
        dirsOnly: Boolean = false,
        showHidden: Boolean = false
    ): FsBrowseResponse {
        val parsed = joinUrl(baseURL, "api/v1/fs/browse")?.toHttpUrlOrNull()
            ?: throw AntigravityApiException.InvalidEndpoint()
        val urlBuilder = parsed.newBuilder()
            .addQueryParameter("dirsOnly", if (dirsOnly) "1" else "0")
            .addQueryParameter("showHidden", if (showHidden) "1" else "0")
        if (!path.isNullOrBlank()) {
            urlBuilder.addQueryParameter("path", path)
        }
        val reqBuilder = Request.Builder().url(urlBuilder.build()).get()
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "目录浏览响应解析异常")
        }
    }

    suspend fun createRemoteDirectory(
        baseURL: String,
        token: String?,
        parentPath: String,
        name: String
    ): MkdirResponse {
        val url = joinUrl(baseURL, "api/v1/fs/mkdir")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val payload = json.encodeToString(MkdirRequest(parentPath = parentPath, name = name))
        val reqBuilder = Request.Builder().url(url).post(payload.toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "新建目录响应解析异常")
        }
    }

    // MARK: - Studio / Models / History / Telemetry

    suspend fun fetchStudioOverview(
        baseURL: String,
        token: String?,
        range: StudioTimeRange = StudioTimeRange.ALL,
        workspace: String = "all",
        includeArchived: Boolean = true,
        knownRevision: Int? = null
    ): StudioFetchResult {
        val parsed = joinUrl(baseURL, "api/v1/studio/overview")?.toHttpUrlOrNull()
            ?: throw AntigravityApiException.InvalidEndpoint()
        val urlBuilder = parsed.newBuilder()
            .addQueryParameter("range", range.rawValue)
            .addQueryParameter("workspace", workspace)
            .addQueryParameter("includeArchived", if (includeArchived) "1" else "0")
        if (knownRevision != null) {
            urlBuilder.addQueryParameter("rev", knownRevision.toString())
        }

        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .get()
            .header("Cache-Control", "no-cache")
        if (knownRevision != null) {
            // OkHttp HTTP Header 仅允许 ASCII，必须对中文工作区名做 percent-encoding
            val encodedWs = encodeAsciiHeaderToken(workspace)
            reqBuilder.header(
                "If-None-Match",
                "\"rev-$knownRevision|${range.rawValue}|$encodedWs|${if (includeArchived) 1 else 0}\""
            )
        }
        applyAuthHeaders(reqBuilder, token)

        val (status, body) = execute(baseClient, reqBuilder.build())
        if (status == 304) return StudioFetchResult.NotModified
        validateHttp(status, body)
        return try {
            StudioFetchResult.Updated(json.decodeFromString(body))
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "StudioOverview 解析异常")
        }
    }

    suspend fun refreshStudioQuotas(baseURL: String, token: String?): StudioQuotaRefreshResponse {
        val url = joinUrl(baseURL, "api/v1/studio/quotas/refresh")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder()
            .url(url)
            .post("{}".toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "QuotaRefresh 解析异常")
        }
    }

    suspend fun fetchModelCatalog(baseURL: String, token: String?): RemoteModelCatalog {
        val url = joinUrl(baseURL, "api/v1/models") ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder().url(url).get()
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "ModelCatalog 解析异常")
        }
    }

    suspend fun fetchHistory(
        baseURL: String,
        token: String?,
        conversationId: String
    ): BridgeHistoryResponse {
        return when (val res = fetchHistoryConditional(baseURL, token, conversationId, ifNoneMatch = null)) {
            is HistoryFetchResult.Updated -> res.response
            is HistoryFetchResult.NotModified -> BridgeHistoryResponse(conversationId = conversationId)
        }
    }

    suspend fun fetchHistoryConditional(
        baseURL: String,
        token: String?,
        conversationId: String,
        ifNoneMatch: String? = null
    ): HistoryFetchResult {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/messages")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Cache-Control", "no-cache")
        val cleanedEtag = sanitizeHeaderValue(ifNoneMatch)
        if (cleanedEtag.isNotEmpty()) {
            reqBuilder.header("If-None-Match", cleanedEtag)
        }
        applyAuthHeaders(reqBuilder, token)
        val (status, body, responseEtag) = executeWithEtag(baseClient, reqBuilder.build())
        if (status == 304) return HistoryFetchResult.NotModified
        validateHttp(status, body)
        return try {
            HistoryFetchResult.Updated(
                response = json.decodeFromString(body),
                etag = responseEtag
            )
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "History 解析异常")
        }
    }

    suspend fun fetchConversationTelemetry(
        baseURL: String,
        token: String?,
        conversationId: String
    ): ConversationTelemetry {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/telemetry")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder().url(url).get()
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "Telemetry 解析异常")
        }
    }

    // MARK: - 附件上传、代码预览、Diff 与媒体二进制

    suspend fun uploadAttachment(
        baseURL: String,
        token: String?,
        conversationId: String,
        fileName: String,
        mimeType: String,
        data: ByteArray
    ): UploadedAttachmentRef {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/uploads")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val b64 = Base64.encodeToString(data, Base64.NO_WRAP)
        val payload = json.encodeToString(
            UploadAttachmentBody(
                fileName = fileName,
                mimeType = mimeType,
                dataBase64 = b64
            )
        )
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(uploadClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "附件上传响应解析异常")
        }
    }

    suspend fun fetchFilePreview(
        baseURL: String,
        token: String?,
        uri: String,
        startLine: Int? = null,
        endLine: Int? = null
    ): FilePreviewResponse {
        val parsed = joinUrl(baseURL, "api/v1/files/preview")?.toHttpUrlOrNull()
            ?: throw AntigravityApiException.InvalidEndpoint()
        val urlBuilder = parsed.newBuilder().addQueryParameter("uri", uri)
        if (startLine != null) urlBuilder.addQueryParameter("startLine", startLine.toString())
        if (endLine != null) urlBuilder.addQueryParameter("endLine", endLine.toString())

        val reqBuilder = Request.Builder().url(urlBuilder.build()).get()
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "文件预览解析异常")
        }
    }

    suspend fun fetchTurnDiff(
        baseURL: String,
        token: String?,
        conversationId: String,
        stepIndex: Int,
        fileUri: String
    ): DiffDocumentResponse {
        val parsed = joinUrl(baseURL, "api/v1/conversations/$conversationId/turns/$stepIndex/diff")?.toHttpUrlOrNull()
            ?: throw AntigravityApiException.InvalidEndpoint()
        val url = parsed.newBuilder().addQueryParameter("uri", fileUri).build()
        val reqBuilder = Request.Builder().url(url).get()
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "轮次 Diff 解析异常")
        }
    }

    suspend fun fetchStepDiff(
        baseURL: String,
        token: String?,
        conversationId: String,
        stepIndex: Int,
        fileUri: String? = null
    ): DiffDocumentResponse {
        val parsed = joinUrl(baseURL, "api/v1/conversations/$conversationId/steps/$stepIndex/diff")?.toHttpUrlOrNull()
            ?: throw AntigravityApiException.InvalidEndpoint()
        val urlBuilder = parsed.newBuilder()
        if (!fileUri.isNullOrBlank()) {
            urlBuilder.addQueryParameter("uri", fileUri)
        }
        val reqBuilder = Request.Builder().url(urlBuilder.build()).get()
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "步骤 Diff 解析异常")
        }
    }

    suspend fun fetchMediaData(
        baseURL: String,
        token: String?,
        uri: String
    ): ByteArray {
        val parsed = joinUrl(baseURL, "api/v1/media")?.toHttpUrlOrNull()
            ?: throw AntigravityApiException.InvalidEndpoint()
        val url = parsed.newBuilder().addQueryParameter("uri", uri).build()
        val reqBuilder = Request.Builder().url(url).get()
        applyAuthHeaders(reqBuilder, token)
        val (status, bytes) = executeBytes(baseClient, reqBuilder.build())
        if (status !in 200..299) {
            throw AntigravityApiException.HttpStatus(status, bytes.decodeToString().take(200))
        }
        return bytes
    }

    suspend fun fetchExternalBytes(url: String): ByteArray {
        val parsed = url.toHttpUrlOrNull() ?: throw AntigravityApiException.InvalidEndpoint()
        val req = Request.Builder().url(parsed).get().build()
        val (status, bytes) = executeBytes(baseClient, req)
        if (status !in 200..299) {
            throw AntigravityApiException.HttpStatus(status, "")
        }
        return bytes
    }

    // MARK: - 审批 / 排队 / 取消

    suspend fun submitQuestionAnswers(
        baseURL: String,
        token: String?,
        conversationId: String,
        submission: QuestionSubmission
    ) {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/question")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder().url(url)
            .post(json.encodeToString(submission).toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(uploadClient, reqBuilder.build())
        validateHttp(status, body)
        val receipt = json.decodeFromString<QuestionReceipt>(body)
        if (!receipt.ok || receipt.stepIndex != submission.stepIndex) {
            throw AntigravityApiException.DecodingFailed("未收到该提问的确认")
        }
    }

    suspend fun submitApproval(
        baseURL: String,
        token: String?,
        conversationId: String,
        approvalId: String,
        decision: ApprovalDecision
    ): com.antigravity.remote.model.ApprovalSubmitResponse {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/approval")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val payload = json.encodeToString(ApprovalBody(approvalId, decision.rawValue))
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (_: Exception) {
            com.antigravity.remote.model.ApprovalSubmitResponse(status = "ok", applied = true, desktopRequired = false)
        }
    }

    suspend fun markConversationViewed(
        baseURL: String,
        token: String?,
        conversationId: String,
        viewedAtSeconds: Double? = null
    ): com.antigravity.remote.model.MarkViewedResponse {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/viewed")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val payload = if (viewedAtSeconds != null) """{"viewedAt":$viewedAtSeconds}""" else "{}"
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (_: Exception) {
            com.antigravity.remote.model.MarkViewedResponse(status = "ok", conversationId = conversationId)
        }
    }

    suspend fun queueMessage(
        baseURL: String,
        token: String?,
        conversationId: String,
        prompt: String,
        model: String,
        permissionPreset: String,
        clientMessageId: String,
        attachments: List<UploadedAttachmentRef> = emptyList()
    ): QueueMessageResponse {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/queue")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val payload = json.encodeToString(
            QueueMessageBody(
                prompt = prompt,
                model = model,
                permissionPreset = permissionPreset,
                clientMessageId = clientMessageId,
                attachments = attachments
            )
        )
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            json.decodeFromString(body)
        } catch (_: Exception) {
            QueueMessageResponse(status = "queued", conversationId = conversationId, clientMessageId = clientMessageId)
        }
    }

    suspend fun cancelRun(
        baseURL: String,
        token: String?,
        conversationId: String
    ) {
        val url = joinUrl(baseURL, "api/v1/conversations/$conversationId/cancel")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder()
            .url(url)
            .post("{}".toRequestBody(jsonMediaType))
        applyAuthHeaders(reqBuilder, token)
        val (status, body) = execute(baseClient, reqBuilder.build())
        validateHttp(status, body)
    }

    private suspend fun <Res> callRpc(
        baseURL: String,
        method: String,
        token: String?,
        jsonBody: String,
        customClient: OkHttpClient? = null,
        decode: (String) -> Res
    ): Res {
        val url = joinUrl(baseURL, "product.v1.ConversationService/$method")
            ?: throw AntigravityApiException.InvalidEndpoint()
        val reqBuilder = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(jsonMediaType))
            .header("Connect-Protocol-Version", "1")
        applyAuthHeaders(reqBuilder, token)

        val (status, body) = execute(customClient ?: baseClient, reqBuilder.build())
        validateHttp(status, body)
        return try {
            val effective = if (body.isBlank()) "{}" else body
            decode(effective)
        } catch (e: Exception) {
            throw AntigravityApiException.DecodingFailed(e.message ?: "$method 解析异常")
        }
    }

    private suspend fun execute(client: OkHttpClient, request: Request): Pair<Int, String> {
        val (code, body, _) = executeWithEtag(client, request)
        return code to body
    }

    private suspend fun executeWithEtag(client: OkHttpClient, request: Request): Triple<Int, String, String?> =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { cont ->
                val call = client.newCall(request)
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) {
                            cont.resumeWithException(
                                AntigravityApiException.NetworkFailure(e.message ?: "请求失败")
                            )
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { resp ->
                            val etag = resp.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                            val str = try {
                                resp.body?.string().orEmpty()
                            } catch (e: Exception) {
                                if (cont.isActive) {
                                    cont.resumeWithException(
                                        AntigravityApiException.NetworkFailure(e.message ?: "读取响应体中断")
                                    )
                                }
                                return
                            }
                            if (cont.isActive) {
                                cont.resume(Triple(resp.code, str, etag))
                            }
                        }
                    }
                })
            }
        }

    private suspend fun executeBytes(client: OkHttpClient, request: Request): Pair<Int, ByteArray> =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { cont ->
                val call = client.newCall(request)
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) {
                            cont.resumeWithException(
                                AntigravityApiException.NetworkFailure(e.message ?: "请求失败")
                            )
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { resp ->
                            val bytes = try {
                                resp.body?.bytes() ?: ByteArray(0)
                            } catch (e: Exception) {
                                if (cont.isActive) {
                                    cont.resumeWithException(
                                        AntigravityApiException.NetworkFailure(e.message ?: "读取媒体数据中断")
                                    )
                                }
                                return
                            }
                            if (cont.isActive) {
                                cont.resume(resp.code to bytes)
                            }
                        }
                    }
                })
            }
        }

    private fun validateHttp(status: Int, body: String) {
        if (status !in 200..299) {
            val detail = extractErrorMessage(body)
            throw AntigravityApiException.HttpStatus(status, detail)
        }
    }

    private fun extractErrorMessage(body: String): String {
        val trimmed = body.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            try {
                val obj = json.parseToJsonElement(trimmed)
                val map = obj as? kotlinx.serialization.json.JsonObject
                val msg = (map?.get("error") as? kotlinx.serialization.json.JsonPrimitive)?.content
                    ?: (map?.get("message") as? kotlinx.serialization.json.JsonPrimitive)?.content
                if (!msg.isNullOrBlank()) return msg.take(260)
            } catch (_: Exception) {
            }
        }
        return trimmed.take(260)
    }

    companion object {
        fun encodeAsciiHeaderToken(raw: String): String {
            return URLEncoder.encode(raw, "UTF-8")
                .replace("+", "%20")
                .replace("%7E", "~")
        }

        fun sanitizeAuthToken(token: String?): String {
            val trimmed = token?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            val sb = StringBuilder(trimmed.length)
            for (ch in trimmed) {
                val code = ch.code
                if (code in 0x21..0x7E) {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        fun hasInvalidTokenChars(token: String?): Boolean {
            val trimmed = token?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            return trimmed.any { it.code !in 0x21..0x7E }
        }

        fun sanitizeHeaderValue(value: String?): String {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            val sb = StringBuilder(trimmed.length)
            for (ch in trimmed) {
                val code = ch.code
                if (code == 0x09 || code in 0x20..0x7E) {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        fun applyAuthHeaders(builder: Request.Builder, token: String?) {
            val cleaned = sanitizeAuthToken(token)
            if (cleaned.isNotEmpty()) {
                builder.header("x-antigravity-csrf-token", cleaned)
                builder.header("Authorization", "Bearer $cleaned")
            }
        }

        fun joinUrl(baseURL: String, relativePath: String): String? {
            val base = baseURL.trim().trimEnd('/')
            if (base.isEmpty()) return null
            val rel = relativePath.trimStart('/')
            val candidate = "$base/$rel"
            return if (candidate.toHttpUrlOrNull() != null) candidate else null
        }
    }
}
