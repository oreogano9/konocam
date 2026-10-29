import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {setupNearbySync} from '../web/nearbySync.js';

class Element {
  handlers={};children=[];value='';disabled=false;textContent='';
  addEventListener(name,handler){this.handlers[name]=handler;}
  append(child){this.children.push(child);}
  querySelector(selector){return controls.get(selector);}
  querySelectorAll(){return buttons;}
}
const controls=new Map(['[data-code]','[data-status]','[data-host]','[data-copy]','[data-join]','[data-stop]'].map(name=>[name,new Element()]));
const buttons=['[data-host]','[data-copy]','[data-join]','[data-stop]'].map(name=>controls.get(name));
const cloud=new Element(),listeners={};
globalThis.document={hidden:false,querySelector:()=>cloud,createElement:()=>new Element(),addEventListener:(name,handler)=>listeners[name]=handler};
let handler,refreshes=0,busy=false;const calls=[],timers=new Map();let sequence=0;
globalThis.setTimeout=fn=>{timers.set(++sequence,fn);return sequence;};
globalThis.clearTimeout=id=>timers.delete(id);
const api={configureNearbySync:async options=>{calls.push(options);return {phase:'Ready',code:options.host?'042713':undefined};},
  getNearbySyncStatus:async()=>({phase:'Off'}),addListener:async(name,fn)=>{assert.equal(name,'nativeNearbySync');handler=fn;}};
setupNearbySync({bridge:()=>api,refreshGallery:()=>{refreshes++;},busy:()=>busy});
assert.doesNotThrow(()=>setupNearbySync({bridge:()=>({...api,addListener:(name,fn)=>({remove(){}})}),
  refreshGallery(){},busy:()=>false}),'Capacitor may return a listener handle instead of a Promise');
await controls.get('[data-host]').handlers.click();
assert.equal(calls[0].host,true);assert.equal(controls.get('[data-code]').value,'042713');
await controls.get('[data-join]').handlers.click();assert.equal(calls[1].code,controls.get('[data-code]').value);
await controls.get('[data-stop]').handlers.click();assert.equal(calls[2].enabled,false);
assert.ok(buttons.every(button=>!button.disabled));
handler({phase:'Receiving',changed:true});busy=true;
let callback=timers.values().next().value;timers.clear();callback();assert.equal(refreshes,0,'Capture/transition postpones gallery refresh');
busy=false;callback=timers.values().next().value;timers.clear();callback();assert.equal(refreshes,1);
handler({phase:'Synced',changed:false});assert.equal(timers.size,0,'Idle polling never rebuilds the gallery');
const native=readFileSync('android/app/src/main/java/com/konocam/app/KonoNearbySync.java','utf8');
for(const safety of ['AES/GCM/NoPadding','new SecureRandom()','MAX_FRAME','sha.matches','getCanonicalFile()','digest(staged).equals','validId(id)','store.importNearbyRecord(item)','store.mergeFavorites(remote.getJSONObject("favorites"),true)','mergeDeletions','checkActive();','foreground(false)','socket.setSoTimeout(15000)','input.seek(offset)'])assert.ok(native.includes(safety),safety);
assert.ok(!native.includes('"Gallery/'),'Must use the existing NativeGallery directory');
assert.match(native,/result\.put\("orderAt",item\.optLong\("orderAt",item\.optLong\("createdAt"\)\)\)/);
const store=readFileSync('android/app/src/main/java/com/konocam/app/KonoGalleryStore.java','utf8');
assert.match(store,/item\.optLong\("orderAt", item\.optLong\("createdAt", 0\)\)/);
assert.match(store,/previous\.optBoolean\("processing"\)/);assert.match(store,/!KonoNearbySync\.newer/);
const bridge=readFileSync('android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java','utf8');
assert.match(bridge,/nearbySync\.foreground\(false\)/);assert.match(bridge,/nearbySync\.foreground\(true\)/);assert.match(bridge,/nearbySync\.close\(\)/);
const sync=readFileSync('android/app/src/main/java/com/konocam/app/KonoCloudSyncManager.java','utf8');
assert.match(sync,/put\("orderAt", manifest\.optLong\("orderAt", createdAt\)\)/);
assert.match(sync,/KONO-Nearby-v1/);assert.match(sync,/HmacSHA256/);
assert.match(native,/code\.matches\("\[0-9\]\{6\}"\)/);
assert.match(native,/transportKey=KonoCloudSyncManager\.nearbyKey/,'The six digits are not the encryption secret');
assert.match(native,/case "manifest":return manifest\(\)/,'Host replies without waiting for gallery hashing');
assert.match(native,/preparation\.submit\(this::snapshot\)/);
assert.match(native,/if\(!preparedManifest\.isDone\(\)\)return new JSONObject\(\)\.put\("preparing",true\)/);
assert.match(native,/while\(remote\.optBoolean\("preparing"\)\)/,'Client polls preparation instead of timing out');
assert.match(native,/preparedManifest\.cancel\(true\)/,'Pausing cancels hashing');
assert.ok(!native.includes('synchronized JSONObject describe'),'Hashing must not block manifest polling on the shared monitor');
assert.ok(!/digestCache\.size\(\)\s*>/.test(native),'Large galleries must not repeatedly discard all hashes');
assert.match(native,/digestCache\.keySet\(\)\.retainAll\(currentFiles\)/,'Remove obsolete cache entries only');
assert.match(native,/cached\.matches\(file\)/,'Rehash changed files');
assert.match(native,/NearbyPhotoIndex\.json/,'Persist file hashes across restarts');
assert.match(native,/registerNetworkCallback/,'Wake up when Wi-Fi changes');
assert.match(native,/peerVersion>=2\?CHUNK:LEGACY_CHUNK/,'Older peers retain their supported chunk size');
assert.match(native,/KonoGalleryStore\.claimSyncTransfer/,'Coordinate downloads with AWS');
assert.match(native,/case "wait":/,'Connected peers can wait for changes rather than waiting for the retry timer');
assert.match(native,/changes\.notifyAll\(\)/,'Gallery writes wake the peer wait');
assert.match(native,/bindWifi\(socket\)/,'Use Wi-Fi even when cellular is the default network');
assert.match(native,/case "probe":/,'Unchanged galleries exchange a small generation probe, not the whole manifest');
assert.match(native,/syncedPeerSession\.equals\(probe\.getString\("session"\)\)/,'Restarted hosts invalidate the generation baseline');
assert.match(native,/TimeUnit\.DAYS\.toMillis\(7\)/,'Nearby sync is bounded to seven days');
assert.match(native,/jobs\.sort\(transferOrder\(\)\)/,'Transfers use oldest-first capture order');
assert.match(native,/transferOrder\(\)\.compare\(incomingJobs/,'Incoming and outgoing queues share chronological order');
assert.match(native,/if\(!recentPhoto\(request\.optLong\("capturedAt"\)/,'Older peers cannot upload old photos through the chunk endpoint');
assert.match(sync,/put\("capturedAt", manifest\.optLong\("capturedAt", createdAt\)\)/,'AWS carries capture time between devices');
assert.ok(sync.includes('remotePhotos.sort(Comparator.comparingLong'), 'AWS downloads are oldest first');
assert.ok(sync.includes('JSONObject manifest = manifests.get(entry.key)'), 'Chronological preflight reuses fetched manifests');
assert.ok(sync.includes('captureDates.get(file)'), 'AWS upload order uses capture time, not queue insertion time');
assert.ok(sync.includes('CloudPhotoManifests/'), 'Capture interruptions retain chronological preflight progress');
assert.ok(sync.includes('scope.equals(cached.optString("scope")) && entry.etag.equals(cached.optString("etag"))'), 'Cached dates cannot leak between cloud scopes or revisions');
console.log('Nearby sync settings, deferred refresh, ordering integration and native safety guards passed (native execution not tested).');
