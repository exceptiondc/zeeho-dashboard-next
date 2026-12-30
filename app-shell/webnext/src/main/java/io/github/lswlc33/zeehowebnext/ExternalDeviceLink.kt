package io.github.lswlc33.zeehowebnext

import android.content.Context
import android.os.Build
import android.util.Log
import io.github.lswlc33.zeehocoui.data.*
import io.github.lswlc33.zeehocoui.platform.*
import io.github.lswlc33.zeehocoui.platform.DeviceExternalPollInterval
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** One main-thread transport per account/owner/vehicle generation, independent of navigation. */
internal class ExternalDeviceLink(
    private val app: Context,
    private val repository: AppRepository,
    val identity: AppFeatureIdentity,
    private var foreground: Boolean,
    private val onClosed: (ExternalDeviceLink) -> Unit,
) {
    private val account = repository.state.value.account
    private val owner = repository.state.value.accounts.firstOrNull { it.id == identity.ownerAccountId }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(DeviceExternalSnapshot())
    val state = mutable.asStateFlow()
    private var controller: ExternalDeviceController? = null
    private var closed = false

    init {
        // 先投影上次保护板读数，避免爱车页先画出车辆上报的 0% 再跳到真实电量。
        seedCache()
        scope.launch { repository.state.collect { if (!current()) close() } }
    }

    /** 不启动蓝牙，只把已记住设备的最后一次读数放进首页快照。 */
    private fun seedCache() {
        val slot = externalVehicleSlot(identity.vin)
        val store = ExternalDeviceStore(app, slot)
        val remembered = store.read() ?: return
        val reading = store.lastReading()
        val lastSoc = store.lastSoc() ?: reading?.soc
        val lastAt = store.lastSocAtMs().takeIf { it > 0L } ?: store.lastReadingAtMs()
        mutable.value = DeviceExternalSnapshot(
            remembered = DeviceExternalDevice(remembered.id, remembered.name, DeviceExternalFamily.valueOf(remembered.family.name)),
            vehicleAvailable = slot != null, bluetoothSupported = true, locationRequired = Build.VERSION.SDK_INT < 31,
            voltage = reading?.voltage, current = reading?.current, power = reading?.power,
            deltaVoltage = reading?.deltaVoltage, temperature = reading?.temperature, chargeState = reading?.chargeState?.name.orEmpty(),
            stale = true, lastDataAtMs = store.lastReadingAtMs(),
            lastDataLabel = store.lastReadingAtMs().takeIf { it > 0L }?.let {
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM, java.util.Locale.getDefault())
                    .format(java.util.Date(it))
            }.orEmpty(),
            soc = reading?.soc, lastSoc = lastSoc, lastSocAtMs = lastAt,
            remainingCapacityAh = reading?.remainingCapacityAh, nominalCapacityAh = reading?.nominalCapacityAh,
            cycleCount = reading?.cycleCount, softwareVersion = reading?.softwareVersion.orEmpty(),
            hardwareVersion = reading?.hardwareVersion.orEmpty(),
            mosChargeOn = reading?.mosChargeOn, mosDischargeOn = reading?.mosDischargeOn,
            protectionMask = reading?.protectionMask, protectionText = externalProtectionLabels(reading?.protectionMask).joinToString("、"),
            balanceMask = reading?.balanceMask, cellCount = reading?.cellCount,
            cellVoltages = reading?.cellVoltages.orEmpty(), temperatures = reading?.temperatures.orEmpty(),
            pollIntervalSec = store.pollIntervalSec(),
            nearbyRssiDbm = store.nearbyRssiDbm(),
        )
    }

    fun current(): Boolean {
        val now = repository.state.value
        val vehicle = now.vehicle ?: return false
        val active = now.account ?: return false
        val selected = now.accounts.firstOrNull { it.id == identity.ownerAccountId } ?: return false
        return !closed && repository.featureIdentityCurrent(identity) && !vehicle.retained && !vehicle.stale &&
            identity.accountId !in now.failedAccountIds && identity.ownerAccountId !in now.failedAccountIds &&
            active.token.isNotBlank() && active.userid.isNotBlank() && active.token == account?.token && active.userid == account?.userid &&
            selected.token.isNotBlank() && selected.userid.isNotBlank() && selected.token == owner?.token && selected.userid == owner?.userid
    }

    /** 设置页改采样间隔后，同步当前会话快照；尚未建蓝牙会话时只改展示值。 */
    fun applyPollInterval(seconds: Int) {
        controller?.setPollInterval(seconds)
        mutable.value = mutable.value.copy(pollIntervalSec = DeviceExternalPollInterval.of(seconds))
    }

    /** 设置页改车机信号门槛后，同步当前会话快照；尚未建蓝牙会话时只改展示值。 */
    fun applyNearbyRssiDbm(dbm: Int) {
        controller?.setNearbyRssiDbm(dbm)
        mutable.value = mutable.value.copy(nearbyRssiDbm = ExternalReconnectPolicy.nearbyRssi(dbm))
    }

    fun fromHome() {
        if (!current() || !foreground) return
        // No Bluetooth listener or polling loop for a garage without a remembered accessory.
        if (controller == null && ExternalDeviceStore(app, externalVehicleSlot(identity.vin)).read() == null) return
        transport().enableRememberedReconnect()
    }

    fun transport(): ExternalDeviceController {
        if (!current()) throw AppFailure("STALE_RESULT")
        controller?.let { return it }
        // 复用应用级会话：后台同步服务也能先于首屏打开重连，锁屏后同一实例继续工作。
        val held = ExternalDeviceBackgroundSession.ensure(app, ownerCurrent = ::current) ?: throw AppFailure("STALE_RESULT")
        controller = held
        scope.launch {
            held.state.collect { value ->
                if (current()) mutable.value = project(value)
            }
        }
        held.setForeground(foreground)
        return held
    }

    /** 前台会话把云端充电态、功率与云端充电段起点同步给当前控制器，不创建蓝牙会话。 */
    fun syncCloudCharge(charging: Boolean?, powerW: Double?, startedAtMs: Long? = null) {
        controller?.updateCloudCharge(charging, powerW, startedAtMs)
    }

    fun endDiscovery() { controller?.setPageVisible(false) }

    fun foreground(value: Boolean) {
        foreground = value
        controller?.setForeground(value)
    }

    fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        // 共享会话由后台持有；Activity 退役只释放 UI 投影，不中断锁屏自动重连。
        controller = null
        mutable.value = DeviceExternalSnapshot()
        onClosed(this)
    }

    private fun project(value: ExternalDevicesState): DeviceExternalSnapshot {
        val valid = value.telemetryDevice != null && foreground
        // 断开后继续投影最后一次完整读数，避免爱车页只剩电量。
        val reading = value.reading
        val cached = !valid && (value.lastDataAtMs > 0 || reading.hasSample() || value.lastSoc != null)
        return DeviceExternalSnapshot(
            devices = value.devices.map { DeviceExternalDevice(it.id, it.name, DeviceExternalFamily.valueOf(it.family.name), it.rssi) },
            remembered = value.remembered?.let { DeviceExternalDevice(it.id, it.name, DeviceExternalFamily.valueOf(it.family.name)) },
            connected = valid, scanning = value.scanning,
            busy = value.connection in setOf(ExternalConnectionState.CONNECTING, ExternalConnectionState.DISCOVERING, ExternalConnectionState.SUBSCRIBING),
            permissionGranted = value.permissionGranted, bluetoothEnabled = value.bluetoothEnabled, locationEnabled = value.locationEnabled,
            voltage = reading.voltage, current = reading.current, power = reading.power,
            deltaVoltage = reading.deltaVoltage, temperature = reading.temperature, chargeState = reading.chargeState?.name.orEmpty(),
            error = value.error?.name.orEmpty(),
            telemetryDevice = value.telemetryDevice?.takeIf { valid }?.let { DeviceExternalDevice(it.id, it.name, DeviceExternalFamily.valueOf(it.family.name)) },
            connection = value.connection.name, vehicleAvailable = value.vehicleAvailable, bluetoothSupported = value.bluetoothSupported,
            locationRequired = Build.VERSION.SDK_INT < 31, stale = value.stale || cached,
            lastDataAtMs = value.lastDataAtMs, lastDataLabel = if (value.lastDataAtMs > 0) java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM, java.util.Locale.getDefault())
                .format(java.util.Date(value.lastDataAtMs)) else "",
            soc = reading.soc, lastSoc = value.lastSoc, lastSocAtMs = value.lastSocAtMs,
            remainingCapacityAh = reading.remainingCapacityAh, nominalCapacityAh = reading.nominalCapacityAh,
            cycleCount = reading.cycleCount, softwareVersion = reading.softwareVersion.orEmpty(),
            hardwareVersion = reading.hardwareVersion.orEmpty(),
            mosChargeOn = reading.mosChargeOn, mosDischargeOn = reading.mosDischargeOn,
            protectionMask = reading.protectionMask, protectionText = externalProtectionLabels(reading.protectionMask).joinToString("、"),
            balanceMask = reading.balanceMask, cellCount = reading.cellCount,
            cellVoltages = reading.cellVoltages.orEmpty(), temperatures = reading.temperatures.orEmpty(),
            pollIntervalSec = value.pollIntervalSec,
            nearbyRssiDbm = value.nearbyRssiDbm,
            chargeStartedAtMs = value.chargeEstimate.startedAtMs,
            chargeRemainingMin = value.chargeEstimate.remainingMinutes,
            chargeFinishAtMs = value.chargeEstimate.finishAtMs)
    }
}

/**
 * 应用级保护板重连会话：后台常驻服务按已发布的原生身份即可启动，
 * 前台首屏复用同一实例；锁屏、Activity 回收或首屏刷新未完成都不会中断自动重连。
 */
internal object ExternalDeviceBackgroundSession {
    private const val TAG = "ExternalBmsSession"
    @Volatile private var held: ExternalDeviceController? = null
    @Volatile private var bound: Identity? = null
    @Volatile private var foreground = false

    /** Java 后台服务入口；只按已发布的原生身份与已记忆保护板决定是否启动。 */
    @JvmStatic fun ensure(context: Context): ExternalDeviceController? = ensure(context, ownerCurrent = { true })

    @Synchronized
    internal fun ensure(context: Context, ownerCurrent: () -> Boolean): ExternalDeviceController? {
        val app = context.applicationContext
        val snapshot = NativeStore.snapshot(app)
        val identity = Identity.of(snapshot)
        if (snapshot.vin.isBlank() || snapshot.token.isBlank() || snapshot.vehicleToken.isBlank() ||
            ExternalDeviceStore(app, externalVehicleSlot(identity.vin)).read() == null) {
            retire()
            return null
        }
        val current = held
        if (current != null && bound == identity && current.state.value.remembered != null) {
            current.setForeground(foreground)
            current.enableRememberedReconnect()
            return current
        }
        retire()
        val created = ExternalDeviceController(app, identity.vin, reconnectEnabled = false,
            ownerCurrent = {
                ownerCurrent() && NativeStore.backgroundGeneration() == identity.generation &&
                    Identity.of(NativeStore.snapshot(app)) == identity
            })
        bound = identity
        held = created
        created.setForeground(foreground)
        created.enableRememberedReconnect()
        Log.i(TAG, "BMS background session started")
        return created
    }

    @Synchronized
    fun foreground(value: Boolean) {
        foreground = value
        held?.setForeground(value)
    }

    @Synchronized
    private fun retire() {
        val current = held ?: return
        held = null
        bound = null
        current.close()
        Log.i(TAG, "BMS background session retired")
    }

    private data class Identity(
        val vin: String, val accountId: String, val token: String, val uid: String,
        val vehicleAccountId: String, val vehicleToken: String, val vehicleUid: String,
        val epoch: Long, val vehicleEpoch: Long, val generation: Long,
    ) {
        companion object {
            fun of(session: NativeStore.Session) = Identity(
                session.vin, session.accountId, session.token, session.uid,
                session.vehicleAccountId, session.vehicleToken, session.vehicleUid,
                session.epoch, session.vehicleEpoch, NativeStore.backgroundGeneration(),
            )
        }
    }
}
