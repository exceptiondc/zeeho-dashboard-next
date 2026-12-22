package io.github.lswlc33.zeehowebnext

import android.content.Context
import org.json.JSONArray
import java.io.File

/** 按车辆记住的保护板读写本地历史；没有配对时不改车辆原历史。 */
internal object ExternalBatteryHistory {
    private val lock = Any()

    fun remembered(context: Context, vin: String?): Boolean =
        ExternalDeviceStore(context.applicationContext, externalVehicleSlot(vin)).read() != null

    fun lastSoc(context: Context, vin: String?): Int? =
        ExternalDeviceStore(context.applicationContext, externalVehicleSlot(vin)).lastSoc()

    fun lastSample(context: Context, vin: String?): ExternalBatterySample? =
        samples(context, vin).lastOrNull()

    fun record(context: Context, vin: String?, reading: ExternalReading, atMs: Long) {
        val slot = externalVehicleSlot(vin) ?: return
        if (!remembered(context, vin) || atMs <= 0L) return
        val next = ExternalBatterySample(
            timeMs = atMs,
            soc = reading.soc?.takeIf { it in 0..100 },
            voltage = reading.voltage?.takeIf { it.isFinite() },
            current = reading.current?.takeIf { it.isFinite() },
            power = reading.power?.takeIf { it.isFinite() },
            temperature = reading.temperature?.takeIf { it.isFinite() } ?: reading.temperatures?.firstOrNull()?.takeIf { it.isFinite() },
            charging = reading.chargeState == ExternalChargeState.CHARGING,
            remainingAh = reading.remainingCapacityAh?.takeIf { it.isFinite() && it >= 0.0 },
            nominalAh = reading.nominalCapacityAh?.takeIf { it.isFinite() && it > 0.0 },
            deltaVoltage = reading.deltaVoltage?.takeIf { it.isFinite() && it >= 0.0 },
        )
        synchronized(lock) {
            val current = readLocked(context, slot)
            if (!ExternalBatteryHistoryPolicy.shouldRecord(current.lastOrNull(), next)) return
            writeLocked(context, slot, ExternalBatteryHistoryPolicy.trim(current + next, atMs))
        }
    }

    fun samples(context: Context, vin: String?): List<ExternalBatterySample> {
        val slot = externalVehicleSlot(vin) ?: return emptyList()
        return synchronized(lock) { readLocked(context, slot) }
    }

    fun overlayReport(context: Context, vin: String?, range: String, report: org.json.JSONObject, now: Long = System.currentTimeMillis()): org.json.JSONObject {
        if (!remembered(context, vin)) return report
        // 已配对保护板后不再回退车辆电池历史。
        return ExternalBatteryHistoryPolicy.report(samples(context, vin), range, now, org.json.JSONObject())
    }

    fun ocvReport(context: Context, vin: String?, now: Long = System.currentTimeMillis()): org.json.JSONObject? {
        if (!remembered(context, vin)) return null
        return ExternalBatteryHistoryPolicy.ocv(samples(context, vin), now)
    }

    fun chargeLedger(context: Context, vin: String?, now: Long = System.currentTimeMillis()): ChargeLedger? {
        if (!remembered(context, vin)) return null
        val sessions = ExternalBatteryHistoryPolicy.chargeSessions(samples(context, vin), now).mapIndexed { index, rows ->
            val points = rows.map(ExternalBatteryHistoryPolicy::chargePoint)
            val last = rows.last()
            ChargeSession(
                id = "bms-${rows.first().timeMs}",
                fromMs = rows.first().timeMs,
                toMs = last.timeMs,
                ended = now - last.timeMs > ExternalBatteryHistoryPolicy.CHARGE_GAP_MS,
                socStart = rows.first().soc,
                socEnd = last.soc,
                minutes = (last.timeMs - rows.first().timeMs) / 60_000.0,
                points = points,
                truncated = ExternalBatteryHistoryPolicy.bridgedCharge(rows),
            )
        }.sortedByDescending { it.toMs }
        return ChargeLedger(sessions)
    }

    fun chargeSnapshot(context: Context, vin: String?, now: Long = System.currentTimeMillis()): org.json.JSONObject? {
        val ledger = chargeLedger(context, vin, now) ?: return null
        val sessions = org.json.JSONArray()
        var current: org.json.JSONObject? = null
        ledger.sessions.forEach { session ->
            val row = org.json.JSONObject()
                .put("id", session.id).put("from", session.fromMs).put("to", session.toMs)
                .put("ended", session.ended).put("durMin", session.minutes ?: org.json.JSONObject.NULL)
                .put("truncated", session.truncated)
                .put("pts", org.json.JSONArray(session.points))
            if (session.ended) sessions.put(row) else current = row
        }
        return org.json.JSONObject().put("ok", true).put("sessions", sessions)
            .put("current", current ?: org.json.JSONObject.NULL).put("source", "external-bms")
    }

    fun spanReport(context: Context, vin: String?, from: Long, to: Long): org.json.JSONObject? {
        if (!remembered(context, vin) || to <= from) return null
        return ExternalBatteryHistoryPolicy.span(samples(context, vin), from, to)
    }

    fun clear(context: Context, vin: String?) {
        val slot = externalVehicleSlot(vin) ?: return
        synchronized(lock) { file(context, slot).delete() }
    }

    private fun file(context: Context, slot: String) =
        File(File(context.applicationContext.filesDir, "external-bms-history").apply { mkdirs() }, "$slot.json")

    private fun readLocked(context: Context, slot: String): List<ExternalBatterySample> {
        val raw = runCatching { file(context, slot).takeIf { it.isFile }?.readText() }.getOrNull() ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val row = array.optJSONObject(index) ?: return@mapNotNull null
            val time = row.optLong("t", 0L).takeIf { it > 0L } ?: return@mapNotNull null
            ExternalBatterySample(
                timeMs = time,
                soc = row.optInt("soc", -1).takeIf { it in 0..100 },
                voltage = row.optDouble("v").takeIf { row.has("v") && it.isFinite() },
                current = row.optDouble("a").takeIf { row.has("a") && it.isFinite() },
                power = row.optDouble("w").takeIf { row.has("w") && it.isFinite() },
                temperature = row.optDouble("temp").takeIf { row.has("temp") && it.isFinite() },
                charging = row.optInt("state", 0) == 1,
                remainingAh = row.optDouble("ah").takeIf { row.has("ah") && it.isFinite() && it >= 0.0 },
                nominalAh = row.optDouble("nomAh").takeIf { row.has("nomAh") && it.isFinite() && it > 0.0 },
                deltaVoltage = row.optDouble("dv").takeIf { row.has("dv") && it.isFinite() && it >= 0.0 }?.div(1000.0),
            )
        }
    }

    private fun writeLocked(context: Context, slot: String, samples: List<ExternalBatterySample>) {
        val array = JSONArray()
        samples.forEach { sample -> array.put(ExternalBatteryHistoryPolicy.point(sample)) }
        runCatching { file(context, slot).writeText(array.toString()) }
    }
}
