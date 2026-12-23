package io.github.lswlc33.zeehowebnext.cast

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display
import android.widget.TextView
import io.github.lswlc33.zeehowebnext.R
import java.util.Locale

/** 把骑行 HUD 画到投屏虚拟屏上，手机物理屏幕可以关闭。 */
internal class RideHudPresentation(context: Context, display: Display) : Presentation(context, display) {
    private var speedView: TextView? = null
    private var socView: TextView? = null
    private var powerView: TextView? = null
    private var rangeView: TextView? = null
    private var latest = RideHudSnapshot()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.ride_hud)
        speedView = findViewById(R.id.ride_hud_speed)
        socView = findViewById(R.id.ride_hud_soc)
        powerView = findViewById(R.id.ride_hud_power)
        rangeView = findViewById(R.id.ride_hud_range)
        render(latest)
    }

    fun render(snapshot: RideHudSnapshot) {
        latest = snapshot
        val unknown = context.getString(R.string.ride_hud_unknown)
        speedView?.text = snapshot.speedKph?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: unknown
        socView?.text = context.getString(
            R.string.ride_hud_soc,
            snapshot.socPercent?.toString() ?: unknown,
        )
        powerView?.text = context.getString(
            R.string.ride_hud_power,
            snapshot.powerW?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: unknown,
        )
        rangeView?.text = context.getString(
            R.string.ride_hud_range,
            snapshot.rangeKm?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: unknown,
        )
    }
}
