package io.github.lswlc33.zeehowebnext

import org.json.JSONArray
import org.json.JSONObject

/** 保护板一次历史采样；缺字段保持未知，不拿 0 补齐。 */
internal data class ExternalBatterySample(
    val timeMs: Long,
    val soc: Int? = null,
    val voltage: Double? = null,
    val current: Double? = null,
    val power: Double? = null,
    val temperature: Double? = null,
    val charging: Boolean = false,
    val remainingAh: Double? = null,
    val nominalAh: Double? = null,
    /** 单体压差，单位伏特。 */
    val deltaVoltage: Double? = null,
)

/** 保护板历史的纯规则：采样间隔、时间窗和报表字段，不碰磁盘。 */
internal object ExternalBatteryHistoryPolicy {
    const val RETENTION_MS = 365L * 24 * 60 * 60_000
    const val MIN_GAP_MS = 30_000L
    /** 按最短 30 秒一条估算一年上限，并给电量/温度变化补记留余量。 */
    const val MAX_SAMPLES = 1_200_000
    const val SOC_STEP = 1
    const val AH_STEP = 0.05
    const val TEMP_STEP = 1.0
    const val DELTA_STEP_V = 0.005
    const val CHARGE_GAP_MS = 3 * 60_000L
    const val CHARGE_CURRENT_A = 0.05
    const val CHARGE_SOC_RISE = 2
    const val CHARGE_AH_RISE = 0.30

    fun rangeMs(range: String): Long = when (range) {
        "3d" -> 3L * 86_400_000
        "7d" -> 7L * 86_400_000
        "30d" -> 30L * 86_400_000
        else -> 86_400_000
    }

    fun bucketMs(range: String): Long = when (range) {
        "3d" -> 15 * 60_000L
        "7d" -> 30 * 60_000L
        "30d" -> 2 * 60 * 60_000L
        else -> 5 * 60_000L
    }

    fun shouldRecord(previous: ExternalBatterySample?, next: ExternalBatterySample): Boolean {
        if (next.timeMs <= 0L) return false
        if (next.soc == null && next.remainingAh == null && next.voltage == null && next.current == null &&
            next.power == null && next.temperature == null && next.deltaVoltage == null) return false
        if (previous == null) return true
        if (next.timeMs <= previous.timeMs) return false
        val socChanged = next.soc != null && previous.soc != null && kotlin.math.abs(next.soc - previous.soc) >= SOC_STEP
        val ahChanged = next.remainingAh != null && previous.remainingAh != null &&
            kotlin.math.abs(next.remainingAh - previous.remainingAh) >= AH_STEP
        val tempChanged = next.temperature != null && previous.temperature != null &&
            kotlin.math.abs(next.temperature - previous.temperature) >= TEMP_STEP
        val deltaChanged = next.deltaVoltage != null && previous.deltaVoltage != null &&
            kotlin.math.abs(next.deltaVoltage - previous.deltaVoltage) >= DELTA_STEP_V
        return socChanged || ahChanged || tempChanged || deltaChanged || next.timeMs - previous.timeMs >= MIN_GAP_MS
    }

    fun trim(samples: List<ExternalBatterySample>, now: Long): List<ExternalBatterySample> {
        val kept = samples.filter { it.timeMs in (now - RETENTION_MS)..now }.sortedBy { it.timeMs }
        return if (kept.size <= MAX_SAMPLES) kept else kept.takeLast(MAX_SAMPLES)
    }

    fun window(samples: List<ExternalBatterySample>, from: Long, to: Long): List<ExternalBatterySample> =
        samples.filter { it.timeMs in from..to }.sortedBy { it.timeMs }

    fun point(sample: ExternalBatterySample, bucket: Long? = null): JSONObject {
        val row = JSONObject().put("t", sample.timeMs)
        sample.soc?.takeIf { it in 0..100 }?.let { row.put("soc", it) }
        sample.voltage?.takeIf { it.isFinite() }?.let { row.put("v", it) }
        sample.current?.takeIf { it.isFinite() }?.let { row.put("a", it) }
        sample.power?.takeIf { it.isFinite() }?.let { row.put("w", it) }
        sample.temperature?.takeIf { it.isFinite() }?.let { row.put("temp", it) }
        sample.deltaVoltage?.takeIf { it.isFinite() && it >= 0.0 }?.let { row.put("dv", it * 1000.0) }
        sample.remainingAh?.takeIf { it.isFinite() && it >= 0.0 }?.let { row.put("ah", it) }
        sample.nominalAh?.takeIf { it.isFinite() && it > 0.0 }?.let { row.put("nomAh", it) }
        row.put("state", if (sample.charging) 1 else 0)
        if (bucket != null) row.put("b", bucket)
        return row
    }

    fun report(samples: List<ExternalBatterySample>, range: String, now: Long, base: JSONObject = JSONObject()): JSONObject {
        val from = now - rangeMs(range)
        val window = window(samples, from, now)
        val bucket = bucketMs(range)
        val buckets = linkedMapOf<Long, ExternalBatterySample>()
        window.forEach { sample -> buckets[maxOf(0L, (sample.timeMs - from) / bucket)] = sample }
        val points = JSONArray()
        buckets.forEach { (index, sample) -> points.put(point(sample, index)) }
        val socs = window.mapNotNull { it.soc?.takeIf { value -> value in 0..100 } }
        val summary = (base.optJSONObject("summary") ?: JSONObject())
            .put("sampleCount", window.size)
            .put("socMax", socs.maxOrNull() ?: JSONObject.NULL)
            .put("socMin", socs.minOrNull() ?: JSONObject.NULL)
        return JSONObject(base.toString())
            .put("ok", true)
            .put("range", range)
            .put("from", from)
            .put("to", now)
            .put("count", window.size)
            .put("points", points)
            .put("summary", summary)
            .put("source", "external-bms")
    }

    fun charging(sample: ExternalBatterySample): Boolean =
        sample.charging || (sample.current != null && sample.current < -CHARGE_CURRENT_A)

    fun ocv(samples: List<ExternalBatterySample>, now: Long): JSONObject {
        val retained = trim(samples, now)
        val selected = if (retained.size <= 6000) retained else (0 until 6000).map { index ->
            retained[(index.toLong() * (retained.size - 1) / 5999).toInt()]
        }
        val rows = JSONArray()
        selected.forEach { sample ->
            rows.put(JSONArray()
                .put(sample.timeMs)
                .put(sample.soc ?: JSONObject.NULL)
                .put(sample.voltage ?: JSONObject.NULL)
                .put(sample.current ?: JSONObject.NULL)
                .put(if (charging(sample)) 1 else 0)
                .put(-1))
        }
        return JSONObject().put("ok", true).put("from", retained.firstOrNull()?.timeMs ?: 0)
            .put("to", retained.lastOrNull()?.timeMs ?: 0).put("count", retained.size)
            .put("returnedCount", selected.size).put("truncated", selected.size < retained.size)
            .put("samples", rows).put("source", "external-bms")
    }

    fun chargeRose(before: ExternalBatterySample, after: ExternalBatterySample): Boolean {
        val socRise = before.soc != null && after.soc != null && after.soc - before.soc >= CHARGE_SOC_RISE
        val ahRise = before.remainingAh != null && after.remainingAh != null &&
            after.remainingAh - before.remainingAh >= CHARGE_AH_RISE
        return socRise || ahRise
    }

    fun chargeSessions(samples: List<ExternalBatterySample>, now: Long): List<List<ExternalBatterySample>> {
        val ordered = trim(samples, now)
        val sessions = mutableListOf<MutableList<ExternalBatterySample>>()
        var current = mutableListOf<ExternalBatterySample>()
        var previous: ExternalBatterySample? = null
        fun close() {
            if (current.size >= 2) sessions += current
            current = mutableListOf()
        }
        ordered.forEach { sample ->
            val last = previous
            if (last != null && sample.timeMs - last.timeMs > CHARGE_GAP_MS) {
                // 回家充电时蓝牙会断：用离开前和回来后的电量/安时差补记一场充电。
                if (chargeRose(last, sample)) {
                    if (current.isEmpty()) current += last
                    current += sample
                    close()
                    previous = sample
                    return@forEach
                }
                close()
            }
            if (charging(sample)) current += sample else close()
            previous = sample
        }
        close()
        return sessions
    }

    fun bridgedCharge(rows: List<ExternalBatterySample>): Boolean =
        rows.zipWithNext().any { (before, after) -> after.timeMs - before.timeMs > CHARGE_GAP_MS }

    fun chargePoint(sample: ExternalBatterySample): JSONObject {
        val current = sample.current?.let { kotlin.math.abs(it) }
        val power = sample.power?.let { kotlin.math.abs(it) }
            ?: if (sample.voltage != null && current != null) sample.voltage * current else null
        return JSONObject().put("t", sample.timeMs)
            .put("soc", sample.soc ?: JSONObject.NULL)
            .put("v", sample.voltage ?: JSONObject.NULL)
            .put("a", current ?: JSONObject.NULL)
            .put("w", power ?: JSONObject.NULL)
            .put("state", 1)
    }

    fun span(samples: List<ExternalBatterySample>, from: Long, to: Long): JSONObject {
        val window = window(samples, from, to)
        val points = JSONArray()
        window.forEach { points.put(point(it)) }
        return JSONObject().put("ok", true).put("from", from).put("to", to)
            .put("count", window.size).put("points", points).put("source", "external-bms")
    }
}
