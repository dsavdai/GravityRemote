import Foundation
import WatchKit

/// 手表专属语义化触觉反馈引擎（按场景克制触发，可随用户偏好关闭）
@MainActor
enum WatchHaptics {
    static var isEnabled: Bool = true

    static func tap() {
        guard isEnabled else { return }
        WKInterfaceDevice.current().play(.click)
    }

    static func crownDetent() {
        guard isEnabled else { return }
        WKInterfaceDevice.current().play(.click)
    }

    static func success() {
        guard isEnabled else { return }
        WKInterfaceDevice.current().play(.success)
    }

    static func notification() {
        guard isEnabled else { return }
        WKInterfaceDevice.current().play(.notification)
    }

    static func warning() {
        guard isEnabled else { return }
        WKInterfaceDevice.current().play(.directionUp)
    }

    static func failure() {
        guard isEnabled else { return }
        WKInterfaceDevice.current().play(.failure)
    }

    static func stop() {
        guard isEnabled else { return }
        WKInterfaceDevice.current().play(.stop)
    }
}
