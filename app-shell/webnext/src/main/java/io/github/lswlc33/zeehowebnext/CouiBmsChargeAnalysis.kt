package io.github.lswlc33.zeehowebnext

import org.json.JSONObject
import kotlin.math.abs

/** 保护板充电记录的起止补算：中间断开时用安时和电量差回填充入电量与容量参考。 */
internal object CouiBmsChargeAnalysis {
    private const val HEALTH_VERSION = 2
    private const val HEALTH_KIND = "charge-capacity-reference"

    fun apply(calculated: JSONObject, ledger: ChargeLedger, nominal: JSONObject, scale: Int): JSONObject {
        if (calculated.optBoolean("error")) return calculated
        val summaries = calculated.optJSONObject("summaries") ?: JSONObject()
        val display = calculated.optJSONObject("displaySummaries") ?: JSONObject()
        val capacities = mutableListOf<Double>()
        var dSocSum = 0
        var socMin = 100
        var socMax = 0
        ledger.sessions.filter { it.ended }.forEach { session ->
            val rows = session.points.mapNotNull(::sampleOf)
            val rawKwh = ExternalBatteryHistoryPolicy.chargeEnergyKwh(rows)
            if (rawKwh != null) {
                val summary = summaries.optJSONObject(session.id) ?: JSONObject().put("id", session.id)
                putEnergy(summary, session, rows, rawKwh)
                summaries.put(session.id, summary)
                val shown = JSONObject(summary.toString())
                if (scale == 2) scaleEnergy(shown)
                display.put(session.id, shown)
            }
            val capacityAh = ExternalBatteryHistoryPolicy.chargeCapacityAh(rows) ?: return@forEach
            capacities += capacityAh
            val start = rows.first().soc ?: return@forEach
            val end = rows.last().soc ?: return@forEach
            dSocSum += end - start
            socMin = minOf(socMin, start)
            socMax = maxOf(socMax, end)
        }
        calculated.put("summaries", summaries).put("displaySummaries", display)
        if (!hasHealth(calculated) && capacities.isNotEmpty()) {
            val capacity = capacityOf(capacities, dSocSum, socMax - socMin)
            calculated.put("capacity", if (scale == 2) JSONObject(capacity.toString()).put("ah", capacity.getDouble("ah") * 2) else capacity)
            calculated.put("health", healthOf(capacity, nominal))
        }
        return calculated
    }

    private fun hasHealth(calculated: JSONObject): Boolean {
        val classification = calculated.optJSONObject("health")?.optString("classification").orEmpty()
        return classification == "estimate" || classification == "reference"
    }

    private fun putEnergy(summary: JSONObject, session: ChargeSession, rows: List<ExternalBatterySample>, rawKwh: Double) {
        val durationMin = session.minutes ?: ((session.toMs - session.fromMs) / 60_000.0)
        val observedMin = ExternalBatteryHistoryPolicy.connectedMinutes(rows)
        val missingMin = (durationMin - observedMin).coerceAtLeast(0.0)
        val bridged = session.truncated || missingMin > 1.0
        val energy = JSONObject()
            .put("totalKwh", rawKwh)
            .put("estimatedKwh", if (bridged) rawKwh else 0.0)
            .put("observedKwh", if (bridged) JSONObject.NULL else rawKwh)
            .put("estimatedMin", if (bridged) missingMin else 0.0)
            .put("observedMin", observedMin)
            .put("missingMin", missingMin)
            .put("complete", !bridged)
        summary.put("energy", energy).put("kwh", rawKwh).put("totalKwh", rawKwh)
        ExternalBatteryHistoryPolicy.chargeCapacityAh(rows)?.let { summary.put("ah", it) }
    }

    private fun scaleEnergy(summary: JSONObject) {
        listOf("kwh", "totalKwh", "ah").forEach { key ->
            historyNumber(summary.opt(key))?.let { summary.put(key, it * 2) }
        }
        val energy = summary.optJSONObject("energy") ?: return
        listOf("totalKwh", "estimatedKwh", "observedKwh").forEach { key ->
            historyNumber(energy.opt(key))?.let { energy.put(key, it * 2) }
        }
    }

    private fun capacityOf(values: List<Double>, dSocSum: Int, socCoverage: Int): JSONObject {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        val ah = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
        val spread = if (ah > 0.0) values.map { abs(it - ah) }.average() / ah else 0.0
        return JSONObject()
            .put("version", HEALTH_VERSION)
            .put("kind", HEALTH_KIND)
            .put("classification", "reference")
            .put("ah", ah)
            .put("n", values.size)
            .put("sessions", values.size)
            .put("dSocSum", dSocSum)
            .put("socCoverage", socCoverage.coerceAtLeast(0))
            .put("spread", spread)
            .put("estimatedMin", 0)
            .put("repairs", org.json.JSONArray())
    }

    private fun healthOf(capacity: JSONObject, nominal: JSONObject): JSONObject {
        val ah = capacity.optDouble("ah")
        val rated = historyNumber(nominal.opt("ah"))
        val percent = if (rated != null && rated > 0.0) (ah / rated * 100.0).coerceIn(0.0, 100.0) else null
        return JSONObject()
            .put("percent", percent ?: JSONObject.NULL)
            .put("reason", if (percent == null) "no-spec" else "reference")
            .put("classification", "reference")
            .put("confidence", "low")
            .put("stable", false)
    }

    private fun sampleOf(point: JSONObject): ExternalBatterySample? {
        val time = point.optLong("t", 0L).takeIf { it > 0L } ?: return null
        return ExternalBatterySample(
            timeMs = time,
            soc = point.optInt("soc", -1).takeIf { it in 0..100 },
            voltage = historyNumber(point.opt("v"))?.takeIf { it > 0.0 },
            current = historyNumber(point.opt("a")),
            power = historyNumber(point.opt("w")),
            temperature = historyNumber(point.opt("temp")),
            charging = point.optInt("state", 1) == 1,
            remainingAh = historyNumber(point.opt("ah"))?.takeIf { it >= 0.0 },
            nominalAh = historyNumber(point.opt("nomAh"))?.takeIf { it > 0.0 },
        )
    }
}
