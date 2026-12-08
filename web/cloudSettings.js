export function createCloudSettings({
  state, elements, getNativeBridge, getNativePlatform, setStatus,
  isGallerySurfaceVisible, loadCombinedGalleryItems, refreshGalleryItems = loadCombinedGalleryItems, renderGalleryWhenTransitionSafe,
}) {
  const {
    cloudSyncEnabledToggle, cloudSyncCameraToggle, cloudSyncBucketInput,
    cloudSyncRegionInput, cloudSyncPrefixInput, cloudSyncAccessKeyInput,
    cloudSyncSecretKeyInput, cloudSyncSessionTokenInput, cloudSyncSaveButton,
    cloudSyncStatus, galleryCloudSyncProgress,
  } = elements;
  let nativeCloudSyncPollTimer = 0;
  let nativeCloudSyncPollInFlight = false;
  let cloudGalleryRevisionSeen = -1;
  let cloudUpdatePromptVersion = 0;

  async function setupNativeCloudSyncSettings() {
    const nativeBridge = getNativeBridge();
    if (getNativePlatform() !== "android" || !nativeBridge?.getCloudSyncStatus) {
      return;
    }
    const inputs = [cloudSyncBucketInput, cloudSyncRegionInput, cloudSyncPrefixInput,
      cloudSyncAccessKeyInput, cloudSyncSessionTokenInput, cloudSyncSecretKeyInput];
    const before = inputs.map(input => input.value);
    const enabledBefore = cloudSyncEnabledToggle.checked;
    const cameraSyncBefore = cloudSyncCameraToggle.checked;
    try {
      const status = await nativeBridge.getCloudSyncStatus();
      if (inputs.some((input, index) => input.value !== before[index])
        || cloudSyncEnabledToggle.checked !== enabledBefore || cloudSyncCameraToggle.checked !== cameraSyncBefore) {
        updateCloudSyncStatus(status);
        return;
      }
      cloudSyncEnabledToggle.checked = Boolean(status?.enabled);
      cloudSyncCameraToggle.checked = status?.allowCameraSync !== false;
      cloudSyncBucketInput.value = status?.bucket ?? "konrad-photo-portfolio-082237395700-eu-west-3-an";
      cloudSyncRegionInput.value = status?.region ?? "eu-west-3";
      cloudSyncPrefixInput.value = status?.prefix ?? "albums/KONO CAM/";
      cloudSyncAccessKeyInput.value = status?.accessKey ?? "";
      cloudSyncSessionTokenInput.value = "";
      cloudSyncSessionTokenInput.placeholder = status?.hasSessionToken ? "Stored securely; leave blank to keep" : "Optional";
      cloudSyncSecretKeyInput.value = "";
      cloudSyncSecretKeyInput.placeholder = status?.hasSecret ? "Stored securely; leave blank to keep" : "Required";
      updateCloudSyncStatus(status);
    } catch (error) {
      console.error(error);
      if (cloudSyncStatus) cloudSyncStatus.textContent = "Cloud sync status is unavailable.";
    }
  }

  async function saveNativeCloudSyncSettings() {
    const nativeBridge = getNativeBridge();
    if (getNativePlatform() !== "android" || !nativeBridge?.configureCloudSync) {
      return;
    }
    cloudSyncSaveButton.disabled = true;
    try {
      const status = await nativeBridge.configureCloudSync({
        enabled: cloudSyncEnabledToggle.checked,
        allowCameraSync: cloudSyncCameraToggle.checked,
        bucket: cloudSyncBucketInput.value.trim(),
        region: cloudSyncRegionInput.value.trim() || "eu-west-3",
        prefix: cloudSyncPrefixInput.value.trim() || "albums/KONO CAM/",
        accessKey: cloudSyncAccessKeyInput.value.trim(),
        secretKey: cloudSyncSecretKeyInput.value,
        sessionToken: cloudSyncSessionTokenInput.value.trim(),
      });
      cloudSyncSecretKeyInput.value = "";
      cloudSyncSecretKeyInput.placeholder = status?.hasSecret ? "Stored securely; leave blank to keep" : "Required";
      updateCloudSyncStatus(status);
      setStatus(status?.configured && status?.enabled ? "Cloud sync enabled." : "Cloud settings saved.");
    } catch (error) {
      console.error(error);
      setStatus(`Cloud settings failed: ${error?.message ?? error}`);
    } finally {
      cloudSyncSaveButton.disabled = false;
    }
  }

  function updateCloudSyncStatus(status) {
    updateGalleryCloudSyncProgress(status);
    if (!cloudSyncStatus) return;
    if (!status?.enabled) {
      cloudSyncStatus.textContent = `Cloud sync is off. ${Number(status?.queued ?? 0)} photo(s) waiting.`;
      return;
    }
    const lastError = status?.lastError ? ` Last error: ${status.lastError}` : "";
    cloudSyncStatus.textContent = `${Number(status?.queued ?? 0)} photo(s) waiting. Upload mode: ${status?.mode ?? "camera"}.${lastError}`;
  }

  function updateGalleryCloudSyncProgress(status) {
    if (!galleryCloudSyncProgress || getNativePlatform() !== "android") return;
    const queued = Math.max(0, Number(status?.queued ?? 0));
    const completed = Math.max(0, Number(status?.uploadCompleted ?? 0));
    const total = Math.max(queued, Number(status?.uploadTotal ?? 0));
    const uploading = Boolean(status?.uploading) && total > 0;
    let message = "Cloud backup up to date";
    let visualState = "idle";
  
    if (!status?.enabled) {
      message = queued > 0 ? `Cloud backup off · ${queued} image${queued === 1 ? "" : "s"} waiting` : "Cloud backup off";
    } else if (!status?.configured) {
      message = `Cloud setup required${queued > 0 ? ` · ${queued} image${queued === 1 ? "" : "s"} waiting` : ""}`;
      visualState = "error";
    } else if (status?.updateProgress) {
      message = status.updateProgress;
      visualState = "uploading";
    } else if (status?.syncPhase) {
      message = status.syncPhase;
      visualState = "uploading";
    } else if (uploading) {
      const current = Math.min(total, completed + 1);
      message = `Uploading ${current}/${total} images`;
      visualState = "uploading";
    } else if (status?.lastError && queued > 0) {
      message = `Upload retry pending · ${queued} image${queued === 1 ? "" : "s"} waiting`;
      visualState = "error";
    } else if (queued > 0) {
      message = status?.mode === "camera" && status?.allowCameraSync === false
        ? `${queued} image${queued === 1 ? "" : "s"} waiting · uploads paused while shooting`
        : `Waiting to upload ${queued} image${queued === 1 ? "" : "s"}`;
    }
  
    galleryCloudSyncProgress.replaceChildren();
    const paths = {
      upload:'M12 20V4m-6 6 6-6 6 6',
      download:'M12 4v16m-6-6 6 6 6-6',
      update:'M4 3h13l3 3v15H4z M8 3v6h8V3 M8 21v-7h8v7',
    };
    const indicator = (kind, value, label) => {
      const span = document.createElement('span');
      span.className = 'gallery-sync-indicator';
      span.setAttribute('aria-label', label);
      span.title = label;
      const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
      for (const [key, value] of Object.entries({viewBox:'0 0 24 24',width:20,height:20,fill:'none',stroke:'currentColor','stroke-width':1.8,'aria-hidden':'true'})) svg.setAttribute(key, value);
      const path = document.createElementNS(svg.namespaceURI, 'path');
      path.setAttribute('d', paths[kind]);
      svg.append(path);
      span.append(svg, document.createTextNode(value));
      galleryCloudSyncProgress.append(span);
    };
    const numericProgress = (value) => String(value ?? '').match(/\d+\s*\/\s*\d+|\d+(?:\.\d+)?%/)?.[0] ?? '';
    let uploadValue='',downloadValue='',uploadLabel=message,downloadLabel=status?.syncPhase || '';
    if (status?.updateProgress || status?.updateReady) indicator('update', numericProgress(status.updateProgress), status.updateProgress || 'Update ready');
    if (status?.enabled && status?.configured) {
      if (status.syncPhase) downloadValue=numericProgress(status.syncPhase);
      if (queued > 0) uploadValue=uploading ? `${Math.min(total, completed + 1)}/${total}` : String(queued);
    }
    const nearby=status?.nearby;
    const sending=Math.max(0,Number(nearby?.sendingTotal || 0)-Number(nearby?.sendingDone || 0));
    const receiving=Math.max(0,Number(nearby?.receivingTotal || 0)-Number(nearby?.receivingDone || 0));
    if(nearby?.enabled && sending>0){uploadValue=String(sending+(status?.enabled && status?.configured?queued:0));uploadLabel=`Sending ${sending} nearby photo(s). ${message}`;visualState='uploading';}
    if(nearby?.enabled && receiving>0){downloadValue=String(receiving);downloadLabel=`Receiving ${receiving} nearby photo(s). ${downloadLabel}`;visualState='uploading';}
    if(downloadLabel && (status?.enabled && status?.configured && status.syncPhase || nearby?.enabled && receiving>0))indicator('download',downloadValue,downloadLabel);
    if(uploadValue)indicator('upload',uploadValue,uploadLabel);
    galleryCloudSyncProgress.hidden = !galleryCloudSyncProgress.childElementCount;
    galleryCloudSyncProgress.dataset.state = visualState;
  }

  async function pollNativeCloudSyncProgress() {
    if (nativeCloudSyncPollInFlight || document.hidden || (!isGallerySurfaceVisible() && !state.cameraActive)) return;
    const nativeBridge = getNativeBridge();
    if (getNativePlatform() !== "android" || !nativeBridge?.getCloudSyncStatus) return;
    nativeCloudSyncPollInFlight = true;
    try {
      const status = await nativeBridge.getCloudSyncStatus();
      updateCloudSyncStatus(status);
      const revision = Number(status.galleryRevision ?? 0);
      if (isGallerySurfaceVisible() && revision !== cloudGalleryRevisionSeen && !state.selectedGalleryItem && !state.gallerySelectionMode && !state.captureInProgress && !state.cameraCaptureInProgress && !state.cameraGalleryTransitioning) {
        state.galleryItems = await refreshGalleryItems();
        cloudGalleryRevisionSeen = revision;
        renderGalleryWhenTransitionSafe("cloud-shared-refresh");
      }
      const advertisedVersion = Number(status.updateVersionCode ?? 0);
      const updateVersion = advertisedVersion > Number(status.installedVersionCode ?? 0) ? advertisedVersion : 0;
      if (isGallerySurfaceVisible() && status.updateReady && updateVersion > cloudUpdatePromptVersion && !state.captureInProgress && !state.selectedGalleryItem && !state.gallerySelectionMode) {
        cloudUpdatePromptVersion = updateVersion;
        if (window.confirm(`KONO CAM ${status.updateVersion} is downloaded and ready. Install it now?`)) {
          try { await nativeBridge.installLatestCloudUpdate(); }
          catch (error) { window.alert(error?.message ?? "Update installation failed. Reopen the app to retry."); }
        }
      }
    } catch (error) {
      console.error(error);
    } finally {
      nativeCloudSyncPollInFlight = false;
    }
  }

  function startNativeCloudSyncProgressPolling() {
    if (getNativePlatform() !== "android" || nativeCloudSyncPollTimer) return;
    pollNativeCloudSyncProgress().catch((error) => console.error(error));
    nativeCloudSyncPollTimer = window.setInterval(() => {
      pollNativeCloudSyncProgress().catch((error) => console.error(error));
    }, 1000);
  }

  function stopNativeCloudSyncProgressPolling() {
    if (!nativeCloudSyncPollTimer) return;
    window.clearInterval(nativeCloudSyncPollTimer);
    nativeCloudSyncPollTimer = 0;
  }

  function setNativeCloudSyncMode(mode) {
    const nativeBridge = getNativeBridge();
    if (getNativePlatform() !== "android" || !nativeBridge?.setCloudSyncMode) return Promise.resolve();
    mode = document.hidden ? "background" : mode;
    if (mode === "gallery" || mode === "camera") startNativeCloudSyncProgressPolling();
    else stopNativeCloudSyncProgressPolling();
    return nativeBridge.setCloudSyncMode({ mode })
      .then(updateCloudSyncStatus)
      .catch((error) => console.error(error));
  }

  return {
    setupNativeCloudSyncSettings, saveNativeCloudSyncSettings,
    updateCloudSyncStatus, updateGalleryCloudSyncProgress, pollNativeCloudSyncProgress,
    startNativeCloudSyncProgressPolling, stopNativeCloudSyncProgressPolling, setNativeCloudSyncMode,
  };
}
