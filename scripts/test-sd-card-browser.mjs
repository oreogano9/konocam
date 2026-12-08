import assert from 'node:assert/strict';
import fs from 'node:fs';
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
const ratings={'camera-c':3,'camera-b':1};
const browser=createSdCardBrowser({bridge:()=>native,toUrl:x=>x,getCameras:()=>[{filename:'camera-a',name:'Camera A'},{filename:'camera-b',name:'B'},{filename:'camera-c',name:'C'}],getRating:id=>ratings[id]||0,getCurrent:()=> 'camera-a',
  async render(item,filename,stock){calls.push(['render',item,filename,stock]);if(renderResolve)return new Promise(resolve=>renderResolve=resolve);return developed;},
  async save(item,draft,existing){calls.push(['save',item,draft,existing]);return {id:'saved',sdExportPending:!exported};},
  async previewStyles(item){calls.push(['preview',item]);},
});
const find=label=>nodes.find(n=>n.textContent===label);
const dialog=nodes.find(n=>n.tagName==='dialog');
const sourceChoice=nodes.find(n=>n.className==='sd-card-browser__source-choice');
async function openBrowser(){await browser.open();await find('Both').fire('click');}
assert.deepEqual(sdPhotoActions({directory:true}),[]);
assert.deepEqual(sdPhotoActions(photo),['current','change','preview']);
await browser.open();
assert.equal(sourceChoice.hidden,false,'Opening asks which photo types to browse');
assert.equal(calls.some(c=>c[0]==='list'||c[0]==='thumb'),false,'Do not scan or thumbnail RAW before the user chooses');
await find('Both').fire('click');
assert.equal(calls.find(c=>c[0]==='list')[1].kind,'all');
const stylePicker=nodes.find(n=>n.tagName==='select');
assert.deepEqual(stylePicker.children.map(n=>n.value),['','camera-c','camera-b','camera-a'],'Favorites share the Cameras rating order');
assert.equal(stylePicker.children[1].textContent,'\u2605\u2605\u2605 C');
ratings['camera-a']=3;
ratings['camera-c']=0;
assert.equal(stylePicker.children[1].value,'camera-c','Ordering stays stable while browsing');
assert.equal(calls.some(c=>c[0]==='read'||c[0]==='save'),false,'Browsing cannot read full photos or import them');
await find('Choose card folder').fire('click');assert.equal(folderSelected,true);
const card=nodes.find(n=>n.className==='sd-card-browser__card'&&n.attributes['aria-label']===photo.name);
assert.equal(card.children.length,1,'Photo strip has an image only, not a visible filename');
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
renderResolve=null;
native.readSdPhoto=async()=>({dataUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234,sourceHash:'a'.repeat(64),imported:true,photosSaved:false,savedItem:{id:'persisted'}});
await openBrowser();
assert.equal(stylePicker.children[1].value,'camera-a','Updated favorites refresh when reopening the browser');
const reopened=nodes.filter(n=>n.className==='sd-card-browser__card'&&n.attributes['aria-label']===photo.name).at(-1);
await reopened.fire('click');
assert.equal(saveButton.textContent,'Retry Photos export','Restart resumes existing incomplete import');
await saveButton.fire('click');
let lastSave=calls.filter(c=>c[0]==='save').at(-1);
assert.equal(lastSave[2],null,'Export retry without a new draft does not write a new version');
assert.equal(lastSave[3].id,'persisted','Restart never creates another KONO record');
await find('Edit with current camera').fire('click');
assert.equal(saveButton.textContent,'Save new version','A newly developed edit of an imported photo is saveable');
assert.equal(saveButton.disabled,false);
await saveButton.fire('click');
lastSave=calls.filter(c=>c[0]==='save').at(-1);
assert.ok(lastSave[2]?.blob,'Saving sends the new draft');
assert.equal(lastSave[3].id,'saved','New version targets the existing KONO record, not a new one');
const firstDraftId=lastSave[2].sdDraftId;assert.ok(firstDraftId,'Drafts carry an idempotency id');
assert.equal(saveButton.textContent,'Saved');assert.equal(saveButton.disabled,true);
const savesBefore=calls.filter(c=>c[0]==='save').length;
await saveButton.fire('click');
assert.equal(calls.filter(c=>c[0]==='save').length,savesBefore,'Repeated Save on the same draft does nothing');
await find('Edit with current camera').fire('click');
assert.equal(saveButton.disabled,false,'Each later edit can be saved too');
await saveButton.fire('click');
assert.notEqual(calls.filter(c=>c[0]==='save').at(-1)[2].sdDraftId,firstDraftId,'Each draft has its own id');
native.readSdPhoto=async()=>({dataUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234,imported:true,photosSaved:true,savedItem:{id:'persisted'}});
await reopened.fire('click');
assert.equal(saveButton.disabled,true,'Opening an imported original has nothing new to save');
assert.equal(saveButton.textContent,'Saved');
await find('Edit with current camera').fire('click');
assert.equal(saveButton.disabled,false,'Subsequent edits after an earlier import are saveable');
// Hold the developed photo to compare with the unedited original.
const stage=nodes.find(n=>n.className==='sd-card-browser__stage');
const [mainImage,originalImage]=stage.children;
const badge=nodes.find(n=>n.className==='sd-card-browser__badge');
const draftSrc=mainImage.src;
const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const savesBeforeHold=calls.filter(c=>c[0]==='save').length,rendersBeforeHold=calls.filter(c=>c[0]==='render').length;
await stage.fire('pointerdown',{button:0,clientX:10,clientY:10});
assert.equal(originalImage.hidden,true,'A quick tap does not flash the original');
await pause(220);
assert.equal(originalImage.hidden,false,'Holding shows the original');assert.equal(badge.hidden,false);
assert.notEqual(originalImage.src,draftSrc);
await stage.fire('pointerup',{});
assert.equal(originalImage.hidden,true,'Release restores the edit');assert.equal(mainImage.src,draftSrc);
assert.equal(originalImage.attributes.src,undefined,'Temporary original URL is dropped');
await stage.fire('pointerdown',{button:0,clientX:10,clientY:10});await pause(220);
await stage.fire('pointercancel',{});
assert.equal(originalImage.hidden,true,'Pointer cancellation restores the edit');
await stage.fire('pointerdown',{button:0,clientX:10,clientY:10});
await stage.fire('pointermove',{clientX:10,clientY:60});await pause(220);
assert.equal(originalImage.hidden,true,'Scrolling does not trigger the original');
await stage.fire('pointerdown',{button:0,clientX:10,clientY:10});await pause(220);
await find('Edit with current camera').fire('click');
const replacedSrc=mainImage.src;
await stage.fire('pointerup',{});
assert.equal(mainImage.src,replacedSrc,'Release after a draft replacement shows the newest draft');
assert.equal(originalImage.hidden,true);
assert.equal(calls.filter(c=>c[0]==='save').length,savesBeforeHold,'Holding never saves');
assert.equal(calls.filter(c=>c[0]==='render').length,rendersBeforeHold+1,'Holding never develops or changes style');
await stage.fire('pointerdown',{button:0,clientX:10,clientY:10});await pause(220);
dialog.close();
assert.equal(originalImage.hidden,true,'Closing ends the comparison');
await openBrowser();
await find('Back').fire('click');
let finishRead;
native.readSdPhoto=()=>new Promise(resolve=>{finishRead=resolve;});
const opening=reopened.fire('click');
await Promise.resolve();
assert.notEqual(dialog.children[0].inert,true,'Navigation must not be inert during a read');
await find('Close').fire('click');
assert.equal(dialog.open,false,'Close must remain usable while a card read has not returned');
finishRead({dataUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234});await opening;
assert.equal(saveButton.disabled,true,'Cancelled card reads cannot restore an editor');
await openBrowser();
const newest=nodes.filter(n=>n.className==='sd-card-browser__card'&&n.attributes['aria-label']===photo.name).at(-1);
let oldRead,newRead;
native.readSdPhoto=()=>new Promise(resolve=>{oldRead=resolve;});
await newest.fire('keydown',{key:'ContextMenu',preventDefault(){}});
const fromHold=nodes.filter(n=>n.textContent==='Edit with current camera').at(-1).fire('click');
await Promise.resolve();
assert.equal(nodes.find(n=>n.className==='sd-card-browser__actions').hidden,true,'Hold menu disappears before native IO');
await find('Back').fire('click');
native.readSdPhoto=()=>new Promise(resolve=>{newRead=resolve;});
const nextRead=newest.fire('click');await Promise.resolve();
oldRead({dataUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234});await fromHold;
assert.equal(dialog.attributes['aria-busy'],'true','Cancelled read cannot unlock a newer read');
await find('Close').fire('click');newRead({dataUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234});await nextRead;
native.readSdPhoto=async()=>({fileUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234});
await openBrowser();
await nodes.filter(n=>n.className==='sd-card-browser__card'&&n.attributes['aria-label']===photo.name).at(-1).fire('click');
assert.equal(nodes.find(n=>n.className==='sd-card-browser__editor').hidden,false,'Native file transport opens without base64 bridge payload');
await find('Close').fire('click');
await browser.open();await find('JPEG / PNG (faster)').fire('click');
assert.equal(calls.filter(c=>c[0]==='list').at(-1)[1].kind,'jpeg');
await find('Load more').fire('click');
assert.equal(calls.filter(c=>c[0]==='list').at(-1)[1].kind,'jpeg','Paging keeps the chosen format');
await find('Close').fire('click');
await browser.open();await find('RAW').fire('click');
assert.equal(calls.filter(c=>c[0]==='list').at(-1)[1].kind,'raw');
await find('Close').fire('click');
native.chooseSdPhotoFolder=async()=>({selected:true});
await browser.open(true);
assert.equal(sourceChoice.hidden,false,'A newly approved folder asks for photo types');
const listsBeforeChoice=calls.filter(c=>c[0]==='list').length;
await find('Back').fire('click');
assert.equal(dialog.open,false,'Back cancels the format dialog');
assert.equal(calls.filter(c=>c[0]==='list').length,listsBeforeChoice,'Cancelling never starts a scan');
const css=fs.readFileSync(new URL('../web/styles.css',import.meta.url),'utf8');
assert.match(css,/\.sd-card-browser__grid\s*\{[^}]*grid-template-columns:minmax\(0,1fr\)/);
assert.match(css,/\.sd-card-browser \.sd-card-browser__card\s*\{[^}]*border:0[^}]*padding:0/);
assert.match(css,/\.sd-card-browser__card img\s*\{[^}]*height:auto/,'Photo strip preserves the image aspect ratio');
const nativeSource=fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java',import.meta.url),'utf8');
assert.match(nativeSource,/void sdPhotoThumbnail\(PluginCall call\)\s*\{\s*thumbnailExecutor\.execute/);
assert.match(nativeSource,/void readSdPhoto\(PluginCall call\)\s*\{\s*sdReadExecutor\.execute/);
assert.match(nativeSource,/\.put\("fileUrl",Uri\.fromFile\(sourceFile\)/,'Full-size sources cross the bridge as file URLs');
// Overlay choice (camera's own / none / other) and Android system Back.
{
  const start=nodes.length;
  const scoped=label=>nodes.slice(start).find(n=>n.textContent===label);
  const renders=[];let answer='none';
  native.readSdPhoto=async()=>({dataUrl:'data:image/png;base64,aGVsbG8=',capturedAt:1234,sourceHash:'b'.repeat(64)});
  const sd=createSdCardBrowser({bridge:()=>native,toUrl:x=>x,getCameras:()=>[{filename:'camera-a',name:'Camera A'}],getCurrent:()=> 'camera-a',
    getOverlay:()=> 'stock',chooseOverlay:async current=>{renders.push(['choose',current]);return answer;},
    overlayName:id=>id==='stock'?"Camera's own":id==='none'?'None':'Frame '+id,
    async render(item,filename,stock,overlay){renders.push(['render',filename,stock,overlay]);return {...developed,filterFilename:filename};},
    async save(){return {id:'x'};},async previewStyles(){}});
  const sdDialog=nodes.slice(start).find(n=>n.tagName==='dialog');
  await sd.open();
  assert.ok(scoped("Overlay: Camera's own"),'Overlay starts at the current camera choice');
  await scoped('Both').fire('click');
  const sdCard=nodes.slice(start).find(n=>n.className==='sd-card-browser__card'&&n.attributes['aria-label']===photo.name);
  await sdCard.fire('click');
  await scoped('Edit with current camera').fire('click');
  assert.deepEqual(renders.at(-1),['render','camera-a',false,'stock']);
  await scoped("Overlay: Camera's own").fire('click');
  assert.deepEqual(renders.at(-2),['choose','stock']);
  assert.deepEqual(renders.at(-1),['render','camera-a',false,'none'],'Choosing None re-develops the current look without an overlay');
  assert.ok(scoped('Overlay: None'));
  answer='frame-7';await scoped('Overlay: None').fire('click');
  assert.deepEqual(renders.at(-1),['render','camera-a',false,'frame-7'],'Another overlay can be chosen');
  answer=null;const before=renders.length;await scoped('Overlay: Frame frame-7').fire('click');
  assert.equal(renders.length,before+1,'Dismissing the overlay picker changes nothing');
  sd.back();
  assert.equal(nodes.slice(start).find(n=>n.className==='sd-card-browser__editor').hidden,true,'System Back leaves the editor');
  assert.equal(sdDialog.open,true,'System Back returns to the photo strip');
  sd.back();
  assert.equal(sdDialog.open,false,'System Back at the card root closes SD photos');
}
const previewSource=fs.readFileSync(new URL('../web/stylePreviewBrowser.js',import.meta.url),'utf8');
assert.match(previewSource,/beforeShow\(\);\s*browser\.open\(\);/,'SD editor hides only when the style strip appears');
const appSource=fs.readFileSync(new URL('../web/app.js',import.meta.url),'utf8');
assert.match(appSource,/if\(sdCardBrowser\?\.isOpen\(\)\)\{sdCardBrowser\.back\(\);return;\}/,'Android Back is routed to SD photos');
assert.match(appSource,/newVersion:Boolean\(savedItem\)/,'Later SD saves ask for a new gallery entry');
assert.doesNotMatch(appSource,/replaceExisting/,'SD saves never overwrite an earlier version');
assert.match(appSource,/exportSdPhoto\(\{sourceHash:item\.sourceHash,captureId:savedItem\.captureId\}\)/,'Photos export targets the saved version');
const bridgeSource=fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java',import.meta.url),'utf8');
assert.match(bridgeSource,/"sd-"\+sdHash\+"-v"\+revision/,'Versions get their own capture ids');
assert.doesNotMatch(bridgeSource,/galleryStore\.replace\(existing/,'No in-place replacement of SD imports');
delete globalThis.document;delete globalThis.IntersectionObserver;
console.log('SD browser: one-column borderless strip, hold-menu dismissal, cancellable slow reads, stale-operation isolation, file transport, import recovery and isolated drafts passed.');
