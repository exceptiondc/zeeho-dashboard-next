// iOS 正式版发布：把 CI 产出的未签名 IPA 与 app/version-ios.json 落进产物仓库。
// 只做本地文件事务（校验 + 原子写入），不签名、不推送；推送与线上核对由本会话执行。
import * as fs from 'node:fs';
import path from 'node:path';
import {createHash} from 'node:crypto';
import {ROOT, zipEntries} from './release-inspect.mjs';

const PACKAGE = 'io.github.lswlc33.zeehocoui.ios';
const PUBLIC_BASE = 'https://lswlc33.github.io/zeeho-3d-models/app/';
const IPA_NAME = 'zeehocoui-ios.ipa';
const MANIFEST_NAME = 'version-ios.json';
const MAX_BYTES = 512 * 1024 * 1024;
const NOTES_FILE = path.join(ROOT, 'ios-shell/release-notes-ios.txt');

const usage = () => console.log([
  '用法：node tools/stage-ios-release.mjs <未签名 IPA> [产物仓库目录]',
  '校验包名、正式通道标记、版本与更新说明后，写入 <产物仓库>/app/' + IPA_NAME + ' 与 app/' + MANIFEST_NAME + '。',
  '不执行签名、安装或 git 推送。',
].join('\n'));
const fail = message => { throw Error(message); };

const [ipaArg, artifactsArg] = process.argv.slice(2);
if (!ipaArg || ipaArg === '-h' || ipaArg === '--help') { usage(); process.exit(ipaArg ? 0 : 64); }
const ipa = path.resolve(ipaArg);
const artifacts = path.resolve(artifactsArg || path.join(ROOT, '../zeeho-3d-models'));

if (!fs.existsSync(ipa)) fail('找不到 IPA 文件');
const bytes = fs.readFileSync(ipa);
if (!(bytes.length > 0 && bytes.length <= MAX_BYTES)) fail('IPA 大小超出正式通道上限');

// 只读取 IPA 里的 Info.plist，不执行包内任何内容。
const entries = zipEntries(bytes);
const names = [...entries.keys()];
const plistEntry = names.find(name => /^Payload\/[^/]+\.app\/Info\.plist$/.test(name));
if (!plistEntry) fail('IPA 缺少 Payload/<App>.app/Info.plist');
const plist = entries.get(plistEntry)().toString('utf8');
const pick = key => {
  const match = plist.match(new RegExp('<key>' + key + '</key>\\s*<(string|integer)>([^<]*)</\\1>'));
  return match ? match[2] : '';
};

if (pick('CFBundleIdentifier') !== PACKAGE) fail('IPA 包名不是 ' + PACKAGE);
const channel = pick('ZeehoUpdateChannel');
if (channel !== 'release') fail('IPA 不是正式通道构建（ZeehoUpdateChannel=' + (channel || '缺失') + '）');
const versionName = pick('ZeehoCiVersionName') || pick('CFBundleShortVersionString');
const versionCode = Number(pick('ZeehoCiVersionCode') || pick('CFBundleVersion'));
if (!/^[0-9][A-Za-z0-9._+-]{0,39}$/.test(versionName)) fail('IPA 版本名无效');
if (!Number.isSafeInteger(versionCode) || versionCode < 1 || versionCode > 2100000000) fail('IPA 构建号无效');

const notes = fs.readFileSync(NOTES_FILE, 'utf8').replace(/\r\n/g, '\n').trim();
const lines = notes ? notes.split('\n') : [];
if (!lines.length) fail('iOS 更新说明为空');
if (lines.some(line => !line.trim() || line !== line.trim() || [...line].length > 40)) {
  fail('iOS 更新说明须每行一句、无首尾空格、每行不超过 40 字');
}

const sha256 = createHash('sha256').update(bytes).digest('hex');
const ipaPath = path.join(artifacts, 'app', IPA_NAME);
const manifestPath = path.join(artifacts, 'app', MANIFEST_NAME);
if (fs.existsSync(manifestPath)) {
  const existing = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
  if (Number(existing.versionCode) > versionCode) fail('产物仓库已有更高版本，低版本不能覆盖正式通道');
}

const manifest = {
  schema: 1,
  platform: 'ios',
  channel: 'release',
  packageName: PACKAGE,
  versionName,
  versionCode,
  url: PUBLIC_BASE + IPA_NAME,
  sha256,
  size: bytes.length,
  notes,
  releasedAt: new Date().toISOString().replace(/\.\d{3}Z$/, 'Z'),
};
fs.mkdirSync(path.dirname(ipaPath), { recursive: true });
const writeAtomic = (target, data) => {
  const temp = target + '.tmp';
  fs.writeFileSync(temp, data);
  fs.renameSync(temp, target);
};
writeAtomic(ipaPath, bytes);
writeAtomic(manifestPath, JSON.stringify(manifest, null, 2) + '\n');
console.log(JSON.stringify({
  staged: true,
  artifacts,
  ipa: path.relative(artifacts, ipaPath),
  manifest: path.relative(artifacts, manifestPath),
  versionName, versionCode, sha256, size: bytes.length, notesLines: lines.length,
  next: '核对后由发布者自行 git add/commit/push 产物仓库',
}, null, 2));
