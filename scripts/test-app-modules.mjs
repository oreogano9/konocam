import {spawnSync} from 'node:child_process';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const tests = [
  'test-app-module-boundaries', 'test-preferences', 'test-web-renderer',
  'test-cloud-progress-recovery', 'test-rainbow-color', 'test-rainbow-route',
  'test-startup-orientation', 'test-camera-browser-integration',
  'test-camera-browser', 'test-preview-refinement', 'check-camera-gallery-transitions', 'test-capture-pipeline',
  'test-gallery-save-races', 'test-gallery-rotation-anchor', 'test-settings-sync',
  'test-photo-favorite-sync', 'test-ui-cleanup', 'test-gallery-import',
  'test-zoom-haptics', 'test-gallery-landscape-gestures', 'test-gallery-capture-transition', 'test-fullscreen-viewfinder', 'test-video-mode', 'test-minimal-shell',
  'test-single-use-lab-route', 'test-camera-sample-reuse', 'test-camera-sample-races', 'test-render-order',
  'test-spektra-removal',
  'test-double-exposure',
  'test-gallery-order', 'test-nearby-sync',
  'test-quick-camera-settings', 'test-gallery-hold-menu',
  'test-gallery-frame-recipe', 'test-gallery-frame-render', 'test-sd-card-browser', 'test-sd-card-watcher',
];
for (const test of tests) {
  const result = spawnSync(process.execPath, [`scripts/${test}.mjs`], {cwd:root, stdio:'inherit'});
  if (result.error) throw result.error;
  if (result.status !== 0) process.exit(result.status || 1);
}
console.log(`${tests.length} application module regression scripts passed.`);
