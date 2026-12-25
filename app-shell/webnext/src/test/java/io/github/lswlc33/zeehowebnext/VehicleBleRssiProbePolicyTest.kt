package io.github.lswlc33.zeehowebnext

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VehicleBleRssiProbePolicyTest {
    @Test
    fun connectTimeoutOnlyAfterDeadline() {
        val started = 1_000L
        assertFalse(VehicleBleRssiProbePolicy.connectTimedOut(true, started, started + VehicleBleRssiProbePolicy.CONNECT_TIMEOUT_MS))
        assertTrue(VehicleBleRssiProbePolicy.connectTimedOut(true, started, started + VehicleBleRssiProbePolicy.CONNECT_TIMEOUT_MS + 1))
        assertFalse(VehicleBleRssiProbePolicy.connectTimedOut(false, started, started + VehicleBleRssiProbePolicy.CONNECT_TIMEOUT_MS + 1))
    }

    @Test
    fun staleSampleUsesLastRssiThenConnectTime() {
        val now = 40_000L
        val fresh = now - ExternalReconnectPolicy.RSSI_FRESH_MS
        val stale = fresh - 1
        assertFalse(VehicleBleRssiProbePolicy.sampleStale(fresh, 1_000L, now))
        assertTrue(VehicleBleRssiProbePolicy.sampleStale(stale, 1_000L, now))
        assertFalse(VehicleBleRssiProbePolicy.sampleStale(0L, fresh, now))
        assertTrue(VehicleBleRssiProbePolicy.sampleStale(0L, stale, now))
        assertFalse(VehicleBleRssiProbePolicy.sampleStale(0L, 0L, now))
    }
}
