import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const start = source.indexOf('function syncNativeLevelGuide()');
const fn = source.slice(start, source.indexOf('\n}', start) + 2);
for (const asyncHandle of [false, true]) {
  let calls = 0;
  const handle = { remove: async () => {} };
  const bridge = {
    addListener: () => asyncHandle ? Promise.resolve(handle) : handle,
    startLevelGuide: async options => { assert.equal(options.visualEnabled, true); calls++; },
    stopLevelGuide: async () => {},
  };
  const context = vm.createContext({
    quickCameraSettings:null,
    Promise, console, getNativeBridge: () => bridge, isMobileView: () => true,
    document: { hidden: false }, visualLevelGuide: { hidden: true },
    state: { visualLevelEnabled: true, viewfinderExpanded: true, cameraActive: true,
      cameraGalleryDeferred: false, levelGuideEnabled: false, levelGuideActive: false },
    levelGuideConfig: '', visualLevelListener: undefined, setStatus: () => {},
  });
  vm.runInContext(fn + '\nsyncNativeLevelGuide();', context);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(calls, 1, `Sensor must start with ${asyncHandle ? 'Promise' : 'synchronous'} listener handle`);
}
console.log('Visual guide starts with both Android listener handle shapes.');
