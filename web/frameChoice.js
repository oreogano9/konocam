// "Shoot with the frame?" prompt shown when a framed camera is picked.
// ask() resolves 'frame', 'none', or null when dismissed (tap outside, back, app hidden).
export function createFrameChoice({onVisibility}={}) {
  const dialog=document.createElement('dialog');
  dialog.className='frame-choice';
  dialog.setAttribute('aria-label','Shoot with frame?');
  const card=document.createElement('div');card.className='frame-choice__card';
  const title=document.createElement('p');title.className='frame-choice__title';
  const row=document.createElement('div');row.className='frame-choice__row';
  const buttons={};
  for(const [id,label] of [['none','No frame'],['frame','With frame']]) {
    const button=document.createElement('button');button.type='button';button.dataset.choice=id;
    button.className='frame-choice__button';button.textContent=label;
    button.addEventListener('click',()=>finish(id));
    buttons[id]=button;row.append(button);
  }
  card.append(title,row);dialog.append(card);document.body.append(dialog);
  let resolver=null;
  function finish(value) {
    const resolve=resolver;resolver=null;
    if(dialog.open)dialog.close();
    resolve?.(value);
  }
  dialog.addEventListener('click',event=>{if(event.target===dialog)finish(null);});
  dialog.addEventListener('close',()=>{onVisibility?.(false);finish(null);});
  document.addEventListener('visibilitychange',()=>{if(document.hidden)finish(null);});
  return {
    ask({name,framedNow}) {
      finish(null);
      title.textContent=`${name}: shoot with its frame?`;
      buttons.frame.classList.toggle('is-current',Boolean(framedNow));
      buttons.none.classList.toggle('is-current',!framedNow);
      dialog.showModal();onVisibility?.(true);
      buttons[framedNow?'frame':'none'].focus({preventScroll:true});
      return new Promise(resolve=>{resolver=resolve;});
    },
    isOpen:()=>dialog.open,
    close:()=>finish(null),
  };
}
