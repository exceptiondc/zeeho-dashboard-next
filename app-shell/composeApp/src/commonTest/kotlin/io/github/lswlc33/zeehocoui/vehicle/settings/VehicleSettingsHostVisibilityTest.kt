package io.github.lswlc33.zeehocoui.vehicle.settings

import kotlin.test.*

/**
 * 宿主能力与目录投影的接口契约：宿主打不开的入口不进入列表，计数与渲染使用同一份结果。
 * 这里只构造目录行，不涉及 Compose、网络、存储或真实车辆。
 */
class VehicleSettingsHostVisibilityTest {
    private fun entry(id: String, destination: String?, group: VehicleGroup? = VehicleGroup.Meter): ResolvedVehicleEntry =
        ResolvedVehicleEntry(
            definition = VehicleEntryDefinition(
                id = id, group = group, title = 0, kind = VehicleEntryKind.Navigation,
                slot = VehicleEntrySlot.Append, destination = destination,
            ),
            enabled = true, canOpen = true, canEdit = false,
        )

    @Test fun blockedDestinationsAreNotRendered() {
        val model = VehicleSettingsPageModel(
            groups = mapOf(VehicleGroup.Meter to listOf(entry("action-cast", "cast"), entry("action-audio", "audio"))),
            independent = listOf(entry("action-carlife", "carlife", group = null)),
        )
        val visible = hostVisibleVehicleSettings(model) { it == "audio" }
        assertEquals(listOf("action-audio"), visible.groups[VehicleGroup.Meter]?.map { it.definition.id })
        assertTrue(visible.independent.isEmpty())
        assertEquals(1, visible.visibleCount)
    }

    @Test fun hostsThatAllowEveryRouteKeepTheOriginalModel() {
        val model = VehicleSettingsPageModel(
            groups = mapOf(VehicleGroup.Meter to listOf(entry("action-cast", "cast"))), independent = listOf(entry("action-carlife", "carlife")),
        )
        assertSame(model, hostVisibleVehicleSettings(model) { true })
    }

    @Test fun emptiedGroupsDisappearWhileLocalSettingsStay() {
        val model = VehicleSettingsPageModel(
            groups = mapOf(
                VehicleGroup.Meter to listOf(entry("action-cast", "cast")),
                VehicleGroup.Battery to listOf(entry("battery-info", null)),
            ),
            independent = emptyList(),
        )
        val visible = hostVisibleVehicleSettings(model) { false }
        assertEquals(setOf(VehicleGroup.Battery), visible.groups.keys)
        assertEquals(listOf("battery-info"), visible.groups[VehicleGroup.Battery]?.map { it.definition.id })
    }
}
