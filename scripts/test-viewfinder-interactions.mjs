import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";

const source = readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const handlers = new Map();
const timers = new Map();
let timerId = 0, captures = 0, haptics = 0;
const state = { cameraActive: true, viewfinderExpanded: false, cameraSwipe: { distance: 0 } };
const context = vm.createContext({
  state, document: { hidden: false }, overlayBrowser:null,cameraBrowser:null,stylePreviewBrowser:null,
  cameraPreviewGalleryButton: { addEventListener: (type, handler) => handlers.set(type, handler) },
  setTimeout: callback => { timers.set(++timerId, callback); return timerId; },
  clearTimeout: id => timers.delete(id),
  setViewfinderExpanded: enabled => { state.viewfinderExpanded = enabled; },
  triggerHaptic: () => haptics++, requestCameraCapture: () => captures++,
});
vm.runInContext(source.slice(source.indexOf("let viewfinderHold = null;"), source.indexOf('cameraFlashToggleButton.addEventListener("click"')), context);
const event = { isPrimary: true, button: 0, pointerId: 1, clientX: 20, clientY: 20, detail: 1, preventDefault() {} };
function tap() { handlers.get("pointerdown")(event); handlers.get("pointerup")(event); handlers.get("pointerleave")(event); handlers.get("click")(event); }
function hold() {
  handlers.get("pointerdown")(event);
  [...timers.values()].forEach(callback => callback());
  handlers.get("pointerup")(event);
  handlers.get("click")(event);
}
tap(); assert.equal(state.viewfinderExpanded, false); assert.equal(captures, 0);
hold(); assert.equal(state.viewfinderExpanded, true); assert.equal(haptics, 1); assert.equal(captures, 0);
tap(); assert.equal(captures, 1); assert.equal(state.viewfinderExpanded, true);
hold(); assert.equal(state.viewfinderExpanded, false); assert.equal(haptics, 2); assert.equal(captures, 1);
state.viewfinderExpanded = true;
handlers.get("pointerdown")(event);
handlers.get("pointermove")({ ...event, clientY: 80 });
assert.equal(timers.size, 0);
handlers.get("pointerup")(event); handlers.get("click")(event);
assert.equal(captures, 1, "Swiping must not capture or toggle full screen");
let brightness;
context.document.visibilityState = "visible";
context.setNativeScreenBrightness = value => { brightness = value; };
vm.runInContext(source.match(/function syncScreenBrightness\([^]*?\n}/)[0], context);
context.syncScreenBrightness(); assert.equal(brightness, 1);
state.cameraGalleryDeferred = true;
context.syncScreenBrightness(); assert.equal(brightness, 1);
context.document.visibilityState='visible';state.cameraActive=false;
context.cameraBrowser={isOpen:()=>true};context.syncScreenBrightness();assert.equal(brightness,1);
context.cameraBrowser=null;context.stylePreviewBrowser={isOpen:()=>true};context.syncScreenBrightness();assert.equal(brightness,1);
context.stylePreviewBrowser=null;context.syncScreenBrightness();assert.equal(brightness,1);
context.document.visibilityState='hidden';context.stylePreviewBrowser={isOpen:()=>true};context.syncScreenBrightness();assert.equal(brightness,-1);
state.cameraActive=true;context.document.visibilityState='visible';context.stylePreviewBrowser=null;
state.cameraGalleryDeferred = false; state.mobileSettingsOpen = true;
context.syncScreenBrightness(); assert.equal(brightness, 1);
state.mobileSettingsOpen = false;
context.syncScreenBrightness(); assert.equal(brightness, 1);
context.document.visibilityState = "hidden";
context.syncScreenBrightness(); assert.equal(brightness, -1);
console.log("Viewfinder hold/tap/swipe and page brightness tests passed.");

class TouchTarget {
  constructor(viewfinder) { this.viewfinder = viewfinder; }
  closest(selector) { return selector === "#cameraPreviewGalleryButton" && this.viewfinder; }
}
let parentCaptures = 0;
context.Element = TouchTarget;
context.isMobileView = () => true;
context.isCameraSwipeBlockedTarget = () => false;
context.workspace = { style: {} };
context.cancelNativePreviewOffsetAnimation = () => {};
vm.runInContext(source.match(/function beginCameraSwipe\([^]*?\n}/)[0], context);
const parent = { setPointerCapture() { parentCaptures++; } };
state.cameraSwipe.active = false;
context.beginCameraSwipe(20, 20, 1, new TouchTarget(true), parent);
assert.equal(parentCaptures, 0, "Parent must not steal the viewfinder hold pointer");
state.cameraSwipe.active = false;
context.beginCameraSwipe(20, 20, 1, new TouchTarget(false), parent);
assert.equal(parentCaptures, 1, "Other camera surfaces retain swipe capture");
console.log("Viewfinder/parent pointer ownership regression passed.");
