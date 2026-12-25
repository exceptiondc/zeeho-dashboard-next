package io.github.lswlc33.zeehowebnext

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 车机信号探测的失效判断：句柄还在但读不到采样时，视为连接已经失效。 */
internal object VehicleBleRssiProbePolicy {
    /** 发起连接后超过该时间仍未连上，允许重新连接。 */
    const val CONNECT_TIMEOUT_MS = 30_000L

    /** 正在连接且超过超时时间，才判定这次连接卡住。 */
    fun connectTimedOut(connecting: Boolean, connectStartedAtMs: Long, nowMs: Long): Boolean =
        connecting && connectStartedAtMs > 0L && nowMs - connectStartedAtMs > CONNECT_TIMEOUT_MS

    /**
     * 已连接后长时间没有新的 RSSI，视为句柄失效。
     * 刚连上还没采到第一笔时，用连接成功时间起算。
     */
    fun sampleStale(lastRssiAtMs: Long, connectedAtMs: Long, nowMs: Long): Boolean {
        val anchor = when {
            lastRssiAtMs > 0L -> lastRssiAtMs
            connectedAtMs > 0L -> connectedAtMs
            else -> return false
        }
        return nowMs - anchor > ExternalReconnectPolicy.RSSI_FRESH_MS
    }
}

/** 本 App 自己连上车机后按固定间隔读取连接 RSSI，供保护板近距离判断。 */
@SuppressLint("MissingPermission")
internal class VehicleBleRssiProbe(context: Context) {
    private val app = context.applicationContext
    private val thread = HandlerThread("vehicle-rssi").apply { start() }
    private val main = Handler(thread.looper)
    private val manager = app.getSystemService(BluetoothManager::class.java)
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private var gatt: BluetoothGatt? = null
    private var started = false
    private var connecting = false
    private var connectStartedAtMs = 0L
    private var connectedAtMs = 0L
    @Volatile private var lastRssi: Int? = null
    @Volatile private var lastRssiAtMs = 0L

    fun start() {
        if (started) return
        started = true
        append("probe started file=${logFile()?.absolutePath}")
        main.post(tick)
        Log.i(TAG, "Vehicle RSSI probe started")
    }

    fun stop() {
        started = false
        main.removeCallbacks(tick)
        closeGatt()
        append("probe stopped")
        Log.i(TAG, "Vehicle RSSI probe stopped")
        thread.quitSafely()
    }

    /** 返回仍在有效期内的最近一次车机信号；过期或未连上时为空。 */
    fun freshRssi(nowMs: Long = SystemClock.elapsedRealtime()): Int? {
        val rssi = lastRssi ?: return null
        if (lastRssiAtMs <= 0L || nowMs - lastRssiAtMs > ExternalReconnectPolicy.RSSI_FRESH_MS) return null
        return rssi
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!started) return
            val now = SystemClock.elapsedRealtime()
            // 小米冻住进程后句柄可能还在，但底层已经失效；先拆掉再连，避免一直空读。
            if (VehicleBleRssiProbePolicy.connectTimedOut(connecting, connectStartedAtMs, now)) {
                resetLink("connect-timeout")
            } else if (gatt != null && !connecting &&
                VehicleBleRssiProbePolicy.sampleStale(lastRssiAtMs, connectedAtMs, now)
            ) {
                resetLink("sample-stale")
            }
            val current = gatt
            if (current == null) connect()
            else requestRssi(current)
            main.postDelayed(this, READ_INTERVAL_MS)
        }
    }

    private fun connect() {
        if (connecting) return
        val device = findVehicle() ?: run {
            append("no CFMOTO device")
            Log.w(TAG, "Vehicle RSSI probe found no CFMOTO device")
            return
        }
        connecting = true
        connectStartedAtMs = SystemClock.elapsedRealtime()
        append("connecting ${device.address}")
        Log.i(TAG, "Vehicle RSSI probe connecting to ${device.address}")
        gatt = device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            connecting = false
            connectStartedAtMs = 0L
            append("connectGatt returned null")
            Log.w(TAG, "Vehicle RSSI probe connectGatt returned null")
        }
    }

    /** 读取失败或系统拒绝请求时，关掉旧句柄并马上重连。 */
    private fun requestRssi(current: BluetoothGatt) {
        val accepted = runCatching { current.readRemoteRssi() }.getOrElse { error ->
            append("rssi request failed")
            Log.w(TAG, "Vehicle RSSI read request failed", error)
            false
        }
        if (accepted) return
        append("rssi request rejected")
        Log.w(TAG, "Vehicle RSSI read request rejected")
        resetLink("rssi-request")
        if (started) connect()
    }

    private fun findVehicle(): BluetoothDevice? {
        val adapter = manager?.adapter ?: return null
        val connected = runCatching {
            manager.getConnectedDevices(BluetoothProfile.GATT) +
                manager.getConnectedDevices(HID_HOST_PROFILE)
        }.getOrDefault(emptyList())
        connected.firstOrNull { ExternalReconnectPolicy.cfmotoName(it.name) }?.let { return it }
        return adapter.bondedDevices.orEmpty().firstOrNull { ExternalReconnectPolicy.cfmotoName(it.name) }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                connecting = false
                connectStartedAtMs = 0L
                if (g !== gatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    connectedAtMs = SystemClock.elapsedRealtime()
                    append("connected")
                    Log.i(TAG, "Vehicle RSSI probe connected")
                    requestRssi(g)
                } else {
                    append("disconnected status=$status state=$newState")
                    Log.w(TAG, "Vehicle RSSI probe disconnected status=$status state=$newState")
                    closeGatt()
                }
            }
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            main.post {
                if (g !== gatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    lastRssi = rssi
                    lastRssiAtMs = SystemClock.elapsedRealtime()
                    append("rssi=$rssi")
                    Log.i(TAG, "Vehicle RSSI $rssi dBm")
                } else {
                    append("rssi failed status=$status")
                    Log.w(TAG, "Vehicle RSSI read failed status=$status")
                    resetLink("rssi-status")
                    if (started) connect()
                }
            }
        }
    }

    /** 拆掉失效连接，并清掉过期采样，避免继续用旧信号判断近距离。 */
    private fun resetLink(reason: String) {
        append("link reset reason=$reason")
        Log.w(TAG, "Vehicle RSSI probe resetting link reason=$reason")
        closeGatt()
    }

    private fun closeGatt() {
        val old = gatt
        gatt = null
        connecting = false
        connectStartedAtMs = 0L
        connectedAtMs = 0L
        lastRssi = null
        lastRssiAtMs = 0L
        runCatching { old?.disconnect() }
        runCatching { old?.close() }
    }

    /** 写入应用外部目录，便于事后核对走路过程中的信号。 */
    private fun append(line: String) {
        val file = logFile() ?: return
        runCatching {
            if (file.exists() && file.length() > MAX_LOG_BYTES) file.writeText("")
            file.appendText("${clock.format(Date())} $line\n")
        }.onFailure { Log.w(TAG, "Vehicle RSSI log write failed", it) }
    }

    private fun logFile(): File? {
        val dir = app.getExternalFilesDir(null) ?: app.filesDir
        return File(dir, LOG_NAME)
    }

    companion object {
        private const val TAG = "VehicleBleRssi"
        private const val LOG_NAME = "vehicle-rssi.log"
        /** 车机信号采样间隔。连上车机后按这个周期读取，不是蓝牙底层不停上报。 */
        private const val READ_INTERVAL_MS = 5_000L
        private const val MAX_LOG_BYTES = 512 * 1024L
        /** 系统 HID Host 配置编号，对应 BluetoothProfile.HID_HOST。 */
        private const val HID_HOST_PROFILE = 4
    }
}

/** 进程内共用一个车机信号探测，锁屏或界面暂停时也继续采样。 */
internal object VehicleBleRssiProbeHost {
    private var probe: VehicleBleRssiProbe? = null

    @JvmStatic
    @Synchronized
    fun start(context: Context) {
        val held = probe ?: VehicleBleRssiProbe(context.applicationContext).also { probe = it }
        held.start()
    }

    @JvmStatic
    @Synchronized
    fun stop() {
        probe?.stop()
        probe = null
    }

    /** 当前有效的车机连接信号；探测未启动或读数过期时为空。 */
    @Synchronized
    fun freshRssi(): Int? = probe?.freshRssi()
}
