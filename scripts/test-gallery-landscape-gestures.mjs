import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";

const source = readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const functions = ["handleGallerySwipeStart", "handleGallerySwipeMove", "handleGallerySwipeEnd"]
  .map(name => source.match(new RegExp(`function ${name}\\([^]*?\\n}`))[0]).join("\n");
let opens = 0;
const header = { style: {} };
const context = vm.createContext({
  cameraSamplePicker:null,galleryHoldMenu:null,
  document:{documentElement:{dataset:{galleryDisplayTurn:'90'}}},
  state: { gallerySwipe: {}, cameraActive: false },
  window: { innerHeight: 349, scrollY: 0 },
  mobileGallery: { scrollLeft: 0, scrollTop: 0, scrollWidth:2000,clientWidth:600, style: {}, querySelector: () => header },
  isMobileView: () => true, isGalleryLandscapeLayout: () => true,
  firstTouch: event => event.changedTouches[0], GALLERY_CAMERA_PREWARM_DISTANCE: 40,
  prepareCameraReturnFromGallery: () => {}, cancelPreparedCameraReturnFromGallery: () => {},
  openCameraFromGallery: () => { opens++; }, performance: { now: () => 0 },
});
vm.runInContext(functions, context);
function drag(dx, dy, rail = false, type = "touchend") {
  const target = { closest: selector => selector === ".mobile-gallery__header" && rail };
  context.handleGallerySwipeStart({ target, changedTouches: [{ identifier: 1, clientX: 200, clientY: 50 }] });
  context.handleGallerySwipeMove({ changedTouches: [{ identifier: 1, clientX: 200 + dx, clientY: 50 + dy }], preventDefault() {} });
  context.handleGallerySwipeEnd({ type });
}
drag(0, 90); assert.equal(opens, 1, "Downward pull returns to camera");
drag(-90, 0); assert.equal(opens, 1, "Photos retain native horizontal scrolling");
drag(90, 0, true); assert.equal(opens, 2, "Right pull from title at start returns");
context.mobileGallery.scrollLeft = 300;
drag(90, 0, true); assert.equal(opens, 2, "Right pull away from start must not exit");
drag(0, 90, false, "touchcancel"); assert.equal(opens, 2, "Cancellation must not exit");
context.state.gallerySelectionMode = true;
drag(0, 90); assert.equal(opens, 2, "Selection is not a camera gesture");
context.state.gallerySelectionMode=false;
context.document.documentElement.dataset.galleryDisplayTurn='270';
context.mobileGallery.scrollLeft=1400;
drag(-90,0,true);assert.equal(opens,3,'Reverse landscape pulls left from its right-hand leading edge');
context.mobileGallery.scrollLeft=300;
drag(-90,0,true);assert.equal(opens,3,'Reverse landscape scrolling away from the leading edge stays in gallery');
const css=readFileSync(new URL('../web/styles.css',import.meta.url),'utf8');
assert.match(css,/#mobileGallery \.mobile-gallery__title \{[^}]*display:grid/);
assert.match(css,/#mobileGallery #galleryCloudSyncProgress \{\s*position:static/,'Status occupies its own row below the heading');
console.log("Landscape gallery gesture tests passed.");
