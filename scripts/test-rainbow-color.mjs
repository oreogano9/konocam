import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { selectRainbowColorIndex, applyRainbowSoftLight } from '../web/rainbowColor.js';
const source = readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const context = vm.createContext({ Date, state: { overlaySelections: { rainbowFallback: 2 } } });
function fixture(rgb) {
  const image = new Uint8Array(100 * 100 * 4);
  for (let offset = 0; offset < image.length; offset += 4) image.set([...rgb, 255], offset);
  return image;
}
for (const [rgb, expected] of [[[127,31,116],6], [[80,20,40],6], [[128,128,128],2], [[250,189,36],1], [[205,45,32],0]]) {
  assert.equal(selectRainbowColorIndex(fixture(rgb),100,100,2), expected, `RGB ${rgb}`);
}
for (const size of [6,7]) {
  const image = fixture([128,128,128]);
  for (let y = 47; y < 47 + size; y++) for (let x = 47; x < 47 + size; x++) image.set([250,189,36,255], (y*100+x)*4);
  assert.equal(selectRainbowColorIndex(image,100,100,2),1, `Yellow patch ${size}`);
}
assert.ok(Math.abs(applyRainbowSoftLight(.5,.2,.3)-.455)<1e-12);
const storage = new Map();
context.localStorage = {getItem: (key) => storage.get(key) ?? null, setItem: (key,value) => storage.set(key,value)};
vm.runInContext(source.match(/function nextRainbowFallbackColor\([^]*?\n\}/)[0], context);
const draws = Array.from({length: 70}, () => context.nextRainbowFallbackColor());
assert.equal(draws[0], new Date().getDay());
for (let offset = 0; offset < draws.length; offset += 7) {
  assert.equal(new Set(draws.slice(offset, offset + 7)).size,7,'Each bag contains every color once');
}
for (let index = 1; index < draws.length; index++) assert.notEqual(draws[index],draws[index-1]);
storage.set('kono-rainbow-color-pool',JSON.stringify([4,2,6]));
assert.equal(context.nextRainbowFallbackColor(),4,'Resume the persisted bag');
assert.deepEqual(JSON.parse(storage.get('kono-rainbow-color-pool')),[2,6]);
console.log('Rainbow original-equation color fixtures passed.');
