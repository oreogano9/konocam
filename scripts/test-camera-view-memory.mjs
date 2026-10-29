import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";
const source = readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const classes = new Set();
const state = { cameraActive: true, viewfinderExpanded: false, viewfinderExpandedPreferred: false,
  galleryRotationEnabled: true, galleryOrientationRequested: false, nativeGalleryOrientation: null };
const requests = [];
const context = vm.createContext({
  state, lookSelect: { value: "camera-4" }, styleBrowserOrientationActive: false, cameraPageAngle: 0,
  document: { body: { classList: {
    contains: name => classes.has(name), remove: name => classes.delete(name),
    toggle: (name, on) => on ? classes.add(name) : classes.delete(name),
  } } },
  cameraPreviewGalleryButton: { setAttribute() {} },
  getNativeBridge: () => ({ setExpandedPreview: () => Promise.resolve(),
    setGalleryOrientation: params => { requests.push(params.enabled); return new Promise(() => {}); } }),
  scheduleNativePreviewRectUpdate() {}, syncNativeLevelGuide() {},
  getNativePlatform: () => "android", setTimeout: () => 1, clearTimeout() {}, console,
});
for (const name of ["setViewfinderExpanded", "syncGalleryOrientation"]) {
  vm.runInContext(source.match(new RegExp(`function ${name}\\([^]*?\\n}`))[0], context);
}
context.setViewfinderExpanded(true);
assert.equal(state.viewfinderExpandedPreferred, true);
state.cameraGalleryDeferred = true;
context.setViewfinderExpanded(false, { remember: false });
assert.equal(state.viewfinderExpanded, false); assert.equal(state.viewfinderExpandedPreferred, true);
state.cameraActive = false;
context.setViewfinderExpanded(state.viewfinderExpandedPreferred, { remember: false });
assert.equal(state.viewfinderExpanded, false);
state.cameraActive = true; state.cameraGalleryDeferred = false;
classes.add("gallery-camera-returning");
context.setViewfinderExpanded(state.viewfinderExpandedPreferred, { remember: false });
assert.equal(state.viewfinderExpanded, true, "Return restores full screen while gallery still covers the camera");
classes.delete("gallery-camera-returning");
context.setViewfinderExpanded(false);
state.cameraGalleryDeferred = true;
context.setViewfinderExpanded(false, { remember: false });
state.cameraGalleryDeferred = false;
context.setViewfinderExpanded(state.viewfinderExpandedPreferred, { remember: false });
assert.equal(state.viewfinderExpanded, false, "Small view remains small");
state.galleryOrientationRequested = true;
context.syncGalleryOrientation();
state.cameraActive = false; state.cameraStopping = true;
context.syncGalleryOrientation();
assert.deepEqual(requests, [true], "Hardware stop must not relock a visible gallery");
classes.add("gallery-camera-returning");
context.syncGalleryOrientation();
assert.deepEqual(requests, [true], "Prewarm must not rotate the visible gallery");
state.galleryOrientationRequested = false;
context.syncGalleryOrientation();
assert.deepEqual(requests, [true, false], "Committed return locks portrait before revealing camera");
classes.delete("gallery-camera-returning");
context.syncGalleryOrientation();
assert.deepEqual(requests, [true, false], "Animation completion must not issue another rotation");
const native = readFileSync(new URL("../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java", import.meta.url), "utf8");
const method = native.slice(native.indexOf("public void setGalleryOrientation"), native.indexOf("public void setPreviewFlashOverlay"));
assert.equal((method.match(/setRequestedOrientation\(/g) ?? []).length, 1);
assert.ok(!method.includes("postDelayed"), "No delayed competing orientation command");
console.log("Full/small view memory and stable gallery orientation tests passed.");
