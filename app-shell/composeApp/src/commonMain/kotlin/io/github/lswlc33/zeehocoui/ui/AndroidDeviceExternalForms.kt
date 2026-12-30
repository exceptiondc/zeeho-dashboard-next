package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.resources.*
import io.github.lswlc33.zeehocoui.platform.*
import kotlin.math.round
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal typealias AndroidDeviceExternalFamily = DeviceExternalFamily
internal typealias AndroidDeviceExternalRow = DeviceExternalDevice
internal typealias AndroidDeviceExternalSnapshot = DeviceExternalSnapshot
internal fun androidDeviceExternalSecretValid(secret: String): Boolean =
    secret.trim().replace(" ", "").replace(":", "").replace("-", "").let { it.matches(Regex("[0-9]{6}")) || it.matches(Regex("[0-9a-fA-F]{12}")) }

@Composable
private fun AndroidDeviceExternalActionButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        minWidth = 0.dp,
        minHeight = 32.dp,
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            color = COUITheme.colorScheme.secondaryButton,
            contentColor = COUITheme.colorScheme.labelPrimary,
        ),
    ) { Text(text, style = COUITheme.textStyles.bodyS, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

private fun externalFamilyLabel(family: AndroidDeviceExternalFamily): StringResource = when (family) {
    AndroidDeviceExternalFamily.UNKNOWN -> Res.string.device_parity_cext_family_unknown
    AndroidDeviceExternalFamily.ANT -> Res.string.device_parity_cext_family_ant
    AndroidDeviceExternalFamily.YANYANG -> Res.string.device_parity_cext_family_yanyang
    AndroidDeviceExternalFamily.JBD -> Res.string.device_parity_cext_family_jbd
    AndroidDeviceExternalFamily.GUOXUAN -> Res.string.device_parity_cext_family_guoxuan
    AndroidDeviceExternalFamily.JIKONG -> Res.string.device_parity_cext_family_jikong
    AndroidDeviceExternalFamily.YADI -> Res.string.device_parity_cext_family_yadi
    AndroidDeviceExternalFamily.MINGTANG -> Res.string.device_parity_cext_family_mingtang
    AndroidDeviceExternalFamily.LANBAO -> Res.string.device_parity_cext_family_lanbao
    AndroidDeviceExternalFamily.LUXING -> Res.string.device_parity_cext_family_luxing
    AndroidDeviceExternalFamily.XINGHENG -> Res.string.device_parity_cext_family_xingheng
    AndroidDeviceExternalFamily.ZHIBA -> Res.string.device_parity_cext_family_zhiba
    AndroidDeviceExternalFamily.SHANCHONG -> Res.string.device_parity_cext_family_shanchong
    AndroidDeviceExternalFamily.XIAOHA -> Res.string.device_parity_cext_family_xiaoha
}

/** 保护板连接文案：扫描和等待下一轮寻找时不能继续显示未连接。 */
internal fun externalConnectionLabel(snapshot: DeviceExternalSnapshot): StringResource = when (snapshot.connection) {
    "CONNECTING" -> Res.string.device_acceptance_cext_connecting
    "DISCOVERING" -> Res.string.device_acceptance_cext_discovering
    "SUBSCRIBING" -> Res.string.device_acceptance_cext_subscribing
    "WAITING_DATA" -> Res.string.device_acceptance_cext_waiting_data
    "CONNECTED" -> Res.string.device_acceptance_cext_connected
    "RECONNECTING" -> if (snapshot.scanning) Res.string.device_acceptance_cext_scanning_bms
        else Res.string.device_acceptance_cext_seeking
    else -> if (snapshot.scanning && snapshot.remembered != null) Res.string.device_acceptance_cext_scanning_bms
        else Res.string.device_acceptance_cext_disconnected
}

private fun externalErrorLabel(error: String): StringResource = when (error) {
    "PERMISSION" -> Res.string.device_acceptance_cext_error_permission
    "BLUETOOTH_OFF" -> Res.string.device_acceptance_cext_error_bluetooth
    "LOCATION_OFF" -> Res.string.device_acceptance_cext_error_location
    "SCAN_FAILED", "SCAN_COOLDOWN" -> Res.string.device_acceptance_cext_error_scan
    "UNSUPPORTED_GATT" -> Res.string.device_acceptance_cext_error_gatt
    "NOTIFY_FAILED" -> Res.string.device_acceptance_cext_error_notify
    "WRITE_FAILED" -> Res.string.device_acceptance_cext_error_write
    "DATA_TIMEOUT" -> Res.string.device_acceptance_cext_error_timeout
    "UNSUPPORTED_FAMILY" -> Res.string.device_acceptance_cext_error_family
    "INVALID_SECRET" -> Res.string.device_acceptance_cext_error_secret
    "STORAGE_FAILED" -> Res.string.device_acceptance_cext_error_storage
    else -> Res.string.device_acceptance_cext_error_connect
}

@Composable
internal fun AndroidDeviceExternalContent(onBack: () -> Unit, modifier: Modifier, snapshot: AndroidDeviceExternalSnapshot, searchFocus: String? = null) {
    val listState = rememberLazyListState()
    val targetIndex = when (searchFocus) { "external-scan" -> if (snapshot.telemetryDevice != null) 2 else 1; else -> if (snapshot.telemetryDevice != null) 1 else 0 }
    val flashAlpha = rememberSubpageSearchFlashAlpha(searchFocus != null, listState, targetIndex)
    val highlightColor = searchFocusHighlightColor()
    val feedback = rememberDevicePageFeedback()
    val host = deviceHostSnapshot()
    var candidate by remember { mutableStateOf<AndroidDeviceExternalRow?>(null) }
    var forget by remember { mutableStateOf<String?>(null) }
    var family by remember { mutableStateOf(AndroidDeviceExternalFamily.UNKNOWN) }
    var secret by remember { mutableStateOf("") }
    fun dismiss() { candidate = null; secret = "" }
    LaunchedEffect(snapshot.vehicleAvailable) { if (!snapshot.vehicleAvailable) { dismiss(); forget = null } }
    CouiPage(title = stringResource(Res.string.device_parity_cext_title), onBack = onBack, modifier = modifier, listState = listState,
        wide = isWideWindow(), snackbarHostState = feedback.snackbar, overlays = {
            CouiOverlayDialog(show = candidate != null && snapshot.vehicleAvailable, title = stringResource(Res.string.device_parity_cext_connect_title),
                summary = candidate?.name?.ifBlank { stringResource(Res.string.device_parity_cext_unnamed_device) },
                onDismissRequest = ::dismiss, customContent = {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
                        CardListGroup {
                            item { BasicComponent(summary = stringResource(Res.string.device_parity_cext_connect_hint)) }
                            item { CouiOverlayLifetime { OverlayDropdownPreference(title = stringResource(Res.string.device_parity_cext_family),
                                items = AndroidDeviceExternalFamily.entries.map { stringResource(externalFamilyLabel(it)) },
                                selectedIndex = family.ordinal, onSelectedIndexChange = { index ->
                                    family = AndroidDeviceExternalFamily.entries[index]
                                    secret = if (family == AndroidDeviceExternalFamily.LANBAO) "666666" else ""
                                }) } }
                            if (family == AndroidDeviceExternalFamily.UNKNOWN) item { BasicComponent(summary = stringResource(Res.string.device_parity_cext_select_family)) }
                            else if (!family.supportsConnection) item { BasicComponent(summary = stringResource(Res.string.device_parity_cext_identify_only)) }
                            if (family == AndroidDeviceExternalFamily.LANBAO) {
                                item { InputPreference(value = secret, onValueChange = { secret = it.take(12) },
                                    title = stringResource(Res.string.device_parity_cext_secret_title), hint = stringResource(Res.string.device_parity_cext_secret_hint),
                                    maxCount = 12, showPasswordToggle = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation(),
                                    errorMessage = if (androidDeviceExternalSecretValid(secret)) "" else stringResource(Res.string.device_parity_cext_secret_invalid)) }
                                item { BasicComponent(summary = stringResource(Res.string.device_parity_cext_secret_note)) }
                            }
                        }
                    }
                }) {
                DialogButtonBar(negative = DialogButtonBarAction(stringResource(Res.string.device_parity_cext_cancel)) { dismiss() },
                    positive = DialogButtonBarAction(stringResource(Res.string.device_parity_cext_connect_remember), recommended = true,
                        enabled = host.foreground && snapshot.vehicleAvailable && snapshot.permissionGranted && snapshot.bluetoothSupported && snapshot.bluetoothEnabled &&
                            candidate?.let { chosen -> snapshot.devices.any { it.id == chosen.id } } == true && family.supportsConnection &&
                            (family != AndroidDeviceExternalFamily.LANBAO || androidDeviceExternalSecretValid(secret))) {
                        val chosen = candidate?.takeIf { current ->
                            host.foreground && snapshot.vehicleAvailable && snapshot.permissionGranted && snapshot.bluetoothSupported &&
                                snapshot.bluetoothEnabled && snapshot.devices.any { it.id == current.id } && family.supportsConnection &&
                                (family != AndroidDeviceExternalFamily.LANBAO || androidDeviceExternalSecretValid(secret))
                        }
                        if (chosen != null) {
                            val parameters = mapOf("id" to chosen.id, "family" to family.name, "secret" to secret)
                            dismiss()
                            feedback.host(DeviceHostAction.ExternalConnect, parameters)
                        }
                    })
            }
            CouiOverlayDialog(show = forget != null && forget == snapshot.remembered?.id && snapshot.vehicleAvailable,
                title = stringResource(Res.string.device_parity_cext_forget_title), summary = stringResource(Res.string.device_parity_cext_forget_body), onDismissRequest = { forget = null }) {
                DialogButtonBar(negative = DialogButtonBarAction(stringResource(Res.string.device_parity_cext_keep)) { forget = null },
                    positive = DialogButtonBarAction(stringResource(Res.string.device_parity_cext_forget),
                        enabled = host.foreground && snapshot.vehicleAvailable && forget == snapshot.remembered?.id, recommended = true) {
                        val id = forget; forget = null
                        if (host.foreground && snapshot.vehicleAvailable && id != null && snapshot.remembered?.id == id) {
                            feedback.host(DeviceHostAction.ExternalForget, mapOf("id" to id))
                        }
                    })
            }
        }) {
        if (snapshot.telemetryDevice != null || snapshot.displaySoc != null) item("telemetry") { AndroidDeviceExternalTelemetry(snapshot) }
        if (!snapshot.vehicleAvailable) item("vehicle_required") { EmptyState(title = stringResource(Res.string.device_acceptance_cext_vehicle_required)) }
        else {
            item("poll") {
                PreferenceCategory(title = stringResource(Res.string.device_parity_cext_poll_title))
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    AndroidDeviceExternalPollSetting(snapshot.pollIntervalSec)
                }
            }
            item("rssi") {
                PreferenceCategory(title = stringResource(Res.string.device_parity_cext_rssi_title))
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    AndroidDeviceExternalRssiSetting(snapshot.nearbyRssiDbm)
                }
            }
            item("remembered") {
                PreferenceCategory(title = stringResource(Res.string.device_parity_cext_remembered_title))
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).searchFocusFlashOverlay(if (searchFocus in setOf("local-external-device", "external-remembered")) flashAlpha else 0f, highlightColor, 18.dp)) { CardListGroup { item {
                    val row = snapshot.remembered ?: snapshot.telemetryDevice
                    BasicComponent(title = row?.name?.ifBlank { stringResource(Res.string.device_parity_cext_unnamed_device) }
                        ?: stringResource(Res.string.device_parity_cext_remembered_empty),
                        summary = row?.let { stringResource(externalFamilyLabel(it.family)) + " · " + it.id + "\n" + stringResource(externalConnectionLabel(snapshot)) }
                            ?: stringResource(Res.string.device_parity_cext_remembered_hint), endActions = {
                            snapshot.remembered?.let { remembered -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                val disconnected = snapshot.connection in setOf("DISCONNECTED", "RECONNECTING")
                                AndroidDeviceExternalActionButton(
                                    text = stringResource(if (disconnected) Res.string.device_parity_cext_retry_short else Res.string.device_parity_cext_disconnect_short),
                                    enabled = host.foreground && snapshot.vehicleAvailable && snapshot.remembered?.id == remembered.id,
                                    onClick = {
                                        if (host.foreground && snapshot.vehicleAvailable && snapshot.remembered?.id == remembered.id) {
                                            feedback.host(if (disconnected) DeviceHostAction.ExternalRetry else DeviceHostAction.ExternalDisconnect, emptyMap())
                                        }
                                    },
                                )
                                AndroidDeviceExternalActionButton(
                                    text = stringResource(Res.string.device_parity_cext_forget_short),
                                    enabled = host.foreground && snapshot.vehicleAvailable && snapshot.remembered?.id == remembered.id,
                                    onClick = { if (host.foreground && snapshot.vehicleAvailable && snapshot.remembered?.id == remembered.id) forget = remembered.id },
                                )
                            } }
                        })
                } } }
            }
            item("scan") {
                PreferenceCategory(title = stringResource(Res.string.device_parity_cext_scan_title))
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).searchFocusFlashOverlay(if (searchFocus == "external-scan") flashAlpha else 0f, highlightColor, 18.dp)) { CardListGroup {
                    item {
                        val label = when {
                            !snapshot.permissionGranted -> if (snapshot.locationRequired) Res.string.device_acceptance_cext_allow_location_permission else Res.string.device_acceptance_cext_allow_permission
                            !snapshot.bluetoothEnabled -> Res.string.device_acceptance_cext_enable_bluetooth
                            snapshot.locationRequired && !snapshot.locationEnabled -> Res.string.device_acceptance_cext_enable_location
                            snapshot.scanning -> Res.string.device_wiring_stop_scan
                            else -> Res.string.device_parity_cext_start_scan
                        }
                        BasicComponent(title = stringResource(if (!snapshot.bluetoothSupported) Res.string.device_acceptance_cext_unsupported_bluetooth else if (snapshot.scanning) Res.string.device_wiring_scanning else Res.string.device_parity_cext_scan_stopped),
                            summary = stringResource(when {
                                !snapshot.permissionGranted -> Res.string.device_acceptance_cext_permission_hint
                                snapshot.locationRequired && !snapshot.locationEnabled -> Res.string.device_acceptance_cext_location_hint
                                else -> Res.string.device_parity_cext_scan_hint
                            }), endActions = { AndroidDeviceExternalActionButton(
                                text = stringResource(label), enabled = snapshot.bluetoothSupported && host.foreground,
                                onClick = {
                                    if (host.foreground && snapshot.bluetoothSupported) {
                                        feedback.host(if (snapshot.scanning) DeviceHostAction.ExternalStopScan else DeviceHostAction.ExternalScan, emptyMap())
                                    }
                                },
                            ) })
                    }
                    if (snapshot.error.isNotBlank()) item { BasicComponent(title = stringResource(Res.string.device_acceptance_cext_error_title), summary = stringResource(externalErrorLabel(snapshot.error))) }
                    if (!snapshot.permissionGranted && snapshot.bluetoothSupported) item { BasicComponent(
                        title = stringResource(Res.string.device_acceptance_cext_permission_settings), enabled = host.foreground,
                        onClick = { if (host.foreground) feedback.host(DeviceHostAction.ExternalPermissionSettings, emptyMap()) }) }
                } }
            }
            if (snapshot.devices.isEmpty()) item("empty") {
                EmptyState(title = stringResource(Res.string.device_parity_cext_no_devices))
                Text(stringResource(Res.string.device_parity_cext_no_devices_hint), Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
            } else item("results") {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) { CardListGroup {
                    snapshot.devices.forEach { row -> item {
                        val labels = buildList {
                            add(stringResource(externalFamilyLabel(row.family)))
                            if (!row.family.supportsConnection && row.family != AndroidDeviceExternalFamily.UNKNOWN) add(stringResource(Res.string.device_parity_cext_identify_only))
                            if (snapshot.remembered?.id == row.id) add(stringResource(Res.string.device_acceptance_cext_remembered_tag))
                        }
                        BasicComponent(title = row.name.ifBlank { stringResource(Res.string.device_parity_cext_unnamed_device) }, summary = labels.joinToString(" · ") + "\n" + row.id,
                            endActions = { row.rssi?.let { Text(stringResource(Res.string.device_parity_cext_rssi, it), style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary) } },
                            onClick = { candidate = row; family = row.family; secret = if (row.family == AndroidDeviceExternalFamily.LANBAO) "666666" else "" })
                    } }
                } }
            }
        }
    }
}

internal fun androidDeviceNumber(value: Double?, digits: Int = 1, unit: String = ""): String {
    if (value == null || !value.isFinite()) return "—"
    val scale = when (digits) { 0 -> 1.0; 2 -> 100.0; 3 -> 1000.0; else -> 10.0 }
    val rounded = round(value * scale) / scale
    return (if (digits == 0) rounded.toLong().toString() else rounded.toString()) + if (unit.isEmpty()) "" else " " + unit
}

internal val DeviceExternalSnapshot.hasHomeTelemetry: Boolean
    get() = connected && vehicleAvailable && permissionGranted && bluetoothSupported && bluetoothEnabled &&
        connection in setOf("WAITING_DATA", "CONNECTED") && telemetryDevice != null && telemetryDevice.id == remembered?.id

@Composable
internal fun AndroidDeviceExternalPollSetting(selectedSec: Int, modifier: Modifier = Modifier) {
    val port = LocalDeviceHostPort.current
    var draft by remember(selectedSec) { mutableStateOf(DeviceExternalPollInterval.of(selectedSec).toString()) }
    val parsed = draft.toIntOrNull()?.takeIf(DeviceExternalPollInterval::valid)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InputPreference(
            value = draft,
            onValueChange = { draft = it.filter(Char::isDigit).take(3) },
            title = stringResource(Res.string.device_parity_cext_poll_title),
            hint = stringResource(Res.string.device_parity_cext_poll_hint),
            maxCount = 3,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            errorMessage = if (draft.isNotBlank() && parsed == null) stringResource(Res.string.device_parity_cext_poll_invalid) else "",
        )
        Button(
            onClick = { parsed?.let { port?.setExternalPollIntervalSec(it) } },
            enabled = parsed != null && parsed != selectedSec,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(Res.string.device_parity_cext_poll_save)) }
    }
}

@Composable
internal fun AndroidDeviceExternalRssiSetting(selectedDbm: Int, modifier: Modifier = Modifier) {
    val port = LocalDeviceHostPort.current
    var draft by remember(selectedDbm) { mutableStateOf(DeviceExternalNearbyRssi.of(selectedDbm).toString()) }
    val parsed = DeviceExternalNearbyRssi.parse(draft)
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InputPreference(
            value = draft,
            onValueChange = { draft = androidDeviceNearbyRssiDraft(it) },
            title = stringResource(Res.string.device_parity_cext_rssi_title),
            hint = stringResource(Res.string.device_parity_cext_rssi_hint),
            maxCount = 4,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            errorMessage = if (draft.isNotBlank() && draft != "-" && parsed == null) stringResource(Res.string.device_parity_cext_rssi_invalid) else "",
        )
        Button(
            onClick = { parsed?.let { port?.setExternalNearbyRssiDbm(it) } },
            enabled = parsed != null && parsed != selectedDbm,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(Res.string.device_parity_cext_rssi_save)) }
    }
}

/** 只保留可选负号和最多三位数字，方便填写 dBm。 */
internal fun androidDeviceNearbyRssiDraft(raw: String): String {
    val negative = raw.trimStart().startsWith("-") || raw.trimStart().startsWith("−")
    val digits = raw.filter(Char::isDigit).take(3)
    return when {
        digits.isEmpty() -> if (negative) "-" else ""
        negative -> "-$digits"
        else -> digits
    }
}

@Composable
internal fun AndroidDeviceExternalTelemetry(snapshot: DeviceExternalSnapshot, onClick: (() -> Unit)? = null, collapseCells: Boolean = false) {
    val device = snapshot.telemetryDevice ?: snapshot.remembered ?: return
    val unknown = "—"
    val mos = when {
        snapshot.mosChargeOn == null && snapshot.mosDischargeOn == null -> unknown
        else -> listOfNotNull(
            snapshot.mosChargeOn?.let { stringResource(if (it) Res.string.device_acceptance_cext_mos_on else Res.string.device_acceptance_cext_mos_off) + " / " },
            snapshot.mosDischargeOn?.let { stringResource(if (it) Res.string.device_acceptance_cext_mos_on else Res.string.device_acceptance_cext_mos_off) },
        ).joinToString("")
    }
    fun chargeClock(timeMs: Long?): String =
        timeMs?.takeIf { it > 0 }?.let { formatHomeLocalDateTime(it, "HH:mm") } ?: unknown
    @Composable fun chargeDuration(minutes: Double?): String {
        if (minutes == null || !minutes.isFinite() || minutes <= 0) return unknown
        val total = minutes.toInt().coerceAtLeast(1)
        val hours = total / 60
        val mins = total % 60
        return when {
            hours == 0 -> stringResource(Res.string.battery_charge_minutes, mins)
            mins == 0 -> stringResource(Res.string.battery_charge_hours, hours)
            else -> stringResource(Res.string.battery_charge_hours_minutes, hours, mins)
        }
    }
    // 仅在本场充电估算可用时展示，未充电不占三格未知。
    val chargeValues = if (snapshot.chargeStartedAtMs != null || snapshot.chargeRemainingMin != null) listOf(
        Res.string.device_acceptance_cext_charge_start to chargeClock(snapshot.chargeStartedAtMs),
        Res.string.device_acceptance_cext_full_in to chargeDuration(snapshot.chargeRemainingMin),
        Res.string.device_acceptance_cext_full_at to chargeClock(snapshot.chargeFinishAtMs),
    ) else emptyList()
    val values = chargeValues + listOf(
        Res.string.device_acceptance_cext_soc to (snapshot.displaySoc?.let { "$it%" } ?: unknown),
        Res.string.device_acceptance_cext_voltage to androidDeviceNumber(snapshot.voltage, 2),
        Res.string.device_acceptance_cext_current to androidDeviceNumber(snapshot.current, 2),
        Res.string.device_acceptance_cext_power to androidDeviceNumber(snapshot.power, 0),
        Res.string.device_acceptance_cext_delta to androidDeviceNumber(snapshot.deltaVoltage?.times(1000), 0),
        Res.string.device_acceptance_cext_temperature to androidDeviceNumber(snapshot.temperature, 1),
        Res.string.device_acceptance_cext_charge_state to stringResource(when (snapshot.chargeState) {
            "CHARGING" -> Res.string.device_acceptance_cext_charging
            "DISCHARGING" -> Res.string.device_acceptance_cext_discharging
            "IDLE" -> Res.string.device_acceptance_cext_idle
            else -> Res.string.device_wiring_unknown
        }),
        Res.string.device_acceptance_cext_remaining to androidDeviceNumber(snapshot.remainingCapacityAh, 2),
        Res.string.device_acceptance_cext_nominal to androidDeviceNumber(snapshot.nominalCapacityAh, 2),
        Res.string.device_acceptance_cext_cycles to (snapshot.cycleCount?.toString() ?: unknown),
        Res.string.device_acceptance_cext_cells to (snapshot.cellCount?.toString() ?: unknown),
        Res.string.device_acceptance_cext_mos to mos,
        Res.string.device_acceptance_cext_protection to snapshot.protectionText.ifBlank { unknown },
        Res.string.device_acceptance_cext_software to snapshot.softwareVersion.ifBlank { unknown },
        Res.string.device_acceptance_cext_hardware to snapshot.hardwareVersion.ifBlank { unknown },
    )
    val surface = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)
    MediaHomeSurfaceCard(surface.then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(device.name.ifBlank { stringResource(Res.string.device_parity_cext_unnamed_device) }, Modifier.weight(1f), style = COUITheme.textStyles.bodyM, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(externalConnectionLabel(snapshot)), Modifier.weight(1f),
                    style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary, textAlign = TextAlign.End, maxLines = 2)
            }
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                values.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (label, value) -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(stringResource(label), style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary, maxLines = 2)
                        Text(value, style = COUITheme.textStyles.headlineXS, color = if (snapshot.stale) COUITheme.colorScheme.labelTertiary else COUITheme.colorScheme.labelPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } }
                } }
            }
            if (snapshot.cellVoltages.isNotEmpty()) {
                var cellsOpen by remember(snapshot.remembered?.id, collapseCells) { mutableStateOf(!collapseCells) }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp).then(
                    if (collapseCells) Modifier.clickable { cellsOpen = !cellsOpen } else Modifier
                ), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (collapseCells) Res.string.device_acceptance_cext_cell_fold else Res.string.device_acceptance_cext_cell_list),
                        Modifier.weight(1f), style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                    if (collapseCells) Text(stringResource(if (cellsOpen) Res.string.ride_parity_collapse else Res.string.ride_parity_expand),
                        style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
                }
                if (cellsOpen) Text(snapshot.cellVoltages.mapIndexed { index, value ->
                    "${index + 1}:" + if (value.isFinite()) androidDeviceNumber(value, 3) else unknown
                }.joinToString("  "), Modifier.padding(top = 4.dp), style = COUITheme.textStyles.bodyS)
            }
            if (snapshot.temperatures.isNotEmpty()) {
                Text(stringResource(Res.string.device_acceptance_cext_temp_list) + " " +
                    snapshot.temperatures.joinToString(" / ") { androidDeviceNumber(it, 1) },
                    Modifier.padding(top = 8.dp), style = COUITheme.textStyles.bodyS)
            }
            val lastData = when {
                snapshot.lastDataAtMs > 0 && snapshot.lastDataLabel.isNotBlank() ->
                    stringResource(Res.string.device_acceptance_cext_last_update, snapshot.lastDataLabel)
                snapshot.soc == null && snapshot.lastSoc != null -> stringResource(Res.string.device_acceptance_cext_last_soc, snapshot.lastSoc.toString())
                snapshot.stale -> stringResource(Res.string.device_acceptance_cext_stale)
                else -> stringResource(Res.string.device_acceptance_cext_no_data)
            }
            Text(lastData, Modifier.padding(top = 12.dp), style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
            Text(stringResource(Res.string.device_acceptance_cext_sign_note), Modifier.padding(top = 4.dp),
                style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelTertiary)
        }
    }
}
