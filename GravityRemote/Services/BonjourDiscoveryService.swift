import Foundation
import Network
import Observation

@MainActor
@Observable
final class BonjourDiscoveryService {
    private(set) var discoveredHosts: [DiscoveredHost] = []
    private(set) var isScanning: Bool = false
    private(set) var lastError: String? = nil

    private var browser: NWBrowser?
    private var scanGeneration: Int = 0
    private var activeProbes: [String: NWConnection] = [:]
    private var activeProbeTokens: [String: UUID] = [:]
    private var probeTimeouts: [String: Task<Void, Never>] = [:]
    private var lastTxtSignatureByName: [String: String] = [:]
    private let queue = DispatchQueue(label: "com.antigravity.remote.bonjour")

    func startScanning() {
        stopScanning()
        lastError = nil
        isScanning = true
        scanGeneration &+= 1
        let gen = scanGeneration

        let parameters = NWParameters()
        parameters.includePeerToPeer = true
        let descriptor = NWBrowser.Descriptor.bonjourWithTXTRecord(type: "_antigravity._tcp", domain: "local.")
        let newBrowser = NWBrowser(for: descriptor, using: parameters)

        newBrowser.stateUpdateHandler = { [weak self] state in
            let stateKind: Int
            let errText: String?
            switch state {
            case .ready:
                stateKind = 1
                errText = nil
            case .failed(let err):
                stateKind = 2
                errText = err.localizedDescription
            case .cancelled:
                stateKind = 3
                errText = nil
            case .waiting(let err):
                stateKind = 4
                errText = err.localizedDescription
            default:
                stateKind = 0
                errText = nil
            }
            Task { @MainActor [weak self] in
                guard let self, self.scanGeneration == gen else { return }
                switch stateKind {
                case 1:
                    self.isScanning = true
                    self.lastError = nil
                case 2:
                    self.lastError = "局域网扫描失败：\(errText ?? "未知错误")"
                    self.stopScanning()
                case 3:
                    self.isScanning = false
                case 4:
                    self.lastError = "等待本地网络权限或局域网就绪：\(errText ?? "")"
                default:
                    break
                }
            }
        }

        newBrowser.browseResultsChangedHandler = { [weak self] results, _ in
            let entries: [(name: String, endpoint: NWEndpoint, version: String?, lanIP: String?, tsIP: String?)] = results.compactMap { result in
                guard case .service(let name, _, _, _) = result.endpoint else { return nil }
                var version: String?
                var lanIP: String?
                var tsIP: String?
                if case .bonjour(let txtRecord) = result.metadata {
                    version = txtRecord["version"]
                    lanIP = txtRecord["lan"]
                    tsIP = txtRecord["ts"]
                }
                return (name: name, endpoint: result.endpoint, version: version, lanIP: lanIP, tsIP: tsIP)
            }

            Task { @MainActor [weak self] in
                guard let self, self.scanGeneration == gen else { return }
                self.reconcile(entries: entries)
            }
        }

        newBrowser.start(queue: queue)
        browser = newBrowser
    }

    func stopScanning() {
        scanGeneration &+= 1
        browser?.stateUpdateHandler = nil
        browser?.browseResultsChangedHandler = nil
        browser?.cancel()
        browser = nil
        for task in probeTimeouts.values {
            task.cancel()
        }
        probeTimeouts.removeAll()
        for conn in activeProbes.values {
            conn.stateUpdateHandler = nil
            conn.cancel()
        }
        activeProbes.removeAll()
        activeProbeTokens.removeAll()
        lastTxtSignatureByName.removeAll()
        isScanning = false
    }

    private func reconcile(entries: [(name: String, endpoint: NWEndpoint, version: String?, lanIP: String?, tsIP: String?)]) {
        let activeNames = Set(entries.map(\.name))
        discoveredHosts.removeAll { !activeNames.contains($0.name) }
        for key in lastTxtSignatureByName.keys where !activeNames.contains(key) {
            lastTxtSignatureByName.removeValue(forKey: key)
        }

        for key in Array(activeProbes.keys) where !activeNames.contains(key) {
            cancelProbe(for: key)
        }

        for entry in entries {
            let sig = "\(entry.version ?? "")|\(entry.lanIP ?? "")|\(entry.tsIP ?? "")"
            let prevSig = lastTxtSignatureByName[entry.name]
            let txtChanged = (prevSig != nil && prevSig != sig)
            lastTxtSignatureByName[entry.name] = sig

            if let existingIdx = discoveredHosts.firstIndex(where: { $0.name == entry.name }) {
                guard txtChanged else { continue }
                let cur = discoveredHosts[existingIdx]
                let updatedHost = (entry.lanIP?.isEmpty == false) ? (entry.lanIP ?? cur.host) : cur.host
                let tsAddress = entry.tsIP.flatMap { $0.isEmpty ? nil : "http://\($0):\(cur.port)" }
                discoveredHosts[existingIdx] = DiscoveredHost(
                    id: "\(updatedHost):\(cur.port)",
                    name: entry.name,
                    host: updatedHost,
                    port: cur.port,
                    version: entry.version ?? cur.version,
                    tailscaleAddress: tsAddress ?? cur.tailscaleAddress
                )
                continue
            }

            if activeProbes[entry.name] != nil {
                if txtChanged {
                    cancelProbe(for: entry.name)
                } else {
                    continue
                }
            }
            resolve(name: entry.name, endpoint: entry.endpoint, version: entry.version, lanIP: entry.lanIP, tsIP: entry.tsIP)
        }
    }

    private func cancelProbe(for name: String) {
        probeTimeouts[name]?.cancel()
        probeTimeouts.removeValue(forKey: name)
        activeProbeTokens.removeValue(forKey: name)
        if let conn = activeProbes.removeValue(forKey: name) {
            conn.stateUpdateHandler = nil
            conn.cancel()
        }
    }

    private func resolve(name: String, endpoint: NWEndpoint, version: String?, lanIP: String?, tsIP: String?) {
        let probeToken = UUID()
        let connection = NWConnection(to: endpoint, using: .tcp)
        activeProbes[name] = connection
        activeProbeTokens[name] = probeToken

        probeTimeouts[name]?.cancel()
        probeTimeouts[name] = Task { [weak self] in
            try? await Task.sleep(for: .seconds(5))
            guard !Task.isCancelled, let self else { return }
            guard self.activeProbeTokens[name] == probeToken else { return }
            self.cancelProbe(for: name)
            // 超时但 TXT 里已有 LAN IP 时仍可回退展示，避免完全丢失
            if let lanIP, !lanIP.isEmpty {
                let tsAddress = tsIP.flatMap { $0.isEmpty ? nil : "http://\($0):8765" }
                let item = DiscoveredHost(
                    id: "\(lanIP):8765",
                    name: name,
                    host: lanIP,
                    port: 8765,
                    version: version,
                    tailscaleAddress: tsAddress
                )
                if let idx = self.discoveredHosts.firstIndex(where: { $0.name == name || $0.id == item.id }) {
                    self.discoveredHosts[idx] = item
                } else {
                    self.discoveredHosts.append(item)
                }
            }
        }

        connection.stateUpdateHandler = { [weak self, weak connection] state in
            guard let connection else { return }
            switch state {
            case .ready:
                let resolved: (host: String, port: Int)?
                if let remoteEndpoint = connection.currentPath?.remoteEndpoint,
                   case .hostPort(let host, let port) = remoteEndpoint {
                    let rawHost = Self.cleanHostString(host)
                    let portInt = Int(port.rawValue)
                    let preferredHost = Self.selectBestHost(resolved: rawHost, txtLan: lanIP)
                    resolved = (preferredHost, portInt)
                } else if let lanIP, !lanIP.isEmpty {
                    resolved = (lanIP, 8765)
                } else {
                    resolved = nil
                }
                connection.stateUpdateHandler = nil
                connection.cancel()

                Task { @MainActor [weak self] in
                    guard let self, self.activeProbeTokens[name] == probeToken else { return }
                    self.probeTimeouts[name]?.cancel()
                    self.probeTimeouts.removeValue(forKey: name)
                    self.activeProbeTokens.removeValue(forKey: name)
                    self.activeProbes.removeValue(forKey: name)
                    if let resolved, !resolved.host.isEmpty, resolved.port > 0 {
                        let tsAddress = tsIP.flatMap { $0.isEmpty ? nil : "http://\($0):\(resolved.port)" }
                        let item = DiscoveredHost(
                            id: "\(resolved.host):\(resolved.port)",
                            name: name,
                            host: resolved.host,
                            port: resolved.port,
                            version: version,
                            tailscaleAddress: tsAddress
                        )
                        if let idx = self.discoveredHosts.firstIndex(where: { $0.name == name || $0.id == item.id }) {
                            self.discoveredHosts[idx] = item
                        } else {
                            self.discoveredHosts.append(item)
                        }
                    }
                }

            case .failed, .cancelled:
                Task { @MainActor [weak self] in
                    guard let self, self.activeProbeTokens[name] == probeToken else { return }
                    self.probeTimeouts[name]?.cancel()
                    self.probeTimeouts.removeValue(forKey: name)
                    self.activeProbeTokens.removeValue(forKey: name)
                    self.activeProbes.removeValue(forKey: name)
                }

            default:
                break
            }
        }

        connection.start(queue: queue)
    }

    nonisolated private static func selectBestHost(resolved: String, txtLan: String?) -> String {
        if let txtLan, !txtLan.isEmpty, (resolved.isEmpty || resolved.hasPrefix("169.254.") || resolved.contains("fe80:") || resolved.contains(":")) {
            return txtLan
        }
        return resolved
    }

    nonisolated private static func cleanHostString(_ host: NWEndpoint.Host) -> String {
        switch host {
        case .ipv4(let addr):
            return "\(addr)".components(separatedBy: "%").first ?? "\(addr)"
        case .ipv6(let addr):
            let raw = "\(addr)".components(separatedBy: "%").first ?? "\(addr)"
            return "[\(raw)]"
        case .name(let hostname, _):
            return hostname.trimmingCharacters(in: CharacterSet(charactersIn: "."))
        @unknown default:
            return ""
        }
    }
}
