package io.github.lswlc33.zeehocoui.ui

import io.github.lswlc33.zeehocoui.vehicle.settings.CouiVehicleSettingResolver
import io.github.lswlc33.zeehocoui.vehicle.settings.VehicleGroup
import io.github.lswlc33.zeehocoui.vehicle.settings.VehicleSettingsContext
import io.github.lswlc33.zeehocoui.vehicle.settings.VehicleSettingsSnapshot
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VehicleLinkVehicleSettingTest {
    @Test
    fun vehicleLinkEntryUsesHostAvailabilityForEnabledAndNavigation() {
        val disabled = CouiVehicleSettingResolver.resolvePage(
            VehicleSettingsContext(showUnavailable = true, vehicleLinkAvailable = false),
            VehicleSettingsSnapshot(),
        ) { _, _ -> "" }.groups.getValue(VehicleGroup.Meter).single { it.definition.id == "action-carlife" }
        assertFalse(disabled.enabled)
        assertFalse(disabled.canOpen)

        val enabled = CouiVehicleSettingResolver.resolvePage(
            VehicleSettingsContext(showUnavailable = true, vehicleLinkAvailable = true),
            VehicleSettingsSnapshot(),
        ) { _, _ -> "" }.groups.getValue(VehicleGroup.Meter).single { it.definition.id == "action-carlife" }
        assertTrue(enabled.enabled)
        assertTrue(enabled.canOpen)
    }
    @Test
    fun unavailableVehicleLinkEntryIsHiddenByDefault() {
        val page = CouiVehicleSettingResolver.resolvePage(
            VehicleSettingsContext(vehicleLinkAvailable = false),
            VehicleSettingsSnapshot(),
        ) { _, _ -> "" }
        assertFalse(page.groups.getValue(VehicleGroup.Meter).any { it.definition.id == "action-carlife" })
    }
}
