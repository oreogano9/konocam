export function setupNearbySync({bridge, refreshGallery, busy}) {
  const cloud=document.querySelector('.android-cloud-sync-settings');
  if(!cloud || !bridge()?.configureNearbySync)return;
  const section=document.createElement('details');section.className='settings-category';
  section.innerHTML=`<summary>Nearby phone sync</summary>
    <p class="settings-help">Pair once using the host’s six-digit code and matching saved AWS credentials. With KONO open on both phones, nearby sync reconnects automatically on the same Wi-Fi or hotspot. Only photos taken within the last seven days transfer, oldest first. Originals, edits, favorites and deletions sync both ways. Transfers appear in the normal gallery arrows; AWS backup remains separate. Both phones need Beta 83 or newer.</p>
    <button type="button" data-host>Host on this phone</button>
    <label class="select-control">Pairing code<input type="text" data-code inputmode="numeric" maxlength="6" pattern="[0-9]{6}" autocomplete="off" spellcheck="false" aria-label="Six-digit nearby phone pairing code"></label>
    <button type="button" data-copy>Copy pairing code</button>
    <button type="button" data-join>Connect to other phone</button>
    <button type="button" data-stop>Pause nearby sync</button>
    <output data-status aria-live="polite"></output>`;
  cloud.append(section);
  const code=section.querySelector('[data-code]'),status=section.querySelector('[data-status]');
  const buttons=[...section.querySelectorAll('button')];
  async function configure(options) {
    buttons.forEach(button=>button.disabled=true);
    try {
      const result=await bridge().configureNearbySync(options);
      if(result.code)code.value=result.code;
      status.textContent=result.phase;
    }catch(error){status.textContent=error.message || 'Nearby sync unavailable';}
    finally{buttons.forEach(button=>button.disabled=false);}
  }
  section.querySelector('[data-host]').addEventListener('click',()=>configure({enabled:true,host:true}));
  section.querySelector('[data-join]').addEventListener('click',()=>configure({enabled:true,host:false,code:code.value}));
  section.querySelector('[data-stop]').addEventListener('click',()=>configure({enabled:false}));
  section.querySelector('[data-copy]').addEventListener('click',async()=>{
    try{await navigator.clipboard.writeText(code.value);status.textContent='Pairing code copied';}
    catch{code.focus();code.select();status.textContent='Select and copy the pairing code';}
  });
  let dirty=false,timer=0;
  const refresh=()=>{
    timer=0;
    if(!dirty || document.hidden)return;
    if(busy()){timer=setTimeout(refresh,1000);return;}
    dirty=false;Promise.resolve(refreshGallery()).catch(error=>{status.textContent=error.message;});
  };
  Promise.resolve(bridge().addListener('nativeNearbySync',event=>{
    status.textContent=event.phase;
    if(event.changed){dirty=true;if(!timer)timer=setTimeout(refresh,250);}
  })).catch(error=>{status.textContent=error.message;});
  document.addEventListener('visibilitychange',()=>{
    if(document.hidden){clearTimeout(timer);timer=0;}else{refresh();readStatus();}
  });
  async function readStatus(){try{const result=await bridge().getNearbySyncStatus();status.textContent=result.phase;}catch{}}
  readStatus();
}
