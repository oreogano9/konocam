import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {cameraRenderOrder} from '../web/cameraBrowser.js';

const cams = ['camera-1', 'camera-2', 'camera-3', 'camera-4', 'camera-5'].map(filename => ({filename}));
const ids = list => list.map(camera => camera.filename);

// Helper: visible first (in displayed order), then displayed order, then any leftovers.
assert.deepEqual(ids(cameraRenderOrder(cams, ['camera-3', 'camera-1', 'camera-5', 'camera-2', 'camera-4'], [])),
  ['camera-3', 'camera-1', 'camera-5', 'camera-2', 'camera-4']);
assert.deepEqual(ids(cameraRenderOrder(cams, ['camera-3', 'camera-1', 'camera-5', 'camera-2', 'camera-4'], ['camera-2', 'camera-4'])),
  ['camera-2', 'camera-4', 'camera-3', 'camera-1', 'camera-5']);
assert.deepEqual(ids(cameraRenderOrder(cams, ['camera-2'], [])), ['camera-2', 'camera-1', 'camera-3', 'camera-4', 'camera-5'],
  'Cameras missing from the displayed order still render, after it');
assert.deepEqual(ids(cameraRenderOrder(cams, ['camera-9', 'camera-2'], ['camera-8'])), ['camera-2', 'camera-1', 'camera-3', 'camera-4', 'camera-5'],
  'Unknown ids are ignored');

// Shared fake timer loop: runs short timers only (expiry/backoff timers stay parked).
function timerHarness() {
  const timers = [];
  return {
    setTimeout: (fn, delay = 0) => { timers.push({fn, delay}); return timers.length; },
    clearTimeout() {},
    async drain(limit = 200) {
      for (let i = 0; i < limit; i++) {
        const index = timers.findIndex(timer => timer.delay < 1000);
        if (index < 0) return;
        const [timer] = timers.splice(index, 1);
        timer.fn(); // Not awaited: the loop itself waits on the next short timer.
        for (let j = 0; j < 10; j++) await new Promise(resolve => setImmediate(resolve)); // crypto digests resolve off the microtask queue
      }
    },
  };
}

// 1) Normal Cameras samples follow the browser's frozen order and re-check visibility between renders.
{
  const {createCameraSamples} = await import('../web/cameraSamples.js');
  const harness = timerHarness();
  const realSetTimeout = globalThis.setTimeout, realClear = globalThis.clearTimeout;
  globalThis.setTimeout = harness.setTimeout; globalThis.clearTimeout = harness.clearTimeout;
  globalThis.document = {hidden: false, addEventListener() {}};
  const data = new Map();
  for (const camera of cams) data.set(`kono-camera-sample-local:${camera.filename}`, 'a'.repeat(64));
  const storage = {getItem: key => data.get(key) ?? null, setItem: (key, value) => data.set(key, value), removeItem: key => data.delete(key)};
  let ordered = ['camera-4', 'camera-2', 'camera-5', 'camera-1', 'camera-3'];
  let visible = ['camera-4', 'camera-2'];
  const rendered = [];
  const bridge = {
    getCameraSample: async () => ({missing: true}),
    syncCameraSample: async () => ({synced: true}),
    renderCameraSample: async job => {
      rendered.push(job.camera);
      // Simulate scrolling after the second render: camera-3 is now on screen.
      if (rendered.length === 2) visible = ['camera-3'];
      // Ratings sync mid-session must not reorder a frozen open browser.
      if (rendered.length === 3) ordered = [...ordered];
      return {fileUrl: `file-${job.camera}`};
    },
  };
  const samples = createCameraSamples({
    storage, cameras: () => [...cams].reverse(),
    recipe: async camera => ({payload: {camera: camera.filename}, camera: camera.filename}),
    bridge: () => bridge, toUrl: url => url, safe: () => true, changed() {}, defaultSource() { throw new Error('unused'); },
    order: () => ordered, visible: () => visible,
  });
  samples.setActive(true);
  await harness.drain();
  assert.deepEqual(rendered, ['camera-4', 'camera-2', 'camera-3', 'camera-5', 'camera-1'],
    'Visible cameras first, then scroll target, then the rest in displayed order');
  // A cached sample is reused without another render.
  rendered.length = 0;
  samples.setActive(false); samples.setActive(true);
  await harness.drain();
  assert.deepEqual(rendered, [], 'Cached samples are not rendered again');
  samples.setActive(false);
  globalThis.setTimeout = realSetTimeout; globalThis.clearTimeout = realClear;
}

// 2) Temporary previews (Preview styles / SD) use the same order and reprioritize between renders.
{
  const harness = timerHarness();
  let ordered = ['camera-5', 'camera-1', 'camera-3', 'camera-2', 'camera-4'];
  let visible = ['camera-1', 'camera-3'];
  let callbacks;
  const context = {
    cameraRenderOrder,
    createCameraBrowser: options => { callbacks = options; let open = false; return {
      open() { open = true; options.onVisibility(true); }, close() { open = false; options.onVisibility(false); },
      isOpen: () => open, setOrientation() {}, refresh() {}, setNotice() {}, updateSample() {},
      getOrderedCameraIds: () => ordered, getVisibleCameraIds: () => visible,
    }; },
    hashSample: async value => value,
    document: {hidden: false, addEventListener() {}},
    Date: {now: () => 1000}, setTimeout: harness.setTimeout, clearTimeout: harness.clearTimeout, console,
  };
  vm.createContext(context);
  const source = fs.readFileSync(new URL('../web/stylePreviewBrowser.js', import.meta.url), 'utf8');
  vm.runInContext(source.replace(/^import .*\n/gm, '').replace('export function', 'function'), context);
  const rendered = [];
  const native = {
    cleanupStylePreviewSessions: async () => {}, setStylePreviewActivity: async () => {},
    createStylePreviewSession: async () => ({sessionId: 's', expiresAt: 1e12}),
    getStylePreview: async () => ({}),
    renderStylePreview: async config => {
      rendered.push(config.camera);
      if (rendered.length === 1) visible = ['camera-4'];
      return {fileUrl: `file-${config.camera}`};
    },
  };
  const viewer = context.createStylePreviewBrowser({
    getCameras: () => cams, getRating: () => 0, bridge: () => native, toUrl: x => x,
    recipe: async camera => ({camera: camera.filename}), source: async () => ({}),
    onPick() {}, onVisibility() {}, onClose() {},
  });
  await viewer.open({id: 'photo'});
  assert.ok(callbacks.previewOnly);
  await harness.drain();
  assert.deepEqual(rendered, ['camera-1', 'camera-4', 'camera-5', 'camera-3', 'camera-2'],
    'Preview styles: first visible, then newly scrolled-to, then displayed order');
}

console.log('Render order tests passed: shared helper, normal samples and temporary previews follow displayed order with scroll reprioritization and cache reuse.');
