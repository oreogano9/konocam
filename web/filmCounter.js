export const FILM_COUNTER_KEY='kono-film-counter';
export const FILM_ROLL_KEY='kono-film-roll-v1';
export const COUNTER_POSITION=Object.freeze({x:1190,y:172,diameter:112});
export const COUNTER_ASSET_ROOT='./assets/film-counter/';
const positiveModulo=(x,n)=>((x%n)+n)%n;

export function readFilmRoll(storage) {
  try {
    const roll=JSON.parse(storage.getItem(FILM_ROLL_KEY)||'null');
    if (roll && [24,36].includes(roll.capacity) && Number.isInteger(roll.remaining)
      && roll.remaining>=0 && roll.remaining<=roll.capacity && typeof roll.id==='string'
      && Array.isArray(roll.captures)) return {...roll,captures:roll.captures.filter(x=>typeof x==='string').slice(-256)};
  } catch {}
  return null;
}

export function loadFilmRoll(storage,capacity=24) {
  const roll={id:`roll-${Date.now()}-${Math.random().toString(36).slice(2)}`,capacity:capacity===36?36:24,captures:[]};
  roll.remaining=roll.capacity; storage.setItem(FILM_ROLL_KEY,JSON.stringify(roll)); return roll;
}

export function consumeFilmShot(storage,captureId,rollId) {
  captureId=String(captureId ?? '');
  const roll=readFilmRoll(storage);
  if (!roll || !captureId || roll.id!==rollId || roll.captures.includes(captureId) || !roll.remaining) return false;
  roll.remaining--; roll.captures.push(captureId);roll.captures=roll.captures.slice(-256);
  storage.setItem(FILM_ROLL_KEY,JSON.stringify(roll)); return true;
}

export function commitFilmShot(captureId,rollId,storage=localStorage) {
  try {
    if (consumeFilmShot(storage,captureId,rollId)) document.dispatchEvent(new CustomEvent('kono:film-roll-changed'));
  } catch (error) {console.warn('Film counter persistence unavailable',error);}
}

export function counterTarget(remaining,capacity) {return remaining===0 ? capacity+.5 : remaining;}
export function counterWheel(wheels,position,preferred) {
  const capacity=wheels.at(-1).end,whole=Math.floor(position);
  const lower=positiveModulo(whole-1,capacity)+1,upper=lower%capacity+1;
  const hasPair=wheel=>wheel.labels.includes(lower) && wheel.labels.includes(upper);
  const focused=positiveModulo(Math.round(position)-1,capacity)+1;
  return (preferred && hasPair(preferred) ? preferred : null)
    || wheels.find(w=>focused>=w.start && focused<=w.end && hasPair(w)) || wheels.find(hasPair);
}
export function counterAngle(wheel,position,capacity) {
  const whole=Math.floor(position),lower=positiveModulo(whole-1,capacity)+1;
  const angle=wheel.angles[wheel.labels.indexOf(lower)]+(lower===capacity?3:1)*wheel.stepDegrees*(position-whole);
  return Math.PI-angle*Math.PI/180;
}
export function counterZoom(radius) {return radius/(1200*.345*Math.sin(2*Math.PI/25))*.50;}
export function springProgress(t) {return (1-Math.exp(-7*t)*Math.cos(12*t))/(1-Math.exp(-7)*Math.cos(12));}

export function createCounterMotion({wheels,position,draw,request=requestAnimationFrame,cancel=cancelAnimationFrame,now=()=>performance.now(),reduced=()=>matchMedia('(prefers-reduced-motion: reduce)').matches}) {
  let frame=0,visual=position,preferred=counterWheel(wheels,visual);
  function stop() {cancel(frame);frame=0;}
  function advance(target) {
    stop(); const capacity=wheels.at(-1).end,start=visual;
    let end=target;
    while(end-start>capacity/2)end-=capacity;
    while(end-start<-capacity/2)end+=capacity;
    const departure=counterWheel(wheels,start,preferred),destination=counterWheel(wheels,target);
    if(reduced()) {visual=end;preferred=destination;draw(visual,preferred);return;}
    const began=now();let ticks=0;
    function tick(time) {
      if(reduced()) {visual=end;preferred=destination;draw(visual,preferred);frame=0;return;}
      const t=Math.max(0,Math.min(1,(time-began)/850));ticks++;
      preferred=ticks===1?departure:destination;
      visual=start+(end-start)*springProgress(t);draw(visual,preferred);
      if(t<1)frame=request(tick);else frame=0;
    }
    frame=request(tick);
  }
  return {advance,stop,get position(){return visual;},get wheel(){return preferred;}};
}

export function createFilmCounter(storage=localStorage) {
  let roll=readFilmRoll(storage);
  if(!roll)try {roll=loadFilmRoll(storage);} catch {roll={capacity:24,remaining:24,id:'unavailable',captures:[]};}
  const element=document.createElement('div');element.className='minimal-camera-counter';element.hidden=true;
  const window=document.createElement('div');window.className='camera-counter-window';
  const canvas=document.createElement('canvas');canvas.setAttribute('role','img');window.append(canvas);element.append(window);
  const ctx=canvas.getContext('2d');
  for(const [key,value] of Object.entries({left:(COUNTER_POSITION.x-COUNTER_POSITION.diameter/2)/1672*100+'%',top:(COUNTER_POSITION.y-COUNTER_POSITION.diameter/2)/941*100+'%',width:COUNTER_POSITION.diameter/1672*100+'%',height:COUNTER_POSITION.diameter/941*100+'%'}))window.style[key]=value;
  let active=false,generation=0,manifest=null,manifestPromise=null,motion=null,renderedRoll=null,motionTarget=null,exposurePreview=null;
  const images=new Map(),pending=new Map(),requests=new Set();
  async function image(name,token) {
    if(images.has(name))return images.get(name);
    if(pending.has(name))return pending.get(name);
    const job=(async()=>{
      const controller=new AbortController();requests.add(controller);
      try {
        const response=await fetch(COUNTER_ASSET_ROOT+name,{signal:controller.signal});if(!response.ok)throw new Error('Counter artwork unavailable');
        const bitmap=await createImageBitmap(await response.blob());
        if(token!==generation || !active) {bitmap.close();return null;}
        images.set(name,bitmap);return bitmap;
      } finally {requests.delete(controller);}
    })();pending.set(name,job);
    try{return await job;}finally{if(pending.get(name)===job)pending.delete(name);}
  }
  function draw(position,preferred) {
    if(!active || !manifest || !ctx)return;
    const wheel=counterWheel(manifest[roll.capacity],position,preferred),bitmap=images.get(wheel?.file);
    if(!bitmap)return;
    const edge=canvas.width,radius=edge/2;
    ctx.clearRect(0,0,edge,edge);ctx.save();ctx.beginPath();ctx.arc(radius,radius,radius,0,2*Math.PI);ctx.clip();
    ctx.fillStyle='#000';ctx.fillRect(0,0,edge,edge);
    ctx.save();ctx.translate(radius,radius);const zoom=counterZoom(radius);ctx.scale(zoom,zoom);
    ctx.translate(-(600-1200*.335),-600);ctx.translate(600,600);ctx.rotate(counterAngle(wheel,position,roll.capacity));
    ctx.drawImage(bitmap,-600,-600,1200,1200);ctx.restore();
    const diameter=edge/.916;
    const cover=images.get('scratched-plastic-window.png'),haze=images.get('plastic-opacity-layer.png');
    if(cover)ctx.drawImage(cover,radius-diameter/2,radius-diameter/2,diameter,diameter);
    if(haze){ctx.globalAlpha=.16;ctx.globalCompositeOperation='screen';ctx.drawImage(haze,radius-diameter/2,radius-diameter/2,diameter,diameter);}
    ctx.restore();canvas.dataset.wheel=wheel.file;
  }
  async function prepare() {
    const token=generation,current=roll,preview=exposurePreview;
    try {
      if(!manifest) {
        manifestPromise??=fetch(COUNTER_ASSET_ROOT+'wheels.json').then(r=>{if(!r.ok)throw new Error('Counter metadata unavailable');return r.json();}).catch(error=>{manifestPromise=null;throw error;});
        manifest=await manifestPromise;
      }
      if(token!==generation || !active || roll!==current)return;
      const wheels=manifest[current.capacity],target=counterTarget(exposurePreview?.rollId===current.id ? exposurePreview.remaining : current.remaining,current.capacity);
      const destination=counterWheel(wheels,target);
      const needed=new Set([destination.file,'scratched-plastic-window.png','plastic-opacity-layer.png']);
      if(motion?.wheel)needed.add(motion.wheel.file);
      for(const offset of [-1,1])needed.add(counterWheel(wheels,target+offset).file);
      await Promise.all([...needed].map(name=>image(name,token)));
      if(token!==generation || !active || roll!==current)return;
      if(preview!==exposurePreview)return prepare();
      if(renderedRoll!==current.id) {
        motion?.stop();motion=createCounterMotion({wheels,position:target,draw});renderedRoll=current.id;draw(target,destination);
      } else if(motionTarget!==target) motion.advance(target);
      motionTarget=target;
      for(const [name,bitmap] of images)if(!needed.has(name)) {bitmap.close();images.delete(name);}
    } catch(error) {if(token===generation && active)console.warn('Film counter artwork unavailable',error);}
  }
  const toggleLabel=document.createElement('label');toggleLabel.className='settings-toggle';
  const toggle=document.createElement('input');toggle.type='checkbox';toggle.id='cameraFilmCounterToggle';toggle.checked=storage.getItem(FILM_COUNTER_KEY)!=='0';
  toggleLabel.append(toggle,document.createTextNode(' Film counter'));
  const controls=document.createElement('details');controls.className='settings-category';controls.id='cameraFilmCounterControls';
  const summary=document.createElement('summary');summary.textContent='Film roll';controls.append(summary);
  const label=document.createElement('label');label.className='select-control';label.textContent='Next roll length';
  const capacity=document.createElement('select');capacity.add(new Option('24 shots','24'));capacity.add(new Option('36 shots','36'));capacity.value=String(roll.capacity);label.append(capacity);
  const remaining=document.createElement('p');remaining.className='settings-help';
  const load=document.createElement('button');load.type='button';load.textContent='Load new roll';
  const help=document.createElement('p');help.className='settings-help';help.textContent='Counter only. Shooting continues when the roll finishes.';
  controls.append(label,remaining,load,help);
  function refresh() {
    roll=readFilmRoll(storage)||roll;canvas.setAttribute('aria-label',roll.remaining?`${roll.remaining} of ${roll.capacity} shots remaining`:'Roll finished');
    remaining.textContent=roll.remaining?`${roll.remaining} of ${roll.capacity} shots remaining`:'Roll finished';
    if(active)prepare();
  }
  load.addEventListener('click',()=>{
    if(roll.remaining!==roll.capacity && !confirm('Load a new roll and reset the counter?'))return;
    try {roll=loadFilmRoll(storage,Number(capacity.value));document.dispatchEvent(new CustomEvent('kono:film-roll-changed'));}catch(error){console.warn(error);}
  });
  toggle.addEventListener('change',()=>{try{storage.setItem(FILM_COUNTER_KEY,toggle.checked?'1':'0');}catch{}document.dispatchEvent(new CustomEvent('kono:shell-settings-changed'));});
  document.addEventListener('kono:film-roll-changed',refresh);
  document.addEventListener('kono:film-counter-exposure',event=>{
    if(event.detail?.rollId!==roll.id)return;
    if(exposurePreview?.id===event.detail.id)return;
    const remaining=exposurePreview?.rollId===roll.id
      ? Math.min(event.detail.remaining,Math.max(0,exposurePreview.remaining-1)) : event.detail.remaining;
    exposurePreview={...event.detail,remaining};
    // Adjacent wheel assets are preloaded, so exposure starts motion without a decode.
    if(active && motion) {
      motionTarget=counterTarget(exposurePreview.remaining,roll.capacity);
      motion.advance(motionTarget);
    }
  });
  document.addEventListener('kono:film-counter-settled',event=>{
    if(exposurePreview?.id!==event.detail?.id)return;
    exposurePreview=null;refresh();
  });
  document.addEventListener('settings:refresh',()=>{toggle.checked=storage.getItem(FILM_COUNTER_KEY)!=='0';document.dispatchEvent(new CustomEvent('kono:shell-settings-changed'));});
  refresh();
  return {element,toggleLabel,controls,
    setScale(scale) {
      const edge=Math.max(64,Math.min(256,Math.ceil(COUNTER_POSITION.diameter*scale*(globalThis.devicePixelRatio||1))));
      if(canvas.width!==edge){canvas.width=canvas.height=edge;if(motion)draw(motion.position,motion.wheel);}
    },
    setActive(visible) {
      visible=visible && toggle.checked; element.hidden=!visible;
      if(active===visible)return;active=visible;generation++;
      if(visible) {renderedRoll=null;refresh();}
      else {motion?.stop();motion=null;for(const request of requests)request.abort();requests.clear();pending.clear();for(const bitmap of images.values())bitmap.close();images.clear();}
    },
  };
}
