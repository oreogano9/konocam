import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {adaptiveShellEnabled} from '../web/adaptiveShell.js';

const root=new URL('../',import.meta.url);
const read=path=>fs.readFileSync(new URL(path,root),'utf8');
const app=read('web/app.js'),css=read('web/styles.css'),cameraCss=read('web/cameraBrowser.css');
const restored=[];let revoked=0;
const tile={remove(){this.removed=true;}};
const card={dataset:{galleryKey:'photo'},querySelector:()=>({})};
const context={cameraSamplePickerReturning:true,pickerRenderToken:1,cameraSamplePicker:{},
  pickerPreviewUrls:new Map([['photo','blob:test']]),
  galleryGrid:{querySelectorAll:selector=>selector==='.camera-sample-picker-back'?[tile]:[card]},
  state:{galleryItems:[{id:'photo'}]},getGalleryItemKey:item=>item.id,
  setGalleryThumbnailImage:item=>restored.push(item.id),URL:{revokeObjectURL(){revoked++;}},document:{body:{classList:{remove(){}}}}};
vm.createContext(context);
vm.runInContext(app.match(/function clearCameraSamplePicker\([^]*?\n}/)[0],context);
context.clearCameraSamplePicker();
assert.equal(tile.removed,true);assert.deepEqual(restored,['photo']);assert.equal(revoked,1);
assert.equal(context.pickerPreviewUrls.size,0);assert.equal(context.cameraSamplePicker,null);
assert.equal(adaptiveShellEnabled(),true,'Old settings cannot restore removed shells');
assert.ok(!fs.existsSync(new URL('web/assets/camera-overlays',root)));
assert.ok(!fs.existsSync(new URL('web/assets/adaptive-shell',root)));
assert.doesNotMatch(app,/assets\/camera-overlays/);
assert.doesNotMatch(read('web/adaptiveShell.css'),/assets\/adaptive-shell/);
assert.match(css,/body:not\(\.camera-sample-picker\) \.camera-sample-picker-back/);
assert.match(css,/#mobileGallery \.mobile-gallery__header[^]*?flex-direction:row/);
assert.match(css,/#mobileGallery \.mobile-gallery__header \{\s*position:fixed;top:0;left:0;right:auto;bottom:auto;/);
assert.match(css,/#mobileGallery #galleryGrid \{margin-top:var\(--gallery-header-height\)/);
assert.match(css,/body.gallery-rotation-enabled #mobileGallery #galleryGrid \{\s*margin-top:0;height:100dvh;/,'Landscape must override the two-ID portrait top margin');
assert.match(css,/transform-origin:0 0;transform:rotate\(-90deg\)!important;/,'Portrait header is attached to the physical left edge');
assert.match(css,/data-gallery-display-turn="270"[^]*?transform:rotate\(90deg\)!important;/,'Reverse landscape preserves the opposite physical edge');
assert.match(css,/--gallery-photo-height:calc\(100dvh - 36px\)/,'Photos only reserve the requested breathing gutters');
assert.match(cameraCss,/overflow-x: hidden;\s*overflow-y: auto;/);
assert.match(read('web/adaptiveShell.css'),/\.minimal-camera-battery,\.minimal-camera-counter \{\s*filter:brightness\(var\(--camera-case-brightness,\.6\)\)/);
assert.match(css,/#mobileGallery #galleryCloudSyncProgress \{\s*position:static/);
assert.match(read('web/index.html'),/class="mobile-gallery__title"[^]*?<h1>Gallery<\/h1>[^]*?id="galleryCloudSyncProgress"[^]*?<\/div>/,'Progress belongs under the title');
assert.match(cameraCss,/transform: translate\(-50%, -50%\);/);
assert.doesNotMatch(cameraCss,/\.camera-browser__card-content[^}]*rotate\(/);
assert.match(cameraCss,/\.camera-browser__photo[^}]*rotate\(var\(--camera-photo-angle,0deg\)\)/);
assert.match(cameraCss,/\.camera-browser__frame[^}]*rotate\(var\(--camera-photo-angle,0deg\)\)/);
assert.match(read('web/cameraBrowser.js'),/dialog.append\(grid, empty, status, returnEdge\)/);
assert.match(css,/width:min\(100vw,100dvh\);height:var\(--gallery-header-height\)/);
const normalizer=read('android/app/src/main/java/com/konocam/app/KonoImageNormalizer.java');
assert.match(normalizer,/if \(!fixedCanvas &&/);
assert.match(normalizer,/singleUseLab, false\)/,'Normal captures keep existing orientation behavior');
assert.match(read('android/app/src/main/java/com/konocam/app/KonoImageProcessor.java'),/filter.put\("previewFixedFrameCanvas", true\)/);
const imageEvents = new Map(), viewerEvents = new Map();
const classes = new Set(), attributes = new Map();
const galleryViewerImage = {
  src:'photo.jpg', naturalWidth:2400,
  addEventListener:(name,fn)=>imageEvents.set(name,fn),
  setAttribute:(name,value)=>attributes.set(name,value),
  click:()=>imageEvents.get('click')({stopPropagation(){}}),
};
const galleryViewer = {
  classList:{contains:name=>classes.has(name),toggle:(name,enabled)=>enabled?classes.add(name):classes.delete(name)},
  style:{setProperty:(key,value)=>attributes.set(key,value)},
  addEventListener:(name,fn)=>viewerEvents.set(name,fn),
};
const imageHandlers = app.slice(app.indexOf('galleryViewerImage.addEventListener("click"'),app.indexOf('galleryViewer.querySelector(".gallery-viewer__actions")'));
const body = {dataset:{viewfinderTurn:'90'}};
const locks = [];
const stateForViewer = {galleryPhotoOnly:false};
const photoView = vm.createContext({galleryZoom:null,galleryViewer,galleryViewerImage,state:stateForViewer,
  document:{body},syncGalleryOrientation:()=>locks.push(stateForViewer.galleryPhotoOnly)});
vm.runInContext(app.match(/function setGalleryPhotoOnly\([^]*?\n}/)[0]+imageHandlers,photoView);
photoView.closeGalleryItem = ()=>photoView.setGalleryPhotoOnly(false);
galleryViewerImage.click();
assert.equal(classes.has('is-photo-only'),true);
assert.equal(attributes.get('aria-pressed'),'true');
body.dataset.viewfinderTurn = '270';
photoView.setGalleryPhotoOnly(true);
assert.equal(attributes.get('--photo-only-turn'),'90deg','Sensor changes and retries do not flip an open photo');
galleryViewerImage.click();
assert.equal(classes.has('is-photo-only'),false);
imageEvents.get('keydown')({key:'Enter',preventDefault(){}});
assert.equal(classes.has('is-photo-only'),true);
assert.equal(attributes.get('--photo-only-turn'),'-90deg','A new photo-only entry takes the current angle');
viewerEvents.get('keydown')({key:'Escape',preventDefault(){}});
assert.equal(classes.has('is-photo-only'),false);
assert.equal(galleryViewerImage.src,'photo.jpg','Changing viewer mode never reloads the image');
assert.deepEqual(locks,[true,false,true,false]);
assert.match(app,/openGalleryItem\(item, \{photoOnly: true\}\).catch/,'Gallery tiles open photo-only first');
assert.match(app,/setGalleryPhotoOnly\(photoOnly && !isGalleryVideoItem\(item\)\)/,'Video and direct edit shortcuts keep their controls');
assert.match(css,/\.gallery-viewer\.is-photo-only :is\(\.gallery-viewer__dock, \.gallery-delete-button\) \{\s*display: none;/);
assert.match(css,/@media \(orientation: portrait\) \{\s*\.gallery-viewer\.is-photo-only img\.is-landscape \{[^}]*width: 100dvh;\s*height: 100dvw;[^}]*rotate\(var\(--photo-only-turn, 90deg\)\)/);
console.log('UI cleanup passed: picker teardown, fixed portrait-sized chrome, landscape previews, header removal and frame geometry.');
