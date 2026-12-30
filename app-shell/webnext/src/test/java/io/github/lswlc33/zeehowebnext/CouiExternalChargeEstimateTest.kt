package io.github.lswlc33.zeehowebnext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CouiExternalChargeEstimateTest {
    private val now = 1_700_000_000_000L

    private fun sample(
        t: Long,
        soc: Int? = 75,
        remainingAh: Double? = 15.0,
        nominalAh: Double? = 20.0,
        current: Double? = -10.0,
        voltage: Double? = 72.0,
        power: Double? = -720.0,
        charging: Boolean = true,
    ) = ExternalBatterySample(
        timeMs = t, soc = soc, remainingAh = remainingAh, nominalAh = nominalAh,
        current = current, voltage = voltage, power = power, charging = charging,
    )

    @Test
    fun currentEstimateUsesRemainingCapacityAndChargeCurrent() {
        val rows = listOf(sample(now - 40_000, soc = 74, remainingAh = 14.8), sample(now - 20_000))
        val estimate = CouiExternalChargeEstimate.compute(rows, now)
        assertEquals(now - 40_000, estimate.startedAtMs)
        assertEquals(30.0, estimate.remainingMinutes!!, 0.01)
        assertEquals(now + 30 * 60_000L, estimate.finishAtMs)
    }

    @Test
    fun socFallbackAndCloudPowerFallback() {
        val fromSocRows = listOf(sample(now - 20_000, remainingAh = null, soc = 50))
        assertEquals(60.0, CouiExternalChargeEstimate.compute(fromSocRows, now).remainingMinutes!!, 0.01)
        val cloudPowerRows = listOf(sample(now - 20_000, remainingAh = null, soc = 50, current = null, power = null))
        assertNull(CouiExternalChargeEstimate.compute(cloudPowerRows, now).remainingMinutes)
        assertEquals(30.0, CouiExternalChargeEstimate.compute(cloudPowerRows, now, cloudCharging = true, cloudPowerW = 1440.0).remainingMinutes!!, 0.01)
    }

    @Test
    fun endedOrStaleChargeHasNoEstimate() {
        val ended = listOf(sample(now - 20_000, current = 0.0, power = 0.0, charging = false))
        assertEquals(ExternalChargeEstimate(), CouiExternalChargeEstimate.compute(ended, now, cloudCharging = false))
        val stale = listOf(sample(now - CouiExternalChargeEstimate.MAX_SAMPLE_AGE_MS - 1))
        assertEquals(ExternalChargeEstimate(), CouiExternalChargeEstimate.compute(stale, now, cloudCharging = true))
    }

    @Test
    fun missingOrUnreasonableInputsKeepEtaUnknown() {
        val noCapacity = listOf(sample(now - 20_000, nominalAh = null, remainingAh = null, soc = null))
        val startedOnly = CouiExternalChargeEstimate.compute(noCapacity, now)
        assertEquals(now - 20_000, startedOnly.startedAtMs)
        assertNull(startedOnly.remainingMinutes)
        assertNull(startedOnly.finishAtMs)

        val tooSlow = listOf(sample(now - 20_000, current = -0.01, power = null))
        assertNull(CouiExternalChargeEstimate.compute(tooSlow, now).remainingMinutes)
    }

    @Test
    fun chargeStartRestartsAfterGap() {
        val old = sample(now - 10 * 60_000L, soc = 60, remainingAh = 12.0)
        val fresh = sample(now - 20_000, soc = 75, remainingAh = 15.0)
        val estimate = CouiExternalChargeEstimate.compute(listOf(old, fresh), now)
        assertEquals(fresh.timeMs, estimate.startedAtMs)
        assertTrue(estimate.remainingMinutes!! > 0.0)
    }

    @Test
    fun cloudChargeStartTakesPriorityOverBmsSamples() {
        val rows = listOf(sample(now - 40_000, soc = 74, remainingAh = 14.8), sample(now - 20_000))
        val cloudStart = now - 15 * 60_000L
        val estimate = CouiExternalChargeEstimate.compute(rows, now, cloudCharging = true, cloudChargeStartedAtMs = cloudStart)
        assertEquals(cloudStart, estimate.startedAtMs)
        assertEquals(30.0, estimate.remainingMinutes!!, 0.01)
        assertEquals(now + 30 * 60_000L, estimate.finishAtMs)
    }

    @Test
    fun cloudSignalShowsStartEvenWithoutBmsSamples() {
        val cloudStart = now - 12 * 60_000L
        val estimate = CouiExternalChargeEstimate.compute(emptyList(), now,
            cloudCharging = true, cloudChargeStartedAtMs = cloudStart)
        assertEquals(cloudStart, estimate.startedAtMs)
        assertNull(estimate.remainingMinutes)
        assertNull(estimate.finishAtMs)

        // 云端未报起点时退回保护板连续充电段首。
        val rows = listOf(sample(now - 40_000), sample(now - 20_000))
        assertEquals(now - 40_000, CouiExternalChargeEstimate.compute(rows, now, cloudCharging = true).startedAtMs)
    }

    @Test
    fun cloudChargingEndedIgnoresStaleStart() {
        assertEquals(ExternalChargeEstimate(), CouiExternalChargeEstimate.compute(
            emptyList(), now, cloudCharging = false, cloudChargeStartedAtMs = now - 20 * 60_000L))
        assertEquals(ExternalChargeEstimate(), CouiExternalChargeEstimate.compute(
            emptyList(), now, cloudCharging = true, cloudChargeStartedAtMs = now - 25 * 60 * 60_000L))
    }
}
