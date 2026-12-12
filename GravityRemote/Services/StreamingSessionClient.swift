import Foundation

/// 高可靠 SSE 实时流式解码与传输客户端：
/// - 正确处理 UTF-8 多字节字符跨字节流分片
/// - 完整支持 \r\n / \n 行结束与多行 data: 拼接
/// - 支持事件序号 seq 去重与 Last-Event-ID 断线自动续传
final class StreamingSessionClient: Sendable {
    private let session: URLSession

    init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 90
        config.timeoutIntervalForResource = 3600
        config.waitsForConnectivity = true
        self.session = URLSession(configuration: config)
    }

    func streamConversation(
        baseURL: URL,
        token: String?,
        conversationId: String,
        prompt: String,
        model: String,
        permissionPreset: String,
        clientMessageId: String? = nil,
        lastEventId: String? = nil,
        resumeOnly: Bool = false,
        attachments: [UploadedAttachmentRef] = [],
        coalesceMs: Int? = nil,
        pingInterval: Double? = nil,
        lite: Bool = false
    ) -> AsyncThrowingStream<StreamEventPayload, Error> {
        streamMessage(
            baseURL: baseURL,
            token: token,
            conversationId: conversationId,
            prompt: prompt,
            model: model,
            permissionPreset: permissionPreset,
            clientMessageId: clientMessageId,
            lastEventId: lastEventId,
            resumeOnly: resumeOnly,
            attachments: attachments,
            coalesceMs: coalesceMs,
            pingInterval: pingInterval,
            lite: lite
        )
    }

    func streamMessage(
        baseURL: URL,
        token: String?,
        conversationId: String,
        prompt: String,
        model: String,
        permissionPreset: String,
        clientMessageId: String? = nil,
        lastEventId: String? = nil,
        resumeOnly: Bool = false,
        attachments: [UploadedAttachmentRef] = [],
        coalesceMs: Int? = nil,
        pingInterval: Double? = nil,
        lite: Bool = false
    ) -> AsyncThrowingStream<StreamEventPayload, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    try await runStreamLoop(
                        baseURL: baseURL,
                        token: token,
                        conversationId: conversationId,
                        prompt: prompt,
                        model: model,
                        permissionPreset: permissionPreset,
                        explicitClientMessageId: clientMessageId,
                        initialLastEventId: lastEventId,
                        explicitResumeOnly: resumeOnly,
                        attachments: attachments,
                        coalesceMs: coalesceMs,
                        pingInterval: pingInterval,
                        lite: lite,
                        continuation: continuation
                    )
                    continuation.finish()
                } catch is CancellationError {
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }

            continuation.onTermination = { _ in
                task.cancel()
            }
        }
    }

    private func runStreamLoop(
        baseURL: URL,
        token: String?,
        conversationId: String,
        prompt: String,
        model: String,
        permissionPreset: String,
        explicitClientMessageId: String?,
        initialLastEventId: String?,
        explicitResumeOnly: Bool,
        attachments: [UploadedAttachmentRef],
        coalesceMs: Int?,
        pingInterval: Double?,
        lite: Bool,
        continuation: AsyncThrowingStream<StreamEventPayload, Error>.Continuation
    ) async throws {
        struct StreamRequestBody: Encodable {
            let prompt: String
            let model: String
            let permissionPreset: String
            let clientMessageId: String
            let resumeOnly: Bool
            let attachments: [UploadedAttachmentRef]
            let coalesceMs: Int?
            let pingInterval: Double?
            let lite: Bool?
        }

        let endpoint = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "stream")

        let decoder = AntigravityJSONDecoder.make()
        let encoder = JSONEncoder()
        let clientMessageId = explicitClientMessageId ?? UUID().uuidString

        var lastEventId = initialLastEventId
        var highestSeq = -1
        var activeRunId: String? = nil
        var attempt = 0
        let maxRetries = 2
        var didEstablishConnection = false

        while !Task.isCancelled {
            let isResume = explicitResumeOnly || didEstablishConnection || initialLastEventId != nil
            let bodyData = try encoder.encode(
                StreamRequestBody(
                    prompt: prompt,
                    model: model,
                    permissionPreset: permissionPreset,
                    clientMessageId: clientMessageId,
                    resumeOnly: isResume,
                    attachments: isResume ? [] : attachments,
                    coalesceMs: coalesceMs,
                    pingInterval: pingInterval,
                    lite: lite ? true : nil
                )
            )

            var request = URLRequest(url: endpoint)
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.setValue("text/event-stream", forHTTPHeaderField: "Accept")
            request.setValue("no-cache", forHTTPHeaderField: "Cache-Control")
            if let token = token?.trimmingCharacters(in: .whitespacesAndNewlines), !token.isEmpty {
                request.setValue(token, forHTTPHeaderField: "x-antigravity-csrf-token")
                request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            }
            if let lastEventId {
                request.setValue(lastEventId, forHTTPHeaderField: "Last-Event-ID")
            }
            request.httpBody = bodyData

            do {
                let (bytes, response) = try await session.bytes(for: request)
                guard let http = response as? HTTPURLResponse else {
                    throw AntigravityAPIError.networkFailure("无效的流式响应")
                }
                guard (200...299).contains(http.statusCode) else {
                    var errBytes = Data()
                    for try await byte in bytes {
                        errBytes.append(byte)
                        if errBytes.count >= 512 { break }
                    }
                    let detail = String(data: errBytes, encoding: .utf8) ?? ""
                    throw AntigravityAPIError.httpStatus(http.statusCode, detail)
                }

                if !didEstablishConnection {
                    didEstablishConnection = true
                    continuation.yield(StreamEventPayload(type: "stream_connected"))
                }

                var parser = SSEFrameParser()
                var receivedDone = false

                for try await byte in bytes {
                    try Task.checkCancellation()
                    if let frame = parser.append(byte: byte) {
                        if let eventId = frame.id, !eventId.isEmpty {
                            lastEventId = eventId
                        }
                        if frame.event == "ping" || frame.data.isEmpty {
                            continue
                        }
                        if frame.data == "[DONE]" {
                            receivedDone = true
                            break
                        }
                        guard let jsonData = frame.data.data(using: .utf8) else { continue }
                        if let payload = try? decoder.decode(StreamEventPayload.self, from: jsonData) {
                            if let rid = payload.runId, !rid.isEmpty {
                                if let prevRid = activeRunId, prevRid != rid {
                                    highestSeq = -1
                                }
                                activeRunId = rid
                            }
                            if let seq = payload.seq {
                                if seq <= highestSeq { continue }
                                highestSeq = seq
                            }
                            // 成功收到新业务事件即重置连续失败重试计数，保障长周期任务稳定续传
                            attempt = 0
                            continuation.yield(payload)
                            if payload.type == "done" {
                                receivedDone = true
                                break
                            }
                        }
                    }
                }

                if let trailing = parser.flush(), !trailing.data.isEmpty {
                    if let eventId = trailing.id, !eventId.isEmpty {
                        lastEventId = eventId
                    }
                    if trailing.data == "[DONE]" {
                        receivedDone = true
                    } else if let jsonData = trailing.data.data(using: .utf8),
                              let payload = try? decoder.decode(StreamEventPayload.self, from: jsonData) {
                        if let seq = payload.seq {
                            if seq > highestSeq {
                                highestSeq = seq
                                continuation.yield(payload)
                            }
                        } else {
                            continuation.yield(payload)
                        }
                        if payload.type == "done" {
                            receivedDone = true
                        }
                    }
                }

                if receivedDone {
                    return
                }
                if attempt < maxRetries {
                    attempt += 1
                    try await Task.sleep(for: .milliseconds(500 * attempt))
                    continue
                }
                throw AntigravityAPIError.networkFailure("流式连接提前中断，请刷新查看最新结果")
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                // 4xx 业务错误直接上抛，不重试
                if case AntigravityAPIError.httpStatus(let code, _) = error, (400...499).contains(code) {
                    throw error
                }
                if didEstablishConnection || explicitResumeOnly {
                    // 已确立连接（含首包前断线）或显式附着流时，均允许以 resumeOnly=true 续传重试
                    if attempt < maxRetries {
                        attempt += 1
                        try await Task.sleep(for: .milliseconds(600 * attempt))
                        continue
                    }
                    throw error
                } else {
                    // 尚未建立连接：给一次缓冲重试（使用同一个幂等 clientMessageId）
                    if attempt < 1 {
                        attempt += 1
                        try await Task.sleep(for: .milliseconds(1500))
                        continue
                    }
                    throw error
                }
            }
        }
    }
}

private struct SSEFrame {
    var id: String?
    var event: String?
    var data: String
}

/// 逐字节 UTF-8 安全的 SSE 帧解析器，避免多字节中文在分片边界被拆坏
private struct SSEFrameParser {
    private var lineBuffer = Data()
    private var currentEvent: String?
    private var currentId: String?
    private var dataLines: [String] = []

    mutating func append(byte: UInt8) -> SSEFrame? {
        if byte == 0x0A { // \n
            if lineBuffer.last == 0x0D { // \r\n
                lineBuffer.removeLast()
            }
            let line = String(decoding: lineBuffer, as: UTF8.self)
            lineBuffer.removeAll(keepingCapacity: true)
            return processLine(line)
        } else {
            lineBuffer.append(byte)
            return nil
        }
    }

    mutating func flush() -> SSEFrame? {
        if !lineBuffer.isEmpty {
            let line = String(decoding: lineBuffer, as: UTF8.self)
            lineBuffer.removeAll()
            if let frame = processLine(line) {
                return frame
            }
        }
        return finalizeFrame()
    }

    private mutating func processLine(_ line: String) -> SSEFrame? {
        if line.isEmpty {
            return finalizeFrame()
        }
        if line.hasPrefix(":") {
            return nil
        }

        let field: String
        let value: String
        if let colonIndex = line.firstIndex(of: ":") {
            field = String(line[..<colonIndex])
            var rest = line[line.index(after: colonIndex)...]
            if rest.first == " " {
                rest = rest.dropFirst()
            }
            value = String(rest)
        } else {
            field = line
            value = ""
        }

        switch field {
        case "event":
            currentEvent = value
        case "id":
            currentId = value
        case "data":
            dataLines.append(value)
        default:
            break
        }
        return nil
    }

    private mutating func finalizeFrame() -> SSEFrame? {
        guard !dataLines.isEmpty || currentEvent != nil else {
            currentEvent = nil
            currentId = nil
            return nil
        }
        let frame = SSEFrame(
            id: currentId,
            event: currentEvent,
            data: dataLines.joined(separator: "\n")
        )
        currentEvent = nil
        currentId = nil
        dataLines.removeAll(keepingCapacity: true)
        return frame
    }
}
