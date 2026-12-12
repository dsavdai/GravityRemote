import Foundation

enum AntigravityAPIError: LocalizedError, Sendable {
    case invalidEndpoint
    case httpStatus(Int, String)
    case decodingFailed(String)
    case networkFailure(String)

    var errorDescription: String? {
        switch self {
        case .invalidEndpoint:
            return "主机地址格式无效"
        case .httpStatus(let code, let detail):
            return detail.isEmpty ? "服务返回状态码 \(code)" : "服务错误 (\(code))：\(detail)"
        case .decodingFailed(let msg):
            return "响应数据解析失败：\(msg)"
        case .networkFailure(let msg):
            return "网络连接异常：\(msg)"
        }
    }
}

enum StudioFetchResult: Sendable {
    case updated(StudioOverview)
    case notModified
}

enum HistoryFetchResult: Sendable {
    case updated(BridgeHistoryResponse, etag: String?)
    case notModified
}

actor ConversationServiceClient {
    private let session: URLSession
    private let decoder: JSONDecoder
    private let encoder: JSONEncoder

    init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 60
        config.waitsForConnectivity = false
        config.allowsExpensiveNetworkAccess = true
        config.allowsConstrainedNetworkAccess = true
        config.httpMaximumConnectionsPerHost = 6
        self.session = URLSession(configuration: config)
        self.decoder = AntigravityJSONDecoder.make()
        self.encoder = JSONEncoder()
    }

    func checkHealth(baseURL: URL, token: String?, timeout: TimeInterval = 3.0) async throws -> (BridgeHealthResponse, Int) {
        let start = ContinuousClock.now
        let endpoint = baseURL.appending(path: "health")
        var request = URLRequest(url: endpoint)
        request.httpMethod = "GET"
        request.timeoutInterval = timeout
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.allowsExpensiveNetworkAccess = true
        request.allowsConstrainedNetworkAccess = true
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        let elapsed = start.duration(to: .now)
        let ms = Int(elapsed.components.seconds * 1000) + Int(elapsed.components.attoseconds / 1_000_000_000_000_000)

        if let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode),
           let decoded = try? decoder.decode(BridgeHealthResponse.self, from: data) {
            return (decoded, max(1, ms))
        }

        _ = try await listConversations(
            baseURL: baseURL,
            token: token,
            request: ListConversationsRequest(pageSize: 1),
            timeout: timeout
        )
        let fallbackHealth = BridgeHealthResponse(
            status: "ok",
            hostname: baseURL.host,
            version: nil,
            languageServerConnected: true,
            antigravityOnline: true,
            studioRevision: nil,
            runningConversations: nil,
            sdkAvailable: false,
            lanURL: nil,
            tailscaleURL: nil,
            projects: nil
        )
        return (fallbackHealth, max(1, ms))
    }

    func listConversations(
        baseURL: URL,
        token: String?,
        request body: ListConversationsRequest = ListConversationsRequest(),
        timeout: TimeInterval = 8
    ) async throws -> ListConversationsResponse {
        try await callRPC(
            baseURL: baseURL,
            method: "ListConversations",
            token: token,
            body: body,
            timeout: timeout
        )
    }

    func getConversation(
        baseURL: URL,
        token: String?,
        conversationId: String
    ) async throws -> RemoteConversation {
        try await callRPC(
            baseURL: baseURL,
            method: "GetConversation",
            token: token,
            body: GetConversationRequest(conversationId: conversationId)
        )
    }

    func createConversation(
        baseURL: URL,
        token: String?,
        request body: CreateConversationRequest
    ) async throws -> RemoteConversation {
        let response: CreateConversationResponse = try await callRPC(
            baseURL: baseURL,
            method: "CreateConversation",
            token: token,
            body: body
        )
        return response.conversation
    }

    func updateConversation(
        baseURL: URL,
        token: String?,
        conversationId: String,
        annotations: ConversationAnnotations
    ) async throws -> RemoteConversation {
        try await callRPC(
            baseURL: baseURL,
            method: "UpdateConversation",
            token: token,
            body: UpdateConversationRequest(conversationId: conversationId, annotations: annotations)
        )
    }

    func deleteConversation(
        baseURL: URL,
        token: String?,
        conversationId: String
    ) async throws {
        struct EmptyResponse: Decodable {}
        let _: EmptyResponse = try await callRPC(
            baseURL: baseURL,
            method: "DeleteConversation",
            token: token,
            body: DeleteConversationRequest(conversationId: conversationId)
        )
    }

    func fetchStudioOverview(
        baseURL: URL,
        token: String?,
        range: StudioTimeRange = .all,
        workspace: String = "all",
        includeArchived: Bool = true,
        knownRevision: Int? = nil,
        lite: Bool = false
    ) async throws -> StudioFetchResult {
        var components = URLComponents(url: baseURL.appending(path: "api/v1/studio/overview"), resolvingAgainstBaseURL: false)
        var queryItems = [
            URLQueryItem(name: "range", value: range.rawValue),
            URLQueryItem(name: "workspace", value: workspace),
            URLQueryItem(name: "includeArchived", value: includeArchived ? "1" : "0")
        ]
        if let knownRevision {
            queryItems.append(URLQueryItem(name: "rev", value: String(knownRevision)))
        }
        if lite {
            queryItems.append(URLQueryItem(name: "lite", value: "1"))
        }
        components?.queryItems = queryItems
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }

        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 14
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.setValue("gzip, deflate", forHTTPHeaderField: "Accept-Encoding")
        if let knownRevision {
            let encodedWorkspace = Self.percentEncodeASCIIHeaderToken(workspace)
            let liteSuffix = lite ? "|lite" : ""
            request.setValue("\"rev-\(knownRevision)|\(range.rawValue)|\(encodedWorkspace)|\(includeArchived ? 1 : 0)\(liteSuffix)\"", forHTTPHeaderField: "If-None-Match")
        }
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        if let http = response as? HTTPURLResponse, http.statusCode == 304 {
            return .notModified
        }
        try validateHTTP(response: response, data: data)
        do {
            let overview = try decoder.decode(StudioOverview.self, from: data)
            return .updated(overview)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func refreshStudioQuotas(baseURL: URL, token: String?) async throws -> StudioQuotaRefreshResponse {
        let url = baseURL.appending(path: "api/v1/studio/quotas/refresh")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 10
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = Data("{}".utf8)
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(StudioQuotaRefreshResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func fetchModelCatalog(baseURL: URL, token: String?) async throws -> RemoteModelCatalog {
        let url = baseURL.appending(path: "api/v1/models")
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 6
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(RemoteModelCatalog.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func fetchHistory(
        baseURL: URL,
        token: String?,
        conversationId: String,
        tail: Int? = nil,
        profile: String? = nil
    ) async throws -> BridgeHistoryResponse {
        switch try await fetchHistoryConditional(
            baseURL: baseURL,
            token: token,
            conversationId: conversationId,
            knownETag: nil,
            tail: tail,
            profile: profile
        ) {
        case .updated(let response, _):
            return response
        case .notModified:
            throw AntigravityAPIError.networkFailure("服务器返回了意外的 304 响应")
        }
    }

    func fetchConversationMessages(
        baseURL: URL,
        token: String?,
        conversationId: String,
        tail: Int? = nil,
        profile: String? = nil
    ) async throws -> BridgeHistoryResponse {
        try await fetchHistory(
            baseURL: baseURL,
            token: token,
            conversationId: conversationId,
            tail: tail,
            profile: profile
        )
    }

    func fetchHistoryConditional(
        baseURL: URL,
        token: String?,
        conversationId: String,
        knownETag: String? = nil,
        tail: Int? = nil,
        profile: String? = nil
    ) async throws -> HistoryFetchResult {
        let baseEndpoint = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "messages")
        var components = URLComponents(url: baseEndpoint, resolvingAgainstBaseURL: false)
        var queryItems: [URLQueryItem] = []
        if let tail, tail > 0 {
            queryItems.append(URLQueryItem(name: "tail", value: String(tail)))
        }
        if let profile, !profile.isEmpty {
            queryItems.append(URLQueryItem(name: "profile", value: profile))
        }
        if !queryItems.isEmpty {
            components?.queryItems = queryItems
        }
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 25
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.allowsExpensiveNetworkAccess = true
        request.allowsConstrainedNetworkAccess = true
        request.setValue("gzip, deflate", forHTTPHeaderField: "Accept-Encoding")
        if let knownETag, !knownETag.isEmpty {
            request.setValue(knownETag, forHTTPHeaderField: "If-None-Match")
        }
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await performResilientDataRequest(request)
        if let http = response as? HTTPURLResponse, http.statusCode == 304 {
            return .notModified
        }
        try validateHTTP(response: response, data: data)
        let etag = (response as? HTTPURLResponse)?.value(forHTTPHeaderField: "ETag")
        do {
            let decoded = try decoder.decode(BridgeHistoryResponse.self, from: data)
            return .updated(decoded, etag: etag)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func fetchConversationTelemetry(
        baseURL: URL,
        token: String?,
        conversationId: String
    ) async throws -> ConversationTelemetry {
        let url = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "telemetry")
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 12
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.setValue("gzip, deflate", forHTTPHeaderField: "Accept-Encoding")
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(ConversationTelemetry.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func submitApproval(
        baseURL: URL,
        token: String?,
        conversationId: String,
        approvalId: String,
        decision: ApprovalDecision
    ) async throws -> ApprovalSubmitResponse {
        struct ApprovalBody: Encodable {
            let approvalId: String
            let decision: String
        }
        let url = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "approval")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(ApprovalBody(approvalId: approvalId, decision: decision.rawValue))

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        if let decoded = try? decoder.decode(ApprovalSubmitResponse.self, from: data) {
            return decoded
        }
        return ApprovalSubmitResponse(status: "ok", applied: true, desktopRequired: false, message: nil)
    }

    func markConversationViewed(
        baseURL: URL,
        token: String?,
        conversationId: String,
        viewedAt: Double? = nil
    ) async throws -> MarkViewedResponse {
        struct ViewedBody: Encodable {
            let viewedAt: Double?
        }
        let url = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "viewed")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 8
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(ViewedBody(viewedAt: viewedAt))

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        if let decoded = try? decoder.decode(MarkViewedResponse.self, from: data) {
            return decoded
        }
        return MarkViewedResponse(status: "ok", conversationId: conversationId, viewedAt: viewedAt, attentionCount: nil)
    }

    func cancelRun(
        baseURL: URL,
        token: String?,
        conversationId: String
    ) async throws {
        let url = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "cancel")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = Data("{}".utf8)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
    }

    func uploadAttachment(
        baseURL: URL,
        token: String?,
        conversationId: String,
        fileName: String,
        mimeType: String,
        data: Data
    ) async throws -> UploadedAttachmentRef {
        struct UploadBody: Encodable {
            let fileName: String
            let mimeType: String
            let dataBase64: String
        }
        let url = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "uploads")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 35
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(
            UploadBody(fileName: fileName, mimeType: mimeType, dataBase64: data.base64EncodedString())
        )

        let (respData, response) = try await perform(request)
        try validateHTTP(response: response, data: respData)
        do {
            return try decoder.decode(UploadedAttachmentRef.self, from: respData)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func enqueueMessage(
        baseURL: URL,
        token: String?,
        conversationId: String,
        prompt: String,
        model: String,
        permissionPreset: String,
        clientMessageId: String,
        attachments: [UploadedAttachmentRef] = []
    ) async throws {
        struct QueueBody: Encodable {
            let prompt: String
            let model: String
            let permissionPreset: String
            let clientMessageId: String
            let attachments: [UploadedAttachmentRef]
        }
        let url = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "queue")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 15
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(
            QueueBody(
                prompt: prompt,
                model: model,
                permissionPreset: permissionPreset,
                clientMessageId: clientMessageId,
                attachments: attachments
            )
        )

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
    }

    func fetchFilePreview(
        baseURL: URL,
        token: String?,
        uri: String,
        startLine: Int? = nil,
        endLine: Int? = nil
    ) async throws -> FilePreviewResponse {
        var components = URLComponents(url: baseURL.appending(path: "api/v1/files/preview"), resolvingAgainstBaseURL: false)
        var items = [URLQueryItem(name: "uri", value: uri)]
        if let startLine { items.append(URLQueryItem(name: "startLine", value: String(startLine))) }
        if let endLine { items.append(URLQueryItem(name: "endLine", value: String(endLine))) }
        components?.queryItems = items
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 10
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(FilePreviewResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func fetchTurnDiff(
        baseURL: URL,
        token: String?,
        conversationId: String,
        stepIndex: Int,
        fileUri: String
    ) async throws -> DiffDocumentResponse {
        let base = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "turns")
            .appending(path: String(stepIndex))
            .appending(path: "diff")
        var components = URLComponents(url: base, resolvingAgainstBaseURL: false)
        components?.queryItems = [URLQueryItem(name: "uri", value: fileUri)]
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 12
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(DiffDocumentResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func fetchStepDiff(
        baseURL: URL,
        token: String?,
        conversationId: String,
        stepIndex: Int,
        fileUri: String? = nil
    ) async throws -> DiffDocumentResponse {
        let base = baseURL
            .appending(path: "api/v1/conversations")
            .appending(path: conversationId)
            .appending(path: "steps")
            .appending(path: String(stepIndex))
            .appending(path: "diff")
        var components = URLComponents(url: base, resolvingAgainstBaseURL: false)
        if let fileUri, !fileUri.isEmpty {
            components?.queryItems = [URLQueryItem(name: "uri", value: fileUri)]
        }
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 12
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(DiffDocumentResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func fetchMedia(
        baseURL: URL,
        token: String?,
        uri: String,
        maxDim: Int? = nil,
        quality: Int? = nil
    ) async throws -> Data {
        try await fetchMediaData(
            baseURL: baseURL,
            token: token,
            uri: uri,
            maxDim: maxDim,
            quality: quality
        )
    }

    func fetchMediaData(
        baseURL: URL,
        token: String?,
        uri: String,
        maxDim: Int? = nil,
        quality: Int? = nil
    ) async throws -> Data {
        if let directURL = URL(string: uri),
           let scheme = directURL.scheme?.lowercased(),
           scheme == "http" || scheme == "https" {
            var request = URLRequest(url: directURL)
            request.httpMethod = "GET"
            request.timeoutInterval = 15
            let (data, response) = try await perform(request)
            try validateHTTP(response: response, data: data)
            return data
        }
        var components = URLComponents(url: baseURL.appending(path: "api/v1/media"), resolvingAgainstBaseURL: false)
        var queryItems = [URLQueryItem(name: "uri", value: uri)]
        if let maxDim, maxDim > 0 {
            queryItems.append(URLQueryItem(name: "maxDim", value: String(maxDim)))
        }
        if let quality, quality > 0 {
            queryItems.append(URLQueryItem(name: "quality", value: String(quality)))
        }
        components?.queryItems = queryItems
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 15
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        return data
    }

    // MARK: - Projects & Remote Filesystem

    func fetchProjects(
        baseURL: URL,
        token: String?,
        includeSidecars: Bool = false,
        includeArchived: Bool = true,
        force: Bool = false
    ) async throws -> ProjectsResponse {
        var components = URLComponents(url: baseURL.appending(path: "api/v1/projects"), resolvingAgainstBaseURL: false)
        components?.queryItems = [
            URLQueryItem(name: "includeSidecars", value: includeSidecars ? "1" : "0"),
            URLQueryItem(name: "includeArchived", value: includeArchived ? "1" : "0"),
            URLQueryItem(name: "force", value: force ? "1" : "0")
        ]
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 14
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.setValue("gzip, deflate", forHTTPHeaderField: "Accept-Encoding")
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(ProjectsResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func createProject(
        baseURL: URL,
        token: String?,
        name: String,
        folderPaths: [String],
        createDirectory: Bool
    ) async throws -> ProjectSummary {
        let url = baseURL.appending(path: "api/v1/projects")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 12
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(
            CreateProjectRequest(name: name, folderPaths: folderPaths, createDirectory: createDirectory)
        )

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(ProjectSummary.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func updateProject(
        baseURL: URL,
        token: String?,
        projectId: String,
        name: String? = nil,
        folderPaths: [String]? = nil,
        archived: Bool? = nil
    ) async throws -> ProjectSummary {
        let url = baseURL
            .appending(path: "api/v1/projects")
            .appending(path: projectId)
            .appending(path: "update")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 12
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(
            UpdateProjectRequest(name: name, folderPaths: folderPaths, archived: archived)
        )

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(ProjectSummary.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func deleteProject(
        baseURL: URL,
        token: String?,
        projectId: String
    ) async throws -> DeleteProjectResponse {
        let url = baseURL
            .appending(path: "api/v1/projects")
            .appending(path: projectId)
            .appending(path: "delete")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 12
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = Data("{}".utf8)
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(DeleteProjectResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func browseRemoteDirectory(
        baseURL: URL,
        token: String?,
        path: String? = nil,
        dirsOnly: Bool = false,
        showHidden: Bool = false
    ) async throws -> FsBrowseResponse {
        var components = URLComponents(url: baseURL.appending(path: "api/v1/fs/browse"), resolvingAgainstBaseURL: false)
        var items: [URLQueryItem] = [
            URLQueryItem(name: "dirsOnly", value: dirsOnly ? "1" : "0"),
            URLQueryItem(name: "showHidden", value: showHidden ? "1" : "0")
        ]
        if let path, !path.isEmpty {
            items.insert(URLQueryItem(name: "path", value: path), at: 0)
        }
        components?.queryItems = items
        guard let url = components?.url else {
            throw AntigravityAPIError.invalidEndpoint
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 12
        request.cachePolicy = .reloadIgnoringLocalCacheData
        applyAuthHeaders(to: &request, token: token)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(FsBrowseResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    func createRemoteDirectory(
        baseURL: URL,
        token: String?,
        parentPath: String,
        name: String
    ) async throws -> FsMkdirResponse {
        let url = baseURL.appending(path: "api/v1/fs/mkdir")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 12
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(FsMkdirRequest(parentPath: parentPath, name: name))

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        do {
            return try decoder.decode(FsMkdirResponse.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    // MARK: - Connect-RPC Transport

    private func callRPC<Req: Encodable, Res: Decodable>(
        baseURL: URL,
        method: String,
        token: String?,
        body: Req,
        timeout: TimeInterval = 14
    ) async throws -> Res {
        let endpoint = baseURL
            .appending(path: "product.v1.ConversationService")
            .appending(path: method)
        var request = URLRequest(url: endpoint)
        request.httpMethod = "POST"
        request.timeoutInterval = timeout
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("gzip, deflate", forHTTPHeaderField: "Accept-Encoding")
        request.setValue("1", forHTTPHeaderField: "Connect-Protocol-Version")
        applyAuthHeaders(to: &request, token: token)
        request.httpBody = try encoder.encode(body)

        let (data, response) = try await perform(request)
        try validateHTTP(response: response, data: data)
        if data.isEmpty, let empty = try? decoder.decode(Res.self, from: Data("{}".utf8)) {
            return empty
        }
        do {
            return try decoder.decode(Res.self, from: data)
        } catch {
            throw AntigravityAPIError.decodingFailed(error.localizedDescription)
        }
    }

    private func applyAuthHeaders(to request: inout URLRequest, token: String?) {
        guard let token = token?.trimmingCharacters(in: .whitespacesAndNewlines), !token.isEmpty else {
            return
        }
        request.setValue(token, forHTTPHeaderField: "x-antigravity-csrf-token")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
    }

    private static let asciiHeaderAllowed = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._~-")

    private static func percentEncodeASCIIHeaderToken(_ raw: String) -> String {
        raw.addingPercentEncoding(withAllowedCharacters: asciiHeaderAllowed) ?? raw
    }

    /// 对大响应（如 /messages）增加防 HTTP/2 僵死复用连接的干净会话重试机制
    private func performResilientDataRequest(_ request: URLRequest) async throws -> (Data, URLResponse) {
        do {
            return try await perform(request)
        } catch is CancellationError {
            throw CancellationError()
        } catch let apiErr as AntigravityAPIError {
            guard case .networkFailure = apiErr else { throw apiErr }
            try Task.checkCancellation()
            let freshConfig = URLSessionConfiguration.ephemeral
            freshConfig.urlCache = nil
            freshConfig.requestCachePolicy = .reloadIgnoringLocalCacheData
            freshConfig.timeoutIntervalForRequest = max(20, request.timeoutInterval)
            freshConfig.timeoutIntervalForResource = 60
            freshConfig.waitsForConnectivity = false
            freshConfig.allowsExpensiveNetworkAccess = true
            freshConfig.allowsConstrainedNetworkAccess = true
            let freshSession = URLSession(configuration: freshConfig)
            defer { freshSession.finishTasksAndInvalidate() }
            var retryReq = request
            retryReq.cachePolicy = .reloadIgnoringLocalCacheData
            do {
                return try await freshSession.data(for: retryReq)
            } catch is CancellationError {
                throw CancellationError()
            } catch let urlErr as URLError where urlErr.code == .cancelled && Task.isCancelled {
                throw CancellationError()
            } catch {
                throw AntigravityAPIError.networkFailure(error.localizedDescription)
            }
        }
    }

    private func perform(_ request: URLRequest) async throws -> (Data, URLResponse) {
        do {
            return try await session.data(for: request)
        } catch is CancellationError {
            throw CancellationError()
        } catch let urlErr as URLError where urlErr.code == .cancelled && Task.isCancelled {
            throw CancellationError()
        } catch {
            throw AntigravityAPIError.networkFailure(error.localizedDescription)
        }
    }

    private func validateHTTP(response: URLResponse, data: Data) throws {
        guard let http = response as? HTTPURLResponse else {
            throw AntigravityAPIError.networkFailure("无效的服务器响应")
        }
        guard (200...299).contains(http.statusCode) else {
            let detail = String(data: data.prefix(260), encoding: .utf8) ?? ""
            throw AntigravityAPIError.httpStatus(http.statusCode, detail)
        }
    }
}
