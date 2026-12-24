package io.github.lswlc33.zeehowebnext

import android.content.Context
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException

/** 只读、内存中的放电证据：由 ride_track 与保护板历史拼出，不依赖充电记录。 */
internal object CouiDynamicRideHistory {
    private const val TAG = "CouiDynamicRideHistory"
    private const val DAYS = 7L
    private const val PAGE_SIZE = 20
    private const val MAX_PAGES_PER_DAY = 20
    private const val MAX_TRIPS = 200
    /** 行程邻域过滤后的安全上限，避免异常报表把估算拖垮。 */
    private const val MAX_SPAN_POINTS = 200_000
    private const val MAX_SPAN_MS = 31L * 24 * 60 * 60_000

    suspend fun load(
        context: Context,
        state: CouiState,
        session: NativeStore.Session,
        now: Long,
        call: suspend (String, Map<String, String>, () -> Boolean) -> CouiReply,
    ): List<CouiDischargeTrip> {
        if (!CouiRangeStore.matches(context, state, session)) return emptyList()
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        val byKey = linkedMapOf<String, JSONObject>()
        for (offset in 0 until DAYS) {
            val date = today.minusDays(offset)
            for (page in 1..MAX_PAGES_PER_DAY) {
                currentCoroutineContext().ensureActive()
                if (!CouiRangeStore.matches(context, state, session)) return emptyList()
                val current = { CouiRangeStore.matches(context, state, session) }
                val reply = try {
                    call("ride_track", mapOf(
                        "date_dash" to date.format(DateTimeFormatter.ISO_LOCAL_DATE),
                        "month" to date.format(DateTimeFormatter.ofPattern("yyyy-MM")),
                        "page" to page.toString(), "pageSize" to PAGE_SIZE.toString(),
                    ), current)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "Ride track day skipped date=$date page=$page cause=${error.javaClass.simpleName}")
                    break
                }
                if (reply.auth) return emptyList()
                if (!reply.ok || !current()) {
                    Log.w(TAG, "Ride track day skipped date=$date page=$page code=${reply.code}")
                    break
                }
                val rows = rideTrackRows(reply.data)
                rows.forEach { row -> byKey.putIfAbsent(tripKey(row), row) }
                if (rows.size < PAGE_SIZE) break
            }
            if (byKey.size > MAX_TRIPS) {
                Log.w(TAG, "Ride track trips capped at $MAX_TRIPS")
                break
            }
        }
        if (!CouiRangeStore.matches(context, state, session)) return emptyList()
        val bounded = byKey.values.take(MAX_TRIPS).mapNotNull { row ->
            CouiRideEnergyPolicy.bounds(row.optString("startTime"), row.optString("endTime"), row.optString("trajectory"))?.let { row to it }
        }
        val tripFrom = bounded.minOfOrNull { it.second.first } ?: return emptyList()
        val tripTo = bounded.maxOfOrNull { it.second.last } ?: return emptyList()
        val from = (tripFrom - RIDE_CHART_BOUNDARY_MS).coerceAtLeast(0L)
        val to = tripTo + RIDE_CHART_BOUNDARY_MS
        if (to <= from || tripTo - tripFrom > MAX_SPAN_MS) return emptyList()
        val report = if (ExternalBatteryHistory.remembered(context, session.vin))
            ExternalBatteryHistory.spanReport(context, session.vin, from, to)
        else runCatching { JSONObject(BatteryHistory.spanReport(context, session.vin, from, to)) }.getOrNull()
        if (report == null) return emptyList()
        if (!report.optBoolean("ok", false) || !CouiRangeStore.matches(context, state, session)) return emptyList()
        val raw = report.optJSONArray("points") ?: return emptyList()
        val samples = ArrayList<CouiHistoryPoint>()
        val ahSamples = ArrayList<CouiHistoryPoint>()
        var gapBefore = false
        var previousSoc: Double? = null
        var previousAh: Double? = null
        for (index in 0 until raw.length()) {
            currentCoroutineContext().ensureActive()
            val point = raw.optJSONObject(index)
            val at = millis(point?.opt("t"))
            if (at == null) { gapBefore = true; continue }
            val flagged = number(point.opt("state")) == 1.0
            val soc = number(point.opt("soc"))?.takeIf { it in 0.0..100.0 }
            val remainingAh = number(point.opt("ah"))?.takeIf { it >= 0.0 }
            // 骑行中的回充/误充电标记不一定真的把电量充上去；只有电量或安时明显回升才断开行程。
            val charging = realCharge(flagged, soc, remainingAh, previousSoc, previousAh)
            if (soc != null) previousSoc = soc
            if (remainingAh != null) previousAh = remainingAh
            if (at in from..to && nearTrip(at, bounded)) {
                if (samples.size >= MAX_SPAN_POINTS) {
                    Log.w(TAG, "Battery span neighborhood exceeded $MAX_SPAN_POINTS points")
                    return emptyList()
                }
                // 真实充电只打断补间，采样值留给行程内放电累加。
                samples += CouiHistoryPoint(at, soc, gapBefore = gapBefore || charging)
                ahSamples += CouiHistoryPoint(at, remainingAh, gapBefore = gapBefore || charging)
            }
            gapBefore = false
        }
        if (!CouiRangeStore.matches(context, state, session)) return emptyList()
        return bounded.mapNotNull { (row, bounds) ->
            val km = number(row.opt("rideMileage"))?.takeIf { it > 0.0 }
            CouiRideEnergyPolicy.dischargeTrip(samples, bounds, km, ahSamples = ahSamples).trip
        }
    }

    /** 行程窗口含起止各 10 分钟补间边界，供首尾瞬时电量对齐。 */
    private fun nearTrip(at: Long, bounded: List<Pair<JSONObject, LongRange>>): Boolean =
        bounded.any { (_, bounds) -> at in (bounds.first - RIDE_CHART_BOUNDARY_MS)..(bounds.last + RIDE_CHART_BOUNDARY_MS) }

    /** 充电标记且电量或剩余安时达到确认阈值时，才视为真实充电。 */
    private fun realCharge(
        flagged: Boolean,
        soc: Double?,
        remainingAh: Double?,
        previousSoc: Double?,
        previousAh: Double?,
    ): Boolean {
        if (!flagged) return false
        if (previousSoc == null && previousAh == null) return true
        val socRise = soc != null && previousSoc != null &&
            soc - previousSoc >= ExternalBatteryHistoryPolicy.CHARGE_SOC_RISE
        val ahRise = remainingAh != null && previousAh != null &&
            remainingAh - previousAh >= ExternalBatteryHistoryPolicy.CHARGE_AH_RISE
        return socRise || ahRise
    }

    private fun tripKey(row: JSONObject): String {
        val id = row.opt("rideId")?.toString()?.takeUnless { it.isBlank() || it == "null" }
        return id ?: row.optString("startTime") + ":" + row.optString("endTime")
    }

    /** 与骑行列表同一套解包：数组，或对象里的 data / historyList。 */
    internal fun rideTrackRows(data: Any?): List<JSONObject> {
        val days = when (data) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("data")
                ?: data.optJSONArray("historyList")?.let { history ->
                    JSONArray().put(JSONObject().put("historyList", history))
                }
            else -> null
        } ?: return emptyList()
        val result = mutableListOf<JSONObject>()
        for (i in 0 until days.length()) {
            val trips = days.optJSONObject(i)?.optJSONArray("historyList") ?: continue
            for (j in 0 until trips.length()) trips.optJSONObject(j)?.let(result::add)
        }
        return result
    }

    private fun millis(value: Any?): Long? {
        val parsed = number(value) ?: return null
        return parsed.takeIf { it % 1.0 == 0.0 && it in 946684800000.0..4102444800000.0 }?.toLong()
    }

    private fun number(value: Any?): Double? = when (value) {
        null, JSONObject.NULL, is Boolean -> null
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }?.takeIf { it.isFinite() }
}
