package io.github.lswlc33.zeehowebnext

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExternalBatteryHistoryPolicyTest {
    private val now = 1_800_000_000_000L
    private val start = now - 12L * 60 * 60_000

    private fun sample(
        minute: Long,
        soc: Int,
        ah: Double,
        charging: Boolean,
        current: Double = if (charging) -4.0 else 0.0,
        voltage: Double = 76.0,
    ) = ExternalBatterySample(
        timeMs = start + minute * 60_000L,
        soc = soc,
        voltage = voltage,
        current = current,
        power = voltage * current,
        temperature = 18.0,
        charging = charging,
        remainingAh = ah,
        nominalAh = 50.0,
    )

    @Test
    fun overnightChargeStitchesPlugInAndMorningUnplug() {
        val samples = listOf(
            sample(0, 12, 6.0, charging = true),
            sample(1, 12, 6.1, charging = true),
            sample(2, 13, 6.4, charging = true),
            sample(10 * 60, 79, 39.5, charging = false),
        )

        val sessions = ExternalBatteryHistoryPolicy.chargeSessions(samples, now)

        assertEquals(1, sessions.size)
        assertEquals(12, sessions[0].first().soc)
        assertEquals(79, sessions[0].last().soc)
        assertTrue(ExternalBatteryHistoryPolicy.bridgedCharge(sessions[0]))
        val kwh = ExternalBatteryHistoryPolicy.chargeEnergyKwh(sessions[0])
        assertNotNull(kwh)
        assertEquals(33.5 * 76.0 / 1000.0, kwh, 1e-9)
        assertEquals(50.0, ExternalBatteryHistoryPolicy.chargeCapacityAh(sessions[0])!!, 1e-6)
    }

    @Test
    fun morningReconnectKeepsChargingUntilUnplug() {
        val samples = listOf(
            sample(0, 20, 10.0, charging = true),
            sample(1, 21, 10.4, charging = true),
            sample(9 * 60, 70, 35.0, charging = true),
            sample(9 * 60 + 2, 72, 36.0, charging = true),
            sample(9 * 60 + 3, 72, 36.0, charging = false),
        )

        val sessions = ExternalBatteryHistoryPolicy.chargeSessions(samples, now)

        assertEquals(1, sessions.size)
        assertEquals(start, sessions[0].first().timeMs)
        assertEquals(start + (9 * 60 + 3) * 60_000L, sessions[0].last().timeMs)
        assertEquals(72, sessions[0].last().soc)
    }

    @Test
    fun rideRegenWithoutSocRiseIsNotAChargeSession() {
        val samples = listOf(
            sample(0, 68, 34.0, charging = false, current = 8.0),
            sample(1, 68, 34.0, charging = true, current = -0.4),
            sample(2, 68, 34.0, charging = true, current = -0.2),
            sample(3, 67, 33.7, charging = false, current = 6.0),
        )

        assertTrue(ExternalBatteryHistoryPolicy.chargeSessions(samples, now).isEmpty())
    }

    @Test
    fun continuousChargeKeepsSettledUnplugPoint() {
        val samples = listOf(
            sample(0, 40, 20.0, charging = true),
            sample(1, 42, 21.0, charging = true),
            sample(2, 44, 22.0, charging = true),
            sample(3, 44, 22.0, charging = false),
        )

        val sessions = ExternalBatteryHistoryPolicy.chargeSessions(samples, now)

        assertEquals(1, sessions.size)
        assertEquals(4, sessions[0].size)
        assertEquals(false, sessions[0].last().charging)
    }

    @Test
    fun longGapWithoutRiseDoesNotCreateCharge() {
        val samples = listOf(
            sample(0, 50, 25.0, charging = true),
            sample(1, 50, 25.1, charging = true),
            sample(8 * 60, 49, 24.6, charging = false),
        )

        assertTrue(ExternalBatteryHistoryPolicy.chargeSessions(samples, now).isEmpty())
        assertNull(ExternalBatteryHistoryPolicy.chargeEnergyKwh(samples.take(2)))
    }
}
