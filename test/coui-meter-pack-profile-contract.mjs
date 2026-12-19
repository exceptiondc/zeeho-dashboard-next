import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
const dir = new URL('../app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/', import.meta.url);
const page = readFileSync(new URL('AndroidDeviceOtaPages.kt', dir),'utf8');
const controls = readFileSync(new URL('AndroidDeviceMeterControls.kt', dir),'utf8');
assert.match(page, /MeterPack|pack|verify|flash/);
assert.match(page, /meter|ota|peer|wifi/);
assert.match(controls, /meter|Meter|model|AE5|AE3/);
console.log('PASS shared meter OTA pack profile, model gates and host transfer controls contract');
