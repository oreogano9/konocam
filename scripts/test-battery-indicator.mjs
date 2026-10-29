import assert from 'node:assert/strict';
import fs from 'node:fs';
import {createHash} from 'node:crypto';
import {BATTERY_DEFAULTS,BATTERY_APPEARANCE_KEY,BATTERY_WINDOWS,normalizeBatteryAppearance,readBatteryAppearance,batteryGlow} from '../web/batteryIndicator.js';
import {batteryDisplay} from '../web/cameraShellAssets.js';
import {isSettingsKey} from '../web/settingsSync.js';
assert.deepEqual(BATTERY_DEFAULTS,{plasticOpacity:14,plasticBlend:'screen',lightTexture:8,glowStrength:40,glowReach:10,pulseMinOpacity:50});
for(const bad of [null,undefined,NaN,'',false,'unknown'])assert.equal(batteryDisplay(bad,true).known,false);
for(const [level,count,color] of [[0,1,'red'],[10,1,'red'],[11,1,'red'],[20,1,'red'],[21,2,'orange'],[40,2,'orange'],[41,3,'orange'],[60,3,'orange'],[61,4,'green'],[80,4,'green'],[81,5,'green'],[99,5,'green'],[100,5,'green']]) {
  const info=batteryDisplay(level,true);assert.equal(info.count,count);assert.equal(info.color,color);
  assert.equal(info.blink,level<=10);assert.equal(info.chargingIndex,level>10&&level<100?count-1:undefined);
}
assert.equal(batteryDisplay(50,false).chargingIndex,undefined);
assert.deepEqual(normalizeBatteryAppearance(null),BATTERY_DEFAULTS);
const changed=normalizeBatteryAppearance({plasticOpacity:30,plasticBlend:'normal',lightTexture:14,glowReach:500,pulseMinOpacity:-3});
assert.equal(changed.glowReach,40);assert.equal(changed.pulseMinOpacity,0);
assert.equal(readBatteryAppearance({getItem:()=>JSON.stringify(changed)}).plasticOpacity,30);
assert.deepEqual(readBatteryAppearance({getItem:()=>'{broken'}),BATTERY_DEFAULTS);
const full=batteryGlow('#ed342b',BATTERY_DEFAULTS,480/290);
assert.match(full,/0 0 4px 0.8px #ed342b54,0 0 10px 2px #ed342b30/);
assert.match(batteryGlow('#ed342b',BATTERY_DEFAULTS,480/290,.5),/0 0 2px 0.4px #ed342b2a,0 0 5px 1px #ed342b18/);
assert.equal(batteryGlow('#ed342b',{...BATTERY_DEFAULTS,glowStrength:0},1),'none');
for(const scale of [.2,.35,.5,1]) {
  const radius=Number(batteryGlow('#ed342b',BATTERY_DEFAULTS,scale).split(',')[1].split(' ')[2].replace('px',''));
  assert.ok(Math.abs(radius-10*290*scale/480)<1e-8);
  for(const angle of [0,90,180,270]) {
    const rad=angle*Math.PI/180;
    const rotate=(x,y)=>[scale*(x*Math.cos(rad)-y*Math.sin(rad)),scale*(x*Math.sin(rad)+y*Math.cos(rad))];
    const first=rotate(BATTERY_WINDOWS[0]+1,148),last=rotate(BATTERY_WINDOWS[4]+1,148);
    assert.ok(Math.abs(Math.hypot(last[0]-first[0],last[1]-first[1])-170*scale)<1e-8);
  }
}
const css=fs.readFileSync(new URL('../web/adaptiveShell.css',import.meta.url),'utf8');
assert.match(css,/\.camera-battery-plastic::before[\s\S]*?inset:-60%[\s\S]*?transform:none/);
assert.match(css,/battery-window-5\.png/);assert.match(css,/z-index:2;opacity:var\(--battery-plastic-opacity/);
assert.match(css,/2s ease-in-out/);assert.match(css,/opacity:var\(--battery-pulse-min,\.5\);box-shadow:var\(--battery-glow-soft\)/);
assert.match(css,/prefers-reduced-motion:reduce/);
assert.equal(isSettingsKey(BATTERY_APPEARANCE_KEY),true);
const plastic=fs.readFileSync(new URL('../web/assets/minimal-camera/battery-window-5.png',import.meta.url));
assert.equal(createHash('sha256').update(plastic).digest('hex'),'76717741d722d95c3c8a55fd1da39bc6fb12c1696128fac302836345de3ea356','Approved window-5 artwork must stay byte-identical');
console.log('Approved battery: defaults, persistence, unavailable/low/full/boundaries, charge band, identical plastic asset/crop, proportional glow and rotation geometry passed.');
