import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {readStoredFocusSoftness,writeStoredFocusSoftness} from '../web/preferences.js';
import {SETTINGS_KEYS} from '../web/settingsSync.js';

const values=new Map();
globalThis.window={localStorage:{getItem:key=>values.get(key)??null,setItem:(key,value)=>values.set(key,value)}};
assert.equal(readStoredFocusSoftness(),false);
writeStoredFocusSoftness(true);assert.equal(readStoredFocusSoftness(),true);
writeStoredFocusSoftness(false);assert.equal(readStoredFocusSoftness(),false);
assert.ok(SETTINGS_KEYS.includes('kono-focus-softness'));

const root=new URL('../',import.meta.url);
const read=path=>fs.readFileSync(new URL(path,root),'utf8');
const app=read('web/app.js');
const context=vm.createContext({state:{focusSoftnessEnabled:true,singleUseLabEnabled:false,cameraCropModeIndex:0},selectedStackFilter:f=>f});
const zoomStart=app.indexOf('function getCameraFocusSoftnessPercent(');
vm.runInContext(app.slice(zoomStart,app.indexOf('function updateCameraCropButton(',zoomStart)),context);
const start=app.indexOf('function makeNativeStackFilterPayload(');
vm.runInContext(app.slice(start,app.indexOf('async function miniluxGrSecondRecipe',start)),context);
const camera={id:1002,name:'FUNSAVER Daylight',filename:'kono-kodak-funsaver'};
assert.equal(context.makeNativeStackFilterPayload(camera).focusSoftness,true);
for (const [index,percent] of [.03,.05,.07,.07].entries()) {
  context.state.cameraCropModeIndex=index;
  assert.equal(context.getCameraFocusSoftnessPercent(),percent);
  assert.equal(context.makeNativeStackFilterPayload(camera).focusSoftnessPercent,percent);
}
assert.equal(context.makeNativeStackFilterPayload(camera,false,true,.03).focusSoftnessPercent,.03,'Queued amount survives switching to level 3');
assert.equal(context.makeNativeStackFilterPayload(camera,false,false).focusSoftness,false,'Queued setting beats current setting');
assert.equal(context.makeNativeStackFilterPayload(camera,false,false).focusSoftnessPercent,undefined);
const processor=read('android/app/src/main/java/com/konocam/app/KonoImageProcessor.java');
const process=processor.slice(processor.indexOf('private BitmapResult processBitmap('));
assert.ok(process.indexOf('applyFocusSoftness(working, softnessPercent)')<process.indexOf('prepareOverlays(working'));
assert.ok(process.indexOf('applyFocusSoftness(working, softnessPercent)')<process.indexOf('gpuProcessor.process(working'));
assert.match(process,/catch \(RuntimeException gpuError\) \{ KonoFocusSoftness.applyCpu\(working, softnessPercent\); \}/);
assert.match(process,/optDouble\("focusSoftnessPercent", \.06\)/,'Old queued captures keep 0.06%');
assert.match(app,/focusSoftnessEnabled: state.focusSoftnessEnabled,[\s\S]*?enqueuedAt|enqueuedAt:[\s\S]*?focusSoftnessEnabled: state.focusSoftnessEnabled/);
assert.match(app,/focusSoftnessEnabled \? \{focusSoftness:true,focusSoftnessPercent\} : \{\}/,'Off retains existing sample cache identity; on includes the amount');
assert.match(read('web/index.html'),/id="focusSoftnessToggle"/);
assert.match(read('web/settingsPage.js'),/28 mm 0\.03%, 35 mm 0\.05%, 50\/70 mm 0\.07%/);
assert.match(read('android/app/src/main/java/com/konocam/app/KonoCloudSyncManager.java'),/"kono-focus-softness"/,'Native cloud settings allowlist must match JS');
console.log('Focus softness: all 3 zoom amounts, queued snapshots, persisted toggle, settings sync, sample identity, legacy 0.06% and pre-grain/pre-artwork ordering passed.');
