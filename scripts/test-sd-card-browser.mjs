import assert from 'node:assert/strict';
import {createSdCardBrowser,sdPhotoActions} from '../web/sdCardBrowser.js';

class Node {
  children=[];listeners={};attributes={};hidden=false;disabled=false;open=false;parentNode=null;
  append(...nodes){for(const n of nodes){n.parentNode=this;this.children.push(n);}}
  replaceChildren(){for(const n of this.children)n.parentNode=null;this.children=[];}
  setAttribute(k,v){this.attributes[k]=v;}
  removeAttribute(k){delete this.attributes[k];}
  addEventListener(k,fn){(this.listeners[k]??=[]).push(fn);}
  async fire(k,event={}){for(const fn of this.listeners[k]??[])await fn(event);}
  showModal(){this.open=true;}
  close(){this.open=false;this.fire('close');}
  focus(){this.focused=true;}
  get isConnected(){return !!this.parentNode;}
}
const nodes=[];
globalThis.document={body:new Node(),createElement(tag){const n=new Node();n.tagName=tag;nodes.push(n);return n;},addEventListener(){}};
globalThis.IntersectionObserver=class {constructor(fn){this.fn=fn;}observe(target){this.fn([{target,isIntersecting:true}]);}unobserve(){}disconnect(){}};
const calls=[];let exported=false,renderResolve=null,folderSelected=false;
const photo={id:'content://card/DSC001.ARW',name:'DSC001.ARW',raw:true};
const native={
  async listSdPhotos(args){calls.push(['list',args]);return {items:[{id:'folder',name:'DCIM',directory:true},photo],nextOffset:2,more:true};},
  async chooseSdPhotoFolder(){folderSelected=true;return {cancelled:true};},
  async sdPhotoThumbnail(args){calls.push(['thumb',args]);return {missing:true};},
  async readSdPhoto(args){calls.push(['read',args]);return {dataUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234};},
};
const developed={blob:new Blob(['developed']),filterFilename:'camera-a',filename:'test.jpg'};
const browser=createSdCardBrowser({bridge:()=>native,toUrl:x=>x,getCameras:()=>[{filename:'camera-a',name:'Camera A'}],getCurrent:()=> 'camera-a',
  async render(item,filename,stock){calls.push(['render',item,filename,stock]);if(renderResolve)return new Promise(resolve=>renderResolve=resolve);return developed;},
  async save(item,draft,existing){calls.push(['save',item,draft,existing]);return {id:'saved',sdExportPending:!exported};},
  async previewStyles(item){calls.push(['preview',item]);},
});
const find=label=>nodes.find(n=>n.textContent===label);
const dialog=nodes.find(n=>n.tagName==='dialog');
assert.deepEqual(sdPhotoActions({directory:true}),[]);
assert.deepEqual(sdPhotoActions(photo),['current','change','preview']);
await browser.open();
assert.equal(calls.some(c=>c[0]==='read'||c[0]==='save'),false,'Browsing cannot read full photos or import them');
await find('Choose card folder').fire('click');assert.equal(folderSelected,true);
const card=nodes.find(n=>n.className==='sd-card-browser__card'&&n.children.some(n=>n.textContent==='RAW · DSC001.ARW'));
await card.fire('click');
assert.equal(calls.filter(c=>c[0]==='read').length,1);
assert.equal(find('Save image').disabled,true,'Opening original cannot save an undeveloped thumbnail');
await find('Edit with current camera').fire('click');
assert.equal(calls.find(c=>c[0]==='render')[2],'camera-a');
assert.equal(calls.find(c=>c[0]==='render')[1].capturedAt,1234);
assert.equal(calls.some(c=>c[0]==='save'),false,'Developing a draft must not write gallery or Photos');
await find('Preview styles').fire('click');assert.equal(calls.at(-1)[0],'preview');
assert.equal(calls.at(-1)[1].sdCard,true);
const saveButton=find('Save image');await saveButton.fire('click');
assert.equal(saveButton.textContent,'Retry Photos export');assert.equal(saveButton.disabled,false);
exported=true;await saveButton.fire('click');
assert.equal(calls.filter(c=>c[0]==='save').at(-1)[3].id,'saved','Retry uses the same gallery record');
assert.equal(saveButton.disabled,true);
await find('Back').fire('click');assert.equal(find('Load more').hidden,false,'Returning restores paging');
await card.fire('keydown',{key:'ContextMenu',preventDefault(){}});
assert.ok(nodes.some(n=>n.textContent==='Change style'),'Hold menu has a keyboard equivalent');
browser.suspend();assert.equal(browser.isOpen(),false);browser.resume();assert.equal(browser.isOpen(),true);
await card.fire('click');renderResolve=true;
const pending=browser.apply('camera-a');
while(typeof renderResolve!=='function')await Promise.resolve();
dialog.close();renderResolve(developed);await pending;
assert.equal(saveButton.disabled,true,'Closing rejects late processing results');
assert.equal(calls.filter(c=>c[0]==='save').length,2,'No writes after closure');
delete globalThis.document;delete globalThis.IntersectionObserver;
console.log('SD browser: read-only paging, RAW selection, isolated drafts/style previews, explicit Save, retry without duplicates, stale results and cancellation passed.');
