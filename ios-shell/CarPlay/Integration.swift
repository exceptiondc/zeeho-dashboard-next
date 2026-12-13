import CoreFoundation
import UIKit
import ZeehoCoui

struct CarPlayPanelTheme {
    let dark: Bool
    private let colors: [String: UIColor]

    init?(argument: Any) {
        guard let payload = argument as? [String: Any], payload.count == 2,
              let mode = payload["dark"] as? NSNumber, CFGetTypeID(mode) == CFBooleanGetTypeID(),
              let values = payload["colors"] as? [String: String],
              Set(values.keys) == ["page", "surface", "inset", "text", "muted", "primary"] else { return nil }
        var colors: [String: UIColor] = [:]
        for (key, hex) in values {
            guard hex.utf8.count == 7, hex.first == "#",
                  hex.dropFirst().utf8.allSatisfy({ (48...57).contains($0) || (65...70).contains($0) || (97...102).contains($0) }),
                  let rgb = UInt32(hex.dropFirst(), radix: 16) else { return nil }
            colors[key] = Self.color(rgb)
        }
        self.dark = mode.boolValue
        self.colors = colors
    }

    init(dark: Bool) {
        self.dark = dark
        self.colors = [:]
    }

    var page: UIColor { color("page", 0xF3EDF7, 0x141218) }
    var surface: UIColor { color("surface", 0xFFFFFF, 0x1D1B20) }
    var inset: UIColor { color("inset", 0xECE6F0, 0x36343B) }
    var text: UIColor { color("text", 0x1D1B20, 0xE6E0E9) }
    var muted: UIColor { color("muted", 0x49454F, 0xCAC4D0) }
    var primary: UIColor { color("primary", 0x7457B8, 0xCFBDF7) }
    var onPrimary: UIColor {
        var luminance: CGFloat = 0
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        if primary.getRed(&r, green: &g, blue: &b, alpha: &a) {
            luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        return luminance > 0.58 ? .black : .white
    }
    var primaryContainer: UIColor { color("primaryContainer", 0xE7DDFF, 0x4B3A80) }
    var onPrimaryContainer: UIColor { color("onPrimaryContainer", 0x452D7A, 0xE7DDFF) }
    var success: UIColor { color("success", 0x2E7D32, 0x81C784) }
    var warning: UIColor { color("warning", 0xB26A00, 0xFFB74D) }
    var danger: UIColor { color("danger", 0xB3261E, 0xF2B8B5) }

    private func color(_ key: String, _ light: UInt32, _ night: UInt32) -> UIColor {
        colors[key] ?? Self.color(dark ? night : light)
    }

    private static func color(_ rgb: UInt32) -> UIColor {
        UIColor(red: CGFloat(rgb >> 16) / 255, green: CGFloat((rgb >> 8) & 255) / 255,
                blue: CGFloat(rgb & 255) / 255, alpha: 1)
    }

    func styleNavigation(_ navigation: UINavigationController) {
        let appearance = UINavigationBarAppearance()
        appearance.configureWithOpaqueBackground()
        appearance.backgroundColor = page
        appearance.shadowColor = .clear
        appearance.titleTextAttributes = [.foregroundColor: text]
        let bar = navigation.navigationBar
        bar.barStyle = dark ? .black : .default
        bar.standardAppearance = appearance
        bar.scrollEdgeAppearance = appearance
        bar.compactAppearance = appearance
        navigation.view.tintColor = primary
        navigation.view.backgroundColor = page
    }
}

@available(iOS 16.0, *)
final class IosCarPlayPresenter: NSObject, IosCarPlayDelegate {
    weak var owner: UIViewController?
    private weak var navigation: UINavigationController?
    private var theme: CarPlayPanelTheme?

    func activate() {
        AppAutoStartCoordinator.shared.attach(
            onStart: { [weak self] reason in self?.present(startReason: reason) },
            onStop: { [weak self] reason in self?.close(reason: reason) }
        )
        AppAutoStartCoordinator.shared.bootstrapOnLaunch()
    }

    func openCarPlay(dark: Bool, colors: [String: String]) {
        theme = CarPlayPanelTheme(argument: ["dark": dark, "colors": colors])
        if resumeVisibleSession() { return }
        present()
    }

    /// 六族外设与投屏动作统一从宿主进入；接收端必须先呈现，动作再落到既有原生流程。
    /// - wifi：热点二维码扫描绑定（仍走 ReceiverViewController 校验）
    /// - systemWifi：用已保存的车机 SSID/密码走 NEHotspotConfiguration 加入 Wi-Fi；
    ///   无绑定预设时转热点二维码扫描，系统拒绝或未授权时由原流程解释
    /// - obd：OBD / BLE 设备页
    /// - market：应用市场（投到仪表）
    /// - stop：停止投屏；start：呈现接收端并开始会话
    func openCarPlayAction(kind: String) {
        switch kind {
        case "wifi":
            present(afterPresenting: { $0.openCarPlayWiFiScanner() })
        case "systemWifi":
            present(afterPresenting: { $0.openCarPlaySystemWiFiJoin() })
        case "obd":
            present(afterPresenting: { $0.openCarPlayOBDSettings() })
        case "market":
            present(afterPresenting: { $0.openCarPlayAppMarket() })
        case "stop":
            present(afterPresenting: { $0.stopDashboardSession(reason: "从车机互联页停止投屏") })
        case "start":
            present(startReason: "从车机互联页开始投屏")
        default:
            present()
        }
    }

    /// 已展示的接收端不再重复 present，直接前台复用并开始会话。
    private func resumeVisibleSession() -> Bool {
        guard let receiver = navigation?.viewControllers.first as? ReceiverViewController,
              receiver.viewIfLoaded?.window != nil else { return false }
        receiver.startDashboardSession(reason: "从车机互联页重新打开")
        return true
    }

    private func present(startReason: String? = nil,
                         afterPresenting: ((ReceiverViewController) -> Void)? = nil) {
        if let receiver = navigation?.viewControllers.first as? ReceiverViewController,
           receiver.viewIfLoaded?.window != nil {
            if let startReason { receiver.startDashboardSession(reason: startReason) }
            afterPresenting?(receiver)
            return
        }
        guard let owner, owner.viewIfLoaded?.window != nil, owner.presentedViewController == nil else { return }
        let receiver = ReceiverViewController()
        receiver.dashboardHosted = true
        let palette = theme ?? CarPlayPanelTheme(dark: owner.traitCollection.userInterfaceStyle == .dark)
        receiver.panelTheme = palette
        let navigation = UINavigationController(rootViewController: receiver)
        navigation.overrideUserInterfaceStyle = palette.dark ? .dark : .light
        palette.styleNavigation(navigation)
        navigation.modalPresentationStyle = .fullScreen
        self.navigation = navigation
        owner.present(navigation, animated: true) { [weak self] in
            guard let self, self.navigation === navigation,
                  self.owner?.presentedViewController === navigation else { return }
            if let startReason { receiver.startDashboardSession(reason: startReason) }
            afterPresenting?(receiver)
        }
    }

    private func close(reason: String) {
        guard let navigation else { return }
        self.navigation = nil
        (navigation.viewControllers.first as? ReceiverViewController)?.stopDashboardSession(reason: reason)
        navigation.dismiss(animated: true)
    }
}
