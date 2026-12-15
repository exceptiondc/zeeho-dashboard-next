package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.data.AppState
import io.github.lswlc33.zeehocoui.data.AppVehicle
import io.github.lswlc33.zeehocoui.data.text
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.preference.MarkWithDividerPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import org.jetbrains.compose.resources.stringResource

/** Shared vehicle list. The row text opens full vehicle details; only the trailing mark selects it. */
@Composable
internal fun VehiclePickerContent(state: AppState, busy: Boolean, onSelect: (AppVehicle) -> Unit,
    onOpenDetail: (AppVehicle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vehicles = state.vehiclePickerVehicles(aggregate = io.github.lswlc33.zeehocoui.platform.LocalSystemHostPort.current.aggregateVehicles())
    Column(modifier.fillMaxWidth()) {
        if (vehicles.isEmpty()) {
            // Binding is always available through the plus icon in the sheet/page header.
            EmptyState(title = stringResource(Res.string.ios_no_vehicle), subtitle = stringResource(Res.string.ios_no_vehicle_hint),
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp).padding(horizontal = 16.dp))
        }
        listOf(false, true).forEach { shared ->
            val group = vehicles.filter { it.shared == shared }
            if (group.isNotEmpty()) {
                PreferenceCategory(title = stringResource(if (shared) Res.string.parity_shared_vehicles else Res.string.parity_own_vehicles))
                RowsCard {
                    group.forEach { vehicle ->
                        item(key = vehicle.ownerAccountId to vehicle.vin) {
                            MarkWithDividerPreference(
                                checked = vehicle.ownerAccountId == state.selectedVehicleAccountId && vehicle.vin == state.selectedVin,
                                onCheckedChange = { checked -> if (checked) onSelect(vehicle) },
                                title = vehicle.name.ifBlank { stringResource(Res.string.ios_vehicle_fallback) },
                                summary = listOf(
                                    vehicle.raw.text("vehicleTypeName", "typeName", "vehicleType", "type", "vehicleName"),
                                    stringResource(Res.string.ios_vehicle_id, vehicle.vin),
                                    stringResource(Res.string.ios_owner, accountLabel(state, vehicle.ownerAccountId)),
                                ).filter(String::isNotBlank).joinToString(" · "),
                                enabled = !busy && !vehicle.retained && !vehicle.stale,
                                onClick = { onOpenDetail(vehicle) },
                            )
                        }
                    }
                }
            }
        }
    }
}
