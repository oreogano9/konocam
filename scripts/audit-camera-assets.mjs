import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { photoRegion } from '../web/overlayCatalog.js';

const root = path.resolve(fileURLToPath(new URL('../web/nomo-cameras/', import.meta.url)));
const cameras = JSON.parse(fs.readFileSync(path.join(root, 'cameras.json'), 'utf8'));
const seen = new Set();
const failures = [];
const records = [];
for (const camera of cameras) {
  const issues = [];
  if (seen.has(camera.filename)) issues.push('duplicate camera filename');
  seen.add(camera.filename);
  const assets = [camera.lutPath, camera.specificPath, ...Object.values(camera.overlayAssets ?? {}).flat()].filter(Boolean);
  if (!camera.custom && !camera.lutPath) issues.push('missing LUT reference');
  for (const asset of new Set(assets)) {
    const resolved = path.resolve(root, asset);
    if (!resolved.startsWith(root + path.sep)) issues.push(`unsafe asset path: ${asset}`);
    else if (!fs.existsSync(resolved) || fs.statSync(resolved).size === 0) issues.push(`missing or empty asset: ${asset}`);
  }
  for (const effect of camera.filters ?? []) {
    if (effect.params?.region && !photoRegion(effect.params.region)) issues.push(`invalid ${effect.type} region`);
  }
  if (issues.length) failures.push({camera:camera.name, filename:camera.filename, issues});
  records.push({camera:camera.name, filename:camera.filename, assets:new Set(assets).size, issues});
}
console.log(JSON.stringify({
  scope:'Catalog references, nonempty files, filename uniqueness, and region syntax only; not visual or original processing parity.',
  cameras:cameras.length, passed:records.filter(record=>!record.issues.length).length, failures, records,
}, null, 2));
if (failures.length) process.exitCode = 1;
