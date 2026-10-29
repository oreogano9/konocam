import assert from "node:assert/strict";
import { readFile, stat } from "node:fs/promises";
import {readStoredSingleUseLab, writeStoredSingleUseLab} from '../web/preferences.js';

const root = new URL("../", import.meta.url);
const [html, app, bridge, processor, film, lutInfo] = await Promise.all([
  readFile(new URL("web/index.html", root), "utf8"),
  readFile(new URL("web/app.js", root), "utf8"),
  readFile(new URL("android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java", root), "utf8"),
  readFile(new URL("android/app/src/main/java/com/konocam/app/KonoImageProcessor.java", root), "utf8"),
  readFile(new URL("android/app/src/main/java/com/konocam/app/KonoFilmResponse.java", root), "utf8"),
  stat(new URL("android/app/src/main/assets/single-use-lab/pro-400h-32.rgb", root)),
]);

assert.match(html, /id="singleUseLabToggle"[^>]*type="checkbox"/);
globalThis.window = {localStorage: {
  getItem(key) {assert.equal(key, 'kono-single-use-lab-processing'); return '1';},
  setItem(key, value) {assert.equal(key, 'kono-single-use-lab-processing'); assert.equal(value, '0');},
}};
assert.equal(readStoredSingleUseLab(), true);
writeStoredSingleUseLab(false);
delete globalThis.window;
assert.match(app, /singleUseLabEnabled: state\.singleUseLabEnabled/);
assert.match(app, /singleUseLab: !filter\.doubleExposureRecipe && Boolean\(singleUseLabEnabled\)/);
assert.match(bridge, /single-use-lab\/pro-400h-32\.rgb/);
assert.match(bridge, /SPK - PRO 400H/);
assert.match(processor, /opengles2-single-use-lab-pro400h/);
assert.match(film, /new KonoFilmResponse\(0, 0, 0, 2\.50f, 3\.40f, \.86f, false, true\)/);
assert.equal(lutInfo.size, 32 * 32 * 32 * 3);

console.log("Single Use Lab route invariants ok (9 checks).");
