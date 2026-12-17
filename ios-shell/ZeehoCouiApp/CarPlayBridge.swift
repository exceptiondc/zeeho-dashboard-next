import Foundation
import UIKit
import ZeehoCoui

/// Kotlin/Native adapter for the real CarPlaySessionController facade.
/// The controller owns the verified accessory, RTSP session, and H264Surface preview.
final class NativeCarPlayDelegate: NSObject, IosCarPlayDelegate {
    static let shared = NativeCarPlayDelegate()

    private let controller = CarPlaySessionController.shared

    var previewView: UIView { controller.previewView }
    var onState: ((String, String) -> Void)?
    var onLog: ((String) -> Void)?

    private override init() {
        super.init()
        controller.onState = { [weak self] phase, message in
            self?.onState?(phase.rawValue, message)
        }
        controller.onLog = { [weak self] message in
            self?.onLog?(message)
        }
    }

    @discardableResult
    func start(options: [String: String]) -> Bool {
        controller.start(options: options)
    }

    @discardableResult
    func stop() -> Bool {
        controller.stop()
    }

    @discardableResult
    func action(_ action: String) -> Bool {
        controller.action(action)
    }
}
