// 离线编译并执行 MeterPackVerify 的平台区间判定（合成字节数，不构造真实整包、不读取用户文件）。
// 运行：node test/coui-meter-pack-profile-contract.mjs
import assert from 'node:assert/strict';
import { existsSync, readFileSync, writeFileSync, readdirSync, mkdirSync, mkdtempSync, rmSync } from 'node:fs';
import { homedir, tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const source = path.join(root, 'app-shell/webnext/src/main/java/io/github/lswlc33/zeehowebnext');
const javaHome = process.env.JAVA_HOME || 'E:/Java/jdk-21.0.12.1+1';
const suffix = process.platform === 'win32' ? '.exe' : '';
const java = path.join(javaHome, 'bin', 'java' + suffix);
const javac = path.join(javaHome, 'bin', 'javac' + suffix);
for (const file of [java, javac]) assert.ok(existsSync(file), '缺少本机 JDK：' + file);

const temp = mkdtempSync(path.join(tmpdir(), 'coui-meter-pack-profile-'));
const classes = path.join(temp, 'classes');
mkdirSync(classes);
function run(command, args) {
  const result = spawnSync(command, args, { encoding: 'utf8', timeout: 120_000, maxBuffer: 4 * 1024 * 1024 });
  if (result.error) throw result.error;
  if (result.status !== 0) throw Error(result.stdout + result.stderr);
  if (result.stdout) process.stdout.write(result.stdout);
}
try {
  run(javac, ['-encoding', 'UTF-8', '-d', classes,
    path.join(source, 'MeterPackVerify.java'), path.join(root, 'test/MeterPackProfileContract.java')]);
  run(java, ['-Dfile.encoding=UTF-8', '-cp', classes, 'io.github.lswlc33.zeehowebnext.MeterPackProfileContract']);

  // 源码约定：放行只按平台区间 + 结构自检，不再按唯一字节数；两处调用点都走统一入口。
  const verify = readFileSync(path.join(source, 'MeterPackVerify.java'), 'utf8');
  assert.match(verify, /static final long MIN_PACK_BYTES = 80L \* 1024 \* 1024;/);
  assert.match(verify, /public boolean covers\(long size\)/);
  assert.doesNotMatch(verify, /p\.packSize == size/, '不再按唯一字节数放行');
  assert.match(verify, /public boolean covers\(long size\)/);
  assert.ok(!verify.includes('ae4Ae5ProfileForSize'), '区间判定不再区分 AE4/AE5 与 AE7 型号');
  const page = readFileSync(path.join(source, 'CouiMeterOtaPage.kt'), 'utf8');
  assert.doesNotMatch(page, /ae5iPack|profileForSize/, '页面不再按包体档案门控');
  assert.match(page, /packVersion = if \(packReady\)/, '选包后读取固件版本供确认弹窗展示');
  assert.match(page, /cmota_firmware_version/);
  assert.match(page, /cmota_vehicle_version/);
  const hostPort = readFileSync(path.join(source, 'AndroidDeviceHostPort.kt'), 'utf8');
  assert.doesNotMatch(hostPort, /MeterOtaPolicy\.modelAllowed|profileForSize/, '宿主推送不再按车型或包体档案拦截');
  assert.doesNotMatch(verify, /profileForSize\(pack\.getSize\(\)\) == null|profileForSize\(r\.packSize\) == null|t3\.total == profile\.partitions|t4\.total == profile\.md5Points/, '校验不再按档案区间/数量拒绝');
  assert.match(hostPort, /"targetVersion" to JsonPrimitive\(targetVersion\)/, '共享宿主选包后发布目标固件版本');
  const wire = readFileSync(path.join(source, 'MeterOtaWire.java'), 'utf8');
  assert.doesNotMatch(wire, /put\("vehicleType", "AE5I"\)/, '手机 OTA 不再把所有车型写死成 AE5I');
  assert.match(hostPort, /wire\.push\([\s\S]*?model\(\)\)/, '共享宿主按当前车型发送手机 OTA 元数据');
  assert.match(page, /client\.push\([\s\S]*?meterVehicleModel\(identity\)\)/, '旧页按当前车型发送手机 OTA 元数据');
  const sharedOta = readFileSync(path.join(root, 'app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/AndroidDeviceOtaPages.kt'), 'utf8');
  const sharedControls = readFileSync(path.join(root, 'app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/AndroidDeviceMeterControls.kt'), 'utf8');
  assert.doesNotMatch(sharedOta, /if \(model == "AE5I"\)/, '共享 OTA 页手机推送不再只在 AE5I 显示');
  assert.match(sharedOta, /firmwareVersion = meter\.text\("targetVersion"\), vehicleVersion = model/, '共享确认弹窗携带固件与车辆版本');
  assert.match(sharedControls, /Res\.string\.device_wiring_firmware_version[\s\S]*?Res\.string\.device_wiring_vehicle_version/, '共享确认弹窗展示固件与车辆版本');
  const iosHost = readFileSync(path.join(root, 'app-shell/composeApp/src/iosMain/kotlin/io/github/lswlc33/zeehocoui/platform/IosDeviceHostPort.kt'), 'utf8');
  assert.match(iosHost, /cur\["targetVersion"\] = JsonPrimitive\(pickedPackageVersion\)/, 'iOS 选包后发布固件版本供确认弹窗展示');
  console.log('PASS meter pack platform-band contract');
} finally {
  rmSync(temp, { recursive: true, force: true });
}
