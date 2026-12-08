import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {CAMERA_ZOOM_MODES,captureQualityForZoom,createQuickCameraSettings} from '../web/quickCameraSettings.js';
import {cameraGesture} from '../web/cameraNavigation.js';
import * as preferences from '../web/preferences.js';
import {isSettingsKey} from '../web/settingsSync.js';

const values=new Map();
globalThis.window={innerWidth:349,innerHeight:597,addEventListener(){},localStorage:{getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v)}};
assert.equal(preferences.readStoredExposurePriority(),'normal');
values.set('kono-highlight-priority','1');assert.equal(preferences.readStoredExposurePriority(),'highlight');
preferences.writeStoredExposurePriority('shadow');assert.equal(preferences.readStoredExposurePriority(),'shadow');
assert.equal(preferences.readStoredHighlightPriority(),false);
for(const [read,write,key] of [
  ['readStoredZoom70','writeStoredZoom70','kono-zoom-70'],
  ['readStoredDefocusEachShot','writeStoredDefocusEachShot','kono-defocus-each-shot'],
  ['readStoredDarkGrain','writeStoredDarkGrain','kono-dark-grain'],
  ['readStoredHighQualityZoom','writeStoredHighQualityZoom','kono-high-quality-zoom'],
]) {
  assert.equal(preferences[read](),false);preferences[write](true);assert.equal(preferences[read](),true);
  preferences[write](false);assert.equal(preferences[read](),false);assert.ok(isSettingsKey(key));
}
for (const value of ['shadow-plus','highlight-plus','shadow-max','highlight-max']) {
  preferences.writeStoredExposurePriority(value);
  assert.equal(preferences.readStoredExposurePriority(), value);
}
assert.equal(preferences.readStoredSilent(),false);
preferences.writeStoredSilent(true);
assert.equal(preferences.readStoredSilent(),true);
preferences.writeStoredSilent(false);
assert.equal(preferences.readStoredSilent(),false);
assert.equal(preferences.readStoredStillAspect(),0);
preferences.writeStoredStillAspect(4);
assert.equal(preferences.readStoredStillAspect(),4);
preferences.writeStoredStillAspect(99);
assert.equal(preferences.readStoredStillAspect(),0);
assert.deepEqual(CAMERA_ZOOM_MODES.map(m=>m.label),['28','35','50','70']);
assert.equal(CAMERA_ZOOM_MODES[3].factor,2.5);assert.equal(CAMERA_ZOOM_MODES[3].softness,.07);
for(let index=0;index<4;index++) {
  assert.equal(captureQualityForZoom(false,index,false),false);
  assert.equal(captureQualityForZoom(false,index,true),index>=2);
  assert.equal(captureQualityForZoom(true,index,false),true);
}
assert.equal(cameraGesture(-100,0,90),'quick-settings','Unused upright left swipe');

class Node {
  children=[];dataset={};style={};attributes={};listeners=new Map();open=false;
  append(...nodes){this.children.push(...nodes);}
  setAttribute(key,value){this.attributes[key]=value;}
  addEventListener(type,fn){const list=this.listeners.get(type)||[];list.push(fn);this.listeners.set(type,list);}
  set innerHTML(value){this.html=value;this.span={textContent:value.match(/<span>(.*?)<\/span>/)?.[1]||''};this.content={style:{}};this.state={textContent:''};}
  querySelector(selector){return selector==='div'?this.content:selector==='strong'?this.state:this.span;}
  showModal(){this.open=true;}
  close(){this.open=false;this.fire('close',{});}
  fire(type,event){return Promise.all((this.listeners.get(type)||[]).map(fn=>fn(event)));}
}
const nodes=[];let visible=false,changes=[];
globalThis.document={body:new Node(),hidden:false,createElement(){const node=new Node();nodes.push(node);return node;},addEventListener(){}};
const settings={flash:false,zoom70:false,defocus:false,grain:false};
const panel=createQuickCameraSettings({read:()=>settings,onChange:id=>{changes.push(id);if(id==='flash')settings.flash=!settings.flash;},onVisibility:value=>visible=value});
panel.open();assert.equal(visible,true);assert.equal(panel.isOpen(),true);
const tiles=nodes.filter(n=>n.dataset.setting);
assert.equal(tiles.length,5);assert.equal(tiles.find(n=>n.dataset.setting==='video').attributes['aria-disabled'],undefined);
await tiles.find(n=>n.dataset.setting==='video').fire('click',{});assert.deepEqual(changes,['video']);
assert.ok(!tiles.some(n=>n.dataset.setting==='exposure'),'Exposure is slide-only');
const layout=nodes.find(n=>n.className==='quick-camera-settings__panel');
const grid=nodes.find(n=>n.className==='quick-camera-settings__grid');
const initialLayout=JSON.stringify([layout.style,grid.style]);
for(const angle of [90,180,270,0]) {
  panel.setOrientation(angle);
  assert.equal(JSON.stringify([layout.style,grid.style]),initialLayout,'Rotation cannot move or resize the grid');
  assert.ok(tiles.every(n=>n.content.style.transform===`rotate(${angle}deg)`));
}
const flash=tiles.find(n=>n.dataset.setting==='flash');
await flash.fire('click',{});assert.equal(flash.attributes['aria-pressed'],'true');
assert.equal(flash.state.textContent,'ON');
settings.flash=false;panel.refresh();assert.equal(flash.attributes['aria-pressed'],'false','External flash changes update the tile');
assert.equal(flash.state.textContent,'OFF');
panel.close();assert.equal(visible,false);

const read=path=>fs.readFileSync(new URL('../'+path,import.meta.url),'utf8');
const app=read('web/app.js'),bridge=read('android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java');
assert.match(app,/route==='quick-settings'\)quickCameraSettings.open\(\)/);
assert.match(app,/setViewfinderExpanded\(visible \|\| state.videoMode \|\| state.viewfinderExpandedPreferred,\{remember:false\}\)/);
assert.match(app,/% \(state.zoom70Enabled\?4:3\)/);
assert.match(app,/Math.min\(4, index \+ 1\)/);
// The fixed-focus selfie lens is never asked to defocus (software softness instead).
assert.match(app,/defocus:false,focusDistance:state.focusDistance/);
assert.match(app,/setStandingFocus\?\.\(\{mode:standingFocusMode\(\)\}\)/,"Snap and out-of-focus are standing locks (no per-shot focus delay)");
assert.match(app,/if\(id==='flash'\)return toggleCameraFlash\(\)/,'Share the existing native flash control');
let refreshes=0,nativeFlash=[];
const flashState={cameraFlashEnabled:false,nativeCameraActive:true,cameraTorchSupported:true};
const flashBridge={setFlashEnabled:async args=>{nativeFlash.push(args.enabled);}};
const flashContext=vm.createContext({state:flashState,getNativeBridge:()=>flashBridge,updateCameraFlashState:()=>refreshes++,setStatus:()=>{}});
const start=app.indexOf('async function toggleCameraFlash()');
vm.runInContext(app.slice(start,app.indexOf('\nfunction delay(',start)),flashContext);
await flashContext.toggleCameraFlash();assert.equal(flashState.cameraFlashEnabled,true);assert.deepEqual(nativeFlash,[true]);
flashBridge.setFlashEnabled=async()=>{throw new Error('Camera disconnected');};
await assert.rejects(flashContext.toggleCameraFlash(),/Camera disconnected/);
assert.equal(flashState.cameraFlashEnabled,true,'Native failure restores previous flash state');
assert.equal(refreshes,2,'Body and panel indicators refresh on success and failure');
assert.match(read('web/index.html'),/id="highQualityZoomToggle"/);
assert.doesNotMatch(read('web/quickCameraSettings.js'),/highQualityZoom/,'Quality belongs only in regular settings');
for(const key of ['kono-exposure-priority','kono-zoom-70','kono-defocus-each-shot','kono-dark-grain','kono-high-quality-zoom']) {
  assert.match(read('android/app/src/main/java/com/konocam/app/KonoCloudSyncManager.java'),new RegExp('"'+key+'"'));
}
assert.equal((bridge.match(/call.getBoolean\("defocus",false\)/g)||[]).length,2,'Native normal and raw acquisition paths both defocus');
const controller=read('android/app/src/main/java/com/konocam/app/KonoCameraController.java');
const capture=controller.slice(controller.indexOf('private void captureOnMain'));
assert.ok(capture.indexOf('bindStillUseCases()')<capture.indexOf('setFocusLock(distance'));
// A fixed-focus lens no longer fails the shot: it takes the photo without defocusing.
assert.match(controller,/Fixed-focus lens[\s\S]*?takePictureOnMain\(output,captureStartedFeedback,callback,startedAt\);/);
assert.doesNotMatch(controller,/ImageCapture\.FLASH_MODE_(ON|AUTO)/,'No metered flash fallback');
assert.match(capture,/enableTorch\(true\)[\s\S]*if \(!lit\.isDone\(\)\) throw[\s\S]*lit\.get\(\);\s*submitStill\(/,'Flash waits only for the lamp and never submits an unlit fallback');
const processor=read('android/app/src/main/java/com/konocam/app/KonoImageProcessor.java');
assert.ok(processor.indexOf('KonoDarkGrain.meanLuma(working)')<processor.indexOf('PreparedOverlays prepared = prepareOverlays(working, filter, effects, overlaySelections, rainbowColor)'));
assert.match(processor,/KonoDarkGrain.grain\(effectValue\(renderingEffects,"nomoGrain"\),sceneMean\)/);
console.log('Quick settings: modal controls, no-op video, all swipe routes, preferences/migration, zoom/quality policies, defocus ordering and dark-grain recipe integration passed.');
delete globalThis.document;delete globalThis.window;
