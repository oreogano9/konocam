import {cameraRenderOrder} from './cameraBrowser.js';

export const SAMPLE_VERSION = 'camera-samples-v7-fisheye';
// Chooser cards are ~220 px wide: render tiny so samples cost little time, battery and storage.
const SAMPLE_MAX_SIDE = 320;
export const ratingKey = id => `kono-camera-rating:${id}`;
export const sampleKey = id => `kono-camera-sample:${id}`;

// Chooser sizing must not read the selected shooting camera's loaded overlays.
export function cameraSampleSize(filename, sourceWidth=1536, sourceHeight=1024) {
  const side=SAMPLE_MAX_SIDE;
  if(filename==='camera-46'||filename==='camera-5')return {width:side,height:side};
  if(filename==='camera-25')return sourceWidth>sourceHeight
    ? {width:side,height:Math.round(side*.41841003)}
    : {width:Math.round(side*.41841003),height:side};
  const scale=Math.min(1,side/Math.max(sourceWidth,sourceHeight));
  return {width:Math.max(1,Math.round(sourceWidth*scale)),height:Math.max(1,Math.round(sourceHeight*scale))};
}

export function readCameraRating(storage, id) {
  const raw = storage.getItem(ratingKey(id));
  if (raw !== null) return Math.max(0, Math.min(3, Number(raw) || 0));
  try { return JSON.parse(storage.getItem('analoguecam-favorite-cameras') || '[]').includes(id) ? 1 : 0; }
  catch { return 0; }
}

export function setCameraRating(storage, id, rating) {
  rating = Math.max(0, Math.min(3, Math.round(rating)));
  storage.setItem(ratingKey(id), String(rating));
  let favorites;
  try { favorites = new Set(JSON.parse(storage.getItem('analoguecam-favorite-cameras') || '[]')); }
  catch { favorites = new Set(); }
  if (rating) favorites.add(id); else favorites.delete(id);
  storage.setItem('analoguecam-favorite-cameras', JSON.stringify([...favorites]));
}

export function sampleDescriptor(storage, id) {
  try {
    const value = JSON.parse(storage.getItem(sampleKey(id)) || 'null');
    return /^[a-f0-9]{64}$/.test(value?.sourceHash) ? value : null;
  } catch { return null; }
}

export async function hashSample(value) {
  const bytes = typeof value === 'string' ? new TextEncoder().encode(value) : value;
  return [...new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))].map(n => n.toString(16).padStart(2, '0')).join('');
}

const CAROUSEL_KEY = 'kono-camera-favorite-carousel';
const RECENT_MS = 30 * 24 * 60 * 60 * 1000;
const HOLD_MS = 4500;

export function chooseFavoriteCameraSamples(storage, favorites, random=Math.random, now=Date.now()) {
  let previous = [];
  try { previous = JSON.parse(storage.getItem(CAROUSEL_KEY) || '[]'); } catch { /* Reset the selection only. */ }
  if (!Array.isArray(previous)) previous = [];
  const tiers = [[],[],[],[]];
  for (const photo of favorites) {
    const recent = photo.capturedAt >= now - RECENT_MS;
    tiers[photo.raw ? recent ? 0 : 1 : recent ? 2 : 3].push(photo);
  }
  const selected = [];
  for (const tier of tiers) {
    for (const id of previous) {
      if (selected.length >= 5) break;
      const index = tier.findIndex(photo=>photo.id===id);
      if (index >= 0) selected.push(tier.splice(index,1)[0]);
    }
    while (tier.length && selected.length < 5) selected.push(tier.splice(Math.floor(random()*tier.length),1)[0]);
  }
  const ids = selected.map(photo=>photo.id);
  if (JSON.stringify(ids) !== JSON.stringify(previous)) storage.setItem(CAROUSEL_KEY,JSON.stringify(ids));
  return selected;
}

async function preloadSample(sample) {
  await Promise.all([sample.url,sample.frameUrl].filter(Boolean).map(async url=>{
    const image=new Image();
    image.src=url;
    await image.decode();
  }));
}

export function createCameraSamples({storage, cameras, recipe, bridge, toUrl, safe, changed, defaultSource,
  order=()=>[], visible=()=>[], galleryFavorites=async()=>[], carouselOpen=()=>true,
  preload=preloadSample, report=()=>{}}) {
  const cache = new Map();
  const saved = new Map();
  const displayKey = id => `kono-camera-sample-display:${id}`;
  for (const camera of cameras()) {
    try {
      const entry = JSON.parse(storage.getItem(displayKey(camera.filename)) || 'null');
      if (entry?.version !== SAMPLE_VERSION || !/^[a-f0-9]{64}$/.test(entry.key) || !entry.result?.fileUrl) continue;
      saved.set(camera.filename, entry);
      cache.set(camera.filename, {key:entry.key, synced:false, url:toUrl(entry.result.fileUrl),
        frameUrl:entry.result.frameFileUrl ? toUrl(entry.result.frameFileUrl) : null});
    } catch { /* A broken display index must not discard native sample files. */ }
  }
  const failures = new Map();
  let defaultHash;
  let timer;
  let active = false;
  let running = false;
  let revision = 0;
  const carouselCache = new Map(), shown = new Map();
  // Persistent (photo, style) -> rendered file index, so developed samples show at once after a restart.
  // Entries leave only when their photo leaves the 5-photo rotation; a changed recipe replaces an entry
  // in place (the old sample stays on screen until the new one is ready).
  const INDEX_KEY = 'kono-camera-carousel-index', ROTATION_KEY = 'kono-camera-carousel-hashes';
  let index = {};
  try { const value = JSON.parse(storage.getItem(INDEX_KEY) || '{}'); if (value && typeof value === 'object') index = value; } catch { /* Rebuilt by rendering. */ }
  let indexTimer = 0, prunedFor = '';
  const saveIndex = () => { clearTimeout(indexTimer); indexTimer = setTimeout(() => { try { storage.setItem(INDEX_KEY, JSON.stringify(index)); } catch { /* Files stay; only instant display is lost. */ } }, 400); };
  const roundFor = hash => {
    let round = carouselCache.get(hash);
    if (!round) {
      round = new Map();
      for (const [id, entry] of Object.entries(index[hash] || {})) {
        if (/^[a-f0-9]{64}$/.test(entry?.key) && entry.fileUrl) round.set(id, {key:entry.key, url:toUrl(entry.fileUrl),
          frameUrl:entry.frameFileUrl ? toUrl(entry.frameFileUrl) : null, checked:false});
      }
      carouselCache.set(hash, round);
    }
    return round;
  };
  let favorites = [], favoritesExpires = 0, phase = 0, advanceAt = 0, preloadPending = false;
  let favoritesReady = !bridge()?.listFavoriteCameraSampleSources;
  const canRun = () => active && !document.hidden && safe();
  let lastWorkState;
  const currentRound = () => favorites[phase] ? roundFor(favorites[phase].sourceHash) : undefined;
  let lastRotation = [];
  try { lastRotation = JSON.parse(storage.getItem(ROTATION_KEY) || '[]').filter(hash=>/^[a-f0-9]{64}$/.test(hash)); } catch { /* Shown after the gallery answers. */ }
  const get = id => (favoritesReady ? (favorites.length ? currentRound()?.get(id) : cache.get(id))
    : lastRotation.length ? roundFor(lastRotation[0]).get(id) : null) || {pending:true};
  function showCard(id,fade=false) {
    const sample=get(id);
    const key=sample.key || (sample.error ? 'error' : 'pending');
    if(shown.get(id)===key)return;
    shown.set(id,key);
    changed(id,{...sample,fade});
  }
  function showCurrent(fading=[]) {
    for(const camera of cameras())showCard(camera.filename,fading.includes(camera.filename));
  }
  async function refreshSources(token) {
    if (!bridge()?.listFavoriteCameraSampleSources || Date.now() < favoritesExpires) return;
    const displayed = await galleryFavorites();
    if (token !== revision || !canRun()) return;
    let visibleFavoriteIds = displayed.filter(photo=>photo.fileUrl).map(photo=>photo.id);
    // Fresh launch straight into Cameras: the gallery isn't loaded yet, so reuse the last carousel photos.
    if (!visibleFavoriteIds.length) {
      try { visibleFavoriteIds = JSON.parse(storage.getItem(CAROUSEL_KEY) || '[]').filter(id=>typeof id==='string'); }
      catch { visibleFavoriteIds = []; }
    }
    const result = await bridge().listFavoriteCameraSampleSources({visibleFavoriteIds});
    if (token !== revision || !canRun()) return;
    const available = new Map((result.items || []).map(photo=>[photo.id,photo]));
    for(const photo of displayed)if(photo.blob && !available.has(photo.id))available.set(photo.id,{...photo,fileUrl:null});
    let previousIds=[];try{previousIds=JSON.parse(storage.getItem(CAROUSEL_KEY)||'[]');}catch{}
    const chosen=chooseFavoriteCameraSamples(storage,[...available.values()]);
    report(`carousel prev=${previousIds.join(',')} next=${chosen.map(p=>p.id+(p.raw?'R':'')+(p.fileUrl?'':'B')).join(',')} missing=${previousIds.filter(id=>!available.has(id)).join(',')}`);
    const next = await Promise.all(chosen.map(async photo=>({
      sourceHash:await hashSample(JSON.stringify([photo.id,photo.fileUrl ?? photo.blob?.size,photo.stamp])),
      favoriteSourceFileUrl:photo.fileUrl, favoriteSourceBlob:photo.blob, sourceSize:{width:photo.width,height:photo.height},
    })));
    if (token !== revision || !canRun()) return;
    // Right after launch the gallery may not be loaded yet: an empty answer is retried soon, not kept for a minute.
    favoritesExpires = Date.now() + (next.length ? 60000 : 3000);
    const wasReady=favoritesReady;
    favoritesReady=true;
    if (favorites.map(photo=>photo.sourceHash).join()===next.map(photo=>photo.sourceHash).join()) {
      if(!wasReady && carouselOpen())showCurrent();
      return;
    }
    favorites = next;
    phase = 0;
    if (next.length) {
      let dropped = false;
      for (const hash of Object.keys(index)) if (!next.some(photo=>photo.sourceHash===hash)) { delete index[hash]; dropped = true; }
      if (dropped) saveIndex();
    }
    prunedFor = '';
    try { storage.setItem(ROTATION_KEY, JSON.stringify(next.map(photo=>photo.sourceHash))); } catch { /* Optional. */ }
    advanceAt = 0;
    for(const key of carouselCache.keys())if(!favorites.some(photo=>photo.sourceHash===key))carouselCache.delete(key);
    if(carouselOpen())showCurrent();
  }

  const source = async id => {
    const local = storage.getItem(`kono-camera-sample-local:${id}`);
    if (/^[a-f0-9]{64}$/.test(local || '')) return {sourceHash:local};
    const custom = sampleDescriptor(storage, id);
    if (custom) return {sourceHash:custom.sourceHash};
    if (!defaultHash) {
      const blob = await defaultSource();
      const result = await bridge().storeCameraSampleSource({dataUrl:await blobDataUrl(blob)});
      defaultHash = result.sourceHash;
    }
    return {sourceHash:defaultHash};
  };
  const config = async (camera, src, known = null) => {
    const {sourceHash,sourceSize} = src;
    if (!sourceHash) return null;
    const metadata = await recipe(camera, sourceSize ?? null, {includeLut:false});
    const signature = await hashSample(JSON.stringify({version:SAMPLE_VERSION, sourceHash,
      camera:camera.filename, lut:camera.lutPath ?? camera.recipe ?? camera.filename, metadata}));
    const existing = src.sourceSize ? known : saved.get(camera.filename);
    if (existing?.signature === signature) return {...src,key:existing.key,signature,cheap:true};
    const payload = await recipe(camera, sourceSize ?? null);
    const key = await hashSample(JSON.stringify({version:SAMPLE_VERSION,sourceHash,camera:camera.filename,payload}));
    return {...src,key,signature,...payload};
  };
  const publishPending = (id, sourceHash, synced) => {
    const pendingKey = `kono-camera-sample-pending:${id}`;
    if (synced && storage.getItem(pendingKey) === sourceHash) {
      storage.setItem(sampleKey(id), JSON.stringify({sourceHash,version:SAMPLE_VERSION}));
      storage.removeItem(pendingKey);
    }
  };
  const display = (camera, job, result, synced) => {
    const previous=cache.get(camera.filename);
    const next={key:job.key,synced,url:toUrl(result.fileUrl),frameUrl:result.frameFileUrl ? toUrl(result.frameFileUrl) : null};
    cache.set(camera.filename,next);
    const entry={version:SAMPLE_VERSION,key:job.key,signature:job.signature,
      result:{fileUrl:result.fileUrl,frameFileUrl:result.frameFileUrl || null}};
    saved.set(camera.filename,entry);
    try {storage.setItem(displayKey(camera.filename),JSON.stringify(entry));} catch { /* Native files still persist if web storage is full. */ }
    if(previous?.key!==next.key || previous?.url!==next.url || previous?.frameUrl!==next.frameUrl)changed(camera.filename,next);
  };
  async function ensure(camera) {
    if (!bridge()?.getCameraSample || !canRun()) return;
    const token = revision;
    const job = await config(camera,await source(camera.filename));
    if (!job || !canRun() || token !== revision) return;
    const previous = cache.get(camera.filename);
    if (previous?.key === job.key && previous.url && previous.synced && !storage.getItem(`kono-camera-sample-pending:${camera.filename}`)) return;
    const retryAt = failures.get(camera.filename) || 0;
    if (retryAt > Date.now()) return;
    let result = await bridge().getCameraSample({key:job.key});
    if(token!==revision || !canRun())return;
    if(result.fileUrl)display(camera,job,result,false);
    let synced = false;
    if (!result.fileUrl && canRun()) {
      try {
        const remote = await bridge().syncCameraSample({key:job.key,sourceHash:job.sourceHash});
        result = remote.fileUrl ? remote : result;
        synced = Boolean(remote.synced);
      } catch { /* Offline samples remain local. */ }
    }
    if (!result.fileUrl) {
      if (!canRun() || token !== revision) return;
      synced=false;
      // A saved index avoids LUT work on hits. Only a real native/cloud miss
      // needs the full processing payload again (e.g. lost or corrupt files).
      const renderJob = job.payload ? job : {...job,...await recipe(camera)};
      if (!canRun() || token !== revision) return;
      result = await bridge().renderCameraSample(renderJob);
      if(token!==revision)return;
      if(result.fileUrl)display(camera,job,result,false);
      if (canRun()) {
        try {
          const remote=await bridge().syncCameraSample({key:job.key,sourceHash:job.sourceHash});
          synced=Boolean(remote.synced);if(remote.fileUrl)result=remote;
        }
        catch { /* Retry upload on a later visit. */ }
      }
    } else if (!synced && canRun()) {
      try {
        const remote=await bridge().syncCameraSample({key:job.key,sourceHash:job.sourceHash});
        synced=Boolean(remote.synced);if(remote.fileUrl)result=remote;
      }
      catch { /* Keep local cache. */ }
    }
    if (token !== revision) return;
    publishPending(camera.filename, job.sourceHash, synced);
    if(result.fileUrl)display(camera,job,result,synced);
  }

  async function developRound(photo, target, token, needOpen=true) {
    const round=roundFor(photo.sourceHash);
    for(const camera of target) {
      if(!canRun() || token!==revision || (needOpen && !carouselOpen()))return;
      const id=camera.filename, failureKey=`${photo.sourceHash}:${id}`;
      if(round.get(id)?.checked || (failures.get(failureKey)||0)>Date.now())continue;
      try {
        let job=await config(camera,photo,index[photo.sourceHash]?.[id]);
        if(!canRun() || token!==revision || (needOpen && !carouselOpen()))return;
        let result=await bridge().getCameraSample({key:job.key});
        if(!result.fileUrl) {
          // Indexed but the file is gone: build the full recipe again under the same key.
          if(job.cheap)job={...job,...await recipe(camera,photo.sourceSize ?? null),key:job.key};
          const {favoriteSourceBlob,cheap,...payload}=job;
          if(favoriteSourceBlob)payload.favoriteSourceDataUrl=await blobDataUrl(favoriteSourceBlob);
          if(!canRun() || token!==revision || (needOpen && !carouselOpen()))return;
          result=await bridge().renderCameraSample(payload);
        }
        if(token!==revision || (needOpen && !carouselOpen()))return;
        if(!result.fileUrl)throw new Error('Sample file missing');
        const before=round.get(id);
        round.set(id,{key:job.key,url:toUrl(result.fileUrl),frameUrl:result.frameFileUrl ? toUrl(result.frameFileUrl) : null,checked:true});
        (index[photo.sourceHash] ??= {})[id]={key:job.key,signature:job.signature,fileUrl:result.fileUrl,frameFileUrl:result.frameFileUrl || null};
        saveIndex();
        if(photo===favorites[phase] && (before?.key!==job.key || before?.url!==toUrl(result.fileUrl)))showCard(id);
      } catch(error) {
        failures.set(failureKey,Date.now()+30000);
        report(`Favorite preview failed for ${id}: ${error?.message || 'unknown error'}`);
      }
    }
  }

  // Preload: every style for every carousel photo, one render per step so fades never wait. Runs while Cameras
  // or Gallery is open (canRun), starting with the photo on screen and the cards in view. Renders persist on disk.
  async function preloadOne(token) {
    const list=cameraRenderOrder(cameras(),order(),visible());
    for(let offset=0;offset<favorites.length;offset++) {
      const photo=favorites[(phase+offset)%favorites.length];
      const round=roundFor(photo.sourceHash);
      const camera=list.find(camera=>!round.get(camera.filename)?.checked && !((failures.get(`${photo.sourceHash}:${camera.filename}`)||0)>Date.now()));
      if(!camera)continue;
      await developRound(photo,[camera],token,false);
      return true;
    }
    // Every style is checked for all 5 photos: delete files no index entry uses (old recipes, photos out of rotation).
    const rotation=favorites.map(photo=>photo.sourceHash).join();
    if(favorites.length && prunedFor!==rotation && bridge()?.pruneCameraSamples) {
      prunedFor=rotation;
      const keepKeys=favorites.flatMap(photo=>Object.values(index[photo.sourceHash] || {}).map(entry=>entry.key));
      bridge().pruneCameraSamples({keepSources:favorites.map(photo=>photo.sourceHash),keepKeys})
        .then(result=>report(`Pruned ${result?.deleted ?? 0} unused sample files`)).catch(()=>{});
    }
    return false;
  }

  async function stepCarousel(token) {
    if(!carouselOpen())return;
    const onScreen=()=>{
      const ids=visible();
      return ids.length ? ids : cameraRenderOrder(cameras(),order(),[]).slice(0,4).map(camera=>camera.filename);
    };
    const target=()=>{
      const ids=onScreen();
      const sorted=order();
      const nearby=ids.map(id=>sorted.indexOf(id)).filter(index=>index>=0);
      const adjacent=nearby.length ? [sorted[Math.min(...nearby)-1],sorted[Math.max(...nearby)+1]].filter(Boolean) : [];
      return cameraRenderOrder(cameras(),sorted,[...ids,...adjacent]).slice(0,ids.length+2);
    };
    await developRound(favorites[phase],target(),token);
    if(!canRun() || token!==revision || !carouselOpen())return;
    showCurrent();
    if(favorites.length<2)return;
    if(!advanceAt)advanceAt=Date.now()+HOLD_MS;
    const next=(phase+1)%favorites.length;
    await developRound(favorites[next],target(),token);
    if(!canRun() || token!==revision || !carouselOpen() || Date.now()<advanceAt)return;
    const round=roundFor(favorites[next].sourceHash);
    const ids=onScreen();
    if(!ids.length || !ids.every(id=>round?.has(id)))return;
    await Promise.all(ids.map(async id=>{
      try { await preload(round.get(id)); }
      catch { round.delete(id); }
    }));
    if(!canRun() || token!==revision || !carouselOpen() || !onScreen().every(id=>ids.includes(id) && round.has(id)))return;
    phase=next;
    advanceAt=Date.now()+HOLD_MS;
    showCurrent(ids);
    report(`Shared camera preview ${phase+1}/${favorites.length}`);
  }

  async function step() {
    clearTimeout(timer);
    if (running) { if (active) timer=setTimeout(step,500); return; }
    const workState = canRun() ? 'ready' : document.hidden ? 'hidden' : 'paused';
    if (active && workState !== lastWorkState) {
      lastWorkState = workState;
      report(`Camera samples ${workState}`);
    }
    if (!canRun()) { if (active) timer=setTimeout(step,500); return; }
    running=true;
    const stepRevision=revision;
    try {
      await refreshSources(stepRevision);
      if(!canRun() || stepRevision!==revision)return;
      if(favorites.length) {
        if(carouselOpen())await stepCarousel(stepRevision);
        if(canRun() && stepRevision===revision)preloadPending=await preloadOne(stepRevision);
        return;
      }
      const attempted = new Set();
      while (canRun() && stepRevision===revision) {
        const camera = cameraRenderOrder(cameras(), order(), visible()).find(camera => !attempted.has(camera.filename));
        if (!camera) break;
        attempted.add(camera.filename);
        try { await ensure(camera); }
        catch (error) {
          failures.set(camera.filename, Date.now()+30000);
          if (!cache.get(camera.filename)?.url) changed(camera.filename,{error:true});
          console.warn('Camera sample paused',camera.filename,error);
          report(`Camera sample failed for ${camera.filename}: ${error?.message || 'unknown error'}`);
        }
        await new Promise(resolve => setTimeout(resolve,120));
      }
    } catch(error) {
      report(`Camera samples paused: ${error?.message || 'unknown error'}`);
    } finally {
      running=false;
      if(active)timer=setTimeout(step,stepRevision!==revision?200:favorites.length && (carouselOpen() || preloadPending)?350:carouselOpen() && bridge()?.listFavoriteCameraSampleSources?3000:30000);
    }
  }
  document.addEventListener('visibilitychange', () => {
    revision++;
    advanceAt=0;
    if (!document.hidden && active) timer=setTimeout(step,300);
  });
  return {
    get,
    hasFavoriteCarousel:()=>favorites.length>0,
    setActive(value) {
      active=value;clearTimeout(timer);
      bridge()?.setCameraSampleActivity?.({active:value}).catch(()=>{});
      if(active)timer=setTimeout(step,200);
    },
    // Recheck everything, but keep showing the indexed samples until each one is confirmed or replaced.
    invalidate() { revision++; failures.clear(); for(const round of carouselCache.values())for(const entry of round.values())entry.checked=false; advanceAt=0;if(active) timer=setTimeout(step,200); },
    refreshFavorites() { favoritesExpires=0;revision++;advanceAt=0;if(active) timer=setTimeout(step,200); },
    async assign(camera,blob) {
      const stored = await bridge().storeCameraSampleSource({dataUrl:await blobDataUrl(blob)});
      storage.setItem(`kono-camera-sample-pending:${camera.filename}`,stored.sourceHash);
      // Local choice is journaled only after the source exists in the app sandbox.
      storage.setItem(`kono-camera-sample-local:${camera.filename}`,stored.sourceHash);
      revision++;failures.clear();
      if(active) timer=setTimeout(step,0);
      return stored;
    },
  };
}

export function blobDataUrl(blob) {
  return new Promise((resolve,reject)=>{const reader=new FileReader();reader.onload=()=>resolve(reader.result);reader.onerror=()=>reject(reader.error);reader.readAsDataURL(blob);});
}
