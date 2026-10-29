import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const source = readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const fn = source.match(/function getGalleryGridColumnCount\(\) \{[^]*?\n\}/)[0];
const context = vm.createContext({
  state: { galleryDisplayLimit: 'default', galleryTwoColumn: true },
  landscape: false,
  galleryGrid: {},
  window: { getComputedStyle: () => ({ gridTemplateColumns: '300px' }) },
});
vm.runInContext('function isGalleryLandscapeLayout() { return landscape; }\n' + fn, context);
assert.equal(context.getGalleryGridColumnCount(), 1);
context.state.galleryTwoColumn = false;
assert.equal(context.getGalleryGridColumnCount(), 2);
context.landscape = true;
assert.equal(context.getGalleryGridColumnCount(), 1);
context.landscape = false;
context.state.galleryDisplayLimit = 'infinite';
assert.equal(context.getGalleryGridColumnCount(), 1);
console.log('Gallery column sizing tests passed.');
