const STAR_PATH = 'm12 2.7 2.8 5.7 6.3.9-4.6 4.5 1.1 6.3L12 17.1l-5.6 3 1.1-6.3L3 9.3l6.2-.9Z';
const PICTURE_PATH = 'M4 4h16v16H4ZM4 16l5-5 4 4 3-3 4 4M15 8h.01';
const HOLD_MS = 450;
const MOVE_LIMIT = 10;

export function cameraBrowserKey(camera) {
  return String(camera?.filename ?? camera?.id ?? '');
}

export function clampCameraRating(value) {
  const number = Number(value);
  return Number.isFinite(number) ? Math.max(0, Math.min(3, Math.round(number))) : 0;
}

export function sortCameraBrowserCameras(cameras, getRating = () => 0) {
  const collator = new Intl.Collator('en', {sensitivity: 'base', numeric: true});
  return [...cameras].sort((a, b) => clampCameraRating(getRating(cameraBrowserKey(b))) - clampCameraRating(getRating(cameraBrowserKey(a)))
    || collator.compare(String(a.name ?? ''), String(b.name ?? ''))
    || collator.compare(String(a.id ?? cameraBrowserKey(a)), String(b.id ?? cameraBrowserKey(b)))
    || collator.compare(cameraBrowserKey(a), cameraBrowserKey(b)));
}

export function cameraRenderOrder(cameras, orderedIds = [], visibleIds = []) {
  const byId = new Map(cameras.map(camera => [cameraBrowserKey(camera), camera]));
  return [...new Set([...visibleIds, ...orderedIds, ...byId.keys()])].map(id => byId.get(id)).filter(Boolean);
}

// Relative steps retain the existing rating until the finger moves deliberately.
export function cameraRatingFromDrag(startY, currentY, initialRating, step = 40) {
  if (!Number.isFinite(startY) || !Number.isFinite(currentY) || !Number.isFinite(step) || step <= 0) {
    return clampCameraRating(initialRating);
  }
  return clampCameraRating(clampCameraRating(initialRating) + Math.round((startY - currentY) / step));
}

export function cameraRatingPopupPosition(x, y, width, height, initialRating = 0) {
  const clamp = (value, max) => Math.max(8, Math.min(value, Math.max(8, max)));
  return {
    pillX: clamp(x - 120, width - 52),
    pillY: clamp(y - 144 + clampCameraRating(initialRating) * 40, height - 176),
    imageX: clamp(x + 70, width - 56),
    imageY: clamp(y - 24, height - 56),
  };
}

export function cameraBrowserOrientation(angle, previous = 0) {
  const number = Number(angle);
  if (!Number.isFinite(number)) return previous;
  const target = Math.round(number / 90) * 90;
  const delta = ((target - previous + 540) % 360 + 360) % 360 - 180;
  return previous + delta;
}

export function cameraBrowserPointerDelta(dx, dy, angle) {
  const radians = angle * Math.PI / 180;
  const cos = Math.cos(radians), sin = Math.sin(radians);
  return {x: dx * cos + dy * sin, y: -dx * sin + dy * cos};
}

export function cameraBrowserTrack(angle) {
  const turn = ((Math.round(angle / 90) % 4) + 4) % 4;
  // Photos and browsing stay in screen coordinates; only labels follow the phone.
  return {turn, vertical: true, sign: -1, direction: 'column-reverse'};
}

export function cameraBrowserCell(index, angle, columns = 2) {
  return [columns - 1 - index % columns, Math.floor(index / columns)];
}

export function cameraBrowserGeometry(width, height, gap, turn) {
  const sideways = width < height && turn % 2 === 1;
  const columns = width > height ? 3 : 2;
  const rows = sideways ? 3 : 2;
  const aspect = sideways ? .75 : 4/3;
  const w = Math.max(1, Math.min((width - gap * (columns - 1)) / columns,
    (height - gap * (rows - 1)) * aspect / rows));
  return {columns, width:w, height:w/aspect, photoAngle:sideways ? turn === 1 ? 90 : -90 : 0};
}

function icon(path, className = '') {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('focusable', 'false');
  svg.classList.add('camera-browser__icon');
  if (className) svg.classList.add(className);
  const shape = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  shape.setAttribute('d', path);
  svg.append(shape);
  return svg;
}

function element(tag, className) {
  const node = document.createElement(tag);
  node.className = className;
  return node;
}

/**
 * getRating(filename), getSample(filename), onRate(filename, stars) use strings.
 * onSelect(camera) and onPickSample(camera) receive current camera objects.
 * getSelected may return an object or filename. getSample is synchronous:
 * {url, frameUrl, pending, error}. Load CSS separately.
 * onSelect returning false keeps the browser open. onPickSample owns navigation:
 * call close() to hide it, then resume() to restore the same order and scroll.
 * refresh() never inserts, removes or reorders cards; open() starts a new ordering.
 * previewOnly disables all rating/sample controls, but still calls onSelect.
 * setNotice(text) persists across open/resume/refresh until explicitly changed.
 * getVisibleCameraIds() returns filenames intersecting the current viewport.
 */
export function createCameraBrowser({
  getCameras, getRating = () => 0, getSelected = () => '', onSelect = () => false,
  onRate = () => {}, onPickSample = () => {}, canPickSample = () => true, getSample = () => null,
  onVisibility = () => {}, onClose = () => {}, onHaptic = () => {},
  previewOnly = false,
}) {
  const dialog = element('dialog', 'camera-browser');
  dialog.setAttribute('aria-label', 'Cameras');
  dialog.tabIndex = -1;
  const grid = element('div', 'camera-browser__grid');
  grid.setAttribute('aria-label', 'Camera styles');
  dialog.classList.toggle('camera-browser--preview-only', previewOnly);
  const status = element('p', 'camera-browser__status');
  status.setAttribute('role', 'status');
  status.setAttribute('aria-live', 'polite');
  const empty = element('p', 'camera-browser__empty');
  empty.textContent = 'No camera styles available.';
  const returnEdge = element('div', 'camera-browser__return-edge');
  returnEdge.setAttribute('aria-hidden', 'true');
  dialog.append(grid, empty, status, returnEdge);
  document.body.append(dialog);

  let ordered = [];
  const cards = new Map();
  const samples = new Map();
  let gesture = null;
  let returnTouch = null;
  let popup = null;
  let angle = 0;
  let anchorPage = 0;
  let pageExtent = 0;
  let columns = 2;
  let track = cameraBrowserTrack(0);
  let notice = '';
  let busy = false;
  let session = 0;
  let suppressClickUntil = 0;
  let restoreFocus = null;
  let resizeFrame = 0;

  const haptic = () => {
    try { Promise.resolve(onHaptic()).catch(() => {}); } catch { /* Haptics are optional. */ }
  };
  const cameraFor = key => getCameras().find(camera => cameraBrowserKey(camera) === key)
    ?? ordered.find(camera => cameraBrowserKey(camera) === key);
  const sayError = message => { status.textContent = message; };

  function setImage(image, url) {
    image.hidden = !url;
    if (!url) { image.removeAttribute('src'); return; }
    if (image.getAttribute('src') !== url) image.setAttribute('src', url);
  }

  function refreshCard(key) {
    const card = cards.get(key);
    const camera = cameraFor(key);
    if (!card || !camera) return;
    const selected = getSelected();
    const selectedKey = typeof selected === 'object' ? cameraBrowserKey(selected) : String(selected ?? '');
    const rating = clampCameraRating(getRating(key));
    card.button.setAttribute('aria-pressed', String(selectedKey === key));
    card.button.setAttribute('aria-label', `${camera.name}, ${rating} ${rating === 1 ? 'star' : 'stars'}. ${previewOnly ? 'Select to preview.' : 'Hold to rate or choose a sample.'}`);
    card.name.textContent = camera.name;
    card.rating.hidden = rating === 0;
    card.rating.setAttribute('aria-label', `${rating} stars`);
    card.rating.replaceChildren(...Array.from({length: rating}, () => icon(STAR_PATH)));
    const sample = samples.has(key) ? samples.get(key) : getSample(key);
    card.button.setAttribute('aria-busy', String(Boolean(sample?.pending)));
    card.placeholder.hidden = Boolean(sample?.url);
    card.placeholder.textContent = sample?.error ? 'Sample unavailable' : sample?.pending ? 'Developing sample' : 'Sample pending';
    if(sample?.fade && sample.url && !card.photo.hidden && card.photo.getAttribute('src') &&
        card.photo.getAttribute('src')!==sample.url && !window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
      card.outgoing?.remove();
      const outgoing=card.art.cloneNode(true);
      card.outgoing=outgoing;
      outgoing.setAttribute('aria-hidden','true');
      outgoing.classList.add('camera-browser__art--outgoing');
      outgoing.addEventListener('animationend',()=>outgoing.remove(),{once:true});
      card.art.after(outgoing);
    }
    setImage(card.photo, sample?.url);
    setImage(card.frame, sample?.frameUrl);
  }

  function scrollPosition() {
    return Math.max(0, grid.scrollHeight - grid.clientHeight - grid.scrollTop);
  }

  function rememberPosition() {
    if (!dialog.open) return;
    if (pageExtent) anchorPage = Math.max(0, scrollPosition() / pageExtent);
    returnEdge.dataset.active = String(scrollPosition() <= 1);
  }

  function layout() {
    if (!dialog.open) return;
    const width = grid.clientWidth;
    const height = grid.clientHeight;
    const gap = parseFloat(getComputedStyle(grid).gap) || 10;
    track = cameraBrowserTrack(angle);
    const geometry = cameraBrowserGeometry(width, height, gap, track.turn);
    anchorPage *= columns / geometry.columns;
    columns = geometry.columns;
    grid.style.setProperty('--camera-columns', String(columns));
    grid.style.setProperty('--camera-content-width', `${geometry.width}px`);
    grid.style.setProperty('--camera-content-height', `${geometry.height}px`);
    grid.style.setProperty('--camera-photo-width', `${geometry.photoAngle ? geometry.height : geometry.width}px`);
    grid.style.setProperty('--camera-photo-height', `${geometry.photoAngle ? geometry.width : geometry.height}px`);
    grid.style.setProperty('--camera-photo-angle', `${geometry.photoAngle}deg`);
    grid.style.setProperty('--camera-content-angle', `${angle}deg`);
    grid.dataset.turn = String(track.turn);
    grid.style.setProperty('--camera-browser-pan', 'pan-y');
    // Keep sample images and card slots fixed through rotation.
    for (const card of cards.values()) {
      const [column, row] = cameraBrowserCell(card.index, angle, columns);
      card.button.style.gridColumn = String(column + 1);
      card.button.style.gridRow = String(Math.ceil(ordered.length / columns) - row);
    }
    pageExtent = geometry.height + gap;
    grid.scrollLeft = 0;
    grid.scrollTop = Math.max(0, grid.scrollHeight - height - anchorPage * pageExtent);
    returnEdge.dataset.active = String(scrollPosition() <= 1);
  }

  function cancelGesture(suppress = false) {
    const previous = gesture;
    gesture = null;
    if (previous) {
      clearTimeout(previous.timer);
      if (previous.owner?.hasPointerCapture?.(previous.id)) previous.owner.releasePointerCapture(previous.id);
    }
    if (suppress) suppressClickUntil = Date.now() + 650;
    popup?.root.remove();
    popup = null;
    dialog.classList.remove('camera-browser--rating');
  }

  async function select(camera) {
    if (busy) return;
    const token = session;
    busy = true;
    dialog.setAttribute('aria-busy', 'true');
    status.textContent = notice;
    try {
      const result = await onSelect(camera);
      if (token !== session || !dialog.open) return;
      if (result !== false) close();
      else sayError('This camera cannot be selected yet.');
    } catch {
      if (token === session && dialog.open) sayError('Could not select this camera. Try again.');
    } finally {
      if (token === session) { busy = false; dialog.removeAttribute('aria-busy'); }
    }
  }

  async function rate(camera, rating) {
    if (previewOnly) return;
    const token = session;
    try {
      await onRate(cameraBrowserKey(camera), clampCameraRating(rating));
      if (token === session && dialog.open) refreshCard(cameraBrowserKey(camera));
    } catch {
      if (token === session && dialog.open) sayError('Could not save this rating. Try again.');
    }
  }

  async function pick(camera) {
    if (previewOnly || !canPickSample()) return;
    const token = session;
    try { await onPickSample(camera); }
    catch { if (token === session && dialog.open) sayError('Could not open the photo picker. Try again.'); }
  }

  function updatePopup(rating, imageActive) {
    if (!popup) return;
    popup.rating = rating;
    popup.imageActive = imageActive;
    popup.image.classList.toggle('is-active', imageActive);
    popup.image.setAttribute('aria-pressed', String(imageActive));
    for (const button of popup.options) {
      const value = Number(button.dataset.rating);
      button.classList.toggle('is-filled', value > 0 && value <= rating);
      button.setAttribute('aria-pressed', String(value === rating));
    }
    if (imageActive && !popup.hapticDone) { popup.hapticDone = true; haptic(); }
  }

  function showPopup(camera, x, y, keyboard = false) {
    if (previewOnly) return;
    popup?.root.remove();
    const allowSample=canPickSample();
    const root = element('div', 'camera-browser__rating-popup');
    root.setAttribute('role', 'group');
    root.setAttribute('aria-label', allowSample ? `Rate ${camera.name} or choose its sample` : `Rate ${camera.name}`);
    const pill = element('div', 'camera-browser__rating-pill');
    const options = [];
    for (const value of [3, 2, 1, 0]) {
      const button = element('button', 'camera-browser__rating-option');
      button.type = 'button';
      button.dataset.rating = String(value);
      button.setAttribute('aria-label', value ? `Assign ${value} ${value === 1 ? 'star' : 'stars'}` : 'Clear rating');
      if (value) button.append(icon(STAR_PATH));
      else button.append(element('span', 'camera-browser__zero'));
      button.addEventListener('click', () => { cancelGesture(true); void rate(camera, value); });
      options.push(button);
      pill.append(button);
    }
    const image = element('button', 'camera-browser__pick-sample');
    image.type = 'button';
    image.hidden = !allowSample;
    image.setAttribute('aria-label', `Choose sample photo for ${camera.name}`);
    image.append(icon(PICTURE_PATH));
    image.addEventListener('click', () => { cancelGesture(true); void pick(camera); });
    const bounds = dialog.getBoundingClientRect();
    const sideways=Math.abs(Math.round(angle/90))%2===1;
    const logicalWidth=sideways?bounds.height:bounds.width,logicalHeight=sideways?bounds.width:bounds.height;
    const local=cameraBrowserPointerDelta(x-bounds.left-bounds.width/2,y-bounds.top-bounds.height/2,angle);
    root.style.inset='auto';root.style.left='50%';root.style.top='50%';
    root.style.width=`${logicalWidth}px`;root.style.height=`${logicalHeight}px`;
    root.style.transform=`translate(-50%,-50%) rotate(${angle}deg)`;
    const position = cameraRatingPopupPosition(local.x+logicalWidth/2,local.y+logicalHeight/2,logicalWidth,logicalHeight,
      getRating(cameraBrowserKey(camera)));
    pill.style.left = `${position.pillX}px`; pill.style.top = `${position.pillY}px`;
    image.style.left = `${position.imageX}px`; image.style.top = `${position.imageY}px`;
    root.append(pill, image);
    dialog.append(root);
    popup = {root, pill, image, options, rating: clampCameraRating(getRating(cameraBrowserKey(camera))), imageActive: false, hapticDone: false, camera};
    dialog.classList.add('camera-browser--rating');
    updatePopup(popup.rating, false);
    if (keyboard) options.find(button => Number(button.dataset.rating) === popup.rating)?.focus();
  }

  function createCard(camera, index) {
    const key = cameraBrowserKey(camera);
    const button = element('button', 'camera-browser__card');
    button.type = 'button'; button.dataset.cameraFilename = key;
    button.tabIndex = index === 0 ? 0 : -1;
    const content = element('span', 'camera-browser__card-content');
    const photo = element('img', 'camera-browser__photo');
    photo.alt = ''; photo.loading = index < 4 ? 'eager' : 'lazy'; photo.decoding = 'async';
    const placeholder = element('span', 'camera-browser__placeholder');
    const name = element('span', 'camera-browser__name');
    const rating = element('span', 'camera-browser__stars');
    const frame = element('img', 'camera-browser__frame');
    frame.alt = 'Sample with camera frame'; frame.loading = photo.loading; frame.decoding = 'async';
    photo.addEventListener('error', () => { photo.hidden = true; placeholder.hidden = false; placeholder.textContent = 'Sample unavailable'; });
    frame.addEventListener('error', () => { frame.hidden = true; });
    const art = element('span', 'camera-browser__art');
    art.append(photo,frame);
    content.append(art, placeholder, name, rating);
    // NOMO camera icon (web/assets/camera-icons, from the NOMO 1.8.8 catalog) in the viewer's bottom-right corner.
    const iconId = /^camera-(\d+)$/.exec(key)?.[1];
    if (iconId !== undefined) {
      const badgeBox = element('span', 'camera-browser__badge-box');
      const badge = element('img', 'camera-browser__badge');
      badge.alt = ''; badge.decoding = 'async'; badge.src = `./assets/camera-icons/camera-${iconId}.png`;
      badge.addEventListener('error', () => { badgeBox.hidden = true; });
      badgeBox.append(badge); content.append(badgeBox);
    }
    button.append(content);
    button.addEventListener('click', event => {
      if (Date.now() < suppressClickUntil || popup) { event.preventDefault(); return; }
      void select(cameraFor(key));
    });
    button.addEventListener('contextmenu', event => {
      event.preventDefault();
      if (previewOnly) return;
      if (popup || Date.now() < suppressClickUntil) return;
      cancelGesture(true);
      const bounds = button.getBoundingClientRect();
      showPopup(cameraFor(key), bounds.left + bounds.width / 2, bounds.top + bounds.height / 2, true);
    });
    button.addEventListener('keydown', event => {
      const positions = {ArrowRight: index - 1, ArrowLeft: index + 1, ArrowDown: index - 2, ArrowUp: index + 2, Home: 0, End: ordered.length - 1};
      if (event.key === 'r' || event.key === 'ContextMenu' || event.key === 'F10' && event.shiftKey) {
        event.preventDefault();
        if (previewOnly) return;
        cancelGesture(true);
        const bounds = button.getBoundingClientRect();
        showPopup(cameraFor(key), bounds.left + bounds.width / 2, bounds.top + bounds.height / 2, true);
      } else if (event.key === 'p') {
        event.preventDefault(); if (!previewOnly) void pick(cameraFor(key));
      } else if (event.key in positions) {
        event.preventDefault();
        const next = Math.max(0, Math.min(ordered.length - 1, positions[event.key]));
        const target = cards.get(cameraBrowserKey(ordered[next]))?.button;
        if (target) {
          for (const card of cards.values()) card.button.tabIndex = -1;
          target.tabIndex = 0; target.focus({preventScroll: true});
          target.scrollIntoView({block: 'nearest', inline: 'nearest', behavior: 'smooth'});
        }
      }
    });
    cards.set(key, {button, content, art, photo, placeholder, name, rating, frame, index});
    grid.append(button); refreshCard(key);
  }

  function pointerDown(event) {
    if (busy || event.isPrimary === false || event.button !== 0 || popup) return;
    const card = event.target.closest('.camera-browser__card');
    const atStart = scrollPosition() <= 1;
    const edge = atStart && event.target === returnEdge;
    if (!card && !edge) return;
    gesture = {id: event.pointerId, owner: edge ? returnEdge : card, x: event.clientX, y: event.clientY,
      lastX: event.clientX, lastY: event.clientY, reverse: atStart, active: false};
    if (edge || previewOnly) return;
    const current = gesture;
    current.timer = setTimeout(() => {
      if (gesture !== current || !dialog.open) return;
      current.active = true;
      current.initialRating = clampCameraRating(getRating(card.dataset.cameraFilename));
      showPopup(cameraFor(card.dataset.cameraFilename), current.x, current.y);
      card.setPointerCapture?.(current.id);
      suppressClickUntil = Date.now() + 650;
    }, HOLD_MS);
  }

  function pointerMove(event) {
    if (!gesture || event.pointerId !== gesture.id) return;
    const current = gesture;
    current.lastX = event.clientX; current.lastY = event.clientY;
    const dx = event.clientX - current.x; const dy = event.clientY - current.y;
    const local = cameraBrowserPointerDelta(dx, dy, angle);
    if (current.active && popup) {
      event.preventDefault();
      const imageBounds = popup.image.getBoundingClientRect();
      const imageActive = !popup.image.hidden && event.clientX >= imageBounds.left - 12 && event.clientX <= imageBounds.right + 12
        && event.clientY >= imageBounds.top - 18 && event.clientY <= imageBounds.bottom + 18;
      updatePopup(cameraRatingFromDrag(0, local.y, current.initialRating), imageActive);
    } else if (current.reverse && (current.reverseDistance || dy < -10 && Math.abs(dy) > Math.abs(dx))) {
      event.preventDefault(); clearTimeout(current.timer);
      current.owner.setPointerCapture?.(current.id);
      current.reverseDistance = Math.max(0, -dy);
    } else if (Math.hypot(dx, dy) > MOVE_LIMIT) cancelGesture(true);
  }

  function pointerUp(event) {
    if (!gesture || event.pointerId !== gesture.id) return;
    if (gesture.active && popup) {
      event.preventDefault();
      const {camera, rating, imageActive} = popup;
      cancelGesture(true);
      if (imageActive) void pick(camera); else void rate(camera, rating);
    } else if (gesture.reverseDistance >= 60) { cancelGesture(true); close(); }
    else cancelGesture(Boolean(gesture.reverseDistance));
  }

  dialog.addEventListener('pointerdown', pointerDown);
  dialog.addEventListener('pointermove', pointerMove, {passive: false});
  dialog.addEventListener('pointerup', pointerUp);
  dialog.addEventListener('pointercancel', () => cancelGesture(true));
  dialog.addEventListener('lostpointercapture', event => { if (gesture?.id === event.pointerId) cancelGesture(true); });
  // A native vertical pan may cancel pointer events at the scroll boundary.
  // Track only the unconsumable upward gesture in touch events; native inertia
  // still owns all other movement, including browsing away from the start.
  dialog.addEventListener('touchstart', event => {
    if (event.touches.length !== 1 || popup || busy || scrollPosition() > 1) {returnTouch=null;return;}
    const touch=event.touches[0];
    returnTouch={id:touch.identifier,x:touch.clientX,y:touch.clientY,distance:0};
  }, {passive:true});
  dialog.addEventListener('touchmove', event => {
    if(returnTouch && !popup) {
      const touch=[...event.touches].find(value=>value.identifier===returnTouch.id);
      if(!touch || event.touches.length!==1){returnTouch=null;return;}
      const dx=touch.clientX-returnTouch.x,dy=touch.clientY-returnTouch.y;
      if(dy < -10 && Math.abs(dy)>Math.abs(dx) && scrollPosition()<=1) {
        returnTouch.distance=-dy;event.preventDefault();cancelGesture(true);
      } else if(Math.hypot(dx,dy)>MOVE_LIMIT && !returnTouch.distance) returnTouch=null;
    }
    if (popup && gesture?.active || gesture?.reverseDistance) event.preventDefault();
  }, {passive: false});
  dialog.addEventListener('touchend', event => {
    const touch=returnTouch;returnTouch=null;
    if(touch?.distance>=60 && dialog.open) {event.preventDefault();cancelGesture(true);close();}
  }, {passive:false});
  dialog.addEventListener('touchcancel',()=>{returnTouch=null;});
  grid.addEventListener('scroll', rememberPosition, {passive: true});
  dialog.addEventListener('cancel', event => { event.preventDefault(); if (popup) cancelGesture(true); else close(); });
  dialog.addEventListener('keydown', event => {
    if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); if (popup) cancelGesture(true); else close(); }
  });
  dialog.addEventListener('close', () => { if (!dialog.open) finishClose(); });
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) {returnTouch=null;cancelGesture(true);}
  });
  const observer = typeof ResizeObserver === 'function' ? new ResizeObserver(() => {
    cancelAnimationFrame(resizeFrame);
    resizeFrame = requestAnimationFrame(() => {
      if (gesture || popup) cancelGesture(true);
      layout();
    });
  }) : null;
  observer?.observe(grid);

  function refresh() { if (dialog.open) for (const key of cards.keys()) refreshCard(key); }
  function finishClose() {
    if (!dialog.classList.contains('is-open')) return;
    returnTouch=null;
    session += 1; busy = false; dialog.removeAttribute('aria-busy');
    cancelGesture(true); dialog.classList.remove('is-open');
    restoreFocus?.focus?.({preventScroll: true});
    onVisibility(false);
    onClose();
  }
  function close() { rememberPosition(); if (dialog.open) dialog.close(); finishClose(); }
  function show() {
    restoreFocus = document.activeElement;
    session += 1; busy = false; status.textContent = notice;
    dialog.showModal(); dialog.classList.add('is-open');
    dialog.focus({preventScroll: true});
    onVisibility(true); layout();
  }
  function open() {
    if (dialog.open) { refresh(); return; }
    cancelGesture(); ordered = sortCameraBrowserCameras(getCameras(), getRating);
    grid.replaceChildren(); cards.clear(); anchorPage = 0;
    ordered.forEach(createCard); empty.hidden = ordered.length > 0;
    show();
  }
  function resume() {
    if (dialog.open) { refresh(); return; }
    if (!cards.size) { open(); return; }
    show(); refresh();
  }
  return {
    open, close, isOpen: () => dialog.open, refresh, resume,
    getOrderedCameraIds: () => ordered.map(cameraBrowserKey),
    setNotice(text) { notice = String(text ?? ''); status.textContent = notice; },
    getVisibleCameraIds() {
      if (!dialog.open) return [];
      const bounds = grid.getBoundingClientRect();
      return ordered.filter(camera => {
        const rect = cards.get(cameraBrowserKey(camera)).button.getBoundingClientRect();
        return rect.right > bounds.left && rect.left < bounds.right && rect.bottom > bounds.top && rect.top < bounds.bottom;
      }).map(cameraBrowserKey);
    },
    updateSample(filename, sample) { const key = String(filename); samples.set(key, sample); if (dialog.open) refreshCard(key); },
    setOrientation(value) {
      returnTouch=null;
      rememberPosition();
      angle = cameraBrowserOrientation(value, angle);
      if (gesture || popup) cancelGesture(true);
      layout();
    },
  };
}
