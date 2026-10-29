import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source=fs.readFileSync(new URL('../web/app.js',import.meta.url),'utf8');
const context=vm.createContext({});
for(const name of ['isFrameDisabledCamera','isFrameCroppedToPhotoCamera']) {
 const start=source.indexOf(`function ${name}(`);
 vm.runInContext(source.slice(start,source.indexOf('\n}',start)+2),context);
}
const stock={id:49,name:'McDonald’s'};
const manual={...stock,universalOverlay:'camera-49:frame:mcdonald-photo'};
for(const filter of [stock,manual]) {
 assert.equal(context.isFrameDisabledCamera(filter),false);
 assert.equal(context.isFrameCroppedToPhotoCamera(filter),false);
}
const native=fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoImageProcessor.java',import.meta.url),'utf8');
assert(!native.includes('return filterId == 51;'));
assert(!native.includes('filterId == 49 || filterId == 50'));
assert(!native.includes('hasUniversalOverlay(filter) || filterId != 50'));
console.log('McDonald default/manual frame eligibility and placement policy match in web and Android.');
