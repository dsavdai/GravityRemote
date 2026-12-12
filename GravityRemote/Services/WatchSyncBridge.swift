import Foundation

#if canImport(WatchConnectivity)
import WatchConnectivity
import os

// MARK: - Shared WatchConnectivity Sync Wire Protocol

enum WatchSyncProtocol {
    static let payloadKey = "antigravity.watchSync.payload.v1"
    static let updatedAtKey = "updatedAt"
    static let actionKey = "action"
    static let requestSyncAction = "requestSync"
    static let okKey = "ok"
}

struct WatchSyncHostSnapshot: Codable, Equatable, Sendable {
    var id: UUID
    var name: String
    var baseURLString: String
    var remoteURLString: String?
    var useTLS: Bool
    var isBonjourDiscovered: Bool
    var deviceSubtitle: String
    var token: String

    init(host: HostProfile, token: String) {
        self.id = host.id
        self.name = host.name
        self.baseURLString = host.baseURLString
        self.remoteURLString = host.remoteURLString
        self.useTLS = host.useTLS
        self.isBonjourDiscovered = host.isBonjourDiscovered
        self.deviceSubtitle = host.deviceSubtitle
        self.token = token
    }

    func toHostProfile() -> HostProfile {
        HostProfile(
            id: id,
            name: name,
            baseURLString: baseURLString,
            remoteURLString: remoteURLString,
            useTLS: useTLS,
            lastConnectedAt: nil,
            isBonjourDiscovered: isBonjourDiscovered,
            deviceSubtitle: deviceSubtitle
        )
    }
}

struct WatchSyncPreferencesSnapshot: Codable, Equatable, Sendable {
    var defaultModel: String
    var defaultThinkingEffort: Int
    var defaultOrchestratorPlanner: String
    var permissionPreset: String
    var glassStyle: String

    init(preferences: AppPreferences) {
        self.defaultModel = preferences.defaultModel.rawValue
        self.defaultThinkingEffort = preferences.defaultEffort.rawValue
        self.defaultOrchestratorPlanner = preferences.defaultOrchestratorPlanner.rawValue
        self.permissionPreset = preferences.permissionPreset.rawValue
        self.glassStyle = preferences.glassMaterial.rawValue
    }
}

struct WatchSyncPayload: Codable, Equatable, Sendable {
    var version: Int = 1
    var updatedAt: TimeInterval
    var selectedHostId: UUID?
    var hosts: [WatchSyncHostSnapshot]
    var preferences: WatchSyncPreferencesSnapshot

    static func decode(from dictionary: [String: Any]) -> WatchSyncPayload? {
        guard let data = dictionary[WatchSyncProtocol.payloadKey] as? Data else {
            return nil
        }
        return try? JSONDecoder().decode(WatchSyncPayload.self, from: data)
    }
}

// MARK: - iOS WatchConnectivity Push & Request-Response Bridge

#if os(iOS)
/// iOS 端 WatchConnectivity 自动同步桥：
/// - 将主机列表、选中主机 ID、各主机 Keychain Token 及核心偏好打包通过 `updateApplicationContext` 推送至 Apple Watch
/// - 响应手表主动发来的 `requestSync` `sendMessage` 请求，立即回传最新配置快照
/// - 无配对手表或未安装 Watch App 时全程静默跳过，零侵入
final class WatchSyncBridge: NSObject, @unchecked Sendable {
    static let shared = WatchSyncBridge()

    private struct LockedState: Sendable {
        var latestPayloadData: Data?
        var latestUpdatedAt: TimeInterval = 0
        var lastPushedDigest: Data?
        var isActivated: Bool = false
    }

    private let stateLock = OSAllocatedUnfairLock(initialState: LockedState())

    private override init() {
        super.init()
    }

    @MainActor
    var watchPairStatusLabel: String {
        guard WCSession.isSupported() else { return "不支持" }
        let session = WCSession.default
        guard session.activationState == .activated else { return "初始化中" }
        if !session.isPaired { return "未配对 Apple Watch" }
        if !session.isWatchAppInstalled { return "手表端未安装" }
        return session.isReachable ? "已连接" : "已配对"
    }

    @MainActor
    func activate() {
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        if session.delegate !== self {
            session.delegate = self
        }
        if session.activationState != .activated {
            session.activate()
        } else {
            stateLock.withLock { $0.isActivated = true }
            pushCachedContextIfEligible(force: false)
        }
    }

    @MainActor
    func pushSnapshot(
        hosts: [HostProfile],
        selectedHostId: UUID?,
        preferences: AppPreferences,
        tokenProvider: ((HostProfile) -> String)? = nil,
        force: Bool = false
    ) {
        let hostItems = hosts.map { host in
            let tok = tokenProvider?(host) ?? (KeychainStore.load(for: host.tokenKeychainAccount) ?? "")
            return WatchSyncHostSnapshot(host: host, token: tok)
        }
        let now = Date().timeIntervalSince1970
        let payload = WatchSyncPayload(
            version: 1,
            updatedAt: now,
            selectedHostId: selectedHostId,
            hosts: hostItems,
            preferences: WatchSyncPreferencesSnapshot(preferences: preferences)
        )
        // 用于去重的稳定内容摘要（忽略 updatedAt 时间戳差异）
        let comparablePayload = WatchSyncPayload(
            version: 1,
            updatedAt: 0,
            selectedHostId: selectedHostId,
            hosts: hostItems,
            preferences: WatchSyncPreferencesSnapshot(preferences: preferences)
        )

        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let encoded = try? encoder.encode(payload),
              let digest = try? encoder.encode(comparablePayload) else {
            return
        }

        let shouldPush: Bool = stateLock.withLock { state in
            let changed = (state.lastPushedDigest != digest)
            state.latestPayloadData = encoded
            state.latestUpdatedAt = now
            return force || changed
        }

        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        if session.delegate !== self {
            session.delegate = self
            session.activate()
        } else if session.activationState == .notActivated {
            session.activate()
        }

        if shouldPush {
            pushCachedContextIfEligible(force: force, pendingDigest: digest)
        }
    }

    private func pushCachedContextIfEligible(force: Bool, pendingDigest: Data? = nil) {
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        guard session.activationState == .activated,
              session.isPaired,
              session.isWatchAppInstalled else {
            return
        }

        let snapshot: (data: Data, updatedAt: TimeInterval)? = stateLock.withLock { state in
            guard let data = state.latestPayloadData else { return nil }
            if !force, let pendingDigest, state.lastPushedDigest == pendingDigest {
                return nil
            }
            return (data, state.latestUpdatedAt)
        }
        guard let snapshot else { return }

        let context: [String: Any] = [
            WatchSyncProtocol.payloadKey: snapshot.data,
            WatchSyncProtocol.updatedAtKey: snapshot.updatedAt
        ]
        do {
            try session.updateApplicationContext(context)
            if let pendingDigest {
                stateLock.withLock { $0.lastPushedDigest = pendingDigest }
            }
        } catch {
            // 手表暂不可达或蓝牙栈忙时静默保留缓存，待激活/状态变更或手表主动 requestSync 时补推
        }
    }
}

extension WatchSyncBridge: WCSessionDelegate {
    nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: Error?
    ) {
        let activated = (activationState == .activated && error == nil)
        stateLock.withLock { $0.isActivated = activated }
        if activated {
            pushCachedContextIfEligible(force: true)
        }
    }

    nonisolated func sessionDidBecomeInactive(_ session: WCSession) {}

    nonisolated func sessionDidDeactivate(_ session: WCSession) {
        stateLock.withLock { $0.isActivated = false }
        session.activate()
    }

    nonisolated func sessionWatchStateDidChange(_ session: WCSession) {
        if session.activationState == .activated && session.isPaired && session.isWatchAppInstalled {
            pushCachedContextIfEligible(force: true)
        }
    }

    nonisolated func session(
        _ session: WCSession,
        didReceiveMessage message: [String: Any],
        replyHandler: @escaping ([String: Any]) -> Void
    ) {
        let action = message[WatchSyncProtocol.actionKey] as? String
        let isRequestSync = (action == WatchSyncProtocol.requestSyncAction) || (message[WatchSyncProtocol.requestSyncAction] != nil)
        guard isRequestSync else {
            replyHandler([WatchSyncProtocol.okKey: false])
            return
        }

        let snapshot: (data: Data, updatedAt: TimeInterval)? = stateLock.withLock { state in
            guard let data = state.latestPayloadData else { return nil }
            return (data, state.latestUpdatedAt)
        }

        if let snapshot {
            replyHandler([
                WatchSyncProtocol.okKey: true,
                WatchSyncProtocol.payloadKey: snapshot.data,
                WatchSyncProtocol.updatedAtKey: snapshot.updatedAt
            ])
            pushCachedContextIfEligible(force: true)
        } else {
            replyHandler([WatchSyncProtocol.okKey: false])
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        let action = message[WatchSyncProtocol.actionKey] as? String
        if action == WatchSyncProtocol.requestSyncAction || message[WatchSyncProtocol.requestSyncAction] != nil {
            pushCachedContextIfEligible(force: true)
        }
    }
}
#endif
#endif
