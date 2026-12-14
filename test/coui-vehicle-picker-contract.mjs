// Source contract for the vehicle picker, the vehicle details page and the bind/unbind flow.
// No UI runtime, device or real account/VIN/ID validation. Run from the repository root:
//   node --test test/coui-vehicle-picker-contract.mjs
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const read = relative => readFile(path.join(root, relative), 'utf8').then(text => text.replaceAll('\r\n', '\n'));
const ui = 'app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/';
const data = 'app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/data/';
const res = 'app-shell/composeApp/src/commonMain/composeResources/';

test('the vehicle picker shows the full VIN with the official model and the vehicle code', async () => {
  const [picker, media, zh, en] = await Promise.all([
    read(ui + 'VehiclePicker.kt'),
    read(ui + 'AndroidMediaData.kt'),
    read(res + 'values-zh/strings_ios.xml'),
    read(res + 'values/strings_ios.xml'),
  ]);

  assert.ok(!picker.includes('takeLast(4)'), 'The picker never shortens the VIN to its suffix');
  assert.equal(picker.split('stringResource(Res.string.ios_vehicle_id, vehicle.vin)').length - 1, 2,
    'Both the list rows and the current-vehicle block show the full VIN');
  assert.ok(!zh.includes('车辆尾号') && !en.includes('Vehicle ending'), 'The VIN label no longer promises a suffix');

  assert.ok(picker.includes('stringResource(Res.string.parity_vehicle_model)'), 'The current vehicle keeps one vehicle model row');
  assert.ok(!picker.includes('Res.string.parity_vehicle_code'), 'Model and code share one row instead of two');
  assert.ok(picker.includes('listOf(model, code)') && picker.includes('.distinct().joinToString(" · ")'),
    'That row joins model and code with a separator and never repeats an identical value');
  assert.ok(media.includes('home.text("vehicleTypeName", "typeName", "vehicleType", "type", "vehicleName")'),
    'The code half reuses the 车型 reader of the vehicle-art page');
  assert.ok(picker.includes('androidMediaOfficialType('), 'The code half resolves through that shared reader');
});

test('own and shared vehicle rows are divided settings rows with a separate details entry', async () => {
  const [picker, host] = await Promise.all([read(ui + 'VehiclePicker.kt'), read(ui + 'HomePageHost.kt')]);

  // COUI draws the dividers between rows of one CardListGroup; hand-drawn dividers are not allowed.
  assert.ok(picker.includes('RowsCard {') && picker.includes('group.forEach { vehicle ->'),
    'Each group is one divided card of rows');
  assert.ok(picker.includes('item(key = vehicle.ownerAccountId to vehicle.vin)'),
    'Every vehicle is its own row item, which is what receives the divider');
  assert.ok(!picker.includes('HorizontalDivider('), 'Dividers come from the card list group, not from drawn lines');
  assert.equal(picker.split('MarkPreference(').length - 1, 1,
    'One check-mark row template serves both own and shared vehicles');
  assert.ok(picker.includes('checked = vehicle.ownerAccountId == state.selectedVehicleAccountId && vehicle.vin == state.selectedVin'),
    'The row keeps setting the current vehicle');
  assert.ok(picker.includes('onClick = { onSelect(vehicle) }'), 'Selecting stays on the row itself');
  assert.ok(picker.includes('endActions = {') && picker.includes('onOpenDetail(vehicle)'),
    'The row tail opens the vehicle details without stealing the selection tap');
  assert.ok(picker.includes('onAddVehicle'), 'The picker exposes the add-vehicle entry');
  assert.ok(picker.includes('actionText = stringResource(Res.string.vman_add_vehicle)'),
    'An empty garage guides the user into binding');

  // The bottom sheet puts 新增车辆 in its top-right action slot.
  assert.ok(host.includes('endAction = {') && host.includes('Res.string.vman_add_vehicle'),
    'The vehicle sheet carries a top-right add button');
  assert.ok(host.includes('onOpen(AppRoute.VehicleBind)') && host.includes('AppRoute.VehicleDetail('),
    'The sheet navigates to the bind page and to the details page');
});

test('the details page lists the official fields and unbinds with one confirmed DELETE', async () => {
  const [detail, repo] = await Promise.all([read(ui + 'VehicleDetailPage.kt'), read(data + 'AppRepository.kt')]);

  for (const key of ['vman_alias', 'vman_vin', 'vman_plate', 'vman_type', 'vman_binding_state',
    'vman_shared_from', 'vman_share_end', 'vman_bind_date', 'vman_first_bind_date', 'vman_activation_date']) {
    assert.ok(detail.includes('Res.string.' + key), 'The details page renders ' + key);
  }
  assert.ok(detail.includes('pick("licensePlate")') && detail.includes('pick("vehicleTypeName", "vehicleType")'),
    'Plate and type come from the same readers as the rest of the app');
  assert.ok(detail.includes('pick("bindDate", "bindStartTime")') && detail.includes('pick("firstBindDate")'),
    'Binding timestamps use the vehicleHomePage fields');
  assert.ok(detail.includes('pick("shareNickName", "shareName")') && detail.includes('pick("shareEndTime")'),
    'Shared vehicles show their source and end date');
  assert.ok(detail.includes('summary = if (current) reading(state.status?.mileageKm, " km") else "—"'),
    'Mileage is never borrowed from another vehicle, a missing value stays a placeholder');
  assert.ok(detail.includes('try { repository.callFeature(identity, "vehicle_home") }'),
    'The page reads the cloud detail instead of guessing fields');

  // The official unbind is one DELETE; the reported 线上解绑申请 must not appear in the app.
  assert.ok(repo.includes('featureWriteOnce(identity, "car_unbind")'), 'Unbind is a single confirmed write');
  assert.ok(!repo.includes('unbind/apply'), 'The reviewed online unbind application is not offered');
  assert.ok(repo.includes('reply.data.flag() ?: fail("UNBIND_RESULT_UNKNOWN")'),
    'An unknown removal result is never treated as success');
  assert.ok(repo.includes('if (!removed) fail("UNBIND_NOT_APPLIED")'), 'A refused removal keeps the membership');
  assert.ok(repo.includes('if (vehicle.shared) fail("SHARED_VEHICLE_UNBIND")'), 'Shared vehicles cannot be unbound');
  assert.ok(repo.includes('fail("VEHICLE_NOT_CURRENT")'), 'Only the current membership can be unbound here');
  assert.ok(repo.includes('history = s.history.filterNot { it.ownerAccountId == ownerAccountId && it.vin == vin }'),
    'Local history is dropped for that owner and VIN only');
  assert.ok(repo.includes('removeVehicleSettingsCache(ownerAccountId, vin)'),
    'The per-vehicle settings cache is dropped with the membership');
  assert.ok(repo.includes('if (dropped) "" else s.selectedVin'), 'The selection of the removed vehicle is cleared');

  assert.ok(detail.includes('neutral = DialogButtonBarAction(stringResource(Res.string.vman_unbind_confirm)'),
    'The destructive action sits in the neutral slot COUI colours as error');
  assert.ok(detail.includes('stringResource(Res.string.vman_unbind_body, vin)'),
    'The confirmation repeats the exact VIN');
  assert.ok(detail.includes('titleColor = BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.error)'),
    'The unbind row uses the dangerous-operation style');
  assert.ok(detail.includes('vehicle.shared -> stringResource(Res.string.vman_unbind_shared)'),
    'A shared vehicle explains why unbinding is disabled');
  assert.ok(detail.includes('!current -> stringResource(Res.string.vman_unbind_select_first)'),
    'A non-current vehicle explains the prerequisite');
});

test('the bind page follows the official fields, validation and privacy rules', async () => {
  const [bind, requests, repo, endpoints] = await Promise.all([
    read(ui + 'BindVehiclePage.kt'),
    read(data + 'AppFeatureRequests.kt'),
    read(data + 'AppRepository.kt'),
    read(data + 'AppFeatureEndpoints.kt'),
  ]);

  assert.ok(bind.includes('Res.string.vman_bind_vin') && bind.includes('Res.string.vman_bind_name')
    && bind.includes('Res.string.vman_bind_id'), 'VIN, real name and ID number are the three inputs');
  assert.ok(bind.includes('maxCount = 17') && bind.includes('KeyboardOptions(keyboardType = KeyboardType.Ascii)'),
    'The VIN field mirrors the official 17-character alphanumeric entry');
  assert.ok(bind.includes('visualTransformation = PasswordVisualTransformation()'),
    'The ID number is never rendered in clear text');
  assert.ok(bind.includes('vehicleManageMaskIdNumber(') && bind.includes('"*".repeat('),
    'A stored identity is shown masked');
  assert.ok(!bind.includes('rememberSaveable {'), 'No form value is written into saved instance state');
  assert.ok(!bind.includes('println') && !bind.includes('Log.'), 'The bind page writes no identifier into a log');

  assert.ok(requests.includes('"bind_vehicle" ->') && requests.includes('row.keys != setOf("frameNo", "realName", "idNumber", "isUpdateUserInfo")'),
    'bindCar_v3 accepts exactly the official BindCarReq fields');
  assert.ok(requests.includes('if (string(row, "isUpdateUserInfo") !in setOf("0", "1")) fail("FEATURE_BODY_INVALID")'),
    'isUpdateUserInfo is a 0/1 flag');
  assert.ok(requests.includes('internal fun appFeatureValidFrameNo(') && requests.includes('internal fun appFeatureValidRealName(')
    && requests.includes('internal fun appFeatureValidIdNumber('), 'Every field has its own validator');
  assert.ok(requests.includes('val check = "10X98765432"'), 'The ID number is checked against the GB 11643 check digit');
  assert.ok(requests.includes('"car_set_save" ->') && requests.includes('string(row, "vinNo") != vin'),
    'The alias update carries only the current VIN alias and plate');

  // Endpoint registration: paths and methods come from IHmService, not from a screen.
  assert.ok(endpoints.includes('e("car_unbind", "/v1.0/app/cfmotoserverapp/carSet/{vin}", "DELETE")'));
  assert.ok(endpoints.includes('e("bind_vehicle", "/v1.0/app/cfmotoserverapp/bindCar_v3", "POST")'));
  assert.ok(endpoints.includes('e("car_set_save", "/v1.0/app/cfmotoserverapp/carSet", "POST")'));
  assert.ok(endpoints.includes('e("bind_car_user", "/v1.0/app/cfmotoserverapp/bindCarUser")'));
  assert.ok(endpoints.includes('"car_unbind", "car_set_save",'), 'Membership writes stay vehicle-scoped');
  const scoped = endpoints.slice(endpoints.indexOf('private val vehicleIds = setOf('), endpoints.indexOf('private val getWrites'));
  assert.ok(!scoped.includes('bind_vehicle') && !scoped.includes('bind_car_user'),
    'Binding is account-scoped because no vehicle is selected yet');

  assert.ok(repo.includes('val accepted = (reply.data as? JsonObject)?.get("result").flag() ?: fail("BIND_RESULT_UNKNOWN")'),
    'A missing bind result is never success');
  assert.ok(repo.includes('if (!accepted) return AppVehicleBindResult(reply)'), 'A refused bind stays a refusal');
  assert.ok(repo.includes('try { refresh() } catch (_: AppFailure) { }') && repo.includes('val listed = mutex.withLock'),
    'A bind only selects a membership the garage re-read actually returned');
  assert.ok(repo.includes('put("frameNo", frame)') && repo.includes('put("isUpdateUserInfo", if (updateUserInfo) "1" else "0")'),
    'The request body is built from the form, never from the selected vehicle');
});

test('the vehicle management copy exists in both languages with the same keys', async () => {
  const [en, zh] = await Promise.all([
    read(res + 'values/strings_vehicle_manage.xml'),
    read(res + 'values-zh/strings_vehicle_manage.xml'),
  ]);
  const keys = xml => [...xml.matchAll(/<string name="([^"]+)"/g)].map(item => item[1]).sort();
  const english = keys(en);
  assert.ok(english.length >= 30, 'The management screens have their own string block');
  assert.equal(new Set(english).size, english.length, 'Keys are unique');
  assert.deepEqual(english, keys(zh), 'Chinese and English keys must match');
  for (const key of ['vman_add_vehicle', 'vman_detail', 'vman_unbind', 'vman_unbind_confirm',
    'vman_bind_title', 'vman_bind_conflict', 'vman_bind_id_note', 'vman_shared_from']) {
    assert.ok(english.includes(key), 'Both languages carry ' + key);
  }
  assert.ok(zh.includes('线上解绑申请') && en.includes('online unbind application'),
    'Both languages state that the online unbind application is not offered');
});
