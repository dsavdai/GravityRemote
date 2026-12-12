import Foundation

enum ConnectionHealth: Equatable, Sendable {
    case idle
    case connecting
    case connected(latencyMs: Int?)
    case reconnecting(attempt: Int)
    case offline(reason: String)

    var label: String {
        switch self {
        case .idle:
            return "未连接"
        case .connecting:
            return "连接中"
        case .connected(let ms):
            if let ms { return "已连接 · \(ms) 毫秒" }
            return "已连接"
        case .reconnecting(let attempt):
            return "重连中 (\(attempt))"
        case .offline:
            return "已断开"
        }
    }

    var isConnected: Bool {
        if case .connected = self { return true }
        return false
    }
}

struct HostProfile: Identifiable, Codable, Equatable, Hashable, Sendable {
    var id: UUID
    var name: String
    var baseURLString: String
    var remoteURLString: String?
    var useTLS: Bool
    var lastConnectedAt: Date?
    var isBonjourDiscovered: Bool
    var deviceSubtitle: String

    init(
        id: UUID = UUID(),
        name: String,
        baseURLString: String,
        remoteURLString: String? = nil,
        useTLS: Bool = false,
        lastConnectedAt: Date? = nil,
        isBonjourDiscovered: Bool = false,
        deviceSubtitle: String = "桌面主机"
    ) {
        self.id = id
        self.name = name
        self.baseURLString = baseURLString
        self.remoteURLString = remoteURLString
        self.useTLS = useTLS
        self.lastConnectedAt = lastConnectedAt
        self.isBonjourDiscovered = isBonjourDiscovered
        self.deviceSubtitle = deviceSubtitle
    }

    var normalizedBaseURL: URL? {
        Self.normalize(baseURLString, defaultHTTPS: useTLS)
    }

    var normalizedRemoteURL: URL? {
        guard let remoteURLString else { return nil }
        return Self.normalizeRemote(remoteURLString)
    }

    /// 供局域网/外网并发竞速探测的端点集合（包含无显式协议外网地址的反向协议兜底）
    var probeEndpoints: [(url: URL, isRemote: Bool)] {
        var list: [(url: URL, isRemote: Bool)] = []
        var seen: Set<String> = []

        func appendUnique(_ url: URL?, isRemote: Bool) {
            guard let url else { return }
            let key = url.absoluteString.lowercased()
            if seen.insert(key).inserted {
                list.append((url, isRemote))
            }
        }

        appendUnique(normalizedBaseURL, isRemote: false)
        appendUnique(normalizedRemoteURL, isRemote: true)

        if let rawRemote = remoteURLString?.trimmingCharacters(in: .whitespacesAndNewlines),
           !rawRemote.isEmpty,
           !rawRemote.hasPrefix("http://"),
           !rawRemote.hasPrefix("https://"),
           let primary = normalizedRemoteURL {
            let flippedScheme = primary.scheme == "https" ? "http" : "https"
            if var comps = URLComponents(url: primary, resolvingAgainstBaseURL: false) {
                comps.scheme = flippedScheme
                appendUnique(comps.url, isRemote: true)
            }
        }
        return list
    }

    var candidateURLs: [URL] {
        probeEndpoints.map(\.url)
    }

    /// 智能外网地址协议推断：
    /// - IPv4（如 Tailscale 100.x.x.x、公网 IP:端口）或带非 443 显式端口默认 http://
    /// - 纯域名无端口或 :443 默认 https://（适配 Cloudflare Tunnel / Nginx 反代）
    static func normalizeRemote(_ raw: String) -> URL? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !trimmed.isEmpty else { return nil }
        if trimmed.hasPrefix("http://") || trimmed.hasPrefix("https://") {
            return URL(string: trimmed)
        }
        let hostPart = trimmed.split(separator: "/").first.map(String.init) ?? trimmed
        let bareHost: String
        let explicitPort: Int?
        if let colonIdx = hostPart.lastIndex(of: ":"), !hostPart.contains("]") {
            bareHost = String(hostPart[..<colonIdx])
            explicitPort = Int(hostPart[hostPart.index(after: colonIdx)...])
        } else {
            bareHost = hostPart
            explicitPort = nil
        }

        let isIPv4 = Self.isIPv4Address(bareHost)
        let preferHTTPS: Bool
        if let port = explicitPort {
            preferHTTPS = (port == 443)
        } else {
            preferHTTPS = !isIPv4 && bareHost.contains(".")
        }
        return URL(string: (preferHTTPS ? "https://" : "http://") + trimmed)
    }

    static func normalize(_ raw: String, defaultHTTPS: Bool) -> URL? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !trimmed.isEmpty else { return nil }
        if trimmed.hasPrefix("http://") || trimmed.hasPrefix("https://") {
            return URL(string: trimmed)
        }
        let scheme = defaultHTTPS ? "https://" : "http://"
        return URL(string: scheme + trimmed)
    }

    private static func isIPv4Address(_ s: String) -> Bool {
        let parts = s.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 4 else { return false }
        return parts.allSatisfy { part in
            guard let n = Int(part), (0...255).contains(n) else { return false }
            return true
        }
    }

    var tokenKeychainAccount: String {
        "host.token.\(id.uuidString)"
    }
}

struct DiscoveredHost: Identifiable, Equatable, Hashable, Sendable {
    let id: String
    let name: String
    let host: String
    let port: Int
    let version: String?
    let tailscaleAddress: String?

    var addressString: String {
        "http://\(host):\(port)"
    }
}
