export const SAMPLE_VERSION = 'camera-samples-v3-fixed-frame-canvas';
export const ratingKey = id => `kono-camera-rating:${id}`;
export const sampleKey = id => `kono-camera-sample:${id}`;

// Chooser sizing must not read the selected shooting camera's loaded overlays.
export function cameraSampleSize(filename, sourceWidth=1536, sourceHeight=1024) {
  if(filename==='camera-46')return {width:1024,height:1024};
  if(filename==='camera-25')return sourceWidth>sourceHeight
    ? {width:1024,height:Math.round(1024*.41841003)}
    : {width:Math.round(1024*.41841003),height:1024};
  const scale=Math.min(1,1024/Math.max(sourceWidth,sourceHeight));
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

export function createCameraSamples({storage, cameras, recipe, bridge, toUrl, safe, changed, defaultSource}) {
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
  let focus;
  let revision = 0;
  const canRun = () => active && !document.hidden && safe();
  const source = async id => {
    const local = storage.getItem(`kono-camera-sample-local:${id}`);
    if (/^[a-f0-9]{64}$/.test(local || '')) return local;
    const custom = sampleDescriptor(storage, id);
    if (custom) return custom.sourceHash;
    if (!defaultHash) {
      const blob = await defaultSource();
      const result = await bridge().storeCameraSampleSource({dataUrl:await blobDataUrl(blob)});
      defaultHash = result.sourceHash;
    }
    return defaultHash;
  };
  const config = async camera => {
    const sourceHash = await source(camera.filename);
    const metadata = await recipe(camera, null, {includeLut:false});
    const signature = await hashSample(JSON.stringify({version:SAMPLE_VERSION, sourceHash,
      camera:camera.filename, lut:camera.lutPath ?? camera.recipe ?? camera.filename, metadata}));
    const existing = saved.get(camera.filename);
    if (existing?.signature === signature) return {key:existing.key, sourceHash, signature};
    const payload = await recipe(camera);
    const key = await hashSample(JSON.stringify({version:SAMPLE_VERSION,sourceHash,camera:camera.filename,payload}));
    return {key,sourceHash,signature,...payload};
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
    const job = await config(camera);
    if (!canRun() || token !== revision) return;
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
  async function step() {
    clearTimeout(timer);
    if (running || !canRun()) { if (active) timer=setTimeout(step,500); return; }
    running=true;
    const stepRevision=revision;
    try {
      const ordered = cameras();
      if (focus) ordered.sort((a,b) => Number(b.filename===focus)-Number(a.filename===focus));
      for (const camera of ordered) {
        if (!canRun() || stepRevision!==revision) break;
        try { await ensure(camera); }
        catch (error) {
          failures.set(camera.filename, Date.now()+30000);
          if (!cache.get(camera.filename)?.url) changed(camera.filename,{error:true});
          console.warn('Camera sample paused',camera.filename,error);
        }
        await new Promise(resolve => setTimeout(resolve,120));
      }
    } finally { running=false;if(active) timer=setTimeout(step,stepRevision!==revision?200:30000); }
  }
  document.addEventListener('visibilitychange', () => {
    revision++;
    if (!document.hidden && active) timer=setTimeout(step,300);
  });
  return {
    get:id => cache.get(id) || {pending:true},
    setActive(value) {
      active=value;clearTimeout(timer);
      bridge()?.setCameraSampleActivity?.({active:value}).catch(()=>{});
      if(active)timer=setTimeout(step,200);
    },
    invalidate() { revision++; failures.clear(); if(active) timer=setTimeout(step,200); },
    async assign(camera,blob) {
      const stored = await bridge().storeCameraSampleSource({dataUrl:await blobDataUrl(blob)});
      storage.setItem(`kono-camera-sample-pending:${camera.filename}`,stored.sourceHash);
      // Local choice is journaled only after the source exists in the app sandbox.
      storage.setItem(`kono-camera-sample-local:${camera.filename}`,stored.sourceHash);
      revision++;focus=camera.filename;failures.clear();
      if(active) timer=setTimeout(step,0);
      return stored;
    },
  };
}

export function blobDataUrl(blob) {
  return new Promise((resolve,reject)=>{const reader=new FileReader();reader.onload=()=>resolve(reader.result);reader.onerror=()=>reject(reader.error);reader.readAsDataURL(blob);});
}
