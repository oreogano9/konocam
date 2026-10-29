import assert from 'node:assert/strict';
import fs from 'node:fs';
import {applyBundledSettings, BUNDLED_SETTINGS} from '../web/bundledSettings.js';

const values = new Map();
const storage = {getItem: key => values.get(key) ?? null, setItem: (key, value) => values.set(key, value)};
assert.equal(Object.keys(BUNDLED_SETTINGS).length, 15);
assert.ok(Object.keys(BUNDLED_SETTINGS).every(key => !/favorite|rating|sample|aws|cloud|credential|secret|token/i.test(key)));
applyBundledSettings(storage, {...BUNDLED_SETTINGS,
  'analoguecam-favorite-cameras': '["camera-1"]', 'kono-favorite-frames': '["frame-1"]',
  'kono-camera-rating:camera-1': '3', 'kono-camera-sample:camera-1': 'private-source',
  'aws-secret-key': 'not-a-real-secret'});
assert.equal(values.get('kono-highlight-priority'), '1');
assert.equal(values.get('analoguecam-accent-color'), '#b66f8d');
for (const key of ['analoguecam-favorite-cameras', 'kono-favorite-frames', 'kono-camera-rating:camera-1', 'kono-camera-sample:camera-1', 'aws-secret-key']) {
  assert.equal(values.has(key), false);
}
values.set('kono-highlight-priority', '0');
values.delete('analoguecam-accent-color');
applyBundledSettings(storage);
assert.equal(values.get('kono-highlight-priority'), '0');
assert.equal(values.has('analoguecam-accent-color'), false, 'Do not undo a later reset');
values.clear();
values.set('analoguecam-accent-color', '#ffffff');
values.set('analoguecam-favorite-cameras', '["existing"]');
applyBundledSettings(storage);
assert.equal(values.get('analoguecam-accent-color'), '#ffffff', 'Never overwrite existing settings');
assert.equal(values.get('analoguecam-favorite-cameras'), '["existing"]', 'Never erase user favorites');
const app = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
assert.ok(app.startsWith("import './bundledSettings.js';"), 'Apply defaults before app state initialization');
console.log('Bundled defaults: first-run application, existing preferences, resets and privacy exclusions passed.');
