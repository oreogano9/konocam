import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
function extract(start, end) {
  const from = source.indexOf(start);
  assert.ok(from >= 0);
  const to = source.indexOf(end, from);
  assert.ok(to > from);
  return source.slice(from, to);
}
const deletion = extract('async function deleteSelectedGalleryItem()', 'async function deleteGalleryItemFromApp(');
const gif = extract('async function setSelectedGalleryGifBoomerang(', 'async function deleteSelectedGalleryItem()');
const save = extract('async function saveBlobToNativePhotoLibrary(', 'function blobToDataUrl(');
for (const navigate of [false, true]) {
  const item = {id:'a'}, other = {id:'b'};
  let finish, closed = 0, rendered = 0;
  const context = vm.createContext({state:{selectedGalleryItem:item},window:{confirm:()=>true},
    galleryDeleteConfirmation:()=>'',deleteGalleryItemFromApp:()=>new Promise(resolve=>finish=resolve),
    closeGalleryItem:()=>closed++,renderGalleryWhenTransitionSafe:()=>rendered++,setStatus:()=>{}});
  vm.runInContext(deletion, context);
  const operation = context.deleteSelectedGalleryItem();
  if (navigate) context.state.selectedGalleryItem = other;
  finish(); await operation;
  assert.equal(closed,navigate?0:1,'late deletion must leave another photo open');
  assert.equal(rendered,1,'deletion must refresh gallery');
}
for (const mode of ['same','other','closed','failure']) {
  const item={id:'a',fileUrl:'a.gif'}, other={id:'b',fileUrl:'b.jpg'};
  let finish, reject, replacement, shown=0, synced=[];
  const context=vm.createContext({state:{selectedGalleryItem:item,debug:{}},Date,console:{error(){}},
    getNativeBridge:()=>({setGalleryGifBoomerang:()=>new Promise((resolve,no)=>{finish=resolve;reject=no;})}),
    isGalleryGifItem:()=>true,hasNativeGalleryFile:()=>true,galleryGifBoomerangToggle:{disabled:false},
    persistDebugHistory(){},debugEvent(){},replaceGalleryItem:(old,next)=>replacement=next,
    showGalleryViewerItem:()=>shown++,syncGalleryGifBoomerangControl:value=>synced.push(value),
    renderGalleryWhenTransitionSafe(){},setStatus(){}});
  vm.runInContext(gif,context);
  const operation=context.setSelectedGalleryGifBoomerang(true);
  if(mode!=='same')context.state.selectedGalleryItem=mode==='closed'?null:other;
  if(mode==='failure')reject(new Error('failed'));
  else finish({item:{id:'a',gifBoomerang:true}});
  await operation;
  if(mode==='same'){assert.equal(context.state.selectedGalleryItem,replacement);assert.equal(shown,1);}
  else {assert.equal(context.state.selectedGalleryItem,mode==='closed'?null:other,'late GIF edit must not change viewer');assert.equal(shown,0);}
  if(mode!=='failure')assert.equal(replacement.gifBoomerang,true,'saved record must update');
  else assert.equal(synced.length,0,'late failure must not reset another photo controls');
}
for(const saved of [true,false]){
  const context=vm.createContext({window:{Capacitor:{Plugins:{KonoNativeBridge:{savePhoto:async()=>({saved})}}}},
    blobToDataUrl:async()=> 'data:test',console:{error(){}}});
  vm.runInContext(save,context);
  assert.equal(await context.saveBlobToNativePhotoLibrary({},'a.jpg'),saved,'native save refusal must propagate');
}
console.log('Gallery operation races and native save result tests passed.');
