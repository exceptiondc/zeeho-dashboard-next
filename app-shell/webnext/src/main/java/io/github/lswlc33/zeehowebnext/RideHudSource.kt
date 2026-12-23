package io.github.lswlc33.zeehowebnext

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.lswlc33.zeehowebnext.cast.RideHudSnapshot

/** 投屏期间采集保护板、续航和 GPS 速度，不依赖手机亮屏。 */
internal class RideHudSource(
    context: Context,
    private val onUpdate: Listener,
) {
    fun interface Listener {
        fun onRideHudSnapshot(snapshot: RideHudSnapshot)
    }
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val locations = app.getSystemService(LocationManager::class.java)
    private var started = false
    private var lastGpsSpeedKph: Double? = null
    private var lastGpsAtMs = 0L

    fun start() {
        if (started) return
        started = true
        startGps()
        main.post(tick)
        Log.i(TAG, "Ride HUD source started")
    }

    fun stop() {
        started = false
        main.removeCallbacks(tick)
        runCatching { locations?.removeUpdates(gpsListener) }
        lastGpsSpeedKph = null
        lastGpsAtMs = 0L
        Log.i(TAG, "Ride HUD source stopped")
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!started) return
            onUpdate.onRideHudSnapshot(snapshot())
            main.postDelayed(this, REFRESH_MS)
        }
    }

    private val gpsListener = LocationListener { location -> acceptGps(location) }

    private fun startGps() {
        if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Ride HUD GPS skipped because location permission is missing")
            return
        }
        val manager = locations ?: return
        runCatching {
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, gpsListener, Looper.getMainLooper())
            } else if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1_000L, 0f, gpsListener, Looper.getMainLooper())
            }
        }.onFailure { Log.w(TAG, "Ride HUD GPS start failed", it) }
    }

    private fun acceptGps(location: Location) {
        if (!started || !location.hasSpeed()) return
        val speed = location.speed * 3.6
        if (!speed.isFinite() || speed < 0.0 || speed > 300.0) return
        lastGpsSpeedKph = speed
        lastGpsAtMs = SystemClock.elapsedRealtime()
    }

    private fun snapshot(): RideHudSnapshot {
        val session = runCatching { NativeStore.snapshot(app) }.getOrNull()
        val vin = session?.vin
        val store = ExternalDeviceStore(app, externalVehicleSlot(vin))
        val reading = store.lastReading()
        val soc = ExternalBatterySoc.lastSocForVin(app, vin).takeIf { it in 0..100 }
            ?: reading?.soc?.takeIf { it in 0..100 }
        val power = reading?.power?.takeIf { it.isFinite() }
        val range = runCatching {
            val status = NativeStore.status(app)
            val shown = ExternalBatterySoc.overlayStatus(app, status)
            val captured = session ?: NativeStore.snapshot(app)
            val prefs = CouiRangeStore.read(app, captured)
            val ledger = if (prefs.mode == "estimated") readChargeLedger(app, captured) else ChargeLedger()
            CouiRangeStore.statusDisplay(app, shown, ledger, prefs).value
        }.getOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        val gpsAge = SystemClock.elapsedRealtime() - lastGpsAtMs
        val speed = lastGpsSpeedKph?.takeIf { lastGpsAtMs > 0L && gpsAge in 0..GPS_FRESH_MS }
        return RideHudSnapshot(socPercent = soc, powerW = power, rangeKm = range, speedKph = speed)
    }

    companion object {
        private const val TAG = "RideHudCast"
        private const val REFRESH_MS = 500L
        private const val GPS_FRESH_MS = 5_000L
    }
}
