package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.data.AppState
import io.github.lswlc33.zeehocoui.platform.*
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CarPlayEntryPage(state: AppState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val bridge = LocalIosCarPlayBridge.current
    val carPlayState by bridge.state.collectAsState()
    val colors = io.github.suqi8.coui.kmp.theme.COUITheme.colorScheme
    val vehicle = state.vehicle
    val launchModes = listOf("auto" to stringResource(Res.string.carplay_launch_mode_auto), "manual" to stringResource(Res.string.carplay_launch_mode_manual))
    var launchModeIndex by remember { mutableStateOf(0) }
    fun options() = mapOf(
        "dark" to colors.isDark.toString(),
        "page" to "background", "surface" to "card", "inset" to "background",
        "text" to "labelPrimary", "muted" to "labelSecondary", "primary" to "primary",
        "vehicleVin" to (vehicle?.vin ?: ""), "vehicleModel" to (vehicle?.name ?: ""),
        "launchMode" to launchModes[launchModeIndex].first,
    )
    val phaseText = when (carPlayState.phase) {
        IosCarPlayPhase.Idle -> stringResource(Res.string.carplay_state_idle)
        IosCarPlayPhase.Starting -> stringResource(Res.string.carplay_state_starting)
        IosCarPlayPhase.Connected -> stringResource(Res.string.carplay_state_connected)
        IosCarPlayPhase.Streaming -> stringResource(Res.string.carplay_state_streaming)
        IosCarPlayPhase.Stopping -> stringResource(Res.string.carplay_state_stopping)
        IosCarPlayPhase.Failed -> stringResource(Res.string.carplay_state_failed)
    }
    val canStart = bridge.available && carPlayState.phase in setOf(IosCarPlayPhase.Idle, IosCarPlayPhase.Failed)
    val canStop = bridge.available && carPlayState.phase in setOf(IosCarPlayPhase.Connected, IosCarPlayPhase.Streaming)
    val canSend = bridge.available && carPlayState.phase in setOf(IosCarPlayPhase.Connected, IosCarPlayPhase.Streaming)
    VehicleLinkShell(
        title = stringResource(Res.string.carplay_title), onBack = onBack, modifier = modifier,
        startup = {
            item("startup") {
                PreferenceCategory(title = stringResource(Res.string.vehicle_link_start_category))
                RowsCard {
                    item { OverlayDropdownPreference(title = stringResource(Res.string.carplay_launch_mode), summary = stringResource(Res.string.carplay_launch_mode_summary), items = launchModes.map { it.second }, selectedIndex = launchModeIndex, enabled = bridge.available && carPlayState.phase == IosCarPlayPhase.Idle, onSelectedIndexChange = { launchModeIndex = it }) }
                    item { ArrowPreference(title = stringResource(if (canStop) Res.string.carplay_stop else Res.string.carplay_try_start), enabled = canStop || canStart, onClick = { if (canStop) bridge.stop() else bridge.start(options()) }) }
                    item { BasicComponent(title = stringResource(Res.string.vehicle_link_preview_window), summary = phaseText) }
                }
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    bridge.Preview(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 300.dp))
                }
            }
        },
        projection = {
            item("projection") {
                PreferenceCategory(title = stringResource(Res.string.vehicle_link_projection_category))
                RowsCard {
                    item { BasicComponent(title = stringResource(Res.string.media_cl_target_model), summary = vehicle?.name ?: stringResource(Res.string.media_cs_vehicle)) }
                    item { ArrowPreference(title = stringResource(Res.string.carplay_connect_instrument), enabled = canStart, onClick = { bridge.start(options()) }) }
                    item { ArrowPreference(title = stringResource(Res.string.carplay_send_to_instrument), enabled = canSend, onClick = { bridge.action("keyframe") }) }
                    item { ArrowPreference(title = stringResource(Res.string.vehicle_link_dynamic_test), enabled = canSend, onClick = { bridge.action("keyframe") }) }
                }
            }
        },
        logs = {
            item("logs") {
                PreferenceCategory(title = stringResource(Res.string.vehicle_link_logs_category))
                RowsCard { if (carPlayState.logs.isEmpty()) item { BasicComponent(summary = stringResource(Res.string.carplay_logs_empty)) } else carPlayState.logs.takeLast(20).forEach { log -> item { BasicComponent(summary = log) } } }
            }
        },
    )
}
