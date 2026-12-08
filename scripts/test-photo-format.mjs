import assert from "node:assert/strict";
import fs from "node:fs";

const html = fs.readFileSync(new URL("../web/index.html", import.meta.url), "utf8");
const app = fs.readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const css = fs.readFileSync(new URL("../web/styles.css", import.meta.url), "utf8");
const plugin = fs.readFileSync(new URL("../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java", import.meta.url), "utf8");

const rail = html.slice(html.indexOf('class="viewfinder-left-controls"'), html.indexOf("</div>", html.indexOf('class="viewfinder-left-controls"')));
assert.ok(rail.indexOf('id="viewfinderQualityButton"') > rail.indexOf('id="viewfinderVideoButton"'), "Format toggle sits right after video on the left rail");
assert.match(css, /body\.edge-viewfinder #viewfinderQualityButton \{ grid-column: 1; grid-row: 5; \}/, "Landscape: under the video button");

assert.match(app, /const PHOTO_FORMATS = \["jpeg", "raw", "both"\];/);
assert.equal(app.split('raw: state.photoFormat !== "jpeg", rawKeepJpeg: state.photoFormat === "both", standingFocus: standingFocusMode()').length - 1, 3,
  "Camera start and both stack captures send the format");
assert.match(plugin, /setRawMode\(!pair && call\.getBoolean\("raw", false\)\)/, "Double exposure never shoots RAW");
assert.match(plugin, /KonoRawDeveloper\.developIfPresent\(pendingCapture\.rawFile\)/, "RAW develops before the photo is read");
assert.match(plugin, /createJpegTwin\(pendingCapture, payload\)/, "JPG+RAW keeps the camera JPEG as its own photo");
console.log("Photo format tests passed.");
