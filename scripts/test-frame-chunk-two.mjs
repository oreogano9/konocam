import assert from 'node:assert/strict';
import fs from 'node:fs';
import {buildOverlayCatalog} from '../web/overlayCatalog.js';

const cameras = JSON.parse(fs.readFileSync(new URL('../web/nomo-cameras/cameras.json', import.meta.url)));
const catalog = buildOverlayCatalog(cameras);
for (const id of [46, 49]) {
  const camera = cameras.find(camera => camera.id === id);
  const frame = camera.filters.find(effect => effect.type === 'Frame');
  assert.equal(frame.params.name.split('|').length, 1);
  assert.equal(camera.overlayAssets.frame.length, 1);
  assert.equal(catalog.filter(entry => entry.sourceCamera === camera.filename && entry.role === 'frame').length, 1);
  assert(!frame.params.mirrorrandom, 'Do not invent randomized transforms');
}
const ins = cameras.find(camera => camera.id === 46);
assert.equal(ins.overlayAssets.water.length, 1);
assert.equal(ins.filters.find(effect => effect.type === 'Water').params.name, 'process-020-water');
const mcd = cameras.find(camera => camera.id === 49);
assert(mcd.filters.some(effect => effect.params.name === 'faddon-box'));
assert(!(mcd.overlayAssets.blend ?? []).some(asset => asset.includes('faddon-box')));
console.log('INS 70 and McDonald’s singleton artwork verified; missing faddon-box explicitly tracked.');
