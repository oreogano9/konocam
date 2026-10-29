import assert from 'node:assert/strict';
import {createCameraSamples} from '../web/cameraSamples.js';
const timers=[];
const realSetTimeout=globalThis.setTimeout;
globalThis.setTimeout=(fn,delay)=>delay===120?realSetTimeout(fn,0):(timers.push({fn,delay}),timers.length);
globalThis.clearTimeout=()=>{};
globalThis.document={hidden:false,addEventListener:()=>{}};
const sourceHash='a'.repeat(64),id='camera-4';
const data=new Map([[`kono-camera-sample-local:${id}`,sourceHash],[`kono-camera-sample-pending:${id}`,sourceHash]]);
const storage={getItem:key=>data.get(key)??null,setItem:(key,value)=>data.set(key,value),removeItem:key=>data.delete(key)};
let local=null,online=false,renders=0;
const bridge={
  getCameraSample:async()=>local||{missing:true},
  syncCameraSample:async()=>{
    if(!local)return {missing:true,synced:true};
    if(!online)throw new Error('paused');
    return {...local,fileUrl:'cloud-authoritative',synced:true};
  },
  renderCameraSample:async()=>{renders++;local={fileUrl:'local-preview'};return local;},
};
const samples=createCameraSamples({storage,cameras:()=>[{filename:id}],recipe:async()=>({payload:{}}),bridge:()=>bridge,toUrl:url=>url,safe:()=>true,changed:()=>{},defaultSource:()=>{throw new Error('custom should not use default');}});
samples.setActive(true);
await timers.shift().fn();
assert.equal(storage.getItem(`kono-camera-sample:${id}`),null,'A cloud miss is not a successful render upload');
assert.equal(storage.getItem(`kono-camera-sample-pending:${id}`),sourceHash);
assert.equal(samples.get(id).url,'local-preview');
online=true;
await timers.shift().fn();
assert.equal(storage.getItem(`kono-camera-sample-pending:${id}`),null);
assert.equal(JSON.parse(storage.getItem(`kono-camera-sample:${id}`)).sourceHash,sourceHash);
assert.equal(samples.get(id).url,'cloud-authoritative');
assert.equal(renders,1,'Cached retry must not render again');
samples.setActive(false);
globalThis.setTimeout=realSetTimeout;
console.log('Camera sample races passed: miss vs upload, paused retries, descriptor-after-assets, authoritative remote preview.');
