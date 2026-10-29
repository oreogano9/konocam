import assert from 'node:assert/strict';
import fs from 'node:fs';

const app = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const modules = ['preferences', 'webRenderer', 'colorMath', 'rainbowColor', 'cloudSettings'];
for (const file of modules) {
  const namespace = await import(`../web/${file}.js`);
  const specifier = `./${file}.js`;
  const statement = [...app.matchAll(/import\s*\{([^}]+)\}\s*from\s*["']([^"']+)["']/g)].find(match => match[2] === specifier);
  assert.ok(statement, `Coordinator imports ${file}`);
  for (const binding of statement[1].split(',').map(value => value.trim()).filter(Boolean)) {
    const name = binding.split(/\s+as\s+/)[0];
    assert.ok(name in namespace, `${file} supplies ${name}`);
  }
  assert.ok(!fs.readFileSync(new URL(`../web/${file}.js`, import.meta.url), 'utf8').includes('from "./app.js"'), 'No circular coordinator dependency');
}
const main = app.indexOf('\nmain();');
const controller = app.indexOf('= createCloudSettings({');
assert.ok(controller > app.indexOf('const state = {') && controller < main, 'Cloud controller is initialized after state, before startup');
assert.match(app, /createProgram\(gl, vertexShaderSource/);
assert.match(app, /initializeGeometry\(gl, state.programs.lookup\)/);
assert.match(app, /selectRainbowColorIndex\(rgba, width, height, state.overlaySelections\?\.rainbowFallback \?\? 0\)/);
for (const name of ['readStoredTheme', 'createShader', 'createProgram', 'selectRainbowColorIndex', 'pollNativeCloudSyncProgress']) {
  assert.ok(!app.includes(`function ${name}(`), `${name} has one implementation outside the coordinator`);
}
console.log('Module boundaries passed: named exports link, no coordinator cycles, explicit renderer/fallback dependencies and startup order.');
