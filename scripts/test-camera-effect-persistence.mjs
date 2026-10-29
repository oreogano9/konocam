import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import { EFFECT_CATALOG } from '../web/effectCatalog.js';
import { isSettingsKey } from '../web/settingsSync.js';

const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const values = new Map();
const context = vm.createContext({
  localStorage: { getItem: key => values.get(key) ?? null, setItem: (key, value) => values.set(key, value) },
  lookSelect: { value: 'camera-a' },
  cameraSamples: null,
  state: { effects: { nomoGrain: { enabled: true, value: 7 } } },
  cloneEffectsState: value => structuredClone(value),
  getEffectById: id => EFFECT_CATALOG.find(effect => effect.id === id), console,
});
const start = source.indexOf('function readCameraEffectOverrides()');
const end = source.indexOf('\nfunction downloadImage()', start);
vm.runInContext(source.slice(start, end), context);
context.persistCameraEffectOverrides();
const effects = { nomoGrain: { enabled: false, value: 0 } };
context.applyStoredCameraEffectOverrides('camera-a', effects);
assert.equal(effects.nomoGrain.value, 7);
const other = { nomoGrain: { enabled: false, value: 0 } };
context.applyStoredCameraEffectOverrides('camera-b', other);
assert.equal(other.nomoGrain.value, 0);
values.set('kono-camera-effects:camera-a', JSON.stringify({ nomoGrain: { enabled: true, value: 999 } }));
context.applyStoredCameraEffectOverrides('camera-a', effects);
assert.equal(effects.nomoGrain.value, 7);
values.set('kono-camera-effects:camera-a', 'invalid-json');
context.applyStoredCameraEffectOverrides('camera-a', effects);
assert.equal(effects.nomoGrain.value, 7);
values.delete('kono-camera-effects:camera-a');
values.set('kono-camera-effect-overrides', JSON.stringify({'camera-a':{nomoGrain:{enabled:true,value:4}}}));
context.applyStoredCameraEffectOverrides('camera-a', effects);
assert.equal(effects.nomoGrain.value,4,'Legacy values remain readable');
values.set('kono-camera-effects:camera-a','{}');
effects.nomoGrain.value=0;
context.applyStoredCameraEffectOverrides('camera-a', effects);
assert.equal(effects.nomoGrain.value,0,'Reset marker blocks legacy values from reappearing');
assert.ok(isSettingsKey('kono-camera-effects:camera-a'));
assert.ok(!isSettingsKey('kono-camera-effects:../../secrets'));
console.log('Camera effect persistence tests passed: restore, per-camera isolation, bounds, malformed storage, sync coverage.');
