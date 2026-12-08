import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {clampCameraRating, sortCameraBrowserCameras, cameraRatingFromDrag,
  cameraRatingPopupPosition, cameraBrowserOrientation, cameraBrowserKey, cameraBrowserPointerDelta,
  cameraBrowserTrack, cameraBrowserCell, cameraBrowserGeometry} from '../web/cameraBrowser.js';

assert.equal(clampCameraRating(-4), 0);
assert.equal(clampCameraRating(8), 3);
assert.equal(clampCameraRating('2'), 2);
assert.equal(clampCameraRating(NaN), 0);
assert.equal(cameraBrowserKey({filename: 'camera-5', id: 5}), 'camera-5');
assert.equal(cameraBrowserKey({id: 5}), '5');

const cameras = [
  {filename: 'z', id: 20, name: 'Zebra'},
  {filename: 'b', id: 3, name: 'Alpha'},
  {filename: 'a', id: 2, name: 'alpha'},
  {filename: 'c', id: 4, name: 'Camera 10'},
  {filename: 'd', id: 5, name: 'Camera 2'},
];
const ratings = {z: 3, a: 1, b: 1};
const original = [...cameras];
const ordered = sortCameraBrowserCameras(cameras, filename => ratings[filename]);
assert.deepEqual(ordered.map(camera => camera.filename), ['z', 'a', 'b', 'd', 'c']);
assert.deepEqual(cameras, original, 'Sorting does not mutate camera mode order');
ratings.c = 3;
assert.deepEqual(ordered.map(camera => camera.filename), ['z', 'a', 'b', 'd', 'c'], 'An existing ordering is frozen');
assert.deepEqual(sortCameraBrowserCameras(cameras, filename => ratings[filename]).map(camera => camera.filename), ['c', 'z', 'a', 'b', 'd']);

for (let initial = 0; initial <= 3; initial++) {
  assert.equal(cameraRatingFromDrag(100, 100, initial), initial, 'A stationary hold preserves rating');
  assert.equal(cameraRatingFromDrag(100, 90, initial), initial, 'Small jitter preserves rating');
  assert.equal(cameraRatingFromDrag(100, 62, initial), Math.min(3, initial + 1));
  assert.equal(cameraRatingFromDrag(100, 138, initial), Math.max(0, initial - 1));
  assert.equal(cameraRatingFromDrag(100, -500, initial), 3);
  assert.equal(cameraRatingFromDrag(100, 500, initial), 0);
}
assert.equal(cameraRatingFromDrag(NaN, 100, 2), 2);
assert.equal(cameraRatingFromDrag(100, 0, 2, 0), 2);
for (const [x, y] of [[0, 0], [349, 597], [175, 299]]) {
  const result = cameraRatingPopupPosition(x, y, 349, 597);
  assert.ok(result.pillX >= 8 && result.pillX + 44 <= 341);
  assert.ok(result.pillY >= 8 && result.pillY + 168 <= 589);
  assert.ok(result.imageX >= 8 && result.imageX + 48 <= 341);
  assert.ok(result.imageY >= 8 && result.imageY + 48 <= 589);
}
assert.equal(cameraBrowserOrientation(270, 0), -90);
assert.equal(cameraBrowserOrientation(0, 270), 360, 'Rotation uses the shortest path across zero');
assert.equal(cameraBrowserOrientation(90, 0), 90);
assert.equal(cameraBrowserOrientation(undefined, 90), 90);
for (const angle of [0, 90, 180, 270]) {
  const track = cameraBrowserTrack(angle);
  assert.equal(track.direction, 'column-reverse');
  assert.equal(track.vertical, true, 'Every orientation browses downward with native reverse-column scrolling');
  assert.equal(track.sign, -1);
  assert.equal(new Set([0, 1, 2, 3].map(index => cameraBrowserCell(index, angle).join(','))).size, 4);
  for (let index = 0; index < 12; index++) {
    assert.deepEqual(cameraBrowserCell(index, angle), [1 - index % 2, Math.floor(index / 2)]);
  }
  const radians = angle * Math.PI / 180;
  const local = cameraBrowserPointerDelta(100 * Math.cos(radians), 100 * Math.sin(radians), angle);
  assert.ok(Math.abs(local.x - 100) < 1e-8, `Horizontal swipe maps correctly at ${angle}`);
  assert.ok(Math.abs(local.y) < 1e-8);
  const vertical = cameraBrowserPointerDelta(-50 * Math.sin(radians), 50 * Math.cos(radians), angle);
  assert.ok(Math.abs(vertical.x) < 1e-8);
  assert.ok(Math.abs(vertical.y - 50) < 1e-8);
}

const source = await readFile(fileURLToPath(new URL('../web/cameraBrowser.js', import.meta.url)), 'utf8');
const css = await readFile(fileURLToPath(new URL('../web/cameraBrowser.css', import.meta.url)), 'utf8');
assert.ok(source.includes('const HOLD_MS = 450;'));
assert.ok(source.includes('const MOVE_LIMIT = 10;'));
assert.ok(source.includes('gesture.reverseDistance >= 60'));
assert.ok(source.includes("getSample = () => null"));
assert.ok(source.includes('getSample(key)'), 'Sample callback uses a filename');
assert.ok(source.includes('await onRate(cameraBrowserKey(camera),'), 'Rating callback uses a filename');
assert.ok(source.includes("if (imageActive && !popup.hapticDone)"), 'Haptic is once per hold');
assert.ok(css.includes('grid-auto-rows: var(--camera-content-height)'));
assert.ok(!source.includes('camera-browser__page'), 'Partial pages cannot introduce empty viewport gaps');
assert.ok(source.includes('dy < -10 && Math.abs(dy) > Math.abs(dx)'), 'Return swipe is upward');
assert.ok(css.includes('outline: none;'), 'Dialog does not show a touch focus outline');
assert.ok(!/camera-browser__(header|heading|close)\b/.test(source + css), 'Removed header has no detached nodes, styles or handlers');
assert.ok(source.includes("dialog.addEventListener('cancel'"), 'Native dialog dismissal remains available');
assert.ok(source.includes("if (event.key === 'Escape')"), 'Keyboard dismissal remains available');
const temporaryBrowser = await readFile(new URL('../web/stylePreviewBrowser.js', import.meta.url), 'utf8');
assert.match(temporaryBrowser, /import \{createCameraBrowser,cameraRenderOrder\} from '\.\/cameraBrowser.js'/, 'Photo previews share the exact Cameras scaffold and render order');
assert.match(temporaryBrowser, /createCameraBrowser\(\{\s*previewOnly:true/, 'Photo previews reuse the shared browser instead of a copy');
const nativeBridge = await readFile(new URL('../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java', import.meta.url), 'utf8');
assert.match(nativeBridge, /createOneShot\(65, 255\)/, 'Strong zoom/wake feedback');
assert.match(nativeBridge, /put\("announce", true\)/, 'Wake announces the current zoom rather than changing it');
assert.ok(!nativeBridge.includes('screenSleepFeedback'), 'Sleep vibration is removed');
assert.ok(css.includes('grid-template-columns: repeat(var(--camera-columns, 2)'));
for (const turn of [1,3]) {
  const g = cameraBrowserGeometry(460,834,10,turn);
  assert.equal(g.height / g.width, 4 / 3);
  assert.ok(3 * g.height + 20 <= 834.01 && 2 * g.width + 10 <= 460.01);
  assert.equal(g.photoAngle, turn === 1 ? 90 : -90);
}
const wide = cameraBrowserGeometry(834,460,10,0);
assert.equal(wide.columns,3);
assert.equal(wide.width / wide.height,4/3);
assert.ok(2 * wide.height + 10 <= 460);
assert.ok(source.includes('previewOnly = false'));
assert.ok(source.includes("'Select to preview.'"));
assert.ok(source.includes('if (edge || previewOnly) return;'));
assert.ok(source.includes('reverse: atStart'), 'Upward return is available over cards at the starting boundary');
assert.ok(source.includes("dialog.addEventListener('touchend'"), 'Boundary return survives native pointer cancellation');
assert.ok(source.includes('setNotice(text)'));
assert.ok(source.includes('getVisibleCameraIds()'));
assert.ok(!source.includes('function coast('), 'Scrolling uses native inertia');
assert.ok(!css.includes('camera-browser--manual-scroll'));
assert.ok(source.includes('if (!dialog.open) return;\n    if (pageExtent)'), 'Hidden dialogs cannot overwrite the saved scroll anchor');
assert.ok(source.includes('function close() { rememberPosition();'), 'Closing records position before hiding layout');
assert.ok(source.includes('status.textContent = notice;'), 'Opening retains caller notice');
assert.ok(css.includes('touch-action: var(--camera-browser-pan, pan-x)'), 'Cards inherit the native orientation axis');
assert.ok(css.includes('object-fit: cover'));
assert.ok(css.includes('object-fit: contain'));
assert.ok(!/saveGalleryBlob|writeGalleryItem|localStorage|fetch\(/.test(source), 'UI performs no persistence or processing');
console.log('Camera browser pure tests passed: sorting, ratings, popup bounds, orientation, and UI invariants.');
