import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

const root = resolve(import.meta.dirname, '..');
const read = file => readFileSync(resolve(root, file), 'utf8');

// 正式版更新源必须是产物仓库清单，而不是 GitHub Releases。
const policy = read('app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/updates/StableReleasePolicy.kt');
assert.match(policy, /public const val PACKAGE_NAME: String = "io\.github\.lswlc33\.zeehocoui\.ios"/);
assert.match(policy, /app\/version-ios\.json/);
assert.match(policy, /raw\.githubusercontent\.com\/lswlc33\/zeeho-3d-models\/main\/app\/version-ios\.json/);
assert.match(policy, /lswlc33\.github\.io\/zeeho-3d-models\/app\/version-ios\.json/);
assert.match(policy, /record\.string\("channel"\) != "release"/);
assert.match(policy, /record\.string\("platform"\) != "ios"/);
assert.match(policy, /URLProtocol\.HTTPS/);
assert.match(policy, /encodedPath\.endsWith\("\.ipa"\)/);
assert.match(policy, /digestPattern/);
assert.match(policy, /isNewer\(record: StableReleaseRecord, currentVersionCode: Long\)/);
assert.doesNotMatch(policy, /api\.github\.com/);

const ios = read('app-shell/composeApp/src/iosMain/kotlin/io/github/lswlc33/zeehocoui/platform/IosProfileHostPort.kt');
assert.match(ios, /CiUpdateChannel\.RELEASE/);
assert.match(ios, /StableReleasePolicy\.MANIFESTS/);
assert.match(ios, /private suspend fun findNewestStable/);
assert.match(ios, /stableChannel = stableChannel/);
assert.match(ios, /latestCandidate\?\.releaseUrl \?: latestStable\?\.url/);
assert.match(ios, /if \(current\.channel == CiUpdateChannel\.RELEASE\) return stableStatus/);

const model = read('app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/ProfileSectionModels.kt');
assert.match(model, /val stableChannel: Boolean = false/);
const card = read('app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/ui/ProfileUpdateCard.kt');
assert.match(card, /profile_update_stable_source/);
assert.match(card, /profile_update_stable_open/);

// 双语资源必须同步维护。
const zh = read('app-shell/composeApp/src/commonMain/composeResources/values-zh/strings_ci_update.xml');
const en = read('app-shell/composeApp/src/commonMain/composeResources/values/strings_ci_update.xml');
const keys = text => [...text.matchAll(/<string name="([^"]+)"/g)].map(match => match[1]).sort();
assert.deepEqual(keys(en), keys(zh), 'ci update strings must stay in sync');
assert.ok(keys(en).includes('profile_update_stable_source'));
assert.ok(keys(en).includes('profile_update_stable_open'));

const stage = read('tools/stage-ios-release.mjs');
assert.match(stage, /io\.github\.lswlc33\.zeehocoui\.ios/);
assert.match(stage, /channel !== 'release'/);
assert.match(stage, /createHash\('sha256'\)/);
assert.match(stage, /version-ios\.json/);
assert.match(stage, /zeehocoui-ios\.ipa/);
assert.match(stage, /低版本不能覆盖正式通道/);
assert.match(stage, /writeAtomic/);
assert.doesNotMatch(stage, /git push|execSync|spawnSync\(\s*'git'/);

const notes = read('ios-shell/release-notes-ios.txt').trim().split('\n');
assert.ok(notes.length >= 1 && notes.length <= 8, 'iOS release notes need 1-8 lines');
for (const line of notes) {
  assert.equal(line, line.trim());
  assert.ok([...line].length <= 40, 'iOS release note line too long: ' + line);
  assert.ok(line.endsWith('。'), 'iOS release note line must end with a period: ' + line);
}

const doc = read('docs/架构与维护/iOS发布流程.md');
assert.match(doc, /version-ios\.json/);
assert.match(doc, /stage-ios-release\.mjs/);
assert.match(doc, /产物仓库/);
assert.match(doc, /CI 只负责构建/);

console.log('PASS ios-stable-update');
