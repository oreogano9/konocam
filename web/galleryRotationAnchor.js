export function installGalleryRotationAnchor(scroller, grid) {
  let key = null;
  let restoring = false;
  let revision = 0;
  let horizontal = window.innerWidth > window.innerHeight;
  let fraction = .5;
  function remember() {
    if ((window.innerWidth > window.innerHeight) !== horizontal) {restoring=true;return;}
    if (restoring || !scroller.getClientRects().length) return;
    const viewport = scroller.getBoundingClientRect();
    let nearest = Infinity;
    for (const card of grid.querySelectorAll('[data-gallery-key]')) {
      const rect = card.getBoundingClientRect();
      if (rect.bottom <= viewport.top || rect.top >= viewport.bottom || rect.right <= viewport.left || rect.left >= viewport.right) continue;
      const distance = Math.hypot((rect.left + rect.right - viewport.left - viewport.right) / 2,
        (rect.top + rect.bottom - viewport.top - viewport.bottom) / 2);
      if (distance < nearest) {
        nearest = distance; key = card.dataset.galleryKey;
        fraction = horizontal ? (rect.left+rect.right-2*viewport.left)/(2*(viewport.right-viewport.left))
          : (rect.top+rect.bottom-2*viewport.top)/(2*(viewport.bottom-viewport.top));
      }
    }
  }
  scroller.addEventListener('scroll', remember, {passive:true});
  scroller.addEventListener('pointerup', remember, {passive:true});
  window.addEventListener('resize', () => { restoring = true; });
  new MutationObserver(() => { if (!restoring) requestAnimationFrame(remember); })
    .observe(grid, {childList:true});
  remember();
  return {
    restore(horizontal) {
      const current = ++revision;
      restoring = true;
      const behavior=scroller.style?.scrollBehavior||'',snap=scroller.style?.scrollSnapType||'';
      if(scroller.style){scroller.style.scrollBehavior='auto';scroller.style.scrollSnapType='none';}
      let passes=0;
      function settle() {
        if(current!==revision)return;
        const card = [...grid.querySelectorAll('[data-gallery-key]')].find(card => card.dataset.galleryKey === key);
        if (card) {
          const viewport = scroller.getBoundingClientRect(), rect = card.getBoundingClientRect();
          if (horizontal) {
            scroller.scrollTop = 0;
            scroller.scrollLeft += (rect.left + rect.right)/2-viewport.left-fraction*(viewport.right-viewport.left);
          } else {
            scroller.scrollLeft = 0;
            scroller.scrollTop += (rect.top + rect.bottom)/2-viewport.top-fraction*(viewport.bottom-viewport.top);
          }
        }
        if(++passes<3){requestAnimationFrame(settle);return;}
        setOrientation(horizontal);
        if(scroller.style){scroller.style.scrollBehavior=behavior;scroller.style.scrollSnapType=snap;}
        restoring = false;
        remember();
      }
      settle();
    }
  };
  function setOrientation(value) {horizontal=value;}
}
