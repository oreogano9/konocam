import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";

const source = readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const functions = ["isGalleryLandscapeLayout", "renderMoreGalleryItemsIfNeeded"].map((name) => {
  const match = source.match(new RegExp(`(?:async )?function ${name}\\([^]*?\\n}`));
  assert.ok(match, name);
  return match[0];
}).join("\n");
let loads = 0;
const context = vm.createContext({
  state: { galleryRotationEnabled: true, galleryRenderedCount: 1 },
  window: { innerWidth: 621, innerHeight: 349 },
  mobileGallery: { scrollLeft: 0, clientWidth: 621, scrollWidth: 3000,
    scrollTop: 0, clientHeight: 349, scrollHeight: 349 },
  isMobileView: () => true,
  getGalleryVisibleItems: () => [{}],
  getGalleryVirtualTotal: () => 1,
  shouldVirtualizeGallery: () => false,
  loadMoreGalleryItems: async () => { loads++; return false; },
});
vm.runInContext(functions, context);
assert.equal(context.isGalleryLandscapeLayout(), true);
await context.renderMoreGalleryItemsIfNeeded();
assert.equal(loads, 0, "Horizontal gallery must not paginate using its short vertical extent");
context.mobileGallery.scrollLeft = 2200;
await context.renderMoreGalleryItemsIfNeeded();
assert.equal(loads, 1, "Load near the horizontal end");
context.window.innerWidth = 349;
context.window.innerHeight = 621;
context.mobileGallery.scrollHeight = 3000;
assert.equal(context.isGalleryLandscapeLayout(), false);
await context.renderMoreGalleryItemsIfNeeded();
assert.equal(loads, 1, "Portrait must use vertical distance");
context.mobileGallery.scrollTop = 2400;
await context.renderMoreGalleryItemsIfNeeded();
assert.equal(loads, 2, "Load near the portrait end");
context.window.innerWidth = 621;
context.window.innerHeight = 349;
context.state.galleryRotationEnabled = false;
assert.equal(context.isGalleryLandscapeLayout(), false);
console.log("Gallery rotation and axis-aware pagination tests passed.");
