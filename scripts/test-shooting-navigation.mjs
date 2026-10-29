import assert from "node:assert/strict";
import fs from "node:fs";
import vm from "node:vm";

const source = fs.readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const start = source.indexOf('const listenerPromise = nativeBridge.addListener?.("hardwareShutter", (event) => {');
const bodyStart = source.indexOf("=> {", start) + 4;
const end = source.indexOf("state.debug.lastHardwareShutterResult =", bodyStart);
assert.ok(start > 0 && end > bodyStart);
const context = vm.createContext({
  state: {}, overlayBrowser: null, cameraSamplePicker: null,
  document: { body: { classList: { contains: () => context.onCamera } } },
  debugEvent() {},
  returnToCameraFromHardware() { context.returns++; context.onCamera = true; },
  beginHardwareShutterLongPress() { context.captures++; return true; },
  endHardwareShutterLongPress() { context.captures++; return true; },
  cancelHardwareShutterLongPress() { return true; },
  requestCameraCapture() { context.captures++; return true; },
  onCamera: false, returns: 0, captures: 0,
});
vm.runInContext(`handle = (event) => { ${source.slice(bodyStart, end)} };`, context);
context.handle({ source: "programmableKey", phase: "down" });
context.handle({ source: "programmableKey", phase: "up" });
assert.equal(context.returns, 1);
assert.equal(context.captures, 0);
assert.equal(context.state.hardwareReturnGesture, false);
context.handle({ source: "programmableKey", phase: "press" });
assert.equal(context.captures, 1);
context.onCamera = false;
context.handle({ source: "jellyProgrammableButtonIntent", phase: "press" });
assert.equal(context.returns, 2);
assert.equal(context.captures, 1);
context.handle({ source: "jellyProgrammableButtonIntent", phase: "navigate" });
assert.equal(context.returns, 3);
assert.equal(context.captures, 1);
context.state.cameraGalleryDeferred = true;
context.handle({ source: "programmableKey", phase: "down" });
context.handle({ source: "programmableKey", phase: "up" });
assert.equal(context.returns, 4);
assert.equal(context.captures, 1);
console.log("Red-button navigation gesture tests passed.");

const blockedStart = source.indexOf('function isCameraSwipeBlockedTarget(target)');
const blockedEnd = source.indexOf('\nfunction setCameraGalleryPeek', blockedStart);
class FakeElement {
  constructor(selector) { this.selector = selector; }
  closest(selector) {
    return selector === this.selector || (selector === 'button, select, input, label' && this.selector.includes('Button'));
  }
}
const swipeContext = vm.createContext({ Element: FakeElement, state: { viewfinderExpanded: false } });
vm.runInContext(source.slice(blockedStart, blockedEnd), swipeContext);
const previewButton = new FakeElement('#cameraPreviewGalleryButton');
assert.equal(swipeContext.isCameraSwipeBlockedTarget(previewButton), true);
swipeContext.state.viewfinderExpanded = true;
assert.equal(swipeContext.isCameraSwipeBlockedTarget(previewButton), false);
assert.equal(swipeContext.isCameraSwipeBlockedTarget(new FakeElement('#shutterButton')), true);

const clickStart = source.indexOf('cameraPreviewGalleryButton.addEventListener("click", (event) => {');
const clickEnd = source.indexOf('\n});', clickStart);
const clickContext = vm.createContext({
  state: { cameraSwipe: { distance: 100 }, viewfinderExpanded: true },
  setViewfinderExpanded() { clickContext.toggles++; }, toggles: 0,
});
vm.runInContext(`handle = (event) => { ${source.slice(source.indexOf('=> {', clickStart) + 4, clickEnd)} };`, clickContext);
clickContext.handle({ preventDefault() {} });
assert.equal(clickContext.toggles, 0);
assert.equal(clickContext.state.cameraSwipe.distance, 0);
clickContext.handle({ preventDefault() {} });
assert.equal(clickContext.toggles, 1);
console.log('Expanded viewfinder gesture and tap suppression tests passed.');
