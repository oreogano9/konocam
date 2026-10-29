import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {readFilmRoll,loadFilmRoll,consumeFilmShot} from '../web/filmCounter.js';

const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
function functionSource(name) {
  const start = source.search(new RegExp(`(?:async )?function ${name}\\(`));
  assert.notEqual(start, -1, `Missing ${name}`);
  const next = source.slice(start + 1).search(/\n(?:async )?function [A-Za-z_$][\w$]*\(/);
  assert.notEqual(next, -1, `Missing function after ${name}`);
  return source.slice(start, start + next + 1);
}

// Capture completion must not race a separate capture-only gallery animation.
const galleryTimers=[];
let warmOpens=0;
const galleryState={cameraActive:true,cameraCaptureInProgress:true,cameraPendingCaptureCount:0,debug:{}};
const galleryContext=vm.createContext({
  state:galleryState,cameraPageAngle:90,
  mobileGallery:{querySelector:()=>({style:{}})},workspace:{style:{}},
  performance:{now:()=>100},window:{innerHeight:597,setTimeout:fn=>{galleryTimers.push(fn);return galleryTimers.length;}},
  CAMERA_GALLERY_TRANSITION_MS:200,isMobileView:()=>true,
  debugEvent:()=>{},setStatus:()=>{},setNativeCloudSyncMode:()=>{},primeGalleryDuringCapture:()=>{},
  clearCameraGalleryTransitionTimer:()=>{},setCameraListOpen:()=>{},setFavoriteCameraDrawerOpen:()=>{},
  setCameraGalleryPeek:()=>{},animateNativePreviewOffsetTo:()=>{},scheduleGalleryWarmAfterTransitionStart:()=>{},
  updateMobileCameraState:()=>{},enterWarmGalleryMode:()=>{warmOpens++;galleryState.cameraGalleryDeferred=true;return true;},
  stopCamera:()=>assert.fail('Gallery must not stop an active acquisition'),
});
vm.runInContext(functionSource('openGalleryFromCamera'),galleryContext);
vm.runInContext("openGalleryFromCamera({reason:'test'})",galleryContext);
assert.equal(galleryTimers.length,1);
assert.equal(galleryState.pendingCameraStopOptions,undefined,'No capture-completion transition is queued');
vm.runInContext("openGalleryFromCamera({reason:'repeat'})",galleryContext);
assert.equal(galleryTimers.length,1,'Repeated navigation shares the running slide');
galleryTimers.shift()();assert.equal(warmOpens,1);
vm.runInContext("openGalleryFromCamera({reason:'repeat'})",galleryContext);
assert.equal(galleryTimers.length,0,'Deferred gallery cannot start another slide');

const state = {
  nativePhotoDurableListenerPromise: null,
  nativePhotoDevelopments: new Map(),
  filterMap: new Map([['camera-1', { name: 'Test Camera' }]]),
  cameraActive: true,
  nativeCameraActive: true,
  cameraCaptureInProgress: false,
  cameraAcquisitionSequence: 0,
  pendingCameraStopOptions: null,
  cameraPendingCaptureCount: 0,
  debug: {},
};
const inserted = [];
const preferences=new Map();
const storage={getItem:key=>preferences.get(key)??null,setItem:(key,value)=>preferences.set(key,value)};
loadFilmRoll(storage,24);
const captures = [];
const transitionTimers = [];
let drains = 0;
let durableHandler;
const events = new EventTarget();
const bridge = {
  addListener: async (name, handler) => {
    assert.equal(name, 'nativePhotoDurable');
    durableHandler = handler;
  },
  captureAndSavePhotoStack: (payload) => new Promise((resolve) => captures.push({ payload, resolve })),
};
const context = vm.createContext({
  quickCameraSettings:null,
  doubleExposure:null, receiveDoubleExposure:async()=>{}, lookSelect:{value:'camera-1'},
  state,
  canvas: { style: { display: '' } },
  document: { visibilityState: 'visible', addEventListener: events.addEventListener.bind(events),
    removeEventListener: events.removeEventListener.bind(events), dispatchEvent: events.dispatchEvent.bind(events) },
  CustomEvent,
  localStorage:storage,
  readFilmRoll,
  commitFilmShot:(id,rollId)=>consumeFilmShot(storage,id,rollId),
  performance: { now: () => 100 },
  window: { setTimeout: (callback) => transitionTimers.push(callback) },
  getNativePlatform: () => 'android',
  updateMobileCameraState: () => {},
  primeGalleryDuringCapture: () => {},
  resolveShotFilterFilename: async () => 'camera-1',
  rerollOverlaySelections: () => {},
  captureAndSaveNativePhotoStack: (_filename, _filter, release) => new Promise((resolve) => captures.push({ release, resolve })),
  insertGalleryItemAtFront: (item) => inserted.push(item),
  requestGalleryRender: () => {},
  drainPendingCameraCaptures: () => { drains++; },
  setStatus: () => {},
  debugEvent: () => {},
});
for (const name of [
  'ensureNativePhotoDurableListener', 'captureNativePhotoStackRequest',
  'saveCurrentCameraFrame', 'finishCameraAcquisition',
]) vm.runInContext(functionSource(name), context);

const first = context.saveCurrentCameraFrame();
await new Promise(setImmediate);
assert.equal(captures.length, 1);
assert.equal(state.cameraCaptureInProgress, true);
let exposurePreview;
events.addEventListener('kono:film-counter-exposure', event => {exposurePreview=event.detail;});
events.dispatchEvent(new CustomEvent('kono:photo-exposed'));
assert.equal(exposurePreview.remaining,23,'Wheel preview starts on exposure before processing finishes');
assert.equal(readFilmRoll(storage).remaining,24,'Exposure preview cannot change the persisted count');
captures[0].release();
assert.equal(state.cameraCaptureInProgress, false);
const second = context.saveCurrentCameraFrame();
await new Promise(setImmediate);
assert.equal(captures.length, 2);
assert.equal(state.cameraCaptureInProgress, true);
captures[0].resolve({ item: { id: 1 }, mode: 'native capture stack' });
assert.equal(await first, true);
assert.equal(state.cameraCaptureInProgress, true, 'old completion must not clear the newer capture');
captures[1].release();
captures[1].resolve({ item: { id: 2 }, mode: 'native capture stack' });
assert.equal(await second, true);
assert.equal(state.cameraCaptureInProgress, false);
assert.equal(inserted.length, 2);
assert.equal(readFilmRoll(storage).remaining,22,'Only successful photo results consume shots');
const failed=context.saveCurrentCameraFrame();
await new Promise(setImmediate);
captures[2].resolve({failedNativeCapture:true});
assert.equal(await failed,false);
assert.equal(readFilmRoll(storage).remaining,22,'Failed acquisition does not consume a shot');

state.pendingCameraStopOptions = { deferredGallery: true, reason: 'camera-swipe' };
state.cameraPendingCaptureCount = 1;
context.finishCameraAcquisition();
assert.ok(state.pendingCameraStopOptions, 'a queued accepted shot must delay gallery entry');
assert.equal(transitionTimers.length, 0);
assert.ok(drains > 0);
state.cameraPendingCaptureCount = 0;
context.finishCameraAcquisition();
assert.equal(state.pendingCameraStopOptions, null);
assert.equal(transitionTimers.length, 1, 'gallery may open after the last queued acquisition');

captures.length = 0;
let acquisitionReleased = 0;
const pending = context.captureNativePhotoStackRequest(bridge, { filename: 'test.jpg' }, () => acquisitionReleased++);
await new Promise(setImmediate);
assert.equal(captures.length, 1);
assert.equal(state.nativePhotoDevelopments.size, 1);
const requestId = captures[0].payload.requestId;
durableHandler({ requestId, captureId: 'raw-1' });
assert.equal(acquisitionReleased, 1);
assert.equal(state.nativePhotoDevelopments.size, 1, 'development stays tracked until processing finishes');
captures[0].resolve({ item: { id: 3 } });
await pending;
assert.equal(state.nativePhotoDevelopments.size, 0);
durableHandler({ requestId, captureId: 'raw-1' });
assert.equal(acquisitionReleased, 1, 'late duplicate event must not release another capture');

captures.length=0;
context.doubleExposure={enabled:()=>true};
const pairRequest=context.captureNativePhotoStackRequest(bridge,{filename:'pair.jpg'},()=>acquisitionReleased++);
await new Promise(setImmediate);
assert.equal(captures[0].payload.doubleExposure,true);
assert.equal(captures[0].payload.doubleExposureCamera,'camera-1');
durableHandler({requestId:captures[0].payload.requestId});
assert.equal(acquisitionReleased,1,'Pair acquisition stays serial until the first guide is ready');
captures[0].resolve({item:{id:4},doubleExposure:{pending:true}});
await pairRequest;

const nativeCamera = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoCameraController.java', import.meta.url), 'utf8');
const journal = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoPendingCaptureStore.java', import.meta.url), 'utf8');
const gallery = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoGalleryStore.java', import.meta.url), 'utf8');
assert.ok(nativeCamera.includes('captureStartedFeedback.accept(capturedAt)'), 'Timestamp is recorded before UI feedback scheduling');
assert.ok(journal.includes('capture.exposureAt > 0 ? capture.exposureAt'), 'Durable journal uses exposure time, not processing completion');
assert.ok(journal.includes('result.put("capturedAt", metadata.optLong("capturedAt"'), 'Crash recovery carries the journaled date into development');
for (const tag of ['TAG_DATETIME_ORIGINAL', 'TAG_OFFSET_TIME_ORIGINAL', 'TAG_SUBSEC_TIME_ORIGINAL']) assert.ok(gallery.includes(tag), tag);
assert.ok(gallery.includes('writePhotoDate(png, createdAt)'), 'Transparent companions retain capture dates');
console.log('Durable handoff, capture timestamps, overlapping capture, and late completion checks passed.');
