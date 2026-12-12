import Foundation
import Network
import Observation

@MainActor
@Observable
final class NetworkMonitor {
    private(set) var isConnected: Bool = true
    private(set) var interfaceDescription: String = "在线"
    private(set) var changeToken: Int = 0

    private let monitor = NWPathMonitor()
    private let queue = DispatchQueue(label: "com.antigravity.remote.network-monitor")

    init() {
        monitor.pathUpdateHandler = { [weak self] path in
            let online = path.status == .satisfied
            let desc: String
            if !online {
                desc = "无网络"
            } else if path.usesInterfaceType(.wifi) {
                desc = "Wi-Fi"
            } else if path.usesInterfaceType(.cellular) {
                desc = "蜂窝网络"
            } else if path.usesInterfaceType(.wiredEthernet) {
                desc = "有线网络"
            } else {
                desc = "已联网"
            }

            Task { @MainActor [weak self] in
                guard let self else { return }
                let changed = self.isConnected != online || self.interfaceDescription != desc
                self.isConnected = online
                self.interfaceDescription = desc
                if changed {
                    self.changeToken += 1
                }
            }
        }
        monitor.start(queue: queue)
    }

    deinit {
        monitor.cancel()
    }
}
