import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {readStoredZoomHaptics} from '../web/preferences.js';
const source=fs.readFileSync(new URL('../web/app.js',import.meta.url),'utf8');
let timers=[], pulses=[], stored=null;
const context=vm.createContext({
  state:{zoomHapticsEnabled:true,zoomHapticsGeneration:1,cameraActive:true},
  window:{localStorage:{getItem:()=>stored},setTimeout:(fn,delay)=>timers.push({fn,delay})},
  document:{hidden:false},navigator:{},
  performance:{now:()=>1000},
  getNativeBridge:()=>({hapticImpact:args=>{pulses.push(args);return Promise.resolve();}}),
});
globalThis.window=context.window;
vm.runInContext(source.match(/function vibrateZoomLevel\([^]*?\n}/)[0],context);
assert.equal(readStoredZoomHaptics(),true);
stored='0'; assert.equal(readStoredZoomHaptics(),false);
for(let index=0;index<4;index++) {
  timers=[];pulses=[];
  context.vibrateZoomLevel(index,1);
  timers.forEach(t=>t.fn()); assert.equal(pulses.length,index+1);
  assert.equal(timers.at(-1).delay,index*170);
  assert.ok(pulses.every(pulse=>pulse.style==='zoom'));
}
for(const reason of ['disabled','hidden','capture','stale','inactive']) {
  timers=[];pulses=[];
  context.state.zoomHapticsEnabled=reason!=='disabled';
  context.state.cameraCaptureInProgress=reason==='capture';
  context.state.cameraActive=reason!=='inactive';
  context.document.hidden=reason==='hidden';
  context.vibrateZoomLevel(2,reason==='stale'?0:1);
  timers.forEach(t=>t.fn()); assert.equal(pulses.length,0,reason);
}
vm.runInContext(source.match(/function announceZoomLevel\([^]*?\n}/)[0],context);
Object.assign(context.state,{zoomHapticsEnabled:true,cameraActive:true,cameraCaptureInProgress:false,
  cameraCropModeIndex:2,nativeCameraActive:true,nativeCameraReady:false,zoomAnnouncementPending:true});
timers=[];pulses=[];
context.announceZoomLevel();assert.equal(timers.length,0,'Wait for camera readiness');
assert.equal(context.state.zoomAnnouncementPending,true);
context.state.nativeCameraReady=true;
context.announceZoomLevel();timers.forEach(t=>t.fn());assert.equal(pulses.length,3,'Resume announces the saved zoom');
timers=[];context.state.zoomAnnouncementPending=true;
context.announceZoomLevel();assert.equal(timers.length,0,'Duplicate resume callbacks cannot repeat the pattern');
context.performance.now=()=>2000;
context.document.hidden=true;context.state.zoomAnnouncementPending=true;
context.announceZoomLevel();assert.equal(context.state.zoomAnnouncementPending,true,'Hidden wake stays pending');
context.document.hidden=false;context.announceZoomLevel();assert.equal(timers.length,3,'Visible return announces zoom again');
delete globalThis.window;
console.log('Zoom haptic counts, preference and cancellation guards passed.');
