import assert from 'node:assert/strict';
import {installGalleryRotationAnchor} from '../web/galleryRotationAnchor.js';
globalThis.window = {addEventListener(){}};
globalThis.MutationObserver = class { observe(){} };
const frames = [];
globalThis.requestAnimationFrame = callback => frames.push(callback);
const listeners = {};
const scroller = {scrollTop:400,scrollLeft:0,getClientRects:()=>[{}],
  getBoundingClientRect:()=>({left:0,right:400,top:0,bottom:600}),
  addEventListener:(name, callback)=>listeners[name]=callback};
const rects = [{left:0,right:400,top:-200,bottom:0},{left:0,right:400,top:100,bottom:500}];
const cards = rects.map((_,i)=>({dataset:{galleryKey:String(i)},getBoundingClientRect:()=>rects[i]}));
const grid = {querySelectorAll:()=>cards};
const anchor = installGalleryRotationAnchor(scroller, grid);
rects[1] = {left:800,right:1100,top:0,bottom:600};
anchor.restore(true);
assert.equal(scroller.scrollTop,0);
assert.equal(scroller.scrollLeft,750);
rects[1] = {left:50,right:350,top:0,bottom:600};
frames.shift()();
rects[1] = {left:0,right:400,top:1000,bottom:1400};
anchor.restore(false);
assert.equal(scroller.scrollLeft,0);
assert.equal(scroller.scrollTop,900);
console.log('Same photo retained across portrait/landscape layouts.');

// A resize can clamp scroll and emit scroll before app layout restoration.
const resizeListeners={};window.innerWidth=800;window.innerHeight=400;
window.addEventListener=(name,fn)=>resizeListeners[name]=fn;
frames.length=0;
const events={}, offsets=[0,700,1400];
const view={scrollLeft:650,scrollTop:0,style:{scrollBehavior:'smooth',scrollSnapType:'x mandatory'},
  getClientRects:()=>[{}],getBoundingClientRect:()=>({left:0,right:window.innerWidth,top:0,bottom:window.innerHeight}),
  addEventListener:(name,fn)=>events[name]=fn};
let mode=true;
const items=offsets.map((offset,i)=>({dataset:{galleryKey:'photo-'+i},getBoundingClientRect:()=>mode
  ? {left:offset-view.scrollLeft,right:offset-view.scrollLeft+700,top:0,bottom:400}
  : {left:0,right:400,top:offset-view.scrollTop,bottom:offset-view.scrollTop+700}}));
const saved=installGalleryRotationAnchor(view,{querySelectorAll:()=>items});
window.innerWidth=400;window.innerHeight=800;mode=false;view.scrollLeft=0;
events.scroll();resizeListeners.resize();saved.restore(false);
while(frames.length)frames.shift()();
assert.equal(view.scrollTop,650,'Landscape photo and fractional position survive an early resize scroll event');
assert.equal(view.style.scrollBehavior,'smooth');assert.equal(view.style.scrollSnapType,'x mandatory');
window.innerWidth=800;window.innerHeight=400;mode=true;view.scrollTop=0;
events.scroll();resizeListeners.resize();saved.restore(true);
while(frames.length)frames.shift()();
assert.equal(view.scrollLeft,650,'Repeated rotation returns to the same photo, not the beginning');
console.log('Rotation regression passed: early clamped scroll, settled frames, fractional anchor and repeated reverse rotation.');
