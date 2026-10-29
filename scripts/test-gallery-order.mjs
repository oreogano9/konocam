import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { compareGalleryItems, galleryItemOffset } from '../web/galleryOrder.js';

const source = readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const state = {
  galleryItems: [
    { id: 'legacy-new', createdAt: 400, galleryOffset: null },
    { id: 'native-new', createdAt: 300, galleryOffset: 0 },
  ],
  nativeGalleryOffset: 1,
};
const context = vm.createContext({ state, compareGalleryItems, galleryItemOffset });
for (const name of ['appendUniqueGalleryItems', 'updateGalleryWindowOffsetsFromItems']) {
  vm.runInContext(source.match(new RegExp(`function ${name}\\([^]*?\\n\\}`))[0], context);
}
context.appendUniqueGalleryItems([
  { id: 'cloud-older', createdAt: 200, galleryOffset: 1 },
  { id: 'cloud-oldest', createdAt: 100, galleryOffset: 2 },
]);
assert.deepEqual(state.galleryItems.map(x => x.id), ['legacy-new', 'native-new', 'cloud-older', 'cloud-oldest']);
assert.equal(state.galleryWindowStartOffset, 0);
assert.equal(state.nativeGalleryOffset, 3);
assert.equal(context.appendUniqueGalleryItems([{ id: 'cloud-older', createdAt: 200, galleryOffset: 1 }]), 0);
const tied = [{ id: 'b', createdAt: 100 }, { id: 'a', createdAt: 100 }];
assert.deepEqual(tied.sort(compareGalleryItems).map(x => x.id), ['a', 'b']);
assert.deepEqual(tied.reverse().sort(compareGalleryItems).map(x => x.id), ['a', 'b']);
for (const galleryOffset of [null, undefined, '', -1, 1.5]) assert.equal(galleryItemOffset({ galleryOffset }), null);
assert.equal(galleryItemOffset({ galleryOffset: '0' }), 0);
assert.equal(compareGalleryItems({ id: 'unknown' }, { id: 'dated', createdAt: 100 }) > 0, true);
const phoneA=[{id:'b',createdAt:900,orderAt:100},{id:'a',createdAt:200,orderAt:100},{id:'c',createdAt:1,orderAt:300}];
const phoneB=[{id:'a',createdAt:5000,orderAt:100},{id:'c',createdAt:8000,orderAt:300},{id:'b',createdAt:10,orderAt:100}];
assert.deepEqual(phoneA.sort(compareGalleryItems).map(x=>x.id),['c','a','b']);
assert.deepEqual(phoneB.sort(compareGalleryItems).map(x=>x.id),['c','a','b'],'Transfer timing cannot change the shared gallery order');
const captureTimes=[{id:'b',capturedAt:100,orderAt:900},{id:'a',capturedAt:100,orderAt:800},{id:'c',capturedAt:300,orderAt:1}];
assert.deepEqual(captureTimes.sort(compareGalleryItems).map(x=>x.id),['c','a','b'],'Capture time outranks processing or download time');
console.log('Gallery chronology, paging, missing offsets and equal-date ordering passed.');
