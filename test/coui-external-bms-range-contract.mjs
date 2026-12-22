// Offline wiring checks: BMS history feeds range estimation and battery pages.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

const read = file => readFileSync(new URL('../app-shell/' + file, import.meta.url), 'utf8').replaceAll('\r\n', '\n');
const android = file => read('webnext/src/main/java/io/github/lswlc33/zeehowebnext/' + file);
const shared = file => read('composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/' + file);

test('BMS samples are recorded and reused by range, battery history and settings', () => {
  const history = android('ExternalBatteryHistory.kt') + android('ExternalBatteryHistoryPolicy.kt');
  const controller = android('ExternalDeviceController.kt');
  const rides = android('CouiDynamicRideHistory.kt');
  const range = android('CouiRangeStore.kt');
  const battery = android('CouiBatteryStore.kt');
  const host = android('AndroidHistoryHostPort.kt');
  const settings = android('vehicle/settings/ui/CouiVehicleSettingsPage.kt');
  const page = shared('ui/BatteryHistoryPage.kt');
  const home = shared('ui/VehiclePages.kt');
  assert.match(controller, /ExternalBatteryHistory\.record/);
  assert.match(controller, /ExternalBatteryHistory\.clear/);
  assert.match(history, /fun overlayReport/);
  assert.match(history, /fun spanReport/);
  assert.match(rides, /ExternalBatteryHistory\.spanReport/);
  assert.match(range, /withExternalSoc/);
  assert.match(range, /ExternalBatteryHistory\.lastSoc/);
  assert.match(battery, /ExternalBatteryHistory\.overlayReport/);
  assert.match(host, /ExternalBatteryHistory\.samples/);
  assert.match(settings, /ExternalBatteryHistory\.remembered/);
  assert.match(page, /BatteryBmsLiveSection/);
  assert.match(home, /live = external\?\.value/);
});
