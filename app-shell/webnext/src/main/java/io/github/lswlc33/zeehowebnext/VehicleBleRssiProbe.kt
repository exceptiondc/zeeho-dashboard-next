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
            val current = gatt
            if (current == null) connect()
            else runCatching { current.readRemoteRssi() }
                .onFailure {
                    append("rssi request failed")
                    Log.w(TAG, "Vehicle RSSI read request failed", it)
                }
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
        append("connecting ${device.address}")
        Log.i(TAG, "Vehicle RSSI probe connecting to ${device.address}")
        gatt = device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            connecting = false
            append("connectGatt returned null")
            Log.w(TAG, "Vehicle RSSI probe connectGatt returned null")
        }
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
                if (g !== gatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    append("connected")
                    Log.i(TAG, "Vehicle RSSI probe connected")
                    runCatching { g.readRemoteRssi() }
                } else {
                    append("disconnected status=$status state=$newState")
                    Log.w(TAG, "Vehicle RSSI probe disconnected status=$status state=$newState")
                    closeGatt()
                }
            }
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                lastRssi = rssi
                lastRssiAtMs = SystemClock.elapsedRealtime()
                append("rssi=$rssi")
                Log.i(TAG, "Vehicle RSSI $rssi dBm")
            } else {
                append("rssi failed status=$status")
                Log.w(TAG, "Vehicle RSSI read failed status=$status")
            }
        }
    }

    private fun closeGatt() {
        val old = gatt
        gatt = null
        connecting = false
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
