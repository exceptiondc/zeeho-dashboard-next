package io.github.lswlc33.zeehocoui.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import io.github.lswlc33.zeehocoui.data.*
import io.github.lswlc33.zeehoshared.BatteryAnalysis
import kotlinx.serialization.json.JsonObject

/** Platform storage only. Cloud reads always use AppRepository.callFeature in common code. */
data class HistoryReadRequest(
    val identity: AppFeatureIdentity,
    val range: String = "24h",
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val includeAnalysis: Boolean = false,
    val force: Boolean = false,
    /** Read only the persisted battery_info voltage/temperature observations. */
    val telemetryOnly: Boolean = false,
)

data class HistoryHostReadout(
    val identity: AppFeatureIdentity,
    val samples: List<AppHistorySample> = emptyList(),
    val analysis: BatteryAnalysis = BatteryAnalysis(),
    val chargeHistory: JsonObject? = null,
    val localAnalysisAvailable: Boolean = false,
    val error: Boolean = false,
    /** Charging points and the first valid point after missing timestamps break SOC interpolation. */
    val socBreaks: Set<Long> = emptySet(),
    val externalBms: Boolean = false,
)

/** Local manual pack specifications. An empty pair clears the override, never substitutes SOC/SOH. */
data class HistoryBatterySpec(val voltage: Double?, val ampHours: Double?, val series: Int?, val dual: Boolean) {
    val valid: Boolean get() = (voltage == null && ampHours == null ||
        voltage?.let { it.isFinite() && it in 1.0..160.0 } == true &&
            ampHours?.let { it.isFinite() && it in 0.1..5000.0 } == true) && (series == null || series in 1..40)
}

internal fun historyBatterySpec(voltage: String, ampHours: String, series: String, dual: Boolean): HistoryBatterySpec? {
    if ((voltage.isBlank()) != (ampHours.isBlank())) return null
    val v = if (voltage.isBlank()) null else voltage.toDoubleOrNull() ?: return null
    val a = if (ampHours.isBlank()) null else ampHours.toDoubleOrNull() ?: return null
    val cells = if (series.isBlank()) null else series.toIntOrNull() ?: return null
    return HistoryBatterySpec(v, a, cells, dual).takeIf { it.valid }
}

/**
 * Shared vehicle/ride map values use the service GCJ-02 basis. `latitude` remains first and
 * `longitude` second; common code never applies a visual offset or swaps axes. Both platforms
 * preserve this basis for China map overlays and convert WGS-84 device fixes to GCJ-02 for
 * comparisons and camera fitting. iOS retains WGS-84 separately for geocoding/navigation APIs.
 */
data class HistoryMapPoint(val latitude: Double, val longitude: Double, val gapBefore: Boolean = false, val speedKmh: Double? = null)
enum class HistoryMapMode { Vehicle, Me, Both }
enum class HistoryMapLocationError { Permission, NoService, Timeout, Unsupported, Other }
data class HistoryMapLocationState(
    val point: HistoryMapPoint? = null, val locating: Boolean = false, val error: HistoryMapLocationError? = null,
    val headingDegrees: Double? = null,
)
enum class HistoryMapNavigationProvider { Amap, Baidu, Tencent, Google }
data class HistoryMapRequest(
    val identity: AppFeatureIdentity,
    val visible: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val track: List<HistoryMapPoint> = emptyList(),
    val recenter: Int = 0,
    /** Callers increment this when a device fix is needed; composing a map never requests permission. */
    val locate: Int = 0,
    /** Keep device location updates active only while the parking page is visible and focused. */
    val locationActive: Boolean = false,
    /** Home previews allow the enclosing card to handle taps; detail maps accept gestures. */
    val interactive: Boolean = true,
    val satellite: Boolean = false,
    /** Null keeps the ride-map behaviour; parking explicitly chooses its displayed positions. */
    val mode: HistoryMapMode? = null,
    val zoom: Double = 16.0,
    val onLocation: ((HistoryMapLocationState) -> Unit)? = null,
    val playhead: HistoryMapPoint? = null,
    val followPlayhead: Boolean = false,
    val viewportAction: String = "",
    val viewportActionId: Int = 0,
    /** Explicit consent for this expanded ride; it never changes the Home privacy preference. */
    val rideVisible: Boolean = false,
    /** Interactive parking keeps its viewport across position refreshes; previews still follow. */
    val preserveViewportOnPositionUpdate: Boolean = false,
)

/** Implementations must revalidate both the shared capture and native storage receipt after IO. */
interface HistoryHostPort {
    suspend fun read(request: HistoryReadRequest): HistoryHostReadout?
    suspend fun saveBatterySpec(identity: AppFeatureIdentity, spec: HistoryBatterySpec): Boolean
    suspend fun batteryRange(identity: AppFeatureIdentity): BatteryRangeReadout? = null
    suspend fun saveBatteryRange(identity: AppFeatureIdentity, preferences: BatteryRangePreferences): Boolean = false
    fun navigate(identity: AppFeatureIdentity, latitude: Double, longitude: Double, address: String): Boolean
    fun navigate(identity: AppFeatureIdentity, latitude: Double, longitude: Double, address: String,
        provider: HistoryMapNavigationProvider): Boolean = navigate(identity, latitude, longitude, address)
    fun supportedMapProviders(): List<String> = listOf("amap", "amap2", "amap3")
    @Composable fun mapProvider(): String = "amap"
    suspend fun saveMapProvider(provider: String): Boolean = false
    fun openLocationSettings(): Boolean = false
    suspend fun address(identity: AppFeatureIdentity, latitude: Double, longitude: Double): String? = null
    @Composable fun MapSurface(request: HistoryMapRequest, modifier: Modifier = Modifier)
}

val LocalHistoryHostPort = staticCompositionLocalOf<HistoryHostPort?> { null }

internal fun AppState.historyIdentity(): AppFeatureIdentity? =
    if (account == null || vehicle == null) null else AppFeatureIdentity(
        currentAccountId, selectedVehicleAccountId, selectedVin, accountEpoch, vehicleEpoch)

internal fun AppState.matchesHistory(identity: AppFeatureIdentity): Boolean = historyIdentity() == identity
