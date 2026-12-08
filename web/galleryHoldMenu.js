import {cameraRatingPopupPosition} from './cameraBrowser.js';

const ICONS = {
  favorite:'m12 2.7 2.8 5.7 6.3.9-4.6 4.5 1.1 6.3L12 17.1l-5.6 3 1.1-6.3L3 9.3l6.2-.9Z',
  styles:'M4 4h16v16H4ZM4 16l5-5 4 4 3-3 4 4M15 8h.01',
  select:'M4 4h16v16H4Zm3 8 3 3 7-7',
  frames:'M3 3h18v18H3ZM7 7h10v10H7Z',
  lightroom:'M4 20h7M4 20V4m10 16v-8m0 3c0-2 2-3 5-3',
  delete:'M6 6l12 12M18 6 6 18',
  qr:'M4 4h6v6H4ZM14 4h6v6h-6ZM4 14h6v6H4ZM14 14h2.5v2.5H14ZM17.5 17.5H20V20h-2.5ZM14 20h2.5M20 14v2.5',
};
const LABELS={styles:'Preview styles',frames:'Add, change or remove frame',lightroom:'Develop with Lightroom Effects',select:'Select photo',qr:'Share with a QR code',delete:'Delete photo'};
const isLeft=action=>action==='favorite'||action==='lightroom';

export function galleryHoldActions(item, canPreview, canDevelopLightroom=()=>false) {
  const preview=canPreview(item);
  return ['favorite', ...(preview && canDevelopLightroom(item) ? ['lightroom'] : []),
    ...(preview ? ['styles','frames'] : []), 'select', ...(preview ? ['qr'] : []), 'delete'];
}

export function createGalleryHoldMenu({onAction, onHaptic=()=>{}, canPreview=()=>true, canDevelopLightroom}) {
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
    const actions=galleryHoldActions(item,canPreview,canDevelopLightroom);
    const left=actions.filter(isLeft), right=actions.filter(action=>!isLeft(action));
    for(const action of actions) {
      const button=document.createElement('button');button.type='button';button.dataset.action=action;
      button.setAttribute('aria-label',action==='favorite'?(item.favorite?'Remove favorite':'Favorite photo'):LABELS[action]);
      if(action==='lightroom')button.title=LABELS[action];
      button.innerHTML=`<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICONS[action]}"/></svg>`;
      button.classList.toggle('is-favorite',action==='favorite' && Boolean(item.favorite));
      button.classList.toggle('is-delete',action==='delete');
      const onLeft=isLeft(action), column=onLeft?left:right;
      button.style.left=`${onLeft?position.pillX:position.imageX}px`;
      const spacing=Math.min(64,(innerHeight-16-56)/Math.max(1,column.length-1));
      const height=(column.length-1)*spacing+56;
      const top=Math.max(8,Math.min(innerHeight-height-8,onLeft?y-24:y-height/2))+column.indexOf(action)*spacing;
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
