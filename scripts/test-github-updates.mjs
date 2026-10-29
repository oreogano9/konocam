import assert from 'node:assert/strict';
import fs from 'node:fs';
import crypto from 'node:crypto';
import {releaseManifest} from './publish-github-update.mjs';
import {isSettingsKey} from '../web/settingsSync.js';
import {setupGithubUpdates} from '../web/githubUpdates.js';
const gradle = 'versionCode 89\nversionName "1.0.5-film-beta.86"';
const bytes = Buffer.from('APK fixture');
for (const channel of ['beta', 'stable']) {
  const value = releaseManifest(channel, gradle, bytes);
  assert.equal(value.channel, channel);
  assert.equal(value.versionCode, 89);
  assert.equal(value.size, bytes.length);
  assert.equal(value.sha256, crypto.createHash('sha256').update(bytes).digest('hex'));
}
assert.throws(() => releaseManifest('../x', gradle, bytes));
assert.throws(() => releaseManifest('beta', '', bytes));
assert.equal(isSettingsKey('githubToken'), false);
const read = file => fs.readFileSync(new URL(file, import.meta.url), 'utf8');
const native = read('../android/app/src/main/java/com/konocam/app/KonoGithubUpdates.java');
assert.ok(native.includes('prefs.getString("githubChannel", "stable")'));
assert.ok(!native.includes('"Authorization"'));
assert.ok(!native.includes('"api.github.com"'));
assert.ok(native.includes('KonoCloudSyncManager.verifyUpdate(context, partial, manifest)'));
assert.ok(native.includes('setInstanceFollowRedirects(false)'));
assert.ok(native.includes('total != manifest.getLong("size")'));
assert.ok(native.includes('ensureActive(requestGeneration)'));
assert.ok(native.includes('partial.renameTo(output)'));
const publisher = read('./publish-github-update.mjs');
assert.ok(publisher.includes('repo.private !== false'));
assert.ok(publisher.indexOf("'upload', channel") < publisher.indexOf("'--draft=false'"));
const listeners = {};
const checkbox = {checked: true, addEventListener: (event, fn) => {listeners[event] = fn;}};
const button = {addEventListener: (event, fn) => {listeners.check = fn;}};
const output = {};
const calls = [];
globalThis.document = {querySelector: () => ({querySelector: selector => selector.startsWith('input') ? checkbox : selector === 'output' ? output : button})};
globalThis.window = {Capacitor: {Plugins: {KonoNativeBridge: {
  getGithubUpdateSettings: async () => ({channel: 'stable'}),
  configureGithubUpdates: async value => {calls.push(value); return value;},
  checkGithubUpdates: async () => {calls.push('check');},
}}}};
await setupGithubUpdates();
assert.equal(checkbox.checked, false, 'Stable is the default');
checkbox.checked = true; await listeners.change();
assert.deepEqual(calls[0], {channel: 'beta'});
checkbox.checked = false; await listeners.change();
assert.deepEqual(calls[1], {channel: 'stable'});
await listeners.check(); assert.equal(calls[2], 'check');
assert.equal(button.disabled, false);
delete globalThis.window; delete globalThis.document;
console.log('Public GitHub updates: stable default, beta checkbox, anonymous verified downloads and publication checks passed.');
