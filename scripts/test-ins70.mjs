import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const start = source.indexOf('function getFilterOutputSize(');
const end = source.indexOf('\nfunction fitSizeWithinMax', start);
const sandbox = { MOBILE_SAVE_MAX_SIDE: 4032, isSquareStyle: (f) => f === 'camera-46' || f === 'camera-5', getCameraStackSizingImage: () => null, fitSizeWithinMax: (width,height) => ({width,height}) };
vm.createContext(sandbox);
vm.runInContext(source.slice(start,end),sandbox);
for (const [width,height,limit,side] of [[4032,3024,2800,2800],[3024,4032,2800,2800],[1200,800,2800,1200]]) {
  const result = sandbox.getFilterOutputSize('camera-46',width,height,limit);
  assert.equal(result.width,side); assert.equal(result.height,side);
}
assert.equal(sandbox.getFilterOutputSize('camera-48',2000,3000,4000).height,3000);
const recipeSandbox={state:{singleUseLabEnabled:false,focusSoftnessEnabled:false,darkGrainEnabled:false},structuredClone,
  hashSample:async()=> 'a'.repeat(64),cameraSampleSize:()=>({width:1024,height:1024}),defaults:{intensity:100},getFilterDefaultEffects:()=>({})};
vm.createContext(recipeSandbox);
vm.runInContext(source.slice(source.indexOf('async function cameraSampleRecipe('),source.indexOf('\nasync function openCameraSamplePicker(')),recipeSandbox);
const cameras=JSON.parse(fs.readFileSync(new URL('../web/nomo-cameras/cameras.json',import.meta.url),'utf8'));
assert.equal((await recipeSandbox.cameraSampleRecipe(cameras.find(c=>c.id===46),null,{includeLut:false})).frameGeometryVersion,2);
assert.equal((await recipeSandbox.cameraSampleRecipe(cameras.find(c=>c.id===37),null,{includeLut:false})).frameGeometryVersion,undefined,'Unrelated sample cache keys stay unchanged');
assert.match(source,/"camera-37": \{\s*exposure: 0\.15,\s*\}/,'Minilux defaults to a slight exposure lift');
for(const id of [42,48,49,50,51])assert.equal((await recipeSandbox.cameraSampleRecipe(cameras.find(c=>c.id===id),null,{includeLut:false})).frameGeometryVersion,3,'Changed frame geometry refreshes only its own samples');
const processor = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoImageProcessor.java',import.meta.url),'utf8');
assert.ok(processor.includes('Skin46/Common/film-for-photo.')); // PNG and packaged WebP.
assert.ok(processor.includes('if (owned || !reusableAssetsActive) coverage.recycle()'));
const store = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoGalleryStore.java',import.meta.url),'utf8');
assert.ok(store.includes('id + "-transparent.png"'));
assert.ok(store.includes('name.startsWith(id + "-")')); // Companion included in deletion.
console.log('INS 70 square sizing and transparent companion invariants passed.');
// FISHEYE (camera-5) prints square like INS 70: its lens is a circle.
assert.deepEqual({...sandbox.getFilterOutputSize('camera-5',4032,3024,2800)},{width:2800,height:2800});
