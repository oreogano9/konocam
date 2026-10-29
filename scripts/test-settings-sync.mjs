import assert from 'node:assert/strict';
import {SETTINGS_KEYS, newer, validEntry, startSettingsSync} from '../web/settingsSync.js';
const key='analoguecam-theme';
assert(newer({changedAt:20,deviceId:'a'},{changedAt:10,deviceId:'z'}));
assert(!newer({changedAt:10,deviceId:'z'},{changedAt:20,deviceId:'a'}));
assert(!SETTINGS_KEYS.includes('analoguecam-camera-permission'));
assert(validEntry({value:null,changedAt:0,deviceId:'test'}));
assert(!validEntry({value:{password:'secret'},changedAt:0,deviceId:'test'}));
assert(!validEntry({value:'dark',changedAt:0,deviceId:''}));
class FakeStorage {
 map=new Map([[key,'dark']]);
 getItem(k){return this.map.get(k)??null;}
 setItem(k,v){this.map.set(k,String(v));}
 removeItem(k){this.map.delete(k);}
}
globalThis.Storage=FakeStorage;
let poll, incoming, exported, reloads=0, exchanges=0, applied=[];
const store=new FakeStorage();
globalThis.window={localStorage:store, Capacitor:{getPlatform:()=> 'android',Plugins:{KonoSettingsSync:{async exchange({snapshot}){
 exchanges++;
 if(snapshot)exported=structuredClone(snapshot);
 return {deviceId:'phone-a',incoming};
}}}},setInterval(fn){poll=fn;},location:{reload(){reloads++;}},konoSettingsSyncCanApply:()=>false};
window.konoSettingsSyncApply = async keys => {applied.push(keys);};
globalThis.document={addEventListener(){},visibilityState:'visible'};
await startSettingsSync();
assert.equal(exported.entries['analoguecam-accent-color'],undefined,'Untouched preferences must not publish reset records');
document.visibilityState='hidden';
const beforeHidden=exchanges;
store.setItem(key,'light');
await poll();await poll();
assert.equal(exchanges,beforeHidden,'Hidden polling must not perform native I/O');
document.visibilityState='visible';
store.setItem(key,'light');await poll();
assert.equal(exported.entries[key].value,'light');
const revision=exported.entries[key].changedAt;
store.setItem(key,'light');await poll();assert.equal(exported.entries[key].changedAt,revision);
incoming={schema:1,clockOffsetMs:120000,entries:{[key]:{value:'dark',changedAt:revision+10,deviceId:'phone-b'}}};
await poll();assert.equal(store.getItem(key),'light');assert.equal(reloads,0);
window.konoSettingsSyncCanApply=()=>true;
await poll();assert.equal(store.getItem(key),'dark');assert.equal(reloads,0);
assert.deepEqual(applied,[[key]],'Remote changes use live application, never reload');
assert.equal(exported.entries[key].changedAt,revision+10);
assert.equal(JSON.parse(store.getItem('kono-settings-sync-meta-v1')).clockOffsetMs,120000);

const bootStore = new FakeStorage();
let bootCalls = 0;
window.localStorage = bootStore;
delete window.konoSettingsSyncCanApply;
delete window.konoSettingsSyncApply;
window.Capacitor.Plugins.KonoSettingsSync.exchange = async ({snapshot}) => {
 bootCalls++;
 return {deviceId:'boot-phone', incoming:snapshot ? {
  schema:1, entries:{[key]:{value:'light',changedAt:100,deviceId:'other-phone'},
   'kono-camera-effects:camera-a':{value:'{"nomoGrain":{"enabled":true,"value":4}}',changedAt:101,deviceId:'other-phone'},
   'kono-camera-effects:../secret':{value:'bad',changedAt:102,deviceId:'other-phone'}}
 } : undefined};
};
await startSettingsSync();
assert.equal(bootCalls,2,'Identity exchange and first cloud exchange should suffice at boot');
assert.equal(bootStore.getItem(key),'light','First cloud response must apply before startup sync resolves');
assert.ok(bootStore.getItem('kono-camera-effects:camera-a'));
assert.equal(bootStore.getItem('kono-camera-effects:../secret'),null);
assert.equal(reloads,0,'Applying settings before app initialization does not need a reload');

const freshStore = new FakeStorage();
freshStore.setItem('kono-settings-sync-meta-v1', JSON.stringify({deviceId:'fresh-phone',entries:{
 'analoguecam-accent-color':{value:null,changedAt:0,deviceId:'fresh-phone'}
}}));
window.localStorage = freshStore;
window.Capacitor.Plugins.KonoSettingsSync.exchange = async ({snapshot}) => {
 if(snapshot) exported=structuredClone(snapshot);
 return {deviceId:'fresh-phone',incoming:snapshot ? {schema:1,entries:{
  [key]:{value:null,changedAt:0,deviceId:'zz-old-phone'}
 }} : undefined};
};
await startSettingsSync();
assert.equal(freshStore.getItem(key),'dark','Legacy unset defaults must not erase an existing choice');
assert.equal(exported.entries['analoguecam-accent-color'],undefined,'Remove legacy zero-time tombstones');
freshStore.removeItem(key);
await poll();
assert.equal(exported.entries[key].value,null,'Explicit removals remain synchronized');
assert.ok(exported.entries[key].changedAt>0);
console.log('Settings tests passed: latest wins, values validated, changes timestamped, same values ignored, capture-safe application, revisions preserved');
