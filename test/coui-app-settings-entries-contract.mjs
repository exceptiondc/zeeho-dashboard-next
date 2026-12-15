// Source contract for the app-settings entries; no UI runtime or device validation.
// Run from the repository root: node --test test/coui-app-settings-entries-contract.mjs
import assert from 'node:assert/strict';
import { readFile, readdir } from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const read = relative => readFile(path.join(root, relative), 'utf8').then(text => text.replaceAll('\r\n', '\n'));
const ui = 'app-shell/composeApp/src/commonMain/kotlin/io/github/lswlc33/zeehocoui/';

test('the account detail copy action uses a transparent button and keeps its account check', async () => {
  const sheet = await read(ui + 'ui/SharedCommonTopBar.kt');
  const from = sheet.indexOf('Res.string.secondary_coui_login_credential');
  const to = sheet.indexOf('Res.string.secondary_coui_copy_token', from);
  assert.ok(from >= 0 && to > from);
  const copy = sheet.slice(from, to);
  assert.ok(copy.includes('Color.Transparent') && copy.includes('materialBackdrop = false'));
  assert.ok(copy.includes('it.id == shown.id && it.token == shown.token'));
});

test('the app settings sheet no longer offers backup and migration', async () => {
  const [sheet, systemPage, route, routes] = await Promise.all([
    read(ui + 'ui/SharedCommonTopBar.kt'),
    read(ui + 'ui/AndroidSystemPage.kt'),
    read(ui + 'navigation/CouiRoute.kt'),
    read(ui + 'ui/SharedAndroidRoutes.kt'),
  ]);

  assert.ok(!sheet.includes('secondary_cm_title'), 'The settings sheet has no backup entry');
  assert.ok(!sheet.includes('state.error'),
    'The sheet never echoes the app-wide error it does not own');
  assert.ok(!sheet.includes('OperationNotice('),
    'The sheet reports failures through the shared snackbar feedback, not an inline banner');
  assert.ok(!sheet.includes('"recovery"'), 'The settings sheet never routes to the removed page');
  assert.ok(!systemPage.includes('AndroidSystemRecoveryPage'), 'The migration page is gone');
  assert.ok(!systemPage.includes('"recovery"'), 'No route branch still points at it');
  assert.ok(!route.includes('CouiRoute.Recovery'), 'The route declaration and registry drop it');
  assert.ok(!routes.includes('AppRoute.Recovery'), 'Route registration drops it');
});

test('the rendering switch is supplied only by iOS and its saved value configures the next controller', async () => {
  const [entries, main] = await Promise.all([
    read(ui + 'ui/SharedNativeSettingsEntries.kt'),
    read('app-shell/composeApp/src/iosMain/kotlin/io/github/lswlc33/zeehocoui/MainViewController.kt'),
  ]);
  assert.match(entries, /staticCompositionLocalOf<ParallelRenderingPreference\?> \{ null \}/);
  assert.match(entries, /LocalParallelRenderingPreference\.current \?: return\s+Card\(/);
  assert.match(main, /defaults\.objectForKey\(PARALLEL_RENDERING_KEY\) == null \|\| defaults\.boolForKey\(PARALLEL_RENDERING_KEY\)/);
  assert.match(main, /defaults\.setBool\(enabled, forKey = PARALLEL_RENDERING_KEY\)/);
  assert.match(main, /val rendering = iosParallelRenderingPreference\(\)\s+val compose = ComposeUIViewController\(configure = \{ parallelRendering = rendering\.active \}\)/);
  assert.match(main, /LocalParallelRenderingPreference provides rendering/);
  async function sources(relative) {
    const items = await readdir(path.join(root, relative), { withFileTypes: true });
    return (await Promise.all(items.map(item => item.isDirectory() ? sources(relative + '/' + item.name)
      : item.name.endsWith('.kt') ? read(relative + '/' + item.name) : ''))).join('\n');
  }
  for (const relative of ['app-shell/composeApp/src/commonMain', 'app-shell/composeApp/src/androidMain',
    'app-shell/composeApp/src/jvmMain', 'app-shell/webnext/src/main/java']) {
    assert.doesNotMatch(await sources(relative), /LocalParallelRenderingPreference\s+provides/,
      'Non-iOS hosts must leave the rendering preference absent');
  }
});

test('the switch distinguishes its running mode from its saved selection and supplies bilingual restart hints', async () => {
  const entries = await read(ui + 'ui/SharedNativeSettingsEntries.kt');
  assert.match(entries, /val active: Boolean/);
  assert.match(entries, /if \(selected == enabled\) return\s+persist\(enabled\)\s+selected = enabled/);
  assert.match(entries, /rendering\.active && !rendering\.selected -> Res\.string\.ios_parallel_rendering_pending_off/);
  assert.match(entries, /!rendering\.active && rendering\.selected -> Res\.string\.ios_parallel_rendering_pending_on/);
  assert.match(entries, /rendering\.active -> Res\.string\.ios_parallel_rendering_on/);
  assert.match(entries, /else -> Res\.string\.ios_parallel_rendering_off/);
  for (const locale of ['values', 'values-zh']) {
    const strings = await read('app-shell/composeApp/src/commonMain/composeResources/' + locale + '/strings_ios.xml');
    for (const suffix of ['', '_on', '_off', '_pending_off', '_pending_on']) {
      assert.ok(strings.includes('name="ios_parallel_rendering' + suffix + '"'));
    }
    assert.match(strings, locale === 'values' ? /Fully close and reopen the app/ : /完全退出并重新打开 App/);
  }
});
