import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const read = path => fs.readFileSync(new URL('../' + path, import.meta.url), 'utf8');
for (const path of ['web/app.js', 'web/index.html', 'web/settingsPage.js', 'web/styles.css',
  'android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java']) {
  assert.doesNotMatch(read(path), /spektra/i, path);
}
assert.equal(fs.existsSync(new URL('../web/spektraGrain.js', import.meta.url)), false);
assert.match(read('scripts/prepare-android-assets.mjs'), /fs.rmSync\(excludedResources/);
const app = read('web/app.js');
assert.doesNotMatch(app, /importedEffects|importedEffectInputs/);
assert.match(app, /failedNativeCapture: true/, 'Keep durable native recovery; never take a second shot');
assert.match(app, /uploadGrainTexture\(output\)/, 'Keep normal KONO finishing');
assert.match(app, /nomoGrain/, 'Keep normal film grain');
assert.match(app, /singleUseLabEnabled/, 'Keep the independent lab route');
const start = app.indexOf('function isNativeFinalStackSaveEligible(');
const end = app.indexOf('function areNativeFinalStackEffectsSupported(', start);
assert.ok(start >= 0 && end > start);
const context = vm.createContext({
  state: {singleUseLabEnabled: false, filterMap: new Map([['custom', {custom: true}], ['stock', {id: 1}]])},
  RAINBOW_CAMERA_ID: 26, getNativePlatform: () => 'android',
  areNativeFinalStackEffectsSupported: () => true, isNativeFinalStackCameraSupported: () => true,
});
vm.runInContext(app.slice(start, end), context);
assert.equal(context.isNativeFinalStackSaveEligible('custom', {}, false), false);
assert.equal(context.isNativeFinalStackSaveEligible('custom', {}, true), true);
assert.equal(context.isNativeFinalStackSaveEligible('missing', {}, true), false);
assert.equal(context.isNativeFinalStackSaveEligible('stock', {}, false), true);
console.log('Spektra removal passed: no shipped hooks, normal grain, lab routing and capture recovery preserved.');
