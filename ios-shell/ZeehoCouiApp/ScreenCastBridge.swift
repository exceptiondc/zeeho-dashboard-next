import Foundation
import ZeehoCoui
import ZeehoSystemShared
import ReplayKit
import UIKit

/// Host-side ReplayKit sender bridge for the shared ScreenCast page.
///
/// The picker is the system-owned UI. This bridge never synthesizes a tap or claims
/// that a broadcast is running before the sender/extension reports a shared state.
@objc public enum ScreenCastBridgeState: Int {
    case unavailable = 0
    case idle = 1
    case starting = 2
    case active = 3
    case paused = 4
    case stopping = 5
    case stopped = 6
    case failed = 7
}

@objc public protocol ScreenCastBridgeDelegate: AnyObject {
    func screenCastBridge(_ bridge: ScreenCastBridge, didChangeState state: ScreenCastBridgeState)
}

@objc(ScreenCastBridge)
public final class ScreenCastBridge: NSObject {
    public static let shared = ScreenCastBridge()

    public weak var delegate: ScreenCastBridgeDelegate?
    public let pickerView: RPSystemBroadcastPickerView

    private let stateKey = "zeehocoui.screen-cast.state.v1"
    private let commandKey = "zeehocoui.screen-cast.command.v1"
    private let extensionIdentifierKey = "ZeehoScreenCastExtensionBundleIdentifier"
    private let targetOverride: String?

    @objc public init(targetBundleIdentifier: String? = nil) {
        targetOverride = targetBundleIdentifier?.trimmingCharacters(in: .whitespacesAndNewlines)
        // A zero-sized RPSystemBroadcastPickerView often lays out its system button
        // outside the visible area and shows as a blank hole in the Compose host.
        let picker = RPSystemBroadcastPickerView(frame: CGRect(x: 0, y: 0, width: 56, height: 56))
        picker.autoresizingMask = []
        picker.backgroundColor = .clear
        picker.isOpaque = false
        picker.tintColor = .label
        pickerView = picker
        super.init()
        pickerView.showsMicrophoneButton = false
        pickerView.preferredExtension = resolvedTargetBundleIdentifier
        publishObservedState()
    }

    /// The sender bundle id is supplied by the host build configuration or Info.plist.
    /// An absent id means this app was built without the dedicated sender target.
    @objc public var resolvedTargetBundleIdentifier: String? {
        let value = targetOverride ?? Bundle.main.object(forInfoDictionaryKey: extensionIdentifierKey) as? String
        let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty ? nil : trimmed
    }

    @objc public var targetAvailable: Bool {
        guard resolvedTargetBundleIdentifier != nil else { return false }
        return AppGroup.resolve().available
    }

    /// Embed this view in the Compose/UIKit host. ReplayKit presents its own picker UI.
    @objc public func makePickerView() -> UIView { pickerView }

    /// Prepare the picker for the user gesture. This method deliberately does not tap it.
    @objc public func start() -> Bool {
        guard targetAvailable else {
            publish(.unavailable)
            return false
        }
        pickerView.preferredExtension = resolvedTargetBundleIdentifier
        publish(.starting)
        return true
    }

    /// Request the sender to stop through the App Group mailbox; the extension owns the stream.
    @objc public func stop() -> Bool {
        guard let defaults = sharedDefaults else {
            publish(.unavailable)
            return false
        }
        let command: [String: Any] = ["action": "stop", "createdAt": Date().timeIntervalSince1970]
        guard let data = try? JSONSerialization.data(withJSONObject: command) else { return false }
        defaults.set(data, forKey: commandKey)
        defaults.synchronize()
        publish(.stopping)
        return true
    }

    /// Read the extension-owned state from the dynamically resolved App Group.
    @objc public func status() -> ScreenCastBridgeState {
        guard targetAvailable else { return .unavailable }
        guard let raw = sharedDefaults?.string(forKey: stateKey),
              let value = State(rawValue: raw) else { return .idle }
        return value.bridgeState
    }

    @objc public func refreshStatus() { publishObservedState() }

    private enum State: String {
        case idle, starting, active, paused, stopping, stopped, failed
        var bridgeState: ScreenCastBridgeState {
            switch self {
            case .idle: return .idle
            case .starting: return .starting
            case .active: return .active
            case .paused: return .paused
            case .stopping: return .stopping
            case .stopped: return .stopped
            case .failed: return .failed
            }
        }
    }

    private var sharedDefaults: UserDefaults? {
        let resolution = AppGroup.resolve()
        guard resolution.available else { return nil }
        return UserDefaults(suiteName: resolution.identifier)
    }

    private func publishObservedState() {
        publish(status())
    }

    private func publish(_ state: ScreenCastBridgeState) {
        delegate?.screenCastBridge(self, didChangeState: state)
        NotificationCenter.default.post(name: .screenCastBridgeStateDidChange, object: self, userInfo: ["state": state.rawValue])
    }
}

public extension Notification.Name {
    static let screenCastBridgeStateDidChange = Notification.Name("ZeehoScreenCastBridgeStateDidChange")
}

/// Swift adapter exposed to Kotlin/Compose; the ReplayKit picker remains system-owned.
final class NativeScreenCastDelegate: IosScreenCastDelegate {
    static let shared = NativeScreenCastDelegate()
    private let bridge = ScreenCastBridge.shared

    override var pickerView: UIView { bridge.makePickerView() }
    override var targetAvailable: Bool { bridge.targetAvailable }
    override func start() -> Bool { bridge.start() }
    override func stop() -> Bool { bridge.stop() }
    override func status() -> Int32 { Int32(bridge.status().rawValue) }
}
