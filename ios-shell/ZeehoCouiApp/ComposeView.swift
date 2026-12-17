import SwiftUI
import UIKit
import ZeehoCoui

/// The shared Kotlin controller owns navigation, state, and safe-area handling.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(delegate: IosSystemSurfaces.shared, carPlay: NativeCarPlayDelegate.shared)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
