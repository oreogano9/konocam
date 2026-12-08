import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const source = fs.readFileSync(new URL('../web/app.js', import.meta.url), 'utf8');
const declaration = 'let styleBrowserOrientationActive = false;';
const startup = source.indexOf('\nmain();');
assert.ok(startup > 0, 'Find the actual startup invocation');
assert.equal(source.split(declaration).length, 2, 'Exactly one orientation state declaration');
assert.ok(source.indexOf(declaration) < startup, 'Orientation state must exist before startup');
const start = source.indexOf('function syncGalleryOrientation() {');
const end = source.indexOf('\nfunction isGalleryLandscapeLayout()', start);
const sync = source.slice(start, end);
const context = {
  document: {body: {classList: {toggle() {}}}},
  state: {galleryRotationEnabled: true, mobileSettingsOpen: false,
    cameraOrientationSettling: false, galleryOrientationRequested: true},
  getNativeBridge: () => null,
};
// Run the actual startup orientation function with the flag at its source-order
// position. This reproduces the temporal-dead-zone failure in Beta66.
const program = source.indexOf(declaration) < startup
  ? `${declaration}\nsyncGalleryOrientation();\n${sync}`
  : `syncGalleryOrientation();\n${declaration}\n${sync}`;
assert.doesNotThrow(() => vm.runInNewContext(program, context));
const requests=[];
context.cameraPageAngle=90;
context.getNativeBridge=()=>({setGalleryOrientation:async request=>requests.push(request)});
vm.runInNewContext(`${declaration}\n${sync}
state.galleryPhotoOnly = true;
syncGalleryOrientation();
cameraPageAngle = 270;
syncGalleryOrientation();
state.galleryPhotoOnly = false;
syncGalleryOrientation();`,{...context});
assert.equal(requests.length,2,'Sensor changes while viewing do not issue a second orientation request');
assert.equal(requests[0].locked,true);
assert.equal(requests[1].locked,undefined);
assert.equal(requests[1].enabled,true,'Leaving the photo restores gallery rotation');
console.log('Startup orientation regression passed: native UI binding can read the flag before asynchronous initialization.');
