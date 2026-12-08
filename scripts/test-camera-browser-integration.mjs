import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const app = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const html = fs.readFileSync(new URL('../web/index.html', import.meta.url), 'utf8');
const css = fs.readFileSync(new URL('../web/styles.css', import.meta.url), 'utf8');
const preferences = fs.readFileSync(new URL('../web/preferences.js', import.meta.url), 'utf8');
for (const obsolete of ['populateCameraDrawerList', 'renderFavoriteCameraDrawer', 'favoriteCameraObjectUrls', 'toggleFavoriteCamera']) {
  assert.ok(!app.includes(obsolete), `Removed obsolete drawer path: ${obsolete}`);
}
assert.doesNotMatch(html, /id="(?:cameraListDrawer|favoriteCameraDrawer|favoriteCameraGrid|cameraList)"/);
assert.doesNotMatch(css, /\.camera-list-drawer|\.favorite-camera-drawer|\.favorite-camera-card/);
assert.match(preferences, /function readStoredFavoriteCameras\(/, 'Keep saved favorites migration');
assert.match(app, /readStoredFavoriteCameras[\s\S]*from "\.\/preferences.js"/, 'App uses shared preference readers');

let opens = 0, closes = 0, refreshes = 0;
const context = vm.createContext({
  state: {cameraActive: true, cameraListOpen: false},
  isMobileView: () => true,
  cameraBrowser: {open() {opens++;}, close() {closes++;}, refresh() {refreshes++;}},
  quickCameraSettings:null,
});
for (const name of ['setCameraListOpen', 'setFavoriteCameraDrawerOpen', 'syncCameraListSelection']) {
  const start = app.indexOf(`function ${name}(`);
  const end = app.indexOf('\n}', start) + 2;
  assert.ok(start >= 0 && end > start);
  vm.runInContext(app.slice(start, end), context);
}
context.setCameraListOpen(true);
assert.equal(opens, 1);
assert.equal(context.state.cameraListOpen, true);
context.setFavoriteCameraDrawerOpen(false);
assert.equal(closes, 0, 'A legacy close request must not close the shared browser');
context.setFavoriteCameraDrawerOpen(true);
assert.equal(opens, 2, 'All camera chooser callers use the shared browser');
context.syncCameraListSelection();
assert.equal(refreshes, 1);
context.state.cameraActive = false;
context.setCameraListOpen(true);
assert.equal(opens, 2);
assert.equal(closes, 1);
context.cameraBrowser = null;
assert.doesNotThrow(() => context.setCameraListOpen(true));
assert.equal(context.state.cameraListOpen, false, 'No drawer opens before initialization');
assert.doesNotThrow(() => context.syncCameraListSelection());

// Exercise catalog initialization without any removed drawer globals.
class SelectNode {
  children = [];
  set innerHTML(value) { this.children = []; }
  append(child) { this.children.push(child); }
  cloneNode() { return Object.assign(new SelectNode(), {value: this.value, textContent: this.textContent}); }
}
const catalog = JSON.parse(fs.readFileSync(new URL('../web/nomo-cameras/cameras.json', import.meta.url), 'utf8'));
let autostarts = 0, browsers = 0, deferred = 0, saved = '';
const startup = vm.createContext({
  createDoubleExposure: () => ({refresh:async()=>{},layout(){}}), DOUBLE_EXPOSURE_AVAILABLE:false, getNativeBridge:()=>null,
  doubleExposure:null,
  galleryRotationAnchor:null, mobileGallery:{}, galleryGrid:{},installGalleryRotationAnchor:()=>({}),
  state: {}, lookSelect: new SelectNode(), cameraLookSelect: new SelectNode(),
  document: {createElement: () => new SelectNode()},
  RANDOM_CAMERA_FILENAME: '__random__', NOMO_AES_KEY: new Uint8Array(),
  crypto: {subtle: {importKey: async () => 'key'}},
  loadFilterCatalog: async () => catalog,
  readStoredSelectedCamera: () => catalog[1].filename,
  writeStoredSelectedCamera: value => {saved = value;},
  syncCameraListSelection() {}, startAdaptiveShell() {}, scheduleNativePreviewRectUpdate() {}, getLiveViewAspect() {},
  setStatus() {}, syncIntensityControlState() {}, updateEffectControlState() {},
  updateMobileCameraState() {}, isMobileView: () => true, revealAppUi() {},
  queueMobileCameraAutostart() {autostarts++;},
  initializeCameraBrowser() {browsers++;}, initializeDeferredAssets() {deferred++;},
});
for (const name of ['populateFilterSelect', 'initializeApp']) {
  const start = app.indexOf(`function ${name}(`);
  const end = app.indexOf('\n}', start) + 2;
  vm.runInContext((name === 'initializeApp' ? 'async ' : '') + app.slice(start, end), startup);
}
await startup.initializeApp();
assert.equal(autostarts, 1, 'Catalog initialization reaches camera startup');
assert.equal(browsers, 1, 'Catalog initialization reaches Cameras/temporary-style setup');
assert.equal(deferred, 1, 'Catalog initialization reaches deferred assets');
assert.equal(startup.lookSelect.disabled, false);
assert.equal(startup.cameraLookSelect.disabled, false);
assert.equal(startup.cameraLookSelect.value, catalog[1].filename, 'Keep the saved shooting camera');
assert.equal(saved, catalog[1].filename);
const countOptions = node => node.children.reduce((count, child) => count + (child.children.length || 1), 0);
assert.equal(countOptions(startup.lookSelect), catalog.length);
assert.equal(countOptions(startup.cameraLookSelect), catalog.length + 1, 'Include Random Cam');
console.log('Shared Cameras integration passed: chooser routing, rating refresh, startup guards and removed hidden drawer work.');
