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
assert.match(cameraCss,/\.camera-browser__photo[^}]*rotate\(90deg\)/);
assert.match(cameraCss,/\.camera-browser__frame[^}]*rotate\(90deg\)/);
assert.match(read('web/cameraBrowser.js'),/dialog.append\(grid, empty, status, returnEdge\)/);
assert.match(css,/width:min\(100vw,100dvh\);height:var\(--gallery-header-height\)/);
const normalizer=read('android/app/src/main/java/com/konocam/app/KonoImageNormalizer.java');
assert.match(normalizer,/if \(!fixedCanvas &&/);
assert.match(normalizer,/singleUseLab, false\)/,'Normal captures keep existing orientation behavior');
assert.match(read('android/app/src/main/java/com/konocam/app/KonoImageProcessor.java'),/filter.put\("previewFixedFrameCanvas", true\)/);
console.log('UI cleanup passed: picker teardown, fixed portrait-sized chrome, permanently clockwise previews, header removal and frame geometry.');
