import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const source = readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const fn = source.match(/function overlayImagesForEffect\(images, effect\) \{[^]*?\n\}/)?.[0];
assert.ok(fn, 'Named overlay selection must exist');
const context = vm.createContext({});
vm.runInContext(fn, context);
const images = ['tv-image-transparent.png', 'tv-image-noise.jpg', 'tv-background.png'].map((name) => ({ src: `https://localhost/Skin47/${name}` }));
const select = (name) => Array.from(context.overlayImagesForEffect(images, { params: { name } }));
assert.deepEqual(select('tv-image-noise'), [images[1]]);
assert.deepEqual(select('TV-BACKGROUND|tv-image-transparent.png'), [images[2], images[0]]);
assert.deepEqual(select('missing-artwork'), []);
assert.deepEqual(select(''), images);
const supported = source.match(/function isNativeFinalStackCameraSupported\(filter\) \{[^]*?\n\}/)?.[0];
assert.ok(!supported.includes('context.canvas'), 'Native eligibility must not depend on a canvas context');
const composite = source.match(/function compositeCameraStackOverlays\(context, cameraOverlays\) \{[^]*?\n\}/)?.[0];
assert.ok(composite.includes('effect.params?.only'), 'Photo artwork must respect portrait/landscape restrictions');
for (const name of ['cameraEffectAlpha', 'parseFrameRegion']) {
  vm.runInContext(source.match(new RegExp(`function ${name}\\([^]*?\\n\\}`))[0], context);
}
assert.equal(context.cameraEffectAlpha({ type: 'Blend', value: 1, params: {} }), 1);
assert.equal(context.cameraEffectAlpha({ type: 'Blend', value: .6, params: { mode: 'multiply' } }), .6);
assert.equal(context.cameraEffectAlpha({ type: 'Blend', value: null, params: {} }), 1);
assert.equal(context.cameraEffectAlpha({ type: 'Water', value: 6 }), .6);
assert.equal(context.cameraEffectAlpha({ type: 'Frame', value: 1 }), 1);
for (const [region, expected] of [
  ['1344|139|147|2016|208|405', [139/1344,208/2016,1058/1344,1403/2016]],
  ['4032|235|230|3024|175|175', [235/4032,175/3024,3567/4032,2674/3024]],
  ['2000|101|110|2956|87|264', [101/2000,87/2956,1789/2000,2605/2956]],
]) {
  const actual = context.parseFrameRegion(region);
  assert.deepEqual([actual.left, actual.top, actual.width, actual.height], expected);
}
console.log('Named NOMO overlay selection tests passed.');
