export function videoGestureAction({active,paused,busy},hold) {
  if(busy)return null;
  if(hold)return active?'stop':'start';
  return active?(paused?'resume':'pause'):null;
}

export function videoCameraSupported(filter) {
  return Boolean(filter && !filter.doubleExposureRecipe && filter.name!=='Rainbow'
    && !['135 M3','BOOTH','Pen','120 SG','ROMA'].includes(filter.name));
}

export function createVideoIndicator({exit}) {
  const root=document.createElement('div');root.className='camera-video-controls';root.hidden=true;
  const close=document.createElement('button');close.type='button';close.textContent='×';
  close.setAttribute('aria-label','Exit video mode');close.addEventListener('click',exit);
  const status=document.createElement('span');status.className='camera-video-status';status.setAttribute('role','status');
  const dot=document.createElement('i');dot.className='camera-video-dot';dot.setAttribute('aria-hidden','true');
  const time=document.createElement('span');time.textContent='0:00';
  root.append(status,close);status.append(dot,time);document.body.append(root);
  return {update({visible,active,paused,busy,durationMs=0,audio=true,error=''}) {
    root.hidden=!visible;close.disabled=active||busy;
    root.dataset.active=String(active);root.dataset.paused=String(paused);
    const seconds=Math.floor(durationMs/1000);
    const display=error?'!':busy?'…':`${Math.floor(seconds/60)}:${String(seconds%60).padStart(2,'0')}${audio?'':' ◇'}`;
    if(time.textContent!==display)time.textContent=display;
    status.setAttribute('aria-label',error||`${active?(paused?'Paused':'Recording'):'Video ready. Hold to record.'}${audio?'':'. Microphone disabled'}`);
    root.title=error||'Hold to start or finish. Tap to pause or resume. Colour look only; no paper frames.';
  }};
}
