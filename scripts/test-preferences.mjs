import assert from 'node:assert/strict';
import fs from 'node:fs';
import * as preferences from '../web/preferences.js';

const contract = JSON.parse(fs.readFileSync(new URL('./fixtures/refactor-contract.json', import.meta.url), 'utf8'));
const values = new Map();
const storage = {
  get length() { return values.size; },
  key: index => [...values.keys()][index],
  getItem: key => values.get(key) ?? null,
  setItem: (key, value) => values.set(key, String(value)),
};
globalThis.window = {localStorage: storage};
globalThis.localStorage = storage;
const normalized = value => value instanceof Set ? [...value] : value;
for (const [name, expected] of Object.entries(contract.preferences)) {
  assert.deepEqual(normalized(preferences[name]()), expected, `${name}: original default`);
}

preferences.writeStoredTheme('light');
assert.equal(preferences.readStoredTheme(), 'light');
preferences.writeStoredTheme('invalid');
assert.equal(preferences.readStoredTheme(), 'dark');
preferences.writeStoredAccentColor(' #ABCDEF ');
assert.equal(preferences.readStoredAccentColor(), '#abcdef');
preferences.writeStoredAccentColor('invalid');
assert.equal(preferences.readStoredAccentColor(), contract.preferences.readStoredAccentColor);
preferences.writeStoredSelectedCamera('camera-4');
preferences.writeStoredSelectedCamera(preferences.RANDOM_CAMERA_FILENAME);
assert.equal(preferences.readStoredSelectedCamera(), 'camera-4');
for (const [write, read] of [['writeStoredHalfSizeSave', 'readStoredHalfSizeSave'], ['writeStoredMinimalMode', 'readStoredMinimalMode'], ['writeStoredLevelGuide', 'readStoredLevelGuide'], ['writeStoredGifBoomerang', 'readStoredGifBoomerang']]) {
  preferences[write](true);
  assert.equal(preferences[read](), true);
  preferences[write](false);
  assert.equal(preferences[read](), false);
}
preferences.writeStoredGalleryDisplayLimit('invalid');
assert.equal(preferences.readStoredGalleryDisplayLimit(), 'default');
preferences.writeStoredGifDuration('invalid');
assert.equal(preferences.readStoredGifDuration(), '2');
preferences.writeStoredFocusDistance('invalid');
assert.equal(preferences.readStoredFocusDistance(), 'closest');
values.set(preferences.SHUTTER_LONG_PRESS_ACTION_STORAGE_KEY, 'video');
assert.equal(preferences.readStoredShutterLongPressAction(), 'focus');
values.set(preferences.FAVORITE_CAMERAS_STORAGE_KEY, JSON.stringify(['camera-1', 'camera-2', 4]));
values.set('kono-camera-rating:camera-1', '0');
values.set('kono-camera-rating:camera-3', '2');
assert.deepEqual([...preferences.readStoredFavoriteCameras()].sort(), ['camera-2', 'camera-3']);
const originalHas = preferences.THEME_VALUES.has;
preferences.THEME_VALUES.has = () => {throw new Error('Invalid validator');};
assert.equal(preferences.readStoredTheme(), 'dark', 'Validation failure retains the original fallback');
preferences.THEME_VALUES.has = originalHas;
const actionHas = preferences.SHUTTER_LONG_PRESS_ACTION_VALUES.has;
preferences.SHUTTER_LONG_PRESS_ACTION_VALUES.has = () => {throw new Error('Invalid validator');};
assert.doesNotThrow(() => preferences.writeStoredShutterLongPressAction('focus'));
preferences.SHUTTER_LONG_PRESS_ACTION_VALUES.has = actionHas;

const blocked = {getItem() {throw new Error('Storage denied');}, setItem() {throw new Error('Storage denied');}};
globalThis.window.localStorage = blocked;
globalThis.localStorage = blocked;
for (const [name, expected] of Object.entries(contract.preferences)) assert.deepEqual(normalized(preferences[name]()), expected, `${name}: storage denial`);
for (const [name, fn] of Object.entries(preferences)) if (name.startsWith('writeStored')) assert.doesNotThrow(() => fn('invalid'));
delete globalThis.window;
delete globalThis.localStorage;
console.log('Preferences passed: unchanged defaults, validation, rating migration, persistence and denied storage.');
