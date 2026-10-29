import fs from 'node:fs';
import assert from 'node:assert/strict';
import vm from 'node:vm';

const source = fs.readFileSync('web/app.js', 'utf8');
const begin = source.indexOf('function handleGallerySwipeStart(event)');
const end = source.indexOf('async function selectFilter(', begin);
const swipe = source.slice(begin, end);
const header = {style:{}};
const gallery = {scrollLeft:0, scrollTop:0, style:{}, querySelector:()=>header};
const state = {cameraActive:false, gallerySelectionMode:false, gallerySwipe:{active:false}};
let opened = 0;
const context = {
  state, mobileGallery:gallery, window:{scrollY:0, innerHeight:349}, cameraSamplePicker:null,galleryHoldMenu:null,
  isMobileView:()=>true, isGalleryLandscapeLayout:()=>true,
  firstTouch:event=>event.changedTouches[0], GALLERY_CAMERA_PREWARM_DISTANCE:30,
  prepareCameraReturnFromGallery:()=>{}, cancelPreparedCameraReturnFromGallery:()=>{},
  openCameraFromGallery:()=>opened++,
};
vm.createContext(context);
vm.runInContext(swipe, context);
const target = {closest:selector=>selector === 'button' || selector === '.mobile-gallery__item' ? {} : null};
function event(x, y, type='touchmove') {
  return {type,target,changedTouches:[{clientX:x,clientY:y,identifier:1}],preventDefault(){}};
}
context.handleGallerySwipeStart(event(20,100,'touchstart'));
context.handleGallerySwipeMove(event(110,105));
assert.equal(state.gallerySwipe.axis, 'right');
context.handleGallerySwipeEnd(event(110,105,'touchend'));
assert.equal(opened,1);
gallery.scrollLeft = 100;
context.handleGallerySwipeStart(event(20,100,'touchstart'));
context.handleGallerySwipeMove(event(110,105));
assert.equal(state.gallerySwipe.active,false,'normal scrolling away from gallery start must not exit');
assert.match(source, /adaptiveShellEnabled\(\) \? 12 : 80/);
assert.match(source, /async function initializeApp\(\) \{\s+startAdaptiveShell/);
const css = fs.readFileSync('web/adaptiveShell.css','utf8');
assert.match(css, /native-camera-active\.minimal-camera-shell[\s\S]*?opacity:1/);
console.log('Minimal shell visibility, startup, small aperture, and edge-swipe checks passed.');
