export const DOUBLE_EXPOSURE_AVAILABLE = false;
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

export function createDoubleExposure({bridge, camera, busy, displayAngle, onChange = () => {}}) {
  // The camera-body button plus the full-screen viewfinder's left-rail button drive the same state.
  const buttons = ['#cameraDoubleExposureButton', '#viewfinderDoubleExposureButton'].map(id => document.querySelector(id)).filter(Boolean);
  const guide = document.querySelector('#doubleExposureGuide');
  const slot = document.querySelector('#cameraPreviewSlot');
  const toggle = document.querySelector('#doubleExposureGuideToggle');
  let pending = null, token = 0, checkedCamera = null, blocked = false, active = null, changing = false, reported = '';
  const selectedPair = () => pending?.camera === camera();
  const stored = key => {try{return localStorage.getItem(key);}catch{return null;}};
  const supported = () => Boolean(bridge()?.getDoubleExposureState);
  const enabled = () => supported() && (camera() === DOUBLE_EXPOSURE_CAMERA || stored('kono-double-exposure') === '1');
  const ready = () => enabled() && !changing && !active && !blocked && checkedCamera === camera();
  function layout() {
    const matching = selectedPair();
    guide.hidden = !enabled() || !matching || blocked || (active?.second && active.exposed) || stored('kono-double-exposure-guide') === '0';
    for (const button of buttons) {
      button.setAttribute('aria-pressed', String(enabled()));
      button.dataset.stage = matching ? 'second' : 'first';
      button.disabled = changing || Boolean(active) || busy() || !supported();
      button.setAttribute('aria-label', camera() === DOUBLE_EXPOSURE_CAMERA
        ? 'Minilux GR: double exposure always on; hold to discard pending pair'
        : `Double exposure ${enabled() ? 'on' : 'off'}${matching ? ', second shot next; hold to discard pair' : ''}`);
    }
    const key = `${enabled()}:${matching}:${Boolean(active)}`;
    if (key !== reported) { reported = key; onChange(); }
    toggle.checked = stored('kono-double-exposure-guide') !== '0';
    if (!pending || !guide.naturalWidth || !slot.clientWidth) return;
    // Saved photographs are upright; the stable portrait camera surface is not.
    const turn = displayAngle?.() ?? (screen.orientation?.angle || 0);
    const g = guideGeometry(slot.clientWidth, slot.clientHeight, guide.naturalWidth, guide.naturalHeight, (pending.angle || 0) - turn);
    Object.assign(guide.style, {width:`${g.width}px`, height:`${g.height}px`, transform:`translate(-50%,-50%) rotate(${g.rotation}deg)`});
  }
  function apply(result) {
    blocked = Boolean(result?.blocked);
    pending = result?.pending ? result : null;
    const url = pending?.fileUrl ? `${window.Capacitor.convertFileSrc(pending.fileUrl)}?capture=${encodeURIComponent(pending.revision)}` : '';
    if (url) {
      if (guide.getAttribute('src') !== url) guide.src = url;
    } else guide.removeAttribute('src');
    layout();
  }

  async function refresh() {
    if (active || changing || !supported()) return;
    const version = ++token;
    const selected = camera();
    try {
      const result = await bridge()?.getDoubleExposureState?.();
      if (version !== token || selected !== camera()) return;
      checkedCamera = selected;
      apply(result);
    } catch (error) {
      console.warn('Double exposure state unavailable', error);
    }
  }
  function beginCapture(requestId) {
    if (!enabled()) return null;
    if (!ready()) throw new Error('Double exposure is not ready');
    token++;
    const second = selectedPair();
    active = {requestId, second, exposed:false};
    layout();
    return {doubleExposure:true, doubleExposureCamera:camera(),
      doubleExposureFirstId:second ? pending.firstId ?? pending.revision?.replace(/-\d+$/,'') ?? '' : ''};
  }

  function settleCapture(requestId, result) {
    if (active?.requestId !== requestId) return;
    active = null;
    if (result?.doubleExposureError) {
      blocked = true;
      layout();
    } else if (result?.doubleExposure) {
      apply(result.doubleExposure);
      if(checkedCamera!==camera())refresh();
    }
    else { layout(); refresh(); }
  }

  async function reset() {
    token++;
    await bridge()?.resetDoubleExposure?.();
    checkedCamera = camera();
    apply(null);
  }
  let hold = 0, held = false;
  for (const button of buttons) {
    button.addEventListener('pointerdown', event => {
      event.stopPropagation(); held = false;
      if(changing || active || busy())return;
      hold = setTimeout(async () => {
        held = true; changing = true; layout();
        try {await reset();bridge()?.hapticImpact?.({style:'light'}).catch(()=>{});}
        catch(error){console.error(error);}
        finally {changing=false;layout();}
      }, 650);
    });
    for (const name of ['pointerup','pointercancel','pointerleave']) button.addEventListener(name, () => clearTimeout(hold));
    for (const name of ['touchstart','touchmove','touchend']) button.addEventListener(name, event => event.stopPropagation(), {passive:true});
    button.addEventListener('click', async event => {
      event.stopPropagation();
      if (held || changing || active || busy() || camera() === DOUBLE_EXPOSURE_CAMERA) return;
      changing = true; layout();
      try {
        const wasEnabled = enabled();
        if(wasEnabled && (selectedPair() || blocked)) await reset();
        localStorage.setItem('kono-double-exposure', wasEnabled ? '0' : '1');
        bridge()?.hapticImpact?.({style:'light'}).catch(()=>{});
      } catch (error) { console.error(error); }
      finally { changing = false; }
      layout();
      if(enabled() && checkedCamera !== camera()) refresh();
    });
  }
  toggle.addEventListener('change', () => {try{localStorage.setItem('kono-double-exposure-guide',toggle.checked?'1':'0');}catch{}layout();});
  guide.addEventListener('load',layout);
  new ResizeObserver(layout).observe(slot);
  document.addEventListener('kono:camera-selected', refresh);
  document.addEventListener('kono:double-exposure-changed', refresh);
  document.addEventListener('kono:photo-exposed', event => {
    if (!active || active.requestId !== event.detail?.requestId) return;
    active.exposed = true;
    layout();
  });
  document.addEventListener('settings:refresh', refresh);
  document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
  refresh();
  return {enabled, refresh, layout, ready, pending:selectedPair, inFlight:()=>Boolean(active), beginCapture, settleCapture};
}
