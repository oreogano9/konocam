import assert from "node:assert/strict";
import vm from "node:vm";
import { readFile } from "node:fs/promises";

const [html, app, nativeBridge] = await Promise.all([
  readFile(new URL("../web/index.html", import.meta.url), "utf8"),
  readFile(new URL("../web/app.js", import.meta.url), "utf8"),
  readFile(new URL("../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java", import.meta.url), "utf8"),
]);

assert.match(html, /id="galleryImportInput"[^>]*multiple/);
assert.match(app, /async function importGalleryPhotos\(files\)/);
assert.match(app, /filterFilename = cameraLookSelect\.value \|\| lookSelect\.value/);
assert.match(app, /originalFileUrl/);
assert.match(app, /skipPhotosExport: true/);
assert.match(app, /insertGalleryItemAtFront\(normalizeNativeGalleryItem\(result\.item\)\)/);
assert.match(nativeBridge, /!call\.getBoolean\("skipPhotosExport", false\)/);
assert.match(nativeBridge, /result\.data, input, call\.getString\("filename"\)/);

assert.match(html, /accept="[^"]*\.dng[^"]*\.nef/);
assert.match(app, /nativeBridge\.decodeRawPhoto/);
assert.match(app, /decodeBlobToImage\(source\)/);
assert.match(nativeBridge, /KonoRawDecoder\.decode/);
const rawFunction=app.match(/function isCameraRawFile\(file\) \{[\s\S]*?\n\}/)?.[0];
assert.ok(rawFunction);
const isRaw=vm.runInNewContext(`(${rawFunction})`);
for (const name of ["photo.DNG","photo.nef","photo.cr3","photo.ARW","photo.raf"]) {
  assert.equal(isRaw({name,type:"application/octet-stream"}),true);
}
for (const name of ["photo.jpg","photo.png","not-a-photo.exe"]) assert.equal(isRaw({name}),false);

console.log("Gallery import invariants and RAW format detection passed.");
