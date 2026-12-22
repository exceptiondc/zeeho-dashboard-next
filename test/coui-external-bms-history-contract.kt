package io.github.lswlc33.zeehowebnext

/** 保护板历史采样与报表的纯规则，不访问磁盘或蓝牙。 */
fun main() {
    var assertions = 0
    fun expect(value: Boolean, reason: String) { assertions++; check(value) { reason } }
    val first = ExternalBatterySample(1_000, soc = 80, voltage = 72.1, current = 3.2, power = 230.0)
    expect(ExternalBatteryHistoryPolicy.shouldRecord(null, first), "first sample accepted")
    expect(!ExternalBatteryHistoryPolicy.shouldRecord(first, first.copy(timeMs = 1_000)), "same timestamp rejected")
    expect(!ExternalBatteryHistoryPolicy.shouldRecord(first, first.copy(timeMs = 10_000, soc = 80)), "unchanged soc within gap rejected")
    expect(ExternalBatteryHistoryPolicy.shouldRecord(first, first.copy(timeMs = 10_000, soc = 79)), "1 percent drop recorded immediately")
    expect(ExternalBatteryHistoryPolicy.shouldRecord(first.copy(remainingAh = 24.00), first.copy(timeMs = 10_000, remainingAh = 23.94)), "ah drop recorded immediately")
    expect(ExternalBatteryHistoryPolicy.shouldRecord(first, first.copy(timeMs = 40_000, soc = 80)), "gap sample accepted")
    expect(ExternalBatteryHistoryPolicy.shouldRecord(first.copy(temperature = 28.0), first.copy(timeMs = 10_000, temperature = 29.0)), "1 degree change recorded immediately")
    expect(ExternalBatteryHistoryPolicy.shouldRecord(first.copy(deltaVoltage = 0.012), first.copy(timeMs = 10_000, deltaVoltage = 0.018)), "delta change recorded immediately")
    expect(ExternalBatteryHistoryPolicy.point(first.copy(temperature = 28.5, deltaVoltage = 0.015)).optDouble("temp") == 28.5, "history keeps temperature")
    expect(ExternalBatteryHistoryPolicy.point(first.copy(temperature = 28.5, deltaVoltage = 0.015)).optDouble("dv") == 15.0, "history stores delta in millivolts")
    expect(ExternalBatteryHistoryPolicy.RETENTION_MS == 365L * 24 * 60 * 60_000, "history retained for 365 days")
    expect(ExternalBatteryHistoryPolicy.MAX_SAMPLES >= 365 * 24 * 120, "sample cap covers a year of 30s records")
    val now = 100_000L
    val trimmed = ExternalBatteryHistoryPolicy.trim(listOf(
        first.copy(timeMs = now - ExternalBatteryHistoryPolicy.RETENTION_MS - 1),
        first.copy(timeMs = now - 1_000),
    ), now)
    expect(trimmed.size == 1 && trimmed.single().timeMs == now - 1_000, "expired samples dropped")
    val window = ExternalBatteryHistoryPolicy.window(listOf(
        first.copy(timeMs = 5_000, soc = 90),
        first.copy(timeMs = 8_000, soc = 86),
        first.copy(timeMs = 12_000, soc = 86, charging = true),
    ), 4_000, 10_000)
    expect(window.size == 2 && window.last().soc == 86, "ride window keeps discharge samples only")
    val charging = listOf(
        first.copy(timeMs = 1_000, charging = true, current = -2.0, soc = 40),
        first.copy(timeMs = 21_000, charging = true, current = -2.1, soc = 42),
        first.copy(timeMs = 41_000, charging = false, current = 1.0, soc = 42),
    )
    expect(ExternalBatteryHistoryPolicy.chargeSessions(charging, 50_000).single().size == 2, "charge session uses bms charging samples")
    expect(ExternalBatteryHistoryPolicy.charging(charging.first()) && !ExternalBatteryHistoryPolicy.charging(charging.last()), "charge state follows bms current")
    val away = listOf(
        first.copy(timeMs = 1_000, charging = true, current = -2.0, soc = 40, remainingAh = 12.0),
        first.copy(timeMs = 21_000, charging = true, current = -2.0, soc = 41, remainingAh = 12.3),
        first.copy(timeMs = 3_621_000, charging = false, current = 0.0, soc = 90, remainingAh = 27.0),
    )
    val bridged = ExternalBatteryHistoryPolicy.chargeSessions(away, 3_630_000).single()
    expect(bridged.size == 3 && bridged.first().soc == 40 && bridged.last().soc == 90, "away charge is bridged by soc rise")
    expect(ExternalBatteryHistoryPolicy.bridgedCharge(bridged), "bridged charge marked incomplete curve")
    val rest = listOf(
        first.copy(timeMs = 1_000, soc = 80, remainingAh = 24.0),
        first.copy(timeMs = 3_601_000, soc = 81, remainingAh = 24.1),
    )
    expect(ExternalBatteryHistoryPolicy.chargeSessions(rest, 3_610_000).isEmpty(), "small rest rebound is not a charge")
    println("External BMS history policy: $assertions synthetic assertions passed")
}
