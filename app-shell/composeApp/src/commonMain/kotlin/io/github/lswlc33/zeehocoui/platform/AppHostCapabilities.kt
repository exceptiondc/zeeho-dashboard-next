package io.github.lswlc33.zeehocoui.platform

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/** Platform capabilities are independent of the diagnostics destination. */
@Immutable
public data class AppHostCapabilities(
    val androidSystem: Boolean = false,
    val widgets: Boolean = false,
    /** Shared CarWithin page and native transport are available on this host. */
    val carWithin: Boolean = false,
    /** Native CarPlay receiver, exposed only by the iOS host. */
    val carPlay: Boolean = false,
    val androidProjection: Boolean = false,
    val diagnostics: Boolean = false,
    /** Shared cloud task page/shortcuts can run without Android system services. */
    val tasks: Boolean = false,
    /** Manual token paste/import can run without Android VPN capture services. */
    val captureManual: Boolean = false,
) {
    public fun allowsRoute(path: String): Boolean = when (path.substringBefore('/').substringBefore('?')) {
        "background", "notifications", "notification_history", "logs", "cache", "automation", "recovery" -> androidSystem
        "capture" -> androidSystem || captureManual
        "tasks" -> androidSystem || tasks
        "widgets" -> widgets
        "system_surfaces" -> widgets && !androidSystem
        // Keep the shared diagnostics/configuration page reachable without ReplayKit/Wi-Fi.
        // Start controls still require MediaHostPort.ScreenCast inside the page.
        "cast" -> androidProjection || diagnostics
        "carlife" -> androidProjection || carWithin
        "carplay" -> carPlay
        "ios_diagnostics" -> diagnostics
        else -> true
    }
}

public val LocalAppHostCapabilities = staticCompositionLocalOf { AppHostCapabilities() }
