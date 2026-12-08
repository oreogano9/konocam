// Foreground-only: Android's mounted document tree, not raw USB attachment, is authoritative.
export function createSdCardWatcher({status,open,safe,visible}) {
  let previous='',pending=null,checking=false;
  return async function check() {
    if(checking || !visible())return;
    checking=true;
    try {
      const card=await status();
      const connection=card?.connection||'';
      if(!connection){previous='';pending=null;return;}
      if(connection!==previous){previous=connection;pending=card;}
      if(pending && visible() && safe()) {
        const request=pending;pending=null;
        await open(!request.available);
        const current=await status();
        previous=current?.connection||'';
      }
    } catch {previous='';pending=null; /* Retry failed providers or interrupted opens while foregrounded. */ }
    finally {checking=false;}
  };
}
