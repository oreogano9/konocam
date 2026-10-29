import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import vm from "node:vm";

const source = readFileSync(new URL("../web/app.js", import.meta.url), "utf8");
const helper = source.match(/async function settleCameraOrientationBeforeReturn\([^]*?\n}/)[0];

async function runScenario(update) {
  let now = 0;
  const events = [];
  const state = { cameraOrientationSettleToken: 0, galleryOrientationRequested: true };
  const classes = new Set();
  const document = { visibilityState: "visible", body: { classList: {
    add: name => classes.add(name), remove: name => classes.delete(name),
  } } };
  const window = { innerWidth: 621, innerHeight: 349,
    setTimeout(resolve, ms) { now += ms; update({ now, state, document, window }); resolve(); } };
  const context = vm.createContext({ state, document, window,
    performance: { now: () => now },
    clearCameraGalleryStopTimer() {},
    syncGalleryOrientation() { events.push({ type: "orientation", at: now, gallery: state.galleryOrientationRequested }); },
    debugEvent(name, details) { events.push({ type: name, ...details }); },
    resyncNativeCameraPreview() { events.push({ type: "geometry", at: now }); },
    openCameraFromGallery() { events.push({ type: "reveal", at: now, covered: classes.has("gallery-return-rotated") }); },
  });
  vm.runInContext(helper, context);
  await context.settleCameraOrientationBeforeReturn({ reason: "test" });
  return { events, state };
}

const normal = await runScenario(({ now, window }) => {
  if (now >= 50) { window.innerWidth = 349; window.innerHeight = now < 100 ? 597 : 621; }
});
assert.equal(normal.events[0].gallery, false);
assert.equal(normal.events.find(e => e.type === "reveal").at, 200,
  "Reveal waits for final viewport dimensions, including a second resize");
assert.equal(normal.events.filter(e => e.type === "reveal").length, 1);
assert.equal(normal.events.find(e => e.type === "reveal").covered, true,
  "Rotated gallery contents stay covered through the reveal");
assert.equal(normal.state.cameraOrientationSettling, false);

const background = await runScenario(({ now, document }) => { if (now >= 50) document.visibilityState = "hidden"; });
assert.ok(!background.events.some(e => e.type === "reveal"), "Backgrounding cancels the reveal");

const cancelled = await runScenario(({ now, state }) => { if (now === 50) state.cameraOrientationSettleToken++; });
assert.ok(!cancelled.events.some(e => e.type === "reveal"), "An obsolete transition cannot reopen the camera");

const timeout = await runScenario(() => {});
assert.ok(!timeout.events.some(e => e.type === "reveal"), "Failed rotation never reveals mismatched camera geometry");
assert.equal(timeout.state.galleryOrientationRequested, true, "Failed rotation restores usable gallery orientation");
console.log("Camera handoff resize, background, cancellation, and timeout scenarios passed.");
