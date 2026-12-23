package io.github.lswlc33.zeehowebnext.cast

/** 骑行 HUD 一帧展示数据；缺失字段保持空，界面显示未知。 */
internal data class RideHudSnapshot(
    val socPercent: Int? = null,
    val powerW: Double? = null,
    val rangeKm: Double? = null,
    val speedKph: Double? = null,
)
