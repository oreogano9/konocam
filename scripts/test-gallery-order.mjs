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
for (const name of ['appendUniqueGalleryItems', 'mergeLatestNativeGalleryItems', 'updateGalleryWindowOffsetsFromItems']) {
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
const stale = {id:'cloud-older',source:'native',createdAt:200,galleryOffset:1,fileUrl:'file:old.jpg'};
const updated = {...stale, fileUrl:'file:current.jpg'};
state.galleryItems[2] = stale;
assert.equal(context.mergeLatestNativeGalleryItems([updated]),0,'Replacing a synced asset does not move the paging cursor');
assert.equal(state.galleryItems.filter(item => item.id === stale.id).length,1);
assert.equal(state.galleryItems[2].fileUrl,updated.fileUrl);
assert.equal(state.nativeGalleryOffset,3);
assert.equal(context.mergeLatestNativeGalleryItems([{...updated,id:'new',fileUrl:'file:new.jpg',createdAt:500,galleryOffset:0}]),1);

const reopened = [];
let currentRead, calls = 0, closed = 0;
Object.assign(context, {
  getNativeBridge:()=>({getGalleryItemForViewer:({id})=>{calls++;assert.equal(id,stale.id);return currentRead;}}),
  normalizeNativeGalleryItem:item=>item,
  galleryViewer:{classList:{contains:name=>name==='is-photo-only'}},
  openGalleryItem:async(item, options)=>reopened.push([item,options]),
  debugEvent(){}, requestGalleryRender(){}, setStatus(){}, closeGalleryItem(){closed++;},
});
vm.runInContext(source.match(/async function handleGalleryViewerImageError\([^]*?\n\}/)[0],context);
state.selectedGalleryLoadToken = 1;
currentRead = Promise.resolve({item:updated});
await context.handleGalleryViewerImageError(stale,1,true);
assert.equal(reopened.length,1,'Retry opens the full-size replacement once');
assert.deepEqual({...reopened[0][0]},updated);
assert.equal(reopened[0][1].retryCurrent,false);
assert.equal(reopened[0][1].photoOnly,true,'Recovery preserves the active viewer mode');
assert.equal(closed,0);
await context.handleGalleryViewerImageError(updated,1,false);
assert.equal(calls,1,'A failed retry does not loop');
assert.equal(closed,1);
let finishRead;
currentRead = new Promise(resolve=>{finishRead=resolve;});
const staleRead = context.handleGalleryViewerImageError(stale,1,true);
state.selectedGalleryLoadToken++;
finishRead({item:updated});
await staleRead;
assert.equal(reopened.length,1,'A delayed lookup cannot reopen a photo the user left');
assert.equal(closed,1,'A delayed lookup cannot close the next photo');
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
console.log('Gallery chronology, paging, synced URL replacement and bounded viewer retry passed.');
