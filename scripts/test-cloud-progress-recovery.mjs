import assert from 'node:assert/strict';
import {createCloudSettings} from '../web/cloudSettings.js';

class Element {
  children = [];
  attrs = {};
  dataset = {};
  value = '';
  checked = false;
  hidden = true;
  rawText = '';
  append(...children) { this.children.push(...children); }
  replaceChildren(...children) { this.children = children; }
  setAttribute(key, value) { this.attrs[key] = String(value); }
  get childElementCount() { return this.children.length; }
  set textContent(value) { this.rawText = value; this.children = []; }
  get textContent() { return this.rawText + this.children.map(child => child.textContent).join(''); }
}
const names = ['cloudSyncEnabledToggle','cloudSyncCameraToggle','cloudSyncBucketInput','cloudSyncRegionInput','cloudSyncPrefixInput','cloudSyncAccessKeyInput','cloudSyncSecretKeyInput','cloudSyncSessionTokenInput','cloudSyncSaveButton','cloudSyncStatus','galleryCloudSyncProgress'];
const elements = Object.fromEntries(names.map(name => [name, new Element()]));
const document = {
  hidden: false,
  createElement: () => new Element(),
  createElementNS: (namespaceURI) => Object.assign(new Element(), {namespaceURI}),
  createTextNode: text => Object.assign(new Element(), {rawText: String(text)}),
};
let prompts = 0, polls = 0, reloads = 0, renders = 0, timerStarts = 0, timerStops = 0;
let status = {enabled:true, configured:true, queued:5, lastError:'SocketException: Socket closed', galleryRevision:1, installedVersionCode:72};
const bridge = {
  async getCloudSyncStatus() { polls++; return status; },
  async setCloudSyncMode(value) { assert.equal(value.mode, document.hidden ? 'background' : 'camera'); return status; },
};
globalThis.document = document;
globalThis.window = {
  confirm: () => {prompts++; return false;},
  alert: () => {},
  setInterval: () => ++timerStarts,
  clearInterval: () => timerStops++,
};
const state = {cameraActive:true, galleryItems:[], captureInProgress:false, gallerySelectionMode:false};
const cloud = createCloudSettings({
  state, elements, getNativeBridge:()=>bridge, getNativePlatform:()=> 'android',
  setStatus() {}, isGallerySurfaceVisible:()=>true,
  async loadCombinedGalleryItems() {reloads++; return [{id:'photo'}];},
  renderGalleryWhenTransitionSafe() {renders++;},
});
const indicator = elements.galleryCloudSyncProgress;
cloud.updateGalleryCloudSyncProgress({...status,uploading:true,uploadTotal:5,uploadCompleted:1});
assert.equal(indicator.textContent,'2/5');
assert.match(indicator.children[0].attrs['aria-label'],/Uploading 2\/5/);
cloud.updateGalleryCloudSyncProgress({...status,syncPhase:'Checking photos 2/10'});
assert.equal(indicator.children[0].textContent,'2/10');
cloud.updateGalleryCloudSyncProgress(status);
assert.match(indicator.children[0].attrs['aria-label'],/retry pending/);
cloud.updateGalleryCloudSyncProgress({...status,queued:0,lastError:''});
assert.equal(indicator.hidden,true);
cloud.updateGalleryCloudSyncProgress({...status,enabled:false,queued:0,nearby:{enabled:true,sendingTotal:3,sendingDone:1,receivingTotal:4,receivingDone:1}});
assert.equal(indicator.hidden,false,'Nearby arrows work even with cloud backup disabled');
assert.equal(indicator.textContent,'32');
assert.match(indicator.children[0].attrs['aria-label'],/Receiving 3 nearby/);
assert.match(indicator.children[1].attrs['aria-label'],/Sending 2 nearby/);
cloud.updateGalleryCloudSyncProgress({...status,queued:5,nearby:{enabled:true,sendingTotal:3,sendingDone:1}});
assert.equal(indicator.textContent,'7','One upload icon combines outstanding local and cloud deliveries');
cloud.updateGalleryCloudSyncProgress({...status,queued:0,lastError:'',nearby:{enabled:true,sendingTotal:3,sendingDone:3,receivingTotal:4,receivingDone:4}});
assert.equal(indicator.hidden,true,'Idle nearby sync leaves no indicator');

await cloud.pollNativeCloudSyncProgress();
await cloud.pollNativeCloudSyncProgress();
assert.equal(reloads,1);
assert.equal(renders,1);
state.captureInProgress=true;
status={...status,galleryRevision:2};
await cloud.pollNativeCloudSyncProgress();
assert.equal(reloads,1,'Do not refresh gallery during capture');
state.captureInProgress=false;
await cloud.pollNativeCloudSyncProgress();
assert.equal(reloads,2);
status={...status,updateReady:true,updateVersionCode:73,updateVersion:'test'};
await cloud.pollNativeCloudSyncProgress();
await cloud.pollNativeCloudSyncProgress();
assert.equal(prompts,1,'Only prompt once for the same ready update');
status={...status,updateVersionCode:72};
await cloud.pollNativeCloudSyncProgress();
assert.equal(prompts,1,'Do not offer an already installed version');

let resolveStatus;
bridge.getCloudSyncStatus=()=>new Promise(resolve=>{resolveStatus=resolve;});
elements.cloudSyncBucketInput.value='before';
const settings=cloud.setupNativeCloudSyncSettings();
elements.cloudSyncBucketInput.value='edited while waiting';
resolveStatus({...status,bucket:'remote value'});
await settings;
assert.equal(elements.cloudSyncBucketInput.value,'edited while waiting');
bridge.getCloudSyncStatus=async()=>status;
elements.cloudSyncSessionTokenInput.value='old token';
elements.cloudSyncSecretKeyInput.value='old secret';
status={...status,hasSessionToken:true,hasSecret:true};
await cloud.setupNativeCloudSyncSettings();
assert.equal(elements.cloudSyncSessionTokenInput.value,'');
assert.equal(elements.cloudSyncSecretKeyInput.value,'');
assert.equal(elements.cloudSyncSessionTokenInput.placeholder,'Stored securely; leave blank to keep');
assert.equal(elements.cloudSyncSecretKeyInput.placeholder,'Stored securely; leave blank to keep');
status={...status,hasSessionToken:false,hasSecret:false};
await cloud.setupNativeCloudSyncSettings();
assert.equal(elements.cloudSyncSessionTokenInput.placeholder,'Optional');
assert.equal(elements.cloudSyncSecretKeyInput.placeholder,'Required');
await cloud.setNativeCloudSyncMode('camera');
assert.equal(timerStarts,1);
document.hidden=true;
await cloud.setNativeCloudSyncMode('camera');
assert.equal(timerStops,1);
cloud.stopNativeCloudSyncProgressPolling();
delete globalThis.document;
delete globalThis.window;
console.log('Cloud controller passed: progress icons, capture-safe reloads, update deduplication, dirty settings and timer lifecycle.');
