export const DOUBLE_EXPOSURE_CAMERA = 'minilux-gr';
export function exposureCamera(camera, pending) {
  return camera === DOUBLE_EXPOSURE_CAMERA ? (pending ? 'camera-37' : 'camera-4') : camera;
}
export function guideGeometry(width, height, imageWidth, imageHeight, angle, fit = 'cover') {
  const rotation = ((angle % 360) + 360) % 360;
  const sideways = rotation === 90 || rotation === 270;
  const scale = (fit === 'contain' ? Math.min : Math.max)(width / (sideways ? imageHeight : imageWidth), height / (sideways ? imageWidth : imageHeight));
  return {width: imageWidth * scale, height: imageHeight * scale, rotation};
}

export function createDoubleExposure({bridge, camera, busy}) {
  const button = document.querySelector('#cameraDoubleExposureButton');
  const guide = document.querySelector('#doubleExposureGuide');
  const slot = document.querySelector('#cameraPreviewSlot');
  const toggle = document.querySelector('#doubleExposureGuideToggle');
  let pending = null, token = 0, ready = false, exposedRevision = null, changing = false;
  const stored = key => {try{return localStorage.getItem(key);}catch{return null;}};
  const enabled = () => camera() === DOUBLE_EXPOSURE_CAMERA || stored('kono-double-exposure') === '1';
  function layout() {
    const matching = pending?.camera === camera();
    guide.hidden = !enabled() || !matching || pending.blocked || pending.revision === exposedRevision || stored('kono-double-exposure-guide') === '0';
    button.setAttribute('aria-pressed', String(enabled()));
    button.dataset.stage = matching ? 'second' : 'first';
    button.disabled = changing || busy() || !bridge()?.getDoubleExposureState;
    button.setAttribute('aria-label', camera() === DOUBLE_EXPOSURE_CAMERA
      ? 'Minilux GR: double exposure always on; hold to discard pending pair'
      : `Double exposure ${enabled() ? 'on' : 'off'}${pending ? ', second shot next; hold to discard pair' : ''}`);
    toggle.checked = stored('kono-double-exposure-guide') !== '0';
    if (!pending || !guide.naturalWidth || !slot.clientWidth) return;
    // Saved photographs are upright; the stable portrait camera surface is not.
    const displayAngle = window.innerWidth > window.innerHeight ? (screen.orientation?.angle || 90) : (screen.orientation?.angle || 0);
    const fit = document.body.classList.contains('viewfinder-expanded') && !['camera-25','camera-46'].includes(camera()) ? 'contain' : 'cover';
    const g = guideGeometry(slot.clientWidth, slot.clientHeight, guide.naturalWidth, guide.naturalHeight, pending.angle - displayAngle, fit);
    Object.assign(guide.style, {width:`${g.width}px`, height:`${g.height}px`, transform:`translate(-50%,-50%) rotate(${g.rotation}deg)`});
  }
  async function refresh() {
    const version = ++token;
    const selected = camera();
    ready = false; layout();
    try {
      const result = await bridge()?.getDoubleExposureState?.();
      if (version !== token || selected !== camera()) return;
      ready = !result?.blocked;
      pending = result?.pending && result.camera === camera() ? result : null;
      if (pending) guide.src = `${window.Capacitor.convertFileSrc(pending.fileUrl)}?capture=${encodeURIComponent(pending.revision)}`;
      else guide.removeAttribute('src');
      layout();
    } catch (error) { console.warn('Double exposure state unavailable', error); }
  }
  async function reset() {
    token++;
    await bridge()?.resetDoubleExposure?.();
    pending = null; exposedRevision = null; ready = true; guide.removeAttribute('src'); layout();
  }
  let hold = 0, held = false;
  button.addEventListener('pointerdown', event => {
    event.stopPropagation(); held = false;
    if(changing || busy())return;
    hold = setTimeout(() => { held = true; reset().catch(console.error); bridge()?.hapticImpact?.({style:'light'}).catch(()=>{}); }, 650);
  });
  for (const name of ['pointerup','pointercancel','pointerleave']) button.addEventListener(name, () => clearTimeout(hold));
  for (const name of ['touchstart','touchmove','touchend']) button.addEventListener(name, event => event.stopPropagation(), {passive:true});
  button.addEventListener('click', async event => {
    event.stopPropagation();
    if (held || changing || busy() || camera() === DOUBLE_EXPOSURE_CAMERA) return;
    changing = true; layout();
    try {
      await reset();
      localStorage.setItem('kono-double-exposure', enabled() ? '0' : '1');
    } catch (error) { console.error(error); }
    finally { changing = false; }
    layout();
  });
  toggle.addEventListener('change', () => {try{localStorage.setItem('kono-double-exposure-guide',toggle.checked?'1':'0');}catch{}layout();});
  guide.addEventListener('load',layout);
  new ResizeObserver(layout).observe(slot);
  document.addEventListener('kono:camera-selected', refresh);
  document.addEventListener('kono:double-exposure-changed', refresh);
  document.addEventListener('kono:photo-exposed', () => {
    if(pending?.camera === camera()) {exposedRevision = pending.revision;layout();}
  });
  document.addEventListener('settings:refresh', refresh);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
  refresh();
  return {enabled, refresh, layout, captureFailed: () => {exposedRevision=null;layout();}, ready: () => ready, pending: () => pending?.camera === camera()};
}
