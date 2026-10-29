import fs from 'node:fs';
import assert from 'node:assert/strict';

const app = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const source = app.slice(app.indexOf('function getFilterOutputSize('), app.indexOf('function fitSizeWithinMax('));
const size = new Function(`${source}; return getFilterOutputSize;`)();
for (const [w, h] of [[4032, 6048], [6048, 4032]]) {
  const result = size('camera-25', w, h, 4032);
  assert.equal(Math.max(result.width, result.height), 4032);
  assert.ok(Math.abs(Math.min(result.width, result.height) / 4032 - .41841003) < 1 / 4032);
  assert.equal(result.width > result.height, w > h);
}
assert.deepEqual(size('camera-46', 4032, 6048, 4032), {width:4032, height:4032});
const shell = fs.readFileSync(new URL('../web/adaptiveShell.js', import.meta.url), 'utf8');
assert.ok(shell.includes('.42553192'));
assert.ok(shell.includes('183.325 * scale'));
console.log('ROMA output orientation, ratio, square sizing and preview checks passed.');
