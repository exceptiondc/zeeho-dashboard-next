package io.github.lswlc33.zeehowebnext

internal object MeterOtaPolicy {
    /**
     * 手机 OTA / 离线整包刷写是否可用：仅要求自有车辆（非演示、非共享），不检测车型。
     * 与 AE5i 专属的仪表显示/按键控制（[ae5iMeterVehicle]）分开，避免把显示控制一起放开。
     */
    fun available(state: CouiState): Boolean =
        !state.demo && state.vehicle?.isSharedVehicle() == false

    /** 仅 AE5i：仪表显示与自定义按键控制的放行条件。 */
    fun ae5iOnly(state: CouiState): Boolean =
        available(state) && meterVehicleModel(state) == "AE5I"
}
