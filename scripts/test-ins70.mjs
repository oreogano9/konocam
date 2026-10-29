import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const start = source.indexOf('function getFilterOutputSize(');
const end = source.indexOf('\nfunction fitSizeWithinMax', start);
const sandbox = { getCameraStackSizingImage: () => null, fitSizeWithinMax: (width,height) => ({width,height}) };
vm.createContext(sandbox);
vm.runInContext(source.slice(start,end),sandbox);
for (const [width,height,limit,side] of [[4032,3024,2800,2800],[3024,4032,2800,2800],[1200,800,2800,1200]]) {
  const result = sandbox.getFilterOutputSize('camera-46',width,height,limit);
  assert.equal(result.width,side); assert.equal(result.height,side);
}
assert.equal(sandbox.getFilterOutputSize('camera-48',2000,3000,4000).height,3000);
const processor = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoImageProcessor.java',import.meta.url),'utf8');
assert.ok(processor.includes('Skin46/Common/film-for-photo.')); // PNG and packaged WebP.
assert.ok(processor.includes('if (owned || !reusableAssetsActive) coverage.recycle()'));
const store = fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoGalleryStore.java',import.meta.url),'utf8');
assert.ok(store.includes('id + "-transparent.png"'));
assert.ok(store.includes('name.startsWith(id + "-")')); // Companion included in deletion.
console.log('INS 70 square sizing and transparent companion invariants passed.');
