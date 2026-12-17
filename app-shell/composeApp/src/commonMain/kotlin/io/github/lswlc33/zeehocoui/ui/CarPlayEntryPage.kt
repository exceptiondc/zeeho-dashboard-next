package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.data.AppState
import io.github.lswlc33.zeehocoui.platform.*
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CarPlayEntryPage(state: AppState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val bridge = LocalIosCarPlayBridge.current
    val carPlayState by bridge.state.collectAsState()
    val colors = io.github.suqi8.coui.kmp.theme.COUITheme.colorScheme
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val savedSettings = remember(bridge) { bridge.projectionSettings() }
    var fps by remember(bridge) { mutableIntStateOf(savedSettings["fps"]?.toIntOrNull()?.takeIf { it == 30 || it == 60 } ?: 60) }
    var highQuality by remember(bridge) { mutableStateOf(savedSettings["quality"] != "standard") }
    fun saveSettings() { bridge.saveProjectionSettings(mapOf("fps" to fps.toString(), "quality" to if (highQuality) "high" else "standard")) }
    val canConfigure = carPlayState.phase in setOf(IosCarPlayPhase.Idle, IosCarPlayPhase.Failed)
    val registerBack = LocalRideBackHandler.current
    DisposableEffect(settingsOpen, registerBack) {
        if (settingsOpen) registerBack { settingsOpen = false }
        onDispose { if (settingsOpen) registerBack(null) }
    }
    val vehicle = state.vehicle
    fun options() = mapOf(
        "fps" to fps.toString(),
        "width" to if (highQuality) "1280" else "1024",
        "height" to if (highQuality) "720" else "600",
        "dark" to colors.isDark.toString(),
        "page" to "background", "surface" to "card", "inset" to "background",
        "text" to "labelPrimary", "muted" to "labelSecondary", "primary" to "primary",
        "vehicleVin" to (vehicle?.vin ?: ""), "vehicleModel" to (vehicle?.name ?: ""),
    )
    val phaseText = when (carPlayState.phase) {
        IosCarPlayPhase.Idle -> stringResource(Res.string.carplay_state_idle)
        IosCarPlayPhase.Starting -> stringResource(Res.string.carplay_state_starting)
        IosCarPlayPhase.Connected -> stringResource(Res.string.carplay_state_connected)
        IosCarPlayPhase.Streaming -> stringResource(Res.string.carplay_state_streaming)
        IosCarPlayPhase.Stopping -> stringResource(Res.string.carplay_state_stopping)
        IosCarPlayPhase.Failed -> stringResource(Res.string.carplay_state_failed)
    }
    CouiPage(
        title = stringResource(if (settingsOpen) Res.string.carplay_settings else Res.string.carplay_title),
        onBack = { if (settingsOpen) settingsOpen = false else onBack() }, modifier = modifier,
        actions = { if (!settingsOpen) IconButton(onClick = { settingsOpen = true }) {
            Icon(COUIIcons.Settings, stringResource(Res.string.carplay_settings))
        } },
    ) {
        if (settingsOpen) {
            item("settings") {
                RowsCard {
                    item { CouiOverlayLifetime {
                        OverlayDropdownPreference(title = stringResource(Res.string.carplay_fps),
                            items = listOf("30 FPS", "60 FPS"), selectedIndex = if (fps == 60) 1 else 0,
                            enabled = canConfigure, onSelectedIndexChange = { fps = if (it == 0) 30 else 60; saveSettings() })
                    } }
                    item { CouiOverlayLifetime {
                        OverlayDropdownPreference(title = stringResource(Res.string.carplay_quality),
                            items = listOf(stringResource(Res.string.carplay_quality_high), stringResource(Res.string.carplay_quality_standard)),
                            selectedIndex = if (highQuality) 0 else 1, enabled = canConfigure,
                            onSelectedIndexChange = { highQuality = it == 0; saveSettings() })
                    } }
                }
            }
            return@CouiPage
        }
        item("status") {
            PreferenceCategory(title = stringResource(Res.string.carplay_status_category))
            RowsCard { item { BasicComponent(title = phaseText, summary = carPlayState.message.ifBlank { stringResource(if (bridge.available) Res.string.carplay_ready else Res.string.carplay_unavailable) }) } }
        }
        item("preview") {
            PreferenceCategory(title = stringResource(Res.string.carplay_preview_category))
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                bridge.Preview(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 300.dp))
            }
        }
        item("session") {
            PreferenceCategory(title = stringResource(Res.string.carplay_session_category))
            RowsCard {
                item { ArrowPreference(title = stringResource(Res.string.carplay_start), enabled = bridge.available && carPlayState.phase in setOf(IosCarPlayPhase.Idle, IosCarPlayPhase.Failed), onClick = { bridge.start(options()) }) }
                item { ArrowPreference(title = stringResource(Res.string.carplay_stop), enabled = bridge.available && carPlayState.phase in setOf(IosCarPlayPhase.Starting, IosCarPlayPhase.Connected, IosCarPlayPhase.Streaming), onClick = { bridge.stop() }) }
            }
        }
        item("logs") {
            PreferenceCategory(title = stringResource(Res.string.carplay_logs_category))
            RowsCard { if (carPlayState.logs.isEmpty()) item { BasicComponent(summary = stringResource(Res.string.carplay_logs_empty)) } else carPlayState.logs.takeLast(20).forEach { log -> item { BasicComponent(summary = log) } } }
        }
    }
}
