import assert from 'node:assert/strict';
import fs from 'node:fs';
import {buildOverlayCatalog} from '../web/overlayCatalog.js';
import {isFrameArtwork, readFrameFavorites, FRAME_FAVORITES_KEY} from '../web/overlayBrowser.js';

const cameras = JSON.parse(fs.readFileSync(new URL('../web/nomo-cameras/cameras.json', import.meta.url)));
const frames = buildOverlayCatalog(cameras).filter(isFrameArtwork);
assert.equal(frames.filter(entry => entry.sourceCamera === 'camera-48').length, 4);
assert.equal(frames.filter(entry => entry.sourceCamera === 'camera-51').length, 6);
assert(frames.every(entry => ['frame', 'blend'].includes(entry.role)));
for (const role of ['grain', 'dust', 'leak', 'water', 'vignette']) {
  assert(!isFrameArtwork({role, name:'frame-010'}));
}
assert(!isFrameArtwork({role:'blend',name:'tv-background'}));
const source = fs.readFileSync(new URL('../web/overlayBrowser.js', import.meta.url), 'utf8');
assert(!source.includes("createElement('input')"));
assert(source.includes("title.textContent = 'Frames'"));
assert(source.includes("card('none','None')"));
assert(!source.includes('Show more'));
assert(!source.includes('entries.slice('));
assert.deepEqual([...readFrameFavorites({getItem:()=>JSON.stringify([frames[0].id,'missing',frames[0].id])},frames)],[frames[0].id]);
assert.equal(readFrameFavorites({getItem:()=>'{bad'},frames).size,0);
assert.equal(readFrameFavorites({getItem:()=>'{"bad":true}'},frames).size,0);
assert.equal(FRAME_FAVORITES_KEY,'kono-favorite-frames');
console.log(`Frames-only picker passed (${frames.length} frames); 135 P retained, textures excluded, no search.`);
