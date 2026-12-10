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
  CAMERA_GALLERY_TRANSITION_MS:200,SEAMLESS_GALLERY_SLIDE:false,GALLERY_SNAP:false,setSeamlessGalleryLift(){},cancelSeamlessAnimations(){},setGallerySnapArmed(){},isMobileView:()=>true,
  debugEvent:()=>{},setStatus:()=>{},setNativeCloudSyncMode:()=>{},primeGalleryDuringCapture:()=>{},
  clearCameraGalleryTransitionTimer:()=>{},holdGalleryUntilRotated:()=>{},setCameraListOpen:()=>{},setFavoriteCameraDrawerOpen:()=>{},
  setCameraGalleryPeek:()=>{},animateNativePreviewOffsetTo:()=>{},scheduleGalleryWarmAfterTransitionStart:()=>{},
  isPreviewSnapshotFresh:()=>false,showPreviewSnapshot:()=>false,requestPreviewSnapshot:()=>Promise.resolve(false),
  getNativeBridge:()=>null,PREVIEW_SNAPSHOT_WAIT_MS:60,CAMERA_GALLERY_EASE:[0.2,0.8,0.2,1],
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
  developingGalleryItems: new Map(),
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
  'ensureNativePhotoDurableListener', 'captureNativePhotoStackRequest', 'showDevelopingGalleryItem',
  'setDoubleExposureProgress', 'doubleExposureProgressLabel',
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
const preview = {requestId, captureId:'raw-1', capturedAt:1234, previewDataUrl:'data:image/jpeg;base64,AAA='};
context.showDevelopingGalleryItem(preview);
assert.equal(state.developingGalleryItems.size, 1);
assert.equal(state.developingGalleryItems.get('raw-1').processing, true);
assert.equal(state.developingGalleryItems.get('raw-1').createdAt, 1234, 'The preview sorts by exposure date');
assert.equal(inserted.length, 2, 'The preview does not insert a permanent item');
captures[0].resolve({ item: { id: 3 } });
await pending;
assert.equal(state.nativePhotoDevelopments.size, 0);
assert.equal(state.developingGalleryItems.size, 0, 'A finished photo replaces its preview');
context.showDevelopingGalleryItem(preview);
assert.equal(state.developingGalleryItems.size, 0, 'Ignore late thumbnails for completed requests');
durableHandler({ requestId, captureId: 'raw-1' });
assert.equal(acquisitionReleased, 1, 'late duplicate event must not release another capture');

captures.length = 0;
const failure = context.captureNativePhotoStackRequest({
  ...bridge,
  captureAndSavePhotoStack: payload => new Promise((_resolve, reject) => captures.push({payload, reject})),
}, {filename: 'failed.jpg'}, () => {});
await new Promise(setImmediate);
context.showDevelopingGalleryItem({...preview, requestId: captures[0].payload.requestId});
assert.equal(state.developingGalleryItems.size, 1);
captures[0].reject(new Error('Development failed'));
await assert.rejects(failure, /Development failed/);
assert.equal(state.developingGalleryItems.size, 0, 'Failed development cannot leave a stuck preview');

captures.length=0;
const settledPairs=[];
context.doubleExposure={
  enabled:()=>true,
  beginCapture:()=>({doubleExposure:true,doubleExposureCamera:'camera-1',doubleExposureFirstId:''}),
  settleCapture:(id,result)=>{if(result)settledPairs.push([id,result.doubleExposure]);},
};
const pairRequest=context.captureNativePhotoStackRequest(bridge,{filename:'pair.jpg'},()=>acquisitionReleased++);
await new Promise(setImmediate);
assert.equal(captures[0].payload.doubleExposure,true);
assert.equal(captures[0].payload.doubleExposureCamera,'camera-1');
durableHandler({requestId:captures[0].payload.requestId});
assert.equal(acquisitionReleased,2,'A stored pair shot frees navigation while the pair controller gates the shutter');
assert.equal(context.doubleExposureProgressLabel({captureId:'first-exposure'}),'');
assert.equal(settledPairs.length,0);
const pairId=captures[0].payload.requestId;
captures[0].resolve({item:{id:4},doubleExposure:{pending:true}});
await pairRequest;
assert.deepEqual(settledPairs,[[pairId,{pending:true}]]);

captures.length=0;
context.doubleExposure.beginCapture=()=>({doubleExposure:true,doubleExposureCamera:'camera-1',doubleExposureFirstId:'first-exposure'});
const secondExposure=context.captureNativePhotoStackRequest(bridge,{filename:'second.jpg'},()=>acquisitionReleased++);
await new Promise(setImmediate);
const secondPairId=captures[0].payload.requestId;
durableHandler({requestId:'unrelated'});
assert.equal(context.doubleExposureProgressLabel({captureId:'first-exposure'}),'');
durableHandler({requestId:secondPairId});
assert.match(context.doubleExposureProgressLabel({captureId:'first-exposure'}),/Developing double exposure/);
assert.equal(context.doubleExposureProgressLabel({captureId:'unrelated'}),'');
captures[0].resolve({item:{id:5},doubleExposure:{pending:false,item:{id:6}}});
await secondExposure;
assert.equal(context.doubleExposureProgressLabel({captureId:'first-exposure'}),'','Completion clears pair progress');

const nativeCamera = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoCameraController.java', import.meta.url), 'utf8');
const journal = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoPendingCaptureStore.java', import.meta.url), 'utf8');
const gallery = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoGalleryStore.java', import.meta.url), 'utf8');
assert.ok(nativeCamera.includes('captureStartedFeedback.accept(capturedAt)'), 'Timestamp is recorded before UI feedback scheduling');
assert.ok(journal.includes('capture.exposureAt > 0 ? capture.exposureAt'), 'Durable journal uses exposure time, not processing completion');
assert.ok(journal.includes('result.put("capturedAt", metadata.optLong("capturedAt"'), 'Crash recovery carries the journaled date into development');
for (const tag of ['TAG_DATETIME_ORIGINAL', 'TAG_OFFSET_TIME_ORIGINAL', 'TAG_SUBSEC_TIME_ORIGINAL']) assert.ok(gallery.includes(tag), tag);
assert.ok(gallery.includes('writePhotoDate(png, createdAt)'), 'Transparent companions retain capture dates');

for (const count of [3, 5, 10]) {
  const microtasks = [], timers = [];
  let exposures = 0, galleryOpens = 0;
  const burstState = {
    cameraActive:true,nativeCameraReady:true,viewfinderExpanded:true,
    cameraBurstSize:count,cameraPendingCaptureCount:0,nativePhotoDevelopments:new Map(),
  };
  const burst = vm.createContext({
    state:burstState,document:{visibilityState:'visible'},doubleExposure:null,
    MAX_NATIVE_CAPTURE_QUEUE_ITEMS:24,MAX_PENDING_SHUTTER_CAPTURES:9,
    queueMicrotask:fn=>microtasks.push(fn),window:{setTimeout:fn=>timers.push(fn)},
    getNativePlatform:()=> 'android',updateMobileCameraState(){},debugEvent(){},setStatus(){},vibrateStillCaptureRequest(){},
    isCameraSaveBackpressured:()=>false,openGalleryFromCamera:()=>galleryOpens++,
    saveCurrentCameraFrame:()=> {
      burstState.cameraCaptureInProgress = true;
      exposures++;
      return new Promise(()=>{}); // Development is intentionally not completed.
    },
  });
  for (const name of ['requestCameraCapture','canUseBurst','finishCameraAcquisition','drainPendingCameraCaptures']) {
    vm.runInContext(functionSource(name),burst);
  }
  assert.equal(burst.requestCameraCapture({source:'viewfinder'}),true);
  assert.equal(exposures,1,'First shot starts immediately');
  assert.equal(burst.requestCameraCapture({source:'hardware:programmableKey'}),false,'Repeated presses do not stack bursts');
  burstState.pendingCameraStopOptions = {deferredGallery:true};
  for (let i=1;i<count;i++) {
    burst.finishCameraAcquisition();
    assert.equal(timers.length,0,'No timer or early gallery transition between burst frames');
    assert.equal(microtasks.length,1);
    microtasks.shift()();
    assert.equal(exposures,i+1,'Each durable notification starts the next shot before development');
  }
  burst.finishCameraAcquisition();
  assert.equal(burstState.cameraBurstInProgress,false);
  assert.equal(burstState.cameraPendingCaptureCount,0);
  assert.equal(microtasks.length,0,'Burst stops at the selected count');
  timers.shift()();
  assert.equal(galleryOpens,1);

  for(let i=0;i<25-count;i++) burstState.nativePhotoDevelopments.set(i,{});
  assert.equal(burst.requestCameraCapture(),false,'Reserve room for the whole burst before starting');
  burstState.nativePhotoDevelopments.clear();
  burst.doubleExposure = {enabled:()=>true,ready:()=>true};
  assert.equal(burst.requestCameraCapture(),true,'Double exposure retains its single-shot behavior');
  assert.equal(exposures,count+1);
  assert.equal(burstState.cameraPendingCaptureCount,0);
}
console.log('Durable handoff, capture timestamps, overlapping capture, and late completion checks passed.');
