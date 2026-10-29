import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {FUNSAVER_RECIPE,FUNSAVER_FLASH_RECIPE} from '../web/kodakFunsaver.js';

const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const catalog = JSON.parse(fs.readFileSync(new URL('../web/nomo-cameras/cameras.json', import.meta.url)));
// Removed from the picker; retain legacy recipe decoding for existing photo metadata.
assert.equal(catalog.some(c => ['kono-ektar-100', 'kono-lith-print'].includes(c.filename)), false);
const camera = {id:1000, filename:'kono-ektar-100', recipe:'ektar100', custom:true, filters:[], defaults:{nomoGrain:2}};
assert.equal(camera.recipe, 'ektar100');
assert.deepEqual(camera.filters, []);
const context = vm.createContext({
  FUNSAVER_RECIPE,FUNSAVER_FLASH_RECIPE,
  LUT_HEIGHT: 32, LUT_WIDTH: 1024, LUT_PIXEL_BYTES: 32 * 1024 * 3,
  state: { filterMap: new Map([[camera.filename, camera]]),
    filterEffectDefaults: new Map([[camera.filename, camera.defaults]]) },
  DEFAULT_NOMO_GRAIN_VALUE: 10, RAINBOW_CAMERA_ID: 26,
  getEffectById: () => ({ defaultValue: 0 }),
  applyStoredCameraEffectOverrides: () => {},
  cloneEffectDefaults: () => Object.fromEntries(Object.keys(camera.defaults).map(k => [k, { value: 0, enabled: false }])),
  areNativeFinalStackEffectsSupported: () => true,
  isNativeFinalStackCameraSupported: () => true,
});
function load(start, end) {
  const offset = source.indexOf(start);
  assert.ok(offset >= 0);
  vm.runInContext(source.slice(offset, source.indexOf(end, offset)), context);
}
load('function clamp01(', 'fileInput.addEventListener');
load('function getFilterDefaultEffects(', 'async function applyGalleryPresetToSelectedItem(');
load('function isNativeFinalStackSaveEligible(', 'function areNativeFinalStackEffectsSupported(');
assert.equal(context.isNativeFinalStackSaveEligible(camera.filename, {}, false), true);
assert.equal(context.getFilterDefaultEffects(camera.filename).nomoGrain.value, 2);
assert.equal(context.getFilterDefaultEffects('camera-0').nomoGrain.value, 10);
const lith={filename:'kono-lith-print',recipe:'lithprint',custom:true,isBnw:true,defaults:{nomoGrain:6}};
context.state.filterMap.set(lith.filename,lith);
context.state.filterEffectDefaults.set(lith.filename,lith.defaults);
assert.equal(lith.isBnw,true);
assert.equal(context.isNativeFinalStackSaveEligible(lith.filename,{},false),true);
assert.equal(context.getFilterDefaultEffects(lith.filename).nomoGrain.value,6);
const mono=context.applyRecipe([.8,.4,.1],lith.recipe);
assert.equal(mono[0],mono[1]); assert.equal(mono[1],mono[2]);
let previous = -1;
for (let i = 0; i <= 255; i++) {
  const [r, g, b] = context.applyRecipe([i/255, i/255, i/255], camera.recipe);
  assert.equal(r, g); assert.equal(g, b);
  assert.ok(r >= previous); previous = r;
}
const lut = context.generateCustomLut(camera.recipe);
assert.equal(lut.length, 32 * 1024 * 3);
for (const [r,g,b] of [[31,0,0], [0,31,0], [0,0,31], [11,17,29]]) {
  const index = (g * 1024 + b * 32 + r) * 3;
  assert.deepEqual(Array.from(lut.slice(index,index+3)), Array.from(context.applyRecipe([r/31,g/31,b/31], camera.recipe)));
}
console.log('Removed-camera catalog checks and legacy recipe compatibility passed.');
