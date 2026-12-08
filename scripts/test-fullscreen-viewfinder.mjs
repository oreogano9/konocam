import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {CAMERA_ZOOM_MODES, EXPOSURE_PRIORITIES, exposureDetent, exposureScalePosition, STILL_ASPECTS, fitStillViewfinder} from '../web/quickCameraSettings.js';
import {cameraRelativeDelta} from '../web/cameraNavigation.js';
import {compactApertureSize} from '../web/adaptiveShell.js';

const read = path => fs.readFileSync(new URL('../' + path, import.meta.url), 'utf8');
const app = read('web/app.js');
const css = read('web/styles.css');
const take = (start, end) => app.slice(app.indexOf('function ' + start + '('), app.indexOf('\nfunction ' + end + '('));
const state = {videoMode: false, filterMap: new Map(), stillAspectIndex:0};
const lookSelect = {value: 'camera-48'};
let platform = 'android', maxSide = 4032;
const context = vm.createContext({
  state, lookSelect, getNativePlatform: () => platform, getCameraSaveMaxSide: () => maxSide,
  STILL_ASPECTS, isComplexNomoLayoutCamera: () => false,
  getCameraStackSizingImage: id => id === 'framed' ? {naturalWidth: 800, naturalHeight: 1000} : null,
  MOBILE_CAPTURE_WIDTH: 2688, MOBILE_CAPTURE_HEIGHT: 4032, MOBILE_SAVE_MAX_SIDE: 4032,
});
vm.runInContext([
  take('getLiveViewAspect', 'scheduleNativePreviewRectUpdate'),
  take('getStillAspectChoice', 'isLandscapeCaptureOrientation'),
  take('getFilterOutputSize', 'getCameraStackSizingImage'),
].join('\n'), context);
const {getLiveViewAspect, getScaledCaptureOutputSize, getStillCaptureWidth, getFilterOutputSize} = context;
assert.equal(getLiveViewAspect(), .75, 'Regular Android stills preview the entire 4:3 sensor');
for (let i=0;i<STILL_ASPECTS.length;i++) {
  state.stillAspectIndex=i;
  assert.ok(Math.abs(getLiveViewAspect() - 1/STILL_ASPECTS[i][1]) < .001);
  assert.ok(Math.abs(context.getStillPhotoSize(lookSelect.value,8192).width / 8192 - 1/STILL_ASPECTS[i][1]) < .001);
}
state.stillAspectIndex=0;
assert.equal(JSON.stringify(getScaledCaptureOutputSize(8192)), '{"width":6144,"height":8192}');
assert.equal(JSON.stringify(getFilterOutputSize(lookSelect.value, getStillCaptureWidth(), 4032, 4032)), '{"width":3024,"height":4032}');
maxSide = 8192;
assert.equal(getLiveViewAspect(), .75, 'Full resolution changes dimensions without changing framing');
for (const [id, aspect] of [['camera-46', 1], ['camera-25', 1/2.39]]) {
  lookSelect.value = id;
  assert.ok(Math.abs(getLiveViewAspect() - aspect) < .001, id + ' retains its preset aspect');
}
lookSelect.value = 'framed';
state.stillAspectIndex = 2;
assert.equal(getLiveViewAspect(), 1/2.39, 'Ordinary frame artwork does not lock the viewfinder');
state.stillAspectIndex = 0;
state.videoMode = true;
assert.equal(getLiveViewAspect(), 9 / 16);
state.videoMode = false;
lookSelect.value = 'camera-48';
platform = 'ios';
maxSide = 4032;
assert.equal(getLiveViewAspect(), 2 / 3, 'iOS keeps its previous capture crop');
assert.match(css, /edge-viewfinder[^\n]+\.camera-preview-slot \{\s*inset: 0 !important;[\s\S]*?margin: auto !important;/);
assert.match(css, /--finder-gutter: calc\(\(100dvh - var\(--finder-frame-height\)\) \/ 2\)/);
assert.match(css, /--finder-gutter: calc\(\(100vw - var\(--finder-frame-width\)\) \/ 2\)/);
const html = read('web/index.html');
const buttons = html.match(/class="expanded-camera-controls"[^>]*>([\s\S]*?)<\/div>/)[1];
const readout = html.match(/class="viewfinder-left-controls"[^>]*>([\s\S]*?)<\/div>/)[1];
assert.equal([...buttons.matchAll(/<button /g)].length, 4);
assert.match(buttons, /id="viewfinderAspectButton"[^>]*><span>4:3<\/span>/);
assert.match(readout, /id="expandedZoomLabel"/);
assert.match(readout, /id="expandedZoomLabel"[\s\S]*id="viewfinderSilentButton"/);
assert.doesNotMatch(html, /id="(?:expandedPriorityButton|exposurePrioritySelect)"/);
assert.deepEqual([...html.match(/id="viewfinderExposureScale"[^>]*>([\s\S]*?)<\/div>/)[1].matchAll(/<span>(.*?)<\/span>/g)].map(m=>m[1]), ['+3','+2','+1','0','-1','-2','-3','-4','-5','-6','-7']);
assert.match(css, /#viewfinderAspectButton span \{[\s\S]*?transform: rotate/);
assert.match(css, /\.expanded-camera-controls \{\s*display: grid;[\s\S]*?inset: auto 0 0;/);
assert.match(css, /\.viewfinder-left-controls \{\s*display: grid;[\s\S]*?inset: 0 0 auto;/);
assert.doesNotMatch(css, /data-viewfinder-turn=[^{}]*(?:expanded-camera-controls|viewfinder-left-controls)/, 'No physical rotation can reposition the rails');
const compactFrame = compactApertureSize(480,854,'camera-48',.75);
for (const [,ratio] of STILL_ASPECTS) {
  const size = compactApertureSize(480,854,'camera-48',1/ratio);
  assert.ok(size.width <= compactFrame.width + 1e-9);
  assert.ok(size.height <= compactFrame.height + 1e-9);
  assert.ok(Math.abs(size.height / size.width - ratio) < 1e-9);
  const portrait = fitStillViewfinder(480,854,1/ratio);
  const landscape = fitStillViewfinder(854,480,1/ratio);
  assert.ok(portrait.width <= 480 + 1e-9 && portrait.height <= 640 + 1e-9);
  assert.deepEqual(landscape, {left:portrait.top,top:portrait.left,width:portrait.height,height:portrait.width});
  assert.equal(fitStillViewfinder(480,854,1/ratio,size).width,size.width);
}
assert.match(css, /edge-viewfinder[^\n]+\.expanded-camera-controls \{[\s\S]*?grid-template-columns: repeat\(4,/);
assert.match(css, /grid-template-rows: repeat\(4,/);
assert.match(read('android/app/src/main/java/com/konocam/app/KonoCameraController.java'),
  /if \(expandedPreview && \(!edgeAlignedPreview \|\| previewRect == null \|\| shellRect == null\)\)/,
  'Expanded stills use the DOM preview rectangle instead of re-centering natively');
assert.match(read('android/app/src/main/java/com/konocam/app/KonoCameraController.java'),
  /previewView\.setForegroundGravity\(Gravity\.FILL\);\s*previewView\.setForeground\(captureFeedback\);/,
  'Shutter blink uses the native preview bounds');

platform = 'android';
state.nativeCameraActive = true;
const frames = [], rectCalls = [];
let finishRect;
const finderStyle = {};
Object.assign(context, {
  window: { innerWidth:480, innerHeight:854, requestAnimationFrame(fn) { return frames.push(fn); } },
  document: { body: { classList: { toggle() {}, contains: key => key === 'edge-viewfinder' } } },
  cameraShell: { style: { setProperty(key, value) { finderStyle[key] = value; } } },
  viewfinderAspectButton: {firstElementChild:{}, setAttribute() {}},
  fitStillViewfinder, compactApertureSize, doubleExposureAspectLocked: () => false,
  getCameraPreviewViewportRect: () => {throw Error('Do not depend on asynchronous DOM layout in full screen');},
  getViewportRectFromDomRect: box => ({ width: Math.round(box.width), height: Math.round(box.height) }),
  getCameraShellViewportRect: () => ({ width: 480, height: 854 }),
  getNativeCameraOverlayPath: () => '',
  getNativeBridge: () => ({
    setPreviewRect(rect) { rectCalls.push(rect); return new Promise(resolve => { finishRect = resolve; }); },
  }),
});
vm.runInContext(take('scheduleNativePreviewRectUpdate', 'resyncNativeCameraPreview'), context);
context.scheduleNativePreviewRectUpdate();
frames.shift()();
assert.equal(rectCalls[0].previewRect.height, 640);
state.stillAspectIndex = 1;
context.scheduleNativePreviewRectUpdate();
state.stillAspectIndex = 2;
context.scheduleNativePreviewRectUpdate();
assert.equal(frames.length, 0, 'Wait for Android to acknowledge the current bounds');
finishRect();
await new Promise(setImmediate);
assert.equal(frames.length, 1, 'A new ratio is not lost if Android is busy');
frames.shift()();
assert.equal(rectCalls.length, 2);
assert.equal(rectCalls[1].previewRect.width, 268);
assert.equal(Math.round(parseFloat(finderStyle['--finder-width'])), rectCalls[1].previewRect.width);
assert.equal(context.viewfinderAspectButton.firstElementChild.textContent, '2.39:1');
finishRect();

const element = () => ({attributes: {}, dataset: {}, style:{setProperty(key,value){this[key]=value;}}, firstElementChild: {}, setAttribute(key, value) { this.attributes[key] = value; }});
Object.assign(context, {
  CAMERA_CROP_MODES: CAMERA_ZOOM_MODES,
  EXPOSURE_PRIORITIES, exposureDetent, exposureScalePosition,
  cameraCropToggleButton: element(), cameraFocalLabel: element(), expandedZoomLabel: element(),
  expandedFocusButton: element(),
  viewfinderExposureScale: element(), cameraPreviewSlot:{getBoundingClientRect:()=>({width:220,height:300})},
  document:{body:{dataset:{viewfinderTurn:'90'}},documentElement:{dataset:{}}}, cameraPageAngle:90, cancelViewfinderHold() {}, triggerHaptic() {context.haptics++;},
  viewfinderClickSuppressed:false,haptics:0,
  writeStoredDefocusEachShot: value => { context.storedFocus = value; },
  writeStoredExposurePriority: value => { context.storedExposure = value; },
  syncExposureMode: () => context.syncExpandedQuickSettings(),
});
vm.runInContext([
  take('updateCameraCropButton', 'toggleCameraCropMode'),
  take('syncExpandedQuickSettings', 'updateCameraCaptureLock'),
  take('changeQuickCameraSetting', 'clampCameraZoomRange'),
  take('setExposureMode', 'viewfinderSwipeRoute'),
  take('moveExposureDrag', 'finishExposureDrag'),
  take('finishExposureDrag', 'syncGalleryOrientation'),
].join('\n'), context);
for (let index = 0; index < CAMERA_ZOOM_MODES.length; index++) {
  state.cameraCropModeIndex = index;
  context.updateCameraCropButton();
  assert.equal(context.expandedZoomLabel.firstElementChild.textContent, CAMERA_ZOOM_MODES[index].label + ' mm');
}
context.changeQuickCameraSetting('focus');
assert.equal(context.storedFocus, true);
assert.equal(context.expandedFocusButton.attributes['aria-pressed'], 'true');
state.cameraCaptureInProgress = true;
context.changeQuickCameraSetting('focus');
assert.equal(state.defocusEachShot, true, 'Focus cannot change during a shot');
state.cameraCaptureInProgress = false;
state.exposurePriority = 'normal';
context.storedExposure = 'normal';
context.moveExposureDrag(-30,240,420);
assert.equal(state.exposurePriority,'shadow');
context.moveExposureDrag(-30,240,460);
assert.equal(context.haptics,1,'No repeat pulse in the same detent');
assert.equal(context.viewfinderExposureScale.style['--exposure-y'],'380px','Scale stays where the drag started (left of the first touch, rotated coordinates)');
assert.equal(exposureScalePosition(240,460,270,480,854).y,500);
assert.equal(exposureScalePosition(2,3,0,480,854).x,20);
context.moveExposureDrag(-75,240,460);
assert.equal(state.exposurePriority,'shadow-plus');
context.moveExposureDrag(-120,240,460);
assert.equal(state.exposurePriority,'shadow-max');
assert.equal(context.storedExposure,'normal','Drag is not persisted before release');
context.finishExposureDrag(false);
assert.equal(state.exposurePriority,'normal');
context.moveExposureDrag(120,240,460);
context.finishExposureDrag(true);
assert.equal(context.storedExposure,'highlight-4','A 120 px drag down reaches -4 now that the scale goes to -5');
context.moveExposureDrag(600,240,460);
context.finishExposureDrag(true);
assert.equal(context.storedExposure,'highlight-7','The scale bottoms out at -7');
context.moveExposureDrag(-900,240,460);
context.finishExposureDrag(true);
assert.equal(context.storedExposure,'shadow-max','The scale tops out at +3 (no +4/+5)');

const pulses = [], timers = [];
const silentButton = element();
const bridge = read('android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java');
assert.match(bridge, /private void vibrate\(String style\) \{\s*if \(silentMode\) return;/);
assert.match(bridge, /private void vibrateLevelTick\(\) \{\s*if \(silentMode\) return;/);
assert.match(bridge, /void setSilentMode\(PluginCall call\)[\s\S]*?vibrator\.cancel\(\)/);
Object.assign(context, {
  viewfinderSilentButton:silentButton,
  getNativeBridge:()=>({hapticImpact: async data=>pulses.push(data.style), setSilentMode: async data=>pulses.push(data.enabled)}),
  navigator: {vibrate:value=>pulses.push(value)},
});
context.window.setTimeout = fn=>timers.push(fn);
vm.runInContext(take('triggerHaptic', 'flashCameraPreview'), context);
context.triggerHapticPattern([{style:'heavy',delay:100}], []);
state.silent = true;
context.syncSilentMode();
context.triggerHaptic('light',12);
timers.shift()();
assert.deepEqual(pulses,[true,0], 'Silent stops current vibration and suppresses direct and queued haptics');
assert.equal(silentButton.attributes['aria-pressed'],'true');
state.silent = false;
context.syncSilentMode();
context.triggerHaptic('light',12);
assert.deepEqual(pulses,[true,0,false,'light']);

const classes = new Set();
Object.assign(context, {
  document:{visibilityState:'visible', body:{classList:{
    contains: key=>classes.has(key), toggle: (key,on)=>on ? classes.add(key) : classes.delete(key),
  }}},
  cameraPreviewGalleryButton: element(), quickCameraSettings:null, getNativeBridge:()=>null,
  cameraRelativeDelta,
  scheduleNativePreviewRectUpdate() {}, syncNativeLevelGuide() {},
  setNativeScreenBrightness: brightness => {context.brightness=brightness;},
});
platform = 'android';
state.cameraActive = true;
state.viewfinderExpanded = false;
state.viewfinderQuiet = false;
vm.runInContext([
  take('setViewfinderExpanded','cycleViewfinderMode'),
  take('cycleViewfinderMode','syncVisualLevelSettings'),
  take('syncScreenBrightness','getCameraOverlayKey'),
  take('viewfinderSwipeRoute','moveExposureDrag'),
].join('\n'), context);
context.cycleViewfinderMode();
assert.ok(classes.has('edge-viewfinder'));
assert.equal(context.brightness,1);
const source = {};
context.cameraPreviewGalleryButton.contains = target => source === target;
for (const angle of [90,270]) {
  context.cameraPageAngle = angle;
  const dx = angle === 90 ? 20 : -20;
  assert.equal(context.viewfinderSwipeRoute('frames',{target:source,angle},dx,0),'exposure');
  assert.equal(context.viewfinderSwipeRoute('frames',{target:{},angle},dx,0),null);
  assert.equal(context.viewfinderSwipeRoute('gallery',{target:source,angle},0,20),'gallery');
}
for (const [page, angle] of [[0,90],[180,180]]) {
  context.cameraPageAngle = page;
  const dx = angle === 90 ? 20 : 0, dy = angle === 90 ? 0 : -20;
  assert.equal(context.viewfinderSwipeRoute('frames',{target:source,angle},dx,dy),'exposure','Upright: exposure works too (sideways on the screen)');
}
assert.equal(context.cycleViewfinderMode(),false,'Hold no longer enters the mini viewfinder');
assert.ok(!classes.has('quiet-viewfinder'));
context.setViewfinderExpanded(true,{quiet:true});
assert.ok(classes.has('quiet-viewfinder'));
assert.equal(context.brightness,-1,'Quiet mode releases the brightness override');
state.cameraGalleryDeferred=true;
context.setViewfinderExpanded(true,{remember:false});
assert.equal(state.viewfinderQuietPreferred,true);
assert.equal(context.brightness,1,'Gallery uses its existing brightness policy');
state.cameraGalleryDeferred=false;
context.setViewfinderExpanded(true,{remember:false});
assert.ok(classes.has('quiet-viewfinder'),'Return to the same quiet mode');
context.cycleViewfinderMode();
assert.equal(state.viewfinderExpanded,true,'Overlay mode is hidden: small goes back to big');
assert.ok(!classes.has('quiet-viewfinder'));
assert.equal(context.brightness,1);
context.setViewfinderExpanded(false);
assert.equal(context.viewfinderSwipeRoute('frames',{target:source,angle:90},20,0),'frames','Compact mode keeps navigation');
assert.match(css, /quiet-viewfinder[^\n]+\{ opacity: \.30; \}/);
const quickState = {nativeCameraReady:true,stillAspectIndex:2,videoMode:false,quickVideo:false};
let starts=0, stops=0, taps=0, synced=0;
const quick = vm.createContext({
  state:quickState, getLiveViewAspect:()=>1/2.39, lookSelect,
  startNativeVideoRecording:async()=>{starts++;return true;},
  stopNativeVideoRecording:async()=>{stops++;}, syncQuickVideoUi:()=>synced++,
  handleVideoGesture:async hold=>{assert.equal(hold,false);taps++;},
  getStillAspectChoice:()=>STILL_ASPECTS[quickState.stillAspectIndex], STILL_ASPECTS,
  writeStoredStillAspect(){},scheduleNativePreviewRectUpdate(){},console,
  doubleExposureAspectLocked:()=>quick.deLocked, deLocked:false, setStatus(){}, getNativeBridge:()=>null,
});
for (const name of ['startQuickVideo','stopQuickVideo','cycleStillAspect','requestCameraCapture']) {
  vm.runInContext(app.match(new RegExp(`(?:async )?function ${name}\\([^]*?\\n\\}`))[0],quick);
}
assert.match(readout,/id="viewfinderVideoButton"/);
assert.match(app,/\(state.quickVideo \? stopQuickVideo\(\) : startQuickVideo\(\)\)/);
assert.equal(await quick.startQuickVideo(),true);
assert.equal(starts,1);
assert.equal(quickState.quickVideoAspect,2.39);
assert.equal(quickState.videoMode,false,'Quick video keeps the photo chrome');
assert.equal(quick.cycleStillAspect(),false,'Both the ratio button and volume-down stay locked');
assert.equal(quickState.stillAspectIndex,2);
assert.equal(quick.requestCameraCapture({source:'viewfinder'}),true);
assert.equal(taps,1,'Tapping the live view routes to video pause or resume, not still capture');
await quick.stopQuickVideo();
assert.equal(stops,1);
assert.equal(quickState.quickVideo,false);
assert.equal(synced,2);
assert.equal(quick.cycleStillAspect(),true);
assert.match(app,/cameraPreviewGalleryButton\.disabled =[^;]*!state.quickVideo/,'Quick Video must keep the tap target enabled');
console.log('Full-screen viewfinder passed: fixed rails, photo framing, exposure and Quick Video controls.');

// Double exposure: the aspect is fixed once the first frame is waiting; quick video waits too.
assert.match(readout,/id="viewfinderDoubleExposureButton"/);
quickState.quickVideo=false; quickState.videoMode=false; quickState.videoCaptureInProgress=false;
quick.deLocked=true;
assert.equal(quick.cycleStillAspect(),false,'Aspect is locked until the second exposure');
assert.equal(await quick.startQuickVideo(),false,'No video in the middle of a pair');
quick.deLocked=false;
assert.equal(quick.cycleStillAspect(),true,'Aspect changes again once the pair is done');
console.log('double exposure rail ok');
