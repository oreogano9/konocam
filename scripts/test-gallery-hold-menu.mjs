import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {galleryHoldActions} from '../web/galleryHoldMenu.js';
import {cameraRatingPopupPosition} from '../web/cameraBrowser.js';

assert.deepEqual(galleryHoldActions({},()=>true),['favorite','styles','frames','select','qr','delete']);
assert.deepEqual(galleryHoldActions({},()=>false),['favorite','select','delete']);
assert.deepEqual(galleryHoldActions({},()=>true,()=>true),['favorite','lightroom','styles','frames','select','qr','delete']);
assert.deepEqual(galleryHoldActions({},()=>false,()=>true),['favorite','select','delete']);
const nodes=[];
class Node {
  constructor(){this.children=[];this.style={};this.dataset={};this.classList={add(){},remove(){},toggle(){}};}
  setAttribute(){}
  addEventListener(type,fn){this[type]=fn;}
  append(...items){this.children.push(...items);}
  remove(){this.removed=true;}
  getBoundingClientRect(){return {left:Number.parseFloat(this.style.left),right:Number.parseFloat(this.style.left)+48,
    top:Number.parseFloat(this.style.top),bottom:Number.parseFloat(this.style.top)+48};}
}
const events={},chosen=[];let pulses=0,captured=false;
const context={cameraRatingPopupPosition,console,innerWidth:349,innerHeight:597,Promise,
  document:{body:new Node(),hidden:false,createElement(){const node=new Node();nodes.push(node);return node;},addEventListener(type,fn){events[type]=fn;}}};
vm.createContext(context);
const source=fs.readFileSync(new URL('../web/galleryHoldMenu.js',import.meta.url),'utf8');
vm.runInContext(source.replace(/^import .*\n/gm,'').replaceAll('export function','function'),context);
const menu=context.createGalleryHoldMenu({canPreview:()=>true,onAction:(action,item)=>chosen.push([action,item.id]),onHaptic:()=>pulses++});
const owner={setPointerCapture(){captured=true;},hasPointerCapture:()=>captured,releasePointerCapture(){captured=false;}};
const event=(x,y)=>({pointerId:7,clientX:x,clientY:y,preventDefault(){}});
for(const [x,y] of [[175,299],[0,0],[349,597]]) {
  menu.open({id:1},x,y,owner,7);
  const buttons=context.document.body.children.at(-1).children;
  for(const button of buttons) {
    const r=button.getBoundingClientRect();assert.ok(r.left>=8 && r.right<=341 && r.top>=8 && r.bottom<=589);
  }
  const rects=buttons.map(b=>b.getBoundingClientRect());
  for(let i=0;i<rects.length;i++)for(let j=i+1;j<rects.length;j++) {
    const a=rects[i],b=rects[j];assert.ok(a.right<=b.left || b.right<=a.left || a.bottom<=b.top || b.bottom<=a.top,'Actions never overlap');
  }
  menu.end(event(x,y));assert.equal(chosen.length,0,'Holding and releasing on photo does not commit an action');
}
menu.open({id:2},175,299,owner,7);
const favorite=context.document.body.children.at(-1).children[0].getBoundingClientRect();
menu.move(event(favorite.left+24,favorite.top+24));menu.move(event(favorite.left+24,favorite.top+24));
assert.equal(pulses,1);menu.end(event(favorite.left+24,favorite.top+24));
assert.deepEqual(chosen,[['favorite',2]]);assert.equal(captured,false);
menu.open({id:3},175,299,owner,7);menu.cancel();assert.equal(menu.isOpen(),false);
assert.equal(chosen.length,1,'Cancellation never commits');
menu.open({id:4},175,299,owner,7);context.document.hidden=true;events.visibilitychange();assert.equal(menu.isOpen(),false);
context.innerWidth=597;context.innerHeight=320;
const landscapeMenu=context.createGalleryHoldMenu({canDevelopLightroom:()=>true,onAction:(action,item)=>chosen.push([action,item.id])});
landscapeMenu.open({id:5},20,310,owner,7);
const landscapeButtons=context.document.body.children.at(-1).children;
for(const button of landscapeButtons) {
  const r=button.getBoundingClientRect();
  assert.ok(r.left>=8 && r.right<=589 && r.top>=8 && r.bottom<=312,'All actions fit in landscape');
}
const lr=landscapeButtons.find(button=>button.dataset.action==='lightroom').getBoundingClientRect();
landscapeMenu.move(event(lr.left+24,lr.top+24));
landscapeMenu.end(event(lr.left+24,lr.top+24));
assert.deepEqual(chosen.at(-1),['lightroom',5]);
console.log('Gallery hold menu passed: eligibility, spacing, edge clamping, intentional release, haptics, cancellation and backgrounding.');
