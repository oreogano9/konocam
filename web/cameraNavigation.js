// Angles match the native capture rotation, not the orientation of the WebView.
export function cameraRelativeDelta(dx, dy, angle) {
  const radians = angle * Math.PI / 180;
  return {x:dx*Math.cos(radians)+dy*Math.sin(radians),y:-dx*Math.sin(radians)+dy*Math.cos(radians)};
}

export function cameraGesture(dx, dy, angle, threshold=60) {
  const delta = cameraRelativeDelta(dx,dy,angle);
  if (Math.max(Math.abs(delta.x),Math.abs(delta.y)) < threshold) return null;
  if (Math.abs(delta.x) > Math.abs(delta.y)*1.2) return delta.x > 0 ? 'cameras' : 'gallery';
  if (-delta.y > Math.abs(delta.x)*1.2) return 'frames';
  if (delta.y > Math.abs(delta.x)*1.2) return 'quick-settings';
  return null;
}

export function createCameraNavigation({target,enabled,angle,onNavigate,onDrag,onCancel}) {
  let gesture;
  const cancel = () => {gesture=null;onCancel();};
  target.addEventListener('pointerdown',event=>{
    if (!enabled() || !event.isPrimary || event.button !== 0) return;
    if (event.target.closest('input,select,label') || event.target.closest('button:not(#cameraPreviewGalleryButton):not(#cameraCaptureButton)')) return;
    gesture={id:event.pointerId,x:event.clientX,y:event.clientY,angle:angle(),route:null};
  });
  target.addEventListener('pointermove',event=>{
    if (!gesture || event.pointerId!==gesture.id) return;
    if (gesture.angle!==angle()) {cancel();return;}
    const dx=event.clientX-gesture.x,dy=event.clientY-gesture.y;
    const route=cameraGesture(dx,dy,gesture.angle,10);
    if (!gesture.route && route) gesture.route=route;
    if (!gesture.route) return;
    event.preventDefault();
    const delta=cameraRelativeDelta(dx,dy,gesture.angle);
    const distance=gesture.route==='cameras'?delta.x:gesture.route==='gallery'?-delta.x:gesture.route==='quick-settings'?delta.y:-delta.y;
    onDrag(gesture.route,Math.max(0,distance),dx,dy);
  },{passive:false});
  target.addEventListener('pointerup',event=>{
    if (!gesture || event.pointerId!==gesture.id) return;
    const current=gesture;gesture=null;
    const route=cameraGesture(event.clientX-current.x,event.clientY-current.y,current.angle);
    if (route && route===current.route && enabled()) onNavigate(route);
    else onCancel();
  });
  target.addEventListener('pointercancel',cancel);
  document.addEventListener('visibilitychange',()=>{if(document.hidden)cancel();});
  return {cancel};
}
