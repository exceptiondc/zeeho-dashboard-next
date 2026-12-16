package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.data.AppState
import io.github.lswlc33.zeehocoui.resources.*
import io.github.lswlc33.zeehocoui.surfaces.SystemSurfacesController
import io.github.lswlc33.zeehocoui.surfaces.SystemSurfacesResult
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SystemSurfacesPage(controller: SystemSurfacesController, app: AppState, onBack: () -> Unit) {
    val state by controller.state.collectAsState()
    val historyHost = LocalHistoryHostPort.current
    val snackbar = remember(controller, app.accountEpoch, app.vehicleEpoch) { SnackbarHostState() }
    val task = rememberUiTask(snackbar)
    val scope = rememberCoroutineScope()
    var reportedError by remember(snackbar) { mutableStateOf("") }

    fun runAction(notifySuccess: Boolean = true, action: suspend () -> SystemSurfacesResult) {
        val identity = controller.repository.captureFeatureIdentity()
        task.run {
            val result = try { action() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { SystemSurfacesResult(false, "SURFACE_HOST_ERROR") }
            if (!controller.repository.featureIdentityCurrent(identity)) return@run
            reportedError = controller.state.value.errorCode
            val message = if (!result.ok) Res.string.widget_error else if (notifySuccess) Res.string.sys_done else null
            if (message != null) scope.launch { snackbar.showSnackbar(getString(message)) }
        }
    }

    LaunchedEffect(controller, snackbar, state.errorCode, task.busy) {
        if (task.busy) return@LaunchedEffect
        val error = controller.state.value.errorCode
        if (error.isEmpty()) reportedError = ""
        else if (error != "CANCELLED" && error != reportedError) {
            reportedError = error
            snackbar.showSnackbar(getString(Res.string.widget_error))
        }
    }

    var consent by remember { mutableStateOf("") }
    var consentEpoch by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var themeSheetOpen by remember { mutableStateOf(false) }
    var editingSlot by remember { mutableStateOf<WidgetStatSlot?>(null) }
    var statsSegment by remember { mutableStateOf(WidgetStatsSegment.Default) }
    var compactSheet by remember { mutableStateOf("") }

    val busy = task.busy || state.busy
    val chargingStatsActive = statsSegment == WidgetStatsSegment.Charging
    val canShare = app.accountsLoaded && app.vehicle != null && state.supported
    val displayedStats = remember(state.stats) { visibleWidgetStats(state.stats) }
    val displayedMediumStats = remember(state.mediumStats) { visibleMediumStats(state.mediumStats) }
    val displayedChargingStats = remember(state.chargingStats) { visibleChargingStats(state.chargingStats) }
    val displayedMediumChargingStats = remember(state.mediumChargingStats, state.mediumStats) {
        visibleMediumChargingStats(state.mediumChargingStats, state.mediumStats)
    }
    val compactOptions = remember { listOf("soc","range","voltage","current","power","total","today","last","duration",
        "tireFront","tireRear","tireTempFront","tireTempRear","integral","unread")
        .mapNotNull { key -> widgetStatOptions.firstOrNull { it.first == key }?.let { key to it.second } } }
    val compactLabels = compactOptions.associate { (key, labelRes) -> key to stringResource(labelRes) }
    fun compactLabel(key: String): String = compactLabels[key] ?: key

    LaunchedEffect(controller) { runAction(notifySuccess = false) { controller.synchronize() } }
    LaunchedEffect(app.accountEpoch, app.vehicleEpoch) {
        consent = ""
        consentEpoch = null
        themeSheetOpen = false
        editingSlot = null
        statsSegment = WidgetStatsSegment.Default
    }

    fun requestConsent(kind: String) {
        consentEpoch = app.accountEpoch to app.vehicleEpoch
        consent = kind
    }

    fun presentation(
        vehicle: Boolean = state.liveVehicle,
        charging: Boolean = state.liveCharging,
        name: Boolean = state.showName,
        time: Boolean = state.showTime,
        dark: Int = state.darkMode,
        stats: List<String> = state.stats,
        hidden: Boolean = state.statsHidden,
        leading: String = state.compactLeading,
        trailing: String = state.compactTrailing,
        chargingStats: List<String> = state.chargingStats,
        mediumStats: List<String> = state.mediumStats,
        mediumChargingStats: List<String> = state.mediumChargingStats,
    ) {
        runAction {
            controller.setPresentation(
                vehicle, charging, name, time, dark, stats, hidden, leading, trailing,
                chargingStats, mediumStats, mediumChargingStats,
            )
        }
    }

    val themeLabels = listOf(
        -1 to Res.string.widget_theme_system,
        0 to Res.string.widget_theme_light,
        1 to Res.string.widget_theme_dark,
    )
    val currentThemeLabel = stringResource(
        themeLabels.firstOrNull { it.first == state.darkMode }?.second ?: Res.string.widget_theme_system
    )

    val sharingStatusText = when {
        !state.appGroupAvailable -> stringResource(Res.string.widget_status_appgroup_missing)
        state.enabled -> stringResource(Res.string.widget_status_sharing_on)
        else -> stringResource(Res.string.widget_status_sharing_off)
    }

    val liveStatusText = when {
        !state.liveActivityAuthorized -> stringResource(Res.string.widget_status_live_denied)
        !state.enabled || (!state.liveVehicle && !state.liveCharging) -> stringResource(Res.string.widget_status_live_off)
        state.liveActivityOutcome in setOf("started", "updated") -> stringResource(Res.string.widget_status_live_active)
        else -> stringResource(Res.string.widget_status_live_ready)
    }

    val keepAliveStatusText = when (state.keepAliveStatus) {
        "off" -> stringResource(Res.string.widget_keepalive_off)
        "permission_required" -> stringResource(Res.string.widget_keepalive_need_perm)
        "waiting_for_charge" -> stringResource(Res.string.widget_keepalive_waiting_charge)
        "running" -> if (state.keepAliveActive) stringResource(Res.string.widget_keepalive_running)
            else stringResource(Res.string.widget_keepalive_need_perm)
        "system_error" -> stringResource(Res.string.widget_error)
        else -> if (state.keepAliveMode == "charging") stringResource(Res.string.widget_keepalive_waiting_charge)
            else stringResource(Res.string.widget_keepalive_need_perm)
    }

    val locationAuthLabel = when (state.locationAuth) {
        "always" -> stringResource(Res.string.widget_location_auth_always)
        "whenInUse" -> stringResource(Res.string.widget_location_auth_when_in_use)
        "denied" -> stringResource(Res.string.widget_location_auth_denied)
        else -> stringResource(Res.string.widget_location_auth_unset)
    }

    CouiPage(
        title = stringResource(Res.string.widget_title),
        onBack = onBack,
        snackbarHostState = snackbar,
        overlays = {
            CouiOverlayDialog(
                show = consent.isNotEmpty(),
                title = stringResource(
                    if (consent == "background") Res.string.widget_background_confirm else Res.string.widget_enable_confirm
                ),
                summary = stringResource(
                    if (consent == "background") Res.string.widget_background_body else Res.string.widget_enable_body
                ),
                onDismissRequest = { consent = "" },
            ) {
                DialogButtonBar(
                    negative = DialogButtonBarAction(stringResource(Res.string.ios_cancel)) { consent = "" },
                    positive = DialogButtonBarAction(stringResource(Res.string.ios_confirm), recommended = true) {
                        val approved = consent
                        val expected = consentEpoch ?: return@DialogButtonBarAction
                        consent = ""
                        consentEpoch = null
                        runAction {
                            if (approved == "background") {
                                controller.setBackgroundRefresh(
                                    true,
                                    credentialApproved = true,
                                    expectedAccountEpoch = expected.first,
                                    expectedVehicleEpoch = expected.second,
                                )
                            } else {
                                controller.setEnabled(
                                    true,
                                    expectedAccountEpoch = expected.first,
                                    expectedVehicleEpoch = expected.second,
                                )
                            }
                        }
                    },
                )
            }

            CouiBottomSheet(
                show = themeSheetOpen,
                title = stringResource(Res.string.widget_theme),
                onDismiss = { themeSheetOpen = false },
            ) {
                Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                    themeLabels.forEachIndexed { idx, (value, labelRes) ->
                        val choose = {
                            themeSheetOpen = false
                            if (!busy && state.darkMode != value) presentation(dark = value)
                        }
                        BasicComponent(
                            title = stringResource(labelRes),
                            endActions = { RadioButton(selected = state.darkMode == value, onClick = choose) },
                            onClick = choose,
                        )
                        if (idx < themeLabels.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }

            CouiBottomSheet(
                show = compactSheet.isNotEmpty(),
                title = stringResource(if (compactSheet == "leading") Res.string.widget_compact_leading else Res.string.widget_compact_trailing),
                onDismiss = { compactSheet = "" },
            ) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)
                ) {
                    val kind = compactSheet
                    val currentKey = if (kind == "leading") state.compactLeading else state.compactTrailing
                    compactOptions.forEachIndexed { idx, (key, labelRes) ->
                        val choose = {
                            compactSheet = ""
                            if (!busy && key != currentKey) {
                                if (kind == "leading") presentation(leading = key) else presentation(trailing = key)
                            }
                        }
                        BasicComponent(
                            title = stringResource(labelRes),
                            endActions = { RadioButton(selected = currentKey == key, onClick = choose) },
                            onClick = choose,
                        )
                        if (idx < compactOptions.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }

            val slot = editingSlot
            val slotLabelRes = slot?.let {
                if (it.size == WidgetStatSize.Medium) mediumSlotLabels[it.index] else widgetSlotLabels[it.index]
            }
            CouiBottomSheet(
                show = slot != null,
                title = slotLabelRes?.let { stringResource(it) },
                onDismiss = { editingSlot = null },
            ) {
                if (slot != null) {
                    val sheetStats = when (slot.size) {
                        WidgetStatSize.Medium ->
                            if (chargingStatsActive) displayedMediumChargingStats else displayedMediumStats
                        WidgetStatSize.Large -> if (chargingStatsActive) displayedChargingStats else displayedStats
                    }
                    val currentKey = sheetStats.getOrElse(slot.index) { widgetStatOptions.first().first }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 16.dp)
                    ) {
                        widgetStatOptions.forEachIndexed { idx, (key, labelRes) ->
                            val choose = {
                                editingSlot = null
                                if (!busy) {
                                    val next = when (slot.size) {
                                        WidgetStatSize.Medium -> replaceMediumWidgetStat(sheetStats, slot.index, key)
                                        WidgetStatSize.Large -> replaceWidgetStat(sheetStats, slot.index, key)
                                    }
                                    when {
                                        slot.size == WidgetStatSize.Medium && chargingStatsActive ->
                                            presentation(mediumChargingStats = next)
                                        slot.size == WidgetStatSize.Medium -> presentation(mediumStats = next)
                                        chargingStatsActive -> presentation(chargingStats = next)
                                        else -> presentation(stats = next)
                                    }
                                }
                            }
                            BasicComponent(
                                title = stringResource(labelRes),
                                endActions = { RadioButton(selected = currentKey == key, onClick = choose) },
                                onClick = choose,
                            )
                            if (idx < widgetStatOptions.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        },
    ) {
        // 1. Status overview
        item(key = "sec-status") {
            PreferenceCategory(title = stringResource(Res.string.widget_section_status))
        }
        item(key = "card-status") {
            RowsCard {
                item {
                    BasicComponent(
                        title = stringResource(Res.string.ios_vehicles),
                        endActions = {
                            SurfaceTrailingText(
                                app.vehicle?.name?.takeIf { it.isNotBlank() }
                                    ?: stringResource(Res.string.widget_needs_vehicle)
                            )
                        },
                    )
                }
                item {
                    BasicComponent(
                        title = stringResource(Res.string.widget_status_sharing),
                        endActions = { SurfaceTrailingText(sharingStatusText, error = !state.appGroupAvailable) },
                    )
                }
                item {
                    BasicComponent(
                        title = stringResource(Res.string.widget_status_live),
                        endActions = { SurfaceTrailingText(liveStatusText, error = !state.liveActivityAuthorized) },
                    )
                }
                item {
                    BasicComponent(
                        title = stringResource(Res.string.widget_keepalive_status),
                        endActions = {
                            SurfaceTrailingText(
                                keepAliveStatusText,
                                error = state.keepAliveMode != "off" && state.locationAuth == "denied",
                            )
                        },
                    )
                }
            }
        }

        // 2. Home screen widget sharing & sync
        item(key = "sec-sharing") {
            PreferenceCategory(title = stringResource(Res.string.widget_section_sharing))
        }
        item(key = "card-sharing") {
            RowsCard {
                item {
                    SwitchPreference(
                        title = stringResource(Res.string.widget_enable),
                        summary = stringResource(Res.string.widget_enable_hint),
                        checked = state.enabled,
                        enabled = !busy && (canShare || state.enabled),
                        onCheckedChange = { checked ->
                            if (checked) requestConsent("sharing") else runAction { controller.setEnabled(false) }
                        },
                    )
                }
                item {
                    SwitchPreference(
                        title = stringResource(Res.string.widget_background),
                        summary = stringResource(Res.string.widget_background_hint),
                        checked = state.backgroundRefresh,
                        enabled = !busy && state.enabled,
                        onCheckedChange = { checked ->
                            if (checked) requestConsent("background") else runAction { controller.setBackgroundRefresh(false) }
                        },
                    )
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        LoadingButton(
                            text = stringResource(Res.string.widget_sync),
                            isLoading = busy,
                            loadingText = stringResource(Res.string.ios_working),
                            enabled = state.enabled && canShare,
                            onClick = {
                                runAction {
                                    val result = controller.refresh()
                                    val error = controller.repository.state.value.error
                                    if (error.isBlank()) result else SystemSurfacesResult(false, error)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            materialBackdrop = false,
                        )
                    }
                }
            }
        }

        // 3. Live Activities (Dynamic Island & Lock Screen)
        item(key = "sec-live") {
            PreferenceCategory(title = stringResource(Res.string.widget_section_live_activity))
        }
        item(key = "card-live") {
            RowsCard {
                item {
                    SwitchPreference(
                        title = stringResource(Res.string.widget_vehicle_activity),
                        checked = state.liveVehicle,
                        enabled = !busy && state.enabled,
                        onCheckedChange = { presentation(vehicle = it) },
                    )
                }
                item {
                    SwitchPreference(
                        title = stringResource(Res.string.widget_charging_activity),
                        checked = state.liveCharging,
                        enabled = !busy && state.enabled,
                        onCheckedChange = { presentation(charging = it) },
                    )
                }
            }
        }

        // 3b. Dynamic Island compact parameters (two numeric values only)
        item(key = "card-compact") {
            RowsCard {
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.widget_compact_leading),
                        summary = stringResource(Res.string.widget_compact_hint),
                        enabled = !busy && state.enabled,
                        endActions = { SurfaceTrailingText(compactLabel(state.compactLeading)) },
                        onClick = { compactSheet = "leading" },
                    )
                }
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.widget_compact_trailing),
                        enabled = !busy && state.enabled,
                        endActions = { SurfaceTrailingText(compactLabel(state.compactTrailing)) },
                        onClick = { compactSheet = "trailing" },
                    )
                }
            }
        }

        // 4. Background Location Keep-Alive (Off / Charging-only / Always)
        item(key = "sec-keepalive") {
            PreferenceCategory(title = stringResource(Res.string.widget_section_keepalive))
        }
        item(key = "card-keepalive") {
            val options = listOf(
                Triple("off", Res.string.widget_keepalive_off, Res.string.widget_keepalive_off_hint),
                Triple("charging", Res.string.widget_keepalive_charging, Res.string.widget_keepalive_charging_hint),
                Triple("always", Res.string.widget_keepalive_always, Res.string.widget_keepalive_always_hint),
            )
            RowsCard {
                options.forEach { (mode, titleRes, hintRes) ->
                    item {
                        val selected = state.keepAliveMode == mode
                        val select = {
                            if (!busy && !selected) runAction { controller.setKeepAliveMode(mode) }
                        }
                        BasicComponent(
                            title = stringResource(titleRes),
                            summary = stringResource(hintRes),
                            enabled = !busy && state.supported,
                            endActions = {
                                RadioButton(
                                    selected = selected,
                                    enabled = !busy && state.supported,
                                    onClick = select,
                                )
                            },
                            onClick = select,
                        )
                    }
                }
                if (state.keepAliveMode != "off") {
                    item {
                        ArrowPreference(
                            title = stringResource(Res.string.widget_location_auth),
                            summary = if (state.locationAuth != "always") stringResource(Res.string.widget_keepalive_open_settings) else null,
                            endActions = {
                                SurfaceTrailingText(
                                    locationAuthLabel,
                                    error = state.locationAuth == "denied",
                                )
                            },
                            onClick = { historyHost?.openLocationSettings() },
                        )
                    }
                }
            }
        }

        // 5. Widget Appearance
        item(key = "sec-appearance") {
            PreferenceCategory(title = stringResource(Res.string.widget_section_appearance))
        }
        item(key = "card-appearance") {
            RowsCard {
                item {
                    SwitchPreference(
                        title = stringResource(Res.string.widget_show_name),
                        checked = state.showName,
                        enabled = !busy && state.enabled,
                        onCheckedChange = { presentation(name = it) },
                    )
                }
                item {
                    SwitchPreference(
                        title = stringResource(Res.string.widget_show_time),
                        checked = state.showTime,
                        enabled = !busy && state.enabled,
                        onCheckedChange = { presentation(time = it) },
                    )
                }
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.widget_theme),
                        enabled = !busy && state.enabled,
                        endActions = { SurfaceTrailingText(currentThemeLabel) },
                        onClick = { themeSheetOpen = true },
                    )
                }
            }
        }

        // 6. Statistics: the 4×2 (two slots) and 4×4 (six slots) lists are stored and edited separately.
        item(key = "sec-stats") {
            PreferenceCategory(title = stringResource(Res.string.widget_section_stats))
        }
        item(key = "card-stats") {
            RowsCard {
                item {
                    SwitchPreference(
                        title = stringResource(Res.string.widget_show_statistics),
                        summary = stringResource(Res.string.widget_stats_hint),
                        checked = !state.statsHidden,
                        enabled = !busy && state.enabled,
                        onCheckedChange = { presentation(hidden = !it) },
                    )
                }
                item {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(Res.string.widget_stats_mode_hint),
                            style = COUITheme.textStyles.bodyM,
                            color = COUITheme.colorScheme.labelSecondary,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp),
                        )
                        ChipTabRow(
                            tabs = listOf(
                                Res.string.widget_stats_mode_default,
                                Res.string.widget_stats_mode_charging,
                            ).map { stringResource(it) },
                            selectedTabIndex = statsSegment.ordinal,
                            onTabSelected = { index ->
                                if (!busy) statsSegment = WidgetStatsSegment.entries.getOrNull(index)
                                    ?: WidgetStatsSegment.Default
                            },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
        if (state.enabled && !state.statsHidden) {
            item(key = "sec-stats-medium") {
                PreferenceCategory(title = stringResource(Res.string.widget_stats_medium_title))
            }
            item(key = "card-stats-medium") {
                val activeStats = if (chargingStatsActive) displayedMediumChargingStats else displayedMediumStats
                RowsCard {
                    mediumSlotLabels.forEachIndexed { slotIndex, titleRes ->
                        val fieldKey = activeStats.getOrElse(slotIndex) { widgetStatOptions.first().first }
                        val fieldLabel = widgetStatOptions.firstOrNull { it.first == fieldKey }?.second
                            ?: Res.string.widget_stat_total
                        item(key = "medium_$slotIndex") {
                            ArrowPreference(
                                title = stringResource(titleRes),
                                enabled = !busy,
                                endActions = { SurfaceTrailingText(stringResource(fieldLabel)) },
                                onClick = { editingSlot = WidgetStatSlot(WidgetStatSize.Medium, slotIndex) },
                            )
                        }
                    }
                }
            }
            item(key = "sec-stats-large") {
                PreferenceCategory(title = stringResource(Res.string.widget_stats_large_title))
            }
            item(key = "card-stats-large") {
                val activeStats = if (chargingStatsActive) displayedChargingStats else displayedStats
                RowsCard {
                    widgetSlotLabels.forEachIndexed { slotIndex, titleRes ->
                        val fieldKey = activeStats.getOrElse(slotIndex) { widgetStatOptions.first().first }
                        val fieldLabel = widgetStatOptions.firstOrNull { it.first == fieldKey }?.second
                            ?: Res.string.widget_stat_total
                        item(key = "large_$slotIndex") {
                            ArrowPreference(
                                title = stringResource(titleRes),
                                enabled = !busy,
                                endActions = { SurfaceTrailingText(stringResource(fieldLabel)) },
                                onClick = { editingSlot = WidgetStatSlot(WidgetStatSize.Large, slotIndex) },
                            )
                        }
                    }
                }
            }
        }

    }
}

@Composable
private fun SurfaceTrailingText(text: String, error: Boolean = false) {
    Text(
        text = text,
        style = COUITheme.textStyles.bodyM,
        color = if (error) COUITheme.colorScheme.error else COUITheme.colorScheme.labelTertiary,
    )
}

/** 当前正在编辑的统计格：4×2 两格与 4×4 六格各自定位，不共用槽位编号。 */
private enum class WidgetStatsSegment { Default, Charging }

private enum class WidgetStatSize { Medium, Large }
private data class WidgetStatSlot(val size: WidgetStatSize, val index: Int)

private val mediumSlotLabels = listOf(
    Res.string.widget_medium_slot_top, Res.string.widget_medium_slot_bottom,
)

private val widgetSlotLabels = listOf(
    Res.string.widget_slot_tl, Res.string.widget_slot_tm, Res.string.widget_slot_tr,
    Res.string.widget_slot_bl, Res.string.widget_slot_bm, Res.string.widget_slot_br,
)

private val widgetStatOptions = listOf(
    "today" to Res.string.widget_stat_today,
    "last" to Res.string.widget_stat_last,
    "duration" to Res.string.widget_stat_duration,
    "total" to Res.string.widget_stat_total,
    "soc" to Res.string.widget_stat_soc,
    "range" to Res.string.widget_stat_range,
    "voltage" to Res.string.widget_stat_voltage,
    "current" to Res.string.widget_stat_current,
    "power" to Res.string.widget_stat_power,
    "chargeState" to Res.string.widget_stat_charge_state,
    "fullAt" to Res.string.widget_stat_full_at,
    "charged" to Res.string.widget_stat_charged,
    "tireFront" to Res.string.widget_stat_tire_front,
    "tireRear" to Res.string.widget_stat_tire_rear,
    "tirePair" to Res.string.widget_stat_tire_pair,
    "tireTempFront" to Res.string.widget_stat_tire_temp_front,
    "tireTempRear" to Res.string.widget_stat_tire_temp_rear,
    "integral" to Res.string.widget_stat_integral,
    "unread" to Res.string.widget_stat_unread,
)

internal fun visibleWidgetStats(stats: List<String>): List<String> {
    val allowed = widgetStatOptions.map { it.first }
    val defaults = listOf("total", "tireFront", "tireRear", "voltage", "integral", "range")
    return (stats.filter { it in allowed } + defaults + allowed).distinct().take(6)
}

/** 4×2 中号两格默认顺序，与原生 `WidgetStatField.defaultMedium` 保持一致。 */
private val mediumStatDefaults = listOf("total", "tirePair")

/** 4×2 中号两格统计；与大号六格各自独立，改大号不会重排这里。 */
internal fun visibleMediumStats(stats: List<String>): List<String> {
    val allowed = widgetStatOptions.map { it.first }
    return (stats.filter { it in allowed } + mediumStatDefaults + allowed).distinct().take(2)
}

/** 4×2 充电态两格：空配置时与原生一致，回落到日常中号顺序而不是另造一套默认值。 */
internal fun visibleMediumChargingStats(stats: List<String>, daily: List<String> = emptyList()): List<String> {
    val allowed = widgetStatOptions.map { it.first }
    val fallback = (daily.filter { it in allowed } + mediumStatDefaults + allowed).distinct().take(2)
    return (stats.filter { it in allowed } + fallback + allowed).distinct().take(2)
}

/** Selecting an occupied field swaps slots, keeping the native unique-field contract. */
internal fun visibleChargingStats(stats: List<String>): List<String> {
    val allowed = widgetStatOptions.map { it.first }
    val defaults = listOf("voltage", "current", "power", "soc", "range", "total")
    return (stats.filter { it in allowed } + defaults + allowed).distinct().take(6)
}

/** 4×2 内选择已在另一格出现的指标时交换两格，和 4×4 的规则一致。 */
internal fun replaceMediumWidgetStat(stats: List<String>, slot: Int, selected: String): List<String> {
    require(slot in 0..1 && widgetStatOptions.any { it.first == selected })
    val result = visibleMediumStats(stats).toMutableList()
    val existing = result.indexOf(selected)
    if (existing >= 0) result[existing] = result[slot]
    result[slot] = selected
    return result
}

internal fun replaceWidgetStat(stats: List<String>, slot: Int, selected: String): List<String> {
    require(slot in 0..5 && widgetStatOptions.any { it.first == selected })
    val result = visibleWidgetStats(stats).toMutableList()
    val existing = result.indexOf(selected)
    if (existing >= 0) result[existing] = result[slot]
    result[slot] = selected
    return result
}
