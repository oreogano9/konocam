export function adaptiveShellEnabled() {
  return true;
}

const EYEPIECE_SCALE = 2;
export function compactApertureSize(width, height, filename, requestedAspect) {
  const scale = Math.min(width / 941, height / 1672);
  const aspect = requestedAspect || (filename === 'camera-46' || filename === 'camera-5' ? 1 : filename === 'camera-25' ? .42553192 : 2 / 3);
  const apertureWidth = 109 * EYEPIECE_SCALE, apertureHeight = 175 * EYEPIECE_SCALE;
  const frameHeight = Math.min(apertureHeight, apertureWidth / .75);
  const h = Math.min(frameHeight, frameHeight * .75 / aspect);
  return {width: h * aspect * scale, height: h * scale};
}

export function startAdaptiveShell(resync, getAspect) {
  const body = document.body;
  const frame = document.querySelector('.camera-device-frame');
  const slot = document.querySelector('#cameraPreviewSlot');
  const look = document.querySelector('#lookSelect');
  const texture = document.createElement('div');
  texture.className = 'adaptive-shell-texture';
  frame.prepend(texture);
  const artwork = document.createElement('img');
  artwork.className = 'minimal-camera-artwork';
  artwork.src = SHELL_ASSETS.battery;
  artwork.alt = '';
  const eyepiece = document.createElement('div');
  eyepiece.className = 'minimal-camera-eyepiece';
  const eyepieceArt = artwork.cloneNode();
  eyepieceArt.className = 'minimal-camera-eyepiece-art';
  eyepiece.append(eyepieceArt);
  const ns='http://www.w3.org/2000/svg';
  const film = document.createElementNS(ns,'svg');
  film.classList.add('minimal-camera-film');
  film.setAttribute('preserveAspectRatio','none');film.setAttribute('aria-hidden','true');
  const filmImage=document.createElementNS(ns,'image');filmImage.setAttribute('preserveAspectRatio','none');film.append(filmImage);
  const batteryIndicator=createBatteryIndicator();
  const battery=batteryIndicator.element;
  const counter=createFilmCounter();
  texture.append(film, artwork, eyepiece,battery,counter.element);
  const batteryLabel=document.createElement('label');batteryLabel.className='settings-toggle';
  const batteryToggle=document.createElement('input');batteryToggle.type='checkbox';batteryToggle.id='cameraShellBatteryToggle';
  batteryToggle.checked=localStorage.getItem(SHELL_BATTERY_KEY)!=='0';
  batteryLabel.append(batteryToggle,document.createTextNode(' Camera battery indicator'));
  const existing = document.querySelector('#visualLevelToggle');
  existing?.closest('label')?.after(batteryLabel,batteryIndicator.controls,counter.toggleLabel,counter.controls);
  let pending = 0;
  let testFilmVariant = null,lastCamera=null,watchingBattery=false;
  const bridge=()=>window.Capacitor?.Plugins?.KonoNativeBridge;
  const filmVariants = [...Object.keys(FILM_LABELS),'camera-26'];
  function setFilm(id) {
    const asset=filmLabelAsset(id);
    film.setAttribute('viewBox',asset.viewBox);
    if(filmImage.getAttribute('href')!==asset.src)filmImage.setAttribute('href',asset.src);
    filmImage.setAttribute('width',asset.width);filmImage.setAttribute('height',asset.height);
  }
  const drawBattery=(value,charging=false)=>batteryIndicator.setStatus(value,charging);
  bridge()?.addListener?.('nativeBatteryChanged',event=>drawBattery(event.percent,event.charging));
  function syncBattery() {
    const visible=body.classList.contains('minimal-camera-shell') && body.classList.contains('camera-mode-active') && !body.classList.contains('viewfinder-expanded') && !body.classList.contains('camera-gallery-deferred') && !body.classList.contains('camera-browser-open') && !document.hidden;
    const enabled=batteryToggle.checked && visible;
    batteryIndicator.setActive(enabled);counter.setActive(visible);
    if(watchingBattery!==enabled) {
      watchingBattery=enabled;
      bridge()?.watchBattery?.({enabled}).then(result=>drawBattery(result?.percent??null,result?.charging)).catch(()=>{});
    }
    const src=batteryToggle.checked?SHELL_ASSETS.battery:SHELL_ASSETS.plain;
    if(!artwork.src.endsWith(src.slice(2)))artwork.src=src;
    if(!eyepieceArt.src.endsWith(src.slice(2)))eyepieceArt.src=src;
  }
  if(!bridge()?.watchBattery && navigator.getBattery)navigator.getBattery().then(info=>{
    const update=()=>drawBattery(info.level*100,info.charging);update();info.addEventListener('levelchange',update);info.addEventListener('chargingchange',update);
  }).catch(()=>{});
  document.addEventListener('visibilitychange',syncBattery);
  document.addEventListener('kono:shell-settings-changed',syncBattery);
  document.addEventListener('settings:refresh',()=>{batteryToggle.checked=localStorage.getItem(SHELL_BATTERY_KEY)!=='0';syncBattery();});
  batteryToggle.addEventListener('change',()=>{localStorage.setItem(SHELL_BATTERY_KEY,batteryToggle.checked?'1':'0');syncBattery();});
  document.getElementById('cameraCropToggleButton').addEventListener('click', (event) => {
    if (!body.classList.contains('minimal-camera-shell') || body.classList.contains('viewfinder-expanded')) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    const current = testFilmVariant||look.value;
    const choices = filmVariants.filter((variant) => variant !== current);
    testFilmVariant = choices[Math.floor(Math.random() * choices.length)];
    setFilm(testFilmVariant);
  }, {capture:true});
  function update() {
    pending = 0;
    const enabled = adaptiveShellEnabled();
    if (body.classList.contains('adaptive-shell-active') !== enabled) body.classList.toggle('adaptive-shell-active', enabled);
    const minimal = true;
    body.classList.toggle('minimal-camera-shell', minimal);
    syncBattery();
    if(lastCamera!==look?.value) {lastCamera=look?.value;testFilmVariant=null;}
    if (body.classList.contains('roma-viewfinder') !== (look?.value === 'camera-25')) body.classList.toggle('roma-viewfinder', look?.value === 'camera-25');
    if (!enabled || body.classList.contains('viewfinder-expanded')) { resync(); return; }
    const w = frame.clientWidth, h = frame.clientHeight;
    if (!w || !h) return;
    if (minimal) {
      // Rotate landscape artwork into the app's stable portrait coordinate space.
      const scale = Math.min(w / 941, h / 1672);
      const ox = (w - 941 * scale) / 2, oy = (h - 1672 * scale) / 2;
      const put = (el, x, y, pw, ph) => {
        Object.entries({left:ox + x * scale, top:oy + y * scale, width:pw * scale, height:ph * scale})
          .forEach(([key, value]) => el.style.setProperty('--minimal-' + key, value + 'px'));
      };
      artwork.style.width = 1672 * scale + 'px';
      artwork.style.height = 941 * scale + 'px';
      artwork.style.left = w / 2 + 'px';
      artwork.style.top = h / 2 + 'px';
      for (const key of ['width', 'height', 'left', 'top']) eyepiece.style[key] = artwork.style[key];
      for (const key of ['width','height','left','top']) {
        battery.style[key]=artwork.style[key];counter.element.style[key]=artwork.style[key];
      }
      batteryIndicator.setScale(scale);counter.setScale(scale);
      eyepieceArt.style.width = artwork.style.width;
      eyepieceArt.style.height = artwork.style.height;
      // Enlarge only the eyepiece; the full-resolution shell stays as it is. The copy is cut along the
      // eyepiece's own pill-shaped outer ring (art x 620-982, y 67-246, end radius ~91; see adaptiveShell.css),
      // so the real body, its edge rails and texture show around it. It scales about the aperture centre
      // (797.5, 156), then moves inward until the ring sits inside the body-edge rails (art y 17-46) and down
      // a little so it clears the double-exposure button. The dial overlaps its lower end and stays on top.
      const EYEPIECE_DOWN = 20;                                  // art x units (portrait: down)
      const EYEPIECE_IN = Math.max(0, 50 - (156 + (67 - 156) * EYEPIECE_SCALE)); // art y units (portrait: left)
      eyepieceArt.style.setProperty('--eyepiece-scale', String(EYEPIECE_SCALE));
      eyepieceArt.style.setProperty('--eyepiece-tx', EYEPIECE_DOWN * scale + 'px');
      eyepieceArt.style.setProperty('--eyepiece-ty', EYEPIECE_IN * scale + 'px');
      const eyepieceShift = 0;
      const {width:pw, height:ph} = compactApertureSize(w,h,look?.value,getAspect?.());
      for (const [key, value] of Object.entries({x:ox + (941 - 156 - EYEPIECE_IN)*scale - pw/2, y:oy + (797.5 + EYEPIECE_DOWN)*scale - ph/2, w:pw, h:ph, border:0}))
        frame.style.setProperty('--adaptive-' + key, value + 'px');
      put(document.getElementById('cameraFlashToggleButton'), 723, 87, 98, 98);
      put(document.getElementById('cameraFacingToggleButton'), 103, 87, 124, 124);
      put(document.getElementById('cameraDoubleExposureButton'), 723, 360, 98, 98);
      put(document.getElementById('cameraCropToggleButton'), 329, 94, 288, 104);
      put(document.getElementById('cameraCaptureButton'), 235, 235, 440, 965);
      put(film, 329, 104, 280, 82);
      setFilm(testFilmVariant||look?.value);
      resync();
      return;
    }
  }
  function schedule() { if (!pending) pending = requestAnimationFrame(update); }
  new ResizeObserver(schedule).observe(frame);
  let lastClasses = body.className;
  new MutationObserver(() => {
    if (body.className === lastClasses) return;
    lastClasses = body.className;
    schedule();
  }).observe(body, {attributes:true, attributeFilter:['class']});
  look?.addEventListener('change', schedule);
  document.addEventListener('kono:camera-selected',schedule);
  drawBattery(null);
  schedule();
}
import {filmLabelAsset,FILM_LABELS,SHELL_ASSETS,SHELL_BATTERY_KEY} from './cameraShellAssets.js';
import {createBatteryIndicator} from './batteryIndicator.js';
import {createFilmCounter} from './filmCounter.js';
