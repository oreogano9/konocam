import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import {createCameraSamples,cameraSampleSize} from '../web/cameraSamples.js';

const nativeSource=fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java',import.meta.url),'utf8');
assert.match(nativeSource,/renderCameraSample[\s\S]*samples.get\(call.getString\("key"\)\)[\s\S]*call.resolve\(cached\); return/);
const app=fs.readFileSync(new URL('../web/app.js',import.meta.url),'utf8');
const recipe=app.slice(app.indexOf('async function cameraSampleRecipe('),app.indexOf('async function openCameraSamplePicker('));
assert.doesNotMatch(recipe,/getFilterOutputSize|getCameraStackSizingImage|currentCameraOverlayImages/);
const context={state:{singleUseLabEnabled:false},ensureLutBytes:async()=>new Uint8Array([1]),structuredClone,
  hashSample:async()=> 'a'.repeat(64),cameraSampleSize,bytesToBase64:()=> 'AQ==',defaults:{intensity:100},
  getFilterDefaultEffects:()=>({}),getDefaultImportedEffects:()=>({})};
vm.createContext(context);vm.runInContext(recipe,context);
const camera={filename:'camera-4',id:4,name:'135 GR',filters:[],overlayAssets:{}};
const first=await context.cameraSampleRecipe(camera);
const loadLut=context.ensureLutBytes;
context.ensureLutBytes=()=>{throw new Error('Cache identity must not load a LUT');};
const metadata=await context.cameraSampleRecipe(camera,null,{includeLut:false});
assert.equal(metadata.payload.lutBase64,undefined);
context.ensureLutBytes=loadLut;
for(const size of [[800,1200],[1800,900],[1,1]]) {
  context.state.currentCameraOverlayImages={frame:[{naturalWidth:size[0],naturalHeight:size[1]}]};
  assert.equal(JSON.stringify(await context.cameraSampleRecipe(camera)),JSON.stringify(first),'Selected shooting overlays must not change sample identity');
}
assert.deepEqual(cameraSampleSize('camera-46'),{width:1024,height:1024});
assert.deepEqual(cameraSampleSize('camera-25'),{width:1024,height:428});

const originalSet=globalThis.setTimeout,originalClear=globalThis.clearTimeout,originalDocument=globalThis.document;
const tasks=new Map();let next=0;
globalThis.setTimeout=(fn,delay)=>{if(delay===120){queueMicrotask(fn);return 0;}tasks.set(++next,{fn,delay});return next;};
globalThis.clearTimeout=id=>tasks.delete(id);
globalThis.document={hidden:false,addEventListener(){}};
const sourceHash='a'.repeat(64),disk=new Map(),cloud=new Map();let renders=0,online=true,cloudGate=null;
const preferences=new Map([[`kono-camera-sample-local:camera-4`,sourceHash]]);
const storage={getItem:key=>preferences.get(key)??null,setItem:(key,value)=>preferences.set(key,value),removeItem:key=>preferences.delete(key)};
const bridge={getCameraSample:async({key})=>disk.get(key)||{missing:true},
  syncCameraSample:async({key})=>{
    if(cloudGate)await cloudGate;
    if(!online)throw new Error('offline');
    if(cloud.has(key)){disk.set(key,cloud.get(key));return {...cloud.get(key),synced:true};}
    if(disk.has(key)){cloud.set(key,disk.get(key));return {...disk.get(key),synced:true};}
    return {missing:true,synced:true};
  },renderCameraSample:async({key})=>{renders++;const result={fileUrl:'cached-'+key,frameFileUrl:'frame-'+key};disk.set(key,result);return result;}};
let fullRecipes=0;
const make=changed=>createCameraSamples({storage,cameras:()=>[camera],recipe:async(_camera,_size,options)=>{
  if(options?.includeLut===false)return metadata;
  fullRecipes++;return first;
},bridge:()=>bridge,toUrl:x=>x,safe:()=>true,changed,defaultSource:()=>{throw new Error('Unexpected source');}});
async function visit(samples) {
  samples.setActive(true);
  const [id,job]=[...tasks].find(([,job])=>job.delay===200);tasks.delete(id);await job.fn();
}
try {
  let changes=0;
  const initial=make(()=>changes++);await visit(initial);initial.setActive(false);
  assert.equal(renders,1);assert.equal(cloud.size,1);assert.equal(changes,1,'Cloud confirmation must not repaint an identical local preview');
  online=false;
  const restarted=make(()=>{});
  assert.ok(restarted.get(camera.filename).url,'Restart displays saved artwork before any timer/network work');
  const beforeRestart=fullRecipes;
  await visit(restarted);restarted.setActive(false);
  assert.equal(fullRecipes,beforeRestart,'Unchanged cached samples must not load/decrypt LUTs after restart');
  assert.ok(restarted.get(camera.filename).url);assert.equal(renders,1,'Offline restart reuses durable local files');
  online=true;disk.clear();
  const otherPhone=make(()=>{});await visit(otherPhone);otherPhone.setActive(false);
  assert.ok(otherPhone.get(camera.filename).url);assert.equal(renders,1,'Second device downloads existing cloud artwork instead of rendering');
  let resolveCloud,displayed=false;cloudGate=new Promise(resolve=>resolveCloud=resolve);
  const slowCloud=make(()=>displayed=true),visitPromise=visit(slowCloud);
  for(let i=0;i<50&&!displayed;i++)await new Promise(resolve=>originalSet(resolve,1));
  assert.ok(slowCloud.get(camera.filename).url,'Local artwork must be available before a slow network check completes');
  resolveCloud();await visitPromise;slowCloud.setActive(false);assert.equal(renders,1);
  online=false;disk.clear();
  const lostLocal=make(()=>{}),beforeMissing=fullRecipes;
  await visit(lostLocal);lostLocal.setActive(false);
  assert.equal(renders,2,'Genuinely missing local and cloud files still regenerate');
  assert.equal(fullRecipes,beforeMissing+1,'Real misses get the complete render payload');
  const oldKey=lostLocal.get(camera.filename).key;
  metadata.payload.effects.exposure={enabled:true,value:.3};
  first.payload.effects.exposure={enabled:true,value:.3};
  const adjusted=make(()=>{});
  await visit(adjusted);adjusted.setActive(false);
  assert.notEqual(adjusted.get(camera.filename).key,oldKey,'Changed saved recipe invalidates only its sample');
  assert.equal(renders,3);
} finally {globalThis.setTimeout=originalSet;globalThis.clearTimeout=originalClear;globalThis.document=originalDocument;}
console.log('Camera sample reuse passed: stable isolated recipes, immediate local display, offline restart, cross-device cloud reuse, native duplicate-render guard.');
