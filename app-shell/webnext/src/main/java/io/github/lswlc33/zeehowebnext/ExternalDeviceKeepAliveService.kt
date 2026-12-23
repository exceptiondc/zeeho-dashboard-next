package io.github.lswlc33.zeehowebnext

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log

/** 记住保护板后保持蓝牙扫描与连接，靠近车辆时自动重连。 */
class ExternalDeviceKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(getString(R.string.cext_keepalive_title))
            .setContentText(getString(R.string.cext_keepalive_text))
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFY_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFY_ID, notification)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Keep-alive foreground start failed", error)
            stopSelf()
            return START_NOT_STICKY
        }
        // 后台同步已经挂着常驻通知时，保护板保活并进那一条，不再单独占一条通知。
        if (MonitorService.isForeground()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.cext_keepalive_title), NotificationManager.IMPORTANCE_LOW),
        )
    }

    companion object {
        private const val TAG = "ExternalBmsKeepAlive"
        private const val CHANNEL_ID = "external_bms_keepalive"
        private const val NOTIFY_ID = 0x0EBD
        private const val ACTION_STOP = "io.github.lswlc33.zeehowebnext.EXTERNAL_BMS_STOP"

        @Volatile private var wanted = false

        @JvmStatic
        fun setWanted(context: Context, value: Boolean) {
            wanted = value
            sync(context)
        }

        /** 后台同步已前台保活时不再另起一条通知；同步停下后再单独保活保护板。 */
        @JvmStatic
        fun sync(context: Context) {
            if (wanted && !MonitorService.isForeground()) start(context) else stop(context)
        }

        fun start(context: Context) {
            if (MonitorService.isForeground()) {
                stop(context)
                return
            }
            val intent = Intent(context, ExternalDeviceKeepAliveService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            }.onFailure { Log.w(TAG, "Keep-alive start failed", it) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, ExternalDeviceKeepAliveService::class.java)) }
                .onFailure { Log.w(TAG, "Keep-alive stop failed", it) }
        }
    }
}

/** 小组件读取当前车辆最近一次保护板电量；没有记录时返回 -1。 */
object ExternalBatterySoc {
    @JvmStatic
    fun lastSocForVin(context: Context, vin: String?): Int {
        val slot = externalVehicleSlot(vin) ?: return -1
        return ExternalDeviceStore(context.applicationContext, slot).lastSoc() ?: -1
    }

    /** 最近一次成功读到保护板数据的时间；没有记录时返回 0。 */
    @JvmStatic
    fun lastAtForVin(context: Context, vin: String?): Long {
        val slot = externalVehicleSlot(vin) ?: return 0L
        val store = ExternalDeviceStore(context.applicationContext, slot)
        return maxOf(store.lastSocAtMs(), store.lastReadingAtMs())
    }

    /** 已配对保护板时，通知和提醒改用最近一次保护板电量，避免车辆一直报 0%。 */
    @JvmStatic
    internal fun overlayStatus(context: Context, status: NativeStore.Status): NativeStore.Status {
        val copy = status.copy()
        val soc = lastSocForVin(context, status.vin)
        if (soc in 0..100) copy.soc = soc
        return copy
    }

    @Volatile private var linkVin: String? = null
    @Volatile private var linkRemembered = false
    @Volatile private var linkConnection = ExternalConnectionState.DISCONNECTED
    @Volatile private var linkScanning = false

    /** 保护板控制器把当前连接阶段同步给常驻通知。 */
    internal fun publishLink(vin: String?, remembered: Boolean, connection: ExternalConnectionState, scanning: Boolean) {
        linkVin = vin
        linkRemembered = remembered
        linkConnection = connection
        linkScanning = scanning
    }

    /** 已配对保护板时返回通知栏连接文案；未配对返回 null。 */
    internal fun connectionLabel(context: Context, vin: String?): String? {
        val slot = externalVehicleSlot(vin) ?: return null
        if (ExternalDeviceStore(context.applicationContext, slot).read() == null) return null
        val live = linkRemembered && (linkVin == null || linkVin == vin)
        val connection = if (live) linkConnection else ExternalConnectionState.RECONNECTING
        val scanning = live && linkScanning
        val res = when (connection) {
            ExternalConnectionState.CONNECTING -> R.string.cext_connecting
            ExternalConnectionState.DISCOVERING -> R.string.cext_discovering
            ExternalConnectionState.SUBSCRIBING -> R.string.cext_subscribing
            ExternalConnectionState.WAITING_DATA -> R.string.cext_waiting_data
            ExternalConnectionState.CONNECTED -> R.string.cext_connected
            ExternalConnectionState.RECONNECTING -> if (scanning) R.string.cext_scanning_bms else R.string.cext_seeking
            ExternalConnectionState.DISCONNECTED -> if (scanning) R.string.cext_scanning_bms else R.string.cext_disconnected
        }
        return context.getString(res)
    }
}
