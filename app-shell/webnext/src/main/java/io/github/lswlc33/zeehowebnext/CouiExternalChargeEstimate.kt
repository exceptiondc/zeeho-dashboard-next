package io.github.lswlc33.zeehowebnext

/**
 * 保护板充电时间估算：本场开始充电时刻、预计充满时长与预计完成时刻。
 * 开始充电优先取云端充电信号（当前充电段起点），云端不可用时退回保护板连续充电段首；
 * 充满时长与完成钟点由保护板读数计算，样本不足或读数过期时保持未知，不猜测钟点。
 * 与 ExternalBatteryHistoryPolicy 的充电判定同口径，但不依赖其 JSON 报表代码。
 */
data class ExternalChargeEstimate(
    val startedAtMs: Long? = null,
    val remainingMinutes: Double? = null,
    val finishAtMs: Long? = null,
)

object CouiExternalChargeEstimate {
    const val MAX_SAMPLE_AGE_MS = 3 * 60_000L
    const val CHARGE_GAP_MS = 3 * 60_000L
    const val MIN_CHARGE_A = 0.05
    const val MAX_MINUTES = 12 * 60.0
    const val MAX_CLOUD_CHARGE_SPAN_MS = 24 * 60 * 60_000L

    fun compute(
        samples: List<ExternalBatterySample>,
        nowMs: Long = System.currentTimeMillis(),
        cloudCharging: Boolean? = null,
        cloudPowerW: Double? = null,
        cloudChargeStartedAtMs: Long? = null,
    ): ExternalChargeEstimate {
        val ordered = samples.filter { it.timeMs in (nowMs - 365L * 86_400_000)..nowMs }.sortedBy { it.timeMs }
        val last = ordered.lastOrNull()
        val fresh = last != null && nowMs - last.timeMs <= MAX_SAMPLE_AGE_MS
        val bmsCharging = last != null && fresh && charging(last)
        // 云端明确报未充电/已充满时忽略旧起点；起点超过一天视为陈旧段，不沿用。
        val cloudStart = cloudChargeStartedAtMs?.takeIf {
            cloudCharging != false && it > 0L && it <= nowMs && nowMs - it <= MAX_CLOUD_CHARGE_SPAN_MS
        }
        // 充电态优先认云端充电信号，其次认保护板新鲜读数。
        if (cloudCharging != true && cloudStart == null && !bmsCharging) return ExternalChargeEstimate()
        // 开始充电优先云端充电段起点，云端不可用时退回保护板连续充电段首。
        val startedAtMs = cloudStart ?: if (fresh) bmsChargeStartedAt(ordered) else null
        if (last == null || !fresh) return ExternalChargeEstimate(startedAtMs = startedAtMs)

        val nominalAh = last.nominalAh?.takeIf { it > 0.0 && it.isFinite() }
        val remainingToFullAh = (if (nominalAh != null && last.remainingAh != null) {
            (nominalAh - last.remainingAh).takeIf { it > 0.0 && it.isFinite() }
        } else if (nominalAh != null && last.soc != null && last.soc in 0..100) {
            (nominalAh * (100 - last.soc) / 100.0).takeIf { it > 0.0 && it.isFinite() }
        } else null) ?: return ExternalChargeEstimate(startedAtMs = startedAtMs)

        // 电流以放电为正、充电为负；保护板电流缺失时可用云端充电功率或保护板功率按总压折算。
        val voltage = last.voltage?.takeIf { it > 0.0 && it.isFinite() }
        val currentFromCloud = cloudPowerW?.takeIf { it > 0.0 && it.isFinite() && voltage != null }?.let { it / voltage!! }
        val currentFromPower = last.power?.takeIf { it < 0.0 && it.isFinite() && voltage != null }?.let { -it / voltage!! }
        val chargeA = (last.current?.takeIf { it < -MIN_CHARGE_A && it.isFinite() }?.let { -it }
            ?: currentFromCloud ?: currentFromPower)
            ?.takeIf { it > MIN_CHARGE_A && it.isFinite() }
            ?: return ExternalChargeEstimate(startedAtMs = startedAtMs)

        val minutes = (remainingToFullAh / chargeA * 60.0)
            .takeIf { it.isFinite() && it > 0.0 && it <= MAX_MINUTES }
            ?: return ExternalChargeEstimate(startedAtMs = startedAtMs)
        return ExternalChargeEstimate(startedAtMs, minutes, nowMs + (minutes * 60_000.0).toLong())
    }

    /** 从最新样本往前找连续充电段，段首即保护板口径的本场开始充电时刻。 */
    private fun bmsChargeStartedAt(ordered: List<ExternalBatterySample>): Long? {
        var startIndex = ordered.lastIndex
        while (startIndex > 0) {
            val before = ordered[startIndex - 1]
            val after = ordered[startIndex]
            if (after.timeMs - before.timeMs > CHARGE_GAP_MS) break
            if (!charging(before)) break
            startIndex--
        }
        return ordered.getOrNull(startIndex)?.timeMs
    }

    private fun charging(sample: ExternalBatterySample): Boolean =
        sample.charging || (sample.current != null && sample.current < -MIN_CHARGE_A)
}
