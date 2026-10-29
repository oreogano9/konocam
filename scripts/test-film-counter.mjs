import assert from 'node:assert/strict';
import fs from 'node:fs';
import {FILM_ROLL_KEY,FILM_COUNTER_KEY,COUNTER_POSITION,readFilmRoll,loadFilmRoll,consumeFilmShot,counterTarget,counterWheel,counterAngle,counterZoom,createCounterMotion,springProgress} from '../web/filmCounter.js';
import {isSettingsKey} from '../web/settingsSync.js';
const map=new Map(),storage={getItem:key=>map.get(key)??null,setItem:(key,value)=>map.set(key,value)};
assert.equal(readFilmRoll(storage),null);
for(const capacity of [24,36]) {
  const roll=loadFilmRoll(storage,capacity);assert.equal(roll.remaining,capacity);
  assert.equal(consumeFilmShot(storage,'cancelled','wrong-roll'),false);
  for(let i=0;i<capacity;i++) {
    assert.equal(consumeFilmShot(storage,'photo-'+i,roll.id),true);
    assert.equal(consumeFilmShot(storage,'photo-'+i,roll.id),false);
    assert.equal(readFilmRoll(storage).remaining,capacity-i-1);
  }
  assert.equal(consumeFilmShot(storage,'extra',roll.id),false);
  assert.equal(readFilmRoll(storage).remaining,0,'Never auto-reload a finished roll');
  const reloaded=loadFilmRoll(storage,capacity);assert.equal(reloaded.remaining,capacity);
  assert.equal(consumeFilmShot(storage,'late-photo',roll.id),false,'Old capture cannot consume a replacement roll');
}
assert.equal(isSettingsKey(FILM_COUNTER_KEY),true);
assert.equal(isSettingsKey(FILM_ROLL_KEY),false,'Progress is device-local, not shared between two cameras');
const manifest=JSON.parse(fs.readFileSync(new URL('../web/assets/film-counter/wheels.json',import.meta.url)));
for(const capacity of [24,36]) {
  const wheels=manifest[capacity];
  for(const wheel of wheels) {
    assert.ok(fs.existsSync(new URL('../web/assets/film-counter/'+wheel.file,import.meta.url)));
    assert.equal(wheel.labels.length,wheel.angles.length);
  }
  for(let p=.02;p<=capacity+.9;p+=.03)assert.ok(Number.isFinite(counterAngle(counterWheel(wheels,p),p,capacity)));
  for(let start=1;start<=capacity;start++)for(const delta of [-1,1]) {
    const target=start+delta<1?counterTarget(0,capacity):start+delta>capacity?1:start+delta;
    const callbacks=new Map(),draws=[];let next=0;
    const motion=createCounterMotion({wheels,position:start,draw:(p,w)=>draws.push({p,w:counterWheel(wheels,p,w)}),request:fn=>(callbacks.set(++next,fn),next),cancel:id=>callbacks.delete(id),now:()=>0,reduced:()=>false});
    const departure=counterWheel(wheels,start),destination=counterWheel(wheels,target);
    motion.advance(target);
    const tick=time=>{const [id,fn]=callbacks.entries().next().value;callbacks.delete(id);fn(time);};
    tick(0);assert.equal(draws.at(-1).w.file,departure.file,'Actual departure sprite on first frame');
    tick(16);assert.equal(draws.at(-1).w.file,destination.file,'Actual destination sprite on second frame');
    tick(850);assert.equal(draws.at(-1).w.file,destination.file,'No sprite replacement at completion');
    assert.ok(Math.abs(springProgress(1)-1)<1e-10);
    const before=motion.position;motion.advance(start);tick(0);assert.equal(draws.at(-1).p,before,'Interrupt starts from current visual position');
    motion.stop();assert.equal(callbacks.size,0);
  }
  let reducedDraw;
  createCounterMotion({wheels,position:capacity,draw:(p,w)=>reducedDraw={p,w},request:()=>{throw new Error('Reduced motion scheduled animation');},cancel:()=>{},reduced:()=>true}).advance(capacity-1);
  assert.equal(reducedDraw.p,capacity-1);
}
assert.equal(counterZoom(180),180/(1200*.345*Math.sin(2*Math.PI/25))*.5,'Same zoom for both capacities');
assert.ok(COUNTER_POSITION.x-COUNTER_POSITION.diameter/2>1054 && COUNTER_POSITION.x+COUNTER_POSITION.diameter/2<1362,'Counter clears enlarged viewfinder and battery');
const source=fs.readFileSync(new URL('../web/filmCounter.js',import.meta.url),'utf8');
assert.doesNotMatch(source,/getImageData|putImageData/);assert.match(source,/bitmap\.close\(\)/);
assert.match(source,/request\.abort\(\)/);assert.match(source,/ctx\.globalAlpha=\.16;ctx\.globalCompositeOperation='screen'/);
const app=fs.readFileSync(new URL('../web/app.js',import.meta.url),'utf8');
const capture=app.slice(app.indexOf('async function saveCurrentCameraFrame'),app.indexOf('function finishCameraAcquisition'));
assert.match(capture,/if \(nativeResult\?\.item\) \{\s*commitFilmShot/);
assert.match(capture,/if\(nativeSaved\)commitFilmShot/);
assert.equal((capture.match(/commitFilmShot\(/g)||[]).length,4);
assert.match(capture,/if \(event\?\.captureId\) commitFilmShot\(event.captureId, shotRollId\)/);
console.log('Film counter: persisted 24/36 rolls, dedup/failure/new-roll guards, finished stop, all sprite boundaries/frame-two swaps, interrupted/reduced animations and geometry passed.');
