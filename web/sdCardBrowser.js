export function sdPhotoActions(item) {return item.directory?[]:['current','change','preview'];}

export function createSdCardBrowser({bridge,toUrl,getCameras,getCurrent,render,save,previewStyles,onVisibility=()=>{}}) {
  const dialog=document.createElement('dialog');dialog.className='sd-card-browser';dialog.setAttribute('aria-label','SD card photos');
  const header=document.createElement('header');
  const title=document.createElement('h2');title.textContent='SD CARD';
  const button=(label,action)=>{const b=document.createElement('button');b.type='button';b.textContent=label;b.addEventListener('click',()=>run(action));return b;};
  const close=button('Close',()=>dialog.close());
  const choose=button('Choose card folder',async()=>{if(!(await bridge().chooseSdPhotoFolder()).cancelled){parents=[];folder=null;await load();}});
  const back=button('Back',async()=>{if(selected){resetEditor();grid.hidden=false;more.hidden=!hasMore;return;}folder=parents.pop()??null;await load();});
  header.append(back,title,choose,close);
  const status=document.createElement('p');status.setAttribute('role','status');
  const grid=document.createElement('div');grid.className='sd-card-browser__grid';
  const more=button('Load more',()=>load(true));more.hidden=true;
  const editor=document.createElement('section');editor.className='sd-card-browser__editor';editor.hidden=true;
  const image=document.createElement('img');image.alt='SD card photo preview';
  const controls=document.createElement('div');controls.className='sd-card-browser__controls';
  const current=button('Edit with current camera',()=>apply(getCurrent()));
  const styles=document.createElement('select');styles.setAttribute('aria-label','Change camera style');
  const placeholder=document.createElement('option');placeholder.value='';placeholder.textContent='Change style';styles.append(placeholder);
  for(const camera of getCameras()){const option=document.createElement('option');option.value=camera.filename;option.textContent=camera.name;styles.append(option);}
  styles.addEventListener('change',()=>{if(styles.value)run(()=>apply(styles.value,true));});
  const preview=button('Preview styles',()=>previewStyles(selected));
  const saveButton=button('Save image',async()=>{
    if(!selected || !draft)return;
    saved=await save(selected,draft,saved);
    status.textContent=saved.sdExportPending?'Saved in KONO. Photos export failed; tap Retry Photos export.':'Saved to KONO gallery. Card original unchanged.';
    saveButton.textContent=saved.sdExportPending?'Retry Photos export':'Saved';saveButton.disabled=!saved.sdExportPending;
  });saveButton.disabled=true;
  controls.append(current,styles,preview,saveButton);editor.append(image,controls);
  const actions=document.createElement('div');actions.className='sd-card-browser__actions';actions.hidden=true;
  dialog.append(header,status,grid,more,editor,actions);document.body.append(dialog);
  let folder=null,parents=[],offset=0,hasMore=false,revision=0,selected=null,draft=null,saved=null,url=null,busy=false,suspended=false,hold=null,observer=null;
  let thumbChain=Promise.resolve();
  async function run(action) {
    if(busy)return;busy=true;dialog.setAttribute('aria-busy','true');
    controls.inert=true;header.inert=true;
    try {await action();}catch(error){status.textContent=error?.message||'Card photo unavailable. Reconnect the card and try again.';}
    finally {busy=false;controls.inert=false;header.inert=false;dialog.setAttribute('aria-busy','false');}
  }
  function resetEditor() {
    revision++;selected=null;draft=null;saved=null;editor.hidden=true;actions.hidden=true;
    if(url)URL.revokeObjectURL(url);url=null;image.removeAttribute('src');saveButton.disabled=true;saveButton.textContent='Save image';styles.value='';
  }
  function show(blob) {if(url)URL.revokeObjectURL(url);url=URL.createObjectURL(blob);image.src=url;}
  async function openPhoto(entry,action) {
    const token=++revision;status.textContent=entry.raw?'Developing RAW source...':'Opening original...';
    const source=await bridge().readSdPhoto({id:entry.id});
    const blob=await fetch(source.dataUrl).then(response=>response.blob());
    if(token!==revision || !dialog.open)return;
    selected={...entry,sdCard:true,originalBlob:blob,blob,capturedAt:source.capturedAt};draft=null;saved=null;saveButton.textContent='Save image';
    show(blob);grid.hidden=true;more.hidden=true;editor.hidden=false;actions.hidden=true;saveButton.disabled=true;styles.value='';
    status.textContent=entry.name+' — original remains on the card.';
    if(action==='current')await apply(getCurrent());
    if(action==='change')styles.focus();
    if(action==='preview')await previewStyles(selected);
  }
  async function apply(filename,stockFrames=false) {
    if(!selected)return;
    const token=++revision;const source=selected;
    status.textContent='Developing full-quality draft...';saveButton.disabled=true;
    const result=await render(source,filename,stockFrames);
    if(token!==revision || selected!==source || !dialog.open)return;
    if(!result?.blob)throw new Error('This camera cannot process the photo. Try another style.');
    draft=result;saved=null;show(result.blob);styles.value=filename;saveButton.disabled=false;saveButton.textContent='Save image';
    status.textContent='Draft only. Save image to keep it; the card original is never changed.';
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
    const result=await bridge().listSdPhotos({folder,offset});
    if(generation!==revision || !dialog.open)return;
    offset=result.nextOffset;hasMore=result.more;more.hidden=!hasMore;
    for(const entry of result.items) {
      const card=document.createElement('button');card.type='button';card.className='sd-card-browser__card';
      const thumb=document.createElement('img');thumb.alt='';thumb.loading='lazy';
      const label=document.createElement('span');label.textContent=(entry.directory?'Folder · ':entry.raw?'RAW · ':'')+entry.name;
      if(!entry.directory)card.append(thumb);card.append(label);grid.append(card);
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
        const request=()=>{thumbChain=thumbChain.catch(()=>{}).then(async()=>{
          if(!card.isConnected || !dialog.open || selected)return;
          try {const result=await bridge().sdPhotoThumbnail({id:entry.id});if(card.isConnected && result.fileUrl)thumb.src=toUrl(result.fileUrl);}catch {}
        });};
        card._loadThumbnail=request;
      }
    }
    observer=new IntersectionObserver(entries=>{for(const entry of entries)if(entry.isIntersecting){entry.target._loadThumbnail?.();entry.target._loadThumbnail=null;observer.unobserve(entry.target);}},{root:dialog,rootMargin:'200px'});
    for(const card of grid.children)if(card._loadThumbnail)observer.observe(card);
    status.textContent=grid.children.length?'Hold a photo for editing actions. Nothing is imported until Save.':'No RAW/JPEG photos here. Choose the DCIM folder on your card.';
  }
  dialog.addEventListener('close',()=>{clearTimeout(hold);observer?.disconnect();if(!suspended){resetEditor();onVisibility(false);}});
  dialog.addEventListener('cancel',event=>{if(busy)event.preventDefault();});
  document.addEventListener('visibilitychange',()=>{clearTimeout(hold);actions.hidden=true;});
  return {
    async open(){if(!dialog.open){suspended=false;dialog.showModal();onVisibility(true);}await run(()=>load());},
    suspend(){suspended=true;dialog.close();},
    resume(){if(suspended){suspended=false;dialog.showModal();}},
    apply:(filename)=>run(()=>apply(filename,true)),
    isOpen:()=>dialog.open,
  };
}
