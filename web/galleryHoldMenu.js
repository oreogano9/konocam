import {cameraRatingPopupPosition} from './cameraBrowser.js';

const ICONS = {
  favorite:'m12 2.7 2.8 5.7 6.3.9-4.6 4.5 1.1 6.3L12 17.1l-5.6 3 1.1-6.3L3 9.3l6.2-.9Z',
  styles:'M4 4h16v16H4ZM4 16l5-5 4 4 3-3 4 4M15 8h.01',
  select:'M4 4h16v16H4Zm3 8 3 3 7-7',
  frames:'M3 3h18v18H3ZM7 7h10v10H7Z',
};

export function galleryHoldActions(item, canPreview) {
  return ['favorite', ...(canPreview(item) ? ['styles','frames'] : []), 'select'];
}

export function createGalleryHoldMenu({onAction, onHaptic=()=>{}, canPreview=()=>true}) {
  let current=null;
  function cancel() {
    const previous=current;current=null;
    previous?.root.remove();
    if(previous?.owner?.hasPointerCapture?.(previous.id))previous.owner.releasePointerCapture(previous.id);
    document.body.classList.remove('gallery-hold-active');
  }
  function choose(action) {
    const item=current?.item;cancel();
    if(item && action)Promise.resolve(onAction(action,item)).catch(error=>console.error('Gallery action failed',error));
  }
  function open(item,x,y,owner,id,keyboard=false) {
    cancel();
    const root=document.createElement('div');root.className='gallery-hold-menu';
    root.setAttribute('role','group');root.setAttribute('aria-label','Photo actions');
    const position=cameraRatingPopupPosition(x,y,innerWidth,innerHeight);
    const buttons=[];
    const actions=galleryHoldActions(item,canPreview);
    for(const action of actions) {
      const button=document.createElement('button');button.type='button';button.dataset.action=action;
      button.setAttribute('aria-label',action==='favorite'?(item.favorite?'Remove favorite':'Favorite photo'):action==='styles'?'Preview styles':action==='frames'?'Add, change or remove frame':'Select photo');
      button.innerHTML=`<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[action]}"/></svg>`;
      button.classList.toggle('is-favorite',action==='favorite' && Boolean(item.favorite));
      button.style.left=`${action==='favorite'?position.pillX:position.imageX}px`;
      const right=actions.filter(value=>value!=='favorite');
      const rightHeight=(right.length-1)*64+56;
      const rightTop=Math.max(8,Math.min(innerHeight-rightHeight-8,y-rightHeight/2));
      const top=action==='favorite'?Math.max(8,Math.min(innerHeight-56,y-24)):
        rightTop+right.indexOf(action)*64;
      button.style.top=`${top}px`;
      button.addEventListener('click',()=>choose(action));root.append(button);buttons.push(button);
    }
    current={root,item,owner,id,buttons,active:null,pulsed:new Set()};
    document.body.append(root);document.body.classList.add('gallery-hold-active');
    if(!keyboard)owner?.setPointerCapture?.(id);
    else buttons[0]?.focus();
  }
  function move(event) {
    if(!current || event.pointerId!==current.id)return false;
    event.preventDefault();
    const target=current.buttons.find(button=>{
      const rect=button.getBoundingClientRect();
      return event.clientX>=rect.left-10 && event.clientX<=rect.right+10 && event.clientY>=rect.top-6 && event.clientY<=rect.bottom+6;
    });
    current.active=target?.dataset.action||null;
    current.buttons.forEach(button=>button.classList.toggle('is-active',button===target));
    if(target && !current.pulsed.has(current.active)) {
      current.pulsed.add(current.active);try {Promise.resolve(onHaptic()).catch(()=>{});}catch {}
    }
    return true;
  }
  function end(event) {
    if(!current || event.pointerId!==current.id)return false;
    event.preventDefault();choose(current.active);return true;
  }
  document.addEventListener('pointerdown',event=>{
    if(current && !current.root.contains(event.target))cancel();
  },true);
  document.addEventListener('keydown',event=>{
    if(current && event.key==='Escape'){event.preventDefault();cancel();}
  });
  document.addEventListener('touchmove',event=>{if(current)event.preventDefault();},{passive:false});
  document.addEventListener('visibilitychange',()=>{if(document.hidden)cancel();});
  return {open,move,end,cancel,isOpen:()=>Boolean(current)};
}
