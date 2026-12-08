import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const read = path => fs.readFileSync(new URL('../' + path, import.meta.url), 'utf8');
const app = read('web/app.js');
const css = read('web/styles.css');
const take = (start, end) => app.slice(app.indexOf('function ' + start + '('), app.indexOf(end));
const classes = new Set(['camera-gallery-peek']);
const workspace = {style: {transform: 'translate3d(0, -100svh, 0)'}};
const state = {cameraGalleryTransitioning: true, cameraGalleryDeferred: false, cameraActive: true};
let previewResets = 0;
const calls = [];
const context = vm.createContext({
  SEAMLESS_GALLERY_SLIDE: false, GALLERY_SNAP: false, setGallerySnapArmed() {}, setCamerasSnapArmed() {}, state, workspace, document: {body: {classList: {contains: name => classes.has(name)}}},
  setCameraGalleryPeek: () => classes.delete('camera-gallery-peek'),
  animateNativePreviewOffsetTo: () => previewResets++,
  scheduleNativePreviewRectUpdate() {},
  isMobileView: () => true,
  updateMobileCameraState() {},
  window: {setTimeout: fn => fn()},
  openGalleryFromCamera: options => calls.push(options),
});
vm.runInContext([
  take('resetCameraBrowserGesture', '\nasync function cameraSampleRecipe('),
  take('isGallerySurfaceVisible', '\nfunction isGalleryRenderBlockedByTransition('),
  take('finishCameraAcquisition', '\nfunction requestCameraCapture('),
].join('\n'), context);
context.resetCameraBrowserGesture();
assert.ok(classes.has('camera-gallery-peek'), 'Resize during the slide cannot hide its destination');
state.cameraGalleryTransitioning = false;
state.cameraGalleryDeferred = true;
classes.delete('camera-gallery-peek');
context.resetCameraBrowserGesture();
assert.equal(previewResets, 0, 'Resize cannot pull the parked preview back into view');
assert.equal(context.isGallerySurfaceVisible(), true, 'Warm gallery does not depend on the swipe class');
assert.match(css, /:is\(\.camera-gallery-peek, \.camera-gallery-deferred\) \.mobile-gallery \{[\s\S]*?display: block/);
assert.doesNotMatch(css, /gallery-orientation-pending|gallery-peek-rotates/);

state.cameraGalleryDeferred = false;
state.cameraCaptureInProgress = true;
state.pendingCameraStopOptions = {deferredGallery: true, reason: 'camera-swipe'};
context.finishCameraAcquisition();
assert.equal(state.cameraCaptureInProgress, false);
assert.equal(state.pendingCameraStopOptions, null);
assert.equal(calls.length, 1);
assert.equal(calls[0].reason, 'camera-swipe');
assert.equal(calls[0].force, true, 'The last queued shot resumes the normal gallery opener');
context.resetCameraBrowserGesture();
assert.equal(previewResets, 1, 'A cancelled drag still resets before the transition owns it');
console.log('Gallery capture transition passed: queued capture, slide resize, warm gallery ownership and drag cancellation.');
