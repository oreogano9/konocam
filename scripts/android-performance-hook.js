// Appended to app.js in Android debug builds only, to access module-scoped state.
window.__konoPerformance = {
  openQuickSettings:()=>quickCameraSettings.open(),
  videoState:()=>({mode:state.videoMode,active:state.videoNativeRecordingActive,paused:state.videoPaused,
    busy:state.videoCaptureInProgress,error:state.videoError,durationMs:state.videoDurationMs,
    commandPending:state.videoCommandPending,exitDisabled:document.querySelector('.camera-video-controls button')?.disabled,
    indicatorCount:document.querySelectorAll('.camera-video-controls').length,
    item:state.galleryItems?.find(item=>isGalleryVideoItem(item))??null}),
  isReady: () => state.nativeCameraReady,
  isShooting: () => state.nativeCameraReady && !state.cameraGalleryDeferred
    && !state.cameraGalleryTransitioning && !document.body.classList.contains("gallery-camera-returning"),
  isGallery: () => !document.body.classList.contains("camera-mode-active") || state.cameraGalleryDeferred,
  openGallery: () => openGalleryFromCamera({ reason: "performance-test" }),
  openCamera: () => openCameraFromGallery({ reason: "performance-test" }),
  startFrames() {
    this.frameProbe = { running: true, previous: 0, gaps: [] };
    const probe = this.frameProbe;
    const frame = (now) => {
      if (!probe.running) return;
      if (probe.previous) probe.gaps.push(now - probe.previous);
      probe.previous = now;
      requestAnimationFrame(frame);
    };
    requestAnimationFrame(frame);
  },
  stopFrames() {
    const probe = this.frameProbe;
    probe.running = false;
    return { count: probe.gaps.length, maxGapMs: Math.max(0, ...probe.gaps),
      over34ms: probe.gaps.filter((gap) => gap > 34).length,
      over50ms: probe.gaps.filter((gap) => gap > 50).length };
  },
  async prepare(name) {
    const filter = state.filters.find((filter) => filter.name.includes(name));
    if (!filter) throw new Error(`Missing test preset: ${name}`);
    await selectFilter(filter.filename, { skipStatus: true });
    const lut = await ensureLutBytes(filter.filename);
    const max = isComplexNomoLayoutCamera(filter)
      ? Math.min(getCameraSaveMaxSide(), HEAVY_CAMERA_SAVE_MAX_SIDE)
      : getCameraSaveMaxSide();
    const size = getFilterOutputSize(filter.filename, MOBILE_CAPTURE_WIDTH, MOBILE_CAPTURE_HEIGHT, max);
    return {
      lutBase64: getCaptureLutBase64(filter.filename, lut),
      width: size.width,
      height: size.height,
      filter: makeNativeStackFilterPayload(filter, false),
      effects: cloneEffectsState(state.effects),
      overlaySelections: cloneOverlaySelections(state.overlaySelections),
      intensity: filter.groupFilename === "BNW" ? 1 : Number(intensitySlider.value) / 100,
    };
  },
};
