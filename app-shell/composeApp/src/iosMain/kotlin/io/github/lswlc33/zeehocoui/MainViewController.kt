@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.lswlc33.zeehocoui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import io.github.lswlc33.zeehocoui.surfaces.IosSystemSurfacesDelegate
import io.github.lswlc33.zeehocoui.surfaces.IosPlatformSystemSurfaces
import io.github.lswlc33.zeehocoui.surfaces.SystemSurfacesController
import androidx.compose.ui.window.ComposeUIViewController
import io.github.lswlc33.zeehocoui.data.AppRepository
import io.github.lswlc33.zeehocoui.data.KtorAppTransport
import io.github.lswlc33.zeehocoui.data.generatedProtocolCredentials
import androidx.compose.runtime.LaunchedEffect
import io.github.lswlc33.zeehocoui.platform.IosAppPlatform
import io.github.lswlc33.zeehocoui.platform.IosHistoryHostPort
import io.github.lswlc33.zeehocoui.platform.IosMediaHostPort
import io.github.lswlc33.zeehocoui.platform.IosDeviceHostPort
import io.github.lswlc33.zeehocoui.platform.IosPhoneLoginHostPort
import io.github.lswlc33.zeehocoui.platform.IosProfileHostPort
import io.github.lswlc33.zeehocoui.platform.IosSystemHostPort
import io.github.lswlc33.zeehocoui.platform.LocalDeviceHostPort
import io.github.lswlc33.zeehocoui.platform.IosMallHostPort
import io.github.lswlc33.zeehocoui.platform.LocalMallHostPort
import io.github.lswlc33.zeehocoui.platform.LocalMediaHostPort
import io.github.lswlc33.zeehocoui.platform.LocalSystemHostPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationState
import io.github.lswlc33.zeehocoui.platform.IosPlatformFileExchange
import io.github.lswlc33.zeehocoui.platform.IosVehicleSettingsPlatformPort
import io.github.lswlc33.zeehocoui.platform.LocalPhoneLoginHostPort
import io.github.lswlc33.zeehocoui.platform.LocalProfileHostPort
import io.github.lswlc33.zeehocoui.platform.LocalVehicleSettingsPlatformPort
import io.github.lswlc33.zeehocoui.platform.KeychainAppStore
import io.github.lswlc33.zeehocoui.platform.createIosHttpClient
import io.github.lswlc33.zeehocoui.ui.LocalHistoryHostPort
import io.github.lswlc33.zeehocoui.ui.LocalParallelRenderingPreference
import io.github.lswlc33.zeehocoui.ui.ParallelRenderingPreference
import io.github.lswlc33.zeehocoui.ui.ZeehoCouiApp
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController

/** Native SwiftUI host entry point. No network, accounts or permissions are activated here. */
public fun MainViewController(): UIViewController = createMainViewController(null)

public fun MainViewController(delegate: IosSystemSurfacesDelegate): UIViewController = createMainViewController(delegate)

private const val PARALLEL_RENDERING_KEY = "zeehocoui.ios.parallel_rendering.v1"

internal fun iosParallelRenderingPreference(
    defaults: NSUserDefaults = NSUserDefaults.standardUserDefaults,
): ParallelRenderingPreference {
    // boolForKey also returns false for a missing key. Preserve Compose's default on first launch.
    val active = defaults.objectForKey(PARALLEL_RENDERING_KEY) == null || defaults.boolForKey(PARALLEL_RENDERING_KEY)
    return ParallelRenderingPreference(active) { enabled ->
        defaults.setBool(enabled, forKey = PARALLEL_RENDERING_KEY)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun createMainViewController(
    delegate: IosSystemSurfacesDelegate?,
): UIViewController {
    var controller: UIViewController? = null
    val rendering = iosParallelRenderingPreference()
    val compose = ComposeUIViewController(configure = { parallelRendering = rendering.active }) {
        val platform = remember { IosAppPlatform() }
        val client = remember { createIosHttpClient() }
        val transport = remember { KtorAppTransport(client, platform, generatedProtocolCredentials()) }
        val repository = remember { AppRepository(KeychainAppStore(), platform, transport, snapshotDispatcher = kotlinx.coroutines.Dispatchers.Default) }
        val files = remember { IosPlatformFileExchange { controller } }
        val systemHostPort = remember(repository) { IosSystemHostPort(repository) }
        val deviceHostPort = remember(repository) { IosDeviceHostPort(repository) { controller } }
        val profilePort = remember(repository, client) { IosProfileHostPort(repository, client) }
        val mediaPort = remember(repository, client) { IosMediaHostPort(repository, client) { controller } }
        val mallPort = remember(repository, client) { IosMallHostPort(repository, client) }
        val vehicleSettingsPort = remember { IosVehicleSettingsPlatformPort() }
        val historyPort = remember(repository) { IosHistoryHostPort(repository) }
        val phoneLoginPort = remember(repository, client) { IosPhoneLoginHostPort(repository, client) }
        val scope = rememberCoroutineScope()
        val surfaces = remember(repository, delegate) { delegate?.let {
            SystemSurfacesController(repository, IosPlatformSystemSurfaces(it), platform, generatedProtocolCredentials())
        } }
        LaunchedEffect(repository, historyPort) {
            repository.state.collect { state ->
                // Ledger parsing and NSUserDefaults.synchronize() are synchronous; keep them
                // off the Compose/UIKit dispatcher so refresh bursts cannot block a frame.
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    historyPort.recordObservation(state)
                }
            }
        }
        LaunchedEffect(repository) {
            while (isActive) {
                delay(30_000)
                val active = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
                val cur = repository.state.value
                if (active && cur.accountsLoaded && cur.account != null) {
                    try { repository.refreshForeground() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Silent foreground polling matches Android CouiMainActivity. */ }
                }
            }
        }
        DisposableEffect(client, transport, surfaces) {
            surfaces?.start(scope)
            onDispose { surfaces?.stop(); transport.close(); client.close() }
        }
        CompositionLocalProvider(
            LocalParallelRenderingPreference provides rendering,
            LocalSystemHostPort provides systemHostPort,
            LocalDeviceHostPort provides deviceHostPort,
            LocalProfileHostPort provides profilePort,
            LocalMediaHostPort provides mediaPort,
            LocalMallHostPort provides mallPort,
            LocalVehicleSettingsPlatformPort provides vehicleSettingsPort,
            LocalHistoryHostPort provides historyPort,
            LocalPhoneLoginHostPort provides phoneLoginPort,
        ) {
            ZeehoCouiApp(repository, files, surfaces = surfaces,
                iosDiagnosticsEnabled = true,
                capabilities = io.github.lswlc33.zeehocoui.platform.AppHostCapabilities(
                    diagnostics = true, widgets = surfaces != null, carWithin = true, tasks = true, captureManual = true))
        }
    }
    controller = compose
    return compose
}
