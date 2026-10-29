import assert from 'node:assert/strict';
import fs from 'node:fs';
import {batteryDisplay,filmLabelAsset,FILM_LABELS,SHELL_ASSETS,SHELL_BATTERY_KEY} from '../web/cameraShellAssets.js';
import {isSettingsKey} from '../web/settingsSync.js';
const cases=[[0,1,'red',true],[1,1,'red',true],[10,1,'red',true],[11,1,'red',false],[20,1,'red',false],[21,2,'orange',false],[40,2,'orange',false],[41,3,'orange',false],[60,3,'orange',false],[61,4,'green',false],[80,4,'green',false],[81,5,'green',false],[100,5,'green',false]];
for(const [level,count,color,blink] of cases)assert.deepEqual(batteryDisplay(level),{known:true,percent:level,count,color,blink});
for(const level of [null,undefined,NaN,'unknown'])assert.equal(batteryDisplay(level).known,false);
assert.equal(batteryDisplay(-10).count,1);assert.equal(batteryDisplay(110).count,5);
for(const [id,tuple] of Object.entries(FILM_LABELS)) {
  const asset=filmLabelAsset(id);
  assert.ok(fs.existsSync(new URL(`../web/${asset.src.slice(2)}`,import.meta.url)),id);
  assert.ok(tuple[5]>0 && tuple[6]>0);
  assert.ok(tuple[3]+tuple[5]<=tuple[1] && tuple[4]+tuple[6]<=tuple[2],id+' bounds');
}
for(const src of Object.values(SHELL_ASSETS))assert.ok(fs.existsSync(new URL(`../web/${src.slice(2)}`,import.meta.url)));
assert.equal(isSettingsKey(SHELL_BATTERY_KEY),true);
assert.match(filmLabelAsset('camera-26').src,/rainbow/);
assert.match(filmLabelAsset('camera-17').src,/yellow/);
const native=fs.readFileSync(new URL('../android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java',import.meta.url),'utf8');
assert.match(native,/ACTION_BATTERY_CHANGED/);assert.match(native,/RECEIVER_NOT_EXPORTED/);
assert.match(native,/handleOnPause\(\) \{[^}]*?appForeground = false;[^}]*?updateBatteryWatch\(\);/);
console.log('Shell asset tests passed: camera mappings, source bounds, every battery threshold, optional setting and foreground receiver.');
