package io.github.lswlc33.zeehocoui.ui

import io.github.lswlc33.zeehocoui.data.AppReply
import io.github.lswlc33.zeehocoui.data.number
import io.github.lswlc33.zeehocoui.data.text

/** The caller owns the account/owner/VIN/epoch partition and the full query keys.
 * A transient failed refresh may warn without erasing the last successful observation.
 * An authentication rejection must still replace cached success. */
internal fun retainAndroidRideReplies(
    previous: Map<String, AppReply>, incoming: Map<String, AppReply>,
): Map<String, AppReply> = previous + incoming.mapValues { (key, reply) ->
    val rideQuery = key.startsWith("ride_month/") || key.startsWith("analyse/") || key.startsWith("ride_track/")
    previous[key]?.takeIf { rideQuery && it.ok && !reply.ok && !reply.auth } ?: reply
}

/** Filtering changes only visibility; measured zeroes and unknown days remain in the period model. */
internal fun androidRideVisibleDays(days: List<AndroidRideDay>, includeZero: Boolean): List<AndroidRideDay> =
    if (includeZero) days else days.filter { it.mileage?.let { km -> km > 0.0 } == true }

/** Calendar arithmetic stays shared; the host formatter supplies the actual local zone. */
internal fun androidRideEpochDay(raw: String): Long? {
    val date = androidRideDate(raw) ?: return null
    val year = date.take(4).toInt(); val month = date.substring(5, 7).toInt(); val day = date.takeLast(2).toInt()
    fun before(y: Int): Long { val n = y - 1L; return 365L * n + n / 4 - n / 100 + n / 400 }
    return before(year) - before(1970) + (1 until month).sumOf { androidRideMonthLength(year, it) } + day - 1
}

internal fun androidRideWeekday(date: String): Int = (((androidRideEpochDay(date) ?: 0L) + 4L) % 7L).toInt()

/** The cloud trajectory protocol records milliseconds. Never guess seconds. */
internal fun androidRideRecordedMillis(raw: String?): Long? = raw?.toDoubleOrNull()?.takeIf {
    it.isFinite() && it % 1.0 == 0.0 && it in 946_684_800_000.0..4_102_444_800_000.0
}?.toLong()

internal fun androidRideWallTime(raw: String): Long? {
    val normalized = raw.trim().replace('.', '-').replace('T', ' ').take(19)
    val date = androidRideDate(normalized) ?: return null
    if (normalized.length != 19) return null
    val hour = normalized.substring(11, 13).toIntOrNull()?.takeIf { it in 0..23 } ?: return null
    val minute = normalized.substring(14, 16).toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    val second = normalized.substring(17, 19).toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    fun naive(text: String): Long? {
        val epoch = androidRideEpochDay(text) ?: return null
        val h = text.substring(11, 13).toIntOrNull() ?: return null
        val m = text.substring(14, 16).toIntOrNull() ?: return null
        val s = text.substring(17, 19).toIntOrNull() ?: return null
        return epoch * 86_400_000L + h * 3_600_000L + m * 60_000L + s * 1000L
    }
    val utc = (androidRideEpochDay(date) ?: return null) * 86_400_000L + hour * 3_600_000L + minute * 60_000L + second * 1000L
    val wall = naive(formatHomeLocalDateTime(utc, "yyyy-MM-dd HH:mm:ss")) ?: return null
    val candidate = utc - (wall - utc)
    return listOf(candidate - 3_600_000L, candidate, candidate + 3_600_000L).firstOrNull {
        formatHomeLocalDateTime(it, "yyyy-MM-dd HH:mm:ss") == normalized
    }
}

/** Trip clocks are independent from whether the rider has expanded the location preview. */
internal fun androidRideTripBounds(row: kotlinx.serialization.json.JsonObject?): LongRange? {
    if (row == null) return null
    val start = androidRideWallTime(row.text("startTime")); val end = androidRideWallTime(row.text("endTime"))
    if (start != null && end != null) return (start..end).takeIf { end > start }
    val times = row.text("trajectory").splitToSequence('&').take(100_001).mapNotNull {
        androidRideRecordedMillis(it.split(',', limit = 5).getOrNull(3))
    }.toList()
    val from = start ?: times.minOrNull() ?: return null
    val to = end ?: times.maxOrNull() ?: return null
    return (from..to).takeIf { to > from }
}

internal fun androidRideUsed(points: List<AndroidRidePoint>, bounds: LongRange?): Double? {
    if (bounds == null || points.any { it.gapBefore && it.timeMs in bounds }) return null
    return androidRideChartEnergyUsed(androidRideChartRows(points, 0.0, 100.0), bounds)
}

/** 行程消耗的剩余安时：首尾安时差，回升视为中间充过电。 */
internal fun androidRideUsedAh(points: List<AndroidRidePoint>, bounds: LongRange?): Double? {
    if (bounds == null || points.any { it.gapBefore && it.timeMs in bounds }) return null
    val rows = androidRideChartRows(points, 0.0, Double.MAX_VALUE)
    if (bounds.last <= bounds.first) return null
    val start = androidRideChartSocAt(rows, bounds.first) ?: return null
    val end = androidRideChartSocAt(rows, bounds.last) ?: return null
    val used = start - end
    return used.takeIf { it.isFinite() && it >= 0.0 }
}

internal fun androidRideEnergyLabel(usedAh: Double?, usedSoc: Double?): String? {
    val parts = listOfNotNull(
        usedSoc?.let { androidRideNumber(it, 0) + "%" },
        usedAh?.let { androidRideNumber(it, 2) + " Ah" },
    )
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** 当天 00:00:00 到次日 00:00:00 前一毫秒，按本地日历切日。 */
internal fun androidRideDayBounds(date: String): LongRange? {
    val start = androidRideWallTime("$date 00:00:00") ?: return null
    val end = androidRideWallTime(androidRideShiftDay(date, 1) + " 00:00:00")?.minus(1) ?: return null
    return (start..end).takeIf { end > start }
}

/** 当天保护板放电合计：只累加下降，充电回升不计入，也不把缺测写成 0。 */
internal fun androidRideDayUsed(points: List<AndroidRidePoint>, date: String, maximum: Double): Double? {
    val bounds = androidRideDayBounds(date) ?: return null
    val rows = androidRideChartRows(points, 0.0, maximum).filter { it.timeMs in bounds && it.value?.isFinite() == true }
    if (rows.size < 2) return null
    var used = 0.0
    rows.zipWithNext().forEach { (before, after) ->
        val drop = (before.value ?: return@forEach) - (after.value ?: return@forEach)
        if (drop > 0.0) used += drop
    }
    return used.takeIf { it.isFinite() && it >= 0.0 }
}

internal fun androidRideDayEnergyLabel(socPoints: List<AndroidRidePoint>, ahPoints: List<AndroidRidePoint>, date: String): String? =
    androidRideEnergyLabel(
        androidRideDayUsed(ahPoints, date, Double.MAX_VALUE),
        androidRideDayUsed(socPoints, date, 100.0)?.let { kotlin.math.floor(it + 0.5) },
    )

internal fun androidRideCarbon(trips: List<kotlinx.serialization.json.JsonObject>): Double? {
    if (trips.isEmpty()) return null
    val values = trips.map { it.number("greenContribution")?.takeIf { n -> n >= 0.0 } }
    return androidRideSum(values)?.let { kotlin.math.round(it * 10.0) / 10.0 }
}

/** Segment metres belong to their recorded local hour; fallback spans are split over every hour. */
internal fun androidRideHourBuckets(trips: List<kotlinx.serialization.json.JsonObject>): List<Double> {
    val hours = DoubleArray(24)
    fun hour(time: Long): Int = formatHomeLocalDateTime(time, "HH").toIntOrNull()?.coerceIn(0, 23) ?: 0
    trips.forEach { row ->
        val points = row.text("trajectory").splitToSequence('&').take(100_000).mapNotNull { raw ->
            val parts = raw.split(',', limit = 6)
            val time = androidRideRecordedMillis(parts.getOrNull(3)) ?: return@mapNotNull null
            val metres = parts.getOrNull(4)?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
            time to metres
        }.toList()
        if (points.size >= 2) { points.forEach { (t, m) -> hours[hour(t)] += m / 1000.0 }; return@forEach }
        val start = androidRideWallTime(row.text("startTime")) ?: return@forEach
        val end = androidRideWallTime(row.text("endTime")) ?: return@forEach
        val km = row.number("rideMileage")?.takeIf { it > 0.0 } ?: return@forEach
        if (end <= start || end - start > 31L * 86_400_000L) return@forEach
        var cursor = start
        while (cursor < end) {
            val next = (cursor / 3_600_000L + 1) * 3_600_000L
            val overlap = (minOf(next, end) - cursor).coerceAtLeast(0)
            hours[hour(cursor)] += km * overlap.toDouble() / (end - start)
            cursor = next
        }
    }
    return hours.toList()
}

internal fun androidRideHeatLevel(value: Double?): Int = when {
    value == null || !value.isFinite() || value <= 0.0 -> 0
    value <= 25.0 -> 1
    value <= 50.0 -> 2
    value <= 100.0 -> 3
    else -> 4
}
