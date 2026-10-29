import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const context = vm.createContext({});
for (const name of ['isFrameDisabledCamera', 'isFrameCroppedToPhotoCamera']) {
  const start = source.indexOf(`function ${name}(`);
  vm.runInContext(source.slice(start, source.indexOf('\n}', start) + 2), context);
}
const cameras = JSON.parse(fs.readFileSync(new URL('../web/nomo-cameras/cameras.json', import.meta.url)));
const rows = Array.isArray(cameras) ? cameras : cameras.cameras;
for (const id of [50, 51]) {
  const camera = rows.find(item => item.id === id);
  assert.equal(context.isFrameDisabledCamera(camera), false);
  assert.equal(context.isFrameCroppedToPhotoCamera(camera), false);
  for (const file of camera.overlayAssets.frame) {
    assert(fs.existsSync(new URL(`../web/nomo-cameras/${file}`, import.meta.url)));
  }
}
assert.equal(rows.find(item => item.id === 51).overlayAssets.frame.length, 6);
assert(source.includes('[22, 42, 48, 51].includes(filter?.id)'));
const native = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoImageProcessor.java', import.meta.url), 'utf8');
assert(native.includes('cameraId == 48 || cameraId == 51'));
assert(!native.includes('filterId == 50) {'));
assert(!native.includes('return filterId == 51;'));
console.log('620 B six-frame eligibility and Lunar stock/manual placement policies passed.');
