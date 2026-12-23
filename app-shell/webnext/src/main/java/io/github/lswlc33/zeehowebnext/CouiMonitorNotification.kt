package io.github.lswlc33.zeehowebnext

import android.content.Context
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object CouiMonitorNotification {
    data class Content(val title: String, val text: String)

    @JvmStatic
    fun content(context: Context, session: NativeStore.Session, status: NativeStore.Status): Content {
        val unknown = context.getString(R.string.monitor_status_unknown)
        val name = session.name.trim().takeUnless { it.isEmpty() || it == session.vin }
            ?: context.getString(R.string.home_vehicle)
        val title = if (session.vehicleReady()) name
            else context.getString(R.string.monitor_status_no_vehicle)
        if (!session.vehicleReady() || status.vin != session.vin) {
            return Content(title, context.getString(R.string.monitor_status_values, unknown, unknown, unknown, unknown))
        }
        val now = System.currentTimeMillis()
        val prefs = CouiRangeStore.read(context, session)
        val ledger = if (prefs.mode == "estimated") readChargeLedger(context, session) else ChargeLedger(emptyList())
        val shown = ExternalBatterySoc.overlayStatus(context, status)
        val display = CouiRangeStore.statusDisplay(context, shown, ledger, prefs, now)
        val range = when {
            display.empty -> context.getString(R.string.cb_depleted)
            display.low -> context.getString(R.string.cb_reserve)
            else -> display.value?.let { context.getString(R.string.monitor_status_range, homeFormat(it, 0)) } ?: unknown
        }
        val soc = shown.soc.takeIf { it in 0..100 }?.let { context.getString(R.string.monitor_status_soc, it) } ?: unknown
        val voltage = status.voltage.takeIf { it.isFinite() && it > 0 }
            ?.let { context.getString(R.string.monitor_status_voltage, homeFormat(it, 1)) } ?: unknown
        // 已配对保护板时，通知时间跟最后一次保护板读数走，不用车辆云端同步时间。
        val bmsAt = ExternalBatterySoc.lastAtForVin(context, status.vin)
        val time = (if (bmsAt > 0L) bmsAt else maxOf(status.updatedAt, status.batteryAt)).takeIf { it > 0 && it <= now }
            ?.let { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it)) }
            ?: unknown
        // 已配对保护板时，常驻通知同时显示当前蓝牙连接阶段。
        val link = ExternalBatterySoc.connectionLabel(context, status.vin)
        val text = if (link != null) context.getString(R.string.monitor_status_values_bms, soc, voltage, range, link, time)
            else context.getString(R.string.monitor_status_values, soc, voltage, range, time)
        return Content(title, text)
    }
}
