import Foundation
#if canImport(WatchConnectivity)
import WatchConnectivity
#endif

/// watchOS 端 WatchConnectivity 接收与按需同步引擎
/// 直接共享 iOS 端 `WatchSyncBridge.swift` 定义的 `WatchSyncProtocol` 与 `WatchSyncPayload`，保证双端线协议 100% 一致
final class WatchConnectivityReceiver: NSObject, @unchecked Sendable {
    static let shared = WatchConnectivityReceiver()

    private let lock = NSLock()
    private var onPayloadReceived: (@Sendable (WatchSyncPayload) -> Void)?

    private override init() {
        super.init()
    }

    var isCompanionReachable: Bool {
        #if canImport(WatchConnectivity)
        guard WCSession.isSupported() else { return false }
        return WCSession.default.isReachable
        #else
        return false
        #endif
    }

    func activate(onReceive: @escaping @Sendable (WatchSyncPayload) -> Void) {
        lock.lock()
        onPayloadReceived = onReceive
        lock.unlock()

        #if canImport(WatchConnectivity)
        guard WCSession.isSupported() else { return }
        let session = WCSession.default
        session.delegate = self
        session.activate()

        let existing = session.receivedApplicationContext
        if !existing.isEmpty {
            handleIncomingDictionary(existing)
        }
        #endif
    }

    /// 主动向已配对 iPhone 请求一次最新主机与令牌快照
    func requestSyncFromPhone(completion: @escaping @Sendable (Bool, String) -> Void) {
        #if canImport(WatchConnectivity)
        guard WCSession.isSupported() else {
            completion(false, "当前设备不支持 iPhone 同步")
            return
        }
        let session = WCSession.default
        if session.activationState != .activated {
            session.activate()
        }

        if !session.receivedApplicationContext.isEmpty {
            _ = handleIncomingDictionary(session.receivedApplicationContext)
        }

        guard session.isReachable else {
            if !session.receivedApplicationContext.isEmpty {
                completion(true, "已应用上次从 iPhone 同步的配置")
            } else {
                completion(false, "iPhone 暂未连通，请打开手机端或在手表直接配对")
            }
            return
        }

        session.sendMessage(
            [WatchSyncProtocol.actionKey: WatchSyncProtocol.requestSyncAction],
            replyHandler: { [weak self] reply in
                if self?.handleIncomingDictionary(reply) == true {
                    completion(true, "已从 iPhone 同步主机与配置")
                } else {
                    completion(false, "iPhone 暂未返回配置数据")
                }
            },
            errorHandler: { error in
                completion(false, "同步失败：\(error.localizedDescription)")
            }
        )
        #else
        completion(false, "当前环境不支持 WatchConnectivity")
        #endif
    }

    @discardableResult
    private func handleIncomingDictionary(_ dict: [String: Any]) -> Bool {
        guard let payload = WatchSyncPayload.decode(from: dict) else {
            return false
        }
        lock.lock()
        let callback = onPayloadReceived
        lock.unlock()
        callback?(payload)
        return true
    }
}

#if canImport(WatchConnectivity)
extension WatchConnectivityReceiver: WCSessionDelegate {
    nonisolated func session(
        _ session: WCSession,
        activationDidCompleteWith activationState: WCSessionActivationState,
        error: Error?
    ) {
        if activationState == .activated, !session.receivedApplicationContext.isEmpty {
            _ = handleIncomingDictionary(session.receivedApplicationContext)
        }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext applicationContext: [String: Any]) {
        _ = handleIncomingDictionary(applicationContext)
    }

    nonisolated func session(_ session: WCSession, didReceiveUserInfo userInfo: [String: Any] = [:]) {
        _ = handleIncomingDictionary(userInfo)
    }

    nonisolated func session(_ session: WCSession, didReceiveMessage message: [String: Any]) {
        _ = handleIncomingDictionary(message)
    }
}
#endif
