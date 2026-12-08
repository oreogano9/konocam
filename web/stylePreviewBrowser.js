import {createCameraBrowser,cameraRenderOrder} from './cameraBrowser.js';
import {hashSample} from './cameraSamples.js';

export function createStylePreviewBrowser({getCameras,getRating,bridge,toUrl,recipe,source,onPick,onVisibility,onClose,beforeOpen=async()=>{},cancelOpen=()=>{}}) {
  let session=null,item=null,active=false,running=false,revision=0,opening=0,timer=null,expiryTimer=null;
  const previews=new Map();
  const browser=createCameraBrowser({
    previewOnly:true,getCameras,getRating,getSelected:()=>'',getSample:id=>previews.get(id)||{pending:true},
    async onSelect(camera) {
      const selected=item;
      if(!selected || expired())return false;
      await onPick(camera,selected,{originalAvailable:session.originalAvailable!==false});
    },
    onVisibility:visible=>{
      active=visible;clearTimeout(timer);
      bridge()?.setStylePreviewActivity?.({enabled:visible}).catch(()=>{});
      onVisibility(visible);
      if(visible) {scheduleExpiry();timer=setTimeout(pump,0);}else {revision++;clearTimeout(expiryTimer);}
    },
    onClose,
  });
  const expired=()=>!session || Date.now()>=session.expiresAt;
  async function cleanup() {
    await bridge()?.cleanupStylePreviewSessions?.({});
    if(expired() && browser.isOpen())browser.close();
  }
  async function expire() {
    revision++;active=false;
    bridge()?.setStylePreviewActivity?.({enabled:false}).catch(()=>{});
    clearTimeout(timer);browser.close();previews.clear();
    await cleanup();session=null;
  }
  function scheduleExpiry() {
    clearTimeout(expiryTimer);
    if(active && !document.hidden && session)expiryTimer=setTimeout(expire,Math.max(0,session.expiresAt-Date.now()));
  }
  async function pump() {
    if(running || !active || document.hidden)return;
    if(expired()) {await expire();return;}
    running=true;
    const token=revision;
    try {
      const attempted=new Set();
      while(active && !document.hidden && !expired() && token===revision) {
        const camera=cameraRenderOrder(getCameras(),browser.getOrderedCameraIds(),browser.getVisibleCameraIds()).find(camera=>!attempted.has(camera.filename));
        if(!camera)break;
        attempted.add(camera.filename);
        try {
          const config=await recipe(camera,session);
          const key=await hashSample(JSON.stringify({version:'style-previews-v3-fixed-frame-canvas',config}));
          if(previews.get(camera.filename)?.key===key)continue;
          let result=await bridge().getStylePreview({sessionId:session.sessionId,key});
          if(!result.fileUrl)result=await bridge().renderStylePreview({sessionId:session.sessionId,key,...config});
          if(token!==revision || !active || expired())break;
          const preview={key,url:toUrl(result.fileUrl),frameUrl:result.frameFileUrl?toUrl(result.frameFileUrl):null};
          previews.set(camera.filename,preview);browser.updateSample(camera.filename,preview);
        } catch(error) {
          if(token===revision && active)browser.updateSample(camera.filename,{error:true});
          console.warn('Temporary style preview unavailable',camera.filename,error);
        }
        await new Promise(resolve=>setTimeout(resolve,80));
      }
    } finally {running=false;if(active && token!==revision)timer=setTimeout(pump,200);}
  }
  document.addEventListener('visibilitychange',()=>{
    revision++;clearTimeout(timer);clearTimeout(expiryTimer);
    if(document.hidden)bridge()?.setStylePreviewActivity?.({enabled:false}).catch(()=>{});
    else cleanup().then(()=>{if(active&&!expired()){bridge()?.setStylePreviewActivity?.({enabled:true});scheduleExpiry();timer=setTimeout(pump,0);}}).catch(()=>{});
  });
  return {
    // beforeShow runs right before the strip appears (e.g. hide the SD editor without a camera-page gap).
    async open(selected,beforeShow=()=>{}) {
      const openToken=++opening;
      await cleanup();
      if(openToken!==opening || document.hidden)return;
      const token=++revision;
      const created=await bridge().createStylePreviewSession(await source(selected));
      if(token!==revision || openToken!==opening || document.hidden)return;
      if(session?.sessionId!==created.sessionId) {
        previews.clear();
        for(const camera of getCameras())browser.updateSample(camera.filename,{pending:true});
      }
      session=created;item=selected;revision++;
      browser.setNotice?.(created.originalAvailable===false?'Original unavailable; previews use the saved image.':'');
      try {
        await beforeOpen();
        if(openToken!==opening || document.hidden) {cancelOpen();return;}
        beforeShow();
        browser.open();
      } catch(error) {cancelOpen();throw error;}
    },
    close:()=>{opening++;revision++;browser.close();},isOpen:browser.isOpen,
    setOrientation:browser.setOrientation,cleanup,
    refreshRecipes() {revision++;browser.refresh();clearTimeout(timer);if(active)timer=setTimeout(pump,0);},
  };
}
