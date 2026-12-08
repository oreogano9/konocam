import assert from 'node:assert/strict';
import {chooseFavoriteCameraSamples,createCameraSamples} from '../web/cameraSamples.js';

const camera={filename:'camera-4'};
const raw={id:'raw-id',fileUrl:'file:///gallery/raw.jpg',stamp:'1:10',width:2000,height:3000,raw:true};
const jpeg={id:'jpeg-id',fileUrl:'file:///gallery/normal.jpg',stamp:'2:10',width:3000,height:2000,raw:false};
const values=new Map();
const storage={getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v),removeItem:k=>values.delete(k)};
const now=Date.now();
const recentRaws=Array.from({length:6},(_,i)=>({...raw,id:`recent-${i}`,capturedAt:now-1000}));
const mixed=[jpeg,raw,...recentRaws];
const picked=chooseFavoriteCameraSamples(storage,mixed,()=>0,now);
assert.equal(picked.length,5);
assert.equal(new Set(picked.map(photo=>photo.id)).size,5);
assert.ok(picked.every(photo=>recentRaws.includes(photo)),'Recent RAWs outrank older RAW and JPEG');
assert.deepEqual(chooseFavoriteCameraSamples(storage,mixed,()=>.9,now),picked,'The shared set stays stable');
assert.ok(!chooseFavoriteCameraSamples(storage,mixed.filter(photo=>photo!==picked[0]),()=>.5,now).includes(picked[0]));
assert.deepEqual(chooseFavoriteCameraSamples(storage,[jpeg],()=>0,now),[jpeg]);
assert.deepEqual(chooseFavoriteCameraSamples(storage,[]),[]);

const savedDocument=globalThis.document, savedSet=globalThis.setTimeout, savedClear=globalThis.clearTimeout;
const timers=new Map();let sequence=0;
globalThis.document={hidden:false,addEventListener(){}};
globalThis.setTimeout=(fn,delay)=>{if(delay===120){queueMicrotask(fn);return 0;}timers.set(++sequence,{fn,delay});return sequence;};
globalThis.clearTimeout=id=>timers.delete(id);

let renders=0, syncs=0, lookups=0, favoriteList=[raw], galleryList=[];
let visibleFavoriteIds=[];
const cache=new Map();
const bridge={
  async listFavoriteCameraSampleSources(options){lookups++;visibleFavoriteIds=options.visibleFavoriteIds;return {items:favoriteList};},
  async getCameraSample({key}){return cache.get(key) || {missing:true};},
  async renderCameraSample(job){
    renders++;
    if(favoriteList.length) {
      assert.equal(job.favoriteSourceFileUrl,favoriteList[0].fileUrl);
      assert.equal(job.payload.width,favoriteList[0].width);
    } else {
      assert.equal(job.favoriteSourceFileUrl,null);
      assert.equal(job.favoriteSourceDataUrl,'data:image/jpeg;base64,AQID');
    }
    const result={fileUrl:`local:${job.key}`};
    cache.set(job.key,result);
    return result;
  },
  async syncCameraSample(){syncs++;throw new Error('Favorite samples must not hit cloud sync');},
};
const make=()=>createCameraSamples({
  storage,cameras:()=>[camera],bridge:()=>bridge,toUrl:url=>url,safe:()=>true,changed(){},
  galleryFavorites:async()=>galleryList,
  recipe:async (_camera,size)=>({payload:size}),
  defaultSource(){throw new Error('Favorite photos should use the existing native Gallery file');},
});
async function visit(samples) {
  samples.setActive(true);
  const [id,task]=[...timers].find(([,entry])=>entry.delay===200);
  timers.delete(id);await task.fn();
  samples.setActive(false);
}
try {
  const initial=make();
  await visit(initial);await visit(initial);
  assert.equal(lookups,1,'The favorite index is reused across passes');
  assert.equal(renders,1,'A stable favorite reuses the rendered preview');
  const restarted=make();
  await visit(restarted);
  assert.equal(restarted.get(camera.filename).url,initial.get(camera.filename).url);
  assert.equal(renders,1,'A restart still reuses the native preview');
  favoriteList=[jpeg];restarted.refreshFavorites();
  await visit(restarted);
  assert.equal(renders,2,'A favorite change refreshes the source');
  favoriteList=[raw];galleryList=[raw];restarted.refreshFavorites();
  await visit(restarted);
  assert.deepEqual(visibleFavoriteIds,[raw.id],'Marked Gallery cards are sent to the native index');
  favoriteList=[];galleryList=[{id:'legacy',blob:new Blob([new Uint8Array([1,2,3])],{type:'image/jpeg'}),width:3,height:2}];
  const savedReader=globalThis.FileReader;
  globalThis.FileReader=class {
    readAsDataURL(blob){blob.arrayBuffer().then(data=>{this.result='data:image/jpeg;base64,'+Buffer.from(data).toString('base64');this.onload();});}
  };
  try {
    restarted.refreshFavorites();await visit(restarted);
    assert.equal(renders,3,'A marked legacy Gallery photo renders even if the native favorites index is empty');
  } finally {globalThis.FileReader=savedReader;}
  assert.equal(syncs,0);

  const second={filename:'camera-5'};
  const clock=Date.now;
  const appeared=[];
  let time=now, open=true, allowSecond=false;
  Date.now=()=>time;
  const roundBridge={
    async listFavoriteCameraSampleSources(){return {items:[raw,jpeg]};},
    async getCameraSample(){return {missing:true};},
    async renderCameraSample(job){
      if(!allowSecond && job.payload.camera===second.filename && job.favoriteSourceFileUrl===jpeg.fileUrl)throw new Error('Pending');
      return {fileUrl:`${job.payload.camera}/${job.favoriteSourceFileUrl.split('/').pop()}`};
    },
  };
  const samples=createCameraSamples({
    storage,cameras:()=>[camera,second],bridge:()=>roundBridge,toUrl:url=>url,safe:()=>true,
    changed:(id,sample)=>{if(sample.fade)appeared.push([id,sample.url]);},
    visible:()=>[camera.filename,second.filename],carouselOpen:()=>open,preload:async()=>{},
    recipe:async c=>({payload:{camera:c.filename}}),
  });
  try {
    await visit(samples);
    assert.ok([camera,second].every(c=>samples.get(c.filename).url.endsWith('raw.jpg')));
    time+=5000;await visit(samples);
    assert.equal(appeared.length,0,'Both visible styles must have the next photo before rotation');
    allowSecond=true;time+=31000;await visit(samples);
    assert.deepEqual(appeared,[[camera.filename,'camera-4/normal.jpg'],[second.filename,'camera-5/normal.jpg']]);
    open=false;time+=5000;await visit(samples);
    assert.equal(appeared.length,2,'Closing the chooser stops transitions');
    open=true;time+=5000;await visit(samples);
    assert.ok([camera,second].every(c=>samples.get(c.filename).url.endsWith('raw.jpg')),'The shared carousel wraps');
  } finally {Date.now=clock;}
} finally {
  globalThis.document=savedDocument;
  globalThis.setTimeout=savedSet;
  globalThis.clearTimeout=savedClear;
}
console.log('Favorite previews: shared recent RAW selection, native cache reuse, synchronized readiness and fade, no cloud sync.');
