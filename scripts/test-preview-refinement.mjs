import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {batteryDisplay} from '../web/cameraShellAssets.js';
for(const [level,index] of [[11,0],[20,0],[21,1],[40,1],[41,2],[60,2],[61,3],[80,3],[81,4],[99,4]])assert.equal(batteryDisplay(level,true).chargingIndex,index);
assert.equal(batteryDisplay(100,true).chargingIndex,undefined);
assert.equal(batteryDisplay(10,true).chargingIndex,undefined);
assert.equal(batteryDisplay(10,true).blink,true);
assert.equal(batteryDisplay(40,false).chargingIndex,undefined);
const app=fs.readFileSync(new URL('../web/app.js',import.meta.url),'utf8');
const css=fs.readFileSync(new URL('../web/styles.css',import.meta.url),'utf8');
const bridge=fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java',import.meta.url),'utf8');
const sessions=fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoStylePreviewSessions.java',import.meta.url),'utf8');
assert.match(css,/#galleryGrid \.mobile-gallery__item button \{touch-action:pan-y/);
assert.match(css,/orientation:landscape[\s\S]*touch-action:pan-x/);
assert.doesNotMatch(app,/button.style.touchAction = isGalleryLandscapeLayout/);
assert.match(bridge,/BATTERY_STATUS_CHARGING/);
assert.match(bridge,/previewFrameGeometry/);
assert.match(app,/if\(event\?\.fromBackground===false\)return/);
assert.match(app,/const entryAngle = state.galleryEntryCameraAngle \?\? cameraPageAngle;/);
assert.match(sessions,/30L \* 60 \* 1000/);
assert.doesNotMatch(sessions,/KonoCloudSyncManager|MediaStore|WorkManager/);
const source=fs.readFileSync(new URL('../web/stylePreviewBrowser.js',import.meta.url),'utf8');
assert.match(app,/&& !styleBrowserOrientationActive/);
assert.match(app,/await syncGalleryOrientation\(\)/);
assert.match(app,/else \{restoreStyleBrowserOrientation\(\);sdCardBrowser\?\.resume\(\);\}/);
const timers=[];let handlers={},callbacks,opened=false,cleanups=0,picks=0;
let now=1000;
const context={
  createCameraBrowser:options=>{callbacks=options;return {open(){opened=true;options.onVisibility(true);},close(){opened=false;options.onVisibility(false);options.onClose();},isOpen:()=>opened,setOrientation(){},refresh(){},setNotice(){},getOrderedCameraIds:()=>[],getVisibleCameraIds:()=>[],updateSample(){}};},
  cameraRenderOrder:(cameras)=>[...cameras],
  hashSample:async()=> 'a'.repeat(64),
  document:{hidden:false,addEventListener:(key,fn)=>handlers[key]=fn},
  Date:{now:()=>now},setTimeout:(fn,delay)=>(timers.push({fn,delay}),timers.length),clearTimeout(){},console,
};
vm.createContext(context);
vm.runInContext(source.replace(/^import .*\n/gm,'').replace('export function','function'),context);
const native={cleanupStylePreviewSessions:async()=>{cleanups++;},setStylePreviewActivity:async()=>{},createStylePreviewSession:async()=>({sessionId:'session',expiresAt:now+1800000,originalAvailable:true})};
const viewer=context.createStylePreviewBrowser({getCameras:()=>[],getRating:()=>0,bridge:()=>native,toUrl:x=>x,recipe:async()=>({}),source:async()=>({}),onPick:()=>{picks++;},onVisibility(){},onClose(){}});
await viewer.open({id:'photo'});assert.equal(opened,true);assert.equal(callbacks.previewOnly,true);
assert.ok(timers.some(t=>t.delay===1800000));
await callbacks.onSelect({filename:'camera-4'});assert.equal(picks,1);
now+=1800001;await viewer.cleanup();assert.equal(opened,false);assert.ok(cleanups>=2);
await callbacks.onSelect({filename:'camera-4'});assert.equal(picks,1,'Expired session cannot select');
let settle, cancelled=0;
const orientationViewer=context.createStylePreviewBrowser({getCameras:()=>[],bridge:()=>native,source:async()=>({}),onVisibility(){},onClose(){},beforeOpen:()=>new Promise(resolve=>{settle=resolve;}),cancelOpen:()=>cancelled++});
now=1000;
const pending=orientationViewer.open({id:'other'});
while(!settle)await Promise.resolve();
assert.equal(opened,false,'Must not reveal styles before orientation settles');
settle();await pending;
assert.equal(opened,true,'Reveal styles after orientation settles');
orientationViewer.close();
settle=null;
const interrupted=orientationViewer.open({id:'other'});
while(!settle)await Promise.resolve();
orientationViewer.close();settle();await interrupted;
assert.equal(opened,false,'Cancelled opening must not reveal styles');
assert.equal(cancelled,1,'Cancelled opening restores gallery orientation');
console.log('Preview refinement tests passed: charging bands, reactive scroll axes, isolated expiry and readonly mode, transition guards.');
