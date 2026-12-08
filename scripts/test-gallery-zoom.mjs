import assert from "node:assert/strict";
import fs from "node:fs";
import {zoomAround, clampPan, MAX_ZOOM} from "../web/galleryZoom.js";

// The point under the fingers stays put while zooming.
const start = {zoom: 1, x: 0, y: 0};
const z = zoomAround(start, 100, -50, 2);
assert.deepEqual(z, {zoom: 2, x: -100, y: 50});
assert.equal(zoomAround(start, 0, 0, 99).zoom, MAX_ZOOM);
assert.deepEqual(zoomAround({zoom: 2, x: 10, y: 0}, 0, 0, 0.2), {zoom: 1, x: 5, y: 0});
// Panning can't drag the photo past its edges, and zoom 1 snaps back to centre.
assert.deepEqual(clampPan({zoom: 2, x: 900, y: -900}, 400, 800), {zoom: 2, x: 200, y: -400});
assert.deepEqual(clampPan({zoom: 1, x: 30, y: 30}, 400, 800), {zoom: 1, x: 0, y: 0});

const app = fs.readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
assert.match(app, /if \(galleryZoom\?\.consumeClick\(\) \|\| galleryZoom\?\.isZoomed\(\)\) return;/, "Zoom gestures don't toggle photo-only view");
assert.match(app, /function showGalleryViewerItem\(item, options = \{\}\) \{\n  galleryZoom\?\.reset\(\);/, "A new photo opens unzoomed");
const css = fs.readFileSync(new URL("../web/styles.css", import.meta.url), "utf8");
assert.match(css, /#galleryViewerImage \{ touch-action: none;/);
console.log("Gallery zoom tests passed.");
