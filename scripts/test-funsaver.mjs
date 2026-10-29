import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import crypto from 'node:crypto';
import {KODAK_FUNSAVER_PROFILES,FUNSAVER_RECIPE,FUNSAVER_FLASH_RECIPE} from '../web/kodakFunsaver.js';
import {EFFECT_CATALOG} from '../web/effectCatalog.js';

const app = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const state = {filterMap:new Map(KODAK_FUNSAVER_PROFILES.map(c=>[c.filename,c])),filterEffectDefaults:new Map()};
const context = vm.createContext({
  state,KODAK_FUNSAVER_PROFILES,FUNSAVER_RECIPE,FUNSAVER_FLASH_RECIPE,structuredClone,
  LUT_HEIGHT:32,LUT_WIDTH:1024,LUT_PIXEL_BYTES:98304,DEFAULT_NOMO_GRAIN_VALUE:10,RAINBOW_CAMERA_ID:26,
  DOUBLE_EXPOSURE_CAMERA:'minilux-gr',fetchJson:async()=>[],isBnwCamera:()=>false,
  CAMERA_CATALOG_PATH:'catalog',CAMERA_DEFAULT_EFFECT_IDS:new Set(['nomoGrain','dust','vignette','lightLeak','disposableSoftness']),
  CAMERA_EFFECT_DEFAULT_OVERRIDES:{},getEffectById:id=>EFFECT_CATALOG.find(e=>e.id===id),
  isEffectIgnoredByApkFilter:()=>false,normalizeCameraEffectDefault:(_id,v)=>v,
  cloneEffectDefaults:()=>Object.fromEntries(EFFECT_CATALOG.map(e=>[e.id,{enabled:e.defaultEnabled,value:e.defaultValue}])),
  applyStoredCameraEffectOverrides:()=>{},areNativeFinalStackEffectsSupported:()=>true,
  isNativeFinalStackCameraSupported:()=>true,getNativePlatform:()=> 'android',
});
function load(start,end) {
  const offset=app.indexOf(start);assert.ok(offset>=0);
  vm.runInContext(app.slice(offset,app.indexOf(end,offset)),context);
}
load('function clamp01(', 'fileInput.addEventListener');
load('async function loadFilterCatalog(', 'function isBnwCamera(');
load('function loadFilterEffectDefaults(', 'function isEffectIgnoredByApkFilter(');
load('function getFilterDefaultEffects(', 'async function applyGalleryPresetToSelectedItem(');
load('function isNativeFinalStackSaveEligible(', 'function areNativeFinalStackEffectsSupported(');
const catalog=await context.loadFilterCatalog();
assert.equal(catalog.length,3);
assert.equal(new Set(catalog.map(c=>c.id)).size,3);
assert.equal(new Set(catalog.map(c=>c.filename)).size,3);
state.filterEffectDefaults=context.loadFilterEffectDefaults(catalog);
const hashes=[];
for (const camera of catalog) {
  assert.ok(context.isNativeFinalStackSaveEligible(camera.filename,{},false));
  const defaults=context.getFilterDefaultEffects(camera.filename);
  for (const [id,value] of Object.entries(camera.defaults)) {
    const effect=EFFECT_CATALOG.find(e=>e.id===id);assert.ok(effect);
    assert.ok(value>=effect.min && value<=effect.max);
    assert.equal(defaults[id].value,value);
  }
  const lut=context.generateCustomLut(camera.recipe);
  assert.equal(lut.length,98304);
  hashes.push(crypto.createHash('sha256').update(lut).digest('hex'));
  let previous=-1;
  for(let i=0;i<=255;i++) {
    const rgb=context.applyRecipe([i/255,i/255,i/255],camera.recipe);
    assert.ok(rgb.every(v=>Number.isInteger(v)&&v>=0&&v<=255));
    const luma=rgb.reduce((a,b)=>a+b,0);assert.ok(luma>=previous);previous=luma;
    if(camera.recipe!=='funsaver800')assert.ok(Math.max(...rgb)-Math.min(...rgb)<14,'Restrained neutral cast');
  }
  assert.deepEqual(Object.keys(camera.overlayAssets),[]);
  assert.equal(defaults.dust.value,0);assert.equal(defaults.lightLeak.value,0);
}
assert.equal(new Set(hashes).size,3,'Each variant must have a distinct LUT');
assert.equal(catalog[0].recipe,'funsaver800','Classic retains existing recipe');
console.log('FunSaver: 3 distinct LUTs, catalog/default integration, native-route eligibility, bounded effects and monotonic neutral ramps passed.');
