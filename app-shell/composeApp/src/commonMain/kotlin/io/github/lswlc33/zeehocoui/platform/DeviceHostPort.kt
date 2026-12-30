package io.github.lswlc33.zeehocoui.platform

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.lswlc33.zeehocoui.data.AppFeatureIdentity
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject

/** Platform work starts only from an explicit command. Opening a session never requests permission. */
public interface DeviceHostPort {
    public fun open(identity: AppFeatureIdentity, route: String): DeviceHostSession

    /** Called after real home data has rendered. The host owns this read-only feed across pages.
     * Only an already remembered device may reconnect silently. Unsupported hosts do nothing. */
    public fun homeExternal(identity: AppFeatureIdentity): StateFlow<DeviceExternalSnapshot>? = null

    /** 保护板采样间隔，单位秒；未实现的宿主保持默认 20 秒。 */
    public fun externalPollIntervalSec(): Int = DeviceExternalPollInterval.DEFAULT_SEC
    public fun setExternalPollIntervalSec(seconds: Int): Boolean = false

    /** 车机近距离 RSSI 门槛，单位 dBm；未实现的宿主保持默认 -70。 */
    public fun externalNearbyRssiDbm(): Int = DeviceExternalNearbyRssi.DEFAULT_DBM
    public fun setExternalNearbyRssiDbm(dbm: Int): Boolean = false
}

/** 保护板蓝牙采样间隔边界；默认 20 秒，允许用户自行填写。 */
public enum class DeviceExternalPollInterval(val seconds: Int) {
    MIN(5), DEFAULT(20), MAX(300);
    companion object {
        const val DEFAULT_SEC = 20
        fun valid(seconds: Int): Boolean = seconds in MIN.seconds..MAX.seconds
        fun of(seconds: Int): Int = seconds.takeIf(::valid) ?: DEFAULT.seconds
    }
}

/** 车机信号近距离门槛；默认 -70 dBm，允许用户自行填写。数值越大表示要更靠近才重连。 */
public enum class DeviceExternalNearbyRssi(val dbm: Int) {
    FAR(-100), DEFAULT(-70), NEAR(-30);
    companion object {
        const val DEFAULT_DBM = -70
        fun valid(dbm: Int): Boolean = dbm in FAR.dbm..NEAR.dbm
        fun of(dbm: Int): Int = dbm.takeIf(::valid) ?: DEFAULT.dbm
        /** 允许填写 -70 或 70，都按 -70 dBm 处理。 */
        fun parse(draft: String): Int? {
            val value = draft.trim().replace('−', '-').toIntOrNull() ?: return null
            return (if (value > 0) -value else value).takeIf(::valid)
        }
    }
}

public interface DeviceHostSession {
    public val state: StateFlow<DeviceHostSnapshot>
    public val defaultFlashPort: Int get() = 10086
    public val supportsBluetoothOta: Boolean get() = false
    public suspend fun pickMeterAppFile(key: Boolean): ByteArray? = null
    /** Called on a worker thread. Validate the captured route before each write. */
    public fun openMeterApps(revision: String): MeterAppConnection = error("HOST_REQUIRED")
    public suspend fun perform(command: DeviceHostCommand): DeviceHostResult
    public suspend fun loadFirmware(file: FirmwareFile, localOnly: Boolean = false): Boolean = false
    /** Immediately revoke callbacks and queued writes, then release the platform transport. */
    public fun close()
}

public val LocalDeviceHostPort = staticCompositionLocalOf<DeviceHostPort?> { null }
public val LocalDeviceHostSession = staticCompositionLocalOf<DeviceHostSession?> { null }

public enum class DeviceHostAction {
    ControllerConnect, ControllerSelect, ControllerWrite,
    ExternalScan, ExternalStopScan, ExternalConnect, ExternalDisconnect, ExternalRetry, ExternalForget, ExternalPermissionSettings,
    GaugeConnect, GaugeDisconnect, GaugeFormula, GaugeMaxPower, GaugeBoostStyle, GaugeBoostThreshold, GaugeGps, GaugeMaxInputPower,
    InductiveRefresh, InductivePair,
    MeterDetect, MeterPickPackage, MeterScan, MeterStop, MeterConnect, MeterFlash, MeterPhoneOta,
    MeterBluetoothPeers, MeterBluetoothPush,
    MeterActualSpeed, MeterCardCount, MeterOpacity, MeterKey, MeterPickAudio, MeterAudio, MeterCopyLog,
}

/** The UI captures parameters before opening its confirmation, including the connection revision. */
public data class DeviceHostCommand(val action: DeviceHostAction, val params: Map<String, String> = emptyMap())
public data class DeviceHostResult(val code: String = "", val acknowledged: Boolean = false)

public enum class DeviceExternalFamily(val supportsConnection: Boolean) {
    UNKNOWN(false), ANT(true), YANYANG(true), JBD(true), GUOXUAN(true), JIKONG(true), YADI(true), MINGTANG(true),
    LANBAO(true), LUXING(true), XINGHENG(false), ZHIBA(false), SHANCHONG(false), XIAOHA(false),
}
public data class DeviceExternalDevice(val id: String, val name: String, val family: DeviceExternalFamily, val rssi: Int? = null)
public data class DeviceExternalSnapshot(
    val devices: List<DeviceExternalDevice> = emptyList(), val remembered: DeviceExternalDevice? = null,
    val connected: Boolean = false, val scanning: Boolean = false, val busy: Boolean = false,
    val permissionGranted: Boolean = false, val bluetoothEnabled: Boolean = false, val locationEnabled: Boolean = true,
    val voltage: Double? = null, val current: Double? = null, val power: Double? = null,
    val deltaVoltage: Double? = null, val temperature: Double? = null, val chargeState: String = "",
    val error: String = "",
    val telemetryDevice: DeviceExternalDevice? = null, val connection: String = "DISCONNECTED",
    val vehicleAvailable: Boolean = false, val bluetoothSupported: Boolean = false, val locationRequired: Boolean = false,
    val stale: Boolean = false, val lastDataAtMs: Long = 0, val lastDataLabel: String = "",
    val soc: Int? = null, val lastSoc: Int? = null, val lastSocAtMs: Long = 0,
    val remainingCapacityAh: Double? = null, val nominalCapacityAh: Double? = null, val cycleCount: Int? = null,
    val softwareVersion: String = "", val hardwareVersion: String = "",
    val mosChargeOn: Boolean? = null, val mosDischargeOn: Boolean? = null,
    val protectionMask: Int? = null, val protectionText: String = "",
    val balanceMask: Int? = null, val cellCount: Int? = null,
    val cellVoltages: List<Double> = emptyList(), val temperatures: List<Double> = emptyList(),
    val pollIntervalSec: Int = DeviceExternalPollInterval.DEFAULT_SEC,
    val nearbyRssiDbm: Int = DeviceExternalNearbyRssi.DEFAULT_DBM,
    /** 保护板充电估算（毫秒时间戳与剩余分钟），未知保持 null。 */
    val chargeStartedAtMs: Long? = null,
    val chargeRemainingMin: Double? = null,
    val chargeFinishAtMs: Long? = null,
) {
    /** 爱车页优先使用的保护板电量：实时值优先，否则用最后一次成功读数。 */
    val displaySoc: Int? get() = soc?.takeIf { it in 0..100 } ?: lastSoc?.takeIf { it in 0..100 }
    /** 断开后仍可展示的缓存读数。 */
    val hasCachedTelemetry: Boolean get() = displaySoc != null || lastDataAtMs > 0 || voltage != null ||
        current != null || power != null || cellVoltages.isNotEmpty() || temperatures.isNotEmpty()
}

public data class DeviceHostSnapshot(
    val controller: JsonObject = JsonObject(emptyMap()), val controllerRevision: String = "",
    val gauge: JsonObject = JsonObject(emptyMap()), val inductive: JsonObject = JsonObject(emptyMap()),
    val external: DeviceExternalSnapshot = DeviceExternalSnapshot(),
    val meter: JsonObject = JsonObject(emptyMap()),
    val powerFormula: String = "", val maxPowerW: Int = 8000, val maxInputPowerW: Int = 4000, val boostStyle: String = "warp", val boostThresholdW: Int = 5000, val useGpsAbove45: Boolean = false, val gpsMode: String = "off",
    val foreground: Boolean = true, val gpsPermissionDenied: Boolean = false,
)
