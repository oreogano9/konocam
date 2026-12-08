import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {createDoubleExposure,exposureCamera,guideGeometry,DOUBLE_EXPOSURE_AVAILABLE,DOUBLE_EXPOSURE_CAMERA} from '../web/doubleExposure.js';

assert.equal(exposureCamera(DOUBLE_EXPOSURE_CAMERA,false),'camera-4');
assert.equal(exposureCamera(DOUBLE_EXPOSURE_CAMERA,true),'camera-37');
assert.equal(exposureCamera('camera-46',true),'camera-46');
for(const angle of [0,90,180,270]) {
  const g=guideGeometry(100,150,1200,1800,angle);
  assert.equal(g.rotation,angle);
  const sideways=angle%180===90;
  assert.ok((sideways?g.height:g.width)>=100);
  assert.ok((sideways?g.width:g.height)>=150);
  assert.equal(g.width/g.height,2/3);
  const fit=guideGeometry(349,597,1200,1600,angle,'contain');
  assert.ok((sideways?fit.height:fit.width)<=349);
  assert.ok((sideways?fit.width:fit.height)<=597);
}
const bridge=fs.readFileSync('android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java','utf8');
assert.equal(DOUBLE_EXPOSURE_AVAILABLE,false);
assert.match(bridge,/boolean DOUBLE_EXPOSURE_AVAILABLE = false/);
assert.match(bridge,/!DOUBLE_EXPOSURE_AVAILABLE && capture\.payload\(\)\.optBoolean\("doubleExposure",false\)\) continue/);
const app=fs.readFileSync('web/app.js','utf8');
assert.match(app,/if \(DOUBLE_EXPOSURE_AVAILABLE\) \{\s*document\.body\.classList\.add\("double-exposure-available"\);\s*doubleExposure = createDoubleExposure/);
const catalogContext=vm.createContext({
  DOUBLE_EXPOSURE_AVAILABLE,DOUBLE_EXPOSURE_CAMERA,structuredClone,
  CAMERA_CATALOG_PATH:'catalog',fetchJson:async()=>[{filename:'camera-4',name:'135 GR'}],
  isBnwCamera:()=>true,KODAK_FUNSAVER_PROFILES:[],state:{filterMap:new Map()},
});
const loadCatalog=app.slice(app.indexOf('async function loadFilterCatalog('),app.indexOf('\nfunction isBnwCamera('));
vm.runInContext(loadCatalog,catalogContext);
assert.equal((await catalogContext.loadFilterCatalog()).length,1);
assert.equal(catalogContext.state.filterMap.has(DOUBLE_EXPOSURE_CAMERA),false,'Minilux GR cannot be selected');
assert.match(fs.readFileSync('web/settingsPage.js','utf8'),/if \(DOUBLE_EXPOSURE_AVAILABLE\) \{\s*move\('doubleExposureGuideToggle'/);
assert.match(bridge,/completeExposureCapture\(pendingCapture,payload,original,item/);
assert.match(bridge,/queueRecovery\(capture\)/);
assert.match(bridge,/firstExposureId/);
const html=fs.readFileSync('web/index.html','utf8');
assert.match(html,/doubleExposureGuideToggle/);
assert.match(html,/cameraDoubleExposureButton/);

class Node {
  handlers=new Map();style={};dataset={};attrs={};naturalWidth=1200;naturalHeight=1800;clientWidth=100;clientHeight=150;
  addEventListener(name,handler){if(!this.handlers.has(name))this.handlers.set(name,[]);this.handlers.get(name).push(handler);}
  setAttribute(key,value){this.attrs[key]=value;}
  getAttribute(key){return this[key]??null;}
  removeAttribute(key){delete this[key];}
  async fire(name,detail){for(const handler of this.handlers.get(name)||[])await handler({detail,stopPropagation(){}});}
}
const nodes=new Map(['#cameraDoubleExposureButton','#doubleExposureGuide','#cameraPreviewSlot','#doubleExposureGuideToggle'].map(id=>[id,new Node()]));
const prefs=new Map();
globalThis.localStorage={getItem:key=>prefs.get(key)??null,setItem:(key,value)=>prefs.set(key,value)};
globalThis.document=new Node();document.querySelector=id=>nodes.get(id);
const classes=new Set();document.body={classList:{contains:name=>classes.has(name)}};
globalThis.window={innerWidth:349,innerHeight:597,Capacitor:{convertFileSrc:url=>'local/'+url}};
globalThis.screen={orientation:{angle:0}};
globalThis.ResizeObserver=class {observe(){}};
let selected='camera-4',status={pending:false},resets=0;
const api={getDoubleExposureState:async()=>status,resetDoubleExposure:async()=>{resets++;status={pending:false};}};
const control=createDoubleExposure({bridge:()=>api,camera:()=>selected,busy:()=>false});
await control.refresh();
assert.equal(control.enabled(),false);
assert.equal(control.ready(),false);
const button=nodes.get('#cameraDoubleExposureButton'),guide=nodes.get('#doubleExposureGuide'),toggle=nodes.get('#doubleExposureGuideToggle');
await button.fire('click');
assert.equal(prefs.get('kono-double-exposure'),'1');
assert.equal(button.attrs['aria-pressed'],'true');
assert.equal(control.ready(),true);
status={pending:true,camera:selected,fileUrl:'file://guide.png',revision:'first-1',firstId:'first',angle:90};
await control.refresh();
let releaseReset;
api.resetDoubleExposure=()=>new Promise(resolve=>{releaseReset=resolve;});
const changing=button.fire('click');
control.layout();assert.equal(button.disabled,true,'Layout cannot re-enable a pending toggle');
await button.fire('click');
releaseReset();await changing;
assert.equal(prefs.get('kono-double-exposure'),'0','Repeated taps cannot double-toggle');
api.resetDoubleExposure=async()=>{resets++;status={pending:false};};
await button.fire('click');
status={pending:true,camera:selected,fileUrl:'file://guide.png',revision:'first-1',firstId:'first',angle:90};
await control.refresh();
assert.equal(control.pending(),true);
assert.equal(guide.hidden,false);
assert.match(guide.src,/capture=first-1/);
assert.match(guide.style.transform,/rotate\(90deg\)/);
toggle.checked=false;await toggle.fire('change');
assert.equal(guide.hidden,true);
assert.equal(control.pending(),true,'Hiding guidance does not discard the pair');
prefs.set('kono-double-exposure-guide','1');
const second=control.beginCapture('second-shot');
assert.equal(second.doubleExposureFirstId,'first');
assert.throws(()=>control.beginCapture('extra-shot'),/not ready/);
await document.fire('kono:photo-exposed',{requestId:'different-shot'});
assert.equal(guide.hidden,false,'Unrelated shutter events cannot hide the guide');
await document.fire('kono:photo-exposed',{requestId:'second-shot'});
assert.equal(guide.hidden,true,'The native exposure/haptic event hides the first-shot guide immediately');
await control.refresh();
assert.equal(guide.hidden,true,'A stale pending-state refresh cannot restore the exposed guide');
control.settleCapture('second-shot',null);assert.equal(guide.hidden,false,'An acquisition failure restores guidance for the retry');
status={...status,revision:'first-2'};await control.refresh();
assert.equal(guide.hidden,false,'The next pair can show its new guide');
classes.add('viewfinder-expanded');control.layout();
assert.ok(parseFloat(guide.style.width)>=nodes.get('#cameraPreviewSlot').clientHeight);
classes.clear();
const restored=createDoubleExposure({bridge:()=>api,camera:()=>selected,busy:()=>false});
await restored.refresh();assert.equal(restored.pending(),true);assert.equal(guide.hidden,false);
selected=DOUBLE_EXPOSURE_CAMERA;prefs.set('kono-double-exposure','0');
await control.refresh();
assert.equal(control.enabled(),true,'Minilux GR stays enabled despite the general toggle');
assert.equal(control.pending(),false,'Cannot reuse another camera\'s first image');
const before=resets;await button.fire('click');assert.equal(resets,before,'A click cannot disable the mixed camera');
status={pending:false,blocked:true};await control.refresh();assert.equal(control.ready(),false);
status={pending:false};await control.refresh();
assert.equal(control.beginCapture('first-shot').doubleExposureFirstId,'');
assert.equal(control.inFlight(),true,'Aspect remains locked even after the first file becomes durable');
await document.fire('kono:photo-exposed',{requestId:'first-shot'});
assert.equal(control.pending(),false,'The shutter event cannot invent a first exposure');
assert.equal(control.ready(),false,'Do not accept a second shot until the first is durable');
control.settleCapture('first-shot',{doubleExposure:{pending:true,camera:selected,firstId:'mixed-first',revision:'mixed-first-4',fileUrl:'file://mixed.jpg'}});
assert.equal(control.ready(),true);
assert.equal(control.inFlight(),false);
assert.equal(control.pending(),true);
assert.equal(control.beginCapture('mixed-second').doubleExposureFirstId,'mixed-first');
control.settleCapture('mixed-second',{doubleExposure:{pending:false}});
assert.equal(control.pending(),false);
assert.equal(guide.hidden,true);
assert.match(fs.readFileSync('web/styles.css','utf8'),/#viewfinderDoubleExposureButton \{ grid-column: 6/);
const css=fs.readFileSync('web/adaptiveShell.css','utf8');
assert.match(css,/body:not\(\.double-exposure-available\) :is\(\.camera-double-exposure,#viewfinderDoubleExposureButton,#doubleExposureGuide\) \{display:none!important;/);
assert.match(css,/body.native-camera-active \.camera-preview-slot #doubleExposureGuide \{opacity:\.38;/,'Guide survives the native shell image-hiding rule');
assert.match(css,/double-exposure-button-on\.png/);
assert.match(css,/\.camera-double-exposure \{\s+pointer-events:auto/,'Button overrides the artwork parent hit-test rule');
assert.match(css,/#doubleExposureGuide \{position:absolute/,'Guide overrides the generic relative artwork image rule');
assert.match(css,/background:transparent var\(--exposure-button-art\) center\/contain no-repeat!important/,'Generic hover cannot erase the button asset');
assert.match(css,/transform:rotate\(90deg\)!important/,'Disabled state cannot rotate the button away');
assert.match(css,/body.viewfinder-expanded \.camera-double-exposure \{display:none!important;/,'Full-screen shooting has no double-exposure button');
assert.match(fs.readFileSync('web/adaptiveShell.js','utf8'),/cameraDoubleExposureButton'\), 723, 360, 98, 98/,'Button is between flash and eyepiece');
assert.match(bridge,/deferFirstExposure\(pendingCapture,payload,existing,captureMs,startedAt\)/);
assert.match(bridge,/imageProcessor\.exposureSensorLayer\(original,payload,true\)/,'Guide creation is unfiltered');
assert.match(bridge,/if\(galleryStore\.findByCaptureId\("double-"\+capture\.id\)!=null\)return null/,'Recovered completed second shot must not become a new first');
assert.match(bridge,/result=processPayload\(mergedPayload,combinedOriginal/,'Normal camera filters are applied to the raw combination');
console.log('Double exposure recipe, guide geometry, recovery and UI checks passed.');
