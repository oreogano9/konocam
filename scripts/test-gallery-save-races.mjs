import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
function extract(start, end) {
  return source.slice(source.indexOf(start), source.indexOf(end, source.indexOf(start)));
}
let finish;
let exports = 0;
const context = vm.createContext({
  state: {}, gallerySaveButton: { disabled: false },
  exportSelectedGalleryItem: () => { exports++; return new Promise(resolve => { finish = resolve; }); },
});
vm.runInContext(extract('async function saveSelectedGalleryItem()', 'async function exportSelectedGalleryItem()'), context);
const first = context.saveSelectedGalleryItem();
await context.saveSelectedGalleryItem();
assert.equal(exports, 1, 'double tapping Save must export once');
assert.equal(context.gallerySaveButton.disabled, true);
finish();
await first;
assert.equal(context.gallerySaveButton.disabled, false);
context.exportSelectedGalleryItem = async () => { throw new Error('export failed'); };
await assert.rejects(context.saveSelectedGalleryItem(), /export failed/);
assert.equal(context.state.gallerySaveInProgress, false, 'failure must release Save lock');

let finishReplace;
const item = { id: 'a', fileUrl: 'a.jpg' };
const draft = { blob: {}, filename: 'edited.jpg' };
const other = { id: 'b' };
let cleared = 0;
let shown = 0;
let replacement;
const viewer = vm.createContext({
  state: { selectedGalleryItem: item, galleryPresetDraft: draft },
  Date, hasNativeGalleryFile: () => true,
  getNativeBridge: () => ({ replaceGalleryItemData: () => new Promise(resolve => { finishReplace = resolve; }) }),
  blobToDataUrl: async () => 'data:image/jpeg;base64,test',
  replaceGalleryItem: (old, next) => { replacement = next; },
  galleryViewerCamera: null,
  clearGalleryPresetDraft: () => { cleared++; },
  showGalleryViewerItem: () => { shown++; },
  syncGalleryPresetSelect: () => {}, renderGalleryWhenTransitionSafe: () => {},
});
vm.runInContext(extract('async function replaceSelectedGalleryItemWithDraft(', 'async function saveNativeGalleryItemToPhotos('), viewer);
const saving = viewer.replaceSelectedGalleryItemWithDraft(item, draft);
await new Promise(resolve => setImmediate(resolve));
viewer.state.selectedGalleryItem = other;
viewer.state.galleryPresetDraft = { blob: {}, sourceKey: 'b' };
finishReplace({ item: { id: 'a', fileUrl: 'a.jpg', cameraName: 'new' } });
await saving;
assert.equal(replacement.cameraName, 'new', 'saved gallery record still updates');
assert.equal(viewer.state.selectedGalleryItem, other, 'late save must not reopen source photo');
assert.equal(cleared, 0, 'late save must not clear another draft');
assert.equal(shown, 0, 'late save must not replace another preview');
console.log('Gallery save race tests passed.');
