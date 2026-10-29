package com.konocam.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;
import com.getcapacitor.JSObject;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Foreground-only, authenticated local transfer. No HTTP server or public gallery paths. */
final class KonoNearbySync {
    private static final int PORT=49373, CHUNK=1024*1024, LEGACY_CHUNK=256*1024, MAX_FRAME=8*1024*1024;
    private static final String[] FILES={"fileUrl","originalFileUrl","thumbnailFileUrl","transparentFileUrl"};
    private static final String[] FIELDS={"id","filename","createdAt","capturedAt","orderAt","syncUpdatedAt","width","height","cameraName",
        "filterFilename","orientation","editRecipe","doubleExposure","firstExposureId","secondExposureId","syncContentHash","syncHashVersion"};
    private final Context context;
    private final KonoGalleryStore store;
    private final SharedPreferences prefs;
    private final Consumer<JSObject> listener;
    private final BooleanSupplier busy;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private final Map<String,CachedAsset> digestCache=new ConcurrentHashMap<>();
    static final class CachedAsset {
        final long size,modified;final JSONObject asset;
        CachedAsset(File file,JSONObject asset){size=file.length();modified=file.lastModified();this.asset=asset;}
        CachedAsset(long size,long modified,JSONObject asset){this.size=size;this.modified=modified;this.asset=asset;}
        boolean matches(File file){return size==file.length() && modified==file.lastModified();}
    }
    private final ExecutorService preparation=Executors.newSingleThreadExecutor();
    private Future<JSONObject> preparedManifest;
    private boolean cacheLoaded,cacheDirty;
    private volatile Socket clientSocket;
    private int peerVersion;
    private final java.util.concurrent.atomic.AtomicBoolean wakeQueued=new java.util.concurrent.atomic.AtomicBoolean();
    private android.net.ConnectivityManager.NetworkCallback networkCallback;
    private volatile boolean preparing;
    private volatile boolean clientWaiting;
    private final String sessionId=UUID.randomUUID().toString();
    private long syncedLocalGeneration=-1,syncedRemoteGeneration=-1;
    private String syncedPeerSession="";
    private final java.util.concurrent.atomic.AtomicLong galleryGeneration=new java.util.concurrent.atomic.AtomicLong();
    private final Object changes=new Object();
    private volatile int sendingTotal,sendingDone,receivingTotal,receivingDone;
    private volatile boolean foreground=true, closed;
    private volatile ServerSocket server;
    private volatile Socket activeSocket;
    private volatile String phase="Off";
    private android.net.nsd.NsdManager.RegistrationListener registration;
    private android.net.nsd.NsdManager.DiscoveryListener discovery;
    private volatile String discoveredHost;
    private volatile byte[] transportKey;

    KonoNearbySync(Context context,KonoGalleryStore store,Consumer<JSObject> listener,BooleanSupplier busy) {
        this.context=context;this.store=store;this.listener=listener;this.busy=busy;
        prefs=context.getSharedPreferences("KonoNearbySync",Context.MODE_PRIVATE);
        worker.scheduleWithFixedDelay(this::tick,1,10,TimeUnit.SECONDS);
    }
    JSObject status() {return new JSObject().put("enabled",prefs.getBoolean("enabled",false))
        .put("host",prefs.getBoolean("host",false)).put("phase",phase)
        .put("preparing",preparing).put("sendingTotal",sendingTotal).put("sendingDone",sendingDone)
        .put("receivingTotal",receivingTotal).put("receivingDone",receivingDone);}
    boolean isActive(){return preparing || sendingTotal>sendingDone || receivingTotal>receivingDone;}
    void galleryChanged(){galleryGeneration.incrementAndGet();synchronized(changes){changes.notifyAll();}if(clientWaiting)closeClient();requestSync();}
    void requestSync(){if(!closed && foreground && prefs.getBoolean("enabled",false) && wakeQueued.compareAndSet(false,true))try{worker.execute(()->{wakeQueued.set(false);tick();});}catch(RejectedExecutionException ignored){wakeQueued.set(false);}}
    synchronized JSObject configure(JSObject options) throws Exception {
        stopConnections();stopDiscovery();
        syncedLocalGeneration=-1;syncedPeerSession="";
        if(!options.optBoolean("enabled")) {prefs.edit().putBoolean("enabled",false).apply();stopNetworkObservation();phase="Off";return status();}
        String code=options.optString("code","").trim();
        if(options.optBoolean("host")) {
            code=prefs.getString("hostCode","");
            if(!code.matches("[0-9]{6}"))code=String.format(Locale.ROOT,"%06d",new SecureRandom().nextInt(1000000));
            transportKey=KonoCloudSyncManager.nearbyKey(context,code);
            prefs.edit().putBoolean("enabled",true).putBoolean("host",true).putString("hostCode",code).putString("code",code).remove("hostKey").remove("key").apply();
            observeNetwork();ensureServer();requestSync();
            return status().put("code",code);
        }
        if(!code.matches("[0-9]{6}"))throw new IOException("Enter the six digits shown on the other phone");
        transportKey=KonoCloudSyncManager.nearbyKey(context,code);
        prefs.edit().putBoolean("enabled",true).putBoolean("host",false).putString("code",code).remove("key").apply();
        phase="Waiting for paired phone";observeNetwork();startDiscovery();requestSync();return status();
    }
    void foreground(boolean value) {foreground=value;if(!value){stopConnections();stopDiscovery();stopNetworkObservation();}else requestSync();}
    void credentialsChanged(){stopConnections();stopDiscovery();transportKey=null;syncedLocalGeneration=-1;syncedPeerSession="";}
    void close(){closed=true;foreground(false);worker.shutdownNow();preparation.shutdownNow();}
    private void emit(String text,boolean changed) {phase=text;listener.accept(status().put("changed",changed));}
    private void tick() {
        if(closed || !foreground || !prefs.getBoolean("enabled",false) || busy.getAsBoolean())return;
        try {
            observeNetwork();
            if(prefs.getBoolean("host",false)){ensureServer();return;}
            startDiscovery();sync();
        } catch(Exception error){if(foreground && !wakeQueued.get())emit("Waiting for paired phone: "+error.getMessage(),false);}
        finally {if(!prefs.getBoolean("host",false)){closeClient();clearProgress();}}
    }
    private synchronized void ensureServer() throws Exception {
        if(!foreground)return;
        if(server!=null){registerService();return;}
        ServerSocket socket=new ServerSocket();socket.setReuseAddress(true);socket.bind(new InetSocketAddress(PORT));server=socket;
        registerService();emit("Ready for paired phone",false);
        Thread thread=new Thread(()->{
            while(foreground && !closed && server==socket) {
                Socket client=null;
                try {
                    client=socket.accept();
                    try(Socket connection=client) {
                    client.setSoTimeout(15000);activeSocket=client;
                    byte[] key=key();
                    while(foreground && server==socket && !client.isClosed()) {
                        JSONObject request=read(client,key),reply;
                        if(busy.getAsBoolean())reply=new JSONObject().put("error","Capture in progress");
                        else try {reply=handle(request);}catch(Exception error){reply=new JSONObject().put("error",String.valueOf(error.getMessage()));}
                        write(client,key,reply);
                    }
                    }
                } catch(Exception ignored) {} finally {KonoGalleryStore.releaseSyncTransfers(client);if(activeSocket==client)activeSocket=null;if(server==socket)clearProgress();}
            }
        },"KonoNearbyHost");thread.setDaemon(true);thread.start();
    }
    private JSONObject handle(JSONObject request) throws Exception {
        checkActive();
        switch(request.getString("op")) {
            case "manifest":return manifest();
            case "probe":return new JSONObject().put("generation",galleryGeneration.get()).put("session",sessionId).put("transportVersion",4);
            case "finish":saveCache();clearProgress();emit("Nearby galleries synced",false);return new JSONObject();
            case "wait": {
                long generation=request.getLong("generation"),until=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
                synchronized(changes){while(galleryGeneration.get()==generation && System.nanoTime()<until){checkActive();changes.wait(250);}}
                return new JSONObject().put("changed",galleryGeneration.get()!=generation);
            }
            case "deletions": mergeDeletions(request.getJSONObject("entries"));return new JSONObject();
            case "favorites":if(store.mergeFavorites(request.getJSONObject("entries"),true))changed();return new JSONObject();
            case "get": {
                hostProgress(request,true);
                JSONObject record=record(request.getString("id"));String field=fileField(request.getString("field"));
                JSONObject asset=record.getJSONObject("assets").getJSONObject(field);
                if(!asset.getString("sha").equals(request.getString("sha")))throw new IOException("Photo changed; retry");
                File file=galleryFile(record.getString(field));long offset=request.getLong("offset");
                if(offset<0 || offset>file.length())throw new IOException("Invalid offset");
                int chunkSize=request.optInt("chunkSize",LEGACY_CHUNK);
                if(chunkSize<=0 || chunkSize>CHUNK)throw new IOException("Invalid chunk size");
                byte[] chunk=new byte[(int)Math.min(chunkSize,file.length()-offset)];
                try(RandomAccessFile input=new RandomAccessFile(file,"r")){input.seek(offset);input.readFully(chunk);}
                return new JSONObject().put("data",Base64.encodeToString(chunk,Base64.NO_WRAP));
            }
            case "offset":
                validId(request.getString("id"));
                if(!KonoGalleryStore.claimSyncTransfer(request.getString("id"),activeSocket))throw new IOException("Photo is already syncing; retry");
                hostProgress(request,false);return new JSONObject().put("offset",partial(request).length());
            case "put": {
                validId(request.getString("id"));
                if(!KonoGalleryStore.claimSyncTransfer(request.getString("id"),activeSocket))throw new IOException("Photo is already syncing; retry");
                hostProgress(request,false);
                File file=partial(request);byte[] bytes=Base64.decode(request.getString("data"),Base64.NO_WRAP);
                long size=request.optLong("size",80L*1024*1024);validateSize(size);
                if(bytes.length>CHUNK || request.getLong("offset")!=file.length() || file.length()+bytes.length>size)throw new IOException("Invalid transfer chunk");
                try(FileOutputStream output=new FileOutputStream(file,true)){output.write(bytes);if(!request.has("size") || file.length()==size)output.getFD().sync();}
                return new JSONObject().put("offset",file.length());
            }
            case "commit": {
                String id=request.getJSONObject("record").getString("id");validId(id);
                if(!KonoGalleryStore.claimSyncTransfer(id,activeSocket))throw new IOException("Photo is already syncing; retry");
                try{return new JSONObject().put("committed",commit(request.getJSONObject("record")));}
                finally{KonoGalleryStore.releaseSyncTransfer(id,activeSocket);receivingDone=Math.min(receivingTotal,receivingDone+1);}
            }
            default:throw new IOException("Unknown local sync request");
        }
    }
    private void sync() throws Exception {
        if(syncedLocalGeneration>=0 && !syncedPeerSession.isEmpty()) {
            JSONObject probe;
            try{probe=rpc(new JSONObject().put("op","probe"));}
            catch(Exception error){syncedLocalGeneration=-1;throw error;}
            if(syncedLocalGeneration==galleryGeneration.get() && syncedRemoteGeneration==probe.getLong("generation") && syncedPeerSession.equals(probe.getString("session"))) {
                emit("Nearby galleries synced",false);waitForChanges(syncedRemoteGeneration);return;
            }
        }
        JSONObject local=snapshot();
        JSONObject remote;
        do {
            remote=rpc(new JSONObject().put("op","manifest"));
            if(remote.optBoolean("preparing")){emit("Other phone is preparing its gallery",false);Thread.sleep(1000);checkActive();}
        } while(remote.optBoolean("preparing"));
        if (peerVersion < 4) throw new IOException("Update both phones to Beta 83 for last-seven-day sync");
        mergeDeletions(remote.getJSONObject("deleted"));
        rpc(new JSONObject().put("op","deletions").put("entries",local.getJSONObject("deleted")));
        if(store.mergeFavorites(remote.getJSONObject("favorites"),true))changed();
        rpc(new JSONObject().put("op","favorites").put("entries",store.favoriteSnapshot(true)));
        JSONObject ours=local.getJSONObject("items"),theirs=remote.getJSONObject("items");
        List<JSONObject> incomingJobs=transferJobs(theirs,ours),outgoingJobs=transferJobs(ours,theirs);
        sendingTotal=outgoingJobs.size();receivingTotal=incomingJobs.size();sendingDone=0;receivingDone=0;
        int incomingIndex=0,outgoingIndex=0;
        while(incomingIndex<incomingJobs.size() || outgoingIndex<outgoingJobs.size()) {
            checkActive();
            boolean receive=incomingIndex<incomingJobs.size() && (outgoingIndex==outgoingJobs.size()
                || transferOrder().compare(incomingJobs.get(incomingIndex),outgoingJobs.get(outgoingIndex))<=0);
            if(receive) {
                JSONObject incoming=incomingJobs.get(incomingIndex++);String id=incoming.getString("id");
                if(!deleted(id) && KonoGalleryStore.claimSyncTransfer(id,this)) {
                    try{emit("Receiving "+(receivingDone+1)+" / "+receivingTotal,false);download(incoming);commit(incoming);receivingDone++;}
                    finally{KonoGalleryStore.releaseSyncTransfer(id,this);}
                }
            } else {
                JSONObject outgoing=outgoingJobs.get(outgoingIndex++);
                if(!deleted(outgoing.getString("id"))) {
                    emit("Sending "+(sendingDone+1)+" / "+sendingTotal,false);upload(outgoing);sendingDone++;
                }
            }
        }
        if(peerVersion>=2)rpc(new JSONObject().put("op","finish"));
        saveCache();
        boolean synced=sendingDone==sendingTotal && receivingDone==receivingTotal;
        if(synced && peerVersion>=3){syncedLocalGeneration=local.getLong("galleryGeneration");syncedRemoteGeneration=remote.getLong("galleryGeneration");syncedPeerSession=remote.getString("session");}
        clearProgress();
        emit(synced?"Nearby galleries synced":"Nearby sync will retry remaining photos",false);
        waitForChanges(remote.optLong("galleryGeneration"));
    }
    private void waitForChanges(long generation) throws Exception {
        if(peerVersion>=3 && !wakeQueued.get()) {
            clientWaiting=true;
            try{if(rpc(new JSONObject().put("op","wait").put("generation",generation)).optBoolean("changed"))requestSync();}
            finally{clientWaiting=false;}
        }
    }
    private List<JSONObject> transferJobs(JSONObject source,JSONObject destination) throws Exception {
        List<JSONObject> jobs=new ArrayList<>();
        for(Iterator<String> ids=source.keys();ids.hasNext();) {String id=ids.next();JSONObject item=source.getJSONObject(id);if(recentPhoto(item.optLong("capturedAt",item.optLong("createdAt")),System.currentTimeMillis()) && !deleted(id) && newer(item,destination.optJSONObject(id)))jobs.add(item);}
        jobs.sort(transferOrder());
        return jobs;
    }
    private static Comparator<JSONObject> transferOrder(){return Comparator.comparingLong((JSONObject item)->item.optLong("capturedAt",item.optLong("orderAt",item.optLong("createdAt")))).thenComparing(item->item.optString("id"));}
    static boolean recentPhoto(long capturedAt,long now){return capturedAt>0 && capturedAt>=now-TimeUnit.DAYS.toMillis(7);}
    private synchronized JSONObject manifest() throws Exception {
        if(preparedManifest==null)preparedManifest=preparation.submit(this::snapshot);
        if(!preparedManifest.isDone())return new JSONObject().put("preparing",true).put("transportVersion",4);
        Future<JSONObject> ready=preparedManifest;preparedManifest=null;
        JSONObject result=ready.get().put("transportVersion",4);emit("Gallery ready for nearby sync",false);return result;
    }
    private JSONObject snapshot() throws Exception {
        preparing=true;
        try {
        loadCache();
        long generation=galleryGeneration.get();
        JSONObject items=new JSONObject();Set<String> currentFiles=new HashSet<>();
        for(int offset=0;;) {
            JSObject page=store.list(offset,120);JSONArray values=page.getJSONArray("items");
            for(int n=0;n<values.length();n++) {
                checkActive();
                JSONObject item=values.getJSONObject(n);
                for(String field:FILES)if(!item.optString(field,"").isEmpty())currentFiles.add(item.getString(field));
                if(recentPhoto(item.optLong("capturedAt",item.optLong("createdAt")),System.currentTimeMillis()) && !item.optBoolean("processing") && "photo".equals(item.optString("mediaType")) && !deleted(item.getString("id")))
                    items.put(item.getString("id"),describe(item));
                if(cacheDirty && n%10==0)emit("Preparing gallery "+(offset+n+1)+" / "+page.optInt("total"),false);
            }
            saveCache();
            if(!page.optBoolean("hasMore"))break;offset=page.getInt("nextOffset");
        }
        if(digestCache.keySet().retainAll(currentFiles))cacheDirty=true;
        saveCache();
        return new JSONObject().put("items",items).put("deleted",deletions()).put("favorites",store.favoriteSnapshot(true)).put("galleryGeneration",generation).put("session",sessionId);
        }finally{preparing=false;listener.accept(status().put("changed",false));}
    }
    private JSONObject record(String id) throws Exception {
        validId(id);JSONObject item=new JSONObject(new String(Files.readAllBytes(new File(context.getFilesDir(),"NativeGallery/"+id+".json").toPath()),StandardCharsets.UTF_8));
        if(item.optBoolean("processing") || deleted(id))throw new IOException("Photo unavailable");
        if(!recentPhoto(item.optLong("capturedAt",item.optLong("createdAt")),System.currentTimeMillis()))throw new IOException("Nearby sync is limited to the last seven days");
        return describe(item);
    }
    private JSONObject describe(JSONObject item) throws Exception {
        JSONObject result=new JSONObject(),assets=new JSONObject();
        for(String field:FIELDS)if(item.has(field))result.put(field,item.get(field));
        result.put("orderAt",item.optLong("orderAt",item.optLong("createdAt")));
        result.put("syncUpdatedAt",item.optLong("syncUpdatedAt",item.optLong("createdAt")));
        for(String field:FILES) {
            String path=item.optString(field,"");if(path.isEmpty())continue;
            File file=galleryFile(path);CachedAsset cached=digestCache.get(path);
            JSONObject asset=cached!=null && cached.matches(file)?cached.asset:null;
            if(asset==null){long size=file.length(),modified=file.lastModified();asset=new JSONObject().put("size",size).put("sha",digest(file)).put("png",file.getName().endsWith(".png"));if(size!=file.length() || modified!=file.lastModified())throw new IOException("Photo changed; retry");digestCache.put(path,new CachedAsset(size,modified,asset));cacheDirty=true;}
            assets.put(field,asset);result.put(field,path);
        }
        Map<String,String> hashes=new HashMap<>();for(String field:FILES)if(assets.has(field))hashes.put(field,assets.getJSONObject(field).getString("sha"));
        result.put("syncContentHash",contentRevision(result.getString("id"),result.optLong("createdAt"),result.getLong("orderAt"),result.getLong("syncUpdatedAt"),hashes)).put("syncHashVersion",2);
        result.put("assets",assets);return result;
    }
    static String contentRevision(String id,long createdAt,long orderAt,long updatedAt,Map<String,String> hashes) throws Exception {
        // Download names and default metadata do not constitute another edit.
        StringBuilder value=new StringBuilder(id).append('|').append(createdAt).append('|').append(orderAt).append('|').append(updatedAt);
        for(String field:FILES)value.append('|').append(field).append(':').append(hashes.getOrDefault(field,""));
        return hex(MessageDigest.getInstance("SHA-256").digest(value.toString().getBytes(StandardCharsets.UTF_8)));
    }
    private void download(JSONObject item) throws Exception {
        JSONObject assets=item.getJSONObject("assets");
        for(String field:FILES)if(assets.has(field)) {
            JSONObject asset=assets.getJSONObject(field);JSONObject request=assetRequest(item,field);
            File output=partial(request);long size=asset.getLong("size");validateSize(size);
            File finished=assetTarget(item.getString("id"),field,asset);
            if(finished.isFile() && finished.length()==size && digest(finished).equals(asset.getString("sha")))continue;
            if(output.length()>size)Files.delete(output.toPath());
            while(output.length()<size) {
                checkActive();request.put("op","get").put("offset",output.length()).put("chunkSize",CHUNK);
                byte[] bytes=Base64.decode(rpc(request).getString("data"),Base64.NO_WRAP);
                if(bytes.length==0 || bytes.length>CHUNK || output.length()+bytes.length>size)throw new IOException("Invalid photo chunk");
                try(FileOutputStream stream=new FileOutputStream(output,true)){stream.write(bytes);if(output.length()==size)stream.getFD().sync();}
            }
        }
    }
    private void upload(JSONObject item) throws Exception {
        JSONObject assets=item.getJSONObject("assets");
        for(String field:FILES)if(assets.has(field)) {
            JSONObject request=assetRequest(item,field).put("op","offset");
            File file=galleryFile(item.getString(field));long offset=rpc(request).getLong("offset");
            if(offset<0 || offset>file.length())throw new IOException("Invalid remote offset");
            try(RandomAccessFile input=new RandomAccessFile(file,"r")) {
                input.seek(offset);
                while(offset<file.length()) {
                    checkActive();byte[] bytes=new byte[(int)Math.min(peerVersion>=2?CHUNK:LEGACY_CHUNK,file.length()-offset)];input.readFully(bytes);
                    request.put("op","put").put("offset",offset).put("data",Base64.encodeToString(bytes,Base64.NO_WRAP));
                    long accepted=rpc(request).getLong("offset");
                    if(accepted!=offset+bytes.length)throw new IOException("Transfer acknowledgement mismatch");offset=accepted;
                }
            }
        }
        rpc(new JSONObject().put("op","commit").put("record",item));
    }
    private synchronized boolean commit(JSONObject remote) throws Exception {
        if(!recentPhoto(remote.optLong("capturedAt",remote.optLong("createdAt")),System.currentTimeMillis()))throw new IOException("Nearby sync is limited to the last seven days");
        String id=remote.getString("id");validId(id);if(deleted(id))return false;
        JSONObject previous=null;try{previous=record(id);}catch(FileNotFoundException ignored){}catch(java.nio.file.NoSuchFileException ignored){}
        if(!newer(remote,previous))return false;
        if(remote.optLong("createdAt")<=0 || remote.optLong("orderAt")<=0 || remote.optLong("syncUpdatedAt")<=0)throw new IOException("Invalid photo dates");
        if(!remote.optString("syncContentHash").matches("[0-9a-f]{64}"))throw new IOException("Invalid photo revision");
        JSObject item=new JSObject();for(String field:FIELDS)if(remote.has(field))item.put(field,remote.get(field));
        JSONObject assets=remote.getJSONObject("assets");
        for(String field:FILES) {
            if(!assets.has(field)){if(!field.equals("transparentFileUrl"))throw new IOException("Missing photo asset");continue;}
            JSONObject asset=assets.getJSONObject(field);long size=asset.getLong("size");validateSize(size);
            File staged=partial(assetRequest(remote,field));
            File target=assetTarget(id,field,asset);
            if(!target.isFile()) {
                if(staged.length()!=size || !digest(staged).equals(asset.getString("sha"))) {
                    Files.deleteIfExists(staged.toPath());throw new IOException("Photo integrity check failed; retry");
                }
                Files.move(staged.toPath(),target.toPath());
            } else {
                if(target.length()!=size || !digest(target).equals(asset.getString("sha")))throw new IOException("Cached photo integrity check failed");
                Files.deleteIfExists(staged.toPath());
            }
            item.put(field,Uri.fromFile(target).toString());
            digestCache.put(item.getString(field),new CachedAsset(target,asset));cacheDirty=true;
        }
        item.put("mediaType","photo").put("source","native-android").put("processing",false).put("fileBacked",true).put("thumbnailBacked",true);
        boolean imported=store.importNearbyRecord(item);
        if(imported){changed();try{store.exportSyncedFileToPhotos(galleryFile(item.getString("fileUrl")),"kono-sync-"+id+"-"+item.getString("syncContentHash")+".jpg",item.optLong("capturedAt",item.getLong("createdAt")),true);}catch(Exception error){emit("Synced; Photos export failed",false);}}
        return imported;
    }
    private JSONObject deletions() throws Exception {
        JSONObject result=new JSONObject();File[] files=new File(context.getFilesDir(),"CloudDeletedPhotos").listFiles();
        if(files!=null)for(File file:files)if(file.getName().endsWith(".json")){JSONObject marker=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));if(marker.optLong("deletedAt")<=0)marker.put("deletedAt",Math.max(1,file.lastModified()));result.put(marker.getString("id"),marker);}
        return result;
    }
    private void mergeDeletions(JSONObject entries) throws Exception {
        boolean modified=false;
        for(Iterator<String> ids=entries.keys();ids.hasNext();) {
            String id=ids.next();validId(id);if(deleted(id))continue;
            JSONObject marker=entries.getJSONObject(id);
            if(!id.equals(marker.getString("id")) || marker.optLong("deletedAt")<=0)throw new IOException("Invalid deletion record");
            for(String dir:new String[]{"CloudDeletedPhotos","CloudDeleteQueue"}) {
                File file=new File(context.getFilesDir(),dir+"/"+id+".json");file.getParentFile().mkdirs();
                android.util.AtomicFile atomic=new android.util.AtomicFile(file);FileOutputStream out=atomic.startWrite();
                try{out.write(marker.toString().getBytes(StandardCharsets.UTF_8));atomic.finishWrite(out);}catch(Exception error){atomic.failWrite(out);throw error;}
            }
            File metadata=new File(context.getFilesDir(),"NativeGallery/"+id+".json");
            if(metadata.isFile()){JSONObject item=new JSONObject(new String(Files.readAllBytes(metadata.toPath()),StandardCharsets.UTF_8));store.delete(item.getString("fileUrl"));}
            Files.deleteIfExists(new File(context.getFilesDir(),"CloudUploadQueue/"+id+".json").toPath());modified=true;
        }
        if(modified)changed();
    }
    private void changed(){galleryChanged();emit("Nearby gallery updated",true);}
    private boolean deleted(String id){return new File(context.getFilesDir(),"CloudDeletedPhotos/"+id+".json").exists();}
    private JSONObject assetRequest(JSONObject item,String field)throws Exception{return new JSONObject().put("id",item.getString("id")).put("capturedAt",item.optLong("capturedAt",item.optLong("createdAt"))).put("field",field).put("sha",item.getJSONObject("assets").getJSONObject(field).getString("sha")).put("size",item.getJSONObject("assets").getJSONObject(field).getLong("size"));}
    private File assetTarget(String id,String field,JSONObject asset)throws Exception{validId(id);fileField(field);if(!asset.optString("sha").matches("[0-9a-f]{64}"))throw new IOException("Invalid asset hash");return new File(context.getFilesDir(),"NativeGallery/"+id+"-nearby-"+asset.getString("sha")+"-"+field+(asset.optBoolean("png")?".png":".jpg"));}
    private File partial(JSONObject request)throws Exception {
        if(!recentPhoto(request.optLong("capturedAt"),System.currentTimeMillis()))throw new IOException("Update both phones; nearby sync is limited to the last seven days");
        String id=request.getString("id"),sha=request.getString("sha"),field=fileField(request.getString("field"));validId(id);
        if(!sha.matches("[0-9a-f]{64}"))throw new IOException("Invalid asset hash");
        File directory=new File(context.getFilesDir(),"NearbyTransfers");directory.mkdirs();return new File(directory,id+"-"+sha+"-"+field+".part");
    }
    private File galleryFile(String url)throws Exception {
        File root=new File(context.getFilesDir(),"NativeGallery").getCanonicalFile();File file=new File(Uri.parse(url).getPath()).getCanonicalFile();
        if(!root.equals(file.getParentFile()) || !file.isFile())throw new IOException("Invalid gallery asset");return file;
    }
    private static String fileField(String field)throws Exception{for(String value:FILES)if(value.equals(field))return field;throw new IOException("Invalid asset field");}
    private static void validId(String id)throws Exception{if(!id.matches("[A-Fa-f0-9-]{36}"))throw new IOException("Invalid photo ID");}
    private static void validateSize(long size)throws Exception{if(size<=0 || size>80L*1024*1024)throw new IOException("Photo exceeds local transfer limit");}
    static boolean newer(JSONObject candidate,JSONObject previous){if(previous==null)return true;return newer(candidate.optLong("syncUpdatedAt",candidate.optLong("createdAt")),candidate.optString("syncContentHash"),previous.optLong("syncUpdatedAt",previous.optLong("createdAt")),previous.optString("syncContentHash"));}
    static boolean newer(long a,String hashA,long b,String hashB){return a>b || a==b && hashA.compareTo(hashB)>0;}
    private JSONObject rpc(JSONObject request)throws Exception {
        checkActive();String host=discoveredHost==null?prefs.getString("address",""):discoveredHost;
        String gateway=wifiGateway();
        Socket socket=clientSocket;
        if(socket==null){socket=connectHost(host,gateway);clientSocket=socket;}
        try {
            activeSocket=socket;
            socket.setSoTimeout(15000);
            request.put("batchTotal",request.optString("op").equals("get")?receivingTotal:sendingTotal)
                .put("batchDone",request.optString("op").equals("get")?receivingDone:sendingDone);
            byte[] key=key();write(socket,key,request);JSONObject result=read(socket,key);
            if(result.has("error"))throw new IOException(result.getString("error"));
            String authenticatedHost=socket.getInetAddress().getHostAddress();
            discoveredHost=authenticatedHost;prefs.edit().putString("address",authenticatedHost).apply();
            if(result.has("transportVersion"))peerVersion=result.getInt("transportVersion");
            return result;
        }catch(Exception error){closeClient();throw error;}
        finally{if(peerVersion<2)closeClient();}
    }
    private Socket connectHost(String host,String gateway)throws Exception {
        IOException failure=new IOException("Looking for host on this Wi-Fi network");
        for(String address:hostCandidates(host,gateway)) {
            checkActive();Socket socket=new Socket();activeSocket=socket;
            try{bindWifi(socket);socket.connect(new InetSocketAddress(address,PORT),3000);return socket;}
            catch(IOException error){failure=error;socket.close();activeSocket=null;}
        }
        throw failure;
    }
    static List<String> hostCandidates(String host,String gateway) {
        List<String> addresses=new ArrayList<>();
        if(!host.isEmpty())addresses.add(host);
        if(!gateway.isEmpty() && !gateway.equals(host))addresses.add(gateway);
        return addresses;
    }
    private void bindWifi(Socket socket) throws IOException {
        android.net.ConnectivityManager manager=(android.net.ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        for(android.net.Network network:manager.getAllNetworks()) {
            android.net.NetworkCapabilities capabilities=manager.getNetworkCapabilities(network);
            if(capabilities!=null && capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)){network.bindSocket(socket);return;}
        }
    }
    private String wifiGateway() {
        android.net.ConnectivityManager manager=(android.net.ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        for(android.net.Network network:manager.getAllNetworks()) {
            android.net.NetworkCapabilities capabilities=manager.getNetworkCapabilities(network);
            android.net.LinkProperties properties=manager.getLinkProperties(network);
            if(capabilities==null || !capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || properties==null)continue;
            for(android.net.RouteInfo route:properties.getRoutes()) {
                InetAddress gateway=route.getGateway();
                if(route.isDefaultRoute() && gateway instanceof Inet4Address && gateway.isSiteLocalAddress())return gateway.getHostAddress();
            }
        }
        return "";
    }
    private void checkActive()throws Exception{if(Thread.currentThread().isInterrupted() || !foreground || closed || !prefs.getBoolean("enabled",false) || busy.getAsBoolean())throw new IOException("Local sync paused");}
    private byte[] key()throws Exception{if(transportKey==null)transportKey=KonoCloudSyncManager.nearbyKey(context,prefs.getString("code",""));return transportKey;}
    private static void write(Socket socket,byte[] key,JSONObject value)throws Exception {
        byte[] bytes=seal(key,value.toString().getBytes(StandardCharsets.UTF_8));
        DataOutputStream out=new DataOutputStream(socket.getOutputStream());out.writeInt(bytes.length);out.write(bytes);out.flush();
    }
    private static JSONObject read(Socket socket,byte[] key)throws Exception {
        DataInputStream in=new DataInputStream(socket.getInputStream());int size=in.readInt();if(size<28 || size>MAX_FRAME)throw new IOException("Invalid local packet");
        byte[] bytes=new byte[size];in.readFully(bytes);
        return new JSONObject(new String(open(key,bytes),StandardCharsets.UTF_8));
    }
    static byte[] seal(byte[] key,byte[] plain)throws Exception {
        if(plain.length+28>MAX_FRAME)throw new IOException("Local manifest too large");
        byte[] nonce=new byte[12];new SecureRandom().nextBytes(nonce);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        byte[] encrypted=cipher.doFinal(plain),packet=new byte[12+encrypted.length];System.arraycopy(nonce,0,packet,0,12);System.arraycopy(encrypted,0,packet,12,encrypted.length);return packet;
    }
    static byte[] open(byte[] key,byte[] packet)throws Exception {
        if(packet.length<28 || packet.length>MAX_FRAME)throw new IOException("Invalid local packet");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,Arrays.copyOf(packet,12)));return cipher.doFinal(packet,12,packet.length-12);
    }
    private String digest(File file)throws Exception{MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){checkActive();digest.update(buffer,0,n);}}return hex(digest.digest());}
    private static String hex(byte[] bytes){StringBuilder out=new StringBuilder();for(byte value:bytes)out.append(String.format(Locale.ROOT,"%02x",value&255));return out.toString();}
    private void closeClient(){try{if(clientSocket!=null)clientSocket.close();}catch(Exception ignored){}clientSocket=null;peerVersion=0;}
    private void clearProgress(){sendingTotal=0;sendingDone=0;receivingTotal=0;receivingDone=0;listener.accept(status().put("changed",false));}
    private void hostProgress(JSONObject request,boolean sending){
        int total=Math.max(0,Math.min(100000,request.optInt("batchTotal"))),done=Math.max(0,Math.min(total,request.optInt("batchDone")));
        String text=sending?"Sending photos":"Receiving photos";
        boolean changed=!phase.equals(text) || (sending?sendingTotal!=total || sendingDone!=done:receivingTotal!=total || receivingDone!=done);
        if(sending){sendingTotal=total;sendingDone=done;}else{receivingTotal=total;receivingDone=done;}
        if(changed)emit(text,false);
    }
    private synchronized void stopConnections(){if(preparedManifest!=null){preparedManifest.cancel(true);preparedManifest=null;}closeClient();try{if(server!=null)server.close();}catch(Exception ignored){}server=null;try{if(activeSocket!=null)activeSocket.close();}catch(Exception ignored){}KonoGalleryStore.releaseSyncTransfers(activeSocket);activeSocket=null;clearProgress();}
    private void loadCache() throws Exception {
        if(cacheLoaded)return;cacheLoaded=true;
        File file=new File(context.getFilesDir(),"NearbyPhotoIndex.json");
        if(!file.isFile() || file.length()>16L*1024*1024)return;
        try {
            JSONObject saved=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            if(saved.optInt("version")!=1)return;
            JSONArray entries=saved.getJSONArray("entries");
            for(int n=0;n<entries.length();n++) {
                JSONObject entry=entries.getJSONObject(n),asset=entry.getJSONObject("asset");
                if(asset.optString("sha").matches("[0-9a-f]{64}") && entry.getLong("size")==asset.getLong("size"))
                    digestCache.put(entry.getString("path"),new CachedAsset(entry.getLong("size"),entry.getLong("modified"),asset));
            }
        }catch(Exception error){digestCache.clear();cacheDirty=true;android.util.Log.w("KonoNearbySync","Rebuilding unreadable photo index");}
    }
    private void saveCache() throws Exception {
        if(!cacheDirty)return;
        JSONArray entries=new JSONArray();
        for(Map.Entry<String,CachedAsset> entry:digestCache.entrySet()) {
            CachedAsset asset=entry.getValue();
            entries.put(new JSONObject().put("path",entry.getKey()).put("size",asset.size).put("modified",asset.modified).put("asset",asset.asset));
        }
        byte[] bytes=new JSONObject().put("version",1).put("entries",entries).toString().getBytes(StandardCharsets.UTF_8);
        android.util.AtomicFile atomic=new android.util.AtomicFile(new File(context.getFilesDir(),"NearbyPhotoIndex.json"));
        FileOutputStream out=atomic.startWrite();
        try{out.write(bytes);atomic.finishWrite(out);cacheDirty=false;}catch(Exception error){atomic.failWrite(out);throw error;}
    }
    private synchronized void observeNetwork() {
        if(networkCallback!=null || !foreground || !prefs.getBoolean("enabled",false))return;
        android.net.ConnectivityManager manager=(android.net.ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
        networkCallback=new android.net.ConnectivityManager.NetworkCallback(){
            public void onAvailable(android.net.Network network){networkChanged();}
            public void onLost(android.net.Network network){networkChanged();}
            public void onLinkPropertiesChanged(android.net.Network network,android.net.LinkProperties properties){networkChanged();}
        };
        try{manager.registerNetworkCallback(new android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build(),networkCallback);}
        catch(Exception error){networkCallback=null;android.util.Log.w("KonoNearbySync","Wi-Fi observation unavailable; using periodic retry");}
    }
    private void networkChanged(){if(!foreground || closed)return;stopDiscovery();closeClient();if(!prefs.getBoolean("host",false))prefs.edit().remove("address").apply();requestSync();}
    private synchronized void stopNetworkObservation(){if(networkCallback==null)return;try{((android.net.ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(networkCallback);}catch(Exception ignored){}networkCallback=null;}
    private String serviceName(){return "KONO-"+prefs.getString("code","");}
    private synchronized void registerService(){
        if(registration!=null)return;
        android.net.nsd.NsdManager manager=(android.net.nsd.NsdManager)context.getSystemService(Context.NSD_SERVICE);
        android.net.nsd.NsdServiceInfo info=new android.net.nsd.NsdServiceInfo();info.setServiceName(serviceName());info.setServiceType("_kono-sync._tcp.");info.setPort(PORT);
        registration=new android.net.nsd.NsdManager.RegistrationListener(){public void onServiceRegistered(android.net.nsd.NsdServiceInfo info){}public void onRegistrationFailed(android.net.nsd.NsdServiceInfo info,int code){registration=null;}public void onServiceUnregistered(android.net.nsd.NsdServiceInfo info){}public void onUnregistrationFailed(android.net.nsd.NsdServiceInfo info,int code){}};
        try{manager.registerService(info,android.net.nsd.NsdManager.PROTOCOL_DNS_SD,registration);}catch(Exception ignored){registration=null;}
    }
    private synchronized void startDiscovery(){
        if(discovery!=null || !foreground)return;
        android.net.nsd.NsdManager manager=(android.net.nsd.NsdManager)context.getSystemService(Context.NSD_SERVICE);
        discovery=new android.net.nsd.NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String type){}public void onDiscoveryStopped(String type){}public void onStartDiscoveryFailed(String type,int code){discovery=null;}public void onStopDiscoveryFailed(String type,int code){}public void onServiceLost(android.net.nsd.NsdServiceInfo info){if(info.getServiceName().equals(serviceName()))discoveredHost=null;}
            public void onServiceFound(android.net.nsd.NsdServiceInfo info){if(!info.getServiceName().equals(serviceName()))return;try{manager.resolveService(info,new android.net.nsd.NsdManager.ResolveListener(){public void onResolveFailed(android.net.nsd.NsdServiceInfo info,int code){}public void onServiceResolved(android.net.nsd.NsdServiceInfo info){if(foreground && info.getHost()!=null && info.getHost().isSiteLocalAddress()){String address=info.getHost().getHostAddress();boolean changed=!address.equals(discoveredHost);discoveredHost=address;prefs.edit().putString("address",discoveredHost).apply();if(changed)requestSync();}}});}catch(Exception ignored){}}
        };
        try{manager.discoverServices("_kono-sync._tcp.",android.net.nsd.NsdManager.PROTOCOL_DNS_SD,discovery);}catch(Exception ignored){discovery=null;}
    }
    private synchronized void stopDiscovery(){
        android.net.nsd.NsdManager manager=(android.net.nsd.NsdManager)context.getSystemService(Context.NSD_SERVICE);
        try{if(discovery!=null)manager.stopServiceDiscovery(discovery);}catch(Exception ignored){}discovery=null;discoveredHost=null;
        try{if(registration!=null)manager.unregisterService(registration);}catch(Exception ignored){}registration=null;
    }
}
