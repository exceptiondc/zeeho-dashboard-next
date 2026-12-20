import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
const dir = new URL('../app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/', import.meta.url);
const page = readFileSync(new URL('AndroidDeviceOtaPages.kt', dir),'utf8');
const root = readFileSync(new URL('AndroidDevicePage.kt', dir),'utf8');
assert.match(root, /\"ota\"|\"ota_push\"/);
assert.match(page, /ota_info|ota_content|ota_check_version/);
assert.match(page, /MeterPhoneOta|MeterPack|flash|verify/);
assert.match(page, /onOpen\(\"ota_push\"\)/);
const android = new URL('../app-shell/webnext/src/main/java/io/github/lswlc33/zeehowebnext/', import.meta.url);
const host = readFileSync(new URL('AndroidDeviceHostPort.kt', android),'utf8');
const wire = readFileSync(new URL('MeterOtaWire.java', android),'utf8');
assert.doesNotMatch(host, /MeterOtaPolicy\.|offlineModelAllowed/);
assert.doesNotMatch(host.slice(host.indexOf('private suspend fun pushPackage(')), /DEVICE_MODEL_UNSUPPORTED/);
assert.match(host, /"packageReady" to JsonPrimitive\(verified && !localOnly\)/);
assert.match(host, /MeterPackVerify.verifyAny\(source\)/);
assert.match(wire, /put\("vehicleType", vehicleType\)/);
assert.match(page, /val canPush = owned &&/);
assert.doesNotMatch(page, /if \(!ae3\)|if \(model == "AE5I"\) Button/);
for (const lang of ['values','values-zh']) {
  const res = new URL('../app-shell/composeApp/src/commonMain/composeResources/'+lang+'/strings_device_acceptance.xml', import.meta.url);
  assert.doesNotMatch(readFileSync(res,'utf8'), /SW\.1\.01\.15|SW15/i);
}
console.log('PASS shared device OTA route, metadata/version gate and host flash/phone OTA wiring contract');
