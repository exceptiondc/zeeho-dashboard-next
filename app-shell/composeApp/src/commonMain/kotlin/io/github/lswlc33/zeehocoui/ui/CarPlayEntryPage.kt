package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.data.AppState
import io.github.lswlc33.zeehocoui.platform.*
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.InputPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import org.jetbrains.compose.resources.stringResource

private data class CarPlayTarget(val id: String, val label: String, val width: Int, val height: Int)

private val carPlayTargets = listOf(
    CarPlayTarget("ZEEHO", "ZEEHO · 1024×480", 1024, 480),
    CarPlayTarget("ZEEHO_AE5I", "ZEEHO_AE5I · 1024×600", 1024, 600),
    CarPlayTarget("ZEEHO_AE4I", "ZEEHO_AE4I · 2048×968", 2048, 968),
    CarPlayTarget("ZEEHO_AE6", "ZEEHO_AE6 · 2048×968", 2048, 968),
    CarPlayTarget("ZEEHO_AE3", "ZEEHO_AE3 · 1600×770", 1600, 770),
    CarPlayTarget("ZEEHO_SEPLUS", "ZEEHO_SEPLUS · 800×480", 800, 480),
    CarPlayTarget("ZEEHO_AE2", "ZEEHO_AE2 · 1024×480", 1024, 480),
)

@Composable
internal fun CarPlayEntryPage(
    state: AppState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    settings: Boolean = false,
) {
    val bridge = LocalIosCarPlayBridge.current
    val carPlayState by bridge.state.collectAsState()
    val colors = COUITheme.colorScheme
    val vehicle = state.vehicle
    val savedSettings = remember(bridge) { bridge.projectionSettings() }
    var fps by remember(bridge) { mutableIntStateOf(savedSettings["fps"]?.toIntOrNull()?.takeIf { it == 30 || it == 60 } ?: 60) }
    var highQuality by remember(bridge) { mutableStateOf(savedSettings["quality"] != "standard") }
    var targetId by remember(bridge) { mutableStateOf(savedSettings["model"]?.takeIf { id -> carPlayTargets.any { it.id == id } } ?: "ZEEHO") }
    val savedSsid = savedSettings["ssid"].orEmpty()
    var wifiSsid by remember(bridge) { mutableStateOf(savedSsid) }
    var wifiPassword by remember(bridge) { mutableStateOf(bridge.wifiPassword(savedSsid)) }
    var wifiChannel by remember(bridge) { mutableStateOf(savedSettings["channel"]?.takeIf { it.isNotBlank() } ?: "36") }
    val target = carPlayTargets.firstOrNull { it.id == targetId } ?: carPlayTargets.first()
    val canConfigure = carPlayState.phase in setOf(IosCarPlayPhase.Idle, IosCarPlayPhase.Failed)
    val channelNumber = wifiChannel.toIntOrNull()
    val wifiSsidValid = wifiSsid.encodeToByteArray().size in 1..32 && '\u0000' !in wifiSsid
    val wifiPasswordValid = wifiPassword.isEmpty() || (wifiPassword.encodeToByteArray().size in 8..63 && '\u0000' !in wifiPassword)
    val wifiChannelValid = channelNumber != null && channelNumber in 1..196
    fun saveSettings() {
        bridge.saveProjectionSettings(mapOf(
            "fps" to fps.toString(),
            "quality" to if (highQuality) "high" else "standard",
            "model" to targetId,
            "ssid" to wifiSsid,
            "channel" to wifiChannel,
        ))
    }
    val wifiProblem = when {
        !wifiSsidValid -> stringResource(Res.string.carplay_wifi_name_invalid)
        !wifiPasswordValid -> stringResource(Res.string.carplay_wifi_password_invalid)
        !wifiChannelValid -> stringResource(Res.string.carplay_wifi_channel_invalid)
        else -> null
    }

    if (settings) {
        CouiPage(title = stringResource(Res.string.carplay_settings), onBack = onBack, modifier = modifier) {
            item("settings") {
                RowsCard {
                    item { CouiOverlayLifetime {
                        OverlayDropdownPreference(
                            title = stringResource(Res.string.carplay_fps),
                            items = listOf("30 FPS", "60 FPS"),
                            selectedIndex = if (fps == 60) 1 else 0,
                            enabled = canConfigure,
                            onSelectedIndexChange = { fps = if (it == 0) 30 else 60; saveSettings() },
                        )
                    } }
                    item { CouiOverlayLifetime {
                        OverlayDropdownPreference(
                            title = stringResource(Res.string.carplay_quality),
                            items = listOf(stringResource(Res.string.carplay_quality_high), stringResource(Res.string.carplay_quality_standard)),
                            selectedIndex = if (highQuality) 0 else 1,
                            enabled = canConfigure,
                            onSelectedIndexChange = { highQuality = it == 0; saveSettings() },
                        )
                    } }
                }
            }

            item("wifi") {
                PreferenceCategory(title = stringResource(Res.string.carplay_wifi))
                RowsCard {
                    item {
                        InputPreference(
                            value = wifiSsid,
                            onValueChange = { raw ->
                                val next = raw.take(32)
                                wifiSsid = next
                                wifiPassword = if (next.encodeToByteArray().size in 1..32) bridge.wifiPassword(next) else ""
                                saveSettings()
                            },
                            title = stringResource(Res.string.carplay_wifi_name),
                            hint = stringResource(Res.string.carplay_wifi_name_hint),
                            enabled = canConfigure,
                            maxCount = 32,
                        )
                    }
                    item {
                        InputPreference(
                            value = wifiPassword,
                            onValueChange = { raw ->
                                wifiPassword = raw.take(63)
                                if (wifiSsid.encodeToByteArray().size in 1..32) bridge.saveWifiPassword(wifiSsid, wifiPassword)
                            },
                            title = stringResource(Res.string.carplay_wifi_password),
                            hint = stringResource(Res.string.carplay_wifi_password_hint),
                            enabled = canConfigure,
                            maxCount = 63,
                        )
                    }
                    item {
                        InputPreference(
                            value = wifiChannel,
                            onValueChange = { raw ->
                                wifiChannel = raw.filter { it in '0'..'9' }.take(3)
                                saveSettings()
                            },
                            title = stringResource(Res.string.carplay_wifi_channel),
                            hint = stringResource(Res.string.carplay_wifi_channel_hint),
                            enabled = canConfigure,
                            maxCount = 3,
                        )
                    }
                }
            }
        }
        return
    }

    fun options() = mapOf(
        "fps" to fps.toString(),
        "width" to (if (highQuality) target.width else minOf(target.width, 1024)).toString(),
        "height" to (if (highQuality) target.height else maxOf(1, target.height * minOf(target.width, 1024) / target.width)).toString(),
        "model" to target.id,
        "dark" to colors.isDark.toString(),
        "page" to "background", "surface" to "card", "inset" to "background",
        "text" to "labelPrimary", "muted" to "labelSecondary", "primary" to "primary",
        "vehicleVin" to (vehicle?.vin ?: ""), "vehicleModel" to (vehicle?.name ?: ""),
        "ssid" to wifiSsid, "password" to wifiPassword, "channel" to wifiChannel,
    )
    val phaseText = when (carPlayState.phase) {
        IosCarPlayPhase.Idle -> stringResource(Res.string.carplay_state_idle)
        IosCarPlayPhase.Starting -> stringResource(Res.string.carplay_state_starting)
        IosCarPlayPhase.Connected -> stringResource(Res.string.carplay_state_connected)
        IosCarPlayPhase.Streaming -> stringResource(Res.string.carplay_state_streaming)
        IosCarPlayPhase.Stopping -> stringResource(Res.string.carplay_state_stopping)
        IosCarPlayPhase.Failed -> stringResource(Res.string.carplay_state_failed)
    }
    val activePhases = setOf(IosCarPlayPhase.Starting, IosCarPlayPhase.Connected, IosCarPlayPhase.Streaming)
    val canStart = bridge.available && carPlayState.phase in setOf(IosCarPlayPhase.Idle, IosCarPlayPhase.Failed) && wifiProblem == null
    val canStop = bridge.available && carPlayState.phase in activePhases
    val connected = carPlayState.phase in setOf(IosCarPlayPhase.Connected, IosCarPlayPhase.Streaming)
    val previewing = carPlayState.phase in activePhases || carPlayState.phase == IosCarPlayPhase.Stopping
    VehicleLinkShell(
        title = stringResource(Res.string.carplay_title), onBack = onBack, modifier = modifier,
        actions = {
            IconButton(onClick = onOpenSettings) {
                Icon(COUIIcons.Settings, stringResource(Res.string.carplay_settings))
            }
        },
        startup = {
            item("startup") {
                PreferenceCategory(title = stringResource(Res.string.vehicle_link_start_category))
                RowsCard {
                    item {
                        ArrowPreference(
                            title = stringResource(if (canStop) Res.string.carplay_stop else Res.string.carplay_try_start),
                            enabled = if (canStop) canStop else canStart,
                            onClick = { if (canStop) bridge.stop() else bridge.start(options()) },
                        )
                    }
                    item { BasicComponent(title = stringResource(Res.string.vehicle_link_preview_window), summary = phaseText) }
                }
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    Box(
                        modifier = Modifier.padding(12.dp).fillMaxWidth().aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(COUITheme.colorScheme.backgroundWithCard),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (previewing) {
                            bridge.Preview(Modifier.fillMaxSize())
                            if (carPlayState.phase != IosCarPlayPhase.Streaming) {
                                Text(
                                    text = phaseText,
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                                    color = COUITheme.colorScheme.labelSecondary,
                                    style = COUITheme.textStyles.bodyS,
                                )
                            }
                        } else {
                            Text(
                                text = when {
                                    wifiProblem != null -> wifiProblem
                                    carPlayState.phase == IosCarPlayPhase.Failed -> when (carPlayState.message) {
                                        "MFi accessory identity is unavailable" -> stringResource(Res.string.carplay_identity_required)
                                        "Wi-Fi IPv4 address unavailable" -> stringResource(Res.string.carplay_wifi_unavailable)
                                        else -> carPlayState.message.ifBlank { phaseText }
                                    }
                                    else -> stringResource(Res.string.vehicle_link_preview_empty)
                                },
                                modifier = Modifier.padding(16.dp),
                                color = COUITheme.colorScheme.labelTertiary,
                                style = COUITheme.textStyles.bodyS,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        },
        projection = {
            item("projection") {
                PreferenceCategory(title = stringResource(Res.string.vehicle_link_projection_category))
                RowsCard {
                    item {
                        CouiOverlayLifetime {
                            OverlayDropdownPreference(
                                title = stringResource(Res.string.media_cl_target_model),
                                summary = stringResource(Res.string.media_cl_target_model_summary),
                                items = carPlayTargets.map { it.label },
                                selectedIndex = carPlayTargets.indexOfFirst { it.id == targetId }.coerceAtLeast(0),
                                enabled = bridge.available && canConfigure,
                                onSelectedIndexChange = { targetId = carPlayTargets[it].id; saveSettings() },
                            )
                        }
                    }
                    item {
                        ArrowPreference(
                            title = stringResource(if (connected) Res.string.media_cl_disconnect else Res.string.media_cl_connect),
                            enabled = if (connected) canStop else canStart,
                            onClick = { if (connected) bridge.stop() else bridge.start(options()) },
                        )
                    }
                    item {
                        ArrowPreference(
                            title = stringResource(Res.string.media_cl_send_output),
                            enabled = bridge.available && connected,
                            onClick = { bridge.action("keyframe") },
                        )
                    }
                    item {
                        ArrowPreference(
                            title = stringResource(Res.string.vehicle_link_dynamic_test),
                            enabled = bridge.available && connected,
                            onClick = { bridge.action("keyframe") },
                        )
                    }
                }
            }
        },
        logs = {
            item("logs") {
                PreferenceCategory(title = stringResource(Res.string.vehicle_link_logs_category))
                RowsCard {
                    if (carPlayState.logs.isEmpty()) item { BasicComponent(summary = stringResource(Res.string.carplay_logs_empty)) }
                    else carPlayState.logs.takeLast(20).forEach { log -> item { BasicComponent(summary = log) } }
                }
            }
        },
    )
}
