import {cameraRelativeDelta} from './cameraNavigation.js';

export const CAMERA_ZOOM_MODES = [
  {label:'28',factor:1,softness:.03},
  {label:'35',factor:35/28,softness:.05},
  {label:'50',factor:50/28,softness:.07},
  {label:'70',factor:70/28,softness:.07},
];
export const EXPOSURE_PRIORITIES = ['shadow','normal','highlight'];
export function nextExposurePriority(value) {
  return EXPOSURE_PRIORITIES[(EXPOSURE_PRIORITIES.indexOf(value)+1)%3];
}
export function captureQualityForZoom(highestQuality,index,zoomQuality=false) {return Boolean(highestQuality || zoomQuality && index>=2);}

const icons={
  exposure:'M12 3v18M12 5a7 7 0 1 0 0 14ZM5 5l1.5 1.5M17.5 17.5 19 19',
  flash:'m13 2-9 12h7l-1 8 10-13h-7z',
  zoom:'M4 4h6M4 4v6M20 4h-6M20 4v6M4 20h6M4 20v-6M20 20h-6M20 20v-6',
  video:'M3 6h12v12H3ZM15 10l6-4v12l-6-4',
  focus:'M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4M8 12a4 4 0 0 1 8 0M8 14h8',
  grain:'M5 5h.01M12 4h.01M19 6h.01M8 10h.01M16 11h.01M4 16h.01M11 17h.01M19 18h.01M14 21h.01',
};

export function createQuickCameraSettings({read,onChange,onVisibility}) {
  const dialog=document.createElement('dialog');
  dialog.className='quick-camera-settings';
  dialog.setAttribute('aria-label','Quick camera settings');
  const panel=document.createElement('div');panel.className='quick-camera-settings__panel';
  const close=document.createElement('button');close.type='button';close.className='quick-camera-settings__close';
  close.setAttribute('aria-label','Close quick settings');
  close.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m6 6 12 12M18 6 6 18"/></svg>';
  const grid=document.createElement('div');grid.className='quick-camera-settings__grid';
  const buttons=new Map();
  for(const [id,label] of [['exposure','Normal EV'],['flash','Flash'],['zoom','50 mm max'],['focus','Out of focus'],['grain','Low-light grain'],['video','Video']]) {
    const button=document.createElement('button');button.type='button';button.dataset.setting=id;
    button.className='quick-camera-settings__tile';
    button.innerHTML=`<div class="quick-camera-settings__content"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="${icons[id]}"/></svg><span>${label}</span><strong class="quick-camera-settings__state"></strong></div>`;
    button.addEventListener('click',async()=>{
      if(button.disabled)return;
      button.disabled=true;
      try {await onChange(id);}
      catch(error) {console.warn('Quick camera setting unavailable',id,error);}
      finally {button.disabled=false;refresh();}
    });
    buttons.set(id,button);grid.append(button);
  }
  panel.append(close,grid);dialog.append(panel);document.body.append(dialog);
  let angle=0,gesture=null,suppressClickUntil=0;
  dialog.addEventListener('click',event=>{
    if(Date.now()<suppressClickUntil){event.preventDefault();event.stopPropagation();}
  },true);
  function refresh() {
    const value=read();
    const exposure=buttons.get('exposure');
    exposure.querySelector('span').textContent={shadow:'Shadow priority',normal:'Normal EV',highlight:'Highlight priority'}[value.exposure]||'Normal EV';
    exposure.dataset.active=String(value.exposure!=='normal');
    exposure.querySelector('strong').textContent=value.exposure==='normal'?'NORMAL':'PRIORITY ON';
    exposure.setAttribute('aria-label',`${exposure.querySelector('span').textContent}. Tap to cycle exposure priority.`);
    for(const [id,enabled] of [['flash',value.flash],['zoom',value.zoom70],['focus',value.defocus],['grain',value.grain],['video',value.video]]) {
      buttons.get(id).setAttribute('aria-pressed',String(Boolean(enabled)));
      buttons.get(id).querySelector('strong').textContent=id==='zoom'?(enabled?'70 MM':'50 MM'):(enabled?'ON':'OFF');
    }
    buttons.get('zoom').querySelector('span').textContent=value.zoom70?'70 mm max':'50 mm max';
    buttons.get('video').title='Native video. Long press to start/end; tap to pause/resume. Photographic look, without paper frames.';
  }
  function orient() {
    const width=window.innerWidth,height=window.innerHeight;
    const tile=Math.max(70,Math.min(170,(width-46)/2,(height-86)/3));
    panel.style.width=`${width}px`;
    panel.style.height=`${height}px`;
    grid.style.width=`${tile*2+10}px`;
    panel.style.transform='translate(-50%,-50%)';
    for(const button of buttons.values())button.querySelector('div').style.transform=`rotate(${angle}deg)`;
    gesture=null;
  }
  close.addEventListener('click',()=>dialog.close());
  dialog.addEventListener('close',()=>{gesture=null;onVisibility(false);});
  dialog.addEventListener('pointerdown',event=>{
    if(event.isPrimary && event.button===0)gesture={id:event.pointerId,x:event.clientX,y:event.clientY};
  });
  dialog.addEventListener('pointerup',event=>{
    const start=gesture;gesture=null;
    if(!start || start.id!==event.pointerId)return;
    if(Math.hypot(event.clientX-start.x,event.clientY-start.y)>10)suppressClickUntil=Date.now()+500;
    const delta=cameraRelativeDelta(event.clientX-start.x,event.clientY-start.y,angle||90);
    if(-delta.y>=60 && -delta.y>Math.abs(delta.x)*1.2) {event.preventDefault();dialog.close();}
  });
  dialog.addEventListener('pointercancel',()=>{gesture=null;suppressClickUntil=Date.now()+500;});
  document.addEventListener('visibilitychange',()=>{if(document.hidden && dialog.open)dialog.close();});
  window.addEventListener('resize',orient);
  return {open(){if(dialog.open)return;refresh();orient();dialog.showModal();onVisibility(true);},
    close(){if(dialog.open)dialog.close();},isOpen:()=>dialog.open,refresh,
    setOrientation(value){angle=Number(value)||0;orient();}};
}
