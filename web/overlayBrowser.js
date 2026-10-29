export function isFrameArtwork(entry) {
  return entry.role === 'frame' || entry.role === 'blend' && /^frame[-_]/i.test(entry.name);
}

export const FRAME_FAVORITES_KEY = 'kono-favorite-frames';
export function readFrameFavorites(storage, entries) {
  try {
    const saved = JSON.parse(storage.getItem(FRAME_FAVORITES_KEY) ?? '[]');
    const canonical = new Map(entries.flatMap(entry => (entry.variantIds ?? [entry.id]).map(id => [id,entry.id])));
    return new Set(Array.isArray(saved) ? saved.filter(id => canonical.has(id)).map(id => canonical.get(id)) : []);
  } catch { return new Set(); }
}

export function createOverlayBrowser({catalog, assetsRoot, getSelection, onSelect, onVisibility=()=>{}}) {
  const entries = catalog.filter(isFrameArtwork);
  const dialog = document.createElement('dialog');
  dialog.className = 'overlay-browser';
  dialog.setAttribute('aria-label','Frames');
  const header = document.createElement('header');
  const title = document.createElement('h2'); title.textContent = 'Frames';
  const close = document.createElement('button'); close.type='button';close.textContent='Close';
  close.addEventListener('click',()=>dialog.close());
  header.append(title,close);
  const status = document.createElement('p');status.className='overlay-browser__status';status.setAttribute('role','status');
  const grid = document.createElement('div');grid.className='overlay-browser__grid';
  const select = async id => {
    try {
      const result = await onSelect(id);
      if (result === false) {status.textContent='Finish the current capture before changing frames.';return;}
      status.textContent='';render();
      grid.querySelector(`[data-overlay-id="${CSS.escape(id)}"]`)?.focus({preventScroll:true});
    } catch(error) {status.textContent=error?.message||'Could not load this frame. Please try again.';}
  };
  function card(id,label,entry) {
    const button=document.createElement('button');button.type='button';button.className='overlay-browser__card';
    button.dataset.overlayId=id;
    button.setAttribute('aria-pressed',String(getSelection()===id || entry?.variantIds?.includes(getSelection())));
    if(entry) {
      const image=document.createElement('img');image.alt='';image.loading='lazy';image.decoding='async';image.src=`${assetsRoot}/${entry.path}`;
      button.append(image);
    }
    const caption=document.createElement('span');caption.textContent=label;button.append(caption);
    if(entry && !entry.universalReady) {button.disabled=true;button.title='Special compositor not yet available';}
    else button.addEventListener('click',()=>select(id));
    if (!entry) return button;
    const tile = document.createElement('div');tile.className='overlay-browser__tile';
    const favorite = document.createElement('button');favorite.type='button';favorite.className='overlay-browser__favorite';
    const starred = readFrameFavorites(window.localStorage, entries).has(id);
    favorite.textContent=starred ? '★' : '☆';
    favorite.setAttribute('aria-label',`${starred ? 'Unfavorite' : 'Favorite'} ${label}`);
    favorite.setAttribute('aria-pressed',String(starred));
    favorite.addEventListener('click',()=>{
      const favorites = readFrameFavorites(window.localStorage, entries);
      if (favorites.has(id)) favorites.delete(id);else favorites.add(id);
      try {
        window.localStorage.setItem(FRAME_FAVORITES_KEY, JSON.stringify([...favorites]));
        render();
        grid.querySelector(`[data-frame-id="${CSS.escape(id)}"] .overlay-browser__favorite`)?.focus({preventScroll:true});
      } catch {status.textContent='Could not save frame favorites.';}
    });
    tile.dataset.frameId=id;tile.append(button,favorite);
    return tile;
  }
  function render() {
    grid.replaceChildren(card('stock','Camera default'),card('none','None'));
    const favorites = readFrameFavorites(window.localStorage, entries);
    const ordered = [...entries.filter(entry=>favorites.has(entry.id)),...entries.filter(entry=>!favorites.has(entry.id))];
    for(const entry of ordered) grid.append(card(entry.id,entry.paths
      ? `${entry.cameraName}${entry.paths.length > 1 ? ` · ${entry.paths.length} random frames` : ''}`
      : `${entry.cameraName} · ${entry.name}`,entry));
  }
  dialog.append(header,status,grid);document.body.append(dialog);
  dialog.addEventListener('close',()=>onVisibility(false));
  let angle=0;
  function orient() {
    for(const tile of grid.querySelectorAll('.overlay-browser__tile')) {
      tile.style.setProperty('--frame-content-angle',`${angle}deg`);
    }
  }
  return {open(){render();orient();dialog.showModal();onVisibility(true);},refresh(){if(dialog.open){render();orient();}},close(){dialog.close();},isOpen(){return dialog.open;},setOrientation(value){angle=value;orient();}};
}
