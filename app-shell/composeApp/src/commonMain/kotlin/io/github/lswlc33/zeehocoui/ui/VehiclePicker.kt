package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.data.AppState
import io.github.lswlc33.zeehocoui.data.AppVehicle
import io.github.lswlc33.zeehocoui.data.text
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.preference.MarkPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import org.jetbrains.compose.resources.stringResource

/** Shared by the home sheet and the existing vehicles route; selection is owner + VIN.
 *
 * 自有与共享车辆都渲染成带分隔线的设置项：每一行是 [CardListGroup] 的独立 item，行间分隔线由
 * COUI 自己画（不要手加 HorizontalDivider）。行内勾选仍然只负责「设为当前车辆」，行尾的
 * 信息按钮进入车辆详情；右上角/页面顶栏的「新增车辆」进入绑定流程。 */
@Composable
internal fun VehiclePickerContent(state: AppState, busy: Boolean, onSelect: (AppVehicle) -> Unit,
    onOpenDetail: (AppVehicle) -> Unit, onAddVehicle: () -> Unit, onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vehicles = state.vehiclePickerVehicles(aggregate = io.github.lswlc33.zeehocoui.platform.LocalSystemHostPort.current.aggregateVehicles())
    val detailLabel = stringResource(Res.string.vman_detail_open)
    Column(modifier.fillMaxWidth()) {
        if (vehicles.isEmpty()) {
            EmptyState(title = stringResource(Res.string.ios_no_vehicle), subtitle = stringResource(Res.string.ios_no_vehicle_hint),
                actionText = stringResource(Res.string.vman_add_vehicle), onActionClick = onAddVehicle,
                modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp).padding(horizontal = 16.dp))
        }
        listOf(false, true).forEach { shared ->
            val group = vehicles.filter { it.shared == shared }
            if (group.isNotEmpty()) {
                PreferenceCategory(title = stringResource(if (shared) Res.string.parity_shared_vehicles else Res.string.parity_own_vehicles))
                RowsCard {
                    group.forEach { vehicle ->
                        item(key = vehicle.ownerAccountId to vehicle.vin) {
                            MarkPreference(
                                title = vehicle.name.ifBlank { stringResource(Res.string.ios_vehicle_fallback) },
                                summary = stringResource(Res.string.parity_vehicle_summary,
                                    stringResource(Res.string.ios_vehicle_id, vehicle.vin),
                                    stringResource(Res.string.ios_owner, accountLabel(state, vehicle.ownerAccountId))),
                                checked = vehicle.ownerAccountId == state.selectedVehicleAccountId && vehicle.vin == state.selectedVin,
                                enabled = !busy && !vehicle.retained && !vehicle.stale,
                                onClick = { onSelect(vehicle) },
                                endActions = {
                                    IconButton(onClick = { onOpenDetail(vehicle) },
                                        modifier = Modifier.semantics { contentDescription = detailLabel }) {
                                        Icon(COUIIcons.Info, null, Modifier.size(20.dp), tint = COUITheme.colorScheme.labelSecondary)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        if (vehicles.isNotEmpty()) RowsCard {
            item {
                BasicComponent(title = stringResource(Res.string.vman_add_vehicle),
                    summary = stringResource(Res.string.vman_add_vehicle_hint), onClick = onAddVehicle)
            }
        }
        LoadingButton(text = stringResource(Res.string.ios_refresh), isLoading = busy || state.vehicleListRefreshing,
            loadingText = stringResource(Res.string.ios_working), enabled = state.account != null && !busy && !state.vehicleListRefreshing,
            onClick = onRefresh, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
            colors = ButtonDefaults.textButtonColorsPrimary())
        state.vehicle?.let { vehicle ->
            PreferenceCategory(title = stringResource(Res.string.parity_current_vehicle))
            // 车辆型号 merges the explicit type name with the 车型 field the vehicle-art page
            // shows (shared vehicle_home/row reader).
            val model = vehicle.raw.text("vehicleTypeName", "typeName", "vehicleType", "type")
            val code = androidMediaOfficialType(androidMediaVehicleHome(state))
            RowsCard {
                item { BasicComponent(title = vehicle.name.ifBlank { stringResource(Res.string.ios_vehicle_fallback) }, summary = stringResource(Res.string.ios_vehicle_id, vehicle.vin)) }
                // One row: "model · code". Identical values collapse so the line never repeats itself.
                val typeLine = listOf(model, code).map(String::trim).filter(String::isNotEmpty).distinct().joinToString(" · ")
                item { BasicComponent(title = stringResource(Res.string.parity_vehicle_model), summary = typeLine.ifBlank { "—" }) }
                item { BasicComponent(title = stringResource(Res.string.ios_accounts), summary = accountLabel(state, vehicle.ownerAccountId)) }
                item { BasicComponent(title = stringResource(Res.string.parity_total_mileage), summary = reading(state.status?.mileageKm, " km")) }
                item { BasicComponent(title = stringResource(Res.string.vman_detail), onClick = { onOpenDetail(vehicle) }) }
            }
        }
    }
}
