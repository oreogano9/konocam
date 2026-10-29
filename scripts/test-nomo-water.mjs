import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const blend = (b, o, a = 1) => b + a * (b*b + 2*o*b*(1-b) - b);
for (const b of [0, .1, .5, .9, 1]) {
  assert.ok(Math.abs(blend(b, .5) - b) < 1e-12);
  assert.equal(blend(b, .8, 0), b);
}
assert.equal(blend(0, .6), 0);
assert.equal(blend(1, .6), 1);
assert.ok(blend(.2, .6) < .24);
const native = readFileSync('android/app/src/main/java/com/konocam/app/KonoImageProcessor.java', 'utf8');
assert.match(native, /waterPaths, effect, "nomo-soft-light"/);
assert.match(native, /effectAlpha\(effect\), "nomo-soft-light", false/);
const gpu = readFileSync('android/app/src/main/java/com/konocam/app/KonoGpuProcessor.java', 'utf8');
assert.match(gpu, /base \* base \+ 2\.0 \* overlay \* base \* \(1\.0 - base\)/);
assert.match(readFileSync('web/app.js', 'utf8'), /cameraOverlays.water, effect, "nomo-soft-light"/);
console.log('NOMO Water blend regression checks passed.');
