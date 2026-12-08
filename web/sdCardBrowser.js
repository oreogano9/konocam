import {sortCameraBrowserCameras,clampCameraRating} from './cameraBrowser.js';

export function sdPhotoActions(item) {return item.directory?[]:['current','change','preview'];}

export function createSdCardBrowser({bridge,toUrl,getCameras,getRating=()=>0,getCurrent,render,save,previewStyles,onVisibility=()=>{},
  getOverlay=()=>'stock',chooseOverlay=null,overlayName=id=>id==='stock'?"Camera's own":id==='none'?'None':id}) {
  const dialog=document.createElement('dialog');dialog.className='sd-card-browser';dialog.setAttribute('aria-label','SD card photos');
  const header=document.createElement('header');
  const title=document.createElement('h2');title.textContent='SD CARD';
  const button=(label,action,immediate=false)=>{const b=document.createElement('button');b.type='button';b.textContent=label;b.addEventListener('click',()=>immediate?action():run(action));return b;};
  const close=button('Close',()=>dialog.close(),true);
  const choose=button('Choose card folder',async()=>{if(!(await bridge().chooseSdPhotoFolder()).cancelled){parents=[];folder=null;showSourceChoice();}});
  // Shared by the Back button and Android's system Back: editor -> strip -> parent folder -> close.
  function goBack(system=false) {
    if(!actions.hidden){actions.hidden=true;return;}
    if(!sourceChoice.hidden){dialog.close();return;}
    if(busy || selected){cancelOperation();resetEditor();showGrid();status.textContent='Choose a photo.';return;}
    if(system && !parents.length){dialog.close();return;}
    return run(async()=>{folder=parents.pop()??null;await load();});
  }
  const back=button('Back',()=>goBack(),true);
  header.append(back,title,choose,close);
  const status=document.createElement('p');status.setAttribute('role','status');
  const sourceChoice=document.createElement('section');sourceChoice.className='sd-card-browser__source-choice';sourceChoice.hidden=true;
  sourceChoice.setAttribute('aria-label','Choose photo types');
  const sourceTitle=document.createElement('h3');sourceTitle.textContent='Which photos would you like to see?';sourceChoice.append(sourceTitle);
  for(const [value,label] of [['jpeg','JPEG / PNG (faster)'],['raw','RAW'],['all','Both']])sourceChoice.append(button(label,async()=>{
    kind=value;sourceChoice.hidden=true;await load();
  }));
  const grid=document.createElement('div');grid.className='sd-card-browser__grid';
  const more=button('Load more',()=>load(true));more.hidden=true;
  const editor=document.createElement('section');editor.className='sd-card-browser__editor';editor.hidden=true;
  const stage=document.createElement('div');stage.className='sd-card-browser__stage';
  const image=document.createElement('img');image.alt='SD card photo preview';image.draggable=false;
  const originalImage=document.createElement('img');originalImage.alt='Unedited original';originalImage.draggable=false;originalImage.hidden=true;
  const originalBadge=document.createElement('span');originalBadge.className='sd-card-browser__badge';originalBadge.textContent='ORIGINAL';originalBadge.hidden=true;
  stage.append(image,originalImage,originalBadge);
  const controls=document.createElement('div');controls.className='sd-card-browser__controls';
  const current=button('Edit with current camera',()=>apply(getCurrent()));
  const styles=document.createElement('select');styles.setAttribute('aria-label','Change camera style');
  const placeholder=document.createElement('option');placeholder.value='';placeholder.textContent='Change style';styles.append(placeholder);
  function refreshStyles() {
    const selected=styles.value;
    styles.replaceChildren();styles.append(placeholder);
    for(const camera of sortCameraBrowserCameras(getCameras(),getRating)) {
      const option=document.createElement('option');option.value=camera.filename;
      const rating=clampCameraRating(getRating(camera.filename));
      option.textContent=(rating?'\u2605'.repeat(rating)+' ':'')+camera.name;styles.append(option);
    }
    styles.value=selected;
  }
  styles.addEventListener('change',()=>{if(styles.value)run(()=>apply(styles.value,true));});
  const preview=button('Preview styles',()=>previewStyles(selected));
  // Overlay for SD edits: the camera's own, none, or any other frame; re-develops the current look.
  const overlayButton=button("Overlay: Camera's own",async()=>{
    const chosen=await chooseOverlay?.(overlay);
    if(chosen==null || chosen===overlay)return;
    overlay=chosen;syncOverlay();
    if(draft && selected)await apply(draft.filterFilename||styles.value||getCurrent(),lastStock);
  });
  overlayButton.hidden=!chooseOverlay;
  function syncOverlay(){overlayButton.textContent='Overlay: '+overlayName(overlay);}
  const saveButton=button('Save image',async()=>{
    if(!selected)return;
    // A new draft is saved once; afterwards Save only retries the Photos export of that draft.
    const pendingDraft=draft && draft!==savedDraft?draft:null;
    if(!pendingDraft && !saved?.sdExportPending)return;
    const token=revision,source=selected;
    const result=await save(source,pendingDraft,saved);
    if(token!==revision || selected!==source || !dialog.open)return;
    saved=result;if(pendingDraft)savedDraft=pendingDraft;
    if(selected.sourceHash)selected.imported=true;
    status.textContent=saved.sdExportPending?'Saved in KONO. Photos export failed; tap Retry Photos export.':'Saved to KONO gallery and Photos. Card original unchanged.';
    syncSave();
  });saveButton.className='sd-card-browser__primary';saveButton.disabled=true;
  function syncSave() {
    const fresh=Boolean(draft && draft!==savedDraft);
    saveButton.disabled=!fresh && !saved?.sdExportPending;
    saveButton.textContent=fresh?(saved?'Save new version':'Save image'):saved?.sdExportPending?'Retry Photos export':saved?'Saved':'Save image';
  }
  controls.append(current,styles,preview,overlayButton,saveButton);editor.append(stage,controls);
  const actions=document.createElement('div');actions.className='sd-card-browser__actions';actions.hidden=true;
  dialog.append(header,status,sourceChoice,grid,more,editor,actions);document.body.append(dialog);
  let overlay='stock',lastStock=false;
  let kind='jpeg',folder=null,parents=[],offset=0,hasMore=false,revision=0,operation=0,selected=null,draft=null,savedDraft=null,saved=null,url=null,busy=false,suspended=false,hold=null,observer=null;
  let compareTimer=null,compareUrl=null,compareStart=null;
  // Hold the photo to see the unedited (decoded) original; release returns to the current draft.
  function endCompare() {
    clearTimeout(compareTimer);compareTimer=null;compareStart=null;
    originalImage.hidden=true;originalBadge.hidden=true;originalImage.removeAttribute('src');
    if(compareUrl)URL.revokeObjectURL(compareUrl);compareUrl=null;
  }
  stage.addEventListener('pointerdown',event=>{
    if(event.button!==0 || !selected?.originalBlob || !draft)return;
    endCompare();compareStart={x:event.clientX,y:event.clientY};
    const source=selected;
    compareTimer=setTimeout(()=>{
      compareTimer=null;
      if(selected!==source || !dialog.open || !compareStart)return;
      compareUrl=URL.createObjectURL(source.originalBlob);originalImage.src=compareUrl;
      originalImage.hidden=false;originalBadge.hidden=false;
    },180);
  });
  stage.addEventListener('pointermove',event=>{if(compareStart && compareTimer && Math.hypot(event.clientX-compareStart.x,event.clientY-compareStart.y)>10)endCompare();});
  for(const type of ['pointerup','pointercancel','pointerleave','lostpointercapture'])stage.addEventListener(type,endCompare);
  stage.addEventListener('contextmenu',event=>event.preventDefault());
  let thumbChain=Promise.resolve();
  function setBusy(value) {
    busy=value;dialog.setAttribute('aria-busy',String(value));
    controls.inert=value;grid.inert=value;actions.inert=value;sourceChoice.inert=value;choose.disabled=value;more.disabled=value;
  }
  function cancelOperation(){operation++;revision++;setBusy(false);actions.hidden=true;}
  async function run(action) {
    if(busy)return;
    const token=++operation;setBusy(true);
    try {await action();}catch(error){if(token===operation)status.textContent=error?.message||'Card photo unavailable. Reconnect the card and try again.';}
    finally {if(token===operation){setBusy(false);if(dialog.open && !selected && sourceChoice.hidden)showGrid();}}
  }
  function resetEditor() {
    endCompare();
    revision++;selected=null;draft=null;savedDraft=null;saved=null;editor.hidden=true;actions.hidden=true;
    if(url)URL.revokeObjectURL(url);url=null;image.removeAttribute('src');saveButton.disabled=true;saveButton.textContent='Save image';styles.value='';
  }
  function show(blob) {if(url)URL.revokeObjectURL(url);url=URL.createObjectURL(blob);image.src=url;}
  function showSourceChoice() {
    observer?.disconnect();resetEditor();sourceChoice.hidden=false;grid.hidden=true;more.hidden=true;
    status.textContent='Camera JPEGs open faster. RAW photos take longer to develop. Originals stay unchanged.';
  }
  function showGrid(){grid.hidden=false;more.hidden=!hasMore;for(const card of grid.children)if(card._loadThumbnail)observer?.observe(card);}
  async function openPhoto(entry,action) {
    actions.hidden=true;
    const token=++revision;status.textContent=entry.raw?'Developing RAW source...':'Opening original...';
    const source=await bridge().readSdPhoto({id:entry.id});
    if(token!==revision || !dialog.open)return;
    const blob=await fetch(source.fileUrl?toUrl(source.fileUrl):source.dataUrl).then(response=>{if(!response.ok)throw new Error('Card photo could not be opened.');return response.blob();});
    if(token!==revision || !dialog.open)return;
    endCompare();
    selected={...entry,sdCard:true,originalBlob:blob,blob,capturedAt:source.capturedAt,sourceHash:source.sourceHash,imported:source.imported};draft=null;savedDraft=null;
    saved=source.savedItem?{...source.savedItem,sdExportPending:!source.photosSaved}:null;
    show(blob);grid.hidden=true;more.hidden=true;editor.hidden=false;actions.hidden=true;styles.value='';syncSave();
    status.textContent=source.imported?'Imported before. Develop a new look to save a new version.':entry.name+' — original remains on the card.';
    if(action==='current')await apply(getCurrent());
    if(action==='change')styles.focus();
    if(action==='preview')await previewStyles(selected);
  }
  async function apply(filename,stockFrames=false) {
    if(!selected)return;
    const token=++revision;const source=selected;
    status.textContent='Developing full-quality draft...';saveButton.disabled=true;
    lastStock=stockFrames;
    const result=await render(source,filename,stockFrames,overlay);
    if(token!==revision || selected!==source || !dialog.open)return;
    if(!result?.blob)throw new Error('This camera cannot process the photo. Try another style.');
    draft={...result,sdDraftId:`${Date.now().toString(36)}-${Math.random().toString(36).slice(2,10)}`};show(result.blob);styles.value=filename;syncSave();
    status.textContent=saved?'Draft only. Save adds this look as a new version; earlier versions stay. Hold the photo to see the original.':'Draft only. Save image to keep it; the card original is never changed. Hold the photo to see the original.';
  }
  function holdActions(entry) {
    actions.replaceChildren();
    for(const id of sdPhotoActions(entry))actions.append(button({current:'Edit with current camera',change:'Change style',preview:'Preview styles'}[id],()=>openPhoto(entry,id)));
    actions.append(button('Cancel',()=>{actions.hidden=true;}));actions.hidden=false;
  }
  async function load(append=false) {
    ++revision;observer?.disconnect();
    if(!append){resetEditor();grid.replaceChildren();offset=0;}grid.hidden=false;
    // resetEditor increments the revision too; list and thumbnail work share this generation.
    const generation=revision;
    status.textContent='Reading card folder...';more.hidden=true;
    const result=await bridge().listSdPhotos({folder,offset,kind});
    if(generation!==revision || !dialog.open)return;
    offset=result.nextOffset;hasMore=result.more;more.hidden=!hasMore;
    for(const entry of result.items) {
      const card=document.createElement('button');card.type='button';card.className='sd-card-browser__card';
      card.setAttribute('aria-label',entry.name);
      const thumb=document.createElement('img');thumb.alt='';thumb.loading='lazy';thumb.draggable=false;
      const label=document.createElement('span');label.textContent=(entry.directory?'Folder · ':entry.raw?'RAW · ':'')+entry.name;
      if(entry.directory)card.append(label);else card.append(thumb);grid.append(card);
      let held=false,start=null;
      const clear=()=>{clearTimeout(hold);hold=null;};
      card.addEventListener('pointerdown',event=>{
        if(event.button!==0 || entry.directory || busy)return;
        held=false;start={x:event.clientX,y:event.clientY};clear();
        hold=setTimeout(()=>{held=true;holdActions(entry);},450);
      });
      card.addEventListener('pointermove',event=>{if(start && Math.hypot(event.clientX-start.x,event.clientY-start.y)>10)clear();});
      for(const type of ['pointerup','pointercancel','lostpointercapture'])card.addEventListener(type,clear);
      card.addEventListener('contextmenu',event=>event.preventDefault());
      card.addEventListener('click',()=>{clear();if(held){held=false;return;}return run(async()=>{
        if(entry.directory){parents.push(folder);folder=entry.id;await load();}else await openPhoto(entry);
      });});
      card.addEventListener('keydown',event=>{if(event.key==='ContextMenu' || event.key==='F10'&&event.shiftKey){event.preventDefault();holdActions(entry);}});
      if(!entry.directory) {
        let queued=false;
        const request=()=>{if(queued)return;queued=true;thumbChain=thumbChain.catch(()=>{}).then(async()=>{
          try {
            if(!card.isConnected || !dialog.open || selected || busy)return;
            const result=await bridge().sdPhotoThumbnail({id:entry.id});
            if(card.isConnected && dialog.open && result.fileUrl){thumb.src=toUrl(result.fileUrl);card._loadThumbnail=null;}
          }catch {}finally {queued=false;}
        });};
        card._loadThumbnail=request;
      }
    }
    observer=new IntersectionObserver(entries=>{for(const entry of entries)if(entry.isIntersecting){entry.target._loadThumbnail?.();observer.unobserve(entry.target);}},{root:dialog,rootMargin:'150%'});
    for(const card of grid.children)if(card._loadThumbnail)observer.observe(card);
    status.textContent=grid.children.length?'Hold a photo for editing actions. Nothing is imported until Save.':'No RAW/JPEG/PNG photos here. Choose the photo folder on your card.';
  }
  dialog.addEventListener('close',()=>{clearTimeout(hold);endCompare();observer?.disconnect();if(!suspended){cancelOperation();resetEditor();onVisibility(false);}});
  document.addEventListener('visibilitychange',()=>{clearTimeout(hold);actions.hidden=true;endCompare();});
  return {
    async open(chooseFolder=false){if(!dialog.open){refreshStyles();overlay=getOverlay();syncOverlay();suspended=false;dialog.showModal();onVisibility(true);}await run(async()=>{
      if(chooseFolder){if((await bridge().chooseSdPhotoFolder()).cancelled){dialog.close();return;}parents=[];folder=null;}
      showSourceChoice();
    });},
    suspend(){suspended=true;dialog.close();},
    resume(){if(suspended){suspended=false;dialog.showModal();}},
    apply:(filename)=>run(()=>apply(filename,true)),
    isOpen:()=>dialog.open,
    back:()=>goBack(true),
  };
}
