import './bundledSettings.js';
import {setupGithubUpdates} from './githubUpdates.js';
import {FUNSAVER_RECIPE, FUNSAVER_FLASH_RECIPE} from './kodakFunsaver.js';
import {KONO_ORIGINAL_PROFILES, KONO_ORIGINAL_RECIPES} from './konoOriginals.js';
// Custom (non-NOMO) recipes that build their LUT locally and use their own grain defaults.
const LOCAL_RECIPE_NAMES = new Set(["ektar100", "lithprint", "funsaver800", "kodakFunsaverV1", "kodakFunsaverFlashV1", "nightbus", "portra400", "um400"]);
import { startSettingsSync } from "./settingsSync.js";
import {
  GALLERY_DISPLAY_LIMIT_VALUES,
  RANDOM_CAMERA_FILENAME,
  THEME_VALUES,
  SHUTTER_LONG_PRESS_ACTION_VALUES,
  GIF_DURATION_VALUES,
  FOCUS_DISTANCE_VALUES,
  readStoredCameraPermission,
  writeStoredCameraPermission,
  readStoredSelectedCamera,
  writeStoredSelectedCamera,
  readStoredFavoriteCameras,
  readStoredGalleryTwoColumn,
  writeStoredGalleryTwoColumn,
  readStoredGalleryDisplayLimit,
  writeStoredGalleryDisplayLimit,
  readStoredTheme,
  writeStoredTheme,
  normalizeAccentColor,
  readStoredAccentColor,
  writeStoredAccentColor,
  readStoredHalfSizeSave,
  writeStoredHalfSizeSave,
  readStoredHighestQuality,
  writeStoredHighestQuality,
  readStoredFullResolution,
  writeStoredFullResolution,
  readStoredFocusSoftness,
  readStoredVideoGrain, writeStoredVideoGrain,
  readStoredVideoStabilization, writeStoredVideoStabilization,
  writeStoredFocusSoftness,
  readStoredMinimalMode,
  writeStoredMinimalMode,
  readStoredLevelGuide,
  writeStoredLevelGuide,
  readStoredFocalLabel,
  readStoredMonochromePreview,
  readStoredGalleryRotation,
  readStoredVisualLevel,
  readStoredVisualLevelClick,
  readStoredHighlightPriority,
  readStoredExposurePriority, writeStoredExposurePriority, readStoredStillAspect, writeStoredStillAspect, readStoredSilent, writeStoredSilent,
  readStoredZoom70, writeStoredZoom70,
  readStoredDefocusEachShot, writeStoredDefocusEachShot,
  readStoredDarkGrain, writeStoredDarkGrain,
  readStoredHighQualityZoom, writeStoredHighQualityZoom,
  readStoredZoomHaptics,
  readStoredSingleUseLab,
  writeStoredSingleUseLab,
  writeStoredFocalLabel,
  readStoredShutterLongPressAction,
  writeStoredShutterLongPressAction,
  readStoredGifDuration,
  writeStoredGifDuration,
  readStoredGifBoomerang,
  writeStoredGifBoomerang,
  readStoredFocusDistance,
  writeStoredFocusDistance,
  readStoredLevelZone,
} from "./preferences.js";
import {
  vertexShaderSource, lookupFragmentShaderSource, effectsFragmentShaderSource,
  blitFragmentShaderSource, createProgram, initializeGeometry,
} from "./webRenderer.js";
import { clampByte } from "./colorMath.js";
import { RAINBOW_CONFIG, applyRainbowSoftLight, selectRainbowColorIndex } from "./rainbowColor.js";
import { createCloudSettings } from "./cloudSettings.js";
import { installGalleryRotationAnchor } from "./galleryRotationAnchor.js";
let galleryRotationAnchor;
import { adaptiveShellEnabled, startAdaptiveShell, compactApertureSize } from "./adaptiveShell.js";
import { organizeSettings } from "./settingsPage.js";
import { compareGalleryItems, galleryItemOffset } from "./galleryOrder.js";
import { setupNearbySync } from "./nearbySync.js";
import { buildFrameSetCatalog, withOverlayChoice, photoRegion } from "./overlayCatalog.js";
import { createFrameChoice } from "./frameChoice.js";
import { createOverlayBrowser } from "./overlayBrowser.js";
import {galleryFrameRecipe} from './galleryFrameRecipe.js';
import {createSdCardBrowser} from './sdCardBrowser.js';
import {createSdCardWatcher} from './sdCardWatcher.js';
import { createCameraBrowser, sortCameraBrowserCameras } from "./cameraBrowser.js";
import { createCameraSamples, readCameraRating, setCameraRating, hashSample, blobDataUrl, cameraSampleSize } from "./cameraSamples.js";
import { createCameraNavigation, cameraRelativeDelta } from "./cameraNavigation.js";
import {createQuickCameraSettings,CAMERA_ZOOM_MODES,EXPOSURE_PRIORITIES,exposureDetent,exposureScalePosition,STILL_ASPECTS,fitStillViewfinder,captureQualityForZoom} from './quickCameraSettings.js';
import {videoGestureAction,videoCameraSupported,createVideoIndicator} from './videoMode.js';
import {createStylePreviewBrowser} from './stylePreviewBrowser.js';
import {createGalleryHoldMenu} from './galleryHoldMenu.js';
import {createGalleryZoom} from './galleryZoom.js';
import {createGalleryPlaceholders} from './galleryPlaceholders.js';
import {commitFilmShot,readFilmRoll} from './filmCounter.js';
import {createDoubleExposure, exposureCamera, DOUBLE_EXPOSURE_AVAILABLE, DOUBLE_EXPOSURE_CAMERA} from './doubleExposure.js';
// Never hold camera startup indefinitely for a native settings exchange.
await Promise.race([startSettingsSync(), new Promise(resolve => window.setTimeout(resolve, 2000))]);
import { EFFECT_CATALOG, EFFECT_DEFAULTS, EFFECT_GROUPS, VISIBLE_EFFECTS } from "./effectCatalog.js";


let overlayBrowser;
let galleryFrameBrowser;
let galleryFrameSelection='stock';
let sdCardBrowser;
let selectedOverlayId;
let frameSetCatalogSource;
let frameSetCatalog;
let cameraBrowser;
let cameraSamples;
let cameraNavigation;
let quickCameraSettings;
let videoIndicator;
let stylePreviewBrowser;
let styleBrowserOrientationActive = false;
let galleryHoldMenu;
let cameraPageAngle = 0;
let doubleExposure;
let cameraSamplePicker = null;
let cameraSamplePickerReturning = false;
let pickerRenderToken = 0;
const pickerPreviewUrls = new Map();
const galleryPreviewStylesButton=document.querySelector('#galleryPreviewStylesButton');

function getFrameSets() {
  if (frameSetCatalogSource !== state.filters) {
    frameSetCatalogSource = state.filters;
    frameSetCatalog = buildFrameSetCatalog(state.filters);
  }
  return frameSetCatalog;
}
try { selectedOverlayId = localStorage.getItem('kono-photo-overlay') ?? 'stock'; }
catch { selectedOverlayId = 'stock'; }

function selectedStackFilter(filter, overlayId = selectedOverlayId) {
  if (!filter || overlayId === 'stock') return filter;
  const choice = overlayId === 'none' ? null
    : getFrameSets().find(entry => entry.variantIds.includes(overlayId) && entry.universalReady);
  return withOverlayChoice(filter, choice);
}

// Framed cameras: picking one asks "with frame / no frame". With the frame on, the live view and photo are
// locked to the frame's photo opening; leaving for an unframed camera gives back the overlay and the aspect.
let frameChoice;
const FRAME_RESTORE_KEY = 'kono-frame-choice-restore';
const frameAspectCache = new Map(), frameAspectPending = new Map();
const isFrameArtName = name => /^frame(?:[-_.]|$)/i.test(String(name));
// Fixed 1:1 styles: INS 70's square film and FISHEYE's circular lens (live view and photo stay square).
function isSquareStyle(filename) {
  return filename === "camera-46" || filename === "camera-5";
}
function isFramedCamera(filename) {
  const assets = state.filterMap.get(filename)?.overlayAssets ?? {};
  return Boolean(assets.frame?.length || assets.blend?.some(path => isFrameArtName(path.split('/').pop())));
}
function framedCameraAspect(filename) {
  if (frameAspectCache.has(filename)) return Promise.resolve(frameAspectCache.get(filename));
  if (frameAspectPending.has(filename)) return frameAspectPending.get(filename);
  const camera = state.filterMap.get(filename);
  const done = ratio => { frameAspectCache.set(filename, ratio); frameAspectPending.delete(filename); return ratio; };
  const region = (camera?.filters ?? []).map(effect => String(effect.type).toLowerCase() === 'frame'
    ? photoRegion(effect.params?.region) : null).find(Boolean);
  if (region) return Promise.resolve(done(Math.max(region.photoWidth, region.photoHeight) / Math.min(region.photoWidth, region.photoHeight)));
  // Full-picture frame art (no opening region): the art's own shape is the photo's shape.
  const path = camera?.overlayAssets?.frame?.[0] ?? camera?.overlayAssets?.blend?.find(item => isFrameArtName(item.split('/').pop()));
  if (!path) return Promise.resolve(done(null));
  const pending = new Promise(resolve => {
    const image = new Image();
    image.onload = () => resolve(done(image.naturalWidth && image.naturalHeight
      ? Math.max(image.naturalWidth, image.naturalHeight) / Math.min(image.naturalWidth, image.naturalHeight) : null));
    image.onerror = () => resolve(done(null));
    image.src = `${CAMERA_ASSETS_ROOT}/${path}`;
  });
  frameAspectPending.set(filename, pending);
  return pending;
}
function frameAspectLabel(ratio) {
  for (const [label, value] of [['1:1',1],['5:4',1.25],['4:3',4/3],['3:2',1.5],['16:9',16/9]]) {
    if (Math.abs(ratio - value) < 0.015) return label;
  }
  return `${ratio.toFixed(2)}:1`;
}
function frameAspectLock(filename = lookSelect.value) {
  if (selectedOverlayId !== 'stock' || !isFramedCamera(filename)) return null;
  if (!frameAspectCache.has(filename)) {
    framedCameraAspect(filename).then(() => scheduleNativePreviewRectUpdate()).catch(() => {});
    return null;
  }
  const ratio = frameAspectCache.get(filename);
  return ratio ? [frameAspectLabel(ratio), ratio] : null;
}
function setOverlaySelection(id) {
  if (selectedOverlayId === id) return;
  selectedOverlayId = id;
  state.cameraOverlayCache.clear();
  localStorage.setItem('kono-photo-overlay', id);
}
function restoreOverlayAfterFramedCamera(filename) {
  if (isFramedCamera(filename)) return;
  const saved = localStorage.getItem(FRAME_RESTORE_KEY);
  if (saved === null) return;
  localStorage.removeItem(FRAME_RESTORE_KEY);
  setOverlaySelection(saved);
}
async function askFrameChoice(filename) {
  const camera = state.filterMap.get(filename);
  if (!camera || !isFramedCamera(filename) || state.cameraCaptureInProgress) return;
  frameChoice ??= createFrameChoice({onVisibility: () => syncScreenBrightness()});
  const answer = await frameChoice.ask({name: camera.name, framedNow: selectedOverlayId !== 'none'});
  if (!answer || lookSelect.value !== filename || state.cameraCaptureInProgress) return;
  const wanted = answer === 'frame' ? 'stock' : 'none';
  if (wanted !== selectedOverlayId && localStorage.getItem(FRAME_RESTORE_KEY) === null) {
    localStorage.setItem(FRAME_RESTORE_KEY, selectedOverlayId);
  }
  setOverlaySelection(wanted);
  if (wanted === 'stock') await framedCameraAspect(filename).catch(() => null);
  await ensureCameraOverlayImages(filename).catch(error => console.error(error));
  setStatus(wanted === 'stock' ? `${camera.name}: frame on, view locked to ${frameAspectLock(filename)?.[0] ?? 'the frame'}.` : `${camera.name}: no frame.`);
  scheduleNativePreviewRectUpdate();
  overlayBrowser?.refresh?.();
}

function openPhotoOverlayBrowser() {
  quickCameraSettings?.close();
  if (!overlayBrowser) overlayBrowser = createOverlayBrowser({
    catalog: getFrameSets(), assetsRoot: CAMERA_ASSETS_ROOT,
    getSelection: () => selectedOverlayId,
    onVisibility:() => syncScreenBrightness(),
    async onSelect(id) {
      if (state.cameraCaptureInProgress || !window.konoSettingsSyncCanApply()) return false;
      const previous = selectedOverlayId;
      selectedOverlayId = id;
      state.cameraOverlayCache.clear();
      try {
        await ensureCameraOverlayImages(lookSelect.value);
        localStorage.setItem('kono-photo-overlay', id);
      } catch (error) { selectedOverlayId = previous;state.cameraOverlayCache.clear();throw error; }
      return true;
    },
  });
  const display=window.innerWidth>window.innerHeight ? (screen.orientation?.angle||90) : (screen.orientation?.angle||0);
  overlayBrowser.setOrientation?.((cameraPageAngle-display+360)%360);
  overlayBrowser.open();syncScreenBrightness();
}

function openGalleryFrames() {
  const item=state.selectedGalleryItem;
  if(!item || item.processing || isGalleryVideoItem(item) || isGalleryGifItem(item))return;
  const recipe=state.galleryPresetDraft?.editRecipe||item.editRecipe;
  galleryFrameSelection=recipe?.nativeStack?.filter?.universalOverlay||'stock';
  if(!galleryFrameBrowser)galleryFrameBrowser=createOverlayBrowser({
    catalog:getFrameSets(),assetsRoot:CAMERA_ASSETS_ROOT,
    getSelection:()=>galleryFrameSelection,
    async onSelect(id) {
      const target=state.selectedGalleryItem;
      if(!target || state.galleryPresetProcessing || state.gallerySaveInProgress)return false;
      const current=state.galleryPresetDraft?.editRecipe||target.editRecipe;
      const filename=current?.filterFilename||target.filterFilename;
      if(!state.filterMap.has(filename))throw new Error('The original camera recipe is unavailable.');
      const applied=await applyGalleryPresetToSelectedItem(filename,{frameId:id});
      if(applied && state.selectedGalleryItem===target){galleryFrameSelection=id;galleryFrameBrowser.close();}
      return applied;
    },
  });
  const display=screen.orientation?.angle||0;
  galleryFrameBrowser.setOrientation((cameraPageAngle-display+360)%360);
  galleryFrameBrowser.open();
}

const canvas = document.querySelector("#processedCanvas");
const workspace = document.querySelector(".image-workspace");
const emptyState = document.querySelector("#emptyState");
const appStartupSplash = document.querySelector("#appStartupSplash");
const cameraShell = document.querySelector("#cameraShell");
const cameraPreview = document.querySelector("#cameraPreview");
const cameraPreviewSlot = document.querySelector("#cameraPreviewSlot");
const cameraPreviewGalleryButton = document.querySelector("#cameraPreviewGalleryButton");
const cameraFocalLabel = document.querySelector("#cameraFocalLabel");
const cameraFlash = document.querySelector("#cameraFlash");
const cameraFlashTint = document.querySelector("#cameraFlashTint");
const selfieScreenFlash = document.querySelector("#selfieScreenFlash");
const cameraFlashToggleButton = document.querySelector("#cameraFlashToggleButton");
const cameraFacingToggleButton = document.querySelector("#cameraFacingToggleButton");
const expandedFlashButton = document.querySelector("#expandedFlashButton");
const expandedFacingButton = document.querySelector("#expandedFacingButton");
const expandedFocusButton = document.querySelector("#expandedFocusButton");
const expandedZoomLabel = document.querySelector("#expandedZoomLabel");
const viewfinderAspectButton = document.querySelector("#viewfinderAspectButton");
const viewfinderSilentButton = document.querySelector("#viewfinderSilentButton");
const viewfinderBurstButton = document.querySelector("#viewfinderBurstButton");
const viewfinderVideoButton = document.querySelector("#viewfinderVideoButton");
const viewfinderQualityButton = document.querySelector("#viewfinderQualityButton");
const PHOTO_FORMAT_KEY = "kono-photo-format";
const PHOTO_FORMATS = ["jpeg", "raw", "both"];
const PHOTO_FORMAT_LABELS = { jpeg: "JPG", raw: "RAW", both: "J+R" };
const PHOTO_FORMAT_NAMES = { jpeg: "JPEG", raw: "RAW", both: "JPEG + RAW" };
const viewfinderDoubleExposureButton = document.querySelector("#viewfinderDoubleExposureButton");
const viewfinderExposureScale = document.querySelector("#viewfinderExposureScale");
const cameraCropToggleButton = document.querySelector("#cameraCropToggleButton");
const cameraPresetLabel = document.querySelector("#cameraPresetLabel");
const cameraLookSelect = document.querySelector("#cameraLookSelect");
const fileInput = document.querySelector("#fileInput");
const lookSelect = document.querySelector("#lookSelect");
const intensitySlider = document.querySelector("#intensitySlider");
const intensityValue = document.querySelector("#intensityValue");
const effectsRoot = document.querySelector("#effectsRoot");
const copySettingsButton = document.querySelector("#copySettingsButton");
const cloudSyncEnabledToggle = document.querySelector("#cloudSyncEnabledToggle");
const cloudSyncCameraToggle = document.querySelector("#cloudSyncCameraToggle");
const cloudSyncBucketInput = document.querySelector("#cloudSyncBucketInput");
const cloudSyncRegionInput = document.querySelector("#cloudSyncRegionInput");
const cloudSyncPrefixInput = document.querySelector("#cloudSyncPrefixInput");
const cloudSyncAccessKeyInput = document.querySelector("#cloudSyncAccessKeyInput");
const cloudSyncSecretKeyInput = document.querySelector("#cloudSyncSecretKeyInput");
const cloudSyncSessionTokenInput = document.querySelector("#cloudSyncSessionTokenInput");
const cloudSyncSaveButton = document.querySelector("#cloudSyncSaveButton");
const cloudSyncStatus = document.querySelector("#cloudSyncStatus");
const galleryCloudSyncProgress = document.querySelector("#galleryCloudSyncProgress");
const mobileGallery = document.querySelector("#mobileGallery");
const galleryGrid = document.querySelector("#galleryGrid");
const galleryEmpty = document.querySelector("#galleryEmpty");
const galleryCount = document.querySelector("#galleryCount");
const galleryCameraButton = document.querySelector("#galleryCameraButton");
const gallerySettingsButton = document.querySelector("#gallerySettingsButton");
const galleryViewer = document.querySelector("#galleryViewer");
const galleryViewerImage = document.querySelector("#galleryViewerImage");
const galleryLightroomProgress = document.querySelector("#galleryLightroomProgress");
const galleryZoom = galleryViewerImage
  ? createGalleryZoom(galleryViewerImage, galleryViewerImage.parentElement, {enabled: () => !galleryViewerImage.classList.contains("is-processing")})
  : null;
const galleryViewerVideo = document.querySelector("#galleryViewerVideo");
const galleryViewerCamera = document.querySelector("#galleryViewerCamera");
const galleryPresetSelect = document.querySelector("#galleryPresetSelect");
const galleryGifBoomerangControl = document.querySelector("#galleryGifBoomerangControl");
const galleryGifBoomerangToggle = document.querySelector("#galleryGifBoomerangToggle");
const gallerySaveButton = document.querySelector("#gallerySaveButton");
const galleryCloseButton = document.querySelector("#galleryCloseButton");
const galleryDeleteButton = document.querySelector("#galleryDeleteButton");
const gallerySelectionBar = document.querySelector("#gallerySelectionBar");
const gallerySelectionCount = document.querySelector("#gallerySelectionCount");
const gallerySelectionCancelButton = document.querySelector("#gallerySelectionCancelButton");
const gallerySelectionDeleteButton = document.querySelector("#gallerySelectionDeleteButton");
const gallerySelectionQrButton = document.querySelector("#gallerySelectionQrButton");
const qrShareOverlay = document.querySelector("#qrShareOverlay");
const qrShareImage = document.querySelector("#qrShareImage");
const qrShareStatus = document.querySelector("#qrShareStatus");
const qrShareCloseButton = document.querySelector("#qrShareCloseButton");
const galleryTwoColumnToggle = document.querySelector("#galleryTwoColumnToggle");
const galleryDisplayLimitSelect = document.querySelector("#galleryDisplayLimitSelect");
const galleryDisplayLimitWarning = document.querySelector("#galleryDisplayLimitWarning");
const galleryImportButton = document.querySelector("#galleryImportButton");
const galleryImportInput = document.querySelector("#galleryImportInput");
const galleryImportStatus = document.querySelector("#galleryImportStatus");
const themeSelect = document.querySelector("#themeSelect");
const accentSwatches = document.querySelector("#accentSwatches");
const accentColorInput = document.querySelector("#accentColorInput");
const halfSizeSaveToggle = document.querySelector("#halfSizeSaveToggle");
setupGithubUpdates().catch(console.error);
const highestQualityToggle = document.querySelector("#highestQualityToggle");
const fullResolutionToggle = document.querySelector("#fullResolutionToggle");
const highQualityZoomToggle = document.querySelector("#highQualityZoomToggle");
const focusSoftnessToggle = document.querySelector("#focusSoftnessToggle");
const minimalModeToggle = document.querySelector("#minimalModeToggle");
const levelGuideToggle = document.querySelector("#levelGuideToggle");
const visualLevelToggle = document.querySelector("#visualLevelToggle");
const visualLevelClickToggle = document.querySelector("#visualLevelClickToggle");
const visualLevelClickSetting = document.querySelector("#visualLevelClickSetting");
const visualLevelGuide = document.querySelector("#visualLevelGuide");
let levelGuideConfig = '';
let visualLevelListener;
const shutterLongPressActionSelect = document.querySelector("#shutterLongPressActionSelect");
const gifLongPressSettings = document.querySelector("#gifLongPressSettings");
const gifDurationSelect = document.querySelector("#gifDurationSelect");
const gifBoomerangToggle = document.querySelector("#gifBoomerangToggle");
const focusLongPressSettings = document.querySelector("#focusLongPressSettings");
const focusDistanceSelect = document.querySelector("#focusDistanceSelect");
const focalLabelToggle = document.querySelector("#focalLabelToggle");
const monochromePreviewToggle = document.querySelector("#monochromePreviewToggle");
const galleryRotationToggle = document.querySelector("#galleryRotationToggle");
const zoomHapticsToggle = document.querySelector("#zoomHapticsToggle");
const singleUseLabToggle = document.querySelector("#singleUseLabToggle");
const levelZoneSelect = document.querySelector("#levelZoneSelect");
const refreshDebugButton = document.querySelector("#refreshDebugButton");
const copyDebugButton = document.querySelector("#copyDebugButton");
const debugReport = document.querySelector("#debugReport");
const hardwareShutterDebugCode = document.querySelector("#hardwareShutterDebugCode");
const settingsGalleryButton = document.querySelector("#settingsGalleryButton");
const startCameraButton = document.querySelector("#startCameraButton");
const capturePhotoButton = document.querySelector("#capturePhotoButton");
const cameraCaptureButton = document.querySelector("#cameraCaptureButton");
const stopCameraButton = document.querySelector("#stopCameraButton");
const cameraSettingsButton = document.querySelector("#cameraSettingsButton");
const resetButton = document.querySelector("#resetButton");
const toggleEditsButton = document.querySelector("#toggleEditsButton");
const downloadButton = document.querySelector("#downloadButton");
const statusMessage = document.querySelector("#statusMessage");

let gl = null;
{
  canvas.addEventListener("webglcontextlost", (event) => {
    event.preventDefault();
    state.webglContextLost = true;
    stopLiveCameraRender();
    debugEvent("webgl:lost", {
      canvasWidth: canvas.width,
      canvasHeight: canvas.height,
      cameraActive: state.cameraActive,
      queue: state.cameraSaveQueue.length,
    });
    setStatus("Renderer context was lost. Restart the app if preview stays black.");
  });
  canvas.addEventListener("webglcontextrestored", () => {
    state.webglContextLost = false;
    debugEvent("webgl:restored");
    setStatus("Renderer context restored. Reopen camera if preview is wrong.");
  });
}

const NOMO_AES_KEY = new Uint8Array([
  0xee, 0x49, 0x83, 0xd7, 0x6f, 0x63, 0xd0, 0xc6,
  0x54, 0x79, 0xbc, 0x03, 0x1e, 0xa4, 0x24, 0x44,
]);
const ZERO_IV = new Uint8Array(16);
const LUT_WIDTH = 1024;
const LUT_HEIGHT = 32;
const LUT_PIXEL_BYTES = LUT_WIDTH * LUT_HEIGHT * 3;
const CAMERA_CATALOG_PATH = "./nomo-cameras/cameras.json";
const CAMERA_ASSETS_ROOT = "./nomo-cameras";
const OVERLAYS_ROOT = "./nomo/overlays";
const MOBILE_MEDIA_QUERY = window.matchMedia("(max-width: 900px)");
const GALLERY_DB_NAME = "analoguecam-gallery";
const GALLERY_DB_VERSION = 1;
const GALLERY_STORE_NAME = "shots";
const DEBUG_HISTORY_STORAGE_KEY = "analoguecam-debug-history";
let debugPersistTimer = null;
const CAMERA_PERMISSION_GRANTED = "granted";
const CAMERA_PERMISSION_DENIED = "denied";
const CAMERA_PREVIEW_MAX_SIDE = 480;
const STILL_IMAGE_MAX_SIDE = 2200;
const MOBILE_SAVE_MAX_SIDE = 4032;
// Frame/layout cameras save at full size like every other photo (was 1200 px to save memory; the app now
// runs with the large heap).
const HEAVY_CAMERA_SAVE_MAX_SIDE = 4032;
// Full resolution: the whole sensor (48 MP on the Jelly Star is 8000 px). Native processing never upscales past
// the captured photo, so asking for a little more than any current sensor simply means "as big as it is".
const FULL_RESOLUTION_MAX_SIDE = 8192;
const GALLERY_RENDER_BATCH_SIZE = 30;
// Infinite gallery pages fetched while scrolling: a fling covers several screens, 30 (7 bird's-eye rows) ran out.
const GALLERY_SCROLL_PAGE_SIZE = 30;
const GALLERY_VIRTUAL_MIN_ITEMS = 90;
const GALLERY_VIRTUAL_OVERSCAN_ROWS = 4;
const GALLERY_THUMBNAIL_ASPECT_RATIO = 0.72;
const GALLERY_GRID_ROW_HEIGHT = 6;
const GALLERY_THUMBNAIL_PRELOAD_ROWS = 5;
const GALLERY_THUMBNAIL_PRELOAD_MAX = 48;
const GALLERY_ANDROID_BACKGROUND_PRELOAD_MAX = 12;
// Grid tiles are 640 px thumbnails (old photos get theirs backfilled natively), so 4 at once is cheap.
const GALLERY_ANDROID_THUMBNAIL_LOADS = 4;
const GALLERY_THUMBNAIL_MAX_SIDE = 480;
const GALLERY_THUMBNAIL_QUALITY = 0.76;
// One tall page: the gallery is attached under the camera and both move together, both ways.
// Set to false to go back to the old slide (camera lifts off a stationary gallery, 150 ms).
const SEAMLESS_GALLERY_SLIDE = true;
// Snap instead of slide: the page follows the finger, then switches instantly on release (and on
// return the camera screen shows at once, viewfinder covered until live). Haptics mark each moment.
// Set to false to get the 220 ms seamless slide back.
const GALLERY_SNAP = SEAMLESS_GALLERY_SLIDE && true;
if (GALLERY_SNAP) document.body.classList.add("gallery-snap");
const GALLERY_SNAP_ARM_PX = 60; // same distance cameraNavigation needs to commit to the gallery
const CAMERA_GALLERY_TRANSITION_MS = SEAMLESS_GALLERY_SLIDE ? 220 : 150;
// The return reveal runs right after the camera wakes, while the page is busy: start the shared
// slide clock this far ahead so its first frames are not swallowed by that work.
const SEAMLESS_RETURN_LEAD_MS = 34;
let seamlessReturnAnimations = [];
// Waking the camera stalls drawing for ~100 ms; a slide started inside that stall is seen as a cut.
// Resolve once two frames in a row arrive on time (or after maxMs).
function waitForSmoothFrames(maxMs = 300) {
  return new Promise((resolve) => {
    const began = performance.now();
    let last = began, smooth = 0;
    const frame = () => {
      const now = performance.now();
      smooth = now - last < 24 ? smooth + 1 : 0;
      last = now;
      if (smooth >= 2 || now - began > maxMs) resolve();
      else window.requestAnimationFrame(frame);
    };
    window.requestAnimationFrame(frame);
  });
}
if (SEAMLESS_GALLERY_SLIDE) document.body.classList.add("seamless-gallery");
let seamlessPeekClearTimer = 0;
// Keeps the gallery's top edge glued to the camera's bottom edge while the camera is lifted by `lift` px.
function setSeamlessGalleryLift(lift, transition = "none") {
  if (!SEAMLESS_GALLERY_SLIDE) return;
  window.clearTimeout(seamlessPeekClearTimer);
  mobileGallery.style.transition = transition;
  mobileGallery.style.transform = `translate3d(0, ${Math.max(0, window.innerHeight - lift)}px, 0)`;
}
// While the gallery still covers the screen, park the camera right above it so it is already drawn
// when the slide starts (moving and painting it on the first frame showed a black gap).
function parkWorkspaceAboveGallery() {
  if (!SEAMLESS_GALLERY_SLIDE) return;
  cancelSeamlessAnimations();
  workspace.style.transition = "none";
  workspace.style.transform = `translate3d(0, ${-Math.max(1, window.innerHeight - readGalleryOffsetY())}px, 0)`;
}
function cancelSeamlessAnimations() {
  seamlessReturnAnimations.forEach((animation) => animation.cancel());
  seamlessReturnAnimations = [];
}
// Light tick (and amber gallery header) once letting go would open the gallery; clears if pulled back.
function setGallerySnapArmed(armed) {
  if (!GALLERY_SNAP || armed === Boolean(state.gallerySnapArmed)) return;
  state.gallerySnapArmed = armed;
  document.body.classList.toggle("gallery-snap-armed", armed);
  if (armed) triggerHaptic("light", 8);
}
// Last resort: the warm-return cover never outlives a few seconds, whatever path killed its finisher.
let gallerySnapReturnBackstop = 0;
function armGallerySnapReturnBackstop() {
  clearTimeout(gallerySnapReturnBackstop);
  gallerySnapReturnBackstop = setTimeout(() => {
    if (!document.body.classList.contains("gallery-snap-return")) return;
    debugEvent("camera-return:backstop", {ready: Boolean(state.nativeCameraReady)});
    document.body.classList.remove("gallery-snap-return", "wake-still");
  }, 4000);
}
function setCamerasSnapArmed(armed) {
  if (armed === Boolean(state.camerasSnapArmed)) return;
  state.camerasSnapArmed = armed;
  document.body.classList.toggle("cameras-snap-armed", armed);
  if (armed) triggerHaptic("light", 8);
}
function readGalleryOffsetY(element = mobileGallery) {
  const match = /translate3d\([^,]+,\s*(-?[\d.]+)px/.exec(element.style.transform || "");
  return match ? Number(match[1]) : 0;
}
// The camera stays warm this long behind the gallery so a quick look and back skips the ~1 s cold start.
const CAMERA_GALLERY_KEEP_WARM_MS = 20000;
const CAMERA_GALLERY_WARM_CHECK_MS = 500;
// The WebView paints a CSS transition about a frame after the native view would start moving;
// delaying the native slide by that frame keeps the preview inside its window.
const NATIVE_PREVIEW_SLIDE_DELAY_MS = 16;
// Longest wait for a viewfinder still before the camera->gallery slide starts without one.
const PREVIEW_SNAPSHOT_WAIT_MS = 60;
// A still older than this may no longer match the scene.
const PREVIEW_SNAPSHOT_MAX_AGE_MS = 1500;
const GALLERY_CAMERA_RETURN_MAX_WAIT_MS = 900;
const APP_UI_REVEAL_TIMEOUT_MS = 4000;
// Longer than native's own 8 s preview deadline, so a slow start under load isn't abandoned and retried.
const NATIVE_CAMERA_START_TIMEOUT_MS = 9000;
const NATIVE_CAMERA_RETRY_DELAY_MS = 450;
const NATIVE_CAMERA_START_MAX_RETRIES = 2;
const GALLERY_CAMERA_PREWARM_DISTANCE = 72;
let appUiRevealFallbackTimer = 0;
const DEBUG_EVENT_LIMIT = 220;
const MOBILE_CAPTURE_WIDTH = 2688;
const MOBILE_CAPTURE_HEIGHT = 4032;
const MOBILE_CAPTURE_ASPECT_RATIO = MOBILE_CAPTURE_WIDTH / MOBILE_CAPTURE_HEIGHT;
const CAMERA_FLASH_SETTLE_DELAY_MS = 520;
const SELFIE_SCREEN_FLASH_SETTLE_DELAY_MS = 180;
const NATIVE_CAMERA_PREVIEW_MODE = true;
const USE_WEB_FILTERED_CAMERA_PREVIEW = false;
const CAMERA_PREVIEW_MIN_FRAME_INTERVAL_MS = 66;
const CAMERA_PREVIEW_SAVE_MIN_FRAME_INTERVAL_MS = 220;
const MAX_PENDING_SHUTTER_CAPTURES = 9;
const MAX_NATIVE_CAPTURE_QUEUE_ITEMS = 24;
const BURST_COUNTS = [0, 3, 5, 10];
const MAX_CAMERA_SAVE_QUEUE_ITEMS = 6;
const MAX_CAMERA_SAVE_QUEUE_BYTES = 96 * 1024 * 1024;
const CAMERA_SAVE_PROCESS_DELAY_MS = 120;
const CAMERA_SAVE_RETRY_DELAY_MS = 900;
const MAX_CAMERA_SAVE_RETRIES = 3;
const CAMERA_CROP_MODES = CAMERA_ZOOM_MODES;
const CAMERA_EFFECT_DEFAULT_OVERRIDES = {
  "camera-4": {
    nomoGrain: 10,
    dust: 5,
  },
  // Minilux read a little dull; a small default lift (user overrides still win).
  "camera-37": {
    exposure: 0.15,
  },
};
const DEFAULT_NOMO_GRAIN_VALUE = 10;
const LEVEL_ZONE_VALUES = new Set(["precise", "normal", "wide"]);
const THEME_MEDIA_QUERY = window.matchMedia?.("(prefers-color-scheme: dark)");
const ACCENT_SWATCH_VALUES = new Set(["#c28538", "#d56642", "#7f9a76", "#6f92a8", "#b66f8d"]);
const JPEG_EXPORT_QUALITY = 0.98;
const SHUTTER_LONG_PRESS_MS = 520;
const FOCUS_CAPTURE_SETTLE_MS = 100;
const GIF_CAPTURE_FPS = 15;
const GIF_CAPTURE_MAX_SIDE = 960;
const ANDROID_GIF_CAPTURE_MAX_SIDE = 720;
const VIDEO_CAPTURE_FPS = 30;
const VIDEO_CAPTURE_MAX_SIDE = 1920;
const COLOR_MATRIX = new Float32Array([
  0.24, 0.68, 0.08, 0.0,
  0.24, 0.68, 0.08, 0.0,
  0.24, 0.68, 0.08, 0.0,
  0.0, 0.0, 0.0, 1.0,
]);
const RAINBOW_CAMERA_ID = 26;
const NATIVE_FINAL_STACK_OVERLAY_EFFECT_IDS = new Set(["nomoGrain", "dust", "lightLeak", "vignette"]);
const NATIVE_FINAL_STACK_CAMERA_FILTER_TYPES = new Set(["frame", "blend", "water"]);
const CAMERA_OVERLAY_FEEDBACK = {
  enabled: false,
  shutterPress: true,
  cropPress: true,
  flashActiveBrightness: true,
  facingToggleSlide: true,
};
// The original classifier palette is distinct from the configurable output tint.

const NOMO_OVERLAY_PATHS = {
  nomoGrain: "grains_iso_400_jpg_50.jpg",
  vignette: "vignette_020_camera_jpg_70.jpg",
  dust: ["dust01.jpg", "dust02.jpg", "dust03.jpg"],
  lightLeak: [
    "leak_020_g05_jpg_50_left.jpg",
    "leak_035_g69_jpg_50_left.jpg",
    "leak_040_g55_jpg_50_right.jpg",
    "leak_060_g09_jpg_50_bottom.jpg",
  ],
};
const DEBUG_SESSION_ID = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 8)}`;
const state = {
  source: null,
  stillImage: null,
  stillSourceName: "nomo-edit",
  sourceName: "nomo-edit",
  sourceTexture: null,
  lutTexture: null,
  lutRgbBytes: null,
  lookupTarget: null,
  effectsTarget: null,
  grainTexture: null,
  sourceResolution: { width: 1, height: 1 },
  showingOriginal: false,
  filters: [],
  filterMap: new Map(),
  filterEffectDefaults: new Map(),
  selectedFilterFilename: "",
  lutByteCache: new Map(),
  lutBytePromises: new Map(),
  lutBase64Cache: new Map(),
  aesKey: null,
  geometry: null,
  beforeHoldActive: false,
  cameraStream: null,
  cameraActive: false,
  cameraStarting: false,
  cameraStopping: false,
  cameraStopPromise: null,
  cameraStartToken: 0,
  nativeCameraActive: false,
  nativeCameraReady: false,
  nativeCameraPreviewSize: { width: MOBILE_CAPTURE_WIDTH, height: MOBILE_CAPTURE_HEIGHT },
  nativePhotoMaxSide: MOBILE_SAVE_MAX_SIDE,
  nativePreviewRectLastGood: null,
  cameraAnimationFrame: 0,
  lastLiveRenderAt: 0,
  cameraAutostartAttempted: false,
  cameraStartupRetryCount: 0,
  cameraStartupRetryTimer: 0,
  cameraForceOpenUntilStarted: isMobileView(),
  cameraCaptureInProgress: false,
  gifCaptureInProgress: false,
  videoCaptureInProgress: false,
  videoMode: false,
  quickVideo: false,
  quickVideoAspect: 0,
  videoPaused: false,
  videoCommandPending: false,
  videoDurationMs: 0,
  videoAudio: true,
  videoError: '',
  videoGrainEnabled: readStoredVideoGrain(),
  videoStabilizationEnabled: readStoredVideoStabilization(),
  videoNativeRecordingActive: false,
  videoCaptureStartPromise: null,
  videoCaptureStopPromise: null,
  videoCaptureStopPending: false,
  cameraPendingCaptureCount: 0,
  cameraBurstSize: 0,
  cameraBurstInProgress: false,
  cameraAcquisitionSequence: 0,
  cameraPendingDrainScheduled: false,
  randomCameraEnabled: false,
  favoriteCameraFilenames: readStoredFavoriteCameras(),
  galleryTwoColumn: readStoredGalleryTwoColumn(),
  galleryDisplayLimit: readStoredGalleryDisplayLimit(),
  theme: readStoredTheme(),
  accentColor: readStoredAccentColor(),
  halfSizeSave: readStoredHalfSizeSave(),
  highestQuality: readStoredHighestQuality(),
  fullResolution: readStoredFullResolution(),
  // JPG (sharpening off), RAW (DNG developed and colour-matched to the camera JPEG on the phone), or both.
  photoFormat: (() => { try { const v = localStorage.getItem(PHOTO_FORMAT_KEY); return PHOTO_FORMATS.includes(v) ? v : "jpeg"; } catch { return "jpeg"; } })(),
  highQualityZoom:readStoredHighQualityZoom(),
  focusSoftnessEnabled: readStoredFocusSoftness(),
  minimalMode: readStoredMinimalMode(),
  levelGuideEnabled: readStoredLevelGuide(),
  visualLevelEnabled: readStoredVisualLevel(),
  visualLevelClickEnabled: readStoredVisualLevelClick(),
  focalLabelEnabled: readStoredFocalLabel(),
  monochromePreviewEnabled: readStoredMonochromePreview(),
  highlightPriorityEnabled: readStoredHighlightPriority(),
  exposurePriority:readStoredExposurePriority(),
  exposureDrag: null,
  stillAspectIndex:readStoredStillAspect(),
  zoom70Enabled:readStoredZoom70(),
  defocusEachShot:readStoredDefocusEachShot(),
  // Snap focus (Ricoh-style): each shot locks focus at 2.5 m, sharp from a couple of metres to infinity.
  snapFocus:(()=>{try{return localStorage.getItem("kono-snap-focus")==="1";}catch{return false;}})(),
  darkGrainEnabled:readStoredDarkGrain(),
  galleryRotationEnabled: readStoredGalleryRotation(),
  viewfinderExpanded: false,
  viewfinderExpandedPreferred: getNativePlatform() === "android", // full viewfinder is the default camera mode
  viewfinderQuietPreferred: false,
  viewfinderQuiet: false,
  galleryOrientationRequested: false,
  cameraOrientationSettling: false,
  cameraOrientationSettleToken: 0,
  hardwareReturnGesture: false,
  nativeGalleryOrientation: null,
  galleryPhotoOnly: false,
  zoomHapticsEnabled: readStoredZoomHaptics(),
  silent: readStoredSilent(),
  zoomHapticsGeneration: 0,
  singleUseLabEnabled: readStoredSingleUseLab(),
  shutterLongPressAction: readStoredShutterLongPressAction(),
  gifDuration: readStoredGifDuration(),
  gifBoomerang: readStoredGifBoomerang(),
  focusDistance: readStoredFocusDistance(),
  levelZone: readStoredLevelZone(),
  levelGuideActive: false,
  nativeHardwareShutterReady: false,
  cameraPermissionState: readStoredCameraPermission(),
  cameraFlashEnabled: false,
  cameraFlashTtl: false, // flash mode 3: TTL pre-flash metering (native, back camera)
  cameraTorchSupported: false,
  cameraFacingMode: "environment",
  cameraSwitching: false,
  cameraSwitchToken: 0,
  cameraCropModeIndex: 0,
  cameraCropLastToggleAt: 0,
  cameraCropRenderTimer: 0,
  pendingCameraStopOptions: null,
  cameraPreviewCanvas: document.createElement("canvas"),
  cameraPreviewContext: null,
  webglContextLost: false,
  mobileSettingsOpen: false,
  mobileSettingsReturnPage: "gallery",
  galleryDb: null,
  galleryReadyPromise: null,
  galleryLoadPromise: null,
  galleryLoaded: false,
  galleryPreloadScheduled: false,
  galleryPreloadImages: [],
  galleryPreloadGeneration: 0,
  galleryThumbnailObserver: null,
  galleryThumbnailLoadGeneration: 0,
  galleryThumbnailLoadQueue: [],
  galleryThumbnailLoadsActive: 0,
  galleryThumbnailActiveImages: new Set(),
  galleryItems: [],
  galleryObjectUrls: [],
  galleryDirty: false,
  galleryRenderedCount: 0,
  galleryHiddenRenderScheduled: false,
  galleryFrameRenderScheduled: false,
  galleryCaptureEndRenderTimer: 0,
  galleryTransitionEndRenderTimer: 0,
  galleryRenderMoreScheduled: false,
  galleryVirtualStart: 0,
  galleryVirtualEnd: 0,
  galleryVirtualAbsoluteStart: 0,
  galleryVirtualAbsoluteEnd: 0,
  galleryVirtualTopHeight: 0,
  galleryVirtualBottomHeight: 0,
  galleryVirtualItemHeight: 0,
  galleryWindowStartOffset: 0,
  galleryWindowLoadingPrevious: false,
  nativeGalleryOffset: 0,
  nativeGalleryHasMore: false,
  nativeGalleryLoading: false,
  nativeGalleryTotal: 0,
  legacyGalleryLoaded: false,
  nativePhotoSaveListenerReady: false,
  nativePhotoCapturedListenerReady: false,
  nativePhotoExposureListenerReady: false,
  nativePhotoDurableListenerPromise: null,
  developingGalleryItems: new Map(),
  doubleExposureProgress: null,
  nativePhotoDevelopments: new Map(),
  nativePhotoRecoveryListenerReady: false,
  nativeAppResumeListenerReady: false,
  nativeHardwareShutterDebugListenerReady: false,
  nativeHardwareZoomListenerReady: false,
  selectedGalleryItem: null,
  selectedGalleryObjectUrl: "",
  selectedGalleryLoadToken: 0,
  galleryPresetPreviewObjectUrl: "",
  galleryPresetProcessing: false,
  galleryPresetRenderToken: 0,
  galleryPresetRenderChain: Promise.resolve(),
  galleryPresetDraft: null,
  gallerySelectionMode: false,
  gallerySelectedItemKeys: new Set(),
  galleryLongPressTimer: 0,
  galleryLongPressPointerId: null,
  galleryLongPressStartX: 0,
  galleryLongPressStartY: 0,
  galleryLongPressTriggered: false,
  shutterLongPressTimer: 0,
  shutterLongPressPointerId: null,
  shutterLongPressTriggered: false,
  hardwareShutterLongPressTimer: 0,
  hardwareShutterLongPressTriggered: false,
  hardwareShutterPressActive: false,
  hardwareShutterPressSource: "",
  focusCaptureInProgress: false,
  shutterPointerHandled: false,
  cameraSaveQueue: [],
  cameraSaveProcessing: false,
  cameraSaveActiveBytes: 0,
  nomoOverlayImages: null,
  overlayImageCache: new Map(),
  overlayImagePromises: new Map(),
  cameraOverlayCache: new Map(),
  cameraOverlayPromises: new Map(),
  currentCameraOverlayImages: null,
  overlaySelections: {
    grain: 0,
    dust: 0,
    lightLeak: 0,
    vignette: 0,
    stackTransform: 0,
  },
  debug: readStoredDebugHistory(),
  effects: cloneEffectDefaults(),
  effectInputs: new Map(),
  canvasView: {
    zoom: 1,
    panX: 0,
    panY: 0,
    isPanning: false,
    lastX: 0,
    lastY: 0,
  },
  cameraSwipe: {
    active: false,
    pointerId: null,
    startX: 0,
    startY: 0,
    axis: null,
    distance: 0,
    suppressNextListClick: false,
    startedInCameraList: false,
    startedInFavoriteDrawer: false,
    horizontalDirection: null,
  },
  nativePreviewRectFrame: 0,
  nativePreviewRectInFlight: false,
  nativePreviewRectPending: false,
  nativePreviewOffsetFrame: 0,
  nativePreviewOffsetAnimationFrame: 0,
  nativePreviewOffsetInFlight: false,
  nativePreviewOffsetY: 0,
  nativePreviewOffsetSentY: null,
  nativePreviewSlide: null,
  previewSnapshot: null,
  cameraGallerySlideToken: 0,
  cameraGalleryTransitioning: false,
  cameraGalleryDeferred: false,
  cameraGalleryOpenStartedAt: 0,
  cameraGalleryTransitionTimer: 0,
  cameraGalleryTransitionToken: 0,
  cameraGalleryStopTimer: 0,
  galleryCameraReturnTimer: 0,
  galleryCameraReturnToken: 0,
  galleryCameraReturnWaitingLogged: false,
  galleryCameraReturnRevealStarted: false,
  galleryCameraReturnRevealAt: 0,
  cameraListOpen: false,
  favoriteCameraDrawerOpen: false,
  gallerySwipe: {
    active: false,
    pointerId: null,
    startY: 0,
    startScrollTop: 0,
    distance: 0,
    prewarmStarted: false,
    prewarmReason: "",
    prewarmStartedAt: 0,
    prewarmToken: 0,
  },
  restoreCameraOnResume: isMobileView(),
};

const defaults = {
  intensity: 100,
};
const CAMERA_DEFAULT_EFFECT_IDS = new Set(["nomoGrain", "dust", "vignette", "lightLeak", "disposableSoftness"]);
const BNW_CAMERA_NAMES = new Set(["135 GR", "120 SG", "BOOTH", "135 M3", "ROMA", "Pen", "135 A", "620 B"]);

const {
  setupNativeCloudSyncSettings, saveNativeCloudSyncSettings,
  updateCloudSyncStatus, setNativeCloudSyncMode,
} = createCloudSettings({
  state, getNativeBridge, getNativePlatform, setStatus,
  isGallerySurfaceVisible, loadCombinedGalleryItems, refreshGalleryItems: refreshLatestGalleryItems, renderGalleryWhenTransitionSafe,
  elements: {
    cloudSyncEnabledToggle, cloudSyncCameraToggle, cloudSyncBucketInput,
    cloudSyncRegionInput, cloudSyncPrefixInput, cloudSyncAccessKeyInput,
    cloudSyncSecretKeyInput, cloudSyncSessionTokenInput, cloudSyncSaveButton,
    cloudSyncStatus, galleryCloudSyncProgress,
  },
});
main();

function createEmptyDebugHistory() {
  return {
    sessions: 0,
    lastOpenedAt: null,
    events: [],
    liveFrameCount: 0,
    liveFrameTotalMs: 0,
    lastLiveFrameMs: 0,
    maxLiveFrameMs: 0,
    captureCount: 0,
    lastCaptureMs: 0,
    lastCaptureBytes: 0,
    saveCount: 0,
    lastSaveMs: 0,
    maxSaveMs: 0,
    lastQueueDelayMs: 0,
    warmGalleryOpenCount: 0,
    warmGalleryReturnCount: 0,
    coldGalleryReturnCount: 0,
    lastWarmGalleryOpenMs: 0,
    lastWarmGalleryReturnMs: 0,
    lastColdGalleryReturnMs: 0,
    galleryTransitionEndRenderCount: 0,
    lastGalleryTransitionEndRenderWaitMs: 0,
    lastGalleryTransitionEndRenderMs: 0,
    lastGifCapture: null,
    lastVideoCapture: null,
    lastGalleryGifBoomerang: null,
    lastFocusLock: null,
    lastHardwareShutterNative: null,
    lastHardwareShutterResult: null,
  };
}

function readStoredDebugHistory() {
  let stored = null;
  try {
    stored = JSON.parse(window.localStorage.getItem(DEBUG_HISTORY_STORAGE_KEY) ?? "null");
  } catch {
    stored = null;
  }
  const debug = {
    ...createEmptyDebugHistory(),
    ...(stored && typeof stored === "object" ? stored : {}),
  };
  debug.events = Array.isArray(debug.events) ? debug.events.slice(-DEBUG_EVENT_LIMIT) : [];
  debug.sessions = Number(debug.sessions ?? 0) + 1;
  debug.lastOpenedAt = new Date().toISOString();
  debug.events.push({
    t: debug.lastOpenedAt,
    session: DEBUG_SESSION_ID,
    type: "session:start",
    details: {
      previousEvents: Math.max(0, debug.events.length),
      previousSessions: Math.max(0, debug.sessions - 1),
    },
  });
  if (debug.events.length > DEBUG_EVENT_LIMIT) {
    debug.events.splice(0, debug.events.length - DEBUG_EVENT_LIMIT);
  }
  persistDebugHistory(debug);
  return debug;
}

function persistDebugHistory(debug = state?.debug) {
  window.clearTimeout(debugPersistTimer);
  debugPersistTimer = null;
  if (!debug) {
    return;
  }
  try {
    window.localStorage.setItem(DEBUG_HISTORY_STORAGE_KEY, JSON.stringify({
      sessions: debug.sessions,
      lastOpenedAt: debug.lastOpenedAt,
      events: debug.events.slice(-DEBUG_EVENT_LIMIT),
      liveFrameCount: debug.liveFrameCount,
      liveFrameTotalMs: debug.liveFrameTotalMs,
      lastLiveFrameMs: debug.lastLiveFrameMs,
      maxLiveFrameMs: debug.maxLiveFrameMs,
      captureCount: debug.captureCount,
      lastCaptureMs: debug.lastCaptureMs,
      lastCaptureBytes: debug.lastCaptureBytes,
      saveCount: debug.saveCount,
      lastSaveMs: debug.lastSaveMs,
      maxSaveMs: debug.maxSaveMs,
      lastQueueDelayMs: debug.lastQueueDelayMs,
      warmGalleryOpenCount: debug.warmGalleryOpenCount,
      warmGalleryReturnCount: debug.warmGalleryReturnCount,
      coldGalleryReturnCount: debug.coldGalleryReturnCount,
      lastWarmGalleryOpenMs: debug.lastWarmGalleryOpenMs,
      lastWarmGalleryReturnMs: debug.lastWarmGalleryReturnMs,
      lastColdGalleryReturnMs: debug.lastColdGalleryReturnMs,
      galleryTransitionEndRenderCount: debug.galleryTransitionEndRenderCount,
      lastGalleryTransitionEndRenderWaitMs: debug.lastGalleryTransitionEndRenderWaitMs,
      lastGalleryTransitionEndRenderMs: debug.lastGalleryTransitionEndRenderMs,
      lastGifCapture: debug.lastGifCapture ?? null,
      lastVideoCapture: debug.lastVideoCapture ?? null,
      lastGalleryGifBoomerang: debug.lastGalleryGifBoomerang ?? null,
      lastFocusLock: debug.lastFocusLock ?? null,
      lastHardwareShutterNative: debug.lastHardwareShutterNative ?? null,
      lastHardwareShutterResult: debug.lastHardwareShutterResult ?? null,
    }));
  } catch {
    // Debug persistence is best-effort and must never block capture.
  }
}

async function main() {
  armAppUiRevealFallback();
  const androidPlatform = getNativePlatform() === "android";
  document.documentElement.classList.toggle("android-platform", androidPlatform);
  document.body.classList.toggle("android-platform", androidPlatform);
  try {
    // Native Android shooting does not need a second renderer in the WebView.
    if (!androidPlatform) initializeWebRenderer();
    renderEffectControls();
    bindCameraUi();
    await initializeApp();
  } catch (error) {
    console.error(error);
    disableControls("Failed to initialize app.");
  }
}

function initializeWebRenderer() {
  if (state.geometry && !state.webglContextLost) return;
  if (state.webglContextLost) throw new Error("WebGL context is unavailable.");
  gl ??= canvas.getContext("webgl2", { preserveDrawingBuffer: true });
  if (!gl) throw new Error("This browser does not support WebGL2.");
    state.programs = {
      lookup: createProgram(gl, vertexShaderSource, lookupFragmentShaderSource),
      effects: createProgram(gl, vertexShaderSource, effectsFragmentShaderSource),
      blit: createProgram(gl, vertexShaderSource, blitFragmentShaderSource),
    };
    state.uniforms = {
      lookup: {
        image: gl.getUniformLocation(state.programs.lookup, "u_image"),
        lut: gl.getUniformLocation(state.programs.lookup, "u_lut"),
        intensity: gl.getUniformLocation(state.programs.lookup, "u_intensity"),
        gridsize: gl.getUniformLocation(state.programs.lookup, "u_gridsize"),
        texwidth: gl.getUniformLocation(state.programs.lookup, "u_texwidth"),
        isBnW: gl.getUniformLocation(state.programs.lookup, "u_isBnW"),
        colorMatrix: gl.getUniformLocation(state.programs.lookup, "u_colorMatrix"),
      },
      effects: {
        image: gl.getUniformLocation(state.programs.effects, "u_image"),
        texelSize: gl.getUniformLocation(state.programs.effects, "u_texelSize"),
        exposure: gl.getUniformLocation(state.programs.effects, "u_exposure"),
        contrast: gl.getUniformLocation(state.programs.effects, "u_contrast"),
        saturation: gl.getUniformLocation(state.programs.effects, "u_saturation"),
        temperature: gl.getUniformLocation(state.programs.effects, "u_temperature"),
        tint: gl.getUniformLocation(state.programs.effects, "u_tint"),
        fade: gl.getUniformLocation(state.programs.effects, "u_fade"),
        highlight: gl.getUniformLocation(state.programs.effects, "u_highlight"),
        shadow: gl.getUniformLocation(state.programs.effects, "u_shadow"),
        sharpen: gl.getUniformLocation(state.programs.effects, "u_sharpen"),
        vignette: gl.getUniformLocation(state.programs.effects, "u_vignette"),
      },
      blit: {
        image: gl.getUniformLocation(state.programs.blit, "u_image"),
      },
    };
    state.geometry = initializeGeometry(gl, state.programs.lookup);
}

function armAppUiRevealFallback() {
  if (appUiRevealFallbackTimer) {
    return;
  }
  appUiRevealFallbackTimer = window.setTimeout(() => {
    appUiRevealFallbackTimer = 0;
    if (!document.body.classList.contains("app-loading")) {
      return;
    }
    debugEvent("startup:ui-reveal-timeout", {
      cameraActive: state.cameraActive,
      cameraStarting: state.cameraStarting,
      nativeActive: state.nativeCameraActive,
      nativeReady: state.nativeCameraReady,
    });
    state.cameraForceOpenUntilStarted = false;
    updateMobileCameraState();
    revealAppUi();
  }, APP_UI_REVEAL_TIMEOUT_MS);
}

async function initializeApp() {
  startAdaptiveShell(scheduleNativePreviewRectUpdate, getLiveViewAspect);
  galleryRotationAnchor ??= installGalleryRotationAnchor(mobileGallery,galleryGrid);
  if (DOUBLE_EXPOSURE_AVAILABLE) {
    document.body.classList.add("double-exposure-available");
    doubleExposure = createDoubleExposure({bridge:getNativeBridge,camera:()=>lookSelect.value,
      busy:()=>state.cameraCaptureInProgress || state.cameraStopping || state.gifCaptureInProgress
        || state.cameraBurstInProgress || state.cameraPendingCaptureCount > 0 || Boolean(state.quickVideo) || state.videoCaptureInProgress,
      displayAngle:()=>Number(document.documentElement.dataset.galleryDisplayTurn ?? screen.orientation?.angle ?? 0),
      onChange:()=>queueMicrotask(syncDoubleExposureUi)});
  }
  setStatus("Loading NOMO filter metadata...");
  [state.aesKey, state.filters] = await Promise.all([
    crypto.subtle.importKey("raw", NOMO_AES_KEY, "AES-CBC", false, ["decrypt"]),
    loadFilterCatalog(),
  ]);
  populateFilterSelect(state.filters);
  doubleExposure?.refresh();
  state.selectedFilterFilename = "";
  syncIntensityControlState();
  updateEffectControlState();
  queueMobileCameraAutostart();
  updateMobileCameraState();
  setStatus(isMobileView() ? "Opening camera..." : "Open a photo to start.");
  if (!isMobileView()) {
    revealAppUi();
  }
  initializeDeferredAssets();
  initializeCameraBrowser();
}

function cameraBrowserHaptic() { triggerHaptic("light", 12); }

function changeQuickCameraSetting(id) {
  if(state.cameraCaptureInProgress || state.focusCaptureInProgress || state.videoCaptureInProgress)return;
  if(id==='video')return toggleVideoMode();
  if(id==='flash')return toggleCameraFlash();
  if(id==='zoom') {
    state.zoom70Enabled=!state.zoom70Enabled;
    writeStoredZoom70(state.zoom70Enabled);
    clampCameraZoomRange();
  } else if(id==='focus') {
    // Off -> out of focus -> snap -> off.
    if(state.snapFocus){state.snapFocus=false;state.defocusEachShot=false;}
    else if(state.defocusEachShot){state.defocusEachShot=false;state.snapFocus=true;}
    else state.defocusEachShot=true;
    writeStoredDefocusEachShot(state.defocusEachShot);
    try{localStorage.setItem("kono-snap-focus",state.snapFocus?"1":"0");}catch{}
    // Snap and out-of-focus are standing lens locks on the native side, so shots take no focus delay.
    Promise.resolve(getNativeBridge()?.setStandingFocus?.({mode:standingFocusMode()})).catch(console.error);
    syncExpandedQuickSettings();
  } else if(id==='grain') {
    state.darkGrainEnabled=!state.darkGrainEnabled;
    writeStoredDarkGrain(state.darkGrainEnabled);
    cameraSamples?.invalidate();stylePreviewBrowser?.refreshRecipes();
  }
}

function clampCameraZoomRange() {
  if(!state.zoom70Enabled && state.cameraCropModeIndex>2) {
    state.cameraCropModeIndex=2;
    state.zoomHapticsGeneration++;
    if(state.nativeCameraActive)getNativeBridge()?.setCropFactor?.({factor:getCameraCropFactor()}).catch(console.error);
    updateCameraCropButton();scheduleNativePreviewRectUpdate();
  }
}

function restoreStyleBrowserOrientation() {
  styleBrowserOrientationActive=false;
  document.body.classList.remove('style-preview-opening');
  syncGalleryOrientation();
}

function toggleVideoMode() {
  if(state.videoCaptureInProgress || state.videoCommandPending)return;
  if(!state.videoMode && (!state.nativeCameraActive || !videoCameraSupported(state.filterMap.get(lookSelect.value)))) {
    state.videoError='This camera needs a photo layout. Select a single-photo camera for video.';
    window.alert(state.videoError);return;
  }
  state.videoMode=!state.videoMode;state.videoError='';state.videoDurationMs=0;
  quickCameraSettings?.close();updateMobileCameraState();
}

async function handleVideoGesture(hold) {
  const action=videoGestureAction({active:state.videoNativeRecordingActive,paused:state.videoPaused,
    busy:state.videoCommandPending || (state.videoCaptureInProgress && !state.videoNativeRecordingActive)},hold);
  if(!action)return;
  if(action==='start')return startNativeVideoRecording();
  if(action==='stop')return stopNativeVideoRecording('long-press');
  state.videoCommandPending=true;updateMobileCameraState();
  try {await getNativeBridge().pauseVideoRecording({paused:action==='pause'});}
  catch(error){state.videoError=error.message;}
  finally {state.videoCommandPending=false;updateMobileCameraState();}
}

function updateVideoIndicator() {
  videoIndicator?.update({visible:(state.videoMode || state.quickVideo) && state.cameraActive && !state.cameraGalleryDeferred,
    active:state.videoNativeRecordingActive,paused:state.videoPaused,busy:state.videoCommandPending ||
    (state.videoCaptureInProgress && !state.videoNativeRecordingActive),durationMs:state.videoDurationMs,audio:state.videoAudio,error:state.videoError});
}

function initializeCameraBrowser() {
  videoIndicator=createVideoIndicator({exit:toggleVideoMode});
  getNativeBridge()?.addListener?.('nativeVideoState',event=>{
    if(event.state==='recording') {state.videoNativeRecordingActive=true;state.videoPaused=false;}
    if(event.state==='paused')state.videoPaused=true;
    if(event.state==='finalized') {
      state.videoNativeRecordingActive=false;state.videoCaptureInProgress=false;state.videoPaused=false;
      // A recording that ended on its own (error, app paused) also ends quick video.
      if(state.quickVideo && !state.videoCaptureStopPromise){state.quickVideo=false;syncQuickVideoUi();scheduleNativePreviewRectUpdate();}
    }
    state.videoDurationMs=event.durationMs ?? state.videoDurationMs;
    if(event.state==='status'){updateVideoIndicator();return;}
    updateMobileCameraState();
  });
  getNativeBridge()?.addListener?.('nativeVideoDevelopment',receiveVideoDevelopment);
  quickCameraSettings=createQuickCameraSettings({
    read:()=>({flash:state.cameraFlashEnabled,flashTtl:state.cameraFlashEnabled&&state.cameraFlashTtl,zoom70:state.zoom70Enabled,defocus:state.defocusEachShot,grain:state.darkGrainEnabled,video:state.videoMode}),
    onChange:changeQuickCameraSetting,
    onVisibility(visible) {
      document.body.classList.toggle('quick-camera-settings-open',visible);
      cancelViewfinderHold();
      setViewfinderExpanded(visible || state.videoMode || state.viewfinderExpandedPreferred,{remember:false});
      syncNativeLevelGuide();
    },
  });
  for(const id of readStoredFavoriteCameras())if(localStorage.getItem(`kono-camera-rating:${id}`)===null)localStorage.setItem(`kono-camera-rating:${id}`,'1');
  cameraSamples = createCameraSamples({
    storage:localStorage, cameras:() => sortCameraBrowserCameras(state.filters,id=>readCameraRating(localStorage,id)), recipe:cameraSampleRecipe,
    order:()=>cameraBrowser?.isOpen()?cameraBrowser.getOrderedCameraIds():[],
    visible:()=>cameraBrowser?.getVisibleCameraIds()||[],
    carouselOpen:()=>Boolean(cameraBrowser?.isOpen()),
    report:message=>getNativeBridge()?.debugLog?.({tag:'KonoSamples',message}).catch(()=>{}),
    bridge:getNativeBridge, toUrl:getGalleryFileUrl,
    galleryFavorites:async()=> {
      const byId=new Map();
      for(const item of [...await loadGalleryItems(), ...state.galleryItems]) {
        if(item.id!=null)byId.set(String(item.id),item);
      }
      return [...byId.values()].filter(item=>item.favorite && !item.processing && !item.developing &&
        !isGalleryVideoItem(item) && !isGalleryGifItem(item)).map(item=>({
          id:String(item.id),fileUrl:item.fileUrl,blob:item.originalBlob || item.blob,
          width:item.width,height:item.height,stamp:item.favoriteUpdatedAt || item.createdAt,
          capturedAt:Number(item.capturedAt || item.createdAt),
        }));
    },
    safe:() => !state.selectedGalleryItem && !stylePreviewBrowser?.isOpen() && !sdCardBrowser?.isOpen() && Boolean(cameraBrowser?.isOpen() || cameraSamplePicker || isGallerySurfaceVisible()) && !state.captureInProgress && !state.cameraCaptureInProgress && !state.cameraStopping && !state.cameraStarting && !state.cameraSaveProcessing,
    changed:(id,sample) => cameraBrowser?.updateSample(id,sample),
    defaultSource:() => fetch('./assets/camera-sample-default.jpg').then(response => {if(!response.ok)throw new Error('Sample source missing');return response.blob();}),
  });
  stylePreviewBrowser=createStylePreviewBrowser({
    getCameras:()=>state.filters,getRating:id=>readCameraRating(localStorage,id),bridge:getNativeBridge,toUrl:getGalleryFileUrl,
    recipe:cameraSampleRecipe,
    async beforeOpen() {
      // Both style browsers use the portrait-locked camera coordinate system.
      styleBrowserOrientationActive=true;
      document.body.classList.add('style-preview-opening');
      await syncGalleryOrientation();
      await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
      if(getNativePlatform()==='android' && window.innerWidth>window.innerHeight)throw new Error('Style browser orientation did not settle');
      const display=screen.orientation?.angle||0;
      stylePreviewBrowser.setOrientation((cameraPageAngle-display+360)%360);
    },
    cancelOpen:restoreStyleBrowserOrientation,
    async source(item) {
      if(item.fileUrl)return {originalFileUrl:item.originalFileUrl||null,fileUrl:item.fileUrl,sourceKey:item.id||getGalleryItemKey(item)};
      const blob=await getGalleryOriginalBlob(item);
      if(!blob)throw new Error('Photo source unavailable');
      return {dataUrl:await blobDataUrl(blob),sourceKey:getGalleryItemKey(item),originalAvailable:Boolean(item.originalBlob)};
    },
    async onPick(camera,item,sourceInfo) {
      stylePreviewBrowser.close();
      if(item.sdCard){await sdCardBrowser.apply(camera.filename);return;}
      if(state.selectedGalleryItem!==item)return;
      await applyGalleryPresetToSelectedItem(camera.filename,{stockFrames:true,allowDevelopedFallback:!sourceInfo.originalAvailable});
    },
    onVisibility:visible=>{
      document.body.classList.toggle('style-preview-open',visible);
      if(visible)document.body.classList.remove('style-preview-opening');
      else {restoreStyleBrowserOrientation();sdCardBrowser?.resume();}
      cameraSamples.setActive(!visible && Boolean(cameraBrowser.isOpen() || cameraSamplePicker || (isGallerySurfaceVisible()&&!state.selectedGalleryItem)));
      syncScreenBrightness();
    },
    onClose:()=>syncScreenBrightness(),
  });
  stylePreviewBrowser.cleanup().catch(()=>{});
  cameraBrowser = createCameraBrowser({
    getCameras:() => state.filters,
    getRating:id => readCameraRating(localStorage,typeof id==='string'?id:id.filename),
    getSelected:() => lookSelect.value,
    getSample:id => cameraSamples.get(typeof id==='string'?id:id.filename),
    async onSelect(camera) {
      const filename=typeof camera==='string'?camera:camera.filename;
      await selectFilter(filename);
      state.cameraListOpen=false;updateMobileCameraState();
      askFrameChoice(filename).catch(error=>console.error(error));
    },
    onRate(id,rating) {
      setCameraRating(localStorage,typeof id==='string'?id:id.filename,rating);
      state.favoriteCameraFilenames=readStoredFavoriteCameras();
      syncCameraListSelection();
    },
    onPickSample:openCameraSamplePicker,
    canPickSample:()=>!cameraSamples.hasFavoriteCarousel(),
    onVisibility:visible => {
      document.body.classList.toggle('camera-browser-open',visible);
      cameraSamples.setActive(visible || Boolean(cameraSamplePicker) || isGallerySurfaceVisible());
      if(visible)cameraSamples.refreshFavorites();
      state.cameraListOpen=visible;
      syncScreenBrightness();
    },
    onClose:() => {state.cameraListOpen=false;updateMobileCameraState();},
    onHaptic:cameraBrowserHaptic,
  });
  const applyAngle = value => {
    cameraPageAngle=((Number(value)||0)%360+360)%360;
    const display = window.innerWidth>window.innerHeight ? (screen.orientation?.angle||90) : (screen.orientation?.angle||0);
    document.documentElement.dataset.galleryDisplayTurn=String(((display%360)+360)%360);
    doubleExposure?.layout();
    document.body.dataset.viewfinderTurn=String((cameraPageAngle-display+360)%360);
    document.documentElement.style.setProperty('--gallery-icon-angle',`${(cameraPageAngle-display+360)%360}deg`);
    cameraBrowser.setOrientation((cameraPageAngle-display+360)%360);
    stylePreviewBrowser.setOrientation((cameraPageAngle-display+360)%360);
    overlayBrowser?.setOrientation?.((cameraPageAngle-display+360)%360);
    galleryFrameBrowser?.setOrientation?.((cameraPageAngle-display+360)%360);
    quickCameraSettings?.setOrientation((cameraPageAngle-display+360)%360);
    cameraNavigation?.cancel();
  };
  getNativeBridge()?.addListener?.('nativePageOrientation',event => applyAngle(event.angle));
  getNativeBridge()?.addListener?.('nativeManualExposure',event => setManualShutterReadout(event?.exposureNs, event?.iso));
  getNativeBridge()?.getCameraPageOrientation?.().then(result=>applyAngle(result.angle)).catch(()=>{});
  // cameraPageAngle is the physical (sensor) angle. A display rotation (e.g. back from the landscape gallery
  // to the portrait-locked camera) must not overwrite it with the screen angle: that pinned the next gallery
  // open to portrait while the phone was held landscape. Re-read the sensor angle instead.
  const refreshAngle = () => {
    applyAngle(cameraPageAngle);
    getNativeBridge()?.getCameraPageOrientation?.().then(result=>applyAngle(result.angle)).catch(()=>{});
  };
  window.addEventListener('orientationchange',refreshAngle);
  screen.orientation?.addEventListener?.('change',refreshAngle);
  window.addEventListener('resize',() => applyAngle(cameraPageAngle));
  cameraNavigation=createCameraNavigation({target:workspace,
    enabled:() => state.cameraActive && !state.videoCaptureInProgress && !state.videoCommandPending && !state.cameraGalleryDeferred && !state.cameraGalleryTransitioning && !state.mobileSettingsOpen && !cameraBrowser.isOpen() && !overlayBrowser?.isOpen() && !galleryFrameBrowser?.isOpen() && !sdCardBrowser?.isOpen() && !quickCameraSettings?.isOpen() && !document.hidden,
    // Portrait-locked camera artwork is clockwise landscape: its default axes rotate 90 degrees.
    angle: cameraNavigationAngle,
    routeFor: viewfinderSwipeRoute,
    onDrag(route,distance,dx,dy,pointer) {
      if (route==='exposure') { moveExposureDrag(distance, pointer.clientX, pointer.clientY); return; }
      if (route==='gallery') {
        if (!state.previewSnapshot && isPreviewSnapshotFresh()) showPreviewSnapshot();
        // Once per drag (onDrag runs on every move): draw the gallery now, not after the slide.
        if ((!state.galleryRenderedCount || state.galleryDirty) && performance.now() - galleryDragWarmAt > 1000) {
          galleryDragWarmAt = performance.now();
          warmGalleryForOpening("camera-drag");
        }
        if (GALLERY_SNAP) {
          // Pure snap: nothing moves under the finger. A tick and the bottom amber line say
          // "let go now"; release switches in one frame (snapToGallery).
          if (!document.body.classList.contains("gallery-snap-prewarm")) {
            // Draw the gallery now, invisibly (1% opacity) under the camera, so its photos are
            // already painted at the switch instead of filling in over the first frames.
            mobileGallery.style.transition = "none";
            mobileGallery.style.transform = "";
            document.body.classList.add("gallery-snap-prewarm");
            setCameraGalleryPeek(true);
          }
          setGallerySnapArmed(distance >= GALLERY_SNAP_ARM_PX);
          return;
        }
        if (!state.previewSnapshot && !previewSnapshotRequest) {
          requestPreviewSnapshot().then((ready) => {
            // Only take over if the body is still off its rest position (drag or slide in progress).
            if (!ready || !workspace.style.transform || workspace.style.transform === "none" || !showPreviewSnapshot()) return;
            // Arrived after a native slide began: cover it and finish that move underneath.
            const slide = state.nativePreviewSlide;
            if (slide && performance.now() < slide.until) settleNativePreviewUnderSnapshot(slide.y, slide.until - performance.now());
          });
        }
        setCameraGalleryPeek(true);
        // Stay on the gallery's vertical rail: progress along the swipe moves the body straight up,
        // whatever sideways wobble the finger adds (the slide that follows is vertical too).
        const lift=Math.min(Math.max(0,distance),window.innerHeight*.35);
        workspace.style.transition='none';
        workspace.style.transform=`translate3d(0px,${-lift}px,0)`;
        scheduleNativePreviewOffsetUpdate(-lift,0);
        setSeamlessGalleryLift(lift);
        setGallerySnapArmed(distance >= GALLERY_SNAP_ARM_PX);
        return;
      }
      // Same "let go now" feedback as the gallery swipe: a tick and an amber line on the edge it opens from.
      setCamerasSnapArmed(route==='cameras' && distance >= GALLERY_SNAP_ARM_PX);
    },
    onCancel() { finishExposureDrag(false); resetCameraBrowserGesture(); },
    onNavigate(route) {
      if (route==='exposure') { finishExposureDrag(true); return; }
      if(route==='gallery'){
        // Slide on from where the finger left the body. Snapping back first showed the camera again and
        // then flung the gallery (and viewfinder still) across the screen.
        openGalleryFromCamera({reason:'camera-swipe'});
        if(!state.cameraGalleryTransitioning&&!state.cameraGalleryDeferred)resetCameraBrowserGesture();
        return;
      }
      resetCameraBrowserGesture();
      if(route==='cameras'){triggerHaptic("medium", 15);setCameraListOpen(true);}
      else if(route==='frames')openPhotoOverlayBrowser();
      else if(route==='quick-settings')quickCameraSettings.open();
    },
  });
  // Start the viewfinder still at touch-down so it is ready by the time a swipe becomes a slide.
  workspace.addEventListener("pointerdown", () => {
    if (state.cameraActive && state.nativeCameraReady && !state.cameraGalleryDeferred && !state.previewSnapshot && !document.hidden) {
      requestPreviewSnapshot();
    }
  }, { passive: true });
}

function resetCameraBrowserGesture() {
  setCamerasSnapArmed(false);
  // Rotation cancels pointer gestures too, including after ownership passed to Gallery.
  if (state.cameraGalleryTransitioning || state.cameraGalleryDeferred) return;
  setGallerySnapArmed(false);
  if (GALLERY_SNAP) {
    document.body.classList.remove("gallery-snap-prewarm");
    setCameraGalleryPeek(false);
    mobileGallery.style.transition = "";
    mobileGallery.style.transform = "";
    return;
  }
  workspace.style.transition='transform 180ms ease';workspace.style.transform='';
  if (SEAMLESS_GALLERY_SLIDE && document.body.classList.contains("camera-gallery-peek")) {
    setSeamlessGalleryLift(0, "transform 180ms ease");
    seamlessPeekClearTimer = window.setTimeout(() => {
      if (state.cameraGalleryTransitioning || state.cameraGalleryDeferred) return;
      setCameraGalleryPeek(false);hidePreviewSnapshot();
      mobileGallery.style.transition = "";mobileGallery.style.transform = "";
    }, 190);
  } else setCameraGalleryPeek(false);
  animateNativePreviewOffsetTo(0,180);
  scheduleNativePreviewRectUpdate();
}

async function cameraSampleRecipe(camera,sourceSize=null,{includeLut=true,focusSoftnessEnabled=state.focusSoftnessEnabled,focusSoftnessPercent=.03,darkGrainEnabled=state.darkGrainEnabled}={}) {
  if(camera.doubleExposureRecipe){
    const first=await cameraSampleRecipe(state.filterMap.get('camera-4'),sourceSize,{includeLut,focusSoftnessEnabled,focusSoftnessPercent,darkGrainEnabled});
    const second=await cameraSampleRecipe(state.filterMap.get('camera-37'),sourceSize,{includeLut,focusSoftnessEnabled,focusSoftnessPercent,darkGrainEnabled});
    first.payload.filter.singleUseLab=false;second.payload.filter.singleUseLab=false;
    first.payload.doubleExposureRecipe=second.payload;
    first.payload.filter={...first.payload.filter,filename:DOUBLE_EXPOSURE_CAMERA};
    return first;
  }
  const lut=includeLut ? await ensureLutBytes(camera.filename) : null;
  if (includeLut && !lut) throw new Error('Camera LUT unavailable');
  const filter = {
    id:camera.id,name:camera.name,filename:camera.filename,groupFilename:camera.groupFilename,
    filters:structuredClone(camera.filters||[]),overlayAssets:structuredClone(camera.overlayAssets||{}),
    singleUseLab:state.singleUseLabEnabled || camera.recipe==='single-use-lab',
    ...(focusSoftnessEnabled ? {focusSoftness:true,focusSoftnessPercent} : {}),
    ...(darkGrainEnabled || camera.forceDarkGrain ? {darkGrain:true} : {}),
    ...(camera.contactSheet ? {contactSheet:true} : {}),
  };
  const main=structuredClone(filter);
  const frameName=name=>/^frame(?:[-_.]|$)/i.test(String(name));
  main.filters=main.filters.filter(effect=>{
    const type=String(effect.type).toLowerCase(),params=effect.params||{};
    const names=params.ImageNames||String(params.name||'').split('|');
    return type!=='frame' && !(['blend','mixture'].includes(type) && names.some(frameName));
  });
  delete main.overlayAssets.frame;
  if(main.overlayAssets.blend) main.overlayAssets.blend=main.overlayAssets.blend.filter(path=>!frameName(path.split('/').pop()));
  const framed=(filter.overlayAssets.frame?.length || filter.overlayAssets.blend?.some(path=>frameName(path.split('/').pop()))) ? filter : null;
  const digest=await hashSample(camera.filename);
  const seed=parseInt(digest.slice(0,7),16);
  const size=cameraSampleSize(camera.filename,sourceSize?.width||1536,sourceSize?.height||1024);
  // Bumped per camera only when its native frame geometry changes, so other cached samples stay valid.
  // 46: INS 70 opening fit. 42/48/51: INS A, 135 P and 620 B follow source orientation. 49/50: cropped to the photo opening.
  const geometryVersion={'camera-46':2,'camera-42':3,'camera-51':3,'camera-48':3,'camera-49':3,'camera-50':3}[camera.filename];
  return {...(geometryVersion?{frameGeometryVersion:geometryVersion}:{}),payload:{...(includeLut ? {lutBase64:bytesToBase64(lut)} : {}),width:size.width,height:size.height,
    intensity:camera.isBnw?1:Number(defaults.intensity)/100,filter:main,effects:getFilterDefaultEffects(camera.filename),
    overlaySelections:{grain:seed,dust:seed,lightLeak:seed,vignette:seed,stackTransform:seed}},frameFilter:framed};
}

async function openCameraSamplePicker(value) {
  const camera=typeof value==='string'?state.filterMap.get(value):value;
  if (!camera) return;
  cameraSamplePicker=camera;
  cameraBrowser.close();
  document.body.classList.add('camera-sample-picker');
  await openGalleryFromCamera({reason:'camera-sample-picker'});
  cameraSamples.setActive(true);
  renderGalleryWhenTransitionSafe('camera-sample-picker');
}

async function leaveCameraSamplePicker() {
  clearCameraSamplePicker();
  cameraSamplePickerReturning=true;
  await openCameraFromGallery({reason:'camera-sample-picker-return'});
}

function clearCameraSamplePicker() {
  cameraSamplePickerReturning=false;
  pickerRenderToken++;
  cameraSamplePicker=null;
  galleryGrid.querySelectorAll('.camera-sample-picker-back').forEach(tile=>tile.remove());
  for (const card of galleryGrid.querySelectorAll('[data-gallery-key]')) {
    if (!pickerPreviewUrls.has(card.dataset.galleryKey)) continue;
    const item=state.galleryItems.find(value=>getGalleryItemKey(value)===card.dataset.galleryKey);
    const image=card.querySelector('img');
    if(item && image)setGalleryThumbnailImage(item,image,card);
  }
  for (const url of pickerPreviewUrls.values()) URL.revokeObjectURL(url);
  pickerPreviewUrls.clear();
  document.body.classList.remove('camera-sample-picker');
}

async function previewCameraSampleItem(item) {
  const camera=cameraSamplePicker;
  if (!camera) return;
  const token=++pickerRenderToken;
  try {
    const original=await getGalleryOriginalBlob(item);
    const job=await cameraSampleRecipe(camera);
    const result=await getNativeBridge().processPhotoStack({...job.payload,filter:job.frameFilter||job.payload.filter,
      previewFrameGeometry:Boolean(job.frameFilter),maxSide:1024,dataUrl:await blobDataUrl(original)});
    if(token!==pickerRenderToken || camera!==cameraSamplePicker)return;
    const key=getGalleryItemKey(item),url=URL.createObjectURL(await dataUrlToBlob(result.dataUrl));
    const previous=pickerPreviewUrls.get(key);if(previous)URL.revokeObjectURL(previous);
    pickerPreviewUrls.set(key,url);
    for (const card of galleryGrid.querySelectorAll('[data-gallery-key]')) if(card.dataset.galleryKey===key)card.querySelector('img').src=url;
  } catch(error) {console.error('Camera sample preview unavailable',error);}
}

async function assignCameraSampleItem(item) {
  if (!cameraSamplePicker) return;
  try {
    await cameraSamples.assign(cameraSamplePicker,await getGalleryOriginalBlob(item));
    await leaveCameraSamplePicker();
  } catch(error) {console.error(error);setStatus('Unable to choose this sample.');}
}

function revealAppUi() {
  if (appUiRevealFallbackTimer) {
    window.clearTimeout(appUiRevealFallbackTimer);
    appUiRevealFallbackTimer = 0;
  }
  document.body.classList.remove("app-loading");
  appStartupSplash?.setAttribute("aria-hidden", "true");
  getNativeBridge()?.hideStartupSplash?.().catch((error) => console.error(error));
}

function initializeDeferredAssets() {
  state.filterEffectDefaults = loadFilterEffectDefaults(state.filters);
  applyFilterEffectDefaults(lookSelect.value);
  syncEffectInputs();
  updateEffectControlState();
  warmCaptureAssets(lookSelect.value, "app-init");
  if (getNativePlatform() === "android") return;
  ensureCameraOverlayImages(lookSelect.value)
    .then(() => renderImageAfterSettingsChange())
    .catch((error) => console.error(error));
}

async function loadNomoOverlayImages() {
  const [nomoGrain, vignette, dust, lightLeak] = await Promise.all([
    loadOverlayImage(`${OVERLAYS_ROOT}/${NOMO_OVERLAY_PATHS.nomoGrain}`),
    loadOverlayImage(`${OVERLAYS_ROOT}/${NOMO_OVERLAY_PATHS.vignette}`),
    Promise.all(NOMO_OVERLAY_PATHS.dust.map((name) => loadOverlayImage(`${OVERLAYS_ROOT}/${name}`))),
    Promise.all(NOMO_OVERLAY_PATHS.lightLeak.map((name) => loadOverlayImage(`${OVERLAYS_ROOT}/${name}`))),
  ]);

  return { nomoGrain, vignette, dust, lightLeak };
}

async function ensureCameraOverlayImages(filename, options = {}) {
  const activate = options.activate !== false;
  const selectionAtStart = selectedOverlayId;
  const cacheKey = `${filename}:${selectionAtStart}`;
  const filter = selectedStackFilter(state.filterMap.get(filename));
  if (!filter) {
    if (activate) {
      state.currentCameraOverlayImages = null;
    }
    return null;
  }

  if (state.cameraOverlayCache.has(cacheKey)) {
    const cached = state.cameraOverlayCache.get(cacheKey);
    if (activate) {
      state.currentCameraOverlayImages = cached;
    }
    return cached;
  }

  let promise = state.cameraOverlayPromises.get(cacheKey);
  if (!promise) {
    promise = Promise.all(Object.entries(filter.overlayAssets ?? {}).map(async ([kind, paths]) => [
      kind, await Promise.all(paths.map((path) => loadOverlayImage(`${CAMERA_ASSETS_ROOT}/${path}`))),
    ])).then((entries) => {
      const loaded = Object.fromEntries(entries);
      state.cameraOverlayCache.set(cacheKey, loaded);
      return loaded;
    }).finally(() => state.cameraOverlayPromises.delete(cacheKey));
    state.cameraOverlayPromises.set(cacheKey, promise);
  }
  const loaded = await promise;
  if (activate && lookSelect.value === filename && selectedOverlayId === selectionAtStart) {
    state.currentCameraOverlayImages = loaded;
  }
  return loaded;
}

function warmCaptureAssets(filename, reason = "background") {
  if (document.visibilityState !== "visible") {
    return Promise.resolve(false);
  }
  if (!filename || filename === RANDOM_CAMERA_FILENAME || !state.filterMap.has(filename)) {
    return Promise.resolve(false);
  }
  const startedAt = performance.now();
  return Promise.all([
    ensureLutBytes(filename).then((bytes) => getCaptureLutBase64(filename, bytes)),
    getNativePlatform() === "android" ? null : ensureCameraOverlayImages(filename, { activate: false }),
  ]).then(() => {
    debugEvent("capture-assets:warmed", {
      camera: state.filterMap.get(filename)?.name ?? filename,
      reason,
      ms: Math.round(performance.now() - startedAt),
    });
    return true;
  }).catch((error) => {
    console.warn("Capture asset warm-up failed.", error);
    debugEvent("capture-assets:warm-failed", {
      camera: state.filterMap.get(filename)?.name ?? filename,
      reason,
      message: error?.message ?? String(error),
    });
    return false;
  });
}

// KONO overrides of NOMO stages, at the user's request (2026-12-09): no date stamps on any camera,
// no fisheye on INS A, no barrel distortion on 2.35.
const UNWANTED_STAGES = {'*': ['date'], 'camera-42': ['fisheye'], 'camera-45': ['barrel']};
// Stages recovered from NOMO helpers that the bundled recipes don't list (2026-12-09).
const ADDED_STAGES = {'camera-5': [{type: 'NomoFisheye', value: 10}]};
function withoutUnwantedStages(camera) {
  const drop = new Set([...UNWANTED_STAGES['*'], ...(UNWANTED_STAGES[camera.filename] ?? [])]);
  const filters = (camera.filters ?? []).filter(effect => !drop.has(String(effect.type).toLowerCase()));
  return [...(ADDED_STAGES[camera.filename] ?? []), ...filters];
}

async function loadFilterCatalog() {
  const allFilters = (await fetchJson(CAMERA_CATALOG_PATH)).map((camera) => ({
    ...camera,
    group: camera.group ?? "NOMO Cameras",
    groupFilename: isBnwCamera(camera) ? "BNW" : "downloaded-nomo-cameras",
    cameraListGroup: isBnwCamera(camera) ? "BNW" : (camera.group ?? "NOMO Cameras"),
    name: camera.name ?? `Camera ${camera.id}`,
    isBnw: isBnwCamera(camera),
  }));

  // The three FUNSAVER styles were removed from the catalog at the user's request (2026-12-08).
  allFilters.push(...structuredClone(KONO_ORIGINAL_PROFILES));
  for (const camera of allFilters) camera.filters = withoutUnwantedStages(camera);
  // Minilux GR (double-exposure camera) removed from the catalog at the user's request (2026-12-03).

  for (const filter of allFilters) {
    state.filterMap.set(filter.filename, filter);
  }

  return allFilters;
}

function isBnwCamera(camera) {
  return camera.isBnw === true || BNW_CAMERA_NAMES.has(String(camera.name ?? "").trim());
}

function populateFilterSelect(filters) {
  lookSelect.innerHTML = "";
  cameraLookSelect.innerHTML = "";
  const groups = new Map();
  const cameraGroups = new Map();

  const randomCameraOption = document.createElement("option");
  randomCameraOption.value = RANDOM_CAMERA_FILENAME;
  randomCameraOption.textContent = "Random Cam";
  cameraLookSelect.append(randomCameraOption);

  for (const filter of filters) {
    const groupLabel = filter.cameraListGroup ?? filter.group;
    if (!groups.has(groupLabel)) {
      const optgroup = document.createElement("optgroup");
      optgroup.label = groupLabel;
      groups.set(groupLabel, optgroup);
      lookSelect.append(optgroup);

      const cameraOptgroup = document.createElement("optgroup");
      cameraOptgroup.label = groupLabel;
      cameraGroups.set(groupLabel, cameraOptgroup);
      cameraLookSelect.append(cameraOptgroup);
    }

    const option = document.createElement("option");
    option.value = filter.filename;
    option.textContent = filter.name;
    groups.get(groupLabel).append(option);

    const cameraOption = option.cloneNode(true);
    cameraGroups.get(groupLabel).append(cameraOption);
  }

  lookSelect.disabled = filters.length === 0;
  cameraLookSelect.disabled = filters.length === 0;

  const storedCamera = readStoredSelectedCamera();
  const initialFilename = filters.some((filter) => filter.filename === storedCamera)
    ? storedCamera
    : filters[0]?.filename;
  if (initialFilename) {
    lookSelect.value = initialFilename;
    cameraLookSelect.value = initialFilename;
    writeStoredSelectedCamera(initialFilename);
  }
  syncCameraListSelection();
}

function loadFilterEffectDefaults(filters) {
  const defaultsByFilter = new Map();

  for (const filter of filters) {
    const defaultsForFilter = {};
    for (const [effectId, value] of Object.entries(filter.defaults ?? {})) {
      if (!CAMERA_DEFAULT_EFFECT_IDS.has(effectId)) {
        continue;
      }
      if (isEffectIgnoredByApkFilter(filter, effectId)) {
        continue;
      }
      defaultsForFilter[effectId] = normalizeCameraEffectDefault(effectId, value);
    }
    if (Object.keys(defaultsForFilter).length) {
      defaultsByFilter.set(filter.filename, defaultsForFilter);
    }
  }

  for (const [filename, overrides] of Object.entries(CAMERA_EFFECT_DEFAULT_OVERRIDES)) {
    defaultsByFilter.set(filename, {
      ...(defaultsByFilter.get(filename) ?? {}),
      ...overrides,
    });
  }

  return defaultsByFilter;
}

function isEffectIgnoredByApkFilter(filter, effectId) {
  const apkTypesByEffect = {
    nomoGrain: ["grains"],
    dust: ["dust"],
    vignette: ["vignette"],
  };
  const apkTypes = apkTypesByEffect[effectId];
  if (!apkTypes?.length) {
    return false;
  }

  const matchingEffects = (filter.filters ?? []).filter((effect) => apkTypes.includes(String(effect.type ?? "").toLowerCase()));
  return matchingEffects.length > 0 && matchingEffects.every((effect) => isApkEffectIgnored(effect));
}

function isApkEffectIgnored(effect) {
  const ignored = effect?.params?.Ignore ?? effect?.params?.ignore;
  return ignored === true || String(ignored).toLowerCase() === "true";
}

function normalizeCameraEffectDefault(effectId, value) {
  const numeric = Number(value);
  if (!Number.isFinite(numeric)) {
    return 0;
  }

  const effect = getEffectById(effectId);
  if (!effect) {
    return numeric;
  }

  if (isApkDecimalStrengthEffect(effectId)) {
    return Math.min(effect.max, Math.max(effect.min ?? 0, numeric / 10));
  }

  let normalized = numeric;
  if (effect.max <= 1 && Math.abs(numeric) > 1) {
    normalized = numeric / 10;
  }

  return Math.min(effect.max, Math.max(effect.min ?? 0, normalized));
}

function isApkDecimalStrengthEffect(effectId) {
  return ["exposure", "contrast", "saturation", "temperature", "tint"].includes(effectId);
}

function mapApkSpecificToEffectDefault(specific) {
  switch (specific.Type) {
    case "Grains":
      return { id: "nomoGrain", value: readApkSpecificValue(specific) };
    case "Dust":
      return { id: "dust", value: readApkSpecificValue(specific) };
    case "Vignette":
      return { id: "vignette", value: readApkSpecificValue(specific) };
    default:
      return null;
  }
}

function readApkSpecificValue(specific) {
  if (specific.Value !== undefined) {
    return clampEffectScale(parseApkNumber(specific.Value));
  }

  const min = parseApkNumber(specific.ValueMin);
  const max = parseApkNumber(specific.ValueMax);
  if (!Number.isFinite(min) && !Number.isFinite(max)) {
    return 0;
  }

  if (!Number.isFinite(min)) {
    return clampEffectScale(max);
  }

  if (!Number.isFinite(max) || min === max) {
    return clampEffectScale(min);
  }

  return clampEffectScale(Math.round(min + Math.random() * (max - min)));
}

function parseApkNumber(value) {
  if (value === undefined || value === null) {
    return Number.NaN;
  }
  return Number(String(value).replace("+", ""));
}

function clampEffectScale(value) {
  return Math.min(10, Math.max(0, value));
}

function renderEffectControls() {
  effectsRoot.innerHTML = "";
  state.effectInputs.clear();

  for (const group of EFFECT_GROUPS) {
    const effects = VISIBLE_EFFECTS.filter((effect) => effect.group === group.id);
    if (!effects.length) {
      continue;
    }

    const groupEl = document.createElement("section");
    groupEl.className = "effect-group";

    const header = document.createElement("div");
    header.className = "effect-group__header";
    const title = document.createElement("h3");
    title.className = "effect-group__title";
    title.textContent = group.label;
    const meta = document.createElement("span");
    meta.className = "effect-group__meta";
    meta.textContent = `${effects.length} APK-backed controls`;
    header.append(title, meta);
    groupEl.append(header);

    for (const effect of effects) {
      const card = document.createElement("div");
      card.className = "effect-card";

      const row = document.createElement("div");
      row.className = "effect-card__row";

      const label = document.createElement("span");
      label.className = "effect-card__label";
      label.textContent = effect.label;
      row.append(label);

      if (effect.kind === "toggle") {
        const input = document.createElement("input");
        input.type = "checkbox";
        input.className = "toggle-switch";
        input.dataset.effectId = effect.id;
        input.checked = state.effects[effect.id].enabled;
        row.append(input);
        state.effectInputs.set(effect.id, { input });
      } else {
        const value = document.createElement("span");
        value.className = "effect-card__value";
        value.textContent = formatEffectValue(effect, state.effects[effect.id].value);
        row.append(value);

        const input = document.createElement("input");
        input.type = "range";
        input.min = String(effect.min);
        input.max = String(effect.max);
        input.step = String(effect.step);
        input.value = String(state.effects[effect.id].value);
        input.dataset.effectId = effect.id;
        card.append(row, input);
        card.title = effect.apkAnchor;
        groupEl.append(card);
        state.effectInputs.set(effect.id, { input, value });
        continue;
      }

      card.append(row);
      card.title = effect.apkAnchor;
      groupEl.append(card);
    }

    effectsRoot.append(groupEl);
  }

  for (const [effectId, refs] of state.effectInputs.entries()) {
    refs.input.addEventListener("input", () => {
      const effect = getEffectById(effectId);
      if (effect.kind === "toggle") {
        state.effects[effectId].enabled = refs.input.checked;
      } else {
        state.effects[effectId].value = Number(refs.input.value);
        state.effects[effectId].enabled = state.effects[effectId].value !== effect.defaultValue;
        if (refs.value) {
          refs.value.textContent = formatEffectValue(effect, state.effects[effectId].value);
        }
      }

      updateEffectControlState();
      persistCameraEffectOverrides();
      renderImageAfterSettingsChange();
    });
  }
}



function bindCameraUi() {
  syncThemeSetting();
  syncAccentColorSetting();
  syncGalleryLayoutSetting();
  syncGalleryDisplayLimitSetting();
  syncHalfSizeSaveSetting();
  syncMinimalModeSetting();
  syncLevelGuideSetting();
  syncFocalLabelSetting();
  syncMonochromePreviewSetting();
  syncShutterLongPressSettings();
  updateMobileCameraState();
  MOBILE_MEDIA_QUERY.addEventListener("change", handleMobileViewportChange);
  THEME_MEDIA_QUERY?.addEventListener?.("change", () => {
    if (state.theme === "system") {
      applyThemeSetting();
    }
  });
}

function handleMobileViewportChange(event) {
  if (!event.matches && state.cameraActive) {
    if (state.videoCaptureInProgress) {
      stopNativeVideoRecording("viewport-change").finally(() => {
        stopCamera({ force: true, keepCameraMode: true, skipGalleryLoad: true });
      });
      return;
    }
    stopCamera({ force: true, keepCameraMode: true, skipGalleryLoad: true });
  }
  if (event.matches) {
    state.restoreCameraOnResume = true;
    restoreCameraModeFromLifecycle("mobile-viewport");
  }
  updateMobileCameraState();
}

function isMobileView() {
  return MOBILE_MEDIA_QUERY.matches;
}

function syncMonochromePreviewSetting() {
  monochromePreviewToggle.checked = state.monochromePreviewEnabled;
  galleryRotationToggle.checked = state.galleryRotationEnabled;
  document.body.classList.toggle("monochrome-viewfinder", state.monochromePreviewEnabled);
  const bridge = getNativeBridge();
  if (bridge?.setPreviewMonochrome) {
    bridge.setPreviewMonochrome({ enabled: state.monochromePreviewEnabled }).catch(console.error);
  }
  syncExposureMode();
}

function syncExposureMode() {
  state.highlightPriorityEnabled=state.exposurePriority.startsWith('highlight');
  const bridge = getNativeBridge();
  if (bridge?.setHighlightPriorityMetering) {
    const mode = state.exposurePriority;
    bridge.setHighlightPriorityMetering({ enabled: state.highlightPriorityEnabled,mode })
      .then((result) => {
        // 0 when the phone reaches this stop with a manual shutter; then photos need no software darkening.
        if (typeof result?.digitalExposureEv === "number") state.nativeDigitalExposure = { mode, ev: result.digitalExposureEv };
      })
      .catch(console.error);
  }
}

function setExposureMode(mode) {
  state.exposurePriority = mode;
  syncExposureMode();
}

// Swipe axes. Upright reads as landscape turned (cameraPageAngle 0 -> 90): up/down opens the gallery and
// a sideways swipe on the viewfinder is exposure; held sideways, up/down is exposure.
function cameraNavigationAngle() {
  const display = Number(document.documentElement.dataset.galleryDisplayTurn || 0);
  return ((cameraPageAngle || 90) - display + 360) % 360;
}

function viewfinderSwipeRoute(route, gesture, dx, dy) {
  if (state.quickVideo || state.videoCaptureInProgress) return null;
  if (state.cameraBurstInProgress && route !== "gallery") return null;
  if (!document.body.classList.contains("edge-viewfinder") || !["frames","quick-settings"].includes(route)) return route;
  if (!cameraPreviewGalleryButton.contains(gesture.target)
    || state.cameraCaptureInProgress || state.focusCaptureInProgress) return null;
  return Math.abs(cameraRelativeDelta(dx,dy,gesture.angle).y) > 12 ? "exposure" : null;
}

// -4 and below run on a manual shutter: show it under the scale ("1/2000 · ISO 100").
function formatShutter(exposureNs) {
  const seconds = exposureNs / 1e9;
  return seconds >= .5 ? `${seconds.toFixed(1)}s` : `1/${Math.round(1 / seconds)}`;
}
function setManualShutterReadout(exposureNs, iso) {
  if (!viewfinderExposureScale) return;
  if (Number(exposureNs) > 0 && Number(iso) > 0) viewfinderExposureScale.dataset.shutter = `${formatShutter(Number(exposureNs))} · ISO ${Math.round(iso)}`;
  else delete viewfinderExposureScale.dataset.shutter;
}

function moveExposureDrag(dy, fingerX, fingerY) {
  if (state.cameraCaptureInProgress) return;
  if (!state.exposureDrag) {
    const start = EXPOSURE_PRIORITIES.indexOf(state.exposurePriority);
    const rect = cameraPreviewSlot.getBoundingClientRect();
    // The scale lies along the swipe axis, which upright is sideways.
    const angle = cameraNavigationAngle();
    const turned = [90,270].includes(angle);
    state.exposureDrag = { start, current:start, height:turned ? rect.width : rect.height };
    viewfinderClickSuppressed = true;
    cancelViewfinderHold();
    // Placed once, where the finger first touched; it stays put while you slide.
    viewfinderExposureScale.style.setProperty("--gallery-icon-angle", `${angle}deg`);
    const placement = exposureScalePosition(fingerX, fingerY, angle, window.innerWidth, window.innerHeight);
    viewfinderExposureScale.style.setProperty("--exposure-x", `${placement.x}px`);
    viewfinderExposureScale.style.setProperty("--exposure-y", `${placement.y}px`);
    viewfinderExposureScale.hidden = false;
  }
  const drag = state.exposureDrag;
  const next = exposureDetent(drag.start, drag.current, dy, drag.height);
  if (next !== drag.current) {
    drag.current = next;
    setExposureMode(EXPOSURE_PRIORITIES[next]);
    triggerHaptic("light", 12);
  }
  viewfinderExposureScale.dataset.detent = String(next);
}

function finishExposureDrag(commit) {
  const drag = state.exposureDrag;
  if (!drag) return;
  state.exposureDrag = null;
  viewfinderExposureScale.hidden = true;
  if (drag.current === drag.start) return;
  if (commit) writeStoredExposurePriority(state.exposurePriority);
  else setExposureMode(EXPOSURE_PRIORITIES[drag.start]);
}

function syncGalleryOrientation() {
  document.body.classList.toggle("gallery-rotation-enabled", state.galleryRotationEnabled);
  const enabled = state.galleryRotationEnabled && !state.mobileSettingsOpen
    && !styleBrowserOrientationActive
    && !state.cameraOrientationSettling
    && state.galleryOrientationRequested;
  const orientation = state.galleryPhotoOnly ? "locked" : enabled;
  const bridge = getNativeBridge();
  if (!bridge?.setGalleryOrientation || state.nativeGalleryOrientation === orientation) return;
  state.nativeGalleryOrientation = orientation;
  const revision = state.galleryOrientationRevision = (state.galleryOrientationRevision ?? 0) + 1;
  const entryAngle = state.galleryEntryCameraAngle ?? cameraPageAngle;
  // One-shot: a later route into the gallery (settings, failed camera start...) must use the live angle,
  // not one captured hours ago.
  if (enabled) state.galleryEntryCameraAngle = null;
  return bridge.setGalleryOrientation({
    enabled,entryAngle,
    ...(state.galleryPhotoOnly ? {locked:true} : {}),
  }).then((result) => {
    // Superseded or interrupted by a pause before the unlock: forget the cache so the next sync re-sends.
    if (result?.cancelled && state.galleryOrientationRevision === revision) state.nativeGalleryOrientation = null;
    return result;
  }).catch((error) => {
    if (state.galleryOrientationRevision !== revision) return;
    state.nativeGalleryOrientation = null;
    console.error(error);
  });
}

function isGalleryLandscapeLayout() {
  return state.galleryRotationEnabled && window.innerWidth > window.innerHeight && isMobileView();
}

function refreshGalleryCardLayout() {
  galleryRowSpanMetrics = null; // the grid just changed size: measure it fresh, once
  const landscape = isGalleryLandscapeLayout();
  if (state.galleryLayoutLandscape !== landscape) {
    state.galleryLayoutLandscape = landscape;
  }
  for (const card of galleryGrid.querySelectorAll(".mobile-gallery__item")) {
    const aspect = Number(card.style.getPropertyValue("--gallery-item-aspect"));
    card.style.setProperty("--gallery-item-row-span", String(getGalleryItemRowSpan(null, aspect)));
  }
  galleryRotationAnchor?.restore(landscape);
}

function setViewfinderExpanded(enabled, { remember = true, quiet = state.viewfinderQuietPreferred } = {}) {
  if(state.videoMode) {enabled=true;remember=false;}
  if (remember) {
    state.viewfinderExpandedPreferred = Boolean(enabled);
    state.viewfinderQuietPreferred = Boolean(enabled && quiet);
  }
  document.body.classList.toggle("square-viewfinder", !state.videoMode && isSquareStyle(lookSelect.value));
  const expanded = Boolean(enabled && state.cameraActive && !state.cameraGalleryDeferred
    && !state.mobileSettingsOpen);
  const edgeView = expanded && getNativePlatform() === "android" && !state.videoMode && !quickCameraSettings?.isOpen();
  const edgeChanged = document.body.classList.contains("edge-viewfinder") !== edgeView;
  const quietView = Boolean(edgeView && quiet);
  const quietChanged = state.viewfinderQuiet !== quietView;
  state.viewfinderQuiet = quietView;
  document.body.classList.toggle("edge-viewfinder", edgeView);
  document.body.classList.toggle("quiet-viewfinder", quietView);
  if (!edgeView) finishExposureDrag(false);
  if (state.viewfinderExpanded === expanded) {
    if (edgeChanged || quietChanged) {
      scheduleNativePreviewRectUpdate();
      syncNativeLevelGuide();
      syncScreenBrightness();
    }
    return;
  }
  state.viewfinderExpanded = expanded;
  document.body.classList.toggle("viewfinder-expanded", state.viewfinderExpanded);
  cameraPreviewGalleryButton.setAttribute("aria-pressed", String(state.viewfinderExpanded));
  cameraPreviewGalleryButton.setAttribute("aria-label", state.viewfinderExpanded ? "Hold to change viewfinder mode; tap to take photo" : "Hold to expand live viewfinder");
  const revision = state.nativeExpandedPreviewRevision = (state.nativeExpandedPreviewRevision ?? 0) + 1;
  state.nativeExpandedPreviewPending = true;
  Promise.resolve(getNativeBridge()?.setExpandedPreview?.({ enabled: state.viewfinderExpanded }))
    .catch(console.error).finally(() => {
      if (state.nativeExpandedPreviewRevision === revision) state.nativeExpandedPreviewPending = false;
    });
  scheduleNativePreviewRectUpdate();
  syncNativeLevelGuide();
  syncScreenBrightness();
}

const QUIET_VIEWFINDER_SCALE = 1.35;

// The overlay (camera artwork) mode is hidden for now on Android: hold toggles big <-> small only.
const VIEWFINDER_OVERLAY_MODE_HIDDEN = true;
// The camera-body ("overlay") mode is retired on Android. Its artwork still flashed for a moment whenever the
// viewfinder collapsed in a transition (camera stopping for the gallery, a return in progress); CSS keeps it
// hidden instead (the screen stays black for that instant).
document.body.classList.toggle("viewfinder-overlay-hidden", VIEWFINDER_OVERLAY_MODE_HIDDEN && getNativePlatform() === "android");

// Mini (quiet) viewfinder on hold is switched off for now: a hold only brings a mini viewfinder back to big.
const VIEWFINDER_MINI_ON_HOLD = false;

/** Returns false when the hold did nothing (no haptic then). */
function cycleViewfinderMode() {
  if (VIEWFINDER_OVERLAY_MODE_HIDDEN && getNativePlatform() === "android") {
    if (!VIEWFINDER_MINI_ON_HOLD) {
      if (state.viewfinderExpanded && !state.viewfinderQuiet) return false;
      setViewfinderExpanded(true, {quiet: false});
      return true;
    }
    setViewfinderExpanded(true, {quiet: !(state.viewfinderExpanded && state.viewfinderQuiet) && state.viewfinderExpanded});
    return true;
  }
  if (!state.viewfinderExpanded) setViewfinderExpanded(true, {quiet:false});
  else if (!state.viewfinderQuiet && getNativePlatform() === "android") setViewfinderExpanded(true, {quiet:true});
  else setViewfinderExpanded(false);
}

function syncVisualLevelSettings() {
  visualLevelToggle.checked = state.visualLevelEnabled;
  visualLevelClickToggle.checked = state.visualLevelClickEnabled;
  visualLevelClickSetting.hidden = !state.visualLevelEnabled;
}

function returnToCameraFromHardware() {
  quickCameraSettings?.close();
  stylePreviewBrowser?.close();
  clearCameraSamplePicker();
  overlayBrowser?.close();
  cancelHardwareShutterLongPress("programmableKey");
  closeGalleryItem();
  exitGallerySelectionMode();
  setCameraListOpen(false);
  setFavoriteCameraDrawerOpen(false);
  state.mobileSettingsOpen = false;
  openCameraFromGallery({ reason: "hardware-camera-return" });
}

function vibrateZoomLevel(index, generation) {
  const count = Math.max(1, Math.min(4, index + 1));
  const bridge = getNativeBridge();
  for (let pulse = 0; pulse < count; pulse++) {
    window.setTimeout(() => {
      if (state.silent || !state.zoomHapticsEnabled || generation !== state.zoomHapticsGeneration
        || document.hidden || !state.cameraActive || state.cameraCaptureInProgress) return;
      if (bridge?.hapticImpact) {
        bridge.hapticImpact({ style: "zoom", suppressLevelMs: 220 }).catch(() => {});
      } else if (navigator.vibrate) {
        navigator.vibrate(65);
      }
    }, pulse * 170);
  }
}

function announceZoomLevel() {
  if (!state.zoomAnnouncementPending || document.hidden || !state.cameraActive
    || state.cameraGalleryDeferred || (state.nativeCameraActive && !state.nativeCameraReady)) return;
  state.zoomAnnouncementPending = false;
  const now = performance.now();
  if (now - (state.zoomAnnouncementLastAt ?? -1000) < 500) return;
  state.zoomAnnouncementLastAt = now;
  vibrateZoomLevel(state.cameraCropModeIndex, ++state.zoomHapticsGeneration);
}

const galleryBirdseyeButton = document.querySelector("#galleryBirdseyeButton");
function readGalleryBirdseye() { try { return localStorage.getItem("kono-gallery-birdseye") === "1"; } catch { return false; } }
// Bird's-eye view: 4 square crops per row (CSS only; the grid is not virtualised).
// Speed shooting ("hold develop"): shots skip developing until the phone is on USB or this is turned off.
function updateHoldDevelopmentUi() {
  document.body.classList.toggle("hold-development", Boolean(state.holdDevelopment));
  document.body.classList.toggle("speed-engine-buffer", state.speedEngine === "buffer");
  const button = document.querySelector("#holdDevelopmentButton");
  if (!button) return;
  button.setAttribute("aria-pressed", String(Boolean(state.holdDevelopment)));
  button.setAttribute("aria-label", state.holdDevelopment
    ? `Speed mode on (${state.speedEngine === "buffer" ? "Buffer" : "Classic"} engine): ${state.heldShotsWaiting || 0} shots wait to develop on USB. Tap to turn off; hold to switch engine.`
    : `Speed mode off (${state.speedEngine === "buffer" ? "Buffer" : "Classic"} engine). Tap to shoot now and develop later; hold to switch engine.`);
  const badge = button.querySelector(".hold-development__count");
  if (badge) badge.textContent = state.heldShotsWaiting ? String(state.heldShotsWaiting) : "";
  const engineMark = button.querySelector(".hold-development__engine");
  if (engineMark) engineMark.textContent = state.speedEngine === "buffer" ? "B" : "";
}
// Speed engine: "classic" (CameraX: develop later, overlapped JPG) or "buffer" (Camera2 frame ring: the frame from
// the moment of the press). Long-press the Speed button to switch; Buffer falls back to Classic on its own.
function speedBufferActive() {
  return Boolean(state.holdDevelopment && state.speedEngine === "buffer" && !state.speedEngineFallback);
}
function armBufferShutter() {
  if (!speedBufferActive() || !state.cameraActive) return;
  getNativeBridge()?.armBufferShutter?.().catch?.(() => {});
}
async function setSpeedEngine(engine) {
  state.speedEngine = engine === "buffer" ? "buffer" : "classic";
  state.speedEngineFallback = false;
  updateHoldDevelopmentUi();
  await getNativeBridge()?.setSpeedEngine?.({engine: state.speedEngine}).catch(() => null);
  setStatus(state.speedEngine === "buffer"
    ? "Speed engine: Buffer (instant shots from the live frames, uses more battery)."
    : "Speed engine: Classic.");
}
async function setHoldDevelopment(enabled) {
  state.holdDevelopment = Boolean(enabled);
  try { localStorage.setItem("kono-hold-development", state.holdDevelopment ? "1" : "0"); } catch {}
  updateHoldDevelopmentUi();
  const result = await getNativeBridge()?.setHoldDevelopment?.({enabled: state.holdDevelopment}).catch(() => null);
  if (result) state.heldShotsWaiting = Number(result.waiting) || 0;
  updateHoldDevelopmentUi();
  setStatus(state.holdDevelopment ? "Hold develop on: shots develop when plugged into a PC."
    : `Hold develop off${state.heldShotsWaiting ? `: developing ${state.heldShotsWaiting} held shots` : ""}.`);
}
function setGalleryBirdseye(enabled) {
  state.galleryBirdseye = Boolean(enabled);
  try { localStorage.setItem("kono-gallery-birdseye", state.galleryBirdseye ? "1" : "0"); } catch {}
  document.body.classList.toggle("gallery-birdseye", state.galleryBirdseye);
  galleryBirdseyeButton?.setAttribute("aria-pressed", String(state.galleryBirdseye));
  galleryBirdseyeButton?.setAttribute("aria-label", state.galleryBirdseye ? "Normal view" : "Bird's-eye grid");
}
function syncGalleryLayoutSetting() {
  document.body.classList.toggle("gallery-two-column", state.galleryTwoColumn);
  if (galleryTwoColumnToggle) {
    galleryTwoColumnToggle.checked = state.galleryTwoColumn;
  }
  document.dispatchEvent(new Event('settings:refresh'));
}

function getGalleryDisplayLimitCount() {
  switch (state.galleryDisplayLimit) {
    case "double":
      return GALLERY_RENDER_BATCH_SIZE * 2;
    case "quad":
      return GALLERY_RENDER_BATCH_SIZE * 4;
    case "infinite":
      return Number.POSITIVE_INFINITY;
    case "default":
    default:
      return GALLERY_RENDER_BATCH_SIZE;
  }
}

function getGalleryVisibleItems() {
  const limit = getGalleryDisplayLimitCount();
  let items = state.galleryItems;
  if (cameraSamplePicker) {
    items = items.filter(item => !item.processing && !isGalleryVideoItem(item) && !isGalleryGifItem(item));
  } else if (state.developingGalleryItems.size) {
    const developing = [...state.developingGalleryItems.values()].filter(item =>
      !items.some(saved => saved.captureId === item.captureId));
    items = [...developing, ...items].sort(compareGalleryItems);
  }
  return Number.isFinite(limit) ? items.slice(0, limit) : items;
}

function syncGalleryDisplayLimitSetting() {
  if (!GALLERY_DISPLAY_LIMIT_VALUES.has(state.galleryDisplayLimit)) {
    state.galleryDisplayLimit = "default";
  }
  document.body.classList.toggle("gallery-infinite-mode", state.galleryDisplayLimit === "infinite");
  if (galleryDisplayLimitSelect) {
    galleryDisplayLimitSelect.value = state.galleryDisplayLimit;
  }
  if (galleryDisplayLimitWarning) {
    galleryDisplayLimitWarning.hidden = state.galleryDisplayLimit !== "infinite";
  }
}

function getResolvedTheme() {
  if (state.theme === "light" || state.theme === "dark") {
    return state.theme;
  }
  return THEME_MEDIA_QUERY?.matches ? "dark" : "light";
}

function applyThemeSetting() {
  document.documentElement.dataset.appTheme = getResolvedTheme();
  document.documentElement.dataset.themeSetting = state.theme;
}

function applyAccentColorSetting() {
  const color = normalizeAccentColor(state.accentColor);
  document.documentElement.style.setProperty("--ui-accent", color);
  document.documentElement.style.setProperty("--ui-accent-strong", color);
}

function syncThemeSetting() {
  applyThemeSetting();
  if (themeSelect) {
    themeSelect.value = state.theme;
  }
}

function syncAccentColorSetting() {
  state.accentColor = normalizeAccentColor(state.accentColor);
  applyAccentColorSetting();
  if (accentColorInput) {
    accentColorInput.value = state.accentColor;
  }
  for (const button of accentSwatches?.querySelectorAll(".accent-swatch") ?? []) {
    const swatchColor = normalizeAccentColor(button.dataset.accent);
    button.classList.toggle("is-selected", swatchColor === state.accentColor);
    button.setAttribute("aria-pressed", swatchColor === state.accentColor ? "true" : "false");
  }
}

function syncHalfSizeSaveSetting() {
  if (highestQualityToggle) highestQualityToggle.checked = state.highestQuality;
  if (fullResolutionToggle) fullResolutionToggle.checked = state.fullResolution;
  if (halfSizeSaveToggle) halfSizeSaveToggle.disabled = state.highestQuality || state.fullResolution;
  if (halfSizeSaveToggle) {
    halfSizeSaveToggle.checked = state.halfSizeSave;
  }
  document.dispatchEvent(new Event('settings:refresh'));
}

function syncMinimalModeSetting() {
  document.body.classList.toggle("minimal-mode-active", state.minimalMode);
  if (minimalModeToggle) {
    minimalModeToggle.checked = state.minimalMode;
  }
}

function syncLevelGuideSetting() {
  if (levelGuideToggle) {
    levelGuideToggle.checked = state.levelGuideEnabled;
  }
  state.levelZone = "wide";
}

function syncFocalLabelSetting() {
  document.body.classList.toggle("camera-focal-label-enabled", state.focalLabelEnabled);
  if (focalLabelToggle) {
    focalLabelToggle.checked = state.focalLabelEnabled;
  }
}

function syncShutterLongPressSettings() {
  if (!SHUTTER_LONG_PRESS_ACTION_VALUES.has(state.shutterLongPressAction)) {
    state.shutterLongPressAction = state.shutterLongPressAction === "video" ? "focus" : "gif";
  }
  if (!GIF_DURATION_VALUES.has(state.gifDuration)) {
    state.gifDuration = "2";
  }
  if (!FOCUS_DISTANCE_VALUES.has(state.focusDistance)) {
    state.focusDistance = "closest";
  }
  if (shutterLongPressActionSelect) {
    shutterLongPressActionSelect.value = state.shutterLongPressAction;
  }
  if (gifDurationSelect) {
    gifDurationSelect.value = state.gifDuration;
  }
  if (gifBoomerangToggle) {
    gifBoomerangToggle.checked = state.gifBoomerang;
  }
  if (focusDistanceSelect) {
    focusDistanceSelect.value = state.focusDistance;
  }
  if (gifLongPressSettings) {
    gifLongPressSettings.hidden = state.shutterLongPressAction !== "gif";
  }
  if (focusLongPressSettings) {
    focusLongPressSettings.hidden = state.shutterLongPressAction !== "focus";
  }
}

async function readBrowserCameraPermission() {
  if (!navigator.permissions?.query) {
    return null;
  }

  try {
    const status = await navigator.permissions.query({ name: "camera" });
    state.cameraPermissionState = status.state;
    status.onchange = () => {
      state.cameraPermissionState = status.state;
      if (status.state === CAMERA_PERMISSION_GRANTED || status.state === CAMERA_PERMISSION_DENIED) {
        writeStoredCameraPermission(status.state);
      }
      updateMobileCameraState();
    };
    return status.state;
  } catch {
    return null;
  }
}

async function canAutostartCameraWithoutPrompt() {
  const browserPermission = await readBrowserCameraPermission();
  if (browserPermission === CAMERA_PERMISSION_GRANTED) {
    writeStoredCameraPermission(CAMERA_PERMISSION_GRANTED);
    return true;
  }
  if (browserPermission === CAMERA_PERMISSION_DENIED) {
    writeStoredCameraPermission(CAMERA_PERMISSION_DENIED);
    return false;
  }
  if (browserPermission === "prompt") {
    return false;
  }

  // A stored grant is only a hint. If the browser cannot confirm it, calling
  // getUserMedia automatically can still trigger the exact repeated prompt we
  // are trying to avoid.
  return false;
}

function updateMobileCameraState() {
  const sceneVisible=Boolean((state.cameraActive || state.cameraStarting) && !state.cameraGalleryDeferred && !state.mobileSettingsOpen);
  if(state.nativeSceneVisible!==sceneVisible) {
    state.nativeSceneVisible=sceneVisible;
    getNativeBridge()?.setCameraSceneVisible?.({visible:sceneVisible}).catch(()=>{});
  }
  const mobile = isMobileView();
  const cameraSupported = Boolean(isNativeCameraAvailable() || navigator.mediaDevices?.getUserMedia);
  const canOpen = mobile
    && cameraSupported
    && !state.cameraActive
    && !state.cameraStarting
    && !state.cameraStopping
    && !lookSelect.disabled;
  const cameraUiActive = mobile && (
    state.cameraActive
    || state.cameraStarting
    || state.cameraStopping
    || state.cameraForceOpenUntilStarted
  );
  const cameraControlsActive = state.cameraActive && !state.cameraGalleryDeferred && !state.gifCaptureInProgress && !state.videoCaptureInProgress;
  const selectedFilter = state.filterMap.get(lookSelect.value);
  const useBnwOverlay = Boolean(selectedFilter?.isBnw);

  startCameraButton.disabled = !canOpen;
  capturePhotoButton.disabled = !mobile || !cameraControlsActive || state.cameraStopping;
  cameraCaptureButton.disabled = !mobile || !cameraControlsActive || state.cameraStopping;
  cameraPreviewGalleryButton.disabled = !mobile || (!cameraControlsActive && !state.videoMode && !state.quickVideo) || state.cameraStopping;
  cameraFlashToggleButton.disabled = !mobile || !cameraControlsActive;
  cameraFacingToggleButton.disabled = !mobile || !cameraControlsActive;
  cameraCropToggleButton.disabled = !mobile || !cameraControlsActive;
  stopCameraButton.disabled = !mobile || !cameraControlsActive;
  cameraSettingsButton.disabled = !mobile || !cameraControlsActive;
  cameraLookSelect.disabled = !mobile || lookSelect.disabled;
  cameraLookSelect.value = lookSelect.value;
  document.body.classList.toggle('video-mode-active',state.videoMode);
  updateVideoIndicator();
  doubleExposure?.layout();
  cameraPresetLabel.textContent = state.cameraStopping
    ? "Closing camera..."
    : state.videoCaptureInProgress
    ? "Recording video..."
    : state.gifCaptureInProgress
    ? "Recording GIF..."
    : state.cameraGalleryDeferred
    ? "Gallery open. Camera is kept warm briefly."
    : state.cameraActive
    ? `Live preview: ${state.filterMap.get(lookSelect.value)?.name ?? "selected preset"}`
    : "Ready to capture with the selected preset.";
  document.body.classList.toggle("camera-boot", cameraUiActive && !state.cameraActive);
  document.body.classList.toggle("camera-mode-active", cameraUiActive);
  document.body.classList.toggle("bnw-camera-active", cameraUiActive && useBnwOverlay);
  document.body.classList.toggle("random-camera-active", cameraUiActive && state.randomCameraEnabled);
  document.body.classList.toggle("selfie-camera-active", cameraUiActive && state.cameraFacingMode === "user");
  document.body.classList.toggle("translucent-camera-active", cameraUiActive && getCameraOverlayKey(useBnwOverlay).includes("Translucent"));
  document.body.classList.toggle("m35-camera-active", cameraUiActive && getCameraOverlayKey(useBnwOverlay) === "kodakM35");
  document.body.classList.toggle("camera-flash-enabled", cameraUiActive && state.cameraFlashEnabled);
  document.body.classList.toggle("camera-overlay-feedback", cameraUiActive && CAMERA_OVERLAY_FEEDBACK.enabled);
  document.body.classList.toggle("camera-overlay-shutter-feedback", CAMERA_OVERLAY_FEEDBACK.enabled && CAMERA_OVERLAY_FEEDBACK.shutterPress);
  document.body.classList.toggle("camera-overlay-crop-feedback", CAMERA_OVERLAY_FEEDBACK.enabled && CAMERA_OVERLAY_FEEDBACK.cropPress);
  document.body.classList.toggle("camera-overlay-flash-feedback", CAMERA_OVERLAY_FEEDBACK.enabled && CAMERA_OVERLAY_FEEDBACK.flashActiveBrightness);
  document.body.classList.toggle("camera-overlay-facing-feedback", CAMERA_OVERLAY_FEEDBACK.enabled && CAMERA_OVERLAY_FEEDBACK.facingToggleSlide);
  document.body.classList.toggle("native-camera-active", mobile && state.nativeCameraActive);
  document.documentElement.classList.toggle("native-camera-active", mobile && state.nativeCameraActive);
  document.body.classList.toggle(
    "mobile-gallery-active",
    mobile
      && !state.cameraActive
      && !state.cameraStarting
      && !state.cameraStopping
      && !state.mobileSettingsOpen
      && !state.cameraForceOpenUntilStarted
  );
  document.body.classList.toggle(
    "mobile-settings-active",
    mobile && !state.cameraActive && !state.cameraStarting && !state.cameraStopping && state.mobileSettingsOpen
  );
  if (!mobile || !state.cameraActive) {
    quickCameraSettings?.close();
    setCameraGalleryPeek(false);
    setCameraListOpen(false);
    setFavoriteCameraDrawerOpen(false);
  }
  syncCameraListSelection();
  updateCameraFlashState();
  updateCameraCropButton();
  updateCameraCaptureLock();
  syncNativeLevelGuide();
  syncGalleryOrientation();
  setViewfinderExpanded(quickCameraSettings?.isOpen() || state.videoMode || state.viewfinderExpandedPreferred, { remember: false });
  syncScreenBrightness();
}

function syncScreenBrightness() {
  const brightness = document.visibilityState==='visible' && !state.viewfinderQuiet ? 1 : -1;
  if (state.screenBrightness === brightness) return;
  state.screenBrightness = brightness;
  setNativeScreenBrightness(brightness);
}

function getCameraOverlayKey() { return 'flat'; }

function standingFocusMode() {
  return state.snapFocus ? "snap" : state.defocusEachShot ? "defocus" : "off";
}

function syncExpandedQuickSettings() {
  expandedFocusButton.setAttribute("aria-pressed", String(state.defocusEachShot || state.snapFocus));
  expandedFocusButton.dataset.mode = state.snapFocus ? "snap" : state.defocusEachShot ? "defocus" : "off";
  expandedFocusButton.setAttribute("aria-label", state.snapFocus ? "Snap focus, 2.5 m to infinity" : "Out of focus");
}

function updateCameraCaptureLock() {
  const locked = state.cameraCaptureInProgress || state.cameraBurstInProgress || state.gifCaptureInProgress || state.videoCaptureInProgress;
  capturePhotoButton.setAttribute("aria-busy", String(locked));
  cameraCaptureButton.setAttribute("aria-busy", String(locked));
  cameraFacingToggleButton.disabled = cameraFacingToggleButton.disabled || locked;
  cameraFlashToggleButton.disabled = cameraFlashToggleButton.disabled || locked;
  expandedFacingButton.disabled = !state.cameraActive || locked || state.cameraSwitching;
  expandedFacingButton.setAttribute("aria-pressed", String(state.cameraFacingMode === "user"));
  expandedFlashButton.disabled = expandedFacingButton.disabled;
  expandedFocusButton.disabled = locked || state.focusCaptureInProgress;
  viewfinderVideoButton.disabled = state.videoCommandPending || (state.quickVideo
    ? !state.videoNativeRecordingActive
    : locked || !state.nativeCameraReady || state.cameraSwitching || state.focusCaptureInProgress || state.cameraPendingCaptureCount > 0
      || doubleExposureAspectLocked());
  syncBurstButton();
  syncExpandedQuickSettings();
  stopCameraButton.disabled = stopCameraButton.disabled || locked;
}

function setupNativeHardwareShutter() {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge) {
    return;
  }
  setupNativePhotoSaveCompleteListener(nativeBridge);

  if (!state.nativeHardwareShutterReady) {
    state.nativeHardwareShutterReady = true;
    syncSilentMode();
    // Old photos just got their small grid thumbnail: point their tiles at it.
    nativeBridge.addListener?.('nativeGalleryThumbnails', event => {
      const updates = new Map((event?.items || []).map((entry) => [entry.id, entry.thumbnailFileUrl]));
      let changed = 0;
      for (const item of state.galleryItems) {
        const url = updates.get(item?.id);
        if (!url || item.thumbnailFileUrl === url) continue;
        item.thumbnailFileUrl = url;
        item.thumbnailBacked = true;
        changed += 1;
      }
      if (changed) renderGalleryWhenTransitionSafe("thumbnail-backfill");
    });
    nativeBridge.addListener?.('nativeAmbientLight', event => {
      const lux = Math.max(0, Number(event?.lux) || 0);
      const factor = .6;
      document.body.style.setProperty('--camera-case-brightness', String(factor));
    });
    const listenerPromise = nativeBridge.addListener?.("hardwareShutter", (event) => {
      debugEvent("hardware-shutter", event ?? { source: "volume" });
      const phase = event?.phase ?? "press";
      const source = event?.source ?? "unknown";
      if (phase === "navigate") {
        returnToCameraFromHardware();
        return;
      }
      const redButton = source === "programmableKey" || source === "jellyProgrammableButtonIntent";
      if (redButton && state.hardwareReturnGesture) {
        if (phase === "up" || phase === "cancel") state.hardwareReturnGesture = false;
        return;
      }
      if (redButton && (!document.body.classList.contains("camera-mode-active")
          || overlayBrowser?.isOpen() || cameraSamplePicker
          || state.mobileSettingsOpen || state.cameraGalleryDeferred || state.selectedGalleryItem
          || state.cameraListOpen || state.favoriteCameraDrawerOpen)) {
        if (phase === "down" || phase === "press") {
          state.hardwareReturnGesture = phase === "down";
          returnToCameraFromHardware();
        }
        return;
      }
      // Volume down cycles the photo aspect ratio (the red key and camera key still take photos).
      if (source === "volumeKeys") {
        if (phase === "press" && document.body.classList.contains("camera-mode-active") && !state.cameraGalleryDeferred
            && cycleStillAspect()) triggerHaptic("light", 10);
        return;
      }
      const accepted = phase === "down"
        ? beginHardwareShutterLongPress(source)
        : phase === "up"
          ? endHardwareShutterLongPress(source)
          : phase === "cancel"
            ? cancelHardwareShutterLongPress(source)
            : requestCameraCapture({ source: `hardware:${source}` });
      state.debug.lastHardwareShutterResult = {
        at: new Date().toISOString(),
        event: event ?? null,
        phase,
        accepted,
        cameraActive: state.cameraActive,
        nativeCameraActive: state.nativeCameraActive,
        captureInProgress: state.cameraCaptureInProgress,
        pendingCaptures: state.cameraPendingCaptureCount,
      };
      persistDebugHistory();
      debugEvent("hardware-shutter:capture-request", state.debug.lastHardwareShutterResult);
      syncHardwareShutterDebugCode();
    });
    listenerPromise?.catch?.((error) => {
      state.nativeHardwareShutterReady = false;
      console.error(error);
    });
  }

  if (!state.nativeHardwareShutterDebugListenerReady) {
    state.nativeHardwareShutterDebugListenerReady = true;
    const debugListenerPromise = nativeBridge.addListener?.("hardwareShutterDebug", (event) => {
      state.debug.lastHardwareShutterNativeEvent = event ?? null;
      debugEvent("hardware-shutter:native-debug", event ?? {});
      syncHardwareShutterDebugCode();
    });
    debugListenerPromise?.catch?.((error) => {
      state.nativeHardwareShutterDebugListenerReady = false;
      console.error(error);
    });
  }

  if (!state.nativeHardwareZoomListenerReady) {
    state.nativeHardwareZoomListenerReady = true;
    const zoomListenerPromise = nativeBridge.addListener?.("hardwareZoom", (event) => {
      if (event?.announce) {
        state.zoomAnnouncementPending = true;
        announceZoomLevel();
        return;
      }
      const changed = toggleCameraCropMode({ source: `hardware:${event?.source ?? "volumeUp"}` });
      debugEvent("hardware-zoom", {
        ...(event ?? {}),
        changed,
        mode: CAMERA_CROP_MODES[state.cameraCropModeIndex] ?? CAMERA_CROP_MODES[0],
      });
    });
    zoomListenerPromise?.catch?.((error) => {
      state.nativeHardwareZoomListenerReady = false;
      console.error(error);
    });
  }

  if (!state.nativeAppResumeListenerReady) {
    state.nativeAppResumeListenerReady = true;
    const resumeListenerPromise = nativeBridge.addListener?.("nativeAppResumed", (event) => {
      if(event?.fromBackground===false)return;
      debugEvent("native-app:resumed", event ?? {});
      if (getNativePlatform() === "android" && event?.cameraActive === false) {
        resetStaleNativeCameraState("native-resume");
      }
      prepareCameraModeForLifecycle("native-resume");
      restoreCameraModeFromLifecycle("native-resume");
      // A pause can interrupt a native orientation change half way: re-send the wanted orientation.
      state.nativeGalleryOrientation = null;
      syncGalleryOrientation();
    });
    // One-off RAW recolour (adb, debug.kono.recolor): native corrects each RAW original; the look payload comes
    // from the photo's saved recipe, built here because only the web side can open the style LUTs.
    nativeBridge.addListener?.("nativeRawRecolorJob", (job) => {
      runRawRecolorJob(nativeBridge, job).catch((error) => nativeBridge.debugLog?.({tag: "KonoRecolor", message: `job failed: ${error?.message}`}));
    })?.catch?.(console.error);
    // adb test cleanup runs natively (debug.kono.deleterange): reload the list once it is done.
    nativeBridge.addListener?.("nativeGalleryBulkDeleted", () => {
      loadGalleryOnDemand({force: true, reason: "bulk-delete"}).then(() => requestGalleryRender("bulk-delete")).catch(console.error);
    })?.catch?.(console.error);
    resumeListenerPromise?.catch?.((error) => {
      state.nativeAppResumeListenerReady = false;
      console.error(error);
    });
  }

  nativeBridge.startHardwareShutter?.()
    .then((result) => {
      if (result?.mode) {
        debugEvent("hardware-shutter:ready", { mode: result.mode });
      }
      refreshNativeHardwareShutterDebug().catch(() => {});
    })
    .catch((error) => console.error(error));
}

async function refreshNativeHardwareShutterDebug() {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.getHardwareShutterDebug) {
    syncHardwareShutterDebugCode();
    return null;
  }
  const snapshot = await nativeBridge.getHardwareShutterDebug();
  state.debug.lastHardwareShutterNative = snapshot ?? null;
  persistDebugHistory();
  syncHardwareShutterDebugCode();
  return snapshot;
}

function syncHardwareShutterDebugCode() {
  if (!hardwareShutterDebugCode) return;
  const snapshot = state.debug.lastHardwareShutterNative;
  const events = Array.isArray(snapshot?.events) ? snapshot.events : [];
  const liveEvent = state.debug.lastHardwareShutterNativeEvent ?? null;
  const diagnosticEvents = liveEvent ? [...events, liveEvent] : events;
  const latest = [...diagnosticEvents].reverse().find((event) => (
    event?.type === "launch-intent"
    || event?.type === "shutter-request"
    || event?.type === "photo-captured"
    || (event?.type === "key-event" && event?.details?.actionName === "down")
  )) ?? null;
  const result = state.debug.lastHardwareShutterResult;
  if (!latest && !result) {
    hardwareShutterDebugCode.textContent = "Red button: no event recorded yet.";
    return;
  }
  const details = latest?.details ?? {};
  let nativeCode = latest?.type ?? "native-event";
  if (latest?.type === "key-event") {
    nativeCode = details.recognizedZoomKey
      ? `${details.keyName ?? "KEYCODE_VOLUME_UP"} (${details.keyCode ?? "?"}) ${details.actionName ?? ""}; zoomRequested=${Boolean(details.zoomRequested)}`
      : `${details.keyName ?? "KEYCODE_UNKNOWN"} (${details.keyCode ?? "?"}) ${details.actionName ?? ""}; recognized=${Boolean(details.recognizedShutterKey)}; requested=${Boolean(details.shutterRequested)}`;
  } else if (latest?.type === "launch-intent") {
    const launchType = details.trigger === "jellyProgrammableButtonIntent"
      ? "JELLY_BUTTON"
      : details.quickShot
      ? "QUICK_SHOT"
      : "NORMAL_APP";
    nativeCode = `${launchType} launch; ${details.component ?? "unknown component"}`;
  } else if (latest?.type === "photo-captured") {
    nativeCode = `PHOTO_CAPTURED in ${Math.round(Number(details.captureMs) || 0)}ms`;
  } else if (details.source) {
    nativeCode = `${latest.type}; source=${details.source}`;
  }
  const captureCode = result ? `JS_CAPTURE=${result.accepted ? "ACCEPTED" : "REJECTED"}` : "JS_CAPTURE=NOT_RECEIVED";
  hardwareShutterDebugCode.textContent = `Red button: ${nativeCode} | ${captureCode}`;
}



function setupNativePhotoSaveCompleteListener(nativeBridge = getNativeBridge()) {
  if (!nativeBridge || state.nativePhotoSaveListenerReady) {
    return;
  }
  state.nativePhotoSaveListenerReady = true;
  if (getNativePlatform() === "android") {
    ensureNativePhotoDurableListener(nativeBridge).catch((error) => console.warn(error));
    Promise.resolve(nativeBridge.addListener?.("nativePhotoProcessingPreview", showDevelopingGalleryItem)).catch(console.error);
  }
  const listenerPromise = nativeBridge.addListener?.("nativePhotoSaveComplete", (event) => {
    const details = event ?? {};
    debugEvent("native-photo-save:complete", details);
    if (details.saved) {
      setStatus(`Saved ${details.cameraName ?? "camera"} shot to Photos.`);
    } else {
      setStatus(`Saved ${details.cameraName ?? "camera"} shot to local gallery. Photos export failed.`);
    }
  });
  listenerPromise?.catch?.((error) => {
    state.nativePhotoSaveListenerReady = false;
    console.error(error);
  });

  if (!state.nativePhotoCapturedListenerReady) {
    state.nativePhotoCapturedListenerReady = true;
    const capturedListenerPromise = nativeBridge.addListener?.("nativePhotoCaptured", (event) => {
      debugEvent("native-photo:captured", event ?? {});
    });
    capturedListenerPromise?.catch?.((error) => {
      state.nativePhotoCapturedListenerReady = false;
      console.error(error);
    });
  }

  if (!state.nativePhotoExposureListenerReady) {
    state.nativePhotoExposureListenerReady = true;
    nativeBridge.addListener?.("nativePhotoExposureStarted", event => {
      document.dispatchEvent(new CustomEvent('kono:photo-exposed',{detail:event}));
    })?.catch?.(() => { state.nativePhotoExposureListenerReady = false; });
  }

  if (!state.nativePhotoRecoveryListenerReady) {
    state.nativePhotoRecoveryListenerReady = true;
    const recoveryListenerPromise = nativeBridge.addListener?.("nativePhotoRecoveryComplete", (event) => {
      receiveDoubleExposure(event);
      if (state.heldShotsWaiting) { state.heldShotsWaiting -= 1; updateHoldDevelopmentUi(); }
      const item = event?.item ? normalizeNativeGalleryItem(event.item) : null;
      if (item) {
        insertGalleryItemAtFront(item);
        requestGalleryRender("native-recovered-capture");
      }
      debugEvent("native-photo-recovery:complete", {
        filename: event?.filename ?? item?.filename ?? null,
        rawFallback: Boolean(event?.rawFallback),
        saved: Boolean(event?.saved),
      });
      setStatus(event?.rawFallback
        ? "Recovered an interrupted photo from its original capture."
        : "Finished an interrupted photo capture.");
    });
    recoveryListenerPromise?.catch?.((error) => {
      state.nativePhotoRecoveryListenerReady = false;
      console.error(error);
    });
  }
}

function setDoubleExposureProgress(firstId, label) {
  if (!firstId || (!label && state.doubleExposureProgress?.firstId !== firstId)) return;
  state.doubleExposureProgress = label ? {firstId,label} : null;
  requestGalleryRender("double-exposure-progress",{nextFrame:true});
}

function doubleExposureProgressLabel(item) {
  const progress = state.doubleExposureProgress;
  return progress && progress.firstId === item.captureId ? progress.label : "";
}

function ensureNativePhotoDurableListener(nativeBridge) {
  if (!state.nativePhotoDurableListenerPromise) {
    state.nativePhotoDurableListenerPromise = Promise.resolve(
      nativeBridge.addListener("nativePhotoDurable", (event) => {
        const capture = state.nativePhotoDevelopments.get(event?.requestId);
        if (!capture) return;
        debugEvent("native-photo:durable", event);
        if (capture.firstExposureId) {
          const label = "Developing double exposure…";
          setDoubleExposureProgress(capture.firstExposureId,label);
          setStatus(label);
        }
        capture.onDurable(event);
      }),
    ).catch((error) => {
      state.nativePhotoDurableListenerPromise = null;
      throw error;
    });
  }
  return state.nativePhotoDurableListenerPromise;
}

async function captureNativePhotoStackRequest(nativeBridge, payload, onDurable) {
  if (getNativePlatform() !== "android") return nativeBridge.captureAndSavePhotoStack(payload);
  // Register before sending the request. Older bridges simply resolve after saving.
  try {
    await ensureNativePhotoDurableListener(nativeBridge);
  } catch (error) {
    console.warn("Capture pipelining unavailable; using serial capture.", error);
  }
  const requestId = `shot-${Date.now()}-${Math.random().toString(36).slice(2)}`;
  let pair, selfieFlash, selfieFlashListener, selfieFlashTimer;
  const capture = { onDurable };
  state.nativePhotoDevelopments.set(requestId, capture);
  let selfieFlashDone = false;
  const endSelfieFlash = () => {
    if (!selfieFlash || selfieFlashDone) return;
    selfieFlashDone = true;
    finishSelfieScreenFlash(selfieFlash).catch(() => {});
  };
  try {
    pair = doubleExposure?.beginCapture(requestId);
    capture.firstExposureId = pair?.doubleExposureFirstId;
    if (state.cameraFlashEnabled && state.cameraFacingMode === "user") {
      selfieFlash = await startSelfieScreenFlash();
      if (selfieFlash) {
        selfieFlashListener = await Promise.resolve(nativeBridge.addListener?.("nativePhotoCaptured", endSelfieFlash)).catch(() => null);
        selfieFlashTimer = window.setTimeout(endSelfieFlash, 2000);
      }
    }
    const result = await nativeBridge.captureAndSavePhotoStack({ ...payload, requestId, ...pair });
    if(pair) {
      doubleExposure.settleCapture(requestId,result);
      receiveDoubleExposure(result,false);
    }
    return result;
  } finally {
    if(pair) doubleExposure.settleCapture(requestId,null);
    if(capture.firstExposureId)setDoubleExposureProgress(capture.firstExposureId,null);
    if (selfieFlash) {
      window.clearTimeout(selfieFlashTimer);
      endSelfieFlash();
      selfieFlashListener?.remove?.();
    }
    state.nativePhotoDevelopments.delete(requestId);
    if (capture.previewId && state.developingGalleryItems.delete(capture.previewId)) {
      requestGalleryRender("capture-preview-settled", { nextFrame: true });
    }
    drainPendingCameraCaptures();
  }
}

function showDevelopingGalleryItem(event) {
  const capture = state.nativePhotoDevelopments.get(event?.requestId);
  if (!capture || !event.captureId || !event.previewDataUrl) return;
  capture.previewId = event.captureId;
  state.developingGalleryItems.set(event.captureId, {
    ...event,
    id: `developing-${event.captureId}`,
    createdAt: event.capturedAt,
    processing: true,
    developing: true,
  });
  requestGalleryRender("capture-preview", { nextFrame: true });
}

function videoDevelopmentLabel(item) {
  if (item.videoDevelopmentFailed) return "Video retained · Retry on reopen";
  return `${item.videoDevelopmentStage ?? "Developing"} · ${item.percent}%`;
}

function receiveVideoDevelopment(event) {
  const captureId = event.item?.captureId ?? event.captureId;
  const pending = state.developingGalleryItems.get(captureId);
  if (event.state === "progress" || event.state === "paused" || (event.state === "error" && pending)) {
    if (pending) {
      if (event.state === "progress") {
        pending.percent = event.percent;
        pending.videoDevelopmentFailed = false;
        pending.videoDevelopmentStage = "Developing";
      } else if (event.state === "paused") {
        pending.videoDevelopmentStage = "Paused";
      } else {
        pending.videoDevelopmentFailed = true;
      }
      const badge = galleryGrid.querySelector(`[data-developing-capture="${CSS.escape(captureId)}"] .mobile-gallery__video-progress`);
      if (badge) badge.textContent = videoDevelopmentLabel(pending);
    }
    if (event.state !== "error") return;
  }
  if (event.state === "queued" || event.state === "preview") {
    if (!captureId || state.galleryItems.some(item => item.captureId === captureId)) return;
    state.developingGalleryItems.set(captureId, {
      ...pending,
      ...event,
      id: `developing-${captureId}`,
      createdAt: event.capturedAt,
      mediaType: "video",
      processing: true,
      developing: true,
      percent: pending?.percent ?? 0,
      videoDevelopmentStage: pending?.videoDevelopmentStage ?? "Queued",
    });
    requestGalleryRender("video-preview", { nextFrame: true });
    return;
  }
  if (event.item) {
    state.developingGalleryItems.delete(captureId);
    if (!state.galleryItems.some(item => (captureId && item.captureId === captureId) || item.fileUrl === event.item.fileUrl)) {
      insertGalleryItemAtFront(normalizeNativeGalleryItem(event.item));
    }
    requestGalleryRender("native-video-developed");
  }
  if (event.state === "error") state.videoError = "Video retained. Development will retry when you reopen the app.";
  debugEvent("native-video-development", event);
  updateMobileCameraState();
}

function receiveDoubleExposure(result, refresh = true) {
  if(!result?.doubleExposure && !result?.doubleExposureError)return;
  if(result.doubleExposure?.item){
    insertGalleryItemAtFront(normalizeNativeGalleryItem(result.doubleExposure.item));
    requestGalleryRender('double-exposure-complete');
  }
  if(result.doubleExposureError)console.error('Double exposure recovery pending',result.doubleExposureError);
  if(refresh)doubleExposure?.refresh();
}

function syncNativeLevelGuide() {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.startLevelGuide || !nativeBridge?.stopLevelGuide) {
    return;
  }

  const visual = state.visualLevelEnabled && state.viewfinderExpanded && !state.viewfinderQuiet && !quickCameraSettings?.isOpen() && !document.hidden;
  const shouldRun = isMobileView() && state.cameraActive && !state.cameraGalleryDeferred && !document.hidden && (state.levelGuideEnabled || visual);
  if (!visual || !shouldRun) visualLevelGuide.hidden = true;
  const options = {zone:state.levelZone,hapticEnabled:state.levelGuideEnabled,
    visualEnabled:visual,visualClickEnabled:visual && state.visualLevelClickEnabled};
  const config = JSON.stringify(options);
  if (shouldRun && (!state.levelGuideActive || config !== levelGuideConfig)) {
    state.levelGuideActive = true;
    levelGuideConfig = config;
    visualLevelListener ??= Promise.resolve(nativeBridge.addListener('nativeLevelGuide', event => {
      if (!state.visualLevelEnabled || !state.viewfinderExpanded || state.viewfinderQuiet || !state.cameraActive || state.cameraGalleryDeferred || document.hidden) {
        visualLevelGuide.hidden = true;return;
      }
      visualLevelGuide.hidden = Boolean(event.nativeRendered) || !event.valid;
      if (!Number.isFinite(event.orientation) || !Number.isFinite(event.tilt)) return;
      visualLevelGuide.style.setProperty('--level-orientation', `${event.orientation}deg`);
      visualLevelGuide.style.setProperty('--level-tilt', `${event.tilt}deg`);
      visualLevelGuide.classList.toggle('is-level', Boolean(event.red));
    })).catch(error=>{visualLevelListener=undefined;console.error(error);throw error;});
    Promise.resolve(visualLevelListener).then(()=> {
      if (!state.levelGuideActive || levelGuideConfig !== config || document.hidden) return;
      return nativeBridge.startLevelGuide(options);
    }).catch((error) => {
      console.error(error);
      state.levelGuideActive = false;
      levelGuideConfig = '';
      setStatus("Haptic level guide is unavailable on this device.");
    });
  } else if (!shouldRun && state.levelGuideActive) {
    state.levelGuideActive = false;
    levelGuideConfig = '';
    nativeBridge.stopLevelGuide().catch((error) => console.error(error));
  }
}



function queueMobileCameraAutostart() {
  if (!isMobileView() || state.cameraAutostartAttempted || lookSelect.disabled) {
    return;
  }

  state.cameraAutostartAttempted = true;
  state.cameraForceOpenUntilStarted = true;
  updateMobileCameraState();
  window.setTimeout(async () => {
    if (!isMobileView() || state.cameraActive) {
      return;
    }
    if (!isNativeCameraAvailable() && !(await canAutostartCameraWithoutPrompt())) {
      state.cameraForceOpenUntilStarted = false;
      updateMobileCameraState();
      revealAppUi();
      return;
    }
    await startCamera({ automatic: true });
  }, 0);
}

function trackCameraStopPromise(promise) {
  if (!promise) {
    return;
  }

  const trackedPromise = Promise.resolve(promise)
    .catch((error) => {
      console.error(error);
      debugEvent("native-camera:stop-error", { message: error?.message ?? String(error) });
    })
    .finally(() => {
      if (state.cameraStopPromise === trackedPromise) {
        state.cameraStopPromise = null;
      }
      state.cameraStopping = false;
      updateMobileCameraState();
    });

  state.cameraStopping = true;
  state.cameraStopPromise = trackedPromise;
  updateMobileCameraState();
}

async function waitForCameraStop() {
  if (!state.cameraStopPromise) {
    return;
  }
  await state.cameraStopPromise.catch(() => {});
}

function prepareCameraModeForLifecycle(reason = "lifecycle") {
  stylePreviewBrowser?.close();
  cameraBrowser?.close();overlayBrowser?.close();cameraNavigation?.cancel();
  clearCameraSamplePicker();cameraSamples?.setActive(false);
  if (!isMobileView()) {
    return;
  }
  state.restoreCameraOnResume = true;
  state.mobileSettingsOpen = false;
  state.cameraForceOpenUntilStarted = true;
  if (state.selectedGalleryItem) {
    closeGalleryItem();
  }
  if (state.gallerySelectionMode) {
    clearGalleryLongPress();
    state.gallerySelectionMode = false;
    state.gallerySelectedItemKeys.clear();
    updateGallerySelectionUi();
  }
  resetMobileTransitionState({ closeDrawers: true, resetNativePreviewOffset: true });
  updateMobileCameraState();
  debugEvent("camera:lifecycle-restore-armed", { reason });
}

function restoreCameraModeFromLifecycle(reason = "lifecycle") {
  if (
    !isMobileView()
    || !state.restoreCameraOnResume
    || state.cameraActive
    || state.cameraStarting
    || lookSelect.disabled
  ) {
    return;
  }

  state.cameraForceOpenUntilStarted = true;
  state.mobileSettingsOpen = false;
  updateMobileCameraState();
  debugEvent("camera:lifecycle-restore", { reason });
  startCamera({ automatic: true }).catch((error) => {
    console.error(error);
    state.cameraForceOpenUntilStarted = false;
    updateMobileCameraState();
  });
}

function resetStaleNativeCameraState(reason) {
  const hadStaleCameraState = state.cameraActive
    || state.cameraStarting
    || state.nativeCameraActive
    || state.nativeCameraReady;
  state.cameraStartToken += 1;
  state.cameraActive = false;
  state.cameraStarting = false;
  state.nativeCameraActive = false;
  state.nativeCameraReady = false;
  state.levelGuideActive = false;
  state.cameraGalleryDeferred = false;
  state.nativePreviewRectLastGood = null;
  if (hadStaleCameraState) {
    debugEvent("native-camera:stale-state-reset", { reason });
  }
}

function resetMobileTransitionState(options = {}) {
  if (!options.preserveGalleryTransform) {
    state.cameraOrientationSettleToken += 1;
    state.cameraOrientationSettling = false;
    document.body.classList.remove("gallery-return-rotated");
  }
  clearCameraGalleryTransitionTimer();
  clearCameraGalleryStopTimer();
  const preserveGallerySwipe = Boolean(options.preserveGalleryTransform && state.gallerySwipe.prewarmStarted);
  if (!options.preserveGalleryTransform) {
    clearGalleryCameraReturnTimer();
    // Bumping the return token above kills the chain that would remove these; without this the black cover
    // and spinner stayed over a live viewfinder ("camera never ready").
    document.body.classList.remove("gallery-camera-returning", "gallery-snap-return", "wake-still");
    state.galleryCameraReturnRevealStarted = false;
    state.galleryCameraReturnRevealAt = 0;
  }
  state.cameraSwipe.active = false;
  state.cameraSwipe.pointerId = null;
  state.cameraSwipe.axis = null;
  state.cameraSwipe.distance = 0;
  state.cameraSwipe.startedInCameraList = false;
  state.cameraSwipe.startedInFavoriteDrawer = false;
  state.cameraSwipe.horizontalDirection = null;
  state.cameraGalleryTransitioning = false;
  state.cameraGalleryDeferred = false;
  state.cameraGalleryOpenStartedAt = 0;
  if (!preserveGallerySwipe) {
    state.gallerySwipe.active = false;
    state.gallerySwipe.pointerId = null;
    state.gallerySwipe.startY = 0;
    state.gallerySwipe.distance = 0;
    state.gallerySwipe.prewarmStarted = false;
    state.gallerySwipe.prewarmReason = "";
    state.gallerySwipe.prewarmStartedAt = 0;
    state.gallerySwipe.prewarmToken = 0;
  }
  workspace.style.transition = "";
  workspace.style.transform = "";
  if (!options.preserveGalleryTransform) {
    mobileGallery.style.transition = "";
    mobileGallery.style.transform = "";
  }
  setCameraGalleryPeek(false);
  setCameraGalleryDeferred(false);
  if (options.closeDrawers) {
    setCameraListOpen(false);
    setFavoriteCameraDrawerOpen(false);
  }
  if (options.resetNativePreviewOffset) {
    resetNativePreviewOffsetNow();
  }
}

function clearCameraGalleryTransitionTimer() {
  state.cameraGalleryTransitionToken += 1;
  clearGalleryTransitionEndRenderTimer();
  clearGalleryCaptureEndRenderTimer();
  if (state.cameraGalleryTransitionTimer) {
    window.clearTimeout(state.cameraGalleryTransitionTimer);
    state.cameraGalleryTransitionTimer = 0;
  }
}

function clearGalleryTransitionEndRenderTimer() {
  if (state.galleryTransitionEndRenderTimer) {
    window.clearTimeout(state.galleryTransitionEndRenderTimer);
    state.galleryTransitionEndRenderTimer = 0;
  }
}

function clearGalleryCaptureEndRenderTimer() {
  if (state.galleryCaptureEndRenderTimer) {
    window.clearTimeout(state.galleryCaptureEndRenderTimer);
    state.galleryCaptureEndRenderTimer = 0;
  }
}

function clearCameraGalleryStopTimer() {
  if (state.cameraGalleryStopTimer) {
    window.clearTimeout(state.cameraGalleryStopTimer);
    state.cameraGalleryStopTimer = 0;
  }
}

function clearGalleryCameraReturnTimer() {
  state.galleryCameraReturnToken += 1;
  if (state.galleryCameraReturnTimer) {
    window.clearTimeout(state.galleryCameraReturnTimer);
    state.galleryCameraReturnTimer = 0;
  }
}

function getNativeBridge() {
  return window.Capacitor?.Plugins?.KonoNativeBridge ?? null;
}

function getNativePlatform() {
  return window.Capacitor?.getPlatform?.() ?? "web";
}

function getNativePhotoLibraryName() {
  return getNativePlatform() === "android" ? "Gallery" : "Photos";
}

function isNativeCameraAvailable() {
  return Boolean(getNativeBridge()?.startCamera);
}

function installMobileZoomGuards() {
  document.addEventListener(
    "gesturestart",
    (event) => {
      event.preventDefault();
    },
    { passive: false }
  );
  document.addEventListener(
    "touchmove",
    (event) => {
      if (event.touches?.length > 1) {
        event.preventDefault();
      }
    },
    { passive: false }
  );
}

async function startCamera(options = {}) {
  if (!isMobileView()) {
    return;
  }

  if (!options.retry) {
    state.cameraStartupRetryCount = 0;
  }

  if (state.cameraStopping || state.cameraStopPromise) {
    await waitForCameraStop();
  }

  if (state.cameraActive || state.cameraStarting) {
    return;
  }

  const startToken = ++state.cameraStartToken;
  if (!options.preserveGalleryTransition) state.galleryOrientationRequested = false;
  state.cameraStarting = true;
  state.cameraForceOpenUntilStarted = true;
  state.restoreCameraOnResume = true;
  state.mobileSettingsOpen = false;
  state.nativePreviewRectLastGood = null;
  resetMobileTransitionState({
    closeDrawers: true,
    resetNativePreviewOffset: true,
    preserveGalleryTransform: Boolean(options.preserveGalleryTransition),
  });
  updateMobileCameraState();
  try {
    if (isNativeCameraAvailable() && !USE_WEB_FILTERED_CAMERA_PREVIEW) {
      await startNativeCamera(startToken);
      return;
    }

    if (!navigator.mediaDevices?.getUserMedia) {
      setStatus("Camera capture is not available in this browser.");
      state.cameraForceOpenUntilStarted = false;
      updateMobileCameraState();
      return;
    }

    const stream = await navigator.mediaDevices.getUserMedia({
      video: {
        facingMode: { ideal: state.cameraFacingMode },
        width: { ideal: 4032 },
        height: { ideal: 3024 },
      },
      audio: false,
    });
    if (state.cameraStartToken !== startToken) {
      for (const track of stream.getTracks()) {
        track.stop();
      }
      return;
    }

    state.cameraStream = stream;
    state.cameraActive = true;
    cameraPreview.srcObject = stream;
    cameraPreviewSlot.prepend(cameraPreview);
    cameraPreviewSlot.append(canvas);
    await cameraPreview.play();
    state.cameraTorchSupported = detectTorchSupport(stream);
    state.cameraPermissionState = CAMERA_PERMISSION_GRANTED;
    writeStoredCameraPermission(CAMERA_PERMISSION_GRANTED);
    resetCanvasView();
    cameraShell.hidden = false;
    canvas.style.display = "block";
    emptyState.style.display = "none";
    updateMobileCameraState();
    startLiveCameraRender();
    state.cameraForceOpenUntilStarted = false;
    revealAppUi();
    setStatus("Camera ready. Live preview uses the selected preset.");
    preloadGalleryInBackground("web-camera-ready");
    warmCaptureAssets(lookSelect.value, "web-camera-ready");
    state.zoomAnnouncementPending = true;
    announceZoomLevel();
  } catch (error) {
    console.error(error);
    if (error?.name === "NotAllowedError" || error?.name === "SecurityError") {
      state.cameraPermissionState = CAMERA_PERMISSION_DENIED;
      writeStoredCameraPermission(CAMERA_PERMISSION_DENIED);
      setStatus("Camera permission is blocked. Enable it in Safari/site settings.");
    } else {
      setStatus("Unable to open the camera.");
    }
    state.cameraForceOpenUntilStarted = false;
    updateMobileCameraState();
    revealAppUi();
  } finally {
    if (state.cameraStartToken === startToken) {
      state.cameraStarting = false;
      updateMobileCameraState();
    }
  }
}

async function startNativeCamera(startToken = state.cameraStartToken) {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.startCamera) {
    throw new Error("Native camera bridge is unavailable.");
  }

  try {
    setupNativeHardwareShutter();
    state.mobileSettingsOpen = false;
    cameraPreviewSlot.append(canvas);
    resetCanvasView();
    cameraShell.hidden = false;
    state.cameraActive = true;
    state.nativeCameraActive = true;
    state.nativeCameraReady = false;
    state.nativePreviewRectLastGood = null;
    canvas.style.display = "block";
    emptyState.style.display = "none";
    updateMobileCameraState();
    await waitForNextPaint();
    // Superseded while waiting for the paint: don't send a stale start that would cancel the newer one.
    if (state.cameraStartToken !== startToken) return;
    syncMonochromePreviewSetting();
    const result = await withTimeout(nativeBridge.startCamera({
        highestQuality: captureQualityForZoom(state.highestQuality,state.cameraCropModeIndex,state.highQualityZoom), fullResolution: state.fullResolution, raw: state.photoFormat !== "jpeg", rawKeepJpeg: state.photoFormat === "both", standingFocus: standingFocusMode(),
        facingMode: state.cameraFacingMode,
        flashEnabled: state.cameraFlashEnabled,
        flashTtl: state.cameraFlashTtl,
        cropFactor: getCameraCropFactor(),
        previewRect: getCameraPreviewViewportRect(),
        shellRect: getCameraShellViewportRect(),
        overlayPath: getNativeCameraOverlayPath(),
      }),
      NATIVE_CAMERA_START_TIMEOUT_MS,
      "Native camera start timed out.",
    );
    if (state.cameraStartToken !== startToken) {
      return;
    }
    if (result?.cancelled || result?.active === false) {
      throw new Error("Native camera start was cancelled.");
    }
    if (!state.cameraActive) {
      nativeBridge.stopCamera?.().catch((error) => console.error(error));
      return;
    }
    state.nativeCameraReady = true;
    schedulePreviewLook({force: true});
    scheduleGalleryIdleWarm();
    state.nativeCameraPreviewSize = {
      width: Number(result?.width) || MOBILE_CAPTURE_WIDTH,
      height: Number(result?.height) || MOBILE_CAPTURE_HEIGHT,
    };
    state.nativePhotoMaxSide = Math.max(
      HEAVY_CAMERA_SAVE_MAX_SIDE,
      Math.min(MOBILE_SAVE_MAX_SIDE, Number(result?.photoMaxSide) || MOBILE_SAVE_MAX_SIDE),
    );
    state.cameraTorchSupported = Boolean(result?.flashSupported);
    debugEvent("native-camera:latency-mode", {
      zeroShutterLagSupported: Boolean(result?.zeroShutterLagSupported),
      captureMode: result?.zeroShutterLagSupported ? "zero-shutter-lag" : "minimum-latency-fallback",
    });
    state.cameraPermissionState = CAMERA_PERMISSION_GRANTED;
    writeStoredCameraPermission(CAMERA_PERMISSION_GRANTED);
    clearCameraStartupRetry();
    state.cameraStartupRetryCount = 0;
    updateMobileCameraState();
    if (!NATIVE_CAMERA_PREVIEW_MODE) {
      renderNativeCameraPlaceholder();
    }
    state.cameraForceOpenUntilStarted = false;
    revealAppUi();
    setStatus(getNativePlatform() === "android"
      ? "Native camera ready. Captures use Android CameraX."
      : "Native camera ready. Captures use iPhone camera APIs.");
    preloadGalleryInBackground("native-camera-ready");
    warmCaptureAssets(lookSelect.value, "native-camera-ready");
    announceZoomLevel();
  } catch (error) {
    console.error(error);
    if (state.cameraStartToken !== startToken) {
      return;
    }
    await nativeBridge.stopCamera?.().catch((stopError) => console.error(stopError));
    state.nativeCameraActive = false;
    state.nativeCameraReady = false;
    state.cameraActive = false;
    cameraShell.hidden = true;
    workspace.append(canvas);
    state.cameraForceOpenUntilStarted = false;
    const permissionDenied = error?.message?.toLowerCase?.().includes("denied");
    if (permissionDenied) {
      state.cameraPermissionState = CAMERA_PERMISSION_DENIED;
      writeStoredCameraPermission(CAMERA_PERMISSION_DENIED);
      setStatus(getNativePlatform() === "android"
        ? "Camera permission is blocked. Enable it in Android App info."
        : "Camera permission is blocked. Enable it in iOS Settings.");
    } else {
      setStatus("Unable to open the native camera.");
    }
    updateMobileCameraState();
    // The gallery shows now: let it rotate again (startCamera had pinned the page to portrait).
    state.galleryOrientationRequested = !state.cameraActive && !state.cameraStarting;
    syncGalleryOrientation();
    revealAppUi();
    if (
      getNativePlatform() === "android"
      && !permissionDenied
      && document.visibilityState === "visible"
      && state.cameraStartupRetryCount < NATIVE_CAMERA_START_MAX_RETRIES
    ) {
      scheduleCameraStartupRetry(error?.message ?? "native-camera-start-failed");
    }
  }
}

function withTimeout(promise, timeoutMs, message) {
  let timeoutId = 0;
  const timeout = new Promise((_, reject) => {
    timeoutId = window.setTimeout(() => reject(new Error(message)), timeoutMs);
  });
  return Promise.race([promise, timeout]).finally(() => window.clearTimeout(timeoutId));
}

function clearCameraStartupRetry() {
  if (!state.cameraStartupRetryTimer) {
    return;
  }
  window.clearTimeout(state.cameraStartupRetryTimer);
  state.cameraStartupRetryTimer = 0;
}

function scheduleCameraStartupRetry(reason) {
  clearCameraStartupRetry();
  state.cameraStartupRetryCount += 1;
  const attempt = state.cameraStartupRetryCount;
  debugEvent("native-camera:start-retry-scheduled", { reason, attempt });
  state.cameraStartupRetryTimer = window.setTimeout(() => {
    state.cameraStartupRetryTimer = 0;
    if (
      document.visibilityState !== "visible"
      || state.cameraActive
      || state.cameraStarting
      || state.cameraStopping
    ) {
      return;
    }
    debugEvent("native-camera:start-retry", { attempt });
    startCamera({ automatic: true, retry: true }).catch((error) => console.error(error));
  }, NATIVE_CAMERA_RETRY_DELAY_MS * attempt);
}

function stopCamera(options = {}) {
  clearCameraStartupRetry();
  state.cameraStartupRetryCount = 0;
  if (state.gifCaptureInProgress && !options.force) {
    setStatus("Recording GIF. Wait for it to finish.");
    updateMobileCameraState();
    return;
  }
  if (state.videoCaptureInProgress && !options.force) {
    stopNativeVideoRecording("stop-camera").catch((error) => console.error(error));
    setStatus("Stopping video recording before closing camera.");
    updateMobileCameraState();
    return;
  }
  if (state.cameraCaptureInProgress || (state.cameraPendingCaptureCount > 0 && !options.force)) {
    state.pendingCameraStopOptions = { ...options };
    setStatus("Finishing capture before closing camera.");
    updateMobileCameraState();
    return;
  }
  // Cancel an in-flight start only when really stopping. A deferred stop (above) used to bump the token
  // too, stranding a start half way: cameraActive true, never ready, spinner forever.
  state.cameraStartToken += 1;
  state.cameraSwitchToken += 1;
  state.cameraStarting = false;

  stopLiveCameraRender();
  setViewfinderExpanded(false, { remember: false });
  state.galleryOrientationRequested = !options.keepCameraMode && !options.settings;
  resetMobileTransitionState({ closeDrawers: true, resetNativePreviewOffset: true });
  resetNativePreviewOffsetNow();
  if (state.nativePreviewRectFrame) {
    window.cancelAnimationFrame(state.nativePreviewRectFrame);
    state.nativePreviewRectFrame = 0;
  }
  if (state.nativePreviewOffsetFrame) {
    window.cancelAnimationFrame(state.nativePreviewOffsetFrame);
    state.nativePreviewOffsetFrame = 0;
  }
  if (state.nativePreviewOffsetAnimationFrame) {
    window.cancelAnimationFrame(state.nativePreviewOffsetAnimationFrame);
    state.nativePreviewOffsetAnimationFrame = 0;
  }
  state.nativePreviewRectInFlight = false;
  state.nativePreviewRectPending = false;
  state.nativePreviewOffsetInFlight = false;
  state.nativePreviewOffsetY = 0;
  state.nativePreviewOffsetSentY = null;
  state.nativePreviewRectLastGood = null;

  if (state.nativeCameraActive) {
    trackCameraStopPromise(getNativeBridge()?.stopCamera?.());
  }

  if (state.cameraStream) {
    applyCameraTorch(false).catch((error) => console.error(error));
    for (const track of state.cameraStream.getTracks()) {
      track.stop();
    }
  }

  state.cameraStream = null;
  state.cameraActive = false;
  state.nativeCameraActive = false;
  state.nativeCameraReady = false;
  state.cameraPendingCaptureCount = 0;
  state.cameraBurstInProgress = false;
  state.cameraPendingDrainScheduled = false;
  state.cameraForceOpenUntilStarted = Boolean(options.keepCameraMode);
  state.cameraTorchSupported = false;
  state.mobileSettingsOpen = Boolean(options.settings) && !options.keepCameraMode;
  if (options.keepCameraMode) {
    state.restoreCameraOnResume = true;
  }
  state.pendingCameraStopOptions = null;
  cameraPreview.srcObject = null;
  cameraShell.hidden = true;
  workspace.append(canvas);
  if (state.source === cameraPreview) {
    if (state.stillImage) {
      state.source = state.stillImage;
      state.sourceName = state.stillSourceName;
      state.sourceResolution = {
        width: state.stillImage.naturalWidth,
        height: state.stillImage.naturalHeight,
      };
      uploadSourceTexture(state.stillImage);
    } else {
      state.source = null;
    }
  }
  updateMobileCameraState();
  if (!options.settings && !options.skipGalleryLoad) {
    loadGalleryOnDemand().catch((error) => console.error(error));
  }

  if (state.source) {
    renderImage();
  } else {
    emptyState.style.display = "flex";
  }
}

// The native preview follows drags/slides through its own offset, so geometry must be measured as if the
// camera body were at rest; otherwise the slide transform is applied twice (rect shift + offset).
function untransformedRect(element) {
  const rect = element.getBoundingClientRect();
  if (!workspace.contains(element)) return rect;
  const transform = getComputedStyle(workspace).transform;
  if (!transform || transform === "none") return rect;
  const matrix = new DOMMatrixReadOnly(transform);
  return new DOMRect(rect.x - matrix.m41, rect.y - matrix.m42, rect.width, rect.height);
}

function getCameraPreviewViewportRect() {
  return getViewportRectFromDomRect(untransformedRect(cameraPreviewSlot));
}

function getCameraShellViewportRect() {
  const frame = document.querySelector(".camera-device-frame");
  return frame ? getViewportRectFromDomRect(untransformedRect(frame)) : getCameraPreviewViewportRect();
}

function getNativeCameraOverlayPath() {
  return "";
}

function getViewportRectFromDomRect(rect) {
  const scale = window.devicePixelRatio || 1;
  const viewportRect = {
    x: Math.round(rect.left * scale),
    y: Math.round(rect.top * scale),
    width: Math.round(rect.width * scale),
    height: Math.round(rect.height * scale),
  };
  const minSide = Math.round((adaptiveShellEnabled() ? 12 : 80) * scale);
  const viewportWidth = Math.round(window.innerWidth * scale);
  const viewportHeight = Math.round(window.innerHeight * scale);
  const valid = viewportRect.width >= minSide
    && viewportRect.height >= minSide
    && viewportRect.x > -viewportRect.width
    && viewportRect.y > -viewportRect.height
    && viewportRect.x < viewportWidth
    && viewportRect.y < viewportHeight;

  if (valid) {
    state.nativePreviewRectLastGood = viewportRect;
    return viewportRect;
  }

  debugEvent("native-preview-rect:ignored", viewportRect);
  return state.nativePreviewRectLastGood ?? {
    x: 0,
    y: 0,
    width: viewportWidth,
    height: viewportHeight,
  };
}

// Match the saved photo's shape, including presets that crop the 4:3 sensor.
function getLiveViewAspect() {
  if (state.quickVideo) return 1 / state.quickVideoAspect;
  if (state.videoMode) return 9 / 16;
  const selected = getStillAspectChoice(lookSelect.value);
  if (selected) return 1 / selected[1];
  try {
    const size = getStillPhotoSize(lookSelect.value, getCameraSaveMaxSide());
    const width = Number(size?.width), height = Number(size?.height);
    if (width > 0 && height > 0) return Math.min(width, height) / Math.max(width, height);
  } catch { /* fall back to the whole frame */ }
  return 0;
}

function scheduleNativePreviewRectUpdate() {
  const nativeBridge = getNativeBridge();
  if (!state.nativeCameraActive || !nativeBridge?.setPreviewRect || state.nativePreviewRectFrame) {
    return;
  }
  if (state.nativePreviewRectInFlight) {
    state.nativePreviewRectPending = true;
    return;
  }

  state.nativePreviewRectFrame = window.requestAnimationFrame(() => {
    state.nativePreviewRectFrame = 0;
    if (!state.nativeCameraActive || state.nativePreviewRectInFlight) {
      return;
    }
    // While the camera is parked behind the gallery its viewfinder is hidden, so the measured window
    // falls back to the whole screen. Keep the last real geometry; otherwise the first frame after
    // returning shows a full-screen preview squeezed into the small window.
    if (state.cameraGalleryDeferred || state.cameraGalleryTransitioning) {
      return;
    }

    state.nativePreviewRectInFlight = true;
    document.body.classList.toggle("roma-viewfinder", !state.videoMode && lookSelect.value === "camera-25");
    document.body.classList.toggle("square-viewfinder", !state.videoMode && isSquareStyle(lookSelect.value));
    const previewAspect = getLiveViewAspect();
    const edgeAligned = document.body.classList.contains("edge-viewfinder");
    let previewRect;
    if (edgeAligned) {
      const aspect = previewAspect || .75;
      const {innerWidth: width, innerHeight: height} = window;
      const full = fitStillViewfinder(width, height, aspect);
      let aperture = null;
      if (state.viewfinderQuiet) {
        // Quiet mode shows a small window, 1.2x the eyepiece size, but never larger than the full viewfinder.
        const compact = compactApertureSize(Math.min(width, height), Math.max(width, height), lookSelect.value, aspect);
        const fullShort = Math.min(full.width, full.height), fullLong = Math.max(full.width, full.height);
        const grow = Math.min(QUIET_VIEWFINDER_SCALE, fullShort / Math.min(compact.width, compact.height), fullLong / Math.max(compact.width, compact.height));
        aperture = {width: compact.width * grow, height: compact.height * grow};
      }
      const box = aperture ? fitStillViewfinder(width, height, aspect, aperture) : full;
      cameraShell.style.setProperty("--finder-width", `${box.width}px`);
      cameraShell.style.setProperty("--finder-height", `${box.height}px`);
      // Taps and swipes keep working over the whole area the full viewfinder covers.
      cameraShell.style.setProperty("--finder-hit-width", `${full.width}px`);
      cameraShell.style.setProperty("--finder-hit-height", `${full.height}px`);
      previewRect = getViewportRectFromDomRect(box);
      const choice = getStillAspectChoice(lookSelect.value);
      const label = choice?.[0] ?? (isSquareStyle(lookSelect.value) ? "1:1" : lookSelect.value === "camera-25" ? "2.39:1" : `${(1/aspect).toFixed(2)}:1`);
      viewfinderAspectButton.firstElementChild.textContent = label;
      const frameLocked = Boolean(frameAspectLock());
      viewfinderAspectButton.disabled = !choice || frameLocked || state.quickVideo || doubleExposureAspectLocked();
      viewfinderAspectButton.setAttribute("aria-label", `Photo aspect ratio: ${label}${choice && !frameLocked ? ". Tap to change." : frameLocked ? ". Locked to the frame." : ". Locked by this camera."}`);
    }
    nativeBridge.setPreviewRect({
      squarePreview: !state.videoMode && isSquareStyle(lookSelect.value),
      previewAspect,
      edgeAligned,
      videoPreview: state.videoMode,
      previewRect: previewRect ?? getCameraPreviewViewportRect(),
      shellRect: getCameraShellViewportRect(),
      overlayPath: getNativeCameraOverlayPath(),
    })
      .catch((error) => {
        console.error(error);
        debugEvent("native-preview-rect:error", { message: error?.message ?? String(error) });
      })
      .finally(() => {
        state.nativePreviewRectInFlight = false;
        if (state.nativePreviewRectPending) {
          state.nativePreviewRectPending = false;
          scheduleNativePreviewRectUpdate();
        }
      });
  });
}

function resyncNativeCameraPreview(reason = "unknown") {
  if (!state.nativeCameraActive) {
    return;
  }

  debugEvent("native-preview:resync", {
    reason,
    cropFactor: getCameraCropFactor(),
    visible: document.visibilityState,
  });

  getNativeBridge()?.setCropFactor?.({ factor: getCameraCropFactor() }).catch((error) => {
    console.error(error);
    debugEvent("native-preview-crop:error", { message: error?.message ?? String(error), reason });
  });
  scheduleNativePreviewOffsetUpdate(state.nativePreviewOffsetY || 0);
  scheduleNativePreviewRectUpdate();
}

function scheduleNativePreviewOffsetUpdate(y = 0, x = 0) {
  const nativeBridge = getNativeBridge();
  if (!state.nativeCameraActive || !nativeBridge?.setPreviewOffset) {
    return;
  }
  state.nativePreviewOffsetY = Math.round(Number(y || 0) * 2) / 2;
  state.nativePreviewOffsetX = Math.round(Number(x || 0) * 2) / 2;
  if (state.nativePreviewOffsetFrame) {
    return;
  }

  state.nativePreviewOffsetFrame = window.requestAnimationFrame(() => {
    state.nativePreviewOffsetFrame = 0;
    if (!state.nativeCameraActive) {
      return;
    }
    if (state.nativePreviewOffsetInFlight) {
      return;
    }
    const nextY = state.nativePreviewOffsetY;
    const nextX=state.nativePreviewOffsetX;
    if (state.previewSnapshot) return; // the still moves with the page; the covered preview waits
    // A native slide is already heading here; a direct jump would cancel it mid-way.
    const slide = state.nativePreviewSlide;
    if (slide && performance.now() < slide.until && Math.abs(slide.y - nextY) < 0.5 && Math.abs(slide.x - nextX) < 0.5) {
      state.nativePreviewOffsetSentY = nextY;
      state.nativePreviewOffsetSentX = nextX;
      return;
    }
    if (state.nativePreviewOffsetSentY !== null && Math.abs(state.nativePreviewOffsetSentY - nextY) < 0.5 && Math.abs((state.nativePreviewOffsetSentX||0)-nextX)<.5) {
      return;
    }
    state.nativePreviewOffsetInFlight = true;
    nativeBridge.setPreviewOffset({ y: nextY, x:nextX })
      .catch((error) => {
        console.error(error);
        debugEvent("native-preview-offset:error", { message: error?.message ?? String(error) });
      })
      .finally(() => {
        state.nativePreviewOffsetSentY = nextY;
        state.nativePreviewOffsetSentX = nextX;
        state.nativePreviewOffsetInFlight = false;
        if (state.nativePreviewOffsetY !== nextY || state.nativePreviewOffsetX!==nextX) {
          scheduleNativePreviewOffsetUpdate(state.nativePreviewOffsetY,state.nativePreviewOffsetX);
        }
      });
  });
}

function resetNativePreviewOffsetNow() {
  cancelNativePreviewOffsetAnimation();
  hidePreviewSnapshot();
  state.nativePreviewSlide = null;
  if (state.nativePreviewOffsetFrame) {
    window.cancelAnimationFrame(state.nativePreviewOffsetFrame);
    state.nativePreviewOffsetFrame = 0;
  }
  state.nativePreviewOffsetY = 0;
  state.nativePreviewOffsetX = 0;state.nativePreviewOffsetSentX=null;
  state.nativePreviewOffsetSentY = null;
  if (!state.nativeCameraActive) {
    return;
  }
  getNativeBridge()?.setPreviewOffset?.({ y: 0 }).catch((error) => {
    console.error(error);
    debugEvent("native-preview-offset:reset-error", { message: error?.message ?? String(error) });
  });
}

function cancelNativePreviewOffsetAnimation() {
  if (!state.nativePreviewOffsetAnimationFrame) {
    return;
  }
  window.cancelAnimationFrame(state.nativePreviewOffsetAnimationFrame);
  state.nativePreviewOffsetAnimationFrame = 0;
}

// --- Viewfinder snapshot -------------------------------------------------------------------------------
// The native preview sits behind the page and shows through the viewfinder window. While the camera body
// is dragged or slides away, a still of the preview is shown inside the window instead, so it moves with
// the body by construction; the live preview is only repositioned while covered.
let previewSnapshotImage = null;
let previewSnapshotRequest = null;
let previewSnapshotReadyAt = 0;

function isPreviewSnapshotFresh() {
  return Boolean(previewSnapshotImage?.src) && performance.now() - previewSnapshotReadyAt < PREVIEW_SNAPSHOT_MAX_AGE_MS;
}

function getPreviewSnapshotImage() {
  if (!previewSnapshotImage) {
    previewSnapshotImage = document.createElement("img");
    previewSnapshotImage.className = "camera-preview-snapshot";
    previewSnapshotImage.alt = "";
    previewSnapshotImage.decoding = "async";
    previewSnapshotImage.hidden = true;
  }
  if (previewSnapshotImage.parentElement !== cameraPreviewSlot) cameraPreviewSlot.append(previewSnapshotImage);
  return previewSnapshotImage;
}

function requestPreviewSnapshot() {
  const nativeBridge = getNativeBridge();
  if (!state.nativeCameraActive || !state.nativeCameraReady || !nativeBridge?.previewSnapshot) return Promise.resolve(false);
  if (previewSnapshotRequest) return previewSnapshotRequest;
  const slot = cameraPreviewSlot.getBoundingClientRect();
  const maxSide = Math.round(Math.max(slot.width, slot.height) * (window.devicePixelRatio || 1));
  previewSnapshotRequest = nativeBridge.previewSnapshot({ maxSide: Math.max(64, maxSide) })
    .then(async (result) => {
      if (!result?.fileUrl) return false;
      const image = getPreviewSnapshotImage();
      image.src = `${getGalleryFileUrl(result.fileUrl)}?t=${result.at || Date.now()}`;
      await image.decode();
      previewSnapshotReadyAt = performance.now();
      return true;
    })
    .catch((error) => {
      debugEvent("native-preview-snapshot:error", { message: error?.message ?? String(error) });
      return false;
    })
    .finally(() => { previewSnapshotRequest = null; });
  return previewSnapshotRequest;
}

function showPreviewSnapshot() {
  if (!previewSnapshotImage?.src || state.previewSnapshot) return Boolean(state.previewSnapshot);
  previewSnapshotImage.hidden = false;
  document.body.classList.add("preview-snapshot-shown");
  state.previewSnapshot = { shownAt: performance.now(), settleTimer: 0, token: 0 };
  return true;
}

function hidePreviewSnapshot() {
  if (!state.previewSnapshot) return;
  window.clearTimeout(state.previewSnapshot.settleTimer);
  state.previewSnapshot = null;
  document.body.classList.remove("preview-snapshot-shown");
  if (previewSnapshotImage) previewSnapshotImage.hidden = true;
}

// Moves the covered live preview straight to its target once the page animation has finished,
// then lifts the snapshot when the preview is back in its window.
function settleNativePreviewUnderSnapshot(targetY, durationMs) {
  const snapshot = state.previewSnapshot;
  window.clearTimeout(snapshot.settleTimer);
  const token = ++snapshot.token;
  state.nativePreviewOffsetY = Math.round(Number(targetY || 0) * 2) / 2;
  state.nativePreviewOffsetX = 0;
  snapshot.settleTimer = window.setTimeout(() => {
    if (state.previewSnapshot !== snapshot || snapshot.token !== token) return;
    const nativeBridge = getNativeBridge();
    state.nativePreviewSlide = null;
    state.nativePreviewOffsetSentY = state.nativePreviewOffsetY;
    state.nativePreviewOffsetSentX = 0;
    Promise.resolve(nativeBridge?.setPreviewOffset?.({ x: 0, y: state.nativePreviewOffsetY }))
      .catch((error) => console.error(error))
      .finally(() => {
        // Give the native view a frame to land before uncovering it.
        window.requestAnimationFrame(() => window.requestAnimationFrame(() => {
          if (state.previewSnapshot === snapshot && snapshot.token === token) hidePreviewSnapshot();
        }));
      });
  }, Math.max(0, durationMs) + 20);
}

// CSS "ease" and the camera<->gallery slide curve, as cubic-bezier control points.
const SLIDE_EASE = [0.25, 0.1, 0.25, 1];
const CAMERA_GALLERY_EASE = [0.2, 0.8, 0.2, 1];

function animateNativePreviewOffsetTo(targetY = 0, durationMs = 220, easing = SLIDE_EASE) {
  cancelNativePreviewOffsetAnimation();
  if (state.previewSnapshot && state.nativeCameraActive) {
    settleNativePreviewUnderSnapshot(targetY, durationMs);
    return;
  }
  const nativeBridge = getNativeBridge();
  if (state.nativeCameraActive && nativeBridge?.animatePreviewOffset) {
    // One native animation with the page's duration and curve keeps the live preview locked to the
    // camera body; per-frame bridge updates arrived a frame or two late and left a gap in the window.
    if (state.nativePreviewOffsetFrame) {
      window.cancelAnimationFrame(state.nativePreviewOffsetFrame);
      state.nativePreviewOffsetFrame = 0;
    }
    state.nativePreviewOffsetY = Math.round(Number(targetY || 0) * 2) / 2;
    state.nativePreviewOffsetX = 0;
    state.nativePreviewOffsetSentY = state.nativePreviewOffsetY;
    state.nativePreviewOffsetSentX = 0;
    state.nativePreviewSlide = {x: 0, y: state.nativePreviewOffsetY,
      until: performance.now() + NATIVE_PREVIEW_SLIDE_DELAY_MS + Math.max(1, durationMs) + 50};
    nativeBridge.animatePreviewOffset({ x: 0, y: state.nativePreviewOffsetY, durationMs: Math.max(1, durationMs),
      delayMs: NATIVE_PREVIEW_SLIDE_DELAY_MS, easing }).catch((error) => {
      console.error(error);
      debugEvent("native-preview-offset:animate-error", { message: error?.message ?? String(error) });
    });
    return;
  }
  const startY = state.nativePreviewOffsetY || 0;
  const startX=state.nativePreviewOffsetX||0;
  const startedAt = performance.now();
  const duration = Math.max(1, durationMs);

  const step = (now) => {
    const progress = Math.min(1, (now - startedAt) / duration);
    const eased = 1 - Math.pow(1 - progress, 3);
    const y = startY + (targetY - startY) * eased;
    scheduleNativePreviewOffsetUpdate(y,startX*(1-eased));
    if (progress < 1) {
      state.nativePreviewOffsetAnimationFrame = window.requestAnimationFrame(step);
      return;
    }
    state.nativePreviewOffsetAnimationFrame = 0;
    scheduleNativePreviewOffsetUpdate(targetY);
  };

  state.nativePreviewOffsetAnimationFrame = window.requestAnimationFrame(step);
}

function waitForNextPaint() {
  return new Promise((resolve) => {
    window.requestAnimationFrame(() => window.requestAnimationFrame(resolve));
  });
}

function startLiveCameraRender() {
  stopLiveCameraRender();
  state.lastLiveRenderAt = 0;
  state.cameraAnimationFrame = window.requestAnimationFrame(renderLiveCameraFrame);
}

function stopLiveCameraRender() {
  if (state.cameraAnimationFrame) {
    window.cancelAnimationFrame(state.cameraAnimationFrame);
    state.cameraAnimationFrame = 0;
  }
}

async function renderLiveCameraFrame() {
  const frameStartedAt = performance.now();
  state.cameraAnimationFrame = 0;

  if (!state.cameraActive || state.nativeCameraActive || state.webglContextLost) {
    return;
  }

  const minFrameInterval = state.cameraSaveProcessing
    ? CAMERA_PREVIEW_SAVE_MIN_FRAME_INTERVAL_MS
    : CAMERA_PREVIEW_MIN_FRAME_INTERVAL_MS;
  if (frameStartedAt - state.lastLiveRenderAt < minFrameInterval) {
    state.cameraAnimationFrame = window.requestAnimationFrame(renderLiveCameraFrame);
    return;
  }
  state.lastLiveRenderAt = frameStartedAt;

  if (cameraPreview.readyState >= HTMLMediaElement.HAVE_CURRENT_DATA && cameraPreview.videoWidth && cameraPreview.videoHeight) {
    try {
      if (state.randomCameraEnabled) {
        state.debug.liveFrameCount += 1;
        state.debug.lastLiveFrameMs = 0;
        state.cameraAnimationFrame = window.requestAnimationFrame(renderLiveCameraFrame);
        return;
      }
      await ensureLutTexture(lookSelect.value);
      if (!state.cameraActive) {
        return;
      }
      state.source = cameraPreview;
      state.sourceName = "mobile-live-preview";
      state.sourceResolution = {
        width: cameraPreview.videoWidth,
        height: cameraPreview.videoHeight,
      };
      renderLiveCameraFrameNow();
      const frameMs = performance.now() - frameStartedAt;
      state.debug.liveFrameCount += 1;
      state.debug.liveFrameTotalMs += frameMs;
      state.debug.lastLiveFrameMs = frameMs;
      state.debug.maxLiveFrameMs = Math.max(state.debug.maxLiveFrameMs, frameMs);
      if (state.debug.liveFrameCount % 60 === 0) {
        persistDebugHistory();
      }
    } catch (error) {
      console.error(error);
      setStatus("Failed to render live camera preview.");
    }
  }

  if (state.cameraActive) {
    state.cameraAnimationFrame = window.requestAnimationFrame(renderLiveCameraFrame);
  }
}

function renderLiveCameraFrameNow() {
  if (state.webglContextLost || state.randomCameraEnabled) {
    return;
  }
  const targetSize = getMobileCaptureCanvasSize(cameraPreview.videoWidth, cameraPreview.videoHeight);
  fitCanvasToSize(targetSize.width, targetSize.height, CAMERA_PREVIEW_MAX_SIDE);
  uploadSourceTexturePixels(createCameraPreviewTextureSource() ?? cameraPreview);
  renderImage({ livePreview: true });
}

function renderNativeCameraPlaceholder() {
  const size = state.nativeCameraPreviewSize;
  fitCanvasToSize(size.width, size.height, CAMERA_PREVIEW_MAX_SIDE);
  state.cameraPreviewCanvas.width = canvas.width;
  state.cameraPreviewCanvas.height = canvas.height;
  const context = state.cameraPreviewContext ?? state.cameraPreviewCanvas.getContext("2d");
  if (context) {
    state.cameraPreviewContext = context;
    context.fillStyle = "#111";
    context.fillRect(0, 0, state.cameraPreviewCanvas.width, state.cameraPreviewCanvas.height);
    uploadSourceTexturePixels(state.cameraPreviewCanvas);
  }
  renderImage({ livePreview: true });
}

async function captureCameraFrame() {
  if (!state.cameraActive || !cameraPreview.videoWidth || !cameraPreview.videoHeight) {
    return;
  }

  const captureCanvas = document.createElement("canvas");
  const width = cameraPreview.videoWidth;
  const height = cameraPreview.videoHeight;
  captureCanvas.width = width;
  captureCanvas.height = height;
  const context = captureCanvas.getContext("2d");

  if (!context) {
    setStatus("Failed to capture the camera frame.");
    return;
  }

  context.drawImage(cameraPreview, 0, 0, width, height);
  const blob = await new Promise((resolve) => captureCanvas.toBlob(resolve, "image/jpeg", JPEG_EXPORT_QUALITY));
  if (!blob) {
    setStatus("Failed to capture the camera frame.");
    return;
  }

  await loadBlob(blob, `mobile-capture-${Date.now()}.jpg`);
  stopCamera();
}

async function saveCurrentCameraFrame() {
  if (!state.cameraActive || canvas.style.display === "none") {
    return false;
  }

  const startedAt = performance.now();
  quickCameraSettings?.close();
  state.cameraCaptureInProgress = true;
  state.cameraLastShotAt = startedAt;
  const acquisitionId = ++state.cameraAcquisitionSequence;
  const shotRollId=readFilmRoll(localStorage)?.id;
  let counterPreviewed = false;
  const previewCounter = () => {
    if (counterPreviewed) return;
    counterPreviewed = true;
    document.dispatchEvent(new CustomEvent('kono:film-counter-exposure', {
      detail: {id: acquisitionId, rollId: shotRollId, remaining: Math.max(0, (readFilmRoll(localStorage)?.remaining ?? 0) - 1)},
    }));
  };
  document.addEventListener('kono:photo-exposed', previewCounter);
  // Speed mode, JPG only: free the shutter as soon as this frame is exposed, not once its file is written, so the
  // next request overlaps the save (CameraX queues the captures). RAW keeps the durable gate: overlapped RAW+JPEG
  // requests were silently dropped by CameraX 1.6 (8 of 10 never got a file in testing).
  const speedRelease = () => releaseAcquisition();
  if (state.holdDevelopment && state.nativeCameraActive && (state.photoFormat === "jpeg" || speedBufferActive())) document.addEventListener('kono:photo-exposed', speedRelease, {once: true});
  updateMobileCameraState();
  primeGalleryDuringCapture("camera-capture");
  let acquisitionReleased = false;
  const releaseAcquisition = event => {
    if (event?.captureId) commitFilmShot(event.captureId, shotRollId);
    if (acquisitionReleased) return;
    acquisitionReleased = true;
    document.removeEventListener('kono:photo-exposed', previewCounter);
    document.removeEventListener('kono:photo-exposed', speedRelease);
    if (state.cameraAcquisitionSequence === acquisitionId) finishCameraAcquisition();
  };
  try {
    const shotFilterFilename = await resolveShotFilterFilename();

    const selected = state.filterMap.get(shotFilterFilename);
    rerollOverlaySelections();
    if (state.nativeCameraActive) {
      const nativeResult = await captureAndSaveNativePhotoStack(shotFilterFilename, selected, releaseAcquisition);
      if (nativeResult?.failedComplexLayout || nativeResult?.failedNativeCapture) {
        return false;
      }
      if (nativeResult?.held) {
        // Speed shooting: the shot is journalled natively and develops later (on USB or when hold is turned off).
        commitFilmShot(nativeResult.captureId, shotRollId);
        state.heldShotsWaiting = Number(nativeResult.waiting) || 0;
        updateHoldDevelopmentUi();
        setStatus(`Held shot. ${state.heldShotsWaiting} waiting to develop.`);
        return true;
      }
      if (nativeResult?.item) {
        commitFilmShot(nativeResult.item.captureId || nativeResult.item.filename || nativeResult.item.id,shotRollId);
        if (!nativeResult.galleryInserted) {
          insertGalleryItemAtFront(nativeResult.item);
          requestGalleryRender("native-capture-insert");
        }
        state.debug.captureCount += 1;
        state.debug.lastCaptureMs = performance.now() - startedAt;
        state.debug.lastCaptureBytes = 0;
        debugEvent("capture", {
          camera: selected?.name ?? shotFilterFilename,
          native: true,
          mode: nativeResult.mode,
          ms: Math.round(state.debug.lastCaptureMs),
        });
        setStatus(
          nativeResult.doubleExposureError ? "Second shot saved. Retrying the combined photo."
            : nativeResult.item.processing && nativeResult.item.processingLabel ? nativeResult.item.processingLabel
            : nativeResult.photosSavePending
            ? `Saved ${selected?.name ?? "camera"} shot with ${nativeResult.mode} to local gallery. Exporting to Photos in background.`
            : nativeResult.nativeSaved
              ? `Saved ${selected?.name ?? "camera"} shot with ${nativeResult.mode} to Photos and local gallery.`
            : `Saved ${selected?.name ?? "camera"} shot with ${nativeResult.mode} to local gallery.`
        );
        return true;
      }
    }

    const rawCapture = state.nativeCameraActive ? await captureNativeCameraBlob() : await captureWebCameraBlobWithFlash();
    let rawBlob = rawCapture?.blob ?? rawCapture;
    const captureOrientation = rawCapture?.orientation ?? "portrait";
    if (!rawBlob) {
      setStatus("Failed to save the camera frame.");
      return false;
    }
    if (state.nativeCameraActive && isComplexNomoLayoutCamera(selected)) {
      rawBlob = await resizeBlobForMaxSide(rawBlob, HEAVY_CAMERA_SAVE_MAX_SIDE);
    }

    const filename = `analoguecam-${selected?.filename ?? "camera"}-${Date.now()}.jpg`;
    const queued = enqueueCameraSave({
      rawBlob,
      filename,
      filterFilename: shotFilterFilename,
      cameraName: selected?.name ?? "camera",
      intensity: intensitySlider.value,
      effects: captureEffectsState(state.effects),
      overlaySelections: cloneOverlaySelections(state.overlaySelections),
      captureOrientation,
      halfSizeSave: state.halfSizeSave,
      highestQuality: captureQualityForZoom(state.highestQuality,state.cameraCropModeIndex,state.highQualityZoom), fullResolution: state.fullResolution,
      singleUseLabEnabled: state.singleUseLabEnabled,
      enqueuedAt: performance.now(),
      focusSoftnessEnabled: captureFocusSoftnessEnabled(),
      focusSoftnessPercent: getCameraFocusSoftnessPercent(),
      darkGrainEnabled:state.darkGrainEnabled,
    });
    if (!queued) {
      const nativeSaved = await saveBlobToNativePhotoLibrary(rawBlob, filename);
      if(nativeSaved)commitFilmShot(filename,shotRollId);
      setStatus(nativeSaved
        ? "The processing queue was full, so the raw frame was saved to Photos."
        : "The processing queue filled before this frame could be saved.");
      return nativeSaved;
    }
    state.debug.captureCount += 1;
    state.debug.lastCaptureMs = performance.now() - startedAt;
    state.debug.lastCaptureBytes = rawBlob.size ?? 0;
    commitFilmShot(filename,shotRollId);
    debugEvent("capture", {
      camera: selected?.name ?? shotFilterFilename,
      native: state.nativeCameraActive,
      orientation: captureOrientation,
      ms: Math.round(state.debug.lastCaptureMs),
      bytes: state.debug.lastCaptureBytes,
    });
    setStatus(`Captured ${selected?.name ?? "camera"} frame. Processing save in background.`);
    return true;
  } finally {
    releaseAcquisition();
    document.dispatchEvent(new CustomEvent('kono:film-counter-settled', {detail: {id: acquisitionId}}));
  }
}

function finishCameraAcquisition() {
    state.cameraCaptureInProgress = false;
    if (!state.cameraPendingCaptureCount) state.cameraBurstInProgress = false;
    const pendingStopOptions = state.pendingCameraStopOptions;
    if (pendingStopOptions && state.cameraPendingCaptureCount > 0
        && state.cameraActive && document.visibilityState === "visible"
        && !state.cameraGalleryDeferred) {
      updateMobileCameraState();
      drainPendingCameraCaptures();
      return;
    }
    state.pendingCameraStopOptions = null;
    updateMobileCameraState();
    if (pendingStopOptions?.deferredGallery && state.cameraActive) {
    window.setTimeout(() => openGalleryFromCamera({ ...pendingStopOptions, force: true }), 0);
    } else if (pendingStopOptions?.animateToGallery && state.cameraActive) {
      window.setTimeout(() => openGalleryFromCamera({ ...pendingStopOptions, force: true }), 0);
    } else if (pendingStopOptions && state.cameraActive) {
      window.setTimeout(() => stopCamera({ ...pendingStopOptions, force: true }), 0);
    } else {
      drainPendingCameraCaptures();
    }
}

function requestCameraCapture(options = {}) {
  state.lastShutterAt = Date.now();
  if (state.cameraBurstInProgress) return false;
  if (state.exposureDrag) {
    finishExposureDrag(true);
    cameraNavigation?.cancel();
  }
  if(state.videoMode || state.quickVideo){handleVideoGesture(false).catch(console.error);return true;}
  if(doubleExposure?.enabled() && (state.cameraCaptureInProgress || !doubleExposure.ready())){
    setStatus("Finishing the last exposure…");return false;
  }
  if (state.gifCaptureInProgress || state.videoCaptureInProgress) {
    debugEvent("capture:ignored", {
      source: options.source ?? "button",
      reason: state.videoCaptureInProgress ? "video-capture" : "gif-capture",
    });
    setStatus(state.videoCaptureInProgress ? "Recording video. Release shutter to stop." : "Recording GIF. Wait for it to finish.");
    return false;
  }

  if (state.cameraGalleryDeferred) {
    debugEvent("capture:ignored", {
      source: options.source ?? "button",
      reason: "gallery-warm",
    });
    return false;
  }

  if (!state.cameraActive) {
    captureCameraFrame().catch((error) => {
      console.error(error);
      setStatus("Failed to capture the camera frame.");
    });
    return false;
  }

  if (isCameraSaveBackpressured()) {
    debugEvent("capture:save-backpressure", {
      source: options.source ?? "button",
      queued: state.cameraSaveQueue.length,
      bytes: getCameraSaveBacklogBytes(),
    });
    setStatus("Camera save queue is full. Wait for the current photos to finish processing.");
    return false;
  }

  const burstSize = state.viewfinderExpanded && canUseBurst() && options.source !== "focus-long-press" ? state.cameraBurstSize : 0;
  if (burstSize) {
    if (state.cameraCaptureInProgress || state.cameraPendingCaptureCount
      || state.nativePhotoDevelopments.size + burstSize > MAX_NATIVE_CAPTURE_QUEUE_ITEMS) {
      setStatus("Wait for the current shots before starting a burst.");
      return false;
    }
    state.cameraBurstInProgress = true;
    state.cameraPendingCaptureCount = burstSize - 1;
    debugEvent("capture:burst-start", {count: burstSize});
  } else if (state.cameraCaptureInProgress || state.cameraPendingCaptureCount > 0) {
    if (state.cameraPendingCaptureCount >= MAX_PENDING_SHUTTER_CAPTURES) {
      debugEvent("capture:queue-full", {
        source: options.source ?? "button",
        pending: state.cameraPendingCaptureCount,
      });
      setStatus("Still saving. Wait a moment before shooting more.");
      return false;
    }
    state.cameraPendingCaptureCount += 1;
    debugEvent("capture:queued", {
      source: options.source ?? "button",
      pending: state.cameraPendingCaptureCount,
    });
    setStatus(`Queued shot ${state.cameraPendingCaptureCount}.`);
    updateMobileCameraState();
    drainPendingCameraCaptures();
    return true;
  }

  vibrateStillCaptureRequest();
  saveCurrentCameraFrame().catch((error) => {
    console.error(error);
    setStatus("Failed to capture the camera frame.");
    drainPendingCameraCaptures();
  });
  return true;
}

function drainPendingCameraCaptures() {
  if (
    !state.cameraActive ||
    document.visibilityState !== "visible" ||
    state.cameraGalleryDeferred ||
    isCameraSaveBackpressured() ||
    state.cameraCaptureInProgress ||
    state.cameraPendingCaptureCount <= 0 ||
    state.cameraPendingDrainScheduled
  ) {
    updateMobileCameraState();
    return;
  }
  state.cameraPendingDrainScheduled = true;
  debugEvent("capture:queued-drain-scheduled", { pending: state.cameraPendingCaptureCount });
  const next = () => {
    state.cameraPendingDrainScheduled = false;
    if (!state.cameraActive || document.visibilityState !== "visible" || state.cameraGalleryDeferred) {
      debugEvent("capture:queued-cancelled", {
        reason: "camera-inactive",
        pending: state.cameraPendingCaptureCount,
      });
      updateMobileCameraState();
      return;
    }
    if (state.cameraCaptureInProgress || isCameraSaveBackpressured()) {
      drainPendingCameraCaptures();
      return;
    }
    if (state.cameraPendingCaptureCount <= 0) {
      updateMobileCameraState();
      return;
    }
    state.cameraPendingCaptureCount -= 1;
    debugEvent("capture:queued-start", { pending: state.cameraPendingCaptureCount });
    if (!state.cameraBurstInProgress) updateMobileCameraState();
    vibrateStillCaptureRequest();
    saveCurrentCameraFrame().then((saved) => {
      if (!saved) {
        debugEvent("capture:queued-not-saved", { pending: state.cameraPendingCaptureCount });
      }
    }).catch((error) => {
      console.error(error);
      setStatus("Failed to capture queued camera frame.");
      drainPendingCameraCaptures();
    });
  };
  if (state.cameraBurstInProgress) queueMicrotask(next);
  else {
    window.setTimeout(next, getNativePlatform() === "android" ? 0 : 120);
    updateMobileCameraState();
  }
}

function canUseBurst() {
  return state.nativeCameraReady && getNativePlatform() === "android" && !state.videoMode && !state.quickVideo && !doubleExposure?.enabled();
}

// One-button video from the left rail: start here, tap the viewfinder to pause/resume, press again to stop.
// Stays in the photo screen (no video mode): same framing and aspect, zoom still works.
async function startQuickVideo() {
  if (state.quickVideo || state.videoMode || state.videoCaptureInProgress || state.videoCommandPending
    || state.cameraCaptureInProgress || state.cameraBurstInProgress || state.cameraPendingCaptureCount > 0
    || state.cameraSwitching || state.focusCaptureInProgress || !state.nativeCameraReady || state.cameraGalleryDeferred) return false;
  if (doubleExposureAspectLocked()) { setStatus("Finish or discard the double exposure first."); return false; }
  if (state.exposureDrag) {
    finishExposureDrag(true);
    cameraNavigation?.cancel();
  }
  const preview = getLiveViewAspect();
  state.quickVideoAspect = preview > 0 ? Math.max(preview, 1 / preview) : 4 / 3;
  state.quickVideo = true;
  syncQuickVideoUi();
  const started = await startNativeVideoRecording();
  if (!started) {
    state.quickVideo = false;
    syncQuickVideoUi();
  }
  return started;
}

async function stopQuickVideo() {
  if (!state.quickVideo) return;
  try {
    await stopNativeVideoRecording("quick-video-button");
  } finally {
    state.quickVideo = false;
    syncQuickVideoUi();
    scheduleNativePreviewRectUpdate();
  }
}

function syncQuickVideoUi() {
  document.body.classList.toggle("quick-video-active", Boolean(state.quickVideo));
  if (viewfinderVideoButton) {
    viewfinderVideoButton.setAttribute("aria-pressed", String(Boolean(state.quickVideo)));
    viewfinderVideoButton.setAttribute("aria-label", state.quickVideo ? "Stop video" : "Record video");
  }
  viewfinderAspectButton.disabled = Boolean(state.quickVideo) || doubleExposureAspectLocked() || (!getStillAspectChoice(lookSelect.value) || Boolean(frameAspectLock()));
  syncBurstButton();
  updateMobileCameraState();
  doubleExposure?.layout();
}

function syncQualityButton() {
  if (!viewfinderQualityButton) return;
  const format = state.photoFormat;
  const next = PHOTO_FORMATS[(PHOTO_FORMATS.indexOf(format) + 1) % PHOTO_FORMATS.length];
  viewfinderQualityButton.querySelector("strong").textContent = PHOTO_FORMAT_LABELS[format];
  viewfinderQualityButton.setAttribute("aria-pressed", String(format !== "jpeg"));
  viewfinderQualityButton.setAttribute("aria-label", `Photo format ${PHOTO_FORMAT_NAMES[format]}. Tap for ${PHOTO_FORMAT_NAMES[next]}.`);
  viewfinderQualityButton.disabled = Boolean(state.cameraCaptureInProgress || state.cameraBurstInProgress);
}

function syncBurstButton() {
  syncQualityButton();
  const size = state.cameraBurstSize;
  const next = BURST_COUNTS[(BURST_COUNTS.indexOf(size) + 1) % BURST_COUNTS.length];
  viewfinderBurstButton.querySelector("strong").textContent = size || "Off";
  viewfinderBurstButton.setAttribute("aria-pressed", String(Boolean(size)));
  viewfinderBurstButton.setAttribute("aria-label", `Burst ${size ? `${size} shots` : "off"}. Tap ${next ? `for ${next} shots` : "to turn off"}.`);
  viewfinderBurstButton.disabled = !canUseBurst() || state.cameraCaptureInProgress || state.cameraBurstInProgress;
}

async function resolveShotFilterFilename() {
  if(lookSelect.value===DOUBLE_EXPOSURE_CAMERA)return exposureCamera(lookSelect.value,doubleExposure?.pending());
  if (!state.randomCameraEnabled || doubleExposure?.enabled()) {
    return lookSelect.value;
  }

  const preview = state.nextRandomCamera && state.filterMap.get(state.nextRandomCamera);
  state.nextRandomCamera = null;
  const realFilters = state.filters.filter((filter) => filter.filename && state.filterMap.has(filter.filename));
  const selected = preview ?? realFilters[Math.floor(Math.random() * realFilters.length)] ?? realFilters[0];
  schedulePreviewLook(); // shows the next shot's camera
  if (!selected) {
    return lookSelect.value;
  }
  await selectFilter(selected.filename, {
    keepRandomMode: true,
    skipPreviewWork: state.nativeCameraActive,
    skipStatus: state.nativeCameraActive,
  });
  return selected.filename;
}

async function captureWebCameraBlobWithFlash() {
  const flashSession = await prepareCaptureFlash();
  try {
    return await captureRawCameraBlob();
  } finally {
    await finishCaptureFlash(flashSession);
  }
}

async function captureNativeCameraBlob() {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.capturePhoto) {
    return null;
  }

  const result = await nativeBridge.capturePhoto({
    highestQuality: captureQualityForZoom(state.highestQuality,state.cameraCropModeIndex,state.highQualityZoom), fullResolution: state.fullResolution,
    defocus:false,focusDistance:state.focusDistance,
    flashEnabled: state.cameraFlashEnabled,
    facingMode: state.cameraFacingMode,
  });
  if (!result?.dataUrl) {
    return null;
  }
  const blob = await dataUrlToBlob(result.dataUrl);
  const croppedBlob = await cropNativeCameraBlob(blob, result.orientation);
  return {
    blob: croppedBlob,
    orientation: result.orientation ?? "portrait",
  };
}

async function captureAndSaveNativePhotoStack(filterFilename, selectedFilter, onDurable = () => {}) {
  const nativeBridge = getNativeBridge();
  const filter = state.filterMap.get(filterFilename);
  const pair = Boolean(doubleExposure?.enabled());
  if (
    !pair && state.nativeCameraActive
    && isComplexNomoLayoutCamera(filter)
    && (getNativePlatform() !== "android" || isAndroidNativeSimpleLayoutCamera(filter))
  ) {
    return captureAndSaveNativeSimplePhotoStack(filterFilename, selectedFilter, onDurable);
  }
  if (!nativeBridge?.captureAndSavePhotoStack || (!pair && !isNativeFinalStackSaveEligible(filterFilename, state.effects))) {
    return null;
  }

  let nativeCaptureStarted = false;
  try {
    const lutBytes = await ensureLutBytes(filterFilename);
    if (!lutBytes) {
      if(pair)throw new Error("Camera profile is unavailable for this exposure");
      return null;
    }

    const nativeMaxSide = isComplexNomoLayoutCamera(filter) && !state.fullResolution
      ? Math.min(getCameraSaveMaxSide(), HEAVY_CAMERA_SAVE_MAX_SIDE)
      : getCameraSaveMaxSide();
    const outputSize = getStillPhotoSize(filterFilename, nativeMaxSide);
    const isBnWFamily = selectedFilter?.groupFilename === "BNW";
    const filename = `analoguecam-${selectedFilter?.filename ?? "camera"}-${Date.now()}.jpg`;
    nativeCaptureStarted = true;
    const result = await captureNativePhotoStackRequest(nativeBridge, {
      shutterAt: state.lastShutterAt || 0, highestQuality: captureQualityForZoom(state.highestQuality,state.cameraCropModeIndex,state.highQualityZoom), fullResolution: state.fullResolution, raw: state.photoFormat !== "jpeg", rawKeepJpeg: state.photoFormat === "both", standingFocus: standingFocusMode(),
      defocus:false,focusDistance:state.focusDistance,
      lutBase64: getCaptureLutBase64(filterFilename, lutBytes),
      filename,
      cameraName: selectedFilter?.name ?? "camera",
      intensity: isBnWFamily ? 1 : Number(intensitySlider.value) / 100,
      width: outputSize.width,
      height: outputSize.height,
      cropFactor: getCameraCropFactor(),
      mirrored: state.cameraFacingMode === "user",
      filter: makeNativeStackFilterPayload(filter,lookSelect.value===DOUBLE_EXPOSURE_CAMERA?false:state.singleUseLabEnabled),
      effects: captureEffectsState(lookSelect.value===DOUBLE_EXPOSURE_CAMERA ? getFilterDefaultEffects(filterFilename) : state.effects),
      overlaySelections: cloneOverlaySelections(state.overlaySelections ?? {}),
    }, onDurable);

    if (result?.held) return result;
    if (!result?.item) {
      return null;
    }

    const item = result.item;
    item.width = Number(item.width) || Number(result.width) || null;
    item.height = Number(item.height) || Number(result.height) || null;
    item.orientation = item.orientation ?? result.orientation ?? null;
    debugEvent("native-capture-stack:success", {
      camera: selectedFilter?.name ?? filterFilename,
      width: result.width ?? outputSize.width,
      height: result.height ?? outputSize.height,
      orientation: result.orientation ?? null,
      halfSize: Boolean(state.halfSizeSave),
      metrics: result.metrics ?? null,
    });
    const galleryInserted = false;
    return {
      item,
      nativeSaved: Boolean(result.saved),
      photosSavePending: Boolean(result.photosSavePending),
      doubleExposureError: result.doubleExposureError,
      mode: result.rawFallback ? "native raw fallback" : "native capture stack",
      galleryInserted,
    };
  } catch (error) {
    console.warn("Native capture stack failed; falling back to queued save.", error);
    debugEvent("native-capture-stack:fallback", {
      camera: selectedFilter?.name ?? filterFilename,
      error: error?.message ?? String(error),
    });
    
    if(pair){
      setStatus(error?.message ?? "Double exposure could not capture this frame.");
      return {item:null,failedNativeCapture:true};
    }
    if (getNativePlatform() === "android" && nativeCaptureStarted) {
      setStatus("Photo captured. Android will recover the original without taking another photo.");
      return { item: null, failedNativeCapture: true };
    }
    return null;
  }
}

async function captureAndSaveNativeSimplePhotoStack(filterFilename, selectedFilter, onDurable = () => {}) {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.captureAndSavePhotoStack) {
    return null;
  }

  let nativeCaptureStarted = false;
  try {
    const lutBytes = await ensureLutBytes(filterFilename);
    if (!lutBytes) {
      return null;
    }

    const isBnWFamily = selectedFilter?.groupFilename === "BNW";
    const filename = `analoguecam-${selectedFilter?.filename ?? "camera"}-${Date.now()}.jpg`;
    const outputSize = getScaledCaptureOutputSize(state.fullResolution ? FULL_RESOLUTION_MAX_SIDE : HEAVY_CAMERA_SAVE_MAX_SIDE);
    nativeCaptureStarted = true;
    const result = await captureNativePhotoStackRequest(nativeBridge, {
      shutterAt: state.lastShutterAt || 0, highestQuality: captureQualityForZoom(state.highestQuality,state.cameraCropModeIndex,state.highQualityZoom), fullResolution: state.fullResolution, raw: state.photoFormat !== "jpeg", rawKeepJpeg: state.photoFormat === "both", standingFocus: standingFocusMode(),
      defocus:false,focusDistance:state.focusDistance,
      lutBase64: getCaptureLutBase64(filterFilename, lutBytes),
      filename,
      cameraName: selectedFilter?.name ?? "camera",
      intensity: isBnWFamily ? 1 : Number(intensitySlider.value) / 100,
      width: outputSize.width,
      height: outputSize.height,
      cropFactor: getCameraCropFactor(),
      mirrored: state.cameraFacingMode === "user",
      filter: {
        id: selectedFilter?.id ?? null,
        name: selectedFilter?.name ?? filterFilename,
        filename: selectedFilter?.filename ?? filterFilename,
        groupFilename: selectedFilter?.groupFilename ?? "",
        focusSoftness: captureFocusSoftnessEnabled(),
        focusSoftnessPercent: getCameraFocusSoftnessPercent(),
        darkGrain:state.darkGrainEnabled,
        overlayAssets: {},
        filters: [],
      },
      effects: captureEffectsState(state.effects),
      overlaySelections: cloneOverlaySelections(state.overlaySelections ?? {}),
    }, onDurable);

    if (result?.held) return result;
    if (!result?.item) {
      return null;
    }

    const item = result.item;
    item.width = Number(item.width) || Number(result.width) || null;
    item.height = Number(item.height) || Number(result.height) || null;
    item.orientation = item.orientation ?? result.orientation ?? null;
    debugEvent("native-capture-simple:success", {
      camera: selectedFilter?.name ?? filterFilename,
      width: result.width ?? outputSize.width,
      height: result.height ?? outputSize.height,
      orientation: result.orientation ?? null,
      reason: "complex-layout-safety",
      metrics: result.metrics ?? null,
    });
    return {
      item,
      nativeSaved: Boolean(result.saved),
      photosSavePending: Boolean(result.photosSavePending),
      mode: "native simple stack",
      galleryInserted: false,
    };
  } catch (error) {
    console.warn("Native simple stack failed; skipping complex JS fallback.", error);
    debugEvent("native-capture-simple:fallback-blocked", {
      camera: selectedFilter?.name ?? filterFilename,
      error: error?.message ?? String(error),
      reason: "complex-layout-js-fallback-disabled",
    });
    setStatus(`${selectedFilter?.name ?? "Camera"} native save failed. Skipped the old JS fallback to avoid a crash.`);
    if (getNativePlatform() === "android" && nativeCaptureStarted) {
      return { item: null, failedNativeCapture: true };
    }
    return { item: null, failedComplexLayout: true };
  }
}

async function captureAndSaveNativeGifStack(filterFilename, selectedFilter) {
  const nativeBridge = getNativeBridge();
  const filter = state.filterMap.get(filterFilename);
  if (!filter || !nativeBridge?.captureAndSaveGifStack || !isNativeFinalStackSaveEligible(filterFilename, state.effects)) {
    return null;
  }

  const lutBytes = await ensureLutBytes(filterFilename);
  if (!lutBytes) {
    return null;
  }

  const isBnWFamily = selectedFilter?.groupFilename === "BNW";
  const gifMaxSide = getNativePlatform() === "android" ? ANDROID_GIF_CAPTURE_MAX_SIDE : GIF_CAPTURE_MAX_SIDE;
  const outputSize = getFilterOutputSize(filterFilename, MOBILE_CAPTURE_WIDTH, MOBILE_CAPTURE_HEIGHT, gifMaxSide);
  const durationSeconds = Number(state.gifDuration) || 2;
  const filename = `analoguecam-${selectedFilter?.filename ?? "camera"}-${Date.now()}.gif`;
  const result = await nativeBridge.captureAndSaveGifStack({
    lutBase64: bytesToBase64(lutBytes),
    filename,
    cameraName: selectedFilter?.name ?? "camera",
    intensity: isBnWFamily ? 1 : Number(intensitySlider.value) / 100,
    width: outputSize.width,
    height: outputSize.height,
    cropFactor: getCameraCropFactor(),
    mirrored: state.cameraFacingMode === "user",
    filter: makeNativeStackFilterPayload(filter),
    effects: captureEffectsState(state.effects),
    overlaySelections: cloneOverlaySelections(state.overlaySelections ?? {}),
    durationSeconds,
    fps: GIF_CAPTURE_FPS,
    boomerang: state.gifBoomerang,
  });

  if (!result?.item) {
    return null;
  }
  const item = result.item;
  item.width = Number(item.width) || Number(result.width) || null;
  item.height = Number(item.height) || Number(result.height) || null;
  item.mediaType = "gif";
  item.gifBoomerang = Boolean(result.boomerang);
  state.debug.lastGifCapture = {
    at: new Date().toISOString(),
    camera: selectedFilter?.name ?? filterFilename,
    saved: Boolean(result.saved),
    boomerang: Boolean(result.boomerang),
    durationSeconds,
    fps: result.metrics?.fps ?? GIF_CAPTURE_FPS,
    width: item.width,
    height: item.height,
    maxSide: gifMaxSide,
    frameCount: result.frameCount ?? result.metrics?.frameCount ?? null,
    outputFrameCount: result.outputFrameCount ?? result.metrics?.outputFrameCount ?? null,
    targetFrameCount: result.metrics?.targetFrameCount ?? null,
    frameAttempts: result.metrics?.frameAttempts ?? null,
    deadlineReached: result.metrics?.deadlineReached ?? null,
    gifBytes: result.metrics?.gifBytes ?? null,
    normalGifBytes: result.metrics?.normalGifBytes ?? null,
    loopMode: result.metrics?.loopMode ?? (result.boomerang ? "boomerang" : "normal"),
    focusResetMode: result.metrics?.focusResetMode ?? "",
    metrics: result.metrics ?? null,
  };
  persistDebugHistory();
  debugEvent("native-gif-stack:success", {
    camera: selectedFilter?.name ?? filterFilename,
    durationSeconds,
    boomerang: Boolean(result.boomerang),
    frameCount: result.frameCount ?? null,
    outputFrameCount: result.outputFrameCount ?? result.metrics?.outputFrameCount ?? null,
    metrics: result.metrics ?? null,
  });
  return {
    item,
    nativeSaved: Boolean(result.saved),
    mode: "native gif stack",
  };
}

async function requestGifCapture() {
  if (state.gifCaptureInProgress || state.videoCaptureInProgress || state.cameraCaptureInProgress) {
    setStatus("Camera is busy. Wait for the current capture to finish.");
    return false;
  }
  if (!state.cameraActive || state.cameraGalleryDeferred) {
    return false;
  }

  const nativeBridge = getNativeBridge();
  if (!state.nativeCameraActive || !nativeBridge?.captureAndSaveGifStack) {
    setStatus(`GIF mode needs a supported native ${getNativePlatform() === "android" ? "Android" : "iPhone"} camera.`);
    return false;
  }

  state.gifCaptureInProgress = true;
  updateMobileCameraState();
  vibrateCapture();
  const startedAt = performance.now();
  try {
    const shotFilterFilename = await resolveShotFilterFilename();
    const selected = state.filterMap.get(shotFilterFilename);
    rerollOverlaySelections();
    setStatus(`Recording ${state.gifDuration}s GIF${state.gifBoomerang ? " boomerang" : ""}...`);
    const result = await captureAndSaveNativeGifStack(shotFilterFilename, selected);
    if (!result?.item) {
      setStatus("Failed to save GIF.");
      return false;
    }
    insertGalleryItemAtFront(result.item);
    requestGalleryRender("native-gif-insert");
    debugEvent("gif-capture", {
      camera: selected?.name ?? shotFilterFilename,
      ms: Math.round(performance.now() - startedAt),
      boomerang: state.gifBoomerang,
      durationSeconds: Number(state.gifDuration) || 2,
    });
    setStatus(`Saved ${selected?.name ?? "camera"} GIF to Photos and local gallery.`);
    return true;
  } catch (error) {
    console.error(error);
    debugEvent("gif-capture:error", { message: error?.message ?? String(error) });
    setStatus("Failed to record GIF.");
    return false;
  } finally {
    state.gifCaptureInProgress = false;
    updateMobileCameraState();
  }
}

function isGalleryVideoItem(item) {
  return item?.mediaType === "video" || /\.(mov|mp4|m4v)(?:$|\?)/i.test(String(item?.filename ?? item?.fileUrl ?? ""));
}

async function startNativeVideoRecording() {
  if((!state.videoMode && !state.quickVideo) || state.videoCommandPending)return false;
  if (state.videoCaptureInProgress || state.gifCaptureInProgress || state.cameraCaptureInProgress) {
    setStatus("Camera is busy. Wait for the current capture to finish.");
    return false;
  }
  if (!state.cameraActive || state.cameraGalleryDeferred) {
    return false;
  }

  const nativeBridge = getNativeBridge();
  if (!state.nativeCameraActive || !nativeBridge?.startVideoRecording || !nativeBridge?.stopVideoRecording) {
    setStatus(`Video mode needs the native ${getNativePlatform() === "android" ? "Android" : "iPhone"} camera.`);
    return false;
  }

  state.videoCaptureInProgress = true;
  state.videoPaused=false;state.videoDurationMs=0;state.videoError='';
  state.videoNativeRecordingActive = false;
  state.videoCaptureStopPending = false;
  updateMobileCameraState();
  const startedAt = performance.now();
  let startPromise = null;
  let recordingStarted = false;
  try {
    const shotFilterFilename = await resolveShotFilterFilename().catch(() => lookSelect.value);
    const selected = state.filterMap.get(shotFilterFilename);
    const filter = state.filterMap.get(shotFilterFilename);
    if (!videoCameraSupported(filter) || !isNativeFinalStackSaveEligible(shotFilterFilename, state.effects)) {
      setStatus("Video mode is unavailable for this camera effect.");
      return false;
    }
    const lutBytes = await ensureLutBytes(shotFilterFilename);
    if (!lutBytes) {
      setStatus("Video mode could not load this camera effect.");
      return false;
    }
    if (state.videoCaptureStopPending) {
      return false;
    }

    const isBnWFamily = selected?.groupFilename === "BNW";
    const outputSize = getFilterOutputSize(shotFilterFilename, MOBILE_CAPTURE_WIDTH, MOBILE_CAPTURE_HEIGHT, VIDEO_CAPTURE_MAX_SIDE);
    rerollOverlaySelections();
    const filename = `analoguecam-${selected?.filename ?? "camera"}-${Date.now()}.mp4`;
    setStatus("Recording video...");
    vibrateCapture();
    startPromise = nativeBridge.startVideoRecording({
      lutBase64: bytesToBase64(lutBytes),
      filename,
      cameraName: selected?.name ?? "camera",
      intensity: isBnWFamily ? 1 : Number(intensitySlider.value) / 100,
      width: outputSize.width,
      height: outputSize.height,
      cropFactor: getCameraCropFactor(),
      mirrored: state.cameraFacingMode === "user",
      filter: makeNativeStackFilterPayload(filter),
      effects: cloneEffectsState(state.effects),
      overlaySelections: cloneOverlaySelections(state.overlaySelections ?? {}),
      fps: VIDEO_CAPTURE_FPS,
      videoGrain:state.videoGrainEnabled,
      videoStabilization:state.videoStabilizationEnabled,
      // Quick video keeps the photo framing: native records 4:3 (or 16:9 for wide) and crops to this.
      ...(state.quickVideo ? { aspect: state.quickVideoAspect } : {}),
    });
    state.videoCaptureStartPromise = startPromise;
    const result = await startPromise;
    state.debug.lastVideoCapture = {
      at: new Date().toISOString(),
      camera: selected?.name ?? shotFilterFilename,
      started: Boolean(result?.recording),
      orientation: result?.orientation ?? null,
      orientationSource: result?.orientationSource ?? null,
    };
    persistDebugHistory();
    debugEvent("native-video-recording:start", {
      camera: selected?.name ?? shotFilterFilename,
      orientation: result?.orientation ?? null,
      orientationSource: result?.orientationSource ?? null,
    });
    recordingStarted = Boolean(result?.recording);
    state.videoAudio=result?.audio!==false;
    state.videoNativeRecordingActive = recordingStarted;
    if (!recordingStarted) {
      setStatus("Video recording did not start.");
    }
    return recordingStarted;
  } catch (error) {
    console.error(error);
    state.videoCaptureInProgress = false;
    state.videoNativeRecordingActive = false;
    state.videoCaptureStopPending = false;
    state.videoError=error?.message || 'Could not start video';
    setStatus("Failed to start video recording.");
    debugEvent("native-video-recording:start-error", { message: error?.message ?? String(error) });
    return false;
  } finally {
    if (startPromise && state.videoCaptureStartPromise === startPromise) {
      state.videoCaptureStartPromise = null;
    }
    if (!recordingStarted) {
      state.videoCaptureInProgress = false;
      state.videoNativeRecordingActive = false;
      state.videoCaptureStopPending = false;
    }
    updateMobileCameraState();
  }
}

function stopNativeVideoRecording(reason = "release") {
  if (state.videoCaptureStopPromise) {
    return state.videoCaptureStopPromise;
  }

  const stopPromise = performNativeVideoStop(reason);
  state.videoCaptureStopPromise = stopPromise;
  stopPromise.then(() => {
    if (state.videoCaptureStopPromise === stopPromise) {
      state.videoCaptureStopPromise = null;
    }
  });
  return stopPromise;
}

async function performNativeVideoStop(reason) {
  if (state.videoCaptureStartPromise) {
    state.videoCaptureStopPending = true;
    await state.videoCaptureStartPromise.catch(() => null);
  }
  if (!state.videoCaptureInProgress) {
    return false;
  }
  if (!state.videoNativeRecordingActive) {
    state.videoCaptureStopPending = true;
    return false;
  }

  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.stopVideoRecording) {
    state.videoCaptureInProgress = false;
    state.videoCaptureStopPending = false;
    updateMobileCameraState();
    return false;
  }

  state.videoCaptureStopPending = false;
  state.videoCommandPending=true;updateMobileCameraState();
  setStatus("Developing video effects...");
  try {
    const result = await nativeBridge.stopVideoRecording({ reason });
    state.videoNativeRecordingActive = false;
    if (result?.item) {
      const item = {
        ...result.item,
        mediaType: "video",
      };
      insertGalleryItemAtFront(item);
      requestGalleryRender("native-video-insert");
    }
    state.debug.lastVideoCapture = {
      ...(state.debug.lastVideoCapture ?? {}),
      at: new Date().toISOString(),
      saved: Boolean(result?.saved),
      durationMs: result?.durationMs ?? result?.metrics?.durationMs ?? null,
      width: result?.width ?? result?.item?.width ?? null,
      height: result?.height ?? result?.item?.height ?? null,
      orientation: result?.orientation ?? state.debug.lastVideoCapture?.orientation ?? null,
      metrics: result?.metrics ?? null,
    };
    persistDebugHistory();
    debugEvent("native-video-recording:stop", {
      reason,
      saved: Boolean(result?.saved),
      durationMs: result?.durationMs ?? result?.metrics?.durationMs ?? null,
      metrics: result?.metrics ?? null,
    });
    setStatus(result?.developing ? 'Video queued for development.' : result?.saved ? "Saved video to Photos and local gallery." : "Saved video to local gallery.");
    triggerHaptic('medium',35);
    return Boolean(result?.developing || result?.item);
  } catch (error) {
    console.error(error);
    debugEvent("native-video-recording:stop-error", { reason, message: error?.message ?? String(error) });
    setStatus("Failed to save video.");
    return false;
  } finally {
    state.videoCaptureInProgress = false;
    state.videoNativeRecordingActive = false;
    state.videoCaptureStopPending = false;
    state.videoPaused=false;state.videoCommandPending=false;
    updateMobileCameraState();
  }
}

async function lockNativeFocus(distance = state.focusDistance) {
  const nativeBridge = getNativeBridge();
  if (!state.nativeCameraActive || !nativeBridge?.setFocusLock) {
    setStatus(`Out of focus mode needs the native ${getNativePlatform() === "android" ? "Android" : "iPhone"} camera.`);
    return false;
  }

  const normalizedDistance = FOCUS_DISTANCE_VALUES.has(distance) ? distance : "closest";
  try {
    const result = await nativeBridge.setFocusLock({ distance: normalizedDistance });
    state.debug.lastFocusLock = {
      at: new Date().toISOString(),
      distance: normalizedDistance,
      locked: Boolean(result?.locked),
      lensPosition: result?.lensPosition ?? null,
      targetLensPosition: result?.targetLensPosition ?? result?.lensPosition ?? null,
      actualLensPosition: result?.actualLensPosition ?? null,
      customLensPositionSupported: result?.customLensPositionSupported ?? null,
    };
    persistDebugHistory();
    debugEvent("native-focus-lock", {
      distance: normalizedDistance,
      locked: Boolean(result?.locked),
      lensPosition: result?.lensPosition ?? null,
      targetLensPosition: result?.targetLensPosition ?? result?.lensPosition ?? null,
      actualLensPosition: result?.actualLensPosition ?? null,
      customLensPositionSupported: result?.customLensPositionSupported ?? null,
    });
    setStatus(normalizedDistance === "far" ? "Focus locked far." : "Focus locked close.");
    return Boolean(result?.locked);
  } catch (error) {
    console.error(error);
    debugEvent("native-focus-lock:error", { distance: normalizedDistance, message: error?.message ?? String(error) });
    setStatus("Unable to lock focus.");
    return false;
  }
}

async function resetNativeFocus() {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.resetFocus) {
    return;
  }
  try {
    await nativeBridge.resetFocus();
  } catch (error) {
    console.warn("Unable to restore native autofocus.", error);
    debugEvent("native-focus-reset:error", { message: error?.message ?? String(error) });
  }
}

async function captureWithTemporaryNativeFocus(distance = state.focusDistance) {
  if (
    state.focusCaptureInProgress
    || state.cameraCaptureInProgress
    || state.cameraPendingCaptureCount > 0
    || state.gifCaptureInProgress
    || state.videoCaptureInProgress
  ) {
    setStatus("Wait for the current capture before using focus mode.");
    return false;
  }

  state.focusCaptureInProgress = true;
  updateMobileCameraState();
  let focusLocked = false;
  try {
    focusLocked = await lockNativeFocus(distance);
    if (!focusLocked) {
      return false;
    }
    await new Promise((resolve) => window.setTimeout(resolve, FOCUS_CAPTURE_SETTLE_MS));
    if (!state.cameraActive || !state.nativeCameraActive) {
      await resetNativeFocus();
      return false;
    }
    setStatus("Focused. Taking photo...");
    const accepted = requestCameraCapture({ source: "focus-long-press" });
    if (!accepted) {
      await resetNativeFocus();
    }
    return accepted;
  } catch (error) {
    console.error(error);
    if (focusLocked) {
      await resetNativeFocus();
    }
    debugEvent("native-focus-capture:error", { distance, message: error?.message ?? String(error) });
    setStatus("Unable to take the focused photo.");
    return false;
  } finally {
    state.focusCaptureInProgress = false;
    updateMobileCameraState();
  }
}

function handleShutterLongPressAction() {
  if (state.quickVideo) return;
  if(state.videoMode){handleVideoGesture(true).catch(console.error);return;}
  if (state.shutterLongPressAction === "focus") {
    captureWithTemporaryNativeFocus(state.focusDistance).catch((error) => {
      console.error(error);
      setStatus("Unable to take the focused photo.");
    });
    return;
  }
  requestGifCapture().catch((error) => {
    console.error(error);
    setStatus("Failed to record GIF.");
  });
}

function getStillAspectChoice(filename) {
  if (getNativePlatform() !== "android" || filename === "camera-25" || isSquareStyle(filename)) return null;
  const frameLock = frameAspectLock(filename);
  if (frameLock) return frameLock;
  return STILL_ASPECTS[state.stillAspectIndex] ?? STILL_ASPECTS[0];
}

function getStillPhotoSize(filename, maxSide) {
  // A frame lock shapes the live view to the frame's opening; the saved file is still the whole frame canvas.
  const aspect = frameAspectLock(filename) ? null : getStillAspectChoice(filename)?.[1];
  if (!aspect) return getFilterOutputSize(filename, getStillCaptureWidth(), MOBILE_CAPTURE_HEIGHT, maxSide);
  const height = maxSide > MOBILE_SAVE_MAX_SIDE ? maxSide : Math.min(maxSide, MOBILE_CAPTURE_HEIGHT);
  return {width:Math.max(1,Math.round(height/aspect)),height};
}

function getStillCaptureWidth() {
  return getNativePlatform() === "android" ? 3024 : MOBILE_CAPTURE_WIDTH;
}

function getScaledCaptureOutputSize(maxSide) {
  // Grows past the 4032 px base only for full resolution (native never upscales past the capture).
  const grow = maxSide > MOBILE_SAVE_MAX_SIDE;
  const ratio = Math.max(1, maxSide) / Math.max(MOBILE_CAPTURE_WIDTH, MOBILE_CAPTURE_HEIGHT);
  const scale = grow ? ratio : Math.min(1, ratio);
  return {
    width: Math.max(1, Math.round(getStillCaptureWidth() * scale)),
    height: Math.max(1, Math.round(MOBILE_CAPTURE_HEIGHT * scale)),
  };
}

function isLandscapeCaptureOrientation(orientation) {
  return orientation === "landscapeLeft" || orientation === "landscapeRight";
}

function getCaptureOutputSizeForOrientation(orientation) {
  return isLandscapeCaptureOrientation(orientation)
    ? { width: MOBILE_CAPTURE_HEIGHT, height: MOBILE_CAPTURE_WIDTH }
    : { width: MOBILE_CAPTURE_WIDTH, height: MOBILE_CAPTURE_HEIGHT };
}

async function cropNativeCameraBlob(blob, orientation = "portrait") {
  const image = await decodeBlobToImage(blob);
  const portraitCanvas = document.createElement("canvas");
  const aspect = getStillAspectChoice(lookSelect.value)?.[1];
  portraitCanvas.width = aspect ? Math.round(MOBILE_CAPTURE_HEIGHT / aspect) : getStillCaptureWidth();
  portraitCanvas.height = MOBILE_CAPTURE_HEIGHT;
  const context = portraitCanvas.getContext("2d");
  if (!context) {
    return blob;
  }

  context.save();
  const logicalRect = { x: 0, y: 0, width: portraitCanvas.width, height: portraitCanvas.height };
  if (state.cameraFacingMode === "user") {
    context.translate(logicalRect.width, 0);
    context.scale(-1, 1);
  }
  drawImageCover(context, image, logicalRect.x, logicalRect.y, logicalRect.width, logicalRect.height, getCameraCropFactor());
  context.restore();
  const outputCanvas = rotateCaptureCanvasIfNeeded(portraitCanvas, orientation);
  return new Promise((resolve) => outputCanvas.toBlob((croppedBlob) => resolve(croppedBlob ?? blob), "image/jpeg", JPEG_EXPORT_QUALITY));
}

function rotateCaptureCanvasIfNeeded(sourceCanvas, orientation) {
  if (!isLandscapeCaptureOrientation(orientation) && orientation !== "portraitUpsideDown") {
    return sourceCanvas;
  }
  const outputCanvas = document.createElement("canvas");
  if (isLandscapeCaptureOrientation(orientation)) {
    outputCanvas.width = sourceCanvas.height;
    outputCanvas.height = sourceCanvas.width;
  } else {
    outputCanvas.width = sourceCanvas.width;
    outputCanvas.height = sourceCanvas.height;
  }
  const context = outputCanvas.getContext("2d");
  if (!context) {
    return sourceCanvas;
  }
  if (orientation === "landscapeLeft") {
    context.translate(0, outputCanvas.height);
    context.rotate(-Math.PI / 2);
    context.drawImage(sourceCanvas, 0, 0);
    return outputCanvas;
  }
  if (orientation === "landscapeRight") {
    context.translate(outputCanvas.width, 0);
    context.rotate(Math.PI / 2);
    context.drawImage(sourceCanvas, 0, 0);
    return outputCanvas;
  }
  if (orientation === "portraitUpsideDown") {
    context.translate(outputCanvas.width, outputCanvas.height);
    context.rotate(Math.PI);
    context.drawImage(sourceCanvas, 0, 0);
  }
  return outputCanvas;
}

async function captureRawCameraBlob() {
  if (!cameraPreview.videoWidth || !cameraPreview.videoHeight) {
    return null;
  }

  const captureCanvas = document.createElement("canvas");
  const targetSize = getMobileCaptureCanvasSize(cameraPreview.videoWidth, cameraPreview.videoHeight);
  captureCanvas.width = targetSize.width;
  captureCanvas.height = targetSize.height;
  const context = captureCanvas.getContext("2d");
  if (!context) {
    return null;
  }

  drawCameraVideoToContext(context, captureCanvas.width, captureCanvas.height, { preview: false });
  return new Promise((resolve) => captureCanvas.toBlob(resolve, "image/jpeg", JPEG_EXPORT_QUALITY));
}

function getMobileCaptureCanvasSize(sourceWidth, sourceHeight) {
  return { width: MOBILE_CAPTURE_WIDTH, height: MOBILE_CAPTURE_HEIGHT };
}

function createCameraPreviewTextureSource() {
  if (!cameraPreview.videoWidth || !cameraPreview.videoHeight || !canvas.width || !canvas.height) {
    return null;
  }

  const previewCanvas = state.cameraPreviewCanvas;
  previewCanvas.width = canvas.width;
  previewCanvas.height = canvas.height;
  const context = state.cameraPreviewContext ?? previewCanvas.getContext("2d");
  if (!context) {
    return null;
  }
  state.cameraPreviewContext = context;

  drawCameraVideoToContext(context, previewCanvas.width, previewCanvas.height, { preview: true });
  return previewCanvas;
}

function drawCameraVideoToContext(context, width, height, options = {}) {
  context.save();
  if (state.cameraFacingMode === "user") {
    context.translate(width, 0);
    context.scale(-1, 1);
  }
  if (options.preview && state.cameraFacingMode !== "user") {
    drawCameraVideoStretch(context, width, height);
  } else {
    drawImageCover(context, cameraPreview, 0, 0, width, height, getCameraCropFactor());
  }
  context.restore();
}

function drawCameraVideoStretch(context, width, height) {
  const sourceWidth = cameraPreview.videoWidth;
  const sourceHeight = cameraPreview.videoHeight;
  if (!sourceWidth || !sourceHeight || width <= 0 || height <= 0) {
    return;
  }

  const cropFactor = getCameraCropFactor();
  if (cropFactor <= 1) {
    context.drawImage(cameraPreview, 0, 0, sourceWidth, sourceHeight, 0, 0, width, height);
    return;
  }

  const zoomedWidth = sourceWidth / cropFactor;
  const zoomedHeight = sourceHeight / cropFactor;
  const cropX = (sourceWidth - zoomedWidth) / 2;
  const cropY = (sourceHeight - zoomedHeight) / 2;
  context.drawImage(cameraPreview, cropX, cropY, zoomedWidth, zoomedHeight, 0, 0, width, height);
}

function getCameraCropFactor() {
  return CAMERA_CROP_MODES[state.cameraCropModeIndex]?.factor ?? 1;
}

// The selfie camera is fixed-focus, so "Out of focus" cannot move its lens: soften in software instead.
function isSelfieSoftDefocus() {
  return state.cameraFacingMode === "user" && Boolean(state.defocusEachShot);
}
function captureFocusSoftnessEnabled() {
  return Boolean(state.focusSoftnessEnabled) || isSelfieSoftDefocus();
}
function getCameraFocusSoftnessPercent(index = state.cameraCropModeIndex) {
  if (isSelfieSoftDefocus()) return .14;
  return [.03, .05, .07, .07][index] ?? .03;
}

function updateCameraCropButton() {
  const mode = CAMERA_CROP_MODES[state.cameraCropModeIndex] ?? CAMERA_CROP_MODES[0];
  cameraCropToggleButton.textContent = mode.label;
  cameraCropToggleButton.setAttribute("aria-label", `${mode.label}mm camera crop`);
  expandedZoomLabel.firstElementChild.textContent = `${mode.label} mm`;
  expandedZoomLabel.setAttribute("aria-label", `${mode.label} mm. Tap to change zoom.`);
  if (cameraFocalLabel) {
    cameraFocalLabel.textContent = `${mode.label}mm`;
  }
}

function toggleCameraCropMode(options = {}) {
  if (state.cameraBurstInProgress) return false;
  const now = performance.now();
  if (now - state.cameraCropLastToggleAt < 220) {
    return false;
  }
  state.cameraCropLastToggleAt = now;
  state.cameraCropModeIndex = (state.cameraCropModeIndex + 1) % (state.zoom70Enabled?4:3);
  const zoomIndex = state.cameraCropModeIndex;
  const generation = ++state.zoomHapticsGeneration;
  updateCameraCropButton();
  if (state.nativeCameraActive) {
    getNativeBridge()?.setCropFactor?.({ factor: getCameraCropFactor() })
      .then(() => {
        scheduleNativePreviewRectUpdate();
        vibrateZoomLevel(zoomIndex, generation);
      })
      .catch((error) => console.error(error));
  } else {
    vibrateZoomLevel(zoomIndex, generation);
  }
  if (state.cameraActive && !state.webglContextLost && !state.randomCameraEnabled) {
    window.clearTimeout(state.cameraCropRenderTimer);
    state.cameraCropRenderTimer = window.setTimeout(() => {
      if (state.cameraActive && !state.webglContextLost && !state.randomCameraEnabled) {
        renderLiveCameraFrameNow();
      }
    }, 80);
  }
  if (options.source) {
    setStatus(`Zoom changed to ${CAMERA_CROP_MODES[state.cameraCropModeIndex]?.label ?? "28"}mm.`);
  }
  return true;
}

function enqueueCameraSave(job) {
  const nextBytes = Number(job?.rawBlob?.size) || 0;
  if (isCameraSaveBackpressured(nextBytes)) {
    debugEvent("save:queue-rejected", {
      camera: job?.cameraName ?? null,
      queued: state.cameraSaveQueue.length,
      bytes: getCameraSaveBacklogBytes(),
      nextBytes,
    });
    return false;
  }
  state.cameraSaveQueue.push(job);
  if (!state.cameraSaveProcessing) {
    state.cameraSaveProcessing = true;
    scheduleSlowCameraSaveProcessing();
  }
  return true;
}

function getCameraSaveBacklogBytes() {
  return state.cameraSaveActiveBytes + state.cameraSaveQueue.reduce(
    (total, job) => total + (Number(job?.rawBlob?.size) || 0),
    0,
  );
}

function getCameraSaveBacklogCount() {
  return state.cameraSaveQueue.length + (state.cameraSaveActiveBytes > 0 ? 1 : 0);
}

function isCameraSaveBackpressured(nextBytes = 0) {
  return state.nativePhotoDevelopments.size >= MAX_NATIVE_CAPTURE_QUEUE_ITEMS || getCameraSaveBacklogCount() >= MAX_CAMERA_SAVE_QUEUE_ITEMS
    || getCameraSaveBacklogBytes() + Math.max(0, Number(nextBytes) || 0) > MAX_CAMERA_SAVE_QUEUE_BYTES;
}

function scheduleSlowCameraSaveProcessing(delayMs = CAMERA_SAVE_PROCESS_DELAY_MS) {
  const run = () => {
    processNextCameraSave().catch((error) => {
      console.error(error);
      setStatus("Failed to process queued camera save.");
      state.cameraSaveProcessing = false;
    });
  };

  window.setTimeout(() => {
    if ("requestIdleCallback" in window) {
      window.requestIdleCallback(run, { timeout: 4200 });
      return;
    }
    window.setTimeout(run, 0);
  }, Math.max(0, delayMs));
}

async function processNextCameraSave() {
  const delay = document.hidden ? 1000 : state.cameraActive && !state.cameraGalleryDeferred
    ? Math.max(0, 5000 - (performance.now() - (state.cameraLastShotAt || 0))) : 0;
  if (delay > 0) { scheduleSlowCameraSaveProcessing(Math.min(delay, 500)); return; }
  const job = state.cameraSaveQueue.shift();
  if (!job) {
    state.cameraSaveProcessing = false;
    state.cameraSaveActiveBytes = 0;
    return;
  }
  state.cameraSaveActiveBytes = Number(job.rawBlob?.size) || 0;

  const saveStartedAt = performance.now();
  state.debug.lastQueueDelayMs = job.enqueuedAt ? saveStartedAt - job.enqueuedAt : 0;
  debugEvent("save:start", {
    camera: job.cameraName,
    queueDelayMs: Math.round(state.debug.lastQueueDelayMs),
    remaining: state.cameraSaveQueue.length,
  });
  const galleryReady = await ensureGalleryReady();
  if (!galleryReady) {
    state.cameraSaveActiveBytes = 0;
    job.galleryRetryCount = (Number(job.galleryRetryCount) || 0) + 1;
    state.cameraSaveQueue.unshift(job);
    if (job.galleryRetryCount <= MAX_CAMERA_SAVE_RETRIES) {
      debugEvent("save:gallery-retry", {
        camera: job.cameraName,
        attempt: job.galleryRetryCount,
        queued: state.cameraSaveQueue.length,
      });
      setStatus("Gallery storage is reconnecting. Your captured photo remains queued.");
      scheduleSlowCameraSaveProcessing(CAMERA_SAVE_RETRY_DELAY_MS * job.galleryRetryCount);
      return;
    }
    state.cameraSaveProcessing = false;
    setStatus("Gallery storage is unavailable. Captures are paused with the photo still queued.");
    return;
  }

  const previous = snapshotRenderState();
  try {
    const nativeResult = await processQueuedSaveWithNativeFinalStack(job) ?? await processQueuedSaveWithNativeCpuStack(job);
    if (nativeResult) {
      insertGalleryItemAtFront(nativeResult.item);
      requestGalleryRender("queued-native-save");
      setStatus(
        nativeResult.nativeSaved
          ? `Saved ${job.cameraName ?? "camera"} shot with ${nativeResult.mode ?? "native"} processing to Photos and local gallery.`
          : `Saved ${job.cameraName ?? "camera"} shot with ${nativeResult.mode ?? "native"} processing to local gallery.`
      );
    } else {
      const image = await decodeBlobToImage(job.rawBlob);
      await waitForNextPaint();
      stopLiveCameraRender();
      lookSelect.value = job.filterFilename;
      cameraLookSelect.value = job.filterFilename;
      intensitySlider.value = job.intensity;
      state.effects = cloneEffectsState(job.effects);
      state.overlaySelections = cloneOverlaySelections(job.overlaySelections ?? state.overlaySelections);
      state.source = image;
      state.sourceName = "queued-camera-save";
      state.sourceResolution = { width: image.naturalWidth, height: image.naturalHeight };
      const maxSide = getMobileSaveMaxSide(image, job);
      fitCanvasToSize(image.naturalWidth, image.naturalHeight, maxSide);
      uploadSourceTexturePixels(createScaledSourceCanvas(image, canvas.width, canvas.height) ?? image);
      await ensureLutTexture(job.filterFilename);
      await ensureCameraOverlayImages(job.filterFilename);
      fitCanvasToFilterOutputSize(job.filterFilename, image.naturalWidth, image.naturalHeight, maxSide);
      await waitForNextPaint();
      renderImage({ includeNomoOverlays: true, includeCameraStack: true });
      if (gl?.isContextLost?.()) {
        throw new Error("WebGL context was lost during queued camera save.");
      }

      const blob = await new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", JPEG_EXPORT_QUALITY));
      if (!blob) {
        throw new Error("Processed camera save did not produce a blob.");
      }

      const item = await saveGalleryBlob(blob, job.filename, job.cameraName ?? state.filterMap.get(job.filterFilename)?.name ?? null);
      insertGalleryItemAtFront(item);
      requestGalleryRender("queued-web-save");
      const nativeSaved = await saveBlobToNativePhotoLibrary(blob, job.filename);
      vibrateSaveComplete();
      setStatus(
        nativeSaved
          ? `Saved ${state.filterMap.get(job.filterFilename)?.name ?? "camera"} shot to Photos and local gallery.`
          : `Saved ${state.filterMap.get(job.filterFilename)?.name ?? "camera"} shot to local gallery.`
      );
    }
  } catch (error) {
    console.error(error);
    await saveRawCameraFallback(job);
  } finally {
    state.debug.saveCount += 1;
    state.debug.lastSaveMs = performance.now() - saveStartedAt;
    state.debug.maxSaveMs = Math.max(state.debug.maxSaveMs, state.debug.lastSaveMs);
    debugEvent("save:end", {
      camera: job.cameraName,
      ms: Math.round(state.debug.lastSaveMs),
      queue: state.cameraSaveQueue.length,
    });
    restoreRenderState(previous);
    state.cameraSaveActiveBytes = 0;
  }

  if (state.cameraSaveQueue.length) {
    scheduleSlowCameraSaveProcessing();
  } else {
    state.cameraSaveProcessing = false;
  }
}

async function processQueuedSaveWithNativeFinalStack(job) {
  const nativeBridge = getNativeBridge();
  const filter = state.filterMap.get(job.filterFilename);
  if (!nativeBridge?.processAndSavePhotoStack || !isNativeFinalStackSaveEligible(job.filterFilename, job.effects, job.singleUseLabEnabled)) {
    return null;
  }

  try {
    const lutBytes = await ensureLutBytes(job.filterFilename);
    if (!lutBytes) {
      return null;
    }

    const processingBlob = job.halfSizeSave && !job.highestQuality
      ? await resizeBlobForMaxSide(
        job.rawBlob,
        Math.round(MOBILE_SAVE_MAX_SIDE / 2),
      )
      : job.rawBlob;
    const image = await decodeBlobToImage(processingBlob);
    const outputSize = getFilterOutputSize(job.filterFilename, image.naturalWidth, image.naturalHeight, getCameraSaveMaxSide(job));
    const selectedFilter = state.filterMap.get(job.filterFilename);
    const isBnWFamily = selectedFilter?.groupFilename === "BNW";
    const result = await nativeBridge.processAndSavePhotoStack({
      dataUrl: await blobToDataUrl(processingBlob),
      lutBase64: bytesToBase64(lutBytes),
      filename: job.filename,
      highestQuality:Boolean(job.highestQuality),
      intensity: isBnWFamily ? 1 : Number(job.intensity) / 100,
      width: outputSize.width,
      height: outputSize.height,
      filter: makeNativeStackFilterPayload(filter, job.singleUseLabEnabled, job.focusSoftnessEnabled, job.focusSoftnessPercent, job.darkGrainEnabled),
      effects: job.effects,
      overlaySelections: job.overlaySelections ?? {},
      ...(filter.doubleExposureRecipe ? {doubleExposureRecipe:await miniluxGrSecondRecipe(outputSize,job.overlaySelections,job.focusSoftnessEnabled,job.focusSoftnessPercent,job.darkGrainEnabled)} : {}),
    });

    const item = result.item ?? (
      result.dataUrl
        ? await saveGalleryBlob(await dataUrlToBlob(result.dataUrl), result.filename ?? job.filename, job.cameraName ?? null)
        : null
    );
    if (!item) {
      return null;
    }
    debugEvent("native-stack:success", {
      camera: job.cameraName,
      width: outputSize.width,
      height: outputSize.height,
      halfSize: Boolean(job.halfSizeSave),
      metrics: result.metrics ?? null,
    });
    return { item, nativeSaved: Boolean(result.saved), mode: "native stack" };
  } catch (error) {
    console.warn("Native final stack failed; falling back to JS stack.", error);
    debugEvent("native-stack:fallback", {
      camera: job.cameraName,
      error: error?.message ?? String(error),
    });
    
    return null;
  }
}

function isCameraRawFile(file) {
  return /\.(dng|cr2|cr3|nef|nrw|arw|sr2|srf|raf|orf|rw2|pef|srw|x3f|raw|rwl|iiq|mos|3fr|erf|kdc|mrw)$/i.test(file?.name ?? "");
}

async function importGalleryPhotos(files) {
  const selectedFiles = Array.from(files ?? []).filter((file) => file?.type?.startsWith("image/") || isCameraRawFile(file));
  if (!selectedFiles.length) return;

  const nativeBridge = getNativeBridge();
  const filterFilename = cameraLookSelect.value || lookSelect.value;
  const filter = state.filterMap.get(filterFilename);
  if (!filter || !nativeBridge?.processAndSavePhotoStack) {
    throw new Error("Native photo importing is unavailable.");
  }

  galleryImportButton.disabled = true;
  galleryImportStatus.hidden = false;
  const lutBytes = await ensureLutBytes(filterFilename);
  const effects = cloneEffectsState(state.effects);
  const overlaySelections = cloneOverlaySelections(state.overlaySelections ?? {});
  const singleUseLabEnabled = state.singleUseLabEnabled;
  const isBnWFamily = filter.groupFilename === "BNW";
  let imported = 0;

  try {
    for (const [index, file] of selectedFiles.entries()) {
      galleryImportStatus.textContent = `Importing ${index + 1}/${selectedFiles.length} with ${filter.name}...`;
      let source = file;
      if (isCameraRawFile(file)) {
        if (!nativeBridge.decodeRawPhoto) throw new Error("Camera RAW importing is available in the Android app only.");
        if (file.size > 64 * 1024 * 1024) throw new Error("RAW import supports files up to 64 MB.");
        galleryImportStatus.textContent = `Developing RAW ${index + 1}/${selectedFiles.length}...`;
        const decoded = await nativeBridge.decodeRawPhoto({ dataUrl: await blobToDataUrl(file) });
        if (!decoded?.dataUrl) throw new Error("RAW decoder returned no photo.");
        source = await dataUrlToBlob(decoded.dataUrl);
      }
      const image = await decodeBlobToImage(source);
      const maxSide = state.halfSizeSave ? Math.round(MOBILE_SAVE_MAX_SIDE / 2) : MOBILE_SAVE_MAX_SIDE;
      const outputSize = getFilterOutputSize(filterFilename, image.naturalWidth, image.naturalHeight, maxSide);
      const basename = String(file.name || `import-${Date.now()}`).replace(/\.[^.]+$/, "");
      const filename = `analoguecam-${filter.filename}-${Date.now()}-${index}-${basename}.jpg`;
      const result = await nativeBridge.processAndSavePhotoStack({
        dataUrl: await blobToDataUrl(source),
        lutBase64: bytesToBase64(lutBytes),
        filename,
        cameraName: filter.name,
        intensity: isBnWFamily ? 1 : Number(intensitySlider.value) / 100,
        width: outputSize.width,
        height: outputSize.height,
        cropFactor: 1,
        mirrored: false,
        filter: makeNativeStackFilterPayload(filter, singleUseLabEnabled),
        effects,
        overlaySelections,
        skipPhotosExport: true,
        importSource: true,
        ...(filter.doubleExposureRecipe ? {doubleExposureRecipe:await miniluxGrSecondRecipe(outputSize,overlaySelections)} : {}),
      });
      if (!result?.item) throw new Error(`Import did not create a gallery item for ${file.name}.`);
      insertGalleryItemAtFront(normalizeNativeGalleryItem(result.item));
      imported += 1;
    }
    state.galleryDirty = true;
    renderGalleryWhenTransitionSafe("gallery-photo-import");
    galleryImportStatus.textContent = `Imported ${imported} ${imported === 1 ? "photo" : "photos"} with ${filter.name}.`;
  } finally {
    galleryImportButton.disabled = false;
    galleryImportInput.value = "";
  }
}

async function openSdCardPhotos(chooseFolder=false) {
  const native=getNativeBridge();
  if(!native?.listSdPhotos)throw new Error('SD card browsing requires the updated Android app.');
  if(!sdCardBrowser)sdCardBrowser=createSdCardBrowser({
    bridge:getNativeBridge,toUrl:getGalleryFileUrl,getCameras:()=>state.filters,getCurrent:()=>lookSelect.value,
    getRating:id=>readCameraRating(localStorage,id),
    getOverlay:()=>selectedOverlayId||'stock',
    overlayName:id=>id==='stock'?"Camera's own":id==='none'?'None':(getFrameSets().find(entry=>entry.id===id||entry.variantIds?.includes(id))?.cameraName||'Custom'),
    chooseOverlay:current=>chooseSdOverlay(current),
    async render(item,filename,stockFrames,overlay='stock') {
      const filter=state.filterMap.get(filename);
      if(!filter)throw new Error('Camera style unavailable.');
      // Preview-styles picks keep the exact sample recipe when the camera's own overlay is kept;
      // any other overlay choice (including None) uses the gallery frame-editing path.
      const stockLook=stockFrames && overlay==='stock';
      const job={item,originalBlob:item.originalBlob,filename,filter,...(stockLook?{}:{frameId:overlay,savedRecipe:{}}),
        effects:filename===lookSelect.value?cloneEffectsState(state.effects):getFilterDefaultEffects(filename),
        overlaySelections:createRandomOverlaySelections(),outputFilename:`kono-sd-${filename}-${Date.now()}.jpg`,
        cameraName:filter.name,singleUseLabEnabled:state.singleUseLabEnabled,stockFrames:stockLook,
        focusSoftnessEnabled:state.focusSoftnessEnabled,focusSoftnessPercent:getCameraFocusSoftnessPercent(),darkGrainEnabled:state.darkGrainEnabled};
      const result=await processGalleryPresetDraftWithNativeStack(job);
      if(!result)throw new Error('Native processing is unavailable for this camera.');
      return result;
    },
    async save(item,draft,savedItem) {
      // Every saved look is a separate KONO gallery entry (a new version); earlier versions stay.
      // The same draft id is idempotent natively, so retries never duplicate records.
      if(draft) {
        const result=await native.writeGalleryItem({dataUrl:await blobToDataUrl(draft.blob),
          originalDataUrl:await blobToDataUrl(item.originalBlob),
          transparentDataUrl:draft.transparentBlob?await blobToDataUrl(draft.transparentBlob):null,
          filename:draft.filename,cameraName:draft.cameraName,filterFilename:draft.filterFilename,
          editRecipe:draft.editRecipe,capturedAt:item.capturedAt,importSource:true,sdSourceHash:item.sourceHash,
          sdDraftId:draft.sdDraftId,newVersion:Boolean(savedItem)});
        if(!result?.item)throw new Error('Could not save the developed photo.');
        const nextItem={...result.item,cacheBust:Date.now()};
        replaceGalleryItem(nextItem,nextItem);
        savedItem=nextItem;requestGalleryRender('sd-card-save');
      }
      if(!savedItem)throw new Error('Develop a look before saving.');
      // Keep the local gallery record even if Android's Photos export needs retrying.
      try {
        const result=await native.exportSdPhoto({sourceHash:item.sourceHash,captureId:savedItem.captureId});
        savedItem.sdExportPending=!result?.saved;
      } catch {savedItem.sdExportPending=true;}
      return savedItem;
    },
    async previewStyles(item) {
      // Keep the SD editor on screen until the style strip is ready, so the camera page never flashes.
      try {await stylePreviewBrowser.open(item,()=>sdCardBrowser.suspend());}
      catch(error){sdCardBrowser.resume();throw error;}
      if(!stylePreviewBrowser.isOpen())sdCardBrowser.resume();
    },
    onVisibility(visible){if(visible)cameraSamples?.setActive(false);syncScreenBrightness();},
  });
  // The SD editor rotates like the gallery; opened from the camera page (card watcher), move to the gallery first.
  if(isMobileView() && !isGallerySurfaceVisible())openGalleryFromCamera({reason:'sd-card-open'});
  await sdCardBrowser.open(chooseFolder);
}

let sdOverlayBrowser=null,sdOverlayPick=null;
function chooseSdOverlay(current) {
  sdOverlayPick?.(null);
  let selection=current;
  if(!sdOverlayBrowser)sdOverlayBrowser=createOverlayBrowser({
    catalog:getFrameSets(),assetsRoot:CAMERA_ASSETS_ROOT,
    getSelection:()=>selection,
    onVisibility:visible=>{if(!visible)sdOverlayPick?.(null);},
    async onSelect(id){selection=id;const pick=sdOverlayPick;sdOverlayPick=null;pick?.(id);sdOverlayBrowser.close();return true;},
  });
  return new Promise(resolve=>{
    sdOverlayPick=value=>{sdOverlayPick=null;resolve(value);};
    const display=screen.orientation?.angle||0;
    sdOverlayBrowser.setOrientation((cameraPageAngle-display+360)%360);
    sdOverlayBrowser.open();
  });
}

function makeNativeStackFilterPayload(filter, singleUseLabEnabled = state.singleUseLabEnabled, focusSoftnessEnabled = captureFocusSoftnessEnabled(), focusSoftnessPercent = getCameraFocusSoftnessPercent(), darkGrainEnabled=state.darkGrainEnabled, overlayId) {
  filter = selectedStackFilter(filter,overlayId);
  return {
    id: filter.id,
    name: filter.doubleExposureRecipe ? '135 GR' : filter.name,
    filename: filter.filename,
    groupFilename: filter.groupFilename,
    overlayAssets: filter.overlayAssets ?? {},
    filters: filter.filters ?? [],
    ...(filter.universalOverlay !== undefined ? { universalOverlay: filter.universalOverlay } : {}),
    ...(filter.randomizedOverlaySet ? {randomizedOverlaySet:true, overlaySetEffects:filter.overlaySetEffects} : {}),
    singleUseLab: !filter.doubleExposureRecipe && Boolean(singleUseLabEnabled),
    focusSoftness: Boolean(focusSoftnessEnabled),
    ...(focusSoftnessEnabled ? {focusSoftnessPercent} : {}),
    ...(darkGrainEnabled || filter.forceDarkGrain ? {darkGrain:true} : {}),
    ...(filter.contactSheet ? {contactSheet:true} : {}),
  };
}

async function miniluxGrSecondRecipe(size,overlaySelections,focusSoftnessEnabled=state.focusSoftnessEnabled,focusSoftnessPercent=getCameraFocusSoftnessPercent(),darkGrainEnabled=state.darkGrainEnabled) {
  const filter=state.filterMap.get('camera-37');
  return {...size,lutBase64:bytesToBase64(await ensureLutBytes('camera-37')),intensity:1,
    filter:makeNativeStackFilterPayload(filter,false,focusSoftnessEnabled,focusSoftnessPercent,darkGrainEnabled),effects:getFilterDefaultEffects('camera-37'),overlaySelections};
}

async function processQueuedSaveWithNativeCpuStack(job) {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.processPhoto) {
    return null;
  }

  const lutBytes = await ensureLutBytes(job.filterFilename);
  if (!lutBytes) {
    return null;
  }

  const selectedFilter = state.filterMap.get(job.filterFilename);
  const isBnWFamily = selectedFilter?.groupFilename === "BNW";
  const needsLowMemoryStack = isComplexNomoLayoutCamera(selectedFilter) || hasCameraStackOverlayAssets(selectedFilter);
  const processingBlob = needsLowMemoryStack
    ? await resizeBlobForMaxSide(job.rawBlob, HEAVY_CAMERA_SAVE_MAX_SIDE)
    : job.halfSizeSave && !job.highestQuality
      ? await resizeBlobForHalfSizeSave(job.rawBlob)
      : job.rawBlob;
  const result = await nativeBridge.processPhoto({
    dataUrl: await blobToDataUrl(processingBlob),
    lutBase64: bytesToBase64(lutBytes),
    filename: job.filename,
    intensity: isBnWFamily ? 1 : Number(job.intensity) / 100,
    filter: makeNativeStackFilterPayload(selectedFilter, job.singleUseLabEnabled, job.focusSoftnessEnabled, job.focusSoftnessPercent, job.darkGrainEnabled),
  });

  if (!result?.dataUrl) {
    return null;
  }

  const image = await decodeBlobToImage(await dataUrlToBlob(result.dataUrl));
  const previous = snapshotRenderState();
  try {
    lookSelect.value = job.filterFilename;
    cameraLookSelect.value = job.filterFilename;
    intensitySlider.value = job.intensity;
    state.effects = cloneEffectsState(job.effects);
    state.overlaySelections = cloneOverlaySelections(job.overlaySelections ?? state.overlaySelections);
    await ensureCameraOverlayImages(job.filterFilename);

    const outputSize = getFilterOutputSize(job.filterFilename, image.naturalWidth, image.naturalHeight, getCameraSaveMaxSide(job));
    const processedBlob = await renderNativeProcessedImageWithCpuStack(image, outputSize.width, outputSize.height, {
      includeNomoOverlays: true,
      includeCameraStack: true,
    });
    const item = await saveGalleryBlob(processedBlob, result.filename ?? job.filename, job.cameraName ?? null);
    const nativeSaved = await saveBlobToNativePhotoLibrary(processedBlob, result.filename ?? job.filename);
    vibrateSaveComplete();
    return { item, nativeSaved, mode: "native LUT + JS stack" };
  } finally {
    restoreRenderState(previous);
  }
}

function isNativeFinalStackSaveEligible(filterFilename, effects, singleUseLabEnabled = state.singleUseLabEnabled) {
  const filter = state.filterMap.get(filterFilename);
  if (singleUseLabEnabled) {
    return Boolean(filter);
  }
  if (!filter || (filter.custom && !LOCAL_RECIPE_NAMES.has(filter.recipe))
    || (filter.id === RAINBOW_CAMERA_ID && getNativePlatform() !== "android")) {
    return false;
  }
  if (!areNativeFinalStackEffectsSupported(effects)) {
    return false;
  }
  return isNativeFinalStackCameraSupported(filter);
}



function areNativeFinalStackEffectsSupported(effects) {
  for (const [effectId, effect] of Object.entries(effects ?? {})) {
    const catalog = getEffectById(effectId);
    const value = Number(effect?.value ?? catalog?.defaultValue ?? 0);
    const defaultValue = Number(catalog?.defaultValue ?? 0);
    if (value === defaultValue) {
      continue;
    }
    if (
      NATIVE_FINAL_STACK_OVERLAY_EFFECT_IDS.has(effectId)
      || catalog?.group === "tone"
      || effectId === "sharpen"
      || effectId === "disposableSoftness"
    ) {
      continue;
    }
    return false;
  }
  return true;
}

function isNativeFinalStackCameraSupported(filter) {
  if (
    isComplexNomoLayoutCamera(filter)
    && (getNativePlatform() !== "android" || isAndroidNativeSimpleLayoutCamera(filter))
  ) {
    return false;
  }
  for (const effect of filter.filters ?? []) {
    const type = String(effect.type ?? "").toLowerCase();
    if (!NATIVE_FINAL_STACK_CAMERA_FILTER_TYPES.has(type)) {
      continue;
    }
    if (!isNativeFinalStackCameraEffectSupported(effect, filter)) {
      return false;
    }
  }
  return true;
}

function isComplexNomoLayoutCamera(filter) {
  if (!filter) {
    return false;
  }
  const complexIds = new Set([42, 46, 49, 50, 51]);
  if (complexIds.has(filter.id)) {
    return true;
  }
  return ["INS A", "INS 70", "McDonald’s", "Lunar Rabbits", "620 B"].includes(filter.name);
}

function isAndroidNativeSimpleLayoutCamera(filter) {
  return false;
}

function isNativeFinalStackCameraEffectSupported(effect, filter) {
  const type = String(effect.type ?? "").toLowerCase();
  if (type === "frame" && isFrameDisabledCamera(filter)) {
    return true;
  }
  if (getNativePlatform() === "android") {
    return true;
  }
  const params = effect.params ?? {};
  const fillMode = String(params.fillmode ?? "").toLowerCase();
  if (fillMode === "tiled") {
    return false;
  }
  if (params.only || params.region || params.replace === "1") {
    return false;
  }
  return true;
}

function hasCameraStackOverlayAssets(filter) {
  if (!filter || isFrameDisabledCamera(filter)) {
    return false;
  }
  const overlayAssets = filter.overlayAssets ?? {};
  return Boolean(overlayAssets.frame?.length || overlayAssets.blend?.length || overlayAssets.water?.length);
}

function getMobileSaveMaxSide(image, job = null) {
  const sourceMaxSide = Math.max(image.naturalWidth || 0, image.naturalHeight || 0);
  const textureLimit = gl ? gl.getParameter(gl.MAX_TEXTURE_SIZE) : MOBILE_SAVE_MAX_SIDE;
  const safeTextureLimit = Number.isFinite(textureLimit) ? Math.max(1, Math.floor(textureLimit)) : MOBILE_SAVE_MAX_SIDE;
  const filter = state.filterMap.get(job?.filterFilename ?? lookSelect.value);
  const heavyCameraStack = hasCameraStackOverlayAssets(filter)
    || (job?.effects?.nomoGrain?.value ?? state.effects.nomoGrain?.value ?? 0) > 0;
  const requestedMaxSide = Math.min(getCameraSaveMaxSide(job), heavyCameraStack ? HEAVY_CAMERA_SAVE_MAX_SIDE : MOBILE_SAVE_MAX_SIDE);
  return Math.min(sourceMaxSide || requestedMaxSide, requestedMaxSide, safeTextureLimit);
}

function getCameraSaveMaxSide(job = null) {
  if (job?.fullResolution ?? state.fullResolution) return FULL_RESOLUTION_MAX_SIDE;
  if (job?.highestQuality ?? (state.highestQuality || state.highQualityZoom && state.cameraCropModeIndex>=2)) return MOBILE_SAVE_MAX_SIDE;
  const requested = (job?.halfSizeSave ?? state.halfSizeSave)
    ? Math.round(MOBILE_SAVE_MAX_SIDE / 2)
    : MOBILE_SAVE_MAX_SIDE;
  return getNativePlatform() === "android"
    ? Math.min(requested, state.nativePhotoMaxSide || MOBILE_SAVE_MAX_SIDE)
    : requested;
}

async function resizeBlobForHalfSizeSave(blob) {
  return resizeBlobForMaxSide(blob, Math.round(MOBILE_SAVE_MAX_SIDE / 2));
}

async function resizeBlobForMaxSide(blob, maxSide) {
  const image = await decodeBlobToImage(blob);
  const sourceWidth = image.naturalWidth || image.width;
  const sourceHeight = image.naturalHeight || image.height;
  const scale = Math.min(1, Math.max(1, maxSide) / Math.max(sourceWidth, sourceHeight));
  const width = Math.max(1, Math.round(sourceWidth * scale));
  const height = Math.max(1, Math.round(sourceHeight * scale));
  const resizeCanvas = document.createElement("canvas");
  resizeCanvas.width = width;
  resizeCanvas.height = height;
  const context = resizeCanvas.getContext("2d");
  if (!context) {
    return blob;
  }
  context.drawImage(image, 0, 0, width, height);
  return new Promise((resolve) => {
    resizeCanvas.toBlob((resizedBlob) => resolve(resizedBlob ?? blob), "image/jpeg", JPEG_EXPORT_QUALITY);
  });
}

function createScaledSourceCanvas(source, width, height) {
  if (!width || !height) {
    return null;
  }

  const scaledCanvas = document.createElement("canvas");
  scaledCanvas.width = width;
  scaledCanvas.height = height;
  const context = scaledCanvas.getContext("2d");
  if (!context) {
    return null;
  }

  context.drawImage(source, 0, 0, width, height);
  return scaledCanvas;
}

async function saveRawCameraFallback(job) {
  const galleryReady = await ensureGalleryReady();
  if (!galleryReady) {
    setStatus("Failed to process queued camera save.");
    return;
  }

  const fallbackName = job.filename.replace(/\.jpe?g$/i, "-raw.jpg");
  const fallbackBlob = job.halfSizeSave ? await resizeBlobForHalfSizeSave(job.rawBlob) : job.rawBlob;
  const item = await saveGalleryBlob(fallbackBlob, fallbackName, job.cameraName ?? state.filterMap.get(job.filterFilename)?.name ?? null);
  insertGalleryItemAtFront(item);
  requestGalleryRender("queued-raw-fallback");
  setStatus("Filtered save failed, so the raw camera frame was saved instead.");
}

function snapshotRenderState() {
  return {
    source: state.source,
    sourceName: state.sourceName,
    sourceResolution: { ...state.sourceResolution },
    filterFilename: lookSelect.value,
    intensity: intensitySlider.value,
    effects: cloneEffectsState(state.effects),
    overlaySelections: cloneOverlaySelections(state.overlaySelections),
    currentCameraOverlayImages: state.currentCameraOverlayImages,
  };
}

function restoreRenderState(previous) {
  lookSelect.value = previous.filterFilename;
  cameraLookSelect.value = previous.filterFilename;
  intensitySlider.value = previous.intensity;
  state.effects = previous.effects;
  state.overlaySelections = previous.overlaySelections;
  state.currentCameraOverlayImages = previous.currentCameraOverlayImages;
  syncIntensityControlState();
  updateEffectControlState();
  syncEffectInputs();

  if (state.nativeCameraActive) {
    renderNativeCameraPlaceholder();
    return;
  }

  if (state.cameraActive && cameraPreview.videoWidth && cameraPreview.videoHeight) {
    state.source = cameraPreview;
    state.sourceName = "mobile-live-preview";
    state.sourceResolution = {
      width: cameraPreview.videoWidth,
      height: cameraPreview.videoHeight,
    };
    renderLiveCameraFrameNow();
    startLiveCameraRender();
    return;
  }

  state.source = previous.source;
  state.sourceName = previous.sourceName;
  state.sourceResolution = previous.sourceResolution;
  if (state.source instanceof HTMLImageElement) {
    uploadSourceTexture(state.source);
    renderImage();
  }
}

function cloneEffectsState(effects) {
  return Object.fromEntries(Object.entries(effects).map(([id, effect]) => [id, { ...effect }]));
}

// The camera's exposure compensation stops at -2 EV, so -4 and -5 would look like -3. Make up the rest
// in processing (the viewfinder is dimmed to match natively).
const DIGITAL_EXPOSURE_EV = { "highlight-4": -0.8, "highlight-5": -1.5, "highlight-6": -2.2, "highlight-7": -2.9 };
function captureEffectsState(effects) {
  const cloned = cloneEffectsState(effects);
  const reported = state.nativeDigitalExposure?.mode === state.exposurePriority ? state.nativeDigitalExposure.ev : null;
  const extra = reported ?? (DIGITAL_EXPOSURE_EV[state.exposurePriority] || 0);
  if (!extra) return cloned;
  const current = cloned.exposure;
  const base = current?.enabled ? Number(current.value) || 0 : 0;
  cloned.exposure = { ...(current || {}), enabled: true, value: base + extra };
  return cloned;
}



function decodeBlobToImage(blob) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(blob);
    const image = new Image();
    image.onload = () => {
      URL.revokeObjectURL(url);
      resolve(image);
    };
    image.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error("Failed to decode queued camera frame."));
    };
    image.src = url;
  });
}

function vibrateCapture() {
  const levelPadding = state.levelGuideEnabled ? 190 : 80;
  const levelSuppressMs = state.levelGuideEnabled ? levelPadding + 245 + 1000 : 0;
  triggerHapticPattern([
    { style: "heavy", delay: levelPadding, suppressLevelMs: levelSuppressMs },
    { style: "rigid", delay: levelPadding + 245 },
  ], state.levelGuideEnabled ? [1, 190, 42, 245, 24, 220, 1] : [1, 80, 36, 205, 20]);
}

function vibrateStillCaptureRequest() {
  if (getNativePlatform() === "android" && state.nativeCameraActive) {
    return;
  }
  vibrateCapture();
}

function vibrateSaveComplete() {
  // Intentionally silent. The shutter haptic is the only shooting vibration.
}

function triggerHaptic(style, pattern) {
  if (state.silent) return;
  const nativeBridge = getNativeBridge();
  if (nativeBridge?.hapticImpact) {
    nativeBridge.hapticImpact({ style }).catch(() => {});
    return;
  }
  if (navigator.vibrate) {
    navigator.vibrate(pattern);
  }
}

function triggerHapticPattern(steps, fallbackPattern) {
  if (state.silent) return;
  const nativeBridge = getNativeBridge();
  if (nativeBridge?.hapticImpact) {
    for (const step of steps) {
      window.setTimeout(() => {
        if (!state.silent) nativeBridge.hapticImpact({ style: step.style, suppressLevelMs: step.suppressLevelMs ?? 0 }).catch(() => {});
      }, step.delay);
    }
    return;
  }
  if (navigator.vibrate) {
    navigator.vibrate(fallbackPattern);
  }
}

const SILENT_ICON_PATHS = {
  // Speaker with an X: vibrations muted. Speaker with sound waves: vibrations on.
  on: "M11 5 6 9H3v6h3l5 4zM16 9l5 6m0-6-5 6",
  off: "M11 5 6 9H3v6h3l5 4zM15.5 9.5a4 4 0 0 1 0 5M18.5 7a8 8 0 0 1 0 10",
};
function syncSilentMode() {
  viewfinderSilentButton.setAttribute("aria-pressed", String(state.silent));
  viewfinderSilentButton.setAttribute("aria-label", state.silent ? "Silent: vibrations muted. Tap to unmute." : "Sound on: vibrations enabled. Tap to mute.");
  viewfinderSilentButton.querySelector?.("path")?.setAttribute("d", state.silent ? SILENT_ICON_PATHS.on : SILENT_ICON_PATHS.off);
  getNativeBridge()?.setSilentMode?.({ enabled: state.silent }).catch(console.error);
  if (state.silent) navigator.vibrate?.(0);
}

function flashCameraPreview() {
  if (!state.nativeCameraActive) document.dispatchEvent(new CustomEvent('kono:photo-exposed'));
  if (state.nativeCameraActive) {
    getNativeBridge()?.setPreviewFlashOverlay?.({
      tintVisible: state.cameraFlashEnabled,
      pulse: true,
    }).catch((error) => {
      console.error(error);
      debugEvent("native-preview-flash:error", { message: error?.message ?? String(error) });
    });
    return;
  }
  cameraFlash.classList.remove("is-active");
  void cameraFlash.offsetWidth;
  cameraFlash.classList.add("is-active");
}

async function setNativeScreenBrightness(brightness) {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.setScreenBrightness) {
    return null;
  }
  try {
    const result = await nativeBridge.setScreenBrightness({ brightness });
    return typeof result?.previousBrightness === "number" ? result.previousBrightness : null;
  } catch (error) {
    console.error(error);
    return null;
  }
}

async function startSelfieScreenFlash() {
  selfieScreenFlash?.classList.add("is-visible");
  const previousBrightness = await setNativeScreenBrightness(1);
  await delay(SELFIE_SCREEN_FLASH_SETTLE_DELAY_MS);
  return { previousBrightness };
}

async function finishSelfieScreenFlash(session) {
  selfieScreenFlash?.classList.remove("is-visible");
  if (typeof session?.previousBrightness === "number") {
    await setNativeScreenBrightness(session.previousBrightness);
  }
}

async function prepareCaptureFlash() {
  if (!state.cameraFlashEnabled) {
    return { shouldFlash: false, hardwareFlash: false, selfieFlash: false };
  }

  if (state.cameraFacingMode === "user") {
    const selfieFlashSession = await startSelfieScreenFlash();
    return { shouldFlash: true, hardwareFlash: false, selfieFlash: true, selfieFlashSession };
  }

  const hardwareFlash = await applyCameraTorch(true);
  flashCameraPreview();
  if (hardwareFlash) {
    await delay(CAMERA_FLASH_SETTLE_DELAY_MS);
  }
  return { shouldFlash: true, hardwareFlash };
}

async function finishCaptureFlash(session) {
  if (session?.hardwareFlash) {
    await applyCameraTorch(false);
  }
  if (session?.selfieFlash) {
    await finishSelfieScreenFlash(session.selfieFlashSession);
  }
}

function updateCameraFlashState() {
  quickCameraSettings?.refresh();
  cameraFlashTint.classList.toggle("is-visible", state.cameraFlashEnabled);
  cameraFlashToggleButton.setAttribute("aria-pressed", String(state.cameraFlashEnabled));
  expandedFlashButton.setAttribute("aria-pressed", String(state.cameraFlashEnabled));
  const flashMode = !state.cameraFlashEnabled ? "off" : state.cameraFlashTtl ? "ttl" : "on";
  for (const button of [cameraFlashToggleButton, expandedFlashButton]) {
    button.dataset.flashMode = flashMode;
    button.setAttribute("aria-label", `Flash: ${flashMode === "ttl" ? "TTL" : flashMode}`);
  }
  cameraFlashToggleButton.classList.toggle("has-hardware-torch", state.cameraTorchSupported);
  document.body.classList.toggle("camera-flash-enabled", isMobileView() && state.cameraActive && state.cameraFlashEnabled);
  if (state.nativeCameraActive) {
    getNativeBridge()?.setPreviewFlashOverlay?.({
      tintVisible: state.cameraFlashEnabled,
      pulse: false,
    }).catch((error) => {
      console.error(error);
      debugEvent("native-preview-flash:error", { message: error?.message ?? String(error) });
    });
  }
}

async function toggleCameraFacing() {
  if (state.cameraSwitching) return;
  const previousFacingMode = state.cameraFacingMode;
  const nextFacingMode = previousFacingMode === "user" ? "environment" : "user";
  if (!state.cameraActive) {
    state.cameraFacingMode = nextFacingMode;
    return;
  }

  state.cameraFacingMode = nextFacingMode;
  updateMobileCameraState();
  try {
    await switchCameraStream(nextFacingMode);
  } catch (error) {
    state.cameraFacingMode = previousFacingMode;
    updateMobileCameraState();
    throw error;
  }
}

async function switchCameraStream(nextFacingMode = state.cameraFacingMode) {
  if (state.nativeCameraActive) {
    await switchNativeCamera(nextFacingMode);
    return;
  }

  if (!navigator.mediaDevices?.getUserMedia || state.cameraSwitching) {
    return;
  }

  state.cameraSwitching = true;
  const switchToken = ++state.cameraSwitchToken;
  const previousStream = state.cameraStream;
  let replacementStream = null;
  stopLiveCameraRender();
  canvas.style.visibility = "hidden";
  cameraPreviewSlot.classList.add("is-switching");

  try {
    await applyCameraTorch(false);
    replacementStream = await navigator.mediaDevices.getUserMedia({
      video: {
        facingMode: { ideal: nextFacingMode },
        width: { ideal: 4032 },
        height: { ideal: 3024 },
      },
      audio: false,
    });
    if (switchToken !== state.cameraSwitchToken || !state.cameraActive || state.nativeCameraActive) {
      for (const track of replacementStream.getTracks()) {
        track.stop();
      }
      replacementStream = null;
      return;
    }

    cameraPreview.srcObject = replacementStream;
    await cameraPreview.play();
    if (switchToken !== state.cameraSwitchToken || !state.cameraActive) {
      for (const track of replacementStream.getTracks()) {
        track.stop();
      }
      replacementStream = null;
      return;
    }
    state.cameraStream = replacementStream;
    replacementStream = null;
    for (const track of previousStream?.getTracks?.() ?? []) {
      track.stop();
    }
    state.cameraTorchSupported = detectTorchSupport(state.cameraStream);
    updateCameraFlashState();
    startLiveCameraRender();
  } catch (error) {
    for (const track of replacementStream?.getTracks?.() ?? []) {
      track.stop();
    }
    if (switchToken === state.cameraSwitchToken && state.cameraActive && previousStream) {
      state.cameraStream = previousStream;
      cameraPreview.srcObject = previousStream;
      await cameraPreview.play().catch(() => {});
      startLiveCameraRender();
    }
    throw error;
  } finally {
    if (switchToken === state.cameraSwitchToken) {
      canvas.style.visibility = "";
      cameraPreviewSlot.classList.remove("is-switching");
      state.cameraSwitching = false;
    }
  }
}

async function switchNativeCamera(nextFacingMode = state.cameraFacingMode) {
  if (state.cameraSwitching) {
    return;
  }

  state.cameraSwitching = true;
  const switchToken = ++state.cameraSwitchToken;
  canvas.style.visibility = "hidden";
  cameraPreviewSlot.classList.add("is-switching");
  try {
    const result = await getNativeBridge()?.switchCamera?.({
      facingMode: nextFacingMode,
      cropFactor: getCameraCropFactor(),
      previewRect: getCameraPreviewViewportRect(),
    });
    if (switchToken !== state.cameraSwitchToken || !state.cameraActive) {
      return;
    }
    state.cameraTorchSupported = Boolean(result?.flashSupported);
    if (!NATIVE_CAMERA_PREVIEW_MODE) {
      renderNativeCameraPlaceholder();
    }
    updateCameraFlashState();
  } finally {
    if (switchToken === state.cameraSwitchToken) {
      canvas.style.visibility = "";
      cameraPreviewSlot.classList.remove("is-switching");
      state.cameraSwitching = false;
    }
  }
}

async function toggleCameraFlash() {
  if (state.cameraCaptureInProgress || state.cameraSwitching) return;
  // Off -> Flash -> TTL -> Off. TTL needs the native back camera; elsewhere it is plain flash.
  const previous = { enabled: state.cameraFlashEnabled, ttl: state.cameraFlashTtl };
  const ttlPossible = state.nativeCameraActive && state.cameraFacingMode !== "user";
  if (!previous.enabled) {
    state.cameraFlashEnabled = true;
    state.cameraFlashTtl = false;
  } else if (!previous.ttl && ttlPossible) {
    state.cameraFlashTtl = true;
  } else {
    state.cameraFlashEnabled = false;
    state.cameraFlashTtl = false;
  }
  try {
    if (state.nativeCameraActive) {
      await getNativeBridge()?.setFlashEnabled?.({ enabled: state.cameraFlashEnabled, ttl: state.cameraFlashTtl });
    }
  } catch(error) {
    state.cameraFlashEnabled = previous.enabled;
    state.cameraFlashTtl = previous.ttl;
    updateCameraFlashState();
    throw error;
  }
  updateCameraFlashState();
  if (state.cameraFlashEnabled && !state.cameraTorchSupported) {
    setStatus("Hardware flash is not available in this browser, so flash is visual only.");
  } else if (state.nativeCameraActive) {
    setStatus(!state.cameraFlashEnabled ? "Flash off" : state.cameraFlashTtl ? "TTL flash: quick pre-flash meters each shot" : "Flash on");
  }
}

function delay(ms) {
  return new Promise((resolve) => window.setTimeout(resolve, ms));
}

function detectTorchSupport(stream) {
  const track = stream?.getVideoTracks?.()[0];
  if (!track?.getCapabilities) {
    return false;
  }

  const capabilities = track.getCapabilities();
  return Boolean(capabilities?.torch);
}

async function applyCameraTorch(enabled) {
  if (state.nativeCameraActive) {
    return false;
  }

  const track = state.cameraStream?.getVideoTracks?.()[0];
  if (!track?.applyConstraints || !state.cameraTorchSupported) {
    return false;
  }

  try {
    await track.applyConstraints({ advanced: [{ torch: Boolean(enabled) }] });
    return true;
  } catch (error) {
    state.cameraTorchSupported = false;
    updateCameraFlashState();
    console.error(error);
    return false;
  }
}

async function ensureGalleryReady() {
  if (state.galleryDb) {
    return true;
  }
  if (!state.galleryReadyPromise) {
    state.galleryReadyPromise = openGalleryDb()
      .then((db) => {
        state.galleryDb = db;
        return db;
      })
      .catch((error) => {
        console.error(error);
        return null;
      })
      .finally(() => {
        if (!state.galleryDb) {
          state.galleryReadyPromise = null;
        }
      });
  }
  await state.galleryReadyPromise;
  return Boolean(state.galleryDb);
}

async function loadGalleryOnDemand(options = {}) {
  const shouldRender = options.render !== false;
  const renderReason = options.reason ?? "gallery-load";
  if (state.galleryLoaded && !options.force) {
    if (shouldRender && !state.galleryRenderedCount) {
      renderGalleryWhenTransitionSafe(renderReason);
    }
    return state.galleryItems;
  }
  if (state.galleryLoadPromise && !options.force) {
    const items = await state.galleryLoadPromise;
    if (shouldRender && !state.galleryRenderedCount) {
      renderGalleryWhenTransitionSafe(renderReason);
    }
    return items;
  }

  state.galleryLoadPromise = (async () => {
    // Draw last session's newest photos at once; the real list (which can take a second to index on a
    // big library) replaces them a moment later, reusing the same tiles.
    if (!state.galleryItems.length) {
      const cached = readCachedGalleryFirstPage();
      if (cached.length) {
        state.galleryItems = cached;
        if (shouldRender) renderGalleryWhenTransitionSafe("gallery-cached-first-page");
      }
    }
    const ready = await ensureGalleryReady();
    if (!ready) {
      return state.galleryItems;
    }
    state.galleryItems = await loadCombinedGalleryItems();
    state.galleryLoaded = true;
    await loadGalleryToDisplayLimit();
    if (shouldRender) {
      renderGalleryWhenTransitionSafe(renderReason);
    }
    return state.galleryItems;
  })()
    .catch((error) => {
      console.error(error);
      debugEvent("gallery:load-error", { message: error?.message ?? String(error) });
      return state.galleryItems;
    })
    .finally(() => {
      state.galleryLoadPromise = null;
    });

  return state.galleryLoadPromise;
}

function preloadGalleryInBackground(reason = "background") {
  if (state.galleryLoaded || state.galleryLoadPromise || state.galleryPreloadScheduled) {
    return;
  }

  state.galleryPreloadScheduled = true;
  const run = () => {
    state.galleryPreloadScheduled = false;
    if (document.visibilityState !== "visible") {
      return;
    }
    if (state.galleryLoaded || state.galleryLoadPromise) {
      return;
    }
    if (state.cameraCaptureInProgress || state.gifCaptureInProgress || state.videoCaptureInProgress) {
      preloadGalleryInBackground(reason);
      return;
    }
    debugEvent("gallery:preload-start", { reason });
    loadGalleryOnDemand({ render: false })
      .then((items) => {
        preloadGalleryThumbnailImages(items);
        scheduleGalleryHiddenRender(`${reason}:preload`);
        debugEvent("gallery:preload-end", {
          reason,
          items: items.length,
          nativeTotal: state.nativeGalleryTotal,
        });
      })
      .catch((error) => {
        console.error(error);
        debugEvent("gallery:preload-error", { reason, message: error?.message ?? String(error) });
      });
  };

  window.setTimeout(() => {
    if (typeof window.requestIdleCallback === "function") {
      window.requestIdleCallback(run, { timeout: 1800 });
    } else {
      window.setTimeout(run, 250);
    }
  }, 900);
}

function scheduleGalleryHiddenRender(reason = "background") {
  if (!state.galleryLoaded || state.galleryHiddenRenderScheduled || (!state.galleryDirty && state.galleryRenderedCount)) {
    return;
  }

  state.galleryHiddenRenderScheduled = true;
  const run = () => {
    if (getNativePlatform() === "android" && !isGallerySurfaceVisible()) {
      state.galleryHiddenRenderScheduled = false;
      debugEvent("gallery:hidden-render-deferred", { reason, platform: "android" });
      return;
    }
    if (shouldDeferHiddenGalleryVisualWork()) {
      window.setTimeout(run, 180);
      return;
    }
    state.galleryHiddenRenderScheduled = false;
    if (!state.galleryLoaded || state.mobileSettingsOpen || (!state.galleryDirty && state.galleryRenderedCount)) {
      return;
    }
    if (isGalleryRenderBlockedByTransition()) {
      scheduleGalleryTransitionEndRender(reason);
      return;
    }
    renderGallery();
    debugEvent("gallery:hidden-render", {
      reason,
      items: state.galleryItems.length,
      rendered: state.galleryRenderedCount,
    });
  };

  if (typeof window.requestIdleCallback === "function") {
    window.requestIdleCallback(run, { timeout: 650 });
  } else {
    window.setTimeout(run, 300);
  }
}

function cancelGalleryThumbnailPreloads() {
  state.galleryPreloadGeneration += 1;
  for (const image of state.galleryPreloadImages) {
    image.onload = null;
    image.onerror = null;
    if (!image.complete) {
      image.removeAttribute("src");
    }
  }
  state.galleryPreloadImages = [];
}

function preloadGalleryThumbnailImages(items, limit = GALLERY_RENDER_BATCH_SIZE) {
  if (shouldDeferHiddenGalleryVisualWork()) {
    cancelGalleryThumbnailPreloads();
    return;
  }

  cancelGalleryThumbnailPreloads();
  const generation = state.galleryPreloadGeneration;
  const android = getNativePlatform() === "android";
  const boundedLimit = android ? Math.min(limit, GALLERY_ANDROID_BACKGROUND_PRELOAD_MAX) : limit;
  const sources = [];
  const seenSources = new Set();
  for (const item of items.slice(0, boundedLimit)) {
    let source = item.previewDataUrl
      || (item.thumbnailFileUrl
        ? getGalleryFileUrl(item.thumbnailFileUrl, item.cacheBust)
        : "");
    if (!source && item.thumbnailBlob) {
      source = URL.createObjectURL(item.thumbnailBlob);
      state.galleryObjectUrls.push(source);
    }
    if (!source) {
      continue;
    }
    if (!seenSources.has(source)) {
      seenSources.add(source);
      sources.push(source);
    }
  }

  let cursor = 0;
  let active = 0;
  const concurrency = android ? 1 : 3;
  const pump = () => {
    if (generation !== state.galleryPreloadGeneration || shouldDeferHiddenGalleryVisualWork()) {
      if (shouldDeferHiddenGalleryVisualWork()) {
        cancelGalleryThumbnailPreloads();
      }
      return;
    }
    while (active < concurrency && cursor < sources.length) {
      const source = sources[cursor++];
      const image = new Image();
      active += 1;
      image.decoding = "async";
      image.fetchPriority = "low";
      const settled = () => {
        image.onload = null;
        image.onerror = null;
        active = Math.max(0, active - 1);
        if (generation === state.galleryPreloadGeneration) {
          window.setTimeout(pump, android ? 40 : 0);
        }
      };
      image.onload = settled;
      image.onerror = settled;
      image.src = source;
      state.galleryPreloadImages.push(image);
    }
  };

  if (typeof window.requestIdleCallback === "function") {
    window.requestIdleCallback(pump, { timeout: 500 });
  } else {
    window.setTimeout(pump, 40);
  }
}

function shouldDeferHiddenGalleryVisualWork() {
  return getNativePlatform() === "android" && (
    state.cameraStarting
    || state.cameraCaptureInProgress
    || state.cameraSaveProcessing
    || state.nativePhotoDevelopments.size > 0
    || state.gifCaptureInProgress
    || state.videoCaptureInProgress
  );
}

function preloadGalleryWindowThumbnails(items, windowInfo) {
  if (!items.length || !windowInfo) {
    return;
  }
  if (isGallerySurfaceVisible()) {
    // Connected gallery cards use the near-viewport observer below. Running a
    // second Image preload for the same files doubles decode/upload pressure.
    return;
  }
  const columns = Math.max(1, getGalleryGridColumnCount());
  const preloadRadius = columns * GALLERY_THUMBNAIL_PRELOAD_ROWS;
  const start = Math.max(0, windowInfo.start - preloadRadius);
  const end = Math.min(items.length, windowInfo.end + preloadRadius);
  if (end <= start) {
    return;
  }
  preloadGalleryThumbnailImages(items.slice(start, end), GALLERY_THUMBNAIL_PRELOAD_MAX);
}

function openGalleryDb() {
  return new Promise((resolve, reject) => {
    if (!window.indexedDB) {
      resolve(null);
      return;
    }

    const request = indexedDB.open(GALLERY_DB_NAME, GALLERY_DB_VERSION);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(GALLERY_STORE_NAME)) {
        db.createObjectStore(GALLERY_STORE_NAME, { keyPath: "id" });
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

function galleryStore(mode) {
  if (!state.galleryDb) {
    return null;
  }
  return state.galleryDb.transaction(GALLERY_STORE_NAME, mode).objectStore(GALLERY_STORE_NAME);
}

function loadGalleryItems() {
  return new Promise((resolve) => {
    const store = galleryStore("readonly");
    if (!store) {
      resolve([]);
      return;
    }

    const request = store.getAll();
    request.onsuccess = () => {
      resolve(request.result.sort(compareGalleryItems));
    };
    request.onerror = () => resolve([]);
  });
}

// Cloud/nearby sync changed the gallery while it is open. Deep in the list, merge the newest page into
// what is loaded: the full reload from page 0 dropped everything scrolled through (1000+ photos down to
// 30) and threw the gallery back to the top. Near the top a full reload is cheap and also drops deletions.
async function refreshLatestGalleryItems() {
  const deep = state.galleryItems.length > GALLERY_RENDER_BATCH_SIZE * 2 || mobileGallery.scrollTop > 400;
  if (!deep || !getNativeBridge()?.listGalleryItems) return loadCombinedGalleryItems();
  const page = await loadNativeGalleryItemsPage(0, GALLERY_RENDER_BATCH_SIZE);
  if (!page.items.length) return state.galleryItems;
  const added = mergeLatestNativeGalleryItems(page.items);
  // New photos arrive at the front, so every later native offset moved down by that many.
  state.nativeGalleryOffset += added;
  state.nativeGalleryTotal = page.total;
  state.nativeGalleryHasMore = state.nativeGalleryOffset < page.total;
  return state.galleryItems;
}

const GALLERY_FIRST_PAGE_CACHE_KEY = "kono-gallery-first-page";
function readCachedGalleryFirstPage() {
  try {
    const items = JSON.parse(localStorage.getItem(GALLERY_FIRST_PAGE_CACHE_KEY) || "[]");
    return Array.isArray(items) ? items.filter((item) => item?.thumbnailFileUrl && item.fileUrl) : [];
  } catch { return []; }
}
function writeCachedGalleryFirstPage(items) {
  try {
    const page = items.filter((item) => item?.source === "native" && item.fileUrl && !item.processing && !item.developing)
      .slice(0, GALLERY_RENDER_BATCH_SIZE);
    localStorage.setItem(GALLERY_FIRST_PAGE_CACHE_KEY, JSON.stringify(page));
  } catch {}
}

async function loadCombinedGalleryItems() {
  state.nativeGalleryOffset = 0;
  state.nativeGalleryHasMore = false;
  state.nativeGalleryLoading = false;
  state.nativeGalleryTotal = 0;
  state.legacyGalleryLoaded = false;
  state.galleryWindowStartOffset = 0;
  state.galleryWindowLoadingPrevious = false;

  const initialLimit = Math.min(GALLERY_RENDER_BATCH_SIZE, getGalleryDisplayLimitCount());
  const nativePage = await loadNativeGalleryItemsPage(0, initialLimit);
  const nativeItems = nativePage.items;
  state.galleryWindowStartOffset = nativeItems[0]?.galleryOffset ?? 0;
  state.nativeGalleryOffset = Number(nativePage.nextOffset ?? nativeItems.length);
  state.nativeGalleryHasMore = nativePage.hasMore;
  state.nativeGalleryTotal = nativePage.total;

  const legacyItems = await loadLegacyGalleryItemsOnce();
  const seen = new Set();
  const combined = [];
  for (const item of [...nativeItems, ...legacyItems]) {
    const keys = [
      item.fileUrl,
      item.id,
      item.filename && item.createdAt ? `${item.filename}:${item.createdAt}` : "",
    ].filter(Boolean);
    if (!keys.length || keys.some((key) => seen.has(key))) {
      continue;
    }
    for (const key of keys) {
      seen.add(key);
    }
    combined.push(item);
  }
  combined.sort(compareGalleryItems);
  writeCachedGalleryFirstPage(combined);
  return combined;
}

async function loadNativeGalleryItems() {
  // The native side reads limit as an int (a too-large number silently falls back to 30): page through instead.
  const items = [];
  for (let offset = 0; ;) {
    const page = await loadNativeGalleryItemsPage(offset, 500);
    items.push(...page.items);
    if (!page.hasMore || !page.items.length) return items;
    offset = page.nextOffset;
  }
}

async function loadNativeGalleryItemsPage(offset = 0, limit = GALLERY_RENDER_BATCH_SIZE) {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.listGalleryItems) {
    return { items: [], total: 0, hasMore: false };
  }
  try {
    const result = await nativeBridge.listGalleryItems({ offset, limit });
    const items = Array.isArray(result?.items) ? result.items.map(normalizeNativeGalleryItem) : [];
    return {
      items,
      total: Number(result?.total ?? items.length),
      hasMore: Boolean(result?.hasMore),
      nextOffset: Number(result?.nextOffset ?? offset + items.length),
    };
  } catch (error) {
    console.error(error);
    debugEvent("native-gallery:list-error", { message: error?.message ?? String(error) });
    return { items: [], total: 0, hasMore: false, nextOffset: offset };
  }
}

function normalizeNativeGalleryItem(nativeItem) {
  const width = Number(nativeItem?.width) || null;
  const height = Number(nativeItem?.height) || null;
  const filenameOrUrl = String(nativeItem?.filename ?? nativeItem?.fileUrl ?? "");
  const mediaType = nativeItem?.mediaType
    ?? (/\.(mov|mp4|m4v)(?:$|\?)/i.test(filenameOrUrl) ? "video" : (/\.gif(?:$|\?)/i.test(filenameOrUrl) ? "gif" : "photo"));
  return {
    ...nativeItem,
    id: nativeItem?.id ?? `${nativeItem?.fileUrl ?? "native"}-${nativeItem?.createdAt ?? Date.now()}`,
    fileUrl: nativeItem?.fileUrl ?? null,
    originalFileUrl: nativeItem?.originalFileUrl ?? nativeItem?.fileUrl ?? null,
    thumbnailFileUrl: nativeItem?.thumbnailFileUrl ?? nativeItem?.fileUrl ?? null,
    cameraName: normalizeGalleryCameraName(nativeItem?.cameraName, nativeItem?.filename),
    createdAt: Number(nativeItem?.createdAt) || 0,
    width,
    height,
    aspectRatio: width && height ? width / height : null,
    displayOrientation: width && height && width > height ? "landscape" : "portrait",
    galleryOffset: galleryItemOffset(nativeItem),
    fileBacked: nativeItem?.fileBacked ?? true,
    thumbnailBacked: nativeItem?.thumbnailBacked ?? Boolean(nativeItem?.thumbnailFileUrl && nativeItem.thumbnailFileUrl !== nativeItem.fileUrl),
    processing: Boolean(nativeItem?.processing),
    processingLabel: !DOUBLE_EXPOSURE_AVAILABLE && nativeItem?.processingLabel === "Waiting for second exposure"
      ? "Draft paused" : nativeItem?.processingLabel,
    mediaType,
    source: nativeItem?.source ?? "native",
  };
}

function normalizeGalleryCameraName(cameraName, filename = "") {
  if (typeof cameraName === "string" && cameraName.trim() && cameraName !== "Camera Unknown") {
    const explicit = cameraName.trim();
    const genericCameraMatch = explicit.match(/^camera\s+(\d+)$/i);
    if (!genericCameraMatch) {
      return explicit;
    }
    const filter = state.filterMap.get(`camera-${genericCameraMatch[1]}`);
    if (filter?.name) {
      return filter.name;
    }
  }
  const match = String(filename).match(/analoguecam-(.+)-\d+(?:-raw)?\.(?:jpe?g|gif|mov|mp4|m4v)$/i);
  if (!match) {
    return "Camera";
  }
  return match[1].replace(/-/g, " ").trim() || "Camera";
}

async function loadLegacyGalleryItemsOnce() {
  if (state.legacyGalleryLoaded) {
    return [];
  }
  state.legacyGalleryLoaded = true;
  return loadGalleryItems();
}

function appendUniqueGalleryItems(items, options = {}) {
  const prepend = options.prepend === true;
  const seen = new Set(state.galleryItems.map((item) => item.fileUrl || item.id).filter(Boolean));
  let appended = 0;
  for (const item of items) {
    const key = item.fileUrl || item.id;
    if (!key || seen.has(key)) {
      continue;
    }
    seen.add(key);
    if (prepend) {
      state.galleryItems.unshift(item);
    } else {
      state.galleryItems.push(item);
    }
    appended += 1;
  }
  if (appended) {
    state.galleryItems.sort(compareGalleryItems);
    updateGalleryWindowOffsetsFromItems();
  }
  return appended;
}

function mergeLatestNativeGalleryItems(items) {
  const ids = new Set(items.map(item => item.id));
  const replaced = new Set();
  // Sync can replace the file URL (and delete the old file) without changing the photo ID.
  state.galleryItems = state.galleryItems.filter(item => {
    if (item.source !== "native" || !ids.has(item.id)) return true;
    replaced.add(item.id);
    return false;
  });
  return Math.max(0, appendUniqueGalleryItems(items) - replaced.size);
}

function updateGalleryWindowOffsetsFromItems(options = {}) {
  const preserveNextOffset = options.preserveNextOffset !== false;
  if (!state.galleryItems.length) {
    state.galleryWindowStartOffset = 0;
    state.nativeGalleryOffset = 0;
    return;
  }
  const offsets = state.galleryItems.map(galleryItemOffset).filter(value => value !== null);
  if (offsets.length) {
    state.galleryWindowStartOffset = Math.min(...offsets);
    const lastOffset = Math.max(...offsets);
    state.nativeGalleryOffset = preserveNextOffset
      ? Math.max(state.nativeGalleryOffset, lastOffset + 1)
      : lastOffset + 1;
  }
}

function trimGalleryMetadataWindow(prefer = "end") {
  // Infinite mode must not silently discard loaded cards. The old bounded
  // window depended on equal-height rows, but this gallery is masonry.
  void prefer;
}

function insertGalleryItemAtFront(item) {
  if (!item) {
    return;
  }
  // A developed photo (e.g. the first half of a double exposure) replaces its "processing" tile.
  const existing = item.id ? state.galleryItems.find(galleryItem => galleryItem.id === item.id) : null;
  if (existing) {
    Object.assign(existing, item, {galleryOffset: existing.galleryOffset});
    state.galleryDirty = true;
    return;
  }
  for (const galleryItem of state.galleryItems) {
    if (galleryItemOffset(galleryItem) !== null) {
      galleryItem.galleryOffset = galleryItemOffset(galleryItem) + 1;
    }
  }
  const nextItem = {
    ...item,
    galleryOffset: 0,
  };
  state.galleryItems.unshift(nextItem);
  state.galleryItems.sort(compareGalleryItems);
  state.galleryWindowStartOffset = 0;
  state.nativeGalleryOffset = Math.max(state.nativeGalleryOffset + 1, state.galleryItems.length);
  state.nativeGalleryTotal = Math.max(state.nativeGalleryTotal + 1, state.galleryItems.length);
  state.galleryDirty = true;
  trimGalleryMetadataWindow("start");
}

function isNativeGalleryItem(item) {
  return Boolean(item?.fileBacked && item?.fileUrl);
}

function hasNativeGalleryFile(item) {
  return Boolean(item?.fileUrl);
}

function removeGalleryItemFromState(item) {
  const key = item?.fileUrl || item?.id;
  const previousLength = state.galleryItems.length;
  const removedOffset = galleryItemOffset(item);
  state.galleryItems = state.galleryItems.filter((galleryItem) => {
    const galleryKey = galleryItem.fileUrl || galleryItem.id;
    return galleryKey !== key && galleryItem.id !== item?.id;
  });
  state.galleryRenderedCount = Math.min(state.galleryRenderedCount, state.galleryItems.length);
  galleryEmpty.hidden = state.galleryItems.length > 0;
  if (state.galleryItems.length !== previousLength) {
    if (isNativeGalleryItem(item)) {
      state.nativeGalleryTotal = Math.max(
        state.galleryItems.filter(isNativeGalleryItem).length,
        state.nativeGalleryTotal - 1,
        0,
      );
      state.nativeGalleryOffset = Math.max(0, state.nativeGalleryOffset - 1);
      if (removedOffset !== null) {
        for (const galleryItem of state.galleryItems) {
          const offset = galleryItemOffset(galleryItem);
          if (offset !== null && offset > removedOffset) {
            galleryItem.galleryOffset = offset - 1;
          }
        }
      }
      updateGalleryWindowOffsetsFromItems({ preserveNextOffset: false });
    }
    state.galleryDirty = true;
  }
  return state.galleryItems.length !== previousLength;
}

async function deleteGalleryItemRecord(item, options = {}) {
  if (!state.galleryDb || !item?.id) {
    if (options.required) {
      throw new Error("Local gallery storage is unavailable.");
    }
    return false;
  }
  await deleteGalleryItem(item);
  return true;
}

async function loadMoreGalleryItems() {
  if (state.nativeGalleryLoading) {
    return 0;
  }
  const displayLimit = getGalleryDisplayLimitCount();
  if (Number.isFinite(displayLimit) && state.galleryItems.length >= displayLimit) {
    return 0;
  }
  state.nativeGalleryLoading = true;
  try {
    if (state.nativeGalleryHasMore) {
      let appendedTotal = 0;
      while (state.nativeGalleryHasMore && appendedTotal === 0) {
        const remaining = Number.isFinite(displayLimit)
          ? Math.max(0, displayLimit - state.galleryItems.length)
          : GALLERY_SCROLL_PAGE_SIZE;
        const pageLimit = Math.min(Number.isFinite(displayLimit) ? GALLERY_RENDER_BATCH_SIZE : GALLERY_SCROLL_PAGE_SIZE, remaining);
        if (pageLimit <= 0) {
          return appendedTotal;
        }
        const previousOffset = state.nativeGalleryOffset;
        const page = await loadNativeGalleryItemsPage(state.nativeGalleryOffset, pageLimit);
        state.nativeGalleryOffset = Number(page.nextOffset ?? (state.nativeGalleryOffset + page.items.length));
        state.nativeGalleryHasMore = page.hasMore;
        state.nativeGalleryTotal = page.total;
        appendedTotal += appendUniqueGalleryItems(page.items);
        if (appendedTotal > 0) {
          trimGalleryMetadataWindow("end");
        }
        if (state.nativeGalleryOffset <= previousOffset) {
          break;
        }
      }
      return appendedTotal;
    }

    const legacyItems = await loadLegacyGalleryItemsOnce();
    return appendUniqueGalleryItems(legacyItems);
  } finally {
    state.nativeGalleryLoading = false;
  }
}

async function loadPreviousGalleryItems() {
  if (state.galleryWindowLoadingPrevious || state.nativeGalleryLoading || state.galleryWindowStartOffset <= 0) {
    return 0;
  }
  state.galleryWindowLoadingPrevious = true;
  try {
    const previousOffset = Math.max(0, state.galleryWindowStartOffset - GALLERY_RENDER_BATCH_SIZE);
    const limit = Math.max(0, state.galleryWindowStartOffset - previousOffset);
    if (limit <= 0) {
      return 0;
    }
    const page = await loadNativeGalleryItemsPage(previousOffset, limit);
    state.nativeGalleryTotal = page.total;
    const appended = appendUniqueGalleryItems(page.items, { prepend: true });
    if (appended > 0) {
      trimGalleryMetadataWindow("start");
    }
    return appended;
  } finally {
    state.galleryWindowLoadingPrevious = false;
  }
}

async function loadGalleryToDisplayLimit() {
  const displayLimit = getGalleryDisplayLimitCount();
  if (!Number.isFinite(displayLimit)) {
    return;
  }
  if (!state.galleryLoaded) {
    await loadGalleryOnDemand({ render: false });
  }
  while (state.galleryItems.length < displayLimit && (state.nativeGalleryHasMore || !state.legacyGalleryLoaded)) {
    const appended = await loadMoreGalleryItems();
    if (!appended) {
      break;
    }
  }
}

function getGalleryItemKey(item) {
  return item?.fileUrl || item?.id || item?.filename || "";
}

function clearGalleryLongPress() {
  galleryHoldMenu?.cancel();
  if (state.galleryLongPressTimer) {
    window.clearTimeout(state.galleryLongPressTimer);
    state.galleryLongPressTimer = 0;
  }
  state.galleryLongPressPointerId = null;
}

function beginGalleryLongPress(event, item) {
  if (event.button != null && event.button !== 0) {
    return;
  }
  if (item.processing) {
    return;
  }
  if(state.gallerySelectionMode)return;
  clearGalleryLongPress();
  state.galleryLongPressTriggered = false;
  state.galleryLongPressPointerId = event.pointerId;
  state.galleryLongPressStartX = event.clientX;
  state.galleryLongPressStartY = event.clientY;
  const owner=event.currentTarget;
  state.galleryLongPressTimer = window.setTimeout(() => {
    state.galleryLongPressTimer = 0;
    state.galleryLongPressTriggered = true;
    if(cameraSamplePicker) {previewCameraSampleItem(item);return;}
    if(!galleryHoldMenu)galleryHoldMenu=createGalleryHoldMenu({
      canPreview:value=>!value.processing && !isGalleryVideoItem(value) && !isGalleryGifItem(value),
      canDevelopLightroom:value=>Boolean(getNativePlatform()==='android' && getNativeBridge()?.processPhotoStack &&
        state.filterMap.has('camera-49') && (value.blob || value.fileUrl)),
      onHaptic:cameraBrowserHaptic,
      async onAction(action,value) {
        if(action==='select'){enterGallerySelectionMode(value);return;}
        if(action==='styles'){await openGalleryItem(value);await stylePreviewBrowser.open(value);return;}
        if(action==='frames'){await openGalleryItem(value);openGalleryFrames();return;}
        if(action==='lightroom'){
          await openGalleryItem(value);
          if(state.selectedGalleryItem===value)await applyGalleryPresetToSelectedItem('camera-49',{lightroomEffects:true});
          return;
        }
        if(action==='qr'){await shareGalleryItemsByQr([value]);return;}
        if(action==='delete'){
          if(!window.confirm(galleryDeleteConfirmation([value])))return;
          await deleteGalleryItemFromApp(value);
          if(state.selectedGalleryItem===value)closeGalleryItem();
          renderGalleryWhenTransitionSafe("gallery-hold-delete");
          setStatus("Deleted image.");
          return;
        }
        await setGalleryPhotoFavorite(value,!value.favorite);
        for(const card of galleryGrid.querySelectorAll('[data-gallery-key]')) {
          if(card.dataset.galleryKey!==getGalleryItemKey(value))continue;
          card.querySelector('.mobile-gallery__favorite-dot')?.remove();
          if(value.favorite)addGalleryFavoriteDot(card.querySelector('button'));
        }
      },
    });
    galleryHoldMenu.open(item,event.clientX,event.clientY,owner,event.pointerId);
    state.gallerySwipe.active=false;
  }, 450);
}

function moveGalleryLongPress(event) {
  if(galleryHoldMenu?.move(event))return;
  if (!state.galleryLongPressTimer || event.pointerId !== state.galleryLongPressPointerId) {
    return;
  }
  const dx = Math.abs(event.clientX - state.galleryLongPressStartX);
  const dy = Math.abs(event.clientY - state.galleryLongPressStartY);
  if (Math.max(dx, dy) > 10) {
    clearGalleryLongPress();
  }
}

function finishGalleryLongPress(event) {
  galleryHoldMenu?.end(event);
  clearGalleryLongPress();
}

function enterGallerySelectionMode(item) {
  const key = getGalleryItemKey(item);
  if (!key) {
    return;
  }
  state.gallerySelectionMode = true;
  state.gallerySelectedItemKeys.add(key);
  closeGalleryItem();
  updateGallerySelectionUi();
  renderGalleryWhenTransitionSafe("gallery-selection-enter");
}

function toggleGallerySelectionItem(item) {
  const key = getGalleryItemKey(item);
  if (!key) {
    return;
  }
  if (!state.gallerySelectionMode) {
    enterGallerySelectionMode(item);
    return;
  }

  if (state.gallerySelectedItemKeys.has(key)) {
    state.gallerySelectedItemKeys.delete(key);
  } else {
    state.gallerySelectedItemKeys.add(key);
  }

  if (!state.gallerySelectedItemKeys.size) {
    exitGallerySelectionMode();
    return;
  }

  updateGallerySelectionUi();
  renderGalleryWhenTransitionSafe("gallery-selection-toggle");
}

function exitGallerySelectionMode() {
  clearGalleryLongPress();
  state.gallerySelectionMode = false;
  state.gallerySelectedItemKeys.clear();
  updateGallerySelectionUi();
  renderGalleryWhenTransitionSafe("gallery-selection-exit");
}

function updateGallerySelectionUi() {
  if (!gallerySelectionBar || !gallerySelectionCount) {
    return;
  }
  const count = state.gallerySelectedItemKeys.size;
  gallerySelectionBar.hidden = !state.gallerySelectionMode;
  gallerySelectionCount.textContent = `${count} ${count === 1 ? "image" : "images"} selected`;
}

async function saveGalleryBlob(blob, filename, cameraName = null, options = {}) {
  const nativeBridge = getNativeBridge();
  if (nativeBridge?.writeGalleryItem) {
    try {
      const payload = {
        dataUrl: await blobToDataUrl(blob),
        filename,
        cameraName: cameraName ?? "camera",
      };
      if (options.originalBlob) {
        payload.originalDataUrl = await blobToDataUrl(options.originalBlob);
      }
      const result = await nativeBridge.writeGalleryItem(payload);
      if (result?.item) {
        return result.item;
      }
    } catch (error) {
      console.warn("Native gallery write failed; falling back to IndexedDB.", error);
      debugEvent("native-gallery:write-fallback", { message: error?.message ?? String(error) });
    }
  }

  const thumbnailBlob = await createGalleryThumbnailBlob(blob).catch(() => null);
  return new Promise((resolve, reject) => {
    const item = {
      id: crypto.randomUUID ? crypto.randomUUID() : `${Date.now()}-${Math.random()}`,
      filename,
      blob,
      thumbnailBlob,
      cameraName,
      createdAt: Date.now(),
    };
    const store = galleryStore("readwrite");
    if (!store) {
      reject(new Error("Local gallery storage is unavailable."));
      return;
    }

    const request = store.put(item);
    request.onsuccess = () => resolve(item);
    request.onerror = () => reject(request.error);
  });
}

function saveGalleryItemRecord(nativeItem) {
  return new Promise((resolve, reject) => {
    const item = {
      id: nativeItem.id ?? (crypto.randomUUID ? crypto.randomUUID() : `${Date.now()}-${Math.random()}`),
      filename: nativeItem.filename ?? `native-${Date.now()}.jpg`,
      fileUrl: nativeItem.fileUrl ?? null,
      originalFileUrl: nativeItem.originalFileUrl ?? nativeItem.fileUrl ?? null,
      thumbnailFileUrl: nativeItem.thumbnailFileUrl ?? nativeItem.fileUrl ?? null,
      cameraName: nativeItem.cameraName ?? null,
      createdAt: Number(nativeItem.createdAt) || Date.now(),
      width: Number(nativeItem.width) || null,
      height: Number(nativeItem.height) || null,
      orientation: nativeItem.orientation ?? null,
    };
    const store = galleryStore("readwrite");
    if (!store) {
      reject(new Error("Local gallery storage is unavailable."));
      return;
    }

    const request = store.put(item);
    request.onsuccess = () => resolve(item);
    request.onerror = () => reject(request.error);
  });
}

function deleteGalleryItem(item) {
  return new Promise((resolve, reject) => {
    const store = galleryStore("readwrite");
    if (!store) {
      reject(new Error("Local gallery storage is unavailable."));
      return;
    }

    const request = store.delete(item.id);
    request.onsuccess = () => resolve();
    request.onerror = () => reject(request.error);
  });
}

function saveGalleryItemRecordUpdate(item) {
  return new Promise((resolve, reject) => {
    const store = galleryStore("readwrite");
    if (!store) {
      reject(new Error("Local gallery storage is unavailable."));
      return;
    }

    const request = store.put(item);
    request.onsuccess = () => resolve(item);
    request.onerror = () => reject(request.error);
  });
}







function isGallerySurfaceVisible() {
  if (!isMobileView()) {
    return true;
  }
  return document.body.classList.contains("mobile-gallery-active")
    || state.cameraGalleryDeferred
    || document.body.classList.contains("camera-gallery-peek")
    || document.body.classList.contains("gallery-camera-returning");
}

function isGalleryRenderBlockedByTransition() {
  return state.cameraGalleryTransitioning || document.body.classList.contains("gallery-camera-returning")
    || document.body.classList.contains("gallery-entry-rotating");
}

function requestGalleryRender(reason = "gallery-update", options = {}) {
  state.galleryDirty = true;
  const surfaceVisible = isGallerySurfaceVisible();
  if (isGalleryRenderBlockedByTransition()) {
    scheduleGalleryTransitionEndRender(reason);
    return;
  }
  if (surfaceVisible && state.cameraCaptureInProgress) {
    scheduleGalleryCaptureEndRender(reason);
    return;
  }
  if (options.nextFrame) {
    scheduleGalleryFrameRender(reason);
    return;
  }
  if (options.force || surfaceVisible) {
    renderGallery();
    return;
  }
  scheduleGalleryHiddenRender(reason);
}

function scheduleGalleryCaptureEndRender(reason = "gallery-capture-end") {
  if (state.galleryCaptureEndRenderTimer) {
    return;
  }
  const scheduledAt = performance.now();
  const run = () => {
    state.galleryCaptureEndRenderTimer = 0;
    if (!state.galleryLoaded || !state.galleryDirty) {
      return;
    }
    if (state.cameraCaptureInProgress) {
      state.galleryCaptureEndRenderTimer = window.setTimeout(run, 50);
      return;
    }
    if (isGalleryRenderBlockedByTransition()) {
      scheduleGalleryTransitionEndRender(reason);
      return;
    }
    if (!isGallerySurfaceVisible()) {
      scheduleGalleryHiddenRender(reason);
      return;
    }
    window.requestAnimationFrame(() => {
      if (!state.galleryDirty || state.cameraCaptureInProgress || isGalleryRenderBlockedByTransition() || !isGallerySurfaceVisible()) {
        if (state.galleryDirty) {
          scheduleGalleryCaptureEndRender(reason);
        }
        return;
      }
      const waitMs = performance.now() - scheduledAt;
      const renderMs = renderGallery();
      debugEvent("gallery:capture-end-render", {
        reason,
        waitMs: Math.round(waitMs),
        renderMs: Math.round(renderMs),
        rendered: state.galleryRenderedCount,
      });
    });
  };
  state.galleryCaptureEndRenderTimer = window.setTimeout(run, 50);
}

function renderGalleryWhenTransitionSafe(reason = "gallery-render") {
  const appendOnly = reason === "gallery-render-more";
  if (isGalleryRenderBlockedByTransition()) {
    state.galleryDirty = true;
    scheduleGalleryTransitionEndRender(reason);
    return;
  }
  if (isGallerySurfaceVisible() && state.cameraCaptureInProgress) {
    state.galleryDirty = true;
    scheduleGalleryCaptureEndRender(reason);
    return;
  }
  renderGallery({ appendOnly });
}

function scheduleGalleryTransitionEndRender(reason = "gallery-transition-end") {
  if (state.galleryTransitionEndRenderTimer) {
    return;
  }
  const transitionToken = state.cameraGalleryTransitionToken;
  const transitionStartedAt = state.cameraGalleryOpenStartedAt || performance.now();
  const elapsed = performance.now() - transitionStartedAt;
  const scheduledAt = performance.now();
  const delay = Math.max(0, CAMERA_GALLERY_TRANSITION_MS - elapsed) + 24;
  state.galleryTransitionEndRenderTimer = window.setTimeout(() => {
    state.galleryTransitionEndRenderTimer = 0;
    if (transitionToken !== state.cameraGalleryTransitionToken || (!state.galleryDirty && state.galleryRenderedCount)) {
      return;
    }
    if (isGalleryRenderBlockedByTransition()) {
      scheduleGalleryTransitionEndRender(reason);
      return;
    }
    if (!isGallerySurfaceVisible()) {
      scheduleGalleryHiddenRender(reason);
      return;
    }
    if (state.cameraCaptureInProgress) {
      scheduleGalleryCaptureEndRender(reason);
      return;
    }
    window.requestAnimationFrame(() => {
      if (
        (!state.galleryDirty && state.galleryRenderedCount)
        || !isGallerySurfaceVisible()
        || state.cameraCaptureInProgress
      ) {
        if (state.galleryDirty && state.cameraCaptureInProgress) {
          scheduleGalleryCaptureEndRender(reason);
        }
        return;
      }
      const waitMs = performance.now() - scheduledAt;
      const renderMs = renderGallery();
      state.debug.galleryTransitionEndRenderCount += 1;
      state.debug.lastGalleryTransitionEndRenderWaitMs = Math.round(waitMs);
      state.debug.lastGalleryTransitionEndRenderMs = Math.round(renderMs);
      debugEvent("gallery:transition-end-render", {
        reason,
        waitMs: Math.round(waitMs),
        renderMs: Math.round(renderMs),
        rendered: state.galleryRenderedCount,
        captureInProgress: state.cameraCaptureInProgress,
      });
    });
  }, delay);
}

function scheduleGalleryFrameRender(reason = "gallery-frame") {
  if (state.galleryFrameRenderScheduled) {
    return;
  }
  state.galleryFrameRenderScheduled = true;
  window.requestAnimationFrame(() => {
    state.galleryFrameRenderScheduled = false;
    if (!state.galleryLoaded || !state.galleryDirty) {
      return;
    }
    if (!isGallerySurfaceVisible()) {
      scheduleGalleryHiddenRender(reason);
      return;
    }
    if (isGalleryRenderBlockedByTransition()) {
      scheduleGalleryTransitionEndRender(reason);
      return;
    }
    if (state.cameraCaptureInProgress) {
      scheduleGalleryCaptureEndRender(reason);
      return;
    }
    renderGallery();
    debugEvent("gallery:frame-render", {
      reason,
      rendered: state.galleryRenderedCount,
      captureInProgress: state.cameraCaptureInProgress,
      transitioning: state.cameraGalleryTransitioning,
    });
  });
}

function updateGalleryCountLabel(visibleItems) {
  galleryEmpty.hidden = visibleItems.length > 0;
  if (!galleryCount) return;
  const total = Math.max(state.nativeGalleryTotal || 0, state.galleryItems.length);
  const visibleCount = Math.min(visibleItems.length, total);
  galleryCount.textContent = visibleCount < total
    ? `${visibleCount} of ${total} photos`
    : `${total} ${total === 1 ? "photo" : "photos"}`;
}

// Scrolling only ever adds photos at the end. Rebuilding the whole grid for that (a signature for every
// loaded photo, then a relayout of every tile) got slower the further down you were and blocked drawing
// mid-fling. When the grid already shows exactly the first N photos, just append the new tiles.
function tryAppendGalleryCards() {
  if (cameraSamplePicker || state.gallerySelectionMode) return null;
  const visibleItems = getGalleryVisibleItems();
  const rendered = state.galleryRenderedCount;
  if (!rendered || visibleItems.length <= rendered || shouldVirtualizeGallery(getGalleryVirtualTotal(visibleItems.length))) return null;
  const cards = galleryGrid.children;
  if (cards.length !== rendered) return null;
  const matches = (index) => cards[index]?.dataset?.galleryKey === getGalleryItemKey(visibleItems[index]);
  if (!matches(0) || !matches(rendered - 1) || !matches(Math.floor(rendered / 2))) return null;
  const startedAt = performance.now();
  const fragment = document.createDocumentFragment();
  for (const item of visibleItems.slice(rendered)) {
    const card = createGalleryCard(item, { priorityImage: false, developingImage: null });
    card.__konoCardSignature = galleryCardSignature(item, getGalleryItemKey(item));
    fragment.append(card);
  }
  galleryGrid.append(fragment);
  state.galleryRenderedCount = visibleItems.length;
  state.galleryVirtualEnd = visibleItems.length;
  state.galleryVirtualAbsoluteEnd = visibleItems.length;
  state.galleryDirty = false;
  updateGalleryCountLabel(visibleItems);
  updateGallerySelectionUi();
  return performance.now() - startedAt;
}

function renderGallery(options = {}) {
  cameraSamples?.setActive(!stylePreviewBrowser?.isOpen() && Boolean(cameraBrowser?.isOpen() || cameraSamplePicker || isGallerySurfaceVisible()));
  if (options.appendOnly) {
    const appendedMs = tryAppendGalleryCards();
    if (appendedMs !== null) return appendedMs;
  }
  const renderStartedAt = performance.now();
  // Moving kept cards into the fragment empties the grid, and createGalleryCard reads the grid width
  // (forcing layout), so the browser clamped the scroll to the top: every appended page threw you back
  // to the newest photos. Put the position back once the grid is whole again.
  const savedScroll = { top: mobileGallery.scrollTop, left: mobileGallery.scrollLeft };
  // Loads of tiles that stay are kept (pruneGalleryThumbnailLoads below drops the rest). Cancelling all
  // of them on every render restarted the lower, older tiles each time a page was appended.
  // Cards whose photo already shows are reused as they are; rebuilding them blanked the visible gallery
  // (broken placeholders, then black) on every refresh, e.g. while cloud photos stream in.
  const previousCards = new Map();
  const developingCards = new Map();
  for (const card of galleryGrid.children) {
    if (card.dataset?.galleryKey && card.__konoCardSignature) previousCards.set(card.dataset.galleryKey, card);
    if (card.dataset?.developingCapture) developingCards.set(card.dataset.developingCapture, card);
  }
  const keptSources = new Set();
  const previousObjectUrls = state.galleryObjectUrls;
  state.galleryObjectUrls = [];

  const visibleItems = getGalleryVisibleItems();
  galleryEmpty.hidden = visibleItems.length > 0;
  if (galleryCount) {
    const total = Math.max(state.nativeGalleryTotal || 0, state.galleryItems.length);
    const visibleCount = Math.min(visibleItems.length, total);
    galleryCount.textContent = visibleCount < total
      ? `${visibleCount} of ${total} photos`
      : `${total} ${total === 1 ? "photo" : "photos"}`;
  }

  const windowInfo = getGalleryRenderWindow(visibleItems);
  state.galleryVirtualStart = windowInfo.start;
  state.galleryVirtualEnd = windowInfo.end;
  state.galleryVirtualAbsoluteStart = windowInfo.absoluteStart ?? windowInfo.start;
  state.galleryVirtualAbsoluteEnd = windowInfo.absoluteEnd ?? windowInfo.end;
  state.galleryVirtualTopHeight = windowInfo.topHeight;
  state.galleryVirtualBottomHeight = windowInfo.bottomHeight;
  state.galleryRenderedCount = windowInfo.end - windowInfo.start;
  state.galleryDirty = false;

  const fragment = document.createDocumentFragment();
  if(cameraSamplePicker && windowInfo.start===0) {
    const back=document.createElement('button');back.type='button';back.className='camera-sample-picker-back';
    back.setAttribute('aria-label','Return to Cameras without choosing a sample');back.textContent='×';
    back.addEventListener('click',leaveCameraSamplePicker);fragment.append(back);
  }
  if (windowInfo.topHeight > 0) {
    fragment.append(createGallerySpacer(windowInfo.topHeight, "top"));
  }

  const renderedItems = visibleItems.slice(windowInfo.start, windowInfo.end);
  const priorityImageCount = isGallerySurfaceVisible()
    ? Math.max(getGalleryGridColumnCount() * 2, 4)
    : 0;
  renderedItems.forEach((item, index) => {
    const key = getGalleryItemKey(item);
    const signature = galleryCardSignature(item, key);
    const previous = previousCards.get(key);
    const previousImage = previous?.querySelector("img");
    const showingImage = previousImage?.complete && previousImage.naturalWidth > 0;
    // A tile still waiting for (or loading) its photo is kept too, with its pending load; only a broken
    // one is rebuilt.
    const brokenImage = previousImage?.getAttribute("src") && previousImage.complete && previousImage.naturalWidth === 0;
    const pendingImage = previousImage && !brokenImage && !showingImage;
    if (signature && previous?.__konoCardSignature === signature && (showingImage || pendingImage || previous.querySelector(".mobile-gallery__developing-preview"))) {
      previous.__konoSetItem?.(item);
      previousCards.delete(key);
      if (previousImage?.src) keptSources.add(previousImage.src);
      fragment.append(previous);
      return;
    }
    const card = createGalleryCard(item, {
      priorityImage: index < priorityImageCount,
      developingImage: item.developing ? null : developingCards.get(item.captureId)?.querySelector("img"),
    });
    card.__konoCardSignature = signature;
    fragment.append(card);
  });

  if (!renderedItems.length && visibleItems.length) {
    debugEvent("gallery:render-empty-window", {
      visible: visibleItems.length,
      start: windowInfo.start,
      end: windowInfo.end,
      virtual: Boolean(windowInfo.virtual),
    });
  }

  if (windowInfo.bottomHeight > 0) {
    fragment.append(createGallerySpacer(windowInfo.bottomHeight, "bottom"));
  }

  galleryGrid.replaceChildren(fragment);
  if (!options.resetScroll && (mobileGallery.scrollTop < savedScroll.top - 1 || mobileGallery.scrollLeft < savedScroll.left - 1)) {
    mobileGallery.scrollTop = savedScroll.top;
    mobileGallery.scrollLeft = savedScroll.left;
  }
  pruneGalleryThumbnailLoads();
  for (const url of previousObjectUrls) {
    if (keptSources.has(url)) state.galleryObjectUrls.push(url);
    else URL.revokeObjectURL(url);
  }
  preloadGalleryWindowThumbnails(visibleItems, windowInfo);
  updateGallerySelectionUi();
  const renderMs = performance.now() - renderStartedAt;
  if (renderMs > 16) {
    debugEvent("gallery:render-slow", {
      ms: Math.round(renderMs),
      visible: visibleItems.length,
      rendered: state.galleryRenderedCount,
      virtual: Boolean(windowInfo.virtual),
      surfaceVisible: isGallerySurfaceVisible(),
    });
  }
  return renderMs;
}

function resetGalleryThumbnailObserver() {
  state.galleryThumbnailObserver?.disconnect();
  state.galleryThumbnailObserver = null;
  state.galleryThumbnailLoadGeneration += 1;
  state.galleryThumbnailLoadQueue = [];
  for (const image of state.galleryThumbnailActiveImages) {
    image.__konoGalleryThumbnailFinish?.();
    if (!image.complete) {
      image.removeAttribute("src");
    }
  }
  state.galleryThumbnailActiveImages.clear();
  state.galleryThumbnailLoadsActive = 0;
}

// Drop loads for tiles a render removed; keep everything still on the page.
function pruneGalleryThumbnailLoads() {
  state.galleryThumbnailLoadQueue = state.galleryThumbnailLoadQueue.filter((task) => task.image.isConnected);
  for (const image of [...state.galleryThumbnailActiveImages]) {
    if (image.isConnected) continue;
    image.__konoGalleryThumbnailFinish?.();
    if (!image.complete) image.removeAttribute("src");
  }
  pumpGalleryThumbnailLoads();
}
// Next load = the queued tile nearest the middle of the screen, so what you are looking at loads first.
// Measuring every queued tile forced a full layout per image load (thousands of tiles) and froze the
// gallery. Take the most recently queued tile instead: that is where the scroll currently is.
function takeNearestGalleryThumbnailTask() {
  return state.galleryThumbnailLoadQueue.pop();
}
function pumpGalleryThumbnailLoads() {
  const generation = state.galleryThumbnailLoadGeneration;
  const concurrency = getNativePlatform() === "android" ? GALLERY_ANDROID_THUMBNAIL_LOADS : 6;
  while (state.galleryThumbnailLoadsActive < concurrency && state.galleryThumbnailLoadQueue.length) {
    const task = takeNearestGalleryThumbnailTask();
    if (!task || task.generation !== generation) {
      continue;
    }
    const { image, load } = task;
    state.galleryThumbnailObserver?.unobserve(image);
    state.galleryThumbnailLoadsActive += 1;
    state.galleryThumbnailActiveImages.add(image);
    let settled = false;
    const timeoutId = window.setTimeout(() => finish(), 10_000);
    const finish = () => {
      if (settled) {
        return;
      }
      settled = true;
      window.clearTimeout(timeoutId);
      image.removeEventListener("load", finish);
      image.removeEventListener("error", finish);
      delete image.__konoGalleryThumbnailFinish;
      state.galleryThumbnailActiveImages.delete(image);
      if (generation !== state.galleryThumbnailLoadGeneration) {
        return;
      }
      state.galleryThumbnailLoadsActive = Math.max(0, state.galleryThumbnailLoadsActive - 1);
      window.setTimeout(pumpGalleryThumbnailLoads, 0);
    };
    image.__konoGalleryThumbnailFinish = finish;
    image.addEventListener("load", finish, { once: true });
    image.addEventListener("error", finish, { once: true });
    try {
      load();
    } catch (error) {
      console.error(error);
      finish();
    }
  }
}

function queueGalleryThumbnailLoad(image, load) {
  state.galleryThumbnailLoadQueue.push({
    image,
    load,
    generation: state.galleryThumbnailLoadGeneration,
  });
  pumpGalleryThumbnailLoads();
}

function getGalleryThumbnailObserver() {
  if (state.galleryThumbnailObserver || typeof IntersectionObserver !== "function") {
    return state.galleryThumbnailObserver;
  }
  state.galleryThumbnailObserver = new IntersectionObserver((entries) => {
    for (const entry of entries) {
      const image = entry.target;
      if (!entry.isIntersecting) {
        // Scrolled past before its turn: give the slot to tiles still on screen. It stays observed
        // (the pump unobserves only when a load starts) and queues again if it comes back.
        const queued = state.galleryThumbnailLoadQueue.findIndex((task) => task.image === image);
        if (queued >= 0) {
          const [task] = state.galleryThumbnailLoadQueue.splice(queued, 1);
          image.__konoGalleryThumbnailLoad = task.load;
          image.dataset.galleryThumbnailDeferred = "true";
        }
        continue;
      }
      const load = image.__konoGalleryThumbnailLoad;
      delete image.__konoGalleryThumbnailLoad;
      image.removeAttribute("data-gallery-thumbnail-deferred");
      if (load) {
        queueGalleryThumbnailLoad(image, load);
      }
    }
  }, {
    root: mobileGallery,
    // Start photos ~1.5 screens ahead (on-screen tiles still load first, see takeNearestGalleryThumbnailTask).
    rootMargin: "320px",
    threshold: 0.01,
  });
  return state.galleryThumbnailObserver;
}

function loadGalleryThumbnailNearViewport(image, load) {
  const observer = getGalleryThumbnailObserver();
  if (!observer) {
    queueGalleryThumbnailLoad(image, load);
    return;
  }
  image.dataset.galleryThumbnailDeferred = "true";
  image.__konoGalleryThumbnailLoad = load;
  observer.observe(image);
}

function galleryCardSignature(item, key) {
  try {
    const {percent, videoDevelopmentFailed, videoDevelopmentStage, ...signatureItem} = item;
    const data = JSON.stringify(signatureItem, (name, value) => (value instanceof Blob ? `blob:${value.size}:${value.type}` : value));
    return `${key}|${state.gallerySelectedItemKeys.has(key)}|${pickerPreviewUrls.get(key) || ""}|${doubleExposureProgressLabel(item)}|${data}`;
  } catch {
    return "";
  }
}

function createGalleryCard(item, options = {}) {
  const itemKey = getGalleryItemKey(item);
  const card = document.createElement("article");
  card.className = "mobile-gallery__item";
  card.dataset.galleryKey = itemKey;
  if (item.developing) card.dataset.developingCapture = item.captureId;
  // A reused card follows the newest copy of its item (all listeners below read this binding).
  card.__konoSetItem = (next) => { item = next; };
  applyGalleryCardAspectRatio(card, item);
  card.classList.toggle("is-landscape", isGalleryItemLandscape(item));
  card.classList.toggle("is-processing", Boolean(item.processing));
  card.classList.toggle("is-selected", state.gallerySelectedItemKeys.has(itemKey));

  const button = document.createElement("button");
  button.type = "button";
  if (item.developing) {
    button.setAttribute("aria-disabled", "true");
    button.setAttribute("aria-label", isGalleryVideoItem(item) ? "Video developing" : "Photo developing");
  } else if (isGalleryVideoItem(item) && !item.processing) {
    button.dataset.galleryVideo = "";
    button.setAttribute("aria-label", "Open video");
  }
  let favoriteSwipe = null;
  let favoriteClickBlocked = false;
  // CSS responds to orientation immediately; creation-time axes become stale.
  button.addEventListener('pointerdown', (event) => {
    favoriteClickBlocked = false;
    if (cameraSamplePicker || state.gallerySelectionMode || item.processing || event.button !== 0) return;
    favoriteSwipe = {x:event.clientX, y:event.clientY, landscape:isGalleryLandscapeLayout()};
  });
  button.addEventListener('pointermove', (event) => {
    if(galleryHoldMenu?.isOpen())return;
    if (!favoriteSwipe) return;
    const dx = event.clientX - favoriteSwipe.x, dy = event.clientY - favoriteSwipe.y;
    const distance = favoriteSwipe.landscape ? -dy : dx;
    const cross = favoriteSwipe.landscape ? dx : dy;
    if (distance < 55 || distance < Math.abs(cross) * 1.5) return;
    favoriteSwipe = null;
    favoriteClickBlocked = true;
    clearGalleryLongPress();
    state.gallerySwipe.active = false;
    setGalleryPhotoFavorite(item, !item.favorite).then(() => {
      card.querySelector('.mobile-gallery__favorite-dot')?.remove();
      if (item.favorite) addGalleryFavoriteDot(button);
    }).catch((error) => { console.error(error); setStatus('Unable to save favorite.'); });
  });
  for (const type of ['pointerup','pointercancel']) button.addEventListener(type, () => { favoriteSwipe = null; });
  button.addEventListener("contextmenu", (event) => event.preventDefault());
  button.addEventListener("pointerdown", (event) => beginGalleryLongPress(event, item));
  button.addEventListener("pointermove", moveGalleryLongPress);
  button.addEventListener("pointerup", finishGalleryLongPress);
  button.addEventListener("pointercancel", clearGalleryLongPress);
  button.addEventListener("pointerleave",()=>{if(!galleryHoldMenu?.isOpen())clearGalleryLongPress();});
  button.addEventListener("click", (event) => {
    if (item.developing) return;
    if (favoriteClickBlocked) { event.preventDefault(); favoriteClickBlocked = false; return; }
    if (state.galleryLongPressTriggered) {
      event.preventDefault();
      state.galleryLongPressTriggered = false;
      return;
    }
    if (state.gallerySelectionMode) {
      event.preventDefault();
      toggleGallerySelectionItem(item);
      return;
    }
    if(cameraSamplePicker) {event.preventDefault();assignCameraSampleItem(item);return;}
    if (item.processing) {
      setStatus(item.processingLabel ?? "Photo is still processing.");
      return;
    }
    openGalleryItem(item, {photoOnly: true}).catch((error) => {
      console.error(error);
      setStatus("Selected gallery image is unavailable.");
    });
  });

  const image = document.createElement("img");
  const developingImage = options.developingImage;
  const cover = developingImage?.complete && developingImage.naturalWidth > 0
    ? developingImage.cloneNode(false) : null;
  if (cover) {
    cover.className = "mobile-gallery__developing-preview";
    cover.alt = "";
    cover.setAttribute("aria-hidden", "true");
    cover.addEventListener("animationend", () => cover.remove(), { once: true });
  }
  image.alt = "Local analogue shot";
  image.decoding = "async";
  image.fetchPriority = options.priorityImage ? "high" : "low";
  image.loading = options.priorityImage ? "eager" : "lazy";
  image.addEventListener("load", () => {
    if (!item.width && image.naturalWidth) {
      item.width = image.naturalWidth;
    }
    if (!item.height && image.naturalHeight) {
      item.height = image.naturalHeight;
    }
    if (card.__konoCardSignature) card.__konoCardSignature = galleryCardSignature(item, itemKey);
    if (!pickerPreviewUrls.has(itemKey)) galleryPlaceholders?.remember(itemKey, image);
    applyGalleryCardAspectRatio(card, item);
    card.classList.toggle("is-landscape", isGalleryItemLandscape(item));
    cover?.classList.add("is-revealing");
  });
  image.addEventListener("error", () => {
    handleGalleryImageError(item, card, image);
    if (!image.getAttribute("src")) cover?.remove();
  });
  const loadThumbnail = () => setGalleryThumbnailImage(item, image, card);
  if(pickerPreviewUrls.has(itemKey)) image.src=pickerPreviewUrls.get(itemKey);
  else if (item.developing || cover) {
    image.loading = "eager";
    loadThumbnail();
  } else if (options.priorityImage) {
    queueGalleryThumbnailLoad(image, loadThumbnail);
  } else {
    loadGalleryThumbnailNearViewport(image, loadThumbnail);
  }

  button.append(image);
  applyGalleryPlaceholder(button, image, itemKey);
  if (cover) button.append(cover);
  if (item.developing && isGalleryVideoItem(item)) {
    const progress = document.createElement("span");
    progress.className = "mobile-gallery__video-progress";
    progress.textContent = videoDevelopmentLabel(item);
    button.append(progress);
  }
  if (item.favorite) addGalleryFavoriteDot(button);
  if (state.gallerySelectedItemKeys.has(itemKey)) {
    const badge = document.createElement("span");
    badge.className = "mobile-gallery__selection-check";
    badge.textContent = "✓";
    button.append(badge);
  }
  const pairProgress = doubleExposureProgressLabel(item);
  if ((item.processing || pairProgress) && !item.developing) {
    const overlay = document.createElement("div");
    overlay.className = "mobile-gallery__processing";
    overlay.innerHTML = '<span class="mobile-gallery__spinner" aria-hidden="true"></span><span>Processing</span>';
    if(pairProgress || item.processingLabel)overlay.lastElementChild.textContent=pairProgress || item.processingLabel;
    if(!pairProgress && item.processingLabel)overlay.firstElementChild.hidden=true;
    button.append(overlay);
  }
  card.append(button);
  return card;
}

const galleryPlaceholders = typeof indexedDB === "undefined" ? null : createGalleryPlaceholders();
function applyGalleryPlaceholder(button, image, key) {
  const url = galleryPlaceholders?.get(key);
  if (!url || (image.complete && image.naturalWidth > 0)) return;
  button.style.backgroundImage = `url("${url}")`;
  button.classList.add("has-placeholder");
}
// Cards drawn before the saved previews finished loading get theirs now.
galleryPlaceholders?.ready.then(() => {
  for (const button of document.querySelectorAll("#galleryGrid .mobile-gallery__item button:not(.has-placeholder)")) {
    const image = button.querySelector("img");
    const key = button.closest("[data-gallery-key]")?.dataset.galleryKey;
    if (image && key) applyGalleryPlaceholder(button, image, key);
  }
});

function addGalleryFavoriteDot(button) {
  const dot = document.createElement('span');
  dot.className = 'mobile-gallery__favorite-dot';
  dot.setAttribute('aria-label', 'Favorite photo');
  button.append(dot);
}

async function setGalleryPhotoFavorite(item, favorite) {
  if (item.fileUrl && nativeBridge?.setGalleryFavorite) {
    await nativeBridge.setGalleryFavorite({fileUrl:item.fileUrl, favorite});
  } else {
    const store = galleryStore('readwrite');
    if (!store) throw new Error('Gallery storage unavailable');
    await new Promise((resolve, reject) => {
      store.put({...item, favorite, favoriteUpdatedAt:Date.now()});
      store.transaction.oncomplete = resolve;
      store.transaction.onerror = () => reject(store.transaction.error);
      store.transaction.onabort = () => reject(store.transaction.error);
    });
  }
  item.favorite = favorite;
  item.favoriteUpdatedAt = Date.now();
  cameraSamples?.refreshFavorites();
}

function createGallerySpacer(height, position) {
  const spacer = document.createElement("div");
  spacer.className = "mobile-gallery__spacer";
  spacer.dataset.position = position;
  const safeHeight = Math.max(0, Math.round(height));
  const gap = getGalleryGridGapPx();
  const span = Math.max(1, Math.ceil((safeHeight + gap) / (GALLERY_GRID_ROW_HEIGHT + gap)));
  spacer.style.setProperty("--gallery-spacer-row-span", String(span));
  return spacer;
}

function getGalleryRenderWindow(items) {
  const totalItems = getGalleryVirtualTotal(items.length);
  if (!shouldVirtualizeGallery(totalItems)) {
    return { start: 0, end: items.length, absoluteStart: 0, absoluteEnd: items.length, topHeight: 0, bottomHeight: 0, virtual: false };
  }

  const columns = getGalleryGridColumnCount();
  const rowHeight = getGalleryVirtualRowHeight(columns, items);
  const totalRows = Math.ceil(totalItems / columns);
  const gridTop = galleryGrid.offsetTop || 0;
  const scrollTop = Math.max(0, mobileGallery.scrollTop - gridTop);
  const firstVisibleRow = Math.max(0, Math.floor(scrollTop / rowHeight));
  const visibleRows = Math.max(1, Math.ceil(mobileGallery.clientHeight / rowHeight));
  const startRow = Math.max(0, firstVisibleRow - GALLERY_VIRTUAL_OVERSCAN_ROWS);
  const endRow = Math.min(totalRows, firstVisibleRow + visibleRows + GALLERY_VIRTUAL_OVERSCAN_ROWS);
  const absoluteStart = Math.min(totalItems, startRow * columns);
  const absoluteEnd = Math.min(totalItems, Math.max(absoluteStart + columns, endRow * columns));
  const loadedStart = state.galleryWindowStartOffset;
  const loadedEnd = loadedStart + items.length;
  const start = Math.max(0, Math.min(items.length, absoluteStart - loadedStart));
  const end = Math.max(start, Math.min(items.length, absoluteEnd - loadedStart));
  const rowsBeforeRendered = Math.floor((loadedStart + start) / columns);
  const renderedRows = Math.ceil((end - start) / columns);

  state.galleryVirtualItemHeight = rowHeight;
  return {
    start,
    end,
    absoluteStart,
    absoluteEnd,
    loadedStart,
    loadedEnd,
    topHeight: rowsBeforeRendered * rowHeight,
    bottomHeight: Math.max(0, (totalRows - rowsBeforeRendered - renderedRows) * rowHeight),
    virtual: true,
  };
}

function getGalleryVirtualTotal(loadedCount = getGalleryVisibleItems().length) {
  if (state.galleryDisplayLimit !== "infinite") {
    return loadedCount;
  }
  return Math.max(state.nativeGalleryTotal || 0, state.galleryWindowStartOffset + loadedCount);
}

function shouldVirtualizeGallery(totalItems = getGalleryVirtualTotal()) {
  // Equal-row spacer math is invalid for variable-height masonry cards and
  // caused gaps and scroll jumps. Infinite mode remains explicitly experimental.
  void totalItems;
  return false;
}

function getGalleryGridColumnCount() {
  if (isGalleryLandscapeLayout()) return 1;
  if (state.galleryDisplayLimit !== "infinite") {
    return state.galleryTwoColumn ? 1 : 2;
  }
  const styles = window.getComputedStyle(galleryGrid);
  const template = styles.gridTemplateColumns;
  const columns = template && template !== "none" ? template.split(" ").filter(Boolean).length : 1;
  return Math.max(1, columns || 1);
}

function getGalleryGridGapPx() {
  const styles = window.getComputedStyle(galleryGrid);
  return Number.parseFloat(styles.rowGap || styles.gap || "0") || 0;
}

function getGalleryVirtualRowHeight(columns = getGalleryGridColumnCount(), items = getGalleryVisibleItems()) {
  const measuredItem = galleryGrid.querySelector(".mobile-gallery__item");
  if (measuredItem) {
    const height = measuredItem.getBoundingClientRect().height;
    if (height > 0) {
      return height + getGalleryGridGapPx();
    }
  }

  const gap = getGalleryGridGapPx();
  const styles = window.getComputedStyle(galleryGrid);
  const horizontalPadding = (Number.parseFloat(styles.paddingLeft) || 0) + (Number.parseFloat(styles.paddingRight) || 0);
  const gridWidth = Math.max(1, (galleryGrid.clientWidth || mobileGallery.clientWidth || window.innerWidth || 390) - horizontalPadding);
  const itemWidth = Math.max(1, (gridWidth - gap * Math.max(0, columns - 1)) / columns);
  return (itemWidth / getGalleryEstimatedAspectRatio(items)) + gap;
}

function refreshGalleryVirtualWindowIfNeeded() {
  const items = getGalleryVisibleItems();
  if (!shouldVirtualizeGallery(getGalleryVirtualTotal(items.length))) {
    return;
  }
  const windowInfo = getGalleryRenderWindow(items);
  ensureGalleryWindowItems(windowInfo).catch((error) => console.error(error));
  const changed = windowInfo.start !== state.galleryVirtualStart
    || windowInfo.end !== state.galleryVirtualEnd
    || Math.abs(windowInfo.topHeight - state.galleryVirtualTopHeight) > 2
    || Math.abs(windowInfo.bottomHeight - state.galleryVirtualBottomHeight) > 2;
  if (changed) {
    renderGalleryWhenTransitionSafe("gallery-virtual-refresh");
  }
}

async function ensureGalleryWindowItems(windowInfo = getGalleryRenderWindow(getGalleryVisibleItems())) {
  if (!windowInfo.virtual) {
    return;
  }
  const loadedStart = state.galleryWindowStartOffset;
  const loadedEnd = loadedStart + state.galleryItems.length;
  const shouldLoadPrevious = windowInfo.absoluteStart < loadedStart + GALLERY_RENDER_BATCH_SIZE && loadedStart > 0;
  const shouldLoadNext = windowInfo.absoluteEnd > loadedEnd - GALLERY_RENDER_BATCH_SIZE && state.nativeGalleryHasMore;

  if (shouldLoadPrevious) {
    const appended = await loadPreviousGalleryItems();
    if (appended > 0) {
      renderGalleryWhenTransitionSafe("gallery-window-previous");
      return;
    }
  }

  if (shouldLoadNext) {
    const appended = await loadMoreGalleryItems();
    if (appended > 0) {
      renderGalleryWhenTransitionSafe("gallery-window-next");
    }
  }
}

function isGalleryItemLandscape(item) {
  const width = Number(item?.width);
  const height = Number(item?.height);
  if (width > 0 && height > 0) {
    return width > height;
  }
  return isLandscapeCaptureOrientation(item?.orientation);
}

function getGalleryItemAspectRatio(item) {
  const width = Number(item?.width);
  const height = Number(item?.height);
  if (width > 0 && height > 0) {
    if (isLandscapeCaptureOrientation(item?.orientation) && width < height) {
      return height / width;
    }
    return width / height;
  }
  return isLandscapeCaptureOrientation(item?.orientation)
    ? 1 / GALLERY_THUMBNAIL_ASPECT_RATIO
    : GALLERY_THUMBNAIL_ASPECT_RATIO;
}

function getGalleryEstimatedAspectRatio(items) {
  const sample = items.slice(0, Math.min(items.length, GALLERY_RENDER_BATCH_SIZE));
  if (!sample.length) {
    return GALLERY_THUMBNAIL_ASPECT_RATIO;
  }
  const total = sample.reduce((sum, item) => sum + getGalleryItemAspectRatio(item), 0);
  return Math.max(0.25, Math.min(2.2, total / sample.length));
}

function applyGalleryCardAspectRatio(card, item) {
  const aspect = getGalleryItemAspectRatio(item);
  card.style.setProperty("--gallery-item-aspect", aspect.toFixed(4));
  card.style.setProperty("--gallery-item-row-span", String(getGalleryItemRowSpan(item, aspect)));
}

let galleryRowSpanMetrics = null;
// Grid width, padding and gap read once per frame: reading them per card, right after the previous card's
// style write, forced a full layout for every card (about a second for a big gallery after rotating).
function getGalleryRowSpanMetrics() {
  if (galleryRowSpanMetrics) return galleryRowSpanMetrics;
  const columns = getGalleryGridColumnCount();
  const styles = window.getComputedStyle(galleryGrid);
  const measuredWidth = galleryGrid.clientWidth
    || mobileGallery.clientWidth
    || Number.parseFloat(styles.width)
    || window.innerWidth
    || 390;
  const viewportWidth = Math.max(1, measuredWidth);
  const paddingX = (Number.parseFloat(styles.paddingLeft) || 0) + (Number.parseFloat(styles.paddingRight) || 0);
  const gap = getGalleryGridGapPx();
  const itemWidth = Math.max(1, (viewportWidth - paddingX - gap * Math.max(0, columns - 1)) / columns);
  galleryRowSpanMetrics = {gap, itemWidth};
  window.requestAnimationFrame(() => { galleryRowSpanMetrics = null; });
  return galleryRowSpanMetrics;
}

function getGalleryItemRowSpan(item, aspect = getGalleryItemAspectRatio(item)) {
  const {gap, itemWidth} = getGalleryRowSpanMetrics();
  const safeAspect = Math.max(0.35, Math.min(2.4, Number(aspect) || GALLERY_THUMBNAIL_ASPECT_RATIO));
  const targetHeight = itemWidth / safeAspect;
  return Math.max(1, Math.ceil((targetHeight + gap) / (GALLERY_GRID_ROW_HEIGHT + gap)));
}

function handleGalleryImageError(item, card, image = card?.querySelector("img")) {
  debugEvent("gallery:image-error", {
    id: item.id,
    filename: item.filename,
    fileBacked: isNativeGalleryItem(item),
  });

  if (image && image.dataset.fullImageFallback !== "true") {
    let fallbackUrl = "";
    if (item.fileUrl && item.fileUrl !== item.thumbnailFileUrl) {
      fallbackUrl = getGalleryFileUrl(item.fileUrl, item.cacheBust);
    } else if (item.blob) {
      fallbackUrl = URL.createObjectURL(item.blob);
      state.galleryObjectUrls.push(fallbackUrl);
    }
    if (fallbackUrl) {
      image.dataset.fullImageFallback = "true";
      image.src = fallbackUrl;
      return;
    }
  }

  card?.classList.add("is-preview-unavailable");
  image?.removeAttribute("src");
  const button = card?.querySelector("button");
  if (button && !button.querySelector(".mobile-gallery__preview-error")) {
    const placeholder = document.createElement("span");
    placeholder.className = "mobile-gallery__preview-error";
    placeholder.textContent = "Preview unavailable";
    button.append(placeholder);
  }
}

async function renderMoreGalleryItemsIfNeeded() {
  if (!getGalleryVisibleItems().length) {
    return;
  }
  const horizontal = isGalleryLandscapeLayout();
  const position = horizontal ? mobileGallery.scrollLeft : mobileGallery.scrollTop;
  const viewport = horizontal ? mobileGallery.clientWidth : mobileGallery.clientHeight;
  // Fetch while still 3 screens away: a fast fling used to reach the end before the next page arrived.
  const threshold = Math.max(900, viewport * 1.5);
  const extent = horizontal ? mobileGallery.scrollWidth : mobileGallery.scrollHeight;
  if (position + viewport < extent - threshold) {
    return;
  }

  let visibleItems = getGalleryVisibleItems();
  const needsMoreItems = shouldVirtualizeGallery(getGalleryVirtualTotal(visibleItems.length))
    ? state.galleryVirtualAbsoluteEnd >= state.galleryWindowStartOffset + visibleItems.length - GALLERY_RENDER_BATCH_SIZE
    : state.galleryRenderedCount >= visibleItems.length;
  if (needsMoreItems) {
    const appended = await loadMoreGalleryItems();
    if (!appended) {
      return;
    }
    visibleItems = getGalleryVisibleItems();
  }

  if (shouldVirtualizeGallery(getGalleryVirtualTotal(visibleItems.length)) || state.galleryRenderedCount < visibleItems.length) {
    renderGalleryWhenTransitionSafe("gallery-render-more");
    // Still near the end after this page (a long fling)? Chain the next one without waiting for a scroll event.
    window.setTimeout(scheduleRenderMoreGalleryItems, 60);
  }
}

function scheduleRenderMoreGalleryItems() {
  if (state.galleryRenderMoreScheduled) {
    return;
  }
  state.galleryRenderMoreScheduled = true;
  window.requestAnimationFrame(() => {
    state.galleryRenderMoreScheduled = false;
    refreshGalleryVirtualWindowIfNeeded();
    renderMoreGalleryItemsIfNeeded().catch((error) => console.error(error));
  });
}

function setGalleryThumbnailImage(item, image, card) {
  const preview=cameraSamplePicker && pickerPreviewUrls.get(getGalleryItemKey(item));
  if(preview) {image.src=preview;return;}
  if (item.previewDataUrl) {
    image.src = item.previewDataUrl;
    return;
  }

  if (item.thumbnailFileUrl) {
    image.src = getGalleryFileUrl(item.thumbnailFileUrl, item.cacheBust);
    return;
  }

  if (item.thumbnailBlob) {
    const url = URL.createObjectURL(item.thumbnailBlob);
    state.galleryObjectUrls.push(url);
    image.src = url;
    return;
  }

  image.removeAttribute("src");
  generateGalleryThumbnail(item)
    .then((thumbnailBlob) => {
      if (!thumbnailBlob || !card.isConnected) {
        return;
      }
      item.thumbnailBlob = thumbnailBlob;
      const url = URL.createObjectURL(thumbnailBlob);
      state.galleryObjectUrls.push(url);
      image.src = url;
    })
    .catch(() => handleGalleryImageError(item, card));
}

async function generateGalleryThumbnail(item) {
  const blob = await getGalleryItemBlob(item);
  if (!blob) {
    return null;
  }

  const thumbnailBlob = await createGalleryThumbnailBlob(blob);
  item.thumbnailBlob = thumbnailBlob;
  await saveGalleryItemRecordUpdate(item);
  return thumbnailBlob;
}

async function createGalleryThumbnailBlob(blob) {
  const image = await decodeBlobToImage(blob);
  const sourceWidth = image.naturalWidth || image.width;
  const sourceHeight = image.naturalHeight || image.height;
  if (!sourceWidth || !sourceHeight) {
    throw new Error("Invalid gallery image size.");
  }

  const scale = Math.min(1, GALLERY_THUMBNAIL_MAX_SIDE / Math.max(sourceWidth, sourceHeight));
  const width = Math.max(1, Math.round(sourceWidth * scale));
  const height = Math.max(1, Math.round(sourceHeight * scale));
  const thumbnailCanvas = document.createElement("canvas");
  thumbnailCanvas.width = width;
  thumbnailCanvas.height = height;
  const context = thumbnailCanvas.getContext("2d");
  if (!context) {
    throw new Error("Gallery thumbnail canvas is unavailable.");
  }
  context.drawImage(image, 0, 0, width, height);
  return new Promise((resolve, reject) => {
    thumbnailCanvas.toBlob((thumbnailBlob) => {
      if (thumbnailBlob) {
        resolve(thumbnailBlob);
      } else {
        reject(new Error("Failed to create gallery thumbnail."));
      }
    }, "image/jpeg", GALLERY_THUMBNAIL_QUALITY);
  });
}

function getGalleryItemUrl(item) {
  if (item.blob) {
    return URL.createObjectURL(item.blob);
  }
  if (item.fileUrl) {
    return getGalleryFileUrl(item.fileUrl, item.cacheBust);
  }
  return "";
}

function getGalleryViewerItemUrl(item) {
  if (item?.blob) {
    if (state.selectedGalleryObjectUrl) {
      URL.revokeObjectURL(state.selectedGalleryObjectUrl);
    }
    state.selectedGalleryObjectUrl = URL.createObjectURL(item.blob);
    return state.selectedGalleryObjectUrl;
  }
  return item?.fileUrl ? getGalleryFileUrl(item.fileUrl, item.cacheBust) : "";
}

async function handleGalleryViewerImageError(item, token, retryCurrent) {
  if (token !== state.selectedGalleryLoadToken || !item) {
    return;
  }
  debugEvent("gallery-viewer:image-error", {
    filename: item.filename ?? null,
    fileUrl: item.fileUrl ?? null,
    mediaType: item.mediaType ?? null,
  });
  const bridge = getNativeBridge();
  if (retryCurrent && item.source === "native" && item.id && bridge?.getGalleryItemForViewer) {
    try {
      const {item: current} = await bridge.getGalleryItemForViewer({id: item.id});
      if (token !== state.selectedGalleryLoadToken) return;
      if (current?.fileUrl && (current.fileUrl !== item.fileUrl || current.cacheBust !== item.cacheBust)) {
        const updated = normalizeNativeGalleryItem({...current, galleryOffset: item.galleryOffset});
        mergeLatestNativeGalleryItems([updated]);
        requestGalleryRender("gallery-viewer-recover", {nextFrame: true});
        await openGalleryItem(updated, {retryCurrent: false, photoOnly: galleryViewer.classList.contains("is-photo-only")});
        return;
      }
    } catch (error) {
      console.error(error);
    }
  }
  if (token !== state.selectedGalleryLoadToken) return;
  closeGalleryItem();
  setStatus("Selected gallery image is unavailable.");
}

function revealGalleryViewerForToken(token, options = {}) {
  if (token !== state.selectedGalleryLoadToken) {
    return;
  }
  if (options.showOnLoad) {
    galleryViewer.hidden = false;
  }
}

function applyGalleryViewerMediaAspect(item) {
  const aspect = getGalleryItemAspectRatio(item);
  const safeAspect = Number.isFinite(aspect) && aspect > 0 ? aspect : GALLERY_THUMBNAIL_ASPECT_RATIO;
  galleryViewerImage.style.setProperty("--gallery-viewer-aspect", safeAspect.toFixed(4));
  galleryViewerImage.classList.toggle("is-landscape", safeAspect > 1);
  if (galleryViewerVideo) {
    galleryViewerVideo.style.setProperty("--gallery-viewer-aspect", safeAspect.toFixed(4));
    galleryViewerVideo.classList.toggle("is-landscape", safeAspect > 1);
  }
}

function updateGalleryViewerImageDimensions(item) {
  if(state.galleryPresetDraft?.editRecipe?.nativeStack?.filter?.lightroomEffects)return;
  if (galleryViewerImage.naturalWidth > 0 && galleryViewerImage.naturalHeight > 0) {
    item.width = galleryViewerImage.naturalWidth;
    item.height = galleryViewerImage.naturalHeight;
    applyGalleryViewerMediaAspect(item);
  }
}

function showGalleryViewerItem(item, options = {}) {
  galleryZoom?.reset();
  if (state.selectedGalleryObjectUrl) {
    URL.revokeObjectURL(state.selectedGalleryObjectUrl);
    state.selectedGalleryObjectUrl = "";
  }
  galleryViewerImage.onload = null;
  galleryViewerImage.onerror = null;
  galleryViewerImage.removeAttribute("src");
  galleryViewerImage.classList.remove("is-processing", "is-processing-bnw");
  if (galleryViewerVideo) {
    galleryViewerVideo.onloadedmetadata = null;
    galleryViewerVideo.onerror = null;
    galleryViewerVideo.pause();
    galleryViewerVideo.removeAttribute("src");
    galleryViewerVideo.load();
    galleryViewerVideo.hidden = true;
  }
  galleryViewerImage.hidden = false;
  applyGalleryViewerMediaAspect(item);
  const loadToken = ++state.selectedGalleryLoadToken;
  galleryViewerImage.dataset.loadToken = String(loadToken);
  const url = getGalleryViewerItemUrl(item);
  if (!url) {
    return false;
  }
  revealGalleryViewerForToken(loadToken, options);
  if (isGalleryVideoItem(item) && galleryViewerVideo) {
    galleryViewerImage.hidden = true;
    galleryViewerVideo.hidden = false;
    galleryViewerVideo.dataset.loadToken = String(loadToken);
    galleryViewerVideo.onloadedmetadata = () => {
      galleryViewerVideo.onloadedmetadata = null;
      if (galleryViewerVideo.videoWidth > 0 && galleryViewerVideo.videoHeight > 0) {
        item.width = galleryViewerVideo.videoWidth;
        item.height = galleryViewerVideo.videoHeight;
        applyGalleryViewerMediaAspect(item);
      }
      revealGalleryViewerForToken(loadToken, options);
    };
    galleryViewerVideo.onerror = () => handleGalleryViewerImageError(item, loadToken, options.retryCurrent !== false);
    galleryViewerVideo.src = url;
    galleryViewerVideo.load();
    window.setTimeout(() => revealGalleryViewerForToken(loadToken, options), 500);
    return true;
  }
  galleryViewerImage.onload = () => {
    galleryViewerImage.onload = null;
    updateGalleryViewerImageDimensions(item);
    revealGalleryViewerForToken(loadToken, options);
  };
  galleryViewerImage.onerror = () => handleGalleryViewerImageError(item, loadToken, options.retryCurrent !== false);
  galleryViewerImage.src = url;
  if (galleryViewerImage.complete && galleryViewerImage.naturalWidth > 0) {
    window.setTimeout(() => {
      updateGalleryViewerImageDimensions(item);
      revealGalleryViewerForToken(loadToken, options);
    }, 0);
  }
  window.setTimeout(() => {
    if (galleryViewerImage.complete && galleryViewerImage.naturalWidth > 0) {
      updateGalleryViewerImageDimensions(item);
      revealGalleryViewerForToken(loadToken, options);
    }
  }, 500);
  return true;
}

function getGalleryFileUrl(fileUrl, cacheBust = null) {
  if (!fileUrl) {
    return "";
  }
  const url = window.Capacitor?.convertFileSrc?.(fileUrl) ?? fileUrl;
  if (!cacheBust) {
    return url;
  }
  return `${url}${url.includes("?") ? "&" : "?"}v=${encodeURIComponent(cacheBust)}`;
}

function resolveGalleryCameraName(item) {
  const explicitName = typeof item.cameraName === "string" ? item.cameraName.trim() : "";
  if (explicitName && explicitName.toLowerCase() !== "camera" && explicitName.toLowerCase() !== "unknown") {
    return explicitName;
  }

  const filename = typeof item.filename === "string" ? item.filename : "";
  const cameraIdMatch = filename.match(/camera-(\d+)(?:\D|$)/i);
  if (cameraIdMatch) {
    const filter = state.filters.find((candidate) => candidate.filename === `camera-${cameraIdMatch[1]}`);
    if (filter?.name) {
      return filter.name;
    }
  }

  const filenameMatch = filename.match(/(camera-\d+)/i);
  if (filenameMatch) {
    const filter = state.filterMap.get(filenameMatch[1]);
    if (filter?.name) {
      return filter.name;
    }
  }

  return "";
}

function getFilterFilenameFromGalleryItem(item) {
  if (typeof item?.filterFilename === "string" && state.filterMap.has(item.filterFilename)) {
    return item.filterFilename;
  }
  const filename = typeof item?.filename === "string" ? item.filename : "";
  const match = filename.match(/camera-(\d+)(?:\D|$)/i);
  return match && state.filterMap.has(`camera-${match[1]}`) ? `camera-${match[1]}` : "";
}

function isGalleryGifItem(item) {
  return item?.mediaType === "gif" || /\.gif(?:$|\?)/i.test(String(item?.filename ?? item?.fileUrl ?? ""));
}

function getGalleryPresetFilters() {
  const filters = state.filters.filter((filter) => filter.filename && state.filterMap.has(filter.filename));
  return [
    ...filters.filter((filter) => state.favoriteCameraFilenames.has(filter.filename)),
    ...filters.filter((filter) => !state.favoriteCameraFilenames.has(filter.filename)),
  ];
}

function syncGalleryPresetSelect(item) {
  if (!galleryPresetSelect) {
    return;
  }
  galleryPresetSelect.innerHTML = "";
  if (isGalleryVideoItem(item) || isGalleryGifItem(item)) {
    galleryPresetSelect.disabled = true;
    galleryPresetSelect.title = "Preset editing is available for still photos only.";
    return;
  }
  const currentFilename = getFilterFilenameFromGalleryItem(item);
  const favoriteCount = state.favoriteCameraFilenames.size;

  for (const filter of getGalleryPresetFilters()) {
    const option = document.createElement("option");
    option.value = filter.filename;
    option.textContent = state.favoriteCameraFilenames.has(filter.filename) ? `★ ${filter.name}` : filter.name;
    galleryPresetSelect.append(option);
  }

  galleryPresetSelect.value = currentFilename || lookSelect.value;
  if (!galleryPresetSelect.value && galleryPresetSelect.options.length) {
    galleryPresetSelect.selectedIndex = 0;
  }
  galleryPresetSelect.disabled = !galleryPresetSelect.options.length;
  galleryPresetSelect.title = favoriteCount
    ? "Favorite cameras appear first. Each group follows camera-mode order."
    : "Order matches camera mode.";
}

function syncGalleryGifBoomerangControl(item) {
  const isGif = isGalleryGifItem(item);
  if (galleryGifBoomerangControl) {
    galleryGifBoomerangControl.hidden = !isGif;
  }
  if (galleryGifBoomerangToggle) {
    galleryGifBoomerangToggle.checked = Boolean(item?.gifBoomerang);
    galleryGifBoomerangToggle.disabled = !isGif || !hasNativeGalleryFile(item) || !getNativeBridge()?.setGalleryGifBoomerang;
  }
}

function setGalleryPhotoOnly(enabled) {
  if (state.galleryPhotoOnly === enabled) return;
  state.galleryPhotoOnly = enabled;
  if (enabled) {
    galleryViewer.style.setProperty("--photo-only-turn", document.body.dataset.viewfinderTurn === "270" ? "-90deg" : "90deg");
  }
  galleryViewer.classList.toggle("is-photo-only", enabled);
  galleryViewerImage.setAttribute("aria-pressed", String(enabled));
  syncGalleryOrientation();
}

async function openGalleryItem(item, {retryCurrent = true, photoOnly = false} = {}) {
  cameraSamples?.setActive(false);
  state.selectedGalleryItem = item;
  getNativeBridge()?.setGalleryVideoPlaybackVisible?.({visible:isGalleryVideoItem(item)}).catch(()=>{});
  galleryPreviewStylesButton.hidden=Boolean(item.processing || isGalleryVideoItem(item) || isGalleryGifItem(item));
  galleryViewerImage.removeAttribute("src");
  if (galleryViewerVideo) {
    galleryViewerVideo.pause();
    galleryViewerVideo.onloadedmetadata = null;
    galleryViewerVideo.onerror = null;
    galleryViewerVideo.removeAttribute("src");
    galleryViewerVideo.load();
    galleryViewerVideo.hidden = true;
  }
  clearGalleryPresetDraft();
  clearGalleryProcessingPreview();
  const cameraName = resolveGalleryCameraName(item);
  galleryViewerCamera.textContent = cameraName ? `Shot with ${cameraName}` : "Camera unavailable";
  syncGalleryPresetSelect(item);
  syncGalleryGifBoomerangControl(item);
  setGalleryPhotoOnly(photoOnly && !isGalleryVideoItem(item));
  if (!showGalleryViewerItem(item, {showOnLoad: true, retryCurrent})) {
    closeGalleryItem();
    setStatus("Selected gallery image is unavailable.");
    return;
  }
}

function closeGalleryItem() {
  galleryZoom?.reset();
  setGalleryPhotoOnly(false);
  galleryFrameBrowser?.close();
  stylePreviewBrowser?.close();
  state.selectedGalleryItem = null;
  getNativeBridge()?.setGalleryVideoPlaybackVisible?.({visible:false}).catch(()=>{});
  state.selectedGalleryLoadToken += 1;
  galleryViewerImage.onload = null;
  galleryViewerImage.onerror = null;
  galleryViewerImage.removeAttribute("src");
  galleryViewerImage.hidden = false;
  if (galleryViewerVideo) {
    galleryViewerVideo.onloadedmetadata = null;
    galleryViewerVideo.onerror = null;
    galleryViewerVideo.pause();
    galleryViewerVideo.removeAttribute("src");
    galleryViewerVideo.load();
    galleryViewerVideo.hidden = true;
  }
  clearGalleryPresetDraft();
  clearGalleryProcessingPreview();
  if (state.selectedGalleryObjectUrl) {
    URL.revokeObjectURL(state.selectedGalleryObjectUrl);
    state.selectedGalleryObjectUrl = "";
  }
  galleryViewer.hidden = true;
  galleryViewerCamera.textContent = "";
  if (galleryPresetSelect) {
    galleryPresetSelect.innerHTML = "";
    galleryPresetSelect.disabled = false;
  }
  syncGalleryGifBoomerangControl(null);
}

async function setSelectedGalleryGifBoomerang(enabled) {
  const item = state.selectedGalleryItem;
  const nativeBridge = getNativeBridge();
  if (!item || !isGalleryGifItem(item) || !hasNativeGalleryFile(item) || !nativeBridge?.setGalleryGifBoomerang) {
    setStatus("Boomerang editing is only available for local GIFs.");
    syncGalleryGifBoomerangControl(item);
    return;
  }

  galleryGifBoomerangToggle.disabled = true;
  try {
    const result = await nativeBridge.setGalleryGifBoomerang({
      fileUrl: item.fileUrl,
      originalFileUrl: item.originalFileUrl || item.fileUrl,
      boomerang: Boolean(enabled),
    });
    if (!result?.item) {
      throw new Error("Native GIF update did not return an item.");
    }
    const nextItem = {
      ...result.item,
      cacheBust: Date.now(),
    };
    state.debug.lastGalleryGifBoomerang = {
      at: new Date().toISOString(),
      camera: nextItem.cameraName ?? item.cameraName ?? null,
      boomerang: Boolean(enabled),
      frameCount: result.metrics?.frameCount ?? null,
      outputFrameCount: result.metrics?.outputFrameCount ?? null,
      gifBytes: result.metrics?.gifBytes ?? null,
      normalGifBytes: result.metrics?.normalGifBytes ?? null,
      loopMode: result.metrics?.loopMode ?? (enabled ? "boomerang" : "normal"),
      metrics: result.metrics ?? null,
    };
    persistDebugHistory();
    debugEvent("gallery-gif-boomerang", {
      boomerang: Boolean(enabled),
      frameCount: result.metrics?.frameCount ?? null,
      outputFrameCount: result.metrics?.outputFrameCount ?? null,
      loopMode: result.metrics?.loopMode ?? (enabled ? "boomerang" : "normal"),
    });
    replaceGalleryItem(item, nextItem);
    if (state.selectedGalleryItem === item) {
      state.selectedGalleryItem = nextItem;
      showGalleryViewerItem(nextItem);
      syncGalleryGifBoomerangControl(nextItem);
    }
    renderGalleryWhenTransitionSafe("gallery-gif-boomerang");
    setStatus(enabled ? "Boomerang applied to GIF." : "Boomerang removed from GIF.");
  } catch (error) {
    console.error(error);
    if (state.selectedGalleryItem === item) syncGalleryGifBoomerangControl(item);
    setStatus("Failed to update GIF boomerang.");
  }
}

async function deleteSelectedGalleryItem() {
  const item = state.selectedGalleryItem;
  if (!item) {
    return;
  }

  if (!window.confirm(galleryDeleteConfirmation([item]))) return;
  await deleteGalleryItemFromApp(item);
  if (state.selectedGalleryItem === item) closeGalleryItem();
  renderGalleryWhenTransitionSafe("gallery-delete-selected");
  setStatus("Deleted local gallery image.");
}

async function deleteGalleryItemFromApp(item) {
  const nativeItem = hasNativeGalleryFile(item);
  if (nativeItem) {
    try {
      const result = await getNativeBridge()?.deleteGalleryItem?.({ fileUrl: item.fileUrl });
      debugEvent("native-gallery:delete", {
        id: item.id,
        filename: item.filename,
        deleted: Boolean(result?.deleted),
      });
      if (!result?.deleted) {
        throw new Error("Native gallery file was not deleted.");
      }
    } catch (error) {
      console.error(error);
      debugEvent("native-gallery:delete-error", {
        id: item.id,
        filename: item.filename,
        message: error?.message ?? String(error),
      });
      throw error;
    }
  }
  if (nativeItem) {
    await deleteGalleryItemRecord(item).catch((error) => {
      console.error(error);
      debugEvent("gallery:mirror-delete-error", {
        id: item.id,
        filename: item.filename,
        message: error?.message ?? String(error),
      });
    });
  } else {
    await deleteGalleryItemRecord(item, { required: true });
  }
  removeGalleryItemFromState(item);
}

function galleryDeleteConfirmation(items) {
  const shared = getNativePlatform() === "android" && items.some((item) =>
    Number(item.createdAt) >= Date.parse("2026-10-02T22:00:00Z") && (item.mediaType ?? "photo") === "photo");
  return `Delete ${items.length} ${items.length === 1 ? "image" : "images"}? ${shared
    ? "Shared photos will also be deleted from AWS and all synced phones."
    : "Only app-gallery files will be deleted."} Existing device Photos copies will remain.`;
}

// QR share: the photos upload straight away (not waiting for the favorites-only sync) and the QR holds a
// 7-day download link: one photo downloads directly, several open a small page with every photo.
let qrShareRun = 0;
function closeQrShare() {
  qrShareRun += 1;
  if (qrShareOverlay) qrShareOverlay.hidden = true;
  if (qrShareImage) { qrShareImage.hidden = true; qrShareImage.removeAttribute("src"); }
}

async function shareGalleryItemsByQr(items) {
  const photos = items.filter((item) => hasNativeGalleryFile(item) && item.fileUrl && !item.processing && !isGalleryVideoItem(item) && !isGalleryGifItem(item));
  const bridge = getNativeBridge();
  if (!qrShareOverlay || !bridge?.shareGalleryQr) { setStatus("QR sharing needs the Android app."); return false; }
  if (!photos.length) { setStatus("Pick finished photos to share."); return false; }
  const run = ++qrShareRun;
  qrShareOverlay.hidden = false;
  qrShareImage.hidden = true;
  qrShareCloseButton.textContent = "Cancel";
  qrShareStatus.textContent = `Uploading ${photos.length} ${photos.length === 1 ? "photo" : "photos"}…`;
  try {
    const result = await bridge.shareGalleryQr({ fileUrls: photos.map((item) => item.fileUrl) });
    if (run !== qrShareRun) return false;
    qrShareImage.src = result.qr;
    qrShareImage.hidden = false;
    qrShareCloseButton.textContent = "Done";
    qrShareStatus.textContent = `Scan to download ${result.count === 1 ? "the photo" : `all ${result.count} photos`}. Works for 7 days.`;
    return true;
  } catch (error) {
    console.error(error);
    if (run !== qrShareRun) return false;
    qrShareCloseButton.textContent = "Close";
    qrShareStatus.textContent = `Couldn't share: ${error?.message ?? error}`;
    return false;
  }
}

async function deleteSelectedGalleryItemsFromApp() {
  const selectedKeys = new Set(state.gallerySelectedItemKeys);
  const items = state.galleryItems.filter((item) => selectedKeys.has(getGalleryItemKey(item)));
  if (!items.length) {
    exitGallerySelectionMode();
    return;
  }

  const confirmed = window.confirm(
    galleryDeleteConfirmation(items),
  );
  if (!confirmed) {
    return;
  }

  let deletedCount = 0;
  let failedCount = 0;
  for (const item of items) {
    try {
      await deleteGalleryItemFromApp(item);
      deletedCount += 1;
    } catch (error) {
      failedCount += 1;
      console.error(error);
    }
  }
  state.gallerySelectionMode = false;
  state.gallerySelectedItemKeys.clear();
  updateGallerySelectionUi();
  renderGalleryWhenTransitionSafe("gallery-delete-selection");
  setStatus(failedCount
    ? `Deleted ${deletedCount} ${deletedCount === 1 ? "image" : "images"}; ${failedCount} could not be deleted.`
    : `Deleted ${deletedCount} ${deletedCount === 1 ? "image" : "images"} from app gallery.`);
}

async function saveSelectedGalleryItem() {
  if (state.gallerySaveInProgress) return;
  state.gallerySaveInProgress = true;
  gallerySaveButton.disabled = true;
  try {
    await exportSelectedGalleryItem();
  } finally {
    state.gallerySaveInProgress = false;
    gallerySaveButton.disabled = false;
  }
}

async function exportSelectedGalleryItem() {
  const item = state.selectedGalleryItem;
  if (!item) {
    return;
  }
  if (state.galleryPresetProcessing) {
    setStatus("Still rendering preview. Save after it finishes.");
    return;
  }

  if (state.galleryPresetDraft?.blob) {
    const draft = state.galleryPresetDraft;
    const saved = await saveBlobToNativePhotoLibrary(
      draft.blob,
      draft.filename ?? `kono-edited-${Date.now()}.jpg`,
    );
    if (!saved) {
      setStatus("Failed to save edited photo.");
      return;
    }
    if (draft.transparentBlob && !await saveBlobToNativePhotoLibrary(
      draft.transparentBlob, (draft.filename ?? "kono-ins70.jpg").replace(/\.jpe?g$/i, "") + ".png",
    )) {
      setStatus("JPG saved, but transparent PNG could not be saved. Please retry.");
      return;
    }
    try {
      await replaceSelectedGalleryItemWithDraft(item, draft);
      setStatus("Saved edited photo to KONO CAM album and updated app gallery.");
    } catch (error) {
      console.error(error);
      setStatus("Saved edited photo to KONO CAM album, but failed to update app gallery.");
    }
    return;
  }

  if (item.fileUrl && await saveNativeGalleryItemToPhotos(item)) {
    setStatus("Saved photo to KONO CAM album.");
    return;
  }

  const blob = await getGalleryItemBlob(item);
  if (!blob) {
    setStatus("Selected gallery image is unavailable.");
    return;
  }

  if (await saveBlobToNativePhotoLibrary(blob, item.filename)) {
    setStatus("Saved photo to KONO CAM album.");
    return;
  }

  const file = new File([blob], item.filename, { type: "image/jpeg" });
  if (navigator.canShare?.({ files: [file] })) {
    await navigator.share({ files: [file], title: "Analoguecam photo" });
    return;
  }

  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = item.filename;
  document.body.append(link);
  link.click();
  link.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

async function replaceSelectedGalleryItemWithDraft(item, draft) {
  if (!item || !draft?.blob) {
    return null;
  }

  let nextItem = null;
  const cacheBust = Date.now();
  if (hasNativeGalleryFile(item)) {
    const nativeBridge = getNativeBridge();
    if (!nativeBridge?.replaceGalleryItemData) {
      throw new Error("Native gallery replacement is unavailable.");
    }
    const result = await nativeBridge.replaceGalleryItemData({
      fileUrl: item.fileUrl,
      originalFileUrl: item.originalFileUrl || item.fileUrl,
      dataUrl: await blobToDataUrl(draft.blob),
      transparentDataUrl: draft.transparentBlob ? await blobToDataUrl(draft.transparentBlob) : null,
      filename: draft.filename ?? item.filename,
      cameraName: draft.cameraName ?? item.cameraName ?? "camera",
      filterFilename: draft.filterFilename ?? item.filterFilename ?? "",
      ...(draft.editRecipe ? { editRecipe: draft.editRecipe } : {}),
    });
    nextItem = {
      ...(result?.item ?? item),
      filterFilename: draft.filterFilename ?? item.filterFilename ?? null,
      cacheBust,
    };
  } else {
    const thumbnailBlob = await createGalleryThumbnailBlob(draft.blob).catch(() => item.thumbnailBlob ?? null);
    nextItem = {
      ...item,
      blob: draft.blob,
      thumbnailBlob,
      filename: draft.filename ?? item.filename,
      cameraName: draft.cameraName ?? item.cameraName ?? null,
      filterFilename: draft.filterFilename ?? item.filterFilename ?? null,
      cacheBust,
    };
    await saveGalleryItemRecordUpdate(nextItem);
  }

  replaceGalleryItem(item, nextItem);
  // A completed export belongs to its source, not whichever viewer is now open.
  if (state.selectedGalleryItem === item && state.galleryPresetDraft === draft) {
    state.selectedGalleryItem = nextItem;
    if (galleryViewerCamera) {
      const cameraName = resolveGalleryCameraName(nextItem);
      galleryViewerCamera.textContent = cameraName ? `Shot with ${cameraName}` : "Camera unavailable";
    }
    clearGalleryPresetDraft();
    showGalleryViewerItem(nextItem);
    syncGalleryPresetSelect(nextItem);
  }
  renderGalleryWhenTransitionSafe("gallery-save-edited-item");
  return nextItem;
}

async function saveNativeGalleryItemToPhotos(item) {
  const nativeBridge = getNativeBridge();
  if (!nativeBridge?.saveGalleryItemToPhotos || !item.fileUrl) {
    return false;
  }

  try {
    const result = await nativeBridge.saveGalleryItemToPhotos({ fileUrl: item.fileUrl });
    const saved = Boolean(result?.saved);
    debugEvent("native-gallery:save-to-photos", {
      id: item.id,
      filename: item.filename,
      saved,
    });
    return saved;
  } catch (error) {
    console.error(error);
    debugEvent("native-gallery:save-to-photos-error", {
      id: item.id,
      filename: item.filename,
      message: error?.message ?? String(error),
    });
    return false;
  }
}

async function getGalleryItemBlob(item) {
  if (item.blob) {
    return item.blob;
  }
  const url = getGalleryItemUrl(item);
  if (!url) {
    return null;
  }
  const response = await fetch(url);
  return response.ok ? response.blob() : null;
}

function getGalleryOriginalUrl(item) {
  if (item.originalBlob) {
    if (state.galleryPresetPreviewObjectUrl) {
      URL.revokeObjectURL(state.galleryPresetPreviewObjectUrl);
    }
    state.galleryPresetPreviewObjectUrl = URL.createObjectURL(item.originalBlob);
    return state.galleryPresetPreviewObjectUrl;
  }
  if (item.originalFileUrl) {
    return getGalleryFileUrl(item.originalFileUrl);
  }
  if (item.blob) {
    if (state.galleryPresetPreviewObjectUrl) {
      URL.revokeObjectURL(state.galleryPresetPreviewObjectUrl);
    }
    state.galleryPresetPreviewObjectUrl = URL.createObjectURL(item.blob);
    return state.galleryPresetPreviewObjectUrl;
  }
  return getGalleryItemUrl(item);
}

async function getGalleryOriginalBlob(item) {
  if (item.originalBlob) {
    return item.originalBlob;
  }
  if (item.blob && !item.originalFileUrl) {
    return item.blob;
  }
  const sourceUrl = getGalleryOriginalUrl(item);
  if (!sourceUrl) {
    return null;
  }
  const response = await fetch(sourceUrl);
  return response.ok ? response.blob() : null;
}

function clearGalleryProcessingPreview() {
  galleryViewerImage.classList.remove("is-processing", "is-processing-bnw");
  galleryLightroomProgress.hidden = true;
  if (state.galleryPresetPreviewObjectUrl) {
    URL.revokeObjectURL(state.galleryPresetPreviewObjectUrl);
    state.galleryPresetPreviewObjectUrl = "";
  }
}

function clearGalleryPresetDraft(options = {}) {
  state.galleryPresetRenderToken += 1;
  if (state.galleryPresetDraft?.objectUrl) {
    URL.revokeObjectURL(state.galleryPresetDraft.objectUrl);
  }
  state.galleryPresetDraft = null;
  if (options.cancelProcessing !== false) {
    state.galleryPresetProcessing = false;
  }
}

function showGalleryProcessingPreview(item, filter) {
  clearGalleryProcessingPreview();
  const originalUrl = getGalleryOriginalUrl(item);
  if (originalUrl) {
    galleryViewerImage.src = originalUrl;
  }
  galleryViewerImage.classList.add("is-processing");
  galleryViewerImage.classList.toggle("is-processing-bnw", filter?.groupFilename === "BNW" || Boolean(filter?.isBnw));
}

function getFilterDefaultEffects(filename) {
  const effects = cloneEffectDefaults();
  const filterDefaults = state.filterEffectDefaults.get(filename);

  if (filterDefaults) {
    for (const [effectId, value] of Object.entries(filterDefaults)) {
      const effect = getEffectById(effectId);
      if (!effect || !effects[effectId]) {
        continue;
      }
      effects[effectId].value = value;
      effects[effectId].enabled = value !== effect.defaultValue;
    }
  }

  effects.nomoGrain.value = LOCAL_RECIPE_NAMES.has(state.filterMap.get(filename)?.recipe)
    ? (filterDefaults?.nomoGrain ?? 2) : DEFAULT_NOMO_GRAIN_VALUE;
  effects.nomoGrain.enabled = effects.nomoGrain.value !== getEffectById("nomoGrain").defaultValue;
  applyStoredCameraEffectOverrides(filename, effects);
  return effects;
}



async function applyGalleryPresetToSelectedItem(filename, options = {}) {
  const item = state.selectedGalleryItem;
  const filter = state.filterMap.get(filename);
  if (!item || !filter) {
    return;
  }
  if (isGalleryVideoItem(item) || isGalleryGifItem(item)) {
    setStatus("Preset editing is available for still photos only.");
    syncGalleryPresetSelect(item);
    return;
  }

  if(options.frameId!==undefined && !item.originalBlob && (!item.originalFileUrl || item.originalFileUrl===item.fileUrl)) {
    throw new Error('Frame editing needs the original photo, not an already framed export.');
  }
  const savedRecipe=options.frameId!==undefined
    ? galleryFrameRecipe(state.galleryPresetDraft?.editRecipe||item.editRecipe,getFilterDefaultEffects(filename)) : null;
  const previousFrameDraft=savedRecipe?state.galleryPresetDraft:null;
  const renderToken = ++state.galleryPresetRenderToken;
  state.galleryPresetProcessing = true;
  if(!savedRecipe)clearGalleryPresetDraft({ cancelProcessing: false });
  state.galleryPresetRenderToken = renderToken;
  const lightroomEffects=Boolean(options.lightroomEffects);
  const cameraName=lightroomEffects?'Lightroom Effects':filter.name ?? 'camera';
  if(lightroomEffects) {
    galleryViewerImage.classList.add('is-processing');
    galleryLightroomProgress.hidden = false;
  } else showGalleryProcessingPreview(item, filter);
  setStatus(`Previewing ${cameraName}...`);

  try {
    const sourceFileUrl=lightroomEffects && !item.blob ? item.fileUrl : null;
    let originalBlob=lightroomEffects ? item.blob : await getGalleryOriginalBlob(item).catch(()=>null);
    if(!originalBlob && options.allowDevelopedFallback)originalBlob=await getGalleryItemBlob(item);
    if (!originalBlob && !sourceFileUrl) {
      throw new Error(lightroomEffects ? "Edited gallery image is unavailable." : "Original gallery image is unavailable.");
    }

    const effects = savedRecipe?.effects || getFilterDefaultEffects(filename);
    const overlaySelections = savedRecipe?.overlaySelections || createRandomOverlaySelections();
    const outputFilename = `analoguecam-${filter.filename}-${Date.now()}.jpg`;
    const renderJob = {
      item,
      originalBlob,
      sourceFileUrl,
      lightroomEffects,
      filename,
      filter,
      effects,
      overlaySelections,
      outputFilename,
      cameraName,
      singleUseLabEnabled: state.singleUseLabEnabled,
      stockFrames:Boolean(options.stockFrames),
      focusSoftnessEnabled:state.focusSoftnessEnabled,
      focusSoftnessPercent:getCameraFocusSoftnessPercent(),
      darkGrainEnabled:state.darkGrainEnabled,
      ...(savedRecipe ? {frameId:options.frameId,savedRecipe} : {}),
    };
    const draft = await enqueueGalleryPresetDraftRender(renderToken, renderJob);
    if (!draft || renderToken !== state.galleryPresetRenderToken) {
      return;
    }

    const objectUrl = URL.createObjectURL(draft.blob);
    clearGalleryProcessingPreview();
    if(previousFrameDraft?.objectUrl)URL.revokeObjectURL(previousFrameDraft.objectUrl);
    state.galleryPresetDraft = {
      ...draft,
      objectUrl,
      sourceKey: getGalleryItemKey(item),
    };
    if(lightroomEffects) {
      galleryViewerImage.onload=galleryViewerImage.onerror=null;
      applyGalleryViewerMediaAspect(draft);
    }
    galleryViewerImage.src = objectUrl;
    setStatus(`Previewing ${cameraName}. Tap Save to export.`);
    return true;
  } catch (error) {
    if (renderToken !== state.galleryPresetRenderToken) {
      return;
    }
    console.error(error);
    setStatus(lightroomEffects ? `Lightroom Effects: ${error.message || 'could not develop this photo.'}` : "Failed to preview preset.");
    syncGalleryPresetSelect(item);
    const fallbackUrl = previousFrameDraft?.objectUrl || (lightroomEffects ? getGalleryViewerItemUrl(item) : getGalleryOriginalUrl(item));
    if (fallbackUrl) {
      galleryViewerImage.src = fallbackUrl;
    }
    if(options.frameId!==undefined)throw error;
  } finally {
    if (renderToken === state.galleryPresetRenderToken) {
      state.galleryPresetProcessing = false;
      galleryViewerImage.classList.remove("is-processing", "is-processing-bnw");
      galleryLightroomProgress.hidden = true;
      if (galleryPresetSelect) {
        galleryPresetSelect.disabled = isGalleryVideoItem(item) || isGalleryGifItem(item) || !galleryPresetSelect.options.length;
      }
    }
  }
}

function enqueueGalleryPresetDraftRender(renderToken, job) {
  const run = state.galleryPresetRenderChain
    .catch(() => null)
    .then(async () => {
      if (renderToken !== state.galleryPresetRenderToken) {
        return null;
      }
      const nativeDraft = await processGalleryPresetDraftWithNativeStack(job);
      if (renderToken !== state.galleryPresetRenderToken) {
        return null;
      }
      if (job.lightroomEffects && !nativeDraft) throw new Error('Android development is unavailable.');
      return nativeDraft ?? processGalleryPresetDraftWithWebStack(job);
    });
  state.galleryPresetRenderChain = run.catch(() => null);
  return run;
}

// Long/short ratio the photo was shot at (4:3, 16:9, 1:1, a frame's opening...). Photos developed by this
// build store it in their edit recipe; older unframed ones keep the shape they were developed at.
function galleryShotAspect(item) {
  const stored = Number(item?.editRecipe?.shotAspect);
  if (stored > 0) return stored;
  const width = Number(item?.width), height = Number(item?.height), filename = item?.filterFilename;
  if (!(width > 0 && height > 0) || !filename || filename === "camera-25" || isSquareStyle(filename) || isFramedCamera(filename)) return null;
  return Math.max(width, height) / Math.min(width, height);
}

// Re-edits into an unframed style keep the shot's aspect; framed and fixed-shape styles keep their own.
function shotAspectOutputSize(filename, size, aspect, sourceWidth, sourceHeight) {
  if (!(aspect > 0) || filename === "camera-25" || isSquareStyle(filename) || isFramedCamera(filename)) return size;
  const long = Math.max(size.width, size.height), short = Math.max(1, Math.round(long / aspect));
  return sourceWidth >= sourceHeight ? {width: long, height: short} : {width: short, height: long};
}

async function processGalleryPresetDraftWithNativeStack(job) {
  const nativeBridge = getNativeBridge();
  if (
    !nativeBridge?.processPhotoStack
    || (!job.lightroomEffects && !isNativeFinalStackSaveEligible(job.filename, job.effects, job.singleUseLabEnabled))
  ) {
    return null;
  }

  const lutBytes = await ensureLutBytes(job.filename);
  if (!lutBytes) {
    return null;
  }
  if(job.lightroomEffects) {
    const result=await nativeBridge.processPhotoStack({
      ...(job.sourceFileUrl ? {sourceFileUrl:job.sourceFileUrl} : {dataUrl:await blobToDataUrl(job.originalBlob)}),
      lutBase64:bytesToBase64(lutBytes),
      filename:job.outputFilename,
      highestQuality:true,
      intensity:1,
      filter:{id:job.filter.id,filename:job.filename,name:job.filter.name,lightroomEffects:true},
    });
    if(!result?.dataUrl)return null;
    return {blob:await dataUrlToBlob(result.dataUrl),filename:result.filename ?? job.outputFilename,
      width:result.width,height:result.height,filterFilename:job.filename,cameraName:job.cameraName,editRecipe:result.editRecipe ?? null};
  }
  const image = await decodeBlobToImage(job.originalBlob);
  const shotAspect = galleryShotAspect(job.item);
  const outputSize = shotAspectOutputSize(job.filename,
    getFilterOutputSize(job.filename, image.naturalWidth, image.naturalHeight, getCameraSaveMaxSide()),
    shotAspect, image.naturalWidth, image.naturalHeight);
  const isBnWFamily = job.filter?.groupFilename === "BNW";
  const stock=job.stockFrames?await cameraSampleRecipe(job.filter,null,{focusSoftnessEnabled:job.focusSoftnessEnabled,focusSoftnessPercent:job.focusSoftnessPercent,darkGrainEnabled:job.darkGrainEnabled}):null;
  const frameFilter=job.frameId===undefined?null:makeNativeStackFilterPayload(
    job.frameId==='stock'?job.filter:(job.savedRecipe.filter||job.filter),job.savedRecipe.filter?.singleUseLab??job.singleUseLabEnabled,
    job.savedRecipe.filter?.focusSoftness??job.focusSoftnessEnabled,
    job.savedRecipe.filter?.focusSoftnessPercent??job.focusSoftnessPercent,
    job.savedRecipe.filter?.darkGrain??job.darkGrainEnabled,job.frameId);
  const result = await nativeBridge.processPhotoStack({
    dataUrl: await blobToDataUrl(job.originalBlob),
    lutBase64: bytesToBase64(lutBytes),
    filename: job.outputFilename,
    cameraName: job.cameraName,
    intensity: job.savedRecipe?.intensity ?? (isBnWFamily ? 1 : Number(defaults.intensity) / 100),
    width: outputSize.width,
    height: outputSize.height,
    filter: frameFilter || (stock ? stock.frameFilter||stock.payload.filter : makeNativeStackFilterPayload(job.filter, job.singleUseLabEnabled, job.focusSoftnessEnabled, job.focusSoftnessPercent, job.darkGrainEnabled)),
    previewFrameGeometry:Boolean(job.stockFrames || frameFilter),
    maxSide:getCameraSaveMaxSide(),
    shotAspect,
    effects: job.effects,
    overlaySelections: stock ? stock.payload.overlaySelections : job.overlaySelections,
    ...(job.filter.doubleExposureRecipe ? {doubleExposureRecipe:await miniluxGrSecondRecipe(outputSize,job.overlaySelections,job.focusSoftnessEnabled,job.focusSoftnessPercent,job.darkGrainEnabled)} : {}),
  });
  if (!result?.dataUrl) {
    return null;
  }
  return {
    blob: await dataUrlToBlob(result.dataUrl),
    transparentBlob: result.transparentDataUrl ? await dataUrlToBlob(result.transparentDataUrl) : null,
    filename: result.filename ?? job.outputFilename,
    filterFilename: job.filename,
    cameraName: job.cameraName,
    editRecipe: result.editRecipe ?? null,
  };
}

async function processGalleryPresetDraftWithWebStack(job) {
  if(job.frameId!==undefined)throw new Error('Frame editing requires the Android image processor.');
  const previous = snapshotRenderState();
  try {
    const image = await decodeBlobToImage(job.originalBlob);
    lookSelect.value = job.filename;
    cameraLookSelect.value = job.filename;
    intensitySlider.value = defaults.intensity;
    state.effects = cloneEffectsState(job.effects);
    state.overlaySelections = cloneOverlaySelections(job.overlaySelections);
    await ensureLutTexture(job.filename);
    await ensureCameraOverlayImages(job.filename);
    fitCanvasToFilterOutputSize(job.filename, image.naturalWidth, image.naturalHeight, getMobileSaveMaxSide(image, {
      filterFilename: job.filename,
      effects: job.effects,
      halfSizeSave: state.halfSizeSave,
    }));
    uploadSourceTexture(image);
    state.source = image;
    state.sourceName = job.outputFilename;
    state.sourceResolution = { width: image.naturalWidth, height: image.naturalHeight };
    renderImage();
    const blob = await new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", JPEG_EXPORT_QUALITY));
    if (!blob) {
      throw new Error("Failed to render gallery preset.");
    }
    return {
      blob,
      filename: job.outputFilename,
      filterFilename: job.filename,
      cameraName: job.cameraName,
    };
  } finally {
    restoreRenderState(previous);
  }
}

function replaceGalleryItem(previousItem, nextItem) {
  const previousKey = previousItem?.fileUrl || previousItem?.id;
  const index = state.galleryItems.findIndex((item) => (item.fileUrl || item.id) === previousKey || item.id === previousItem?.id);
  if (index >= 0) {
    state.galleryItems[index] = nextItem;
  } else {
    insertGalleryItemAtFront(nextItem);
  }
}

async function saveBlobToNativePhotoLibrary(blob, filename) {
  const nativeBridge = window.Capacitor?.Plugins?.KonoNativeBridge;
  if (!nativeBridge?.savePhoto) {
    return false;
  }

  try {
    const dataUrl = await blobToDataUrl(blob);
    const result = await nativeBridge.savePhoto({ dataUrl, filename });
    return Boolean(result?.saved);
  } catch (error) {
    console.error(error);
    return false;
  }
}

function blobToDataUrl(blob) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = () => reject(reader.error ?? new Error("Failed to read photo blob."));
    reader.readAsDataURL(blob);
  });
}

function bytesToBase64(bytes) {
  let binary = "";
  const chunkSize = 0x8000;
  for (let offset = 0; offset < bytes.length; offset += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(offset, offset + chunkSize));
  }
  return btoa(binary);
}

function getCaptureLutBase64(filename, bytes) {
  if (!state.lutBase64Cache.has(filename)) {
    state.lutBase64Cache.set(filename, bytesToBase64(bytes));
  }
  return state.lutBase64Cache.get(filename);
}

async function dataUrlToBlob(dataUrl) {
  const response = await fetch(dataUrl);
  return response.blob();
}

function loadFile(file) {
  if (!file || !gl) {
    return;
  }

  loadBlob(file, file.name);
}

async function loadBlob(blob, sourceName = "nomo-edit") {
  setStatus("Loading photo...");
  const image = new Image();
  const url = URL.createObjectURL(blob);

  return new Promise((resolve, reject) => {
    image.onload = async () => {
      try {
        await applyLoadedImage(image, sourceName);
        resolve();
      } catch (error) {
        console.error(error);
        setStatus("Failed to process the photo.");
        reject(error);
      } finally {
        URL.revokeObjectURL(url);
      }
    };

    image.onerror = () => {
      URL.revokeObjectURL(url);
      setStatus("Failed to decode the photo.");
      reject(new Error("Failed to decode the photo."));
    };

    image.src = url;
  });
}

async function applyLoadedImage(image, sourceName = "nomo-edit") {
  state.source = image;
  state.stillImage = image;
  state.sourceResolution = { width: image.naturalWidth, height: image.naturalHeight };
  state.sourceName = sourceName.replace(/\.[^/.]+$/, "") || "nomo-edit";
  state.stillSourceName = state.sourceName;
  uploadSourceTexture(image);
  resetCanvasView();
  await ensureLutTexture(lookSelect.value);
  await ensureCameraOverlayImages(lookSelect.value);
  fitCanvasToFilterOutputSize(lookSelect.value, image.naturalWidth, image.naturalHeight, STILL_IMAGE_MAX_SIDE);
  renderImage();
  setStatus(`${state.filterMap.get(lookSelect.value)?.name ?? lookSelect.value} loaded.`);
}

function fitCanvasToImage(image) {
  fitCanvasToSize(image.naturalWidth, image.naturalHeight, STILL_IMAGE_MAX_SIDE);
}

function fitCanvasToFilterOutputSize(filename, sourceWidth, sourceHeight, maxSide) {
  const size = getFilterOutputSize(filename, sourceWidth, sourceHeight, maxSide);
  fitCanvasToSize(size.width, size.height, maxSide);
}

function getFilterOutputSize(filename, sourceWidth, sourceHeight, maxSide) {
  // Only full resolution asks for more than 4032 px: then sizes grow to it instead of stopping at the
  // 4032 px base or a frame's artwork size. Native processing never upscales past the captured photo.
  const grow = maxSide > MOBILE_SAVE_MAX_SIDE;
  const fit = (width, height) => grow
    ? { width: Math.max(1, Math.round(width * maxSide / Math.max(width, height))), height: Math.max(1, Math.round(height * maxSide / Math.max(width, height))) }
    : fitSizeWithinMax(width, height, maxSide);
  if (filename === "camera-25") {
    const long = grow ? maxSide : Math.min(Math.max(sourceWidth, sourceHeight), maxSide);
    const short = Math.round(long * 0.41841003);
    return sourceWidth > sourceHeight ? { width: long, height: short } : { width: short, height: long };
  }
  if (isSquareStyle(filename)) {
    const side = grow ? maxSide : Math.min(Math.max(sourceWidth, sourceHeight), maxSide);
    return { width: side, height: side };
  }
  const sizingImage = getCameraStackSizingImage(filename);
  if (!sizingImage) {
    return fit(sourceWidth, sourceHeight);
  }

  const width = sizingImage.naturalWidth || sizingImage.width;
  const height = sizingImage.naturalHeight || sizingImage.height;
  if (!width || !height) {
    return fit(sourceWidth, sourceHeight);
  }

  return fit(width, height);
}

function fitSizeWithinMax(width, height, maxSide) {
  const longestSide = Math.max(width, height);
  const scale = Math.min(1, maxSide / longestSide);
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale)),
  };
}

function getCameraStackSizingImage(filename) {
  const filter = state.filterMap.get(filename);
  if (!filter || isFrameDisabledCamera(filter)) {
    return null;
  }

  if (isFrameCroppedToPhotoCamera(filter)) {
    return null;
  }

  if (isSourceAspectBlendCamera(filter)) {
    return null;
  }

  const frameEffect = (filter.filters ?? []).find((effect) => String(effect.type ?? "").toLowerCase() === "frame" && effect.params?.region);
  const overlays = state.currentCameraOverlayImages;
  if (frameEffect && overlays?.frame?.length) {
    return pickOverlayImage(overlays.frame, stableOverlayIndex(frameEffect.raw, overlays.frame.length));
  }
  // Frame artwork not loaded (Rainbow skips the web overlay load): the recipe region carries the canvas size.
  const region = String(frameEffect?.params?.region ?? "").split("|").map(Number);
  if (frameEffect && filter.overlayAssets?.frame?.length && region.length === 6 && region[0] > 0 && region[3] > 0) {
    return {naturalWidth: region[0], naturalHeight: region[3]};
  }
  if (!overlays) {
    return null;
  }

  const fillBlendEffect = (filter.filters ?? []).find((effect) => {
    if (String(effect.type ?? "").toLowerCase() !== "blend") {
      return false;
    }
    const fillMode = String(effect.params?.fillmode ?? "").toLowerCase();
    return fillMode === "fill" || effect.params?.replace === "1";
  });
  if (fillBlendEffect && overlays.blend?.length) {
    return pickOverlayImage(overlays.blend, stableOverlayIndex(fillBlendEffect.raw, overlays.blend.length));
  }

  return null;
}

function fitCanvasToSize(width, height, maxSide) {
  const { width: nextWidth, height: nextHeight } = fitSizeWithinMax(width, height, maxSide);
  if (canvas.width === nextWidth && canvas.height === nextHeight) {
    return;
  }

  canvas.width = nextWidth;
  canvas.height = nextHeight;
  updateCanvasDisplaySize();
  ensureLookupTarget(canvas.width, canvas.height);
  ensureEffectsTarget(canvas.width, canvas.height);
}

function updateCanvasDisplaySize() {
  if (!canvas.width || !canvas.height || !workspace) {
    return;
  }

  const workspaceStyles = window.getComputedStyle(workspace);
  const horizontalPadding = Number.parseFloat(workspaceStyles.paddingLeft) + Number.parseFloat(workspaceStyles.paddingRight);
  const verticalPadding = Number.parseFloat(workspaceStyles.paddingTop) + Number.parseFloat(workspaceStyles.paddingBottom);
  const availableWidth = Math.max(0, workspace.clientWidth - horizontalPadding);
  const availableHeight = Math.max(0, workspace.clientHeight - verticalPadding);

  if (!availableWidth || !availableHeight) {
    return;
  }

  const imageRatio = canvas.width / canvas.height;
  let displayWidth = Math.min(availableWidth, canvas.width);
  let displayHeight = displayWidth / imageRatio;

  if (displayHeight > availableHeight) {
    displayHeight = Math.min(availableHeight, canvas.height);
    displayWidth = displayHeight * imageRatio;
  }

  canvas.style.width = `${canvas.width}px`;
  canvas.style.height = `${canvas.height}px`;
  canvas.style.maxWidth = `${displayWidth}px`;
  canvas.style.maxHeight = `${displayHeight}px`;
  updateCanvasViewTransform();
}

function uploadSourceTexture(image) {
  fitCanvasToImage(image);
  uploadSourceTexturePixels(image);
}

function uploadSourceTexturePixels(source) {
  initializeWebRenderer();
  if (state.sourceTexture) {
    gl.activeTexture(gl.TEXTURE0);
    gl.bindTexture(gl.TEXTURE_2D, state.sourceTexture);
    gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source);
    return;
  }

  state.sourceTexture = gl.createTexture();
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, state.sourceTexture);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source);
}

async function ensureLutTexture(filename) {
  initializeWebRenderer();
  if (!filename || (state.selectedFilterFilename === filename && state.lutTexture)) {
    return;
  }

  const rgbBytes = await ensureLutBytes(filename);
  uploadLutTexture(rgbBytes);
  state.lutRgbBytes = rgbBytes;
  state.selectedFilterFilename = filename;
}

async function ensureLutBytes(filename) {
  if (!filename) {
    return null;
  }
  if (state.lutByteCache.has(filename)) {
    return state.lutByteCache.get(filename);
  }
  if (state.lutBytePromises.has(filename)) {
    return state.lutBytePromises.get(filename);
  }

  const loadPromise = loadLutBytes(filename);
  state.lutBytePromises.set(filename, loadPromise);
  try {
    const rgbBytes = await loadPromise;
    state.lutByteCache.set(filename, rgbBytes);
    return rgbBytes;
  } finally {
    state.lutBytePromises.delete(filename);
  }
}

async function loadLutBytes(filename) {
  const filter = state.filterMap.get(filename);

  if (filter?.custom) {
    setStatus(`Generating ${filter.name}...`);
    return generateCustomLut(filter.recipe);
  }

  setStatus(`Decrypting ${filter?.name ?? filename}...`);
  const lutPath = filter?.lutPath ? `${CAMERA_ASSETS_ROOT}/${filter.lutPath}` : null;
  if (!lutPath) {
    throw new Error(`Camera ${filename} does not define a LUT asset.`);
  }
  const response = await fetch(lutPath);
  if (!response.ok) {
    throw new Error(`Failed to load LUT ${filename}: ${response.status}`);
  }
  const encrypted = await response.arrayBuffer();
  return decryptNomoLut(encrypted);
}

async function decryptNomoLut(encryptedBuffer) {
  const encrypted = new Uint8Array(encryptedBuffer);
  if (encrypted.byteLength % 16 !== 0) {
    throw new Error("Encrypted LUT length is not a multiple of 16.");
  }

  const decryptedBuffer = await crypto.subtle.decrypt({ name: "AES-CBC", iv: ZERO_IV }, state.aesKey, encrypted);
  const decrypted = new Uint8Array(decryptedBuffer);

  if (decrypted.byteLength < LUT_PIXEL_BYTES) {
    throw new Error(`Decrypted LUT is too small: ${decrypted.byteLength}`);
  }

  const rgb = decrypted.slice(0, LUT_PIXEL_BYTES);
  for (let index = 0; index + 2 < rgb.length; index += 3) {
    const red = rgb[index];
    rgb[index] = rgb[index + 2];
    rgb[index + 2] = red;
  }

  return rgb;
}

function uploadLutTexture(rgbBytes) {
  if (state.lutTexture) {
    gl.deleteTexture(state.lutTexture);
  }

  state.lutTexture = gl.createTexture();
  gl.activeTexture(gl.TEXTURE1);
  gl.bindTexture(gl.TEXTURE_2D, state.lutTexture);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, LUT_WIDTH, LUT_HEIGHT, 0, gl.RGB, gl.UNSIGNED_BYTE, rgbBytes);
}

function ensureLookupTarget(width, height) {
  state.lookupTarget = ensureRenderTarget(state.lookupTarget, width, height);
}

function ensureEffectsTarget(width, height) {
  state.effectsTarget = ensureRenderTarget(state.effectsTarget, width, height);
}

function ensureRenderTarget(target, width, height) {
  initializeWebRenderer();
  if (target && target.width === width && target.height === height) {
    return target;
  }

  if (target) {
    gl.deleteTexture(target.texture);
    gl.deleteFramebuffer(target.framebuffer);
  }

  const texture = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D, texture);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, width, height, 0, gl.RGBA, gl.UNSIGNED_BYTE, null);

  const framebuffer = gl.createFramebuffer();
  gl.bindFramebuffer(gl.FRAMEBUFFER, framebuffer);
  gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, texture, 0);
  gl.bindFramebuffer(gl.FRAMEBUFFER, null);

  return { width, height, texture, framebuffer };
}

function renderImage(options = {}) {
  if (!state.source || !state.sourceTexture || !gl || !state.geometry) {
    return;
  }

  if (!state.cameraActive) {
    cameraShell.hidden = true;
  }

  if (state.showingOriginal) {
    renderBlit(state.sourceTexture);
  } else {
    renderLookupStage();
    renderEffectsStage();
    if (options.livePreview) {
      renderBlit(state.effectsTarget.texture);
    } else {
      renderPostEffectsStage(options);
    }
  }

  canvas.style.display = "block";
  emptyState.style.display = "none";
  resetButton.disabled = false;
  toggleEditsButton.disabled = false;
  downloadButton.disabled = state.showingOriginal;
}

function renderLookupStage() {
  const selectedFilter = state.filterMap.get(lookSelect.value);
  const isBnWFamily = selectedFilter?.groupFilename === "BNW";
  const effectiveIntensity = isBnWFamily ? 1 : Number(intensitySlider.value) / 100;

  gl.bindFramebuffer(gl.FRAMEBUFFER, state.lookupTarget.framebuffer);
  gl.viewport(0, 0, state.lookupTarget.width, state.lookupTarget.height);
  gl.clearColor(0, 0, 0, 1);
  gl.clear(gl.COLOR_BUFFER_BIT);
  gl.useProgram(state.programs.lookup);
  gl.bindVertexArray(state.geometry.vao);

  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, state.sourceTexture);
  gl.uniform1i(state.uniforms.lookup.image, 0);

  gl.activeTexture(gl.TEXTURE1);
  gl.bindTexture(gl.TEXTURE_2D, state.lutTexture);
  gl.uniform1i(state.uniforms.lookup.lut, 1);
  gl.uniform1f(state.uniforms.lookup.intensity, effectiveIntensity);
  gl.uniform1f(state.uniforms.lookup.gridsize, LUT_HEIGHT);
  gl.uniform1f(state.uniforms.lookup.texwidth, LUT_WIDTH);
  gl.uniform1f(state.uniforms.lookup.isBnW, isBnWFamily ? 1 : 0);
  gl.uniformMatrix4fv(state.uniforms.lookup.colorMatrix, false, COLOR_MATRIX);
  gl.drawArrays(gl.TRIANGLES, 0, 6);
}

function renderEffectsStage() {
  gl.bindFramebuffer(gl.FRAMEBUFFER, state.effectsTarget.framebuffer);
  gl.viewport(0, 0, state.effectsTarget.width, state.effectsTarget.height);
  gl.clearColor(0, 0, 0, 1);
  gl.clear(gl.COLOR_BUFFER_BIT);
  gl.useProgram(state.programs.effects);
  gl.bindVertexArray(state.geometry.vao);

  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, state.lookupTarget.texture);
  gl.uniform1i(state.uniforms.effects.image, 0);
  gl.uniform2f(state.uniforms.effects.texelSize, 1 / canvas.width, 1 / canvas.height);
  gl.uniform1f(state.uniforms.effects.exposure, state.effects.exposure.value);
  gl.uniform1f(state.uniforms.effects.contrast, state.effects.contrast.value);
  gl.uniform1f(state.uniforms.effects.saturation, state.effects.saturation.value);
  gl.uniform1f(state.uniforms.effects.temperature, state.effects.temperature.value);
  gl.uniform1f(state.uniforms.effects.tint, state.effects.tint.value);
  gl.uniform1f(state.uniforms.effects.fade, state.effects.fade.value);
  gl.uniform1f(state.uniforms.effects.highlight, state.effects.highlight.value);
  gl.uniform1f(state.uniforms.effects.shadow, state.effects.shadow.value);
  gl.uniform1f(state.uniforms.effects.sharpen, state.effects.sharpen.value);
  gl.uniform1f(state.uniforms.effects.vignette, 0);
  gl.drawArrays(gl.TRIANGLES, 0, 6);
}

function renderPostEffectsStage(options = {}) {
  const rgba = new Uint8Array(canvas.width * canvas.height * 4);
  gl.bindFramebuffer(gl.FRAMEBUFFER, state.effectsTarget.framebuffer);
  gl.readPixels(0, 0, canvas.width, canvas.height, gl.RGBA, gl.UNSIGNED_BYTE, rgba);

  let output = rgba;

  const includeNomoOverlays = options.includeNomoOverlays ?? !state.cameraActive;
  const includeCameraStack = options.includeCameraStack ?? includeNomoOverlays;
  if (includeNomoOverlays && isRainbowFilterSelected()) {
    output = applyRainbowCameraPass(output, canvas.width, canvas.height);
  }

  if (includeNomoOverlays && hasNomoOverlayEffects({ includeCameraStack })) {
    output = compositeNomoOverlays(output, { includeCameraStack });
  }

  uploadGrainTexture(output);
  renderBlit(state.grainTexture);
}

async function renderNativeProcessedImageWithCpuStack(image, width, height, options = {}) {
  const outputCanvas = document.createElement("canvas");
  outputCanvas.width = width;
  outputCanvas.height = height;
  const context = outputCanvas.getContext("2d", { willReadFrequently: true });
  if (!context) {
    throw new Error("Unable to create CPU save canvas.");
  }

  context.drawImage(image, 0, 0, width, height);
  let imageData = context.getImageData(0, 0, width, height);
  let output = applyCpuManualEffects(new Uint8Array(imageData.data), width, height, state.effects);

  const includeNomoOverlays = options.includeNomoOverlays ?? true;
  const includeCameraStack = options.includeCameraStack ?? includeNomoOverlays;
  if (includeNomoOverlays && isRainbowFilterSelected()) {
    output = applyRainbowCameraPass(output, width, height);
  }

  if (includeNomoOverlays && hasNomoOverlayEffects({ includeCameraStack })) {
    output = compositeNomoOverlays(output, { includeCameraStack, width, height });
  }

  imageData = context.createImageData(width, height);
  imageData.data.set(output);
  context.putImageData(imageData, 0, 0);
  return new Promise((resolve, reject) => {
    outputCanvas.toBlob((blob) => {
      if (blob) {
        resolve(blob);
      } else {
        reject(new Error("CPU camera save did not produce a blob."));
      }
    }, "image/jpeg", JPEG_EXPORT_QUALITY);
  });
}

function applyCpuManualEffects(rgba, width, height, effects) {
  const exposure = Number(effects.exposure?.value ?? 0);
  const contrast = Number(effects.contrast?.value ?? 0);
  const saturation = Number(effects.saturation?.value ?? 0);
  const temperature = Number(effects.temperature?.value ?? 0);
  const tint = Number(effects.tint?.value ?? 0);
  const fade = Number(effects.fade?.value ?? 0);
  const highlight = Number(effects.highlight?.value ?? 0);
  const shadow = Number(effects.shadow?.value ?? 0);
  const sharpen = Number(effects.sharpen?.value ?? 0);
  const exposureScale = Math.pow(2, exposure);
  const output = new Uint8Array(rgba.length);

  for (let index = 0; index < rgba.length; index += 4) {
    let r = (rgba[index] / 255) * exposureScale;
    let g = (rgba[index + 1] / 255) * exposureScale;
    let b = (rgba[index + 2] / 255) * exposureScale;

    r = clamp01((r - 0.5) * (1 + contrast) + 0.5);
    g = clamp01((g - 0.5) * (1 + contrast) + 0.5);
    b = clamp01((b - 0.5) * (1 + contrast) + 0.5);

    const luma = (0.2126 * r) + (0.7152 * g) + (0.0722 * b);
    r = clamp01(luma + (r - luma) * (1 + saturation));
    g = clamp01(luma + (g - luma) * (1 + saturation));
    b = clamp01(luma + (b - luma) * (1 + saturation));

    r = clamp01(r + (temperature * 0.12) + (tint * 0.05));
    g = clamp01(g + (temperature * 0.03) + (tint * -0.08));
    b = clamp01(b + (temperature * -0.12) + (tint * 0.05));

    const adjustedLuma = (0.2126 * r) + (0.7152 * g) + (0.0722 * b);
    const highlightMask = smoothstep(0.45, 1.0, adjustedLuma) * highlight;
    const shadowMask = (1 - smoothstep(0.0, 0.55, adjustedLuma)) * shadow;
    r = r * (1 - (0.16 * highlightMask));
    g = g * (1 - (0.16 * highlightMask));
    b = b * (1 - (0.16 * highlightMask));
    r = r * (1 - shadowMask) + Math.pow(Math.max(r, 0), 0.85) * shadowMask;
    g = g * (1 - shadowMask) + Math.pow(Math.max(g, 0), 0.85) * shadowMask;
    b = b * (1 - shadowMask) + Math.pow(Math.max(b, 0), 0.85) * shadowMask;

    r = r * (1 - fade) + ((r * 0.88) + 0.12) * fade;
    g = g * (1 - fade) + ((g * 0.88) + 0.12) * fade;
    b = b * (1 - fade) + ((b * 0.88) + 0.12) * fade;

    output[index] = clampByte(r * 255);
    output[index + 1] = clampByte(g * 255);
    output[index + 2] = clampByte(b * 255);
    output[index + 3] = rgba[index + 3];
  }

  if (sharpen > 0) {
    return applyCpuSharpen(output, width, height, sharpen);
  }
  return output;
}

function applyCpuSharpen(rgba, width, height, amount) {
  const output = new Uint8Array(rgba.length);
  output.set(rgba);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const index = (y * width + x) * 4;
      for (let channel = 0; channel < 3; channel++) {
        const center = rgba[index + channel];
        const north = rgba[((Math.max(0, y - 1) * width + x) * 4) + channel];
        const south = rgba[((Math.min(height - 1, y + 1) * width + x) * 4) + channel];
        const west = rgba[((y * width + Math.max(0, x - 1)) * 4) + channel];
        const east = rgba[((y * width + Math.min(width - 1, x + 1)) * 4) + channel];
        const blur = (north + south + west + east) * 0.25;
        output[index + channel] = clampByte(center + (center - blur) * amount * 1.6);
      }
    }
  }
  return output;
}

function isRainbowFilterSelected() {
  return state.filterMap.get(lookSelect.value)?.id === RAINBOW_CAMERA_ID;
}

function applyRainbowCameraPass(rgba, width, height) {
  const colorIndex = selectRainbowColorIndex(rgba, width, height, state.overlaySelections?.rainbowFallback ?? 0);
  const color = RAINBOW_CONFIG.colors[colorIndex]?.rgb ?? RAINBOW_CONFIG.colors[0].rgb;
  const output = new Uint8Array(rgba.length);

  for (let index = 0; index < rgba.length; index += 4) {
    const r = clampByte(applyRainbowSoftLight(rgba[index] / 255, color[0], 0.3) * 255);
    const g = clampByte(applyRainbowSoftLight(rgba[index + 1] / 255, color[1], 0.3) * 255);
    const b = clampByte(applyRainbowSoftLight(rgba[index + 2] / 255, color[2], 0.3) * 255);
    output[index] = r;
    output[index + 1] = g;
    output[index + 2] = b;
    output[index + 3] = rgba[index + 3];
  }

  return output;
}

function uploadGrainTexture(rgba) {
  if (!state.grainTexture) {
    state.grainTexture = gl.createTexture();
  }

  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, state.grainTexture);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
  gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1);
  gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, canvas.width, canvas.height, 0, gl.RGBA, gl.UNSIGNED_BYTE, rgba);
}

function hasNomoOverlayEffects(options = {}) {
  const includeCameraStack = options.includeCameraStack ?? true;
  const filter = selectedStackFilter(state.filterMap.get(lookSelect.value));
  const cameraOverlayAssets = filter?.overlayAssets ?? {};
  const hasEnabledFrameAssets = !isFrameDisabledCamera(filter) && Boolean(cameraOverlayAssets.frame?.length);
  return (
    state.effects.nomoGrain?.value > 0 ||
    state.effects.dust?.value > 0 ||
    state.effects.lightLeak?.value > 0 ||
    state.effects.vignette?.value > 0 ||
    (includeCameraStack && Boolean(hasEnabledFrameAssets || cameraOverlayAssets.blend?.length || cameraOverlayAssets.water?.length))
  );
}

function compositeNomoOverlays(rgba, options = {}) {
  const baseCanvas = createCompositeCanvas(rgba, options.width, options.height);
  const context = baseCanvas.getContext("2d");
  const cameraOverlays = state.currentCameraOverlayImages;
  const effects = {...state.effects, ...selectedStackFilter(state.filterMap.get(lookSelect.value))?.overlaySetEffects};

  if (!context) {
    return rgba;
  }

  if (effects.nomoGrain.value > 0) {
    const grainImage = pickOverlayImage(cameraOverlays?.grain, state.overlaySelections.grain);
    drawOverlay(context, grainImage ?? state.nomoOverlayImages?.nomoGrain, effects.nomoGrain.value / 10, "overlay");
  }

  if (effects.dust.value > 0) {
    const dustImage = pickOverlayImage(cameraOverlays?.dust ?? state.nomoOverlayImages?.dust, state.overlaySelections.dust);
    drawOverlay(context, dustImage, effects.dust.value / 10, "screen", { flipXY: true });
  }

  if (effects.lightLeak.value > 0) {
    const leakImage = pickOverlayImage(cameraOverlays?.leak ?? state.nomoOverlayImages?.lightLeak, state.overlaySelections.lightLeak);
    drawOverlay(context, leakImage, effects.lightLeak.value / 10, "screen");
  }

  if (effects.vignette.value > 0) {
    const vignetteImage = pickOverlayImage(cameraOverlays?.vignette, state.overlaySelections.vignette);
    drawOverlay(context, vignetteImage ?? state.nomoOverlayImages?.vignette, effects.vignette.value / 10, "multiply", { flipXY: true });
  }

  if (options.includeCameraStack ?? true) {
    compositeCameraStackOverlays(context, cameraOverlays);
  }

  return new Uint8Array(context.getImageData(0, 0, baseCanvas.width, baseCanvas.height).data);
}

function compositeCameraStackOverlays(context, cameraOverlays) {
  const filter = selectedStackFilter(state.filterMap.get(lookSelect.value));
  if (!filter || !cameraOverlays) {
    return;
  }

  for (const effect of filter.filters ?? []) {
    const only = String(effect.params?.only ?? "").toUpperCase();
    const landscape = context.canvas.width > context.canvas.height;
    if (only && only !== (landscape ? "H" : "V")) continue;
    const type = String(effect.type ?? "").toLowerCase();
    if (type === "frame") {
      if (!isFrameDisabledCamera(filter)) {
        drawFrameOverlayList(context, cameraOverlays.frame, effect, filter);
      }
    } else if (type === "blend") {
      drawOverlayList(context, cameraOverlays.blend, effect, blendModeFromCameraEffect(effect));
    } else if (type === "water") {
      drawOverlayList(context, cameraOverlays.water, effect, "nomo-soft-light");
    }
  }
}

function isFrameDisabledCamera(filter) {
  if (filter?.universalOverlay) return false;
  return false;
}

function isFrameCroppedToPhotoCamera(filter) {
  if (filter?.universalOverlay) return false;
  return false;
}

function isSourceAspectBlendCamera(filter) {
  return filter?.id === 48 || filter?.name === "135 P";
}

function drawFrameOverlayList(context, images, effect, filter) {
  images = overlayImagesForEffect(images, effect);
  if (!images?.length) {
    return;
  }

  const alpha = cameraEffectAlpha(effect);
  const image = pickOverlayImage(images, filter?.randomizedOverlaySet || [22, 42, 48, 51].includes(filter?.id)
    ? state.overlaySelections.stackTransform : stableOverlayIndex(effect.raw, images.length));

  const region = parseFrameRegion(effect.params?.region);

  if (!region) {
    drawOverlay(context, image, alpha, "source-over", {
      tiled: effect.params?.fillmode === "tiled",
    });
    return;
  }

  if (isFrameCroppedToPhotoCamera(filter)) {
    drawFrameCroppedToPhoto(context, image, alpha, region, getRandomizedStackOverlayTransform(filter, effect));
    return;
  }

  drawRegionFrameOverlay(context, image, alpha, region);
}

function drawOverlayList(context, images, effect, blendMode) {
  images = overlayImagesForEffect(images, effect);
  if (!images?.length) {
    return;
  }

  const alpha = cameraEffectAlpha(effect);
  const filter = selectedStackFilter(state.filterMap.get(lookSelect.value));
  const index = filter?.randomizedOverlaySet || [22, 42, 48, 51].includes(filter?.id)
    ? state.overlaySelections.stackTransform : stableOverlayIndex(effect.raw, images.length);
  const image = pickOverlayImage(images, index);
  if (effect.params?.replace === "1") {
    drawReplaceBlendOverlay(context, image, alpha);
    return;
  }
  drawOverlay(context, image, alpha, blendMode, {
    fit: isSourceAspectBlendCamera(filter) && String(effect.params?.fillmode ?? "").toLowerCase() === "fill" ? "cover" : "stretch",
    tiled: effect.params?.fillmode === "tiled",
    transform: getRandomizedStackOverlayTransform(filter, effect),
  });
}

function drawReplaceBlendOverlay(context, image, alpha) {
  if (!image || alpha <= 0) {
    return;
  }

  context.save();
  context.globalAlpha = alpha;
  context.globalCompositeOperation = "destination-over";
  context.drawImage(image, 0, 0, context.canvas.width, context.canvas.height);
  context.restore();
}

function parseFrameRegion(regionValue) {
  const values = String(regionValue ?? "")
    .split("|")
    .map((value) => Number(value));
  if (values.length !== 6 || values.some((value) => !Number.isFinite(value) || value < 0)) {
    return null;
  }

  const [sourceWidth, left, right, sourceHeight, top, bottom] = values;
  if (!sourceWidth || !sourceHeight || left + right >= sourceWidth || top + bottom >= sourceHeight) {
    return null;
  }

  return {
    left: left / sourceWidth,
    top: top / sourceHeight,
    width: (sourceWidth - left - right) / sourceWidth,
    height: (sourceHeight - top - bottom) / sourceHeight,
  };
}

function drawRegionFrameOverlay(context, image, alpha, region) {
  if (!image || alpha <= 0) {
    return;
  }

  const width = context.canvas.width;
  const height = context.canvas.height;
  const sourceCanvas = document.createElement("canvas");
  sourceCanvas.width = width;
  sourceCanvas.height = height;
  const sourceContext = sourceCanvas.getContext("2d");
  if (!sourceContext) {
    return;
  }

  sourceContext.drawImage(context.canvas, 0, 0);
  context.clearRect(0, 0, width, height);

  const target = {
    x: region.left * width,
    y: region.top * height,
    width: region.width * width,
    height: region.height * height,
  };
  drawImageCover(context, sourceCanvas, target.x, target.y, target.width, target.height);

  context.save();
  context.globalAlpha = alpha;
  context.globalCompositeOperation = "source-over";
  context.drawImage(image, 0, 0, width, height);
  context.restore();
}

function drawFrameCroppedToPhoto(context, image, alpha, region, transform = null) {
  const frameWidth = image.naturalWidth || image.width;
  const frameHeight = image.naturalHeight || image.height;
  const canvasWidth = context.canvas.width;
  const canvasHeight = context.canvas.height;
  if (!frameWidth || !frameHeight || !canvasWidth || !canvasHeight || alpha <= 0) {
    return;
  }

  const regionWidth = region.width * frameWidth;
  const regionHeight = region.height * frameHeight;
  if (regionWidth <= 0 || regionHeight <= 0) {
    return;
  }

  const scale = Math.max(canvasWidth / regionWidth, canvasHeight / regionHeight);
  const scaledRegionWidth = regionWidth * scale;
  const scaledRegionHeight = regionHeight * scale;
  const drawX = (canvasWidth - scaledRegionWidth) / 2 - region.left * frameWidth * scale;
  const drawY = (canvasHeight - scaledRegionHeight) / 2 - region.top * frameHeight * scale;

  context.save();
  context.globalAlpha = alpha;
  context.globalCompositeOperation = "source-over";
  drawPossiblyTransformedImage(context, image, drawX, drawY, frameWidth * scale, frameHeight * scale, transform);
  context.restore();
}

function drawImageContain(context, image, x, y, width, height) {
  const sourceWidth = image.videoWidth || image.naturalWidth || image.width;
  const sourceHeight = image.videoHeight || image.naturalHeight || image.height;
  if (!sourceWidth || !sourceHeight || width <= 0 || height <= 0) {
    return;
  }

  const scale = Math.min(width / sourceWidth, height / sourceHeight);
  const drawWidth = sourceWidth * scale;
  const drawHeight = sourceHeight * scale;
  const drawX = x + (width - drawWidth) / 2;
  const drawY = y + (height - drawHeight) / 2;
  context.drawImage(image, drawX, drawY, drawWidth, drawHeight);
}

function drawImageCover(context, image, x, y, width, height, cropFactor = 1) {
  const sourceWidth = image.videoWidth || image.naturalWidth || image.width;
  const sourceHeight = image.videoHeight || image.naturalHeight || image.height;
  if (!sourceWidth || !sourceHeight || width <= 0 || height <= 0) {
    return;
  }

  const sourceRatio = sourceWidth / sourceHeight;
  const targetRatio = width / height;
  let cropWidth = sourceWidth;
  let cropHeight = sourceHeight;
  let cropX = 0;
  let cropY = 0;

  if (sourceRatio > targetRatio) {
    cropWidth = sourceHeight * targetRatio;
    cropX = (sourceWidth - cropWidth) / 2;
  } else {
    cropHeight = sourceWidth / targetRatio;
    cropY = (sourceHeight - cropHeight) / 2;
  }

  const safeCropFactor = Math.max(1, Number(cropFactor) || 1);
  if (safeCropFactor > 1) {
    const zoomedWidth = cropWidth / safeCropFactor;
    const zoomedHeight = cropHeight / safeCropFactor;
    cropX += (cropWidth - zoomedWidth) / 2;
    cropY += (cropHeight - zoomedHeight) / 2;
    cropWidth = zoomedWidth;
    cropHeight = zoomedHeight;
  }

  context.drawImage(image, cropX, cropY, cropWidth, cropHeight, x, y, width, height);
}

function pickOverlayImage(images, index = 0) {
  if (!images?.length) {
    return null;
  }
  return images[Math.abs(index) % images.length];
}

function overlayImagesForEffect(images, effect) {
  const names = String(effect.params?.name ?? "").split("|").map((name) => name.trim()).filter(Boolean);
  if (!names.length) return images;
  const stem = (path) => decodeURIComponent(String(path).split("/").pop().split(/[?#]/)[0]).replace(/\.[^.]+$/, "").toLowerCase();
  const selected = [];
  for (const name of names) {
    for (const image of images ?? []) {
      if (image && stem(image.src) === stem(name) && !selected.includes(image)) selected.push(image);
    }
  }
  return selected;
}

function cameraEffectAlpha(effect) {
  const type = String(effect.type ?? "").toLowerCase();
  if (type === "frame") return 1;
  const blend = type === "blend";
  const mode = String(effect.params?.mode ?? "normal").toLowerCase();
  if (blend && ["screen", "srcover", "source-over"].includes(mode)) return 1;
  const value = Number(effect.value ?? effect.params?.v ?? (blend ? 1 : 10));
  return Number.isFinite(value) ? Math.min(1, Math.max(0, blend ? value : value / 10)) : 1;
}

function stableOverlayIndex(value, length) {
  if (!length) {
    return 0;
  }
  let hash = 0;
  for (const char of String(value)) {
    hash = (hash * 31 + char.charCodeAt(0)) | 0;
  }
  return Math.abs(hash) % length;
}

function blendModeFromCameraEffect(effect) {
  const mode = String(effect.params?.mode ?? "normal").toLowerCase();
  if (mode === "multiply") {
    return "multiply";
  }
  if (mode === "screen") {
    return "screen";
  }
  return "source-over";
}

function createCompositeCanvas(rgba, width = canvas.width, height = canvas.height) {
  const compositeCanvas = document.createElement("canvas");
  compositeCanvas.width = width;
  compositeCanvas.height = height;
  const context = compositeCanvas.getContext("2d");
  const imageData = context.createImageData(width, height);
  imageData.data.set(rgba);
  context.putImageData(imageData, 0, 0);
  return compositeCanvas;
}

function drawOverlay(context, image, alpha, blendMode, options = {}) {
  if (!image || alpha <= 0) {
    return;
  }

  if (blendMode === "nomo-soft-light") {
    const texture = document.createElement("canvas");
    texture.width = context.canvas.width;
    texture.height = context.canvas.height;
    const textureContext = texture.getContext("2d");
    drawOverlay(textureContext, image, 1, "source-over", options);
    const base = context.getImageData(0, 0, texture.width, texture.height);
    const overlay = textureContext.getImageData(0, 0, texture.width, texture.height).data;
    for (let i = 0; i < base.data.length; i += 4) {
      const amount = alpha * overlay[i + 3] / 255;
      for (let c = 0; c < 3; c++) {
        const b = base.data[i + c] / 255;
        const o = overlay[i + c] / 255;
        base.data[i + c] = 255 * (b + amount * (b * b + 2 * o * b * (1 - b) - b));
      }
    }
    context.putImageData(base, 0, 0);
    return;
  }

  context.save();
  context.globalAlpha = alpha;
  context.globalCompositeOperation = blendMode;
  if (options.flipXY) {
    context.translate(context.canvas.width, context.canvas.height);
    context.scale(-1, -1);
  }
  if (options.tiled) {
    const pattern = context.createPattern(image, "repeat");
    if (pattern) {
      context.fillStyle = pattern;
      context.fillRect(0, 0, context.canvas.width, context.canvas.height);
    }
  } else if (options.fit === "cover") {
    if (options.transform) {
      drawTransformedCover(context, image, options.transform);
    } else {
      drawImageCover(context, image, 0, 0, context.canvas.width, context.canvas.height);
    }
  } else {
    drawPossiblyTransformedImage(context, image, 0, 0, context.canvas.width, context.canvas.height, options.transform);
  }
  context.restore();
}

function getRandomizedStackOverlayTransform(filter, effect) {
  if (!filter || !isFrameCroppedToPhotoCamera(filter)) {
    return null;
  }
  const seed = stableOverlayIndex(`${state.overlaySelections.stackTransform}|${effect?.raw ?? ""}|${effect?.type ?? ""}`, 1024);
  return {
    rotation: [90, 180, 270][seed % 3],
    flipX: Math.floor(seed / 3) % 2 === 1,
    flipY: Math.floor(seed / 6) % 2 === 1,
  };
}

function drawPossiblyTransformedImage(context, image, x, y, width, height, transform) {
  if (!transform) {
    context.drawImage(image, x, y, width, height);
    return;
  }

  context.save();
  context.translate(x + width / 2, y + height / 2);
  context.rotate((transform.rotation * Math.PI) / 180);
  context.scale(transform.flipX ? -1 : 1, transform.flipY ? -1 : 1);
  context.drawImage(image, -width / 2, -height / 2, width, height);
  context.restore();
}

function drawTransformedCover(context, image, transform) {
  const offscreen = document.createElement("canvas");
  offscreen.width = context.canvas.width;
  offscreen.height = context.canvas.height;
  const offscreenContext = offscreen.getContext("2d");
  if (!offscreenContext) {
    drawImageCover(context, image, 0, 0, context.canvas.width, context.canvas.height);
    return;
  }

  drawImageCover(offscreenContext, image, 0, 0, offscreen.width, offscreen.height);
  drawPossiblyTransformedImage(context, offscreen, 0, 0, context.canvas.width, context.canvas.height, transform);
}

function renderBlit(texture) {
  gl.bindFramebuffer(gl.FRAMEBUFFER, null);
  gl.viewport(0, 0, canvas.width, canvas.height);
  gl.clearColor(0, 0, 0, 1);
  gl.clear(gl.COLOR_BUFFER_BIT);
  gl.useProgram(state.programs.blit);
  gl.bindVertexArray(state.geometry.vao);
  gl.activeTexture(gl.TEXTURE0);
  gl.bindTexture(gl.TEXTURE_2D, texture);
  gl.uniform1i(state.uniforms.blit.image, 0);
  gl.drawArrays(gl.TRIANGLES, 0, 6);
}

function resetControls() {
  if (!state.source) {
    return;
  }

  intensitySlider.value = defaults.intensity;
  const overrides = readCameraEffectOverrides();
  delete overrides[lookSelect.value];
  try {
    localStorage.setItem("kono-camera-effect-overrides", JSON.stringify(overrides));
    localStorage.setItem(`kono-camera-effects:${lookSelect.value}`, "{}");
  }
  catch (error) { console.warn("Unable to reset stored camera effects", error); }
  applyFilterEffectDefaults(lookSelect.value);
  syncIntensityControlState();
  updateEffectControlState();
  syncEffectInputs();
  setEditsVisibility(true);
  renderImageAfterSettingsChange();
}

function applyFilterEffectDefaults(filename) {
  state.effects = cloneEffectDefaults();
  const filterDefaults = state.filterEffectDefaults.get(filename);

  if (filterDefaults) {
    for (const [effectId, value] of Object.entries(filterDefaults)) {
      const effect = getEffectById(effectId);
      if (!effect || !state.effects[effectId]) {
        continue;
      }

      state.effects[effectId].value = value;
      state.effects[effectId].enabled = value !== effect.defaultValue;
    }
  }

  state.effects.nomoGrain.value = LOCAL_RECIPE_NAMES.has(state.filterMap.get(filename)?.recipe)
    ? (filterDefaults?.nomoGrain ?? 2) : DEFAULT_NOMO_GRAIN_VALUE;
  state.effects.nomoGrain.enabled = state.effects.nomoGrain.value !== getEffectById("nomoGrain").defaultValue;

  applyStoredCameraEffectOverrides(filename, state.effects);

  rerollOverlaySelections();
}

function readCameraEffectOverrides() {
  try {
    const value = JSON.parse(localStorage.getItem("kono-camera-effect-overrides") || "{}");
    return value && typeof value === "object" && !Array.isArray(value) ? value : {};
  } catch { return {}; }
}

function persistCameraEffectOverrides() {
  cameraSamples?.invalidate();
  try { localStorage.setItem(`kono-camera-effects:${lookSelect.value}`, JSON.stringify(cloneEffectsState(state.effects))); }
  catch (error) { console.warn("Unable to persist camera effects", error); }
}

function applyStoredCameraEffectOverrides(filename, effects) {
  let saved;
  try {
    const value = localStorage.getItem(`kono-camera-effects:${filename}`);
    saved = value === null ? readCameraEffectOverrides()[filename] : JSON.parse(value);
  } catch { return; }
  if (!saved || typeof saved !== "object") return;
  for (const [id, current] of Object.entries(effects)) {
    const entry = saved[id];
    const definition = getEffectById(id);
    if (!entry || typeof entry.enabled !== "boolean" || !definition) continue;
    if (definition.kind === "toggle") current.enabled = entry.enabled;
    else if (Number.isFinite(entry.value) && entry.value >= definition.min && entry.value <= definition.max) {
      current.enabled = entry.enabled;
      current.value = entry.value;
    }
  }
}

function downloadImage() {
  if (!state.source || state.showingOriginal) {
    return;
  }

  renderImage();
  const selected = state.filterMap.get(lookSelect.value);
  const link = document.createElement("a");
  link.href = canvas.toDataURL("image/jpeg", JPEG_EXPORT_QUALITY);
  link.download = `${state.sourceName}-${selected?.filename ?? "nomo"}.jpg`;
  link.click();
}

function setEditsVisibility(showEdits) {
  state.showingOriginal = !showEdits;
  toggleEditsButton.setAttribute("aria-pressed", String(state.showingOriginal));
  toggleEditsButton.textContent = state.showingOriginal ? "Show filter" : "Show original";
}

function toggleEditsVisibility() {
  if (!state.source) {
    return;
  }

  setEditsVisibility(state.showingOriginal);
  renderImage();
}

async function runRawRecolorJob(nativeBridge, job) {
  const log = (message) => nativeBridge.debugLog?.({tag: "KonoRecolor", message}).catch?.(() => {});
  let done = 0, skipped = 0, failed = 0;
  for (const entry of job?.items ?? []) {
    try {
      const info = await nativeBridge.rawRecolorInfo({id: entry.id});
      const recipe = info.item?.editRecipe ?? {};
      const stack = recipe.nativeStack ?? {};
      const filename = recipe.filterFilename ?? info.item?.filterFilename;
      // The look is re-rendered at the finished size; only safe when the original frames the same picture.
      const aspect = (w, h) => (w > 0 && h > 0 ? Math.max(w, h) / Math.min(w, h) : 0);
      const sameFrame = Math.abs(aspect(info.originalWidth, info.originalHeight) - aspect(info.finalWidth, info.finalHeight)) < 0.01;
      if (!filename || !stack.filter || !stack.effects || !sameFrame) {
        skipped += 1;
        log(`skip ${info.item?.filename}: ${!sameFrame ? "framing differs" : "recipe incomplete"}`);
        continue;
      }
      const lutBytes = await ensureLutBytes(filename);
      if (!lutBytes) throw new Error(`no LUT for ${filename}`);
      await nativeBridge.recolorRawGalleryItem({
        id: entry.id, twinId: entry.twinId ?? "",
        lutBase64: getCaptureLutBase64(filename, lutBytes),
        filename: info.item.filename, cameraName: info.item.cameraName,
        intensity: stack.intensity ?? recipe.filterIntensity ?? 1,
        width: info.finalWidth, height: info.finalHeight, cropFactor: 1, mirrored: false, cropAlreadyApplied: true,
        filter: stack.filter, effects: stack.effects,
        overlaySelections: stack.overlaySelections ?? recipe.overlaySelections ?? {},
      });
      done += 1;
    } catch (error) {
      failed += 1;
      log(`failed ${entry.id}: ${error?.message}`);
    }
  }
  log(`done ${done}, skipped ${skipped}, failed ${failed}`);
  loadGalleryOnDemand({force: true, reason: "raw-recolor"}).then(() => requestGalleryRender("raw-recolor")).catch(console.error);
}

function renderImageAfterSettingsChange() {
  renderImage();
  schedulePreviewLook();
}

// Live look on the native viewfinder: colour only (LUT + exposure/contrast/saturation/warmth/tone + film tint),
// drawn by the GPU as part of normal view drawing. Grain and overlays stay photo-only. Random Cam pre-picks the
// next shot's camera so the viewfinder shows the look that shot will get.
let previewLookTimer = 0;
let previewLookKey = "";
let previewLookSerial = 0;
function pickRandomCameraFilename() {
  const realFilters = state.filters.filter((filter) => filter.filename && state.filterMap.has(filter.filename));
  return (realFilters[Math.floor(Math.random() * realFilters.length)] ?? realFilters[0])?.filename ?? null;
}
function schedulePreviewLook(options = {}) {
  if (options.force) previewLookKey = "";
  clearTimeout(previewLookTimer);
  previewLookTimer = setTimeout(() => syncPreviewLook().catch(() => {}), 80);
}
async function syncPreviewLook() {
  const bridge = getNativeBridge();
  if (!bridge?.setPreviewLook || !state.nativeCameraActive) return;
  const serial = ++previewLookSerial;
  const random = state.randomCameraEnabled && !doubleExposure?.enabled();
  if (random && !state.nextRandomCamera) state.nextRandomCamera = pickRandomCameraFilename();
  const filename = random ? state.nextRandomCamera : lookSelect.value;
  const filter = filename ? state.filterMap.get(filename) : null;
  const clear = async () => {
    if (previewLookKey === "off") return;
    previewLookKey = "off";
    await bridge.setPreviewLook({enabled: false});
  };
  if (!filter || filename === DOUBLE_EXPOSURE_CAMERA || doubleExposure?.enabled()) return clear();
  const intensity = filter.groupFilename === "BNW" ? 1 : Number(random ? defaults.intensity : intensitySlider.value) / 100;
  const effects = captureEffectsState(random ? getFilterDefaultEffects(filename) : state.effects);
  const filterPayload = makeNativeStackFilterPayload(filter, state.singleUseLabEnabled);
  const key = `${filename}|${intensity}|${JSON.stringify(effects)}|${filterPayload?.name ?? ""}`;
  if (key === previewLookKey) return;
  const lutBytes = await ensureLutBytes(filename);
  if (serial !== previewLookSerial) return; // a newer change is on its way
  if (!lutBytes) return clear();
  previewLookKey = key;
  await bridge.setPreviewLook({enabled: true, lutBase64: getCaptureLutBase64(filename, lutBytes), intensity, effects, filter: filterPayload})
    .catch((error) => { previewLookKey = ""; debugEvent("preview-look:failed", {message: error?.message}); });
}

function resetCanvasView() {
  state.canvasView.zoom = 1;
  state.canvasView.panX = 0;
  state.canvasView.panY = 0;
  state.canvasView.isPanning = false;
  updateCanvasViewTransform();
}

function updateCanvasViewTransform() {
  const { zoom, panX, panY, isPanning } = state.canvasView;
  canvas.style.transform = `translate(${panX}px, ${panY}px) scale(${zoom})`;
  canvas.classList.toggle("is-zoomed", zoom > 1.01);
  canvas.classList.toggle("is-panning", isPanning);
}

function handleWorkspaceWheel(event) {
  if (isMobileView() || !state.source || canvas.style.display === "none") {
    return;
  }

  event.preventDefault();
  const direction = event.deltaY < 0 ? 1 : -1;
  const nextZoom = Math.min(6, Math.max(1, state.canvasView.zoom * (direction > 0 ? 1.12 : 0.88)));

  if (nextZoom <= 1.01) {
    state.canvasView.zoom = 1;
    state.canvasView.panX = 0;
    state.canvasView.panY = 0;
  } else {
    state.canvasView.zoom = nextZoom;
  }

  updateCanvasViewTransform();
}

function startCanvasPan(event) {
  if (isMobileView() || event.button !== 0 || state.canvasView.zoom <= 1.01) {
    return;
  }

  event.preventDefault();
  state.canvasView.isPanning = true;
  state.canvasView.lastX = event.clientX;
  state.canvasView.lastY = event.clientY;
  canvas.setPointerCapture(event.pointerId);
  updateCanvasViewTransform();
}

function moveCanvasPan(event) {
  if (!state.canvasView.isPanning) {
    return;
  }

  event.preventDefault();
  state.canvasView.panX += event.clientX - state.canvasView.lastX;
  state.canvasView.panY += event.clientY - state.canvasView.lastY;
  state.canvasView.lastX = event.clientX;
  state.canvasView.lastY = event.clientY;
  updateCanvasViewTransform();
}

function stopCanvasPan(event) {
  if (!state.canvasView.isPanning) {
    return;
  }

  state.canvasView.isPanning = false;
  if (canvas.hasPointerCapture(event.pointerId)) {
    canvas.releasePointerCapture(event.pointerId);
  }
  updateCanvasViewTransform();
}

function handleCameraSwipeStart(event) {
  if(cameraNavigation)return;
  if (!beginCameraSwipe(event.clientX, event.clientY, event.pointerId, event.target, event.currentTarget)) {
    return;
  }
}

function handleCameraSwipeMove(event) {
  if(cameraNavigation)return;
  moveCameraSwipe(event.clientX, event.clientY, event.pointerId, event);
}

function handleCameraSwipeEnd(event) {
  if(cameraNavigation)return;
  endCameraSwipe(event.pointerId, event.currentTarget);
}

function isCameraSwipeBlockedTarget(target) {
  if (!(target instanceof Element)) {
    return false;
  }
  if (target.closest("#cameraPreviewGalleryButton")) {
    return false;
  }
  if (target.closest(".camera-list-drawer")) {
    return false;
  }
  if (target.closest(".favorite-camera-drawer")) {
    return false;
  }
  return Boolean(target.closest("button, select, input, label"));
}

function setCameraGalleryPeek(enabled) {
  document.body.classList.toggle("camera-gallery-peek", enabled);
}

function setCameraGalleryDeferred(enabled) {
  document.body.classList.toggle("camera-gallery-deferred", enabled);
}

function enterWarmGalleryMode(options = {}, reason = "camera-gallery-open", startedAt = 0) {
  if (!state.cameraActive) {
    return false;
  }

  clearCameraGalleryStopTimer();
  const alreadyDeferred = state.cameraGalleryDeferred;
  const shouldCountWarmOpen = !alreadyDeferred;
  state.cameraGalleryDeferred = true;
  setCameraGalleryDeferred(true);
  state.galleryOrientationRequested = true;
  if (shouldCountWarmOpen) {
    state.debug.warmGalleryOpenCount += 1;
    state.debug.lastWarmGalleryOpenMs = Math.round(startedAt ? performance.now() - startedAt : CAMERA_GALLERY_TRANSITION_MS);
  }
  setCameraGalleryPeek(false);
  mobileGallery.style.transition = "";
  mobileGallery.style.transform = "";
  updateMobileCameraState();
  warmGalleryForOpening(reason);
  debugEvent(alreadyDeferred ? "camera-gallery-transition:warm-extend" : "camera-gallery-transition:warm-start", {
    reason,
    keepWarmMs: CAMERA_GALLERY_KEEP_WARM_MS,
    counted: shouldCountWarmOpen,
    openMs: shouldCountWarmOpen ? state.debug.lastWarmGalleryOpenMs : null,
    nativeActive: state.nativeCameraActive,
    nativeReady: state.nativeCameraReady,
  });

  const warmUntil = performance.now() + CAMERA_GALLERY_KEEP_WARM_MS;
  state.cameraGalleryStopTimer = window.setTimeout(function stopWarmCamera() {
    state.cameraGalleryStopTimer = 0;
    if (!state.cameraActive || !state.cameraGalleryDeferred) {
      return;
    }
    if (state.cameraCaptureInProgress) {
      state.cameraGalleryStopTimer = window.setTimeout(stopWarmCamera, 500);
      return;
    }
    // Stay warm until the deadline, unless the gallery turned to landscape: the cold return
    // path owns re-orientation, so a rotated gallery releases the camera straight away.
    const rotated = window.innerWidth > window.innerHeight;
    if (!rotated && performance.now() < warmUntil && document.visibilityState === "visible") {
      state.cameraGalleryStopTimer = window.setTimeout(stopWarmCamera, CAMERA_GALLERY_WARM_CHECK_MS);
      return;
    }
    state.cameraGalleryDeferred = false;
    state.cameraGalleryOpenStartedAt = 0;
    setCameraGalleryDeferred(false);
    debugEvent("camera-gallery-transition:warm-stop", {
      reason,
      nativeActive: state.nativeCameraActive,
      nativeReady: state.nativeCameraReady,
    });
    stopCamera({ ...options, force: true, skipGalleryLoad: true });
  }, CAMERA_GALLERY_WARM_CHECK_MS);
  return true;
}

function returnFromWarmGallery(reason = "gallery-camera-open") {
  if (!state.cameraActive || !state.cameraGalleryDeferred) {
    return false;
  }

  clearCameraGalleryTransitionTimer();
  clearCameraGalleryStopTimer();
  clearGalleryCameraReturnTimer();
  state.pendingCameraStopOptions = null;
  // Cover the camera with the gallery until the preferred native geometry is ready.
  document.body.classList.add("gallery-camera-returning");
  state.galleryCameraReturnWarm = true;
  state.galleryCameraReturnWaitingLogged = false;
  state.galleryCameraReturnRevealStarted = false;
  state.galleryCameraReturnRevealAt = 0;
  state.cameraGalleryDeferred = false;
  setCameraGalleryDeferred(false);
  setCameraGalleryPeek(false);
  mobileGallery.style.transition = "";
  mobileGallery.style.transform = "translate3d(0, 0, 0)";
  const startedAt = performance.now();
  state.cameraGalleryTransitioning = false;
  state.cameraGalleryOpenStartedAt = 0;
  workspace.style.transition = "";
  workspace.style.transform = "";
  resetNativePreviewOffsetNow();
  if (GALLERY_SNAP) {
    // Camera screen at once; only the viewfinder waits (black, spinner) until the live view is back.
    cancelSeamlessAnimations();
    if (!document.body.classList.contains("gallery-snap-return")) triggerHaptic("medium", 15);
    document.body.classList.add("gallery-snap-return");armGallerySnapReturnBackstop();
  } else parkWorkspaceAboveGallery();
  updateMobileCameraState();
  debugEvent("gallery-camera-transition:warm-start", {
    reason,
    nativeActive: state.nativeCameraActive,
    nativeReady: state.nativeCameraReady,
  });

  scheduleGalleryCameraReturnFinish(state.galleryCameraReturnToken, reason, startedAt);
  return true;
}

// Draw the gallery quietly behind the camera once things are idle, so the first slide to it already
// shows photos instead of an empty (black) grid that fills in after the slide.
let galleryIdleWarmScheduled = false;
let galleryDragWarmAt = 0;
function scheduleGalleryIdleWarm() {
  if (galleryIdleWarmScheduled || (state.galleryLoaded && state.galleryRenderedCount)) return;
  galleryIdleWarmScheduled = true;
  const run = () => {
    galleryIdleWarmScheduled = false;
    if (document.visibilityState !== "visible" || (state.galleryLoaded && state.galleryRenderedCount)) return;
    if (state.cameraCaptureInProgress || state.cameraGalleryTransitioning || state.cameraStarting) {
      window.setTimeout(scheduleGalleryIdleWarm, 1500);
      return;
    }
    warmGalleryForOpening("camera-idle");
  };
  window.setTimeout(() => {
    if ("requestIdleCallback" in window) window.requestIdleCallback(run, { timeout: 2500 });
    else run();
  }, 2500);
}

function warmGalleryForOpening(reason = "camera-gallery-open") {
  if (state.galleryLoaded) {
    if (state.galleryDirty || !state.galleryRenderedCount) {
      renderGalleryWhenTransitionSafe(`${reason}:warm`);
    } else {
      const items = getGalleryVisibleItems();
      preloadGalleryWindowThumbnails(items, getGalleryRenderWindow(items));
    }
    return Promise.resolve(state.galleryItems);
  }

  return loadGalleryOnDemand({ render: true, reason: `${reason}:warm-load` })
    .then((items) => {
      debugEvent("gallery:warm-for-open", {
        reason,
        items: items.length,
        rendered: state.galleryRenderedCount,
      });
      return items;
    })
    .catch((error) => {
      console.error(error);
      debugEvent("gallery:warm-for-open-error", { reason, message: error?.message ?? String(error) });
      return state.galleryItems;
    });
}

function primeGalleryDuringCapture(reason = "capture") {
  if (reason === "camera-capture") {
    preloadGalleryInBackground(reason);
    return;
  }
  if (state.galleryLoaded) {
    scheduleGalleryHiddenRender(reason);
    preloadGalleryThumbnailImages(state.galleryItems, Math.min(GALLERY_THUMBNAIL_PRELOAD_MAX, GALLERY_RENDER_BATCH_SIZE));
    debugEvent("gallery:prime-during-capture", {
      reason,
      items: state.galleryItems.length,
      nativeTotal: state.nativeGalleryTotal,
      loaded: true,
    });
    return;
  }
  if (state.galleryLoadPromise) {
    state.galleryLoadPromise
      .then((items) => {
        scheduleGalleryHiddenRender(reason);
        preloadGalleryThumbnailImages(items, Math.min(GALLERY_THUMBNAIL_PRELOAD_MAX, GALLERY_RENDER_BATCH_SIZE));
      })
      .catch((error) => {
        console.error(error);
        debugEvent("gallery:prime-during-capture-error", { reason, message: error?.message ?? String(error) });
      });
    return;
  }
  loadGalleryOnDemand({ render: false })
    .then((items) => {
      scheduleGalleryHiddenRender(reason);
      preloadGalleryThumbnailImages(items, Math.min(GALLERY_THUMBNAIL_PRELOAD_MAX, GALLERY_RENDER_BATCH_SIZE));
      debugEvent("gallery:prime-during-capture", {
        reason,
        items: items.length,
        nativeTotal: state.nativeGalleryTotal,
      });
    })
    .catch((error) => {
      console.error(error);
      debugEvent("gallery:prime-during-capture-error", { reason, message: error?.message ?? String(error) });
    });
}

function scheduleGalleryWarmAfterTransitionStart(reason, transitionToken) {
  window.requestAnimationFrame(() => {
    window.requestAnimationFrame(() => {
      if (transitionToken !== state.cameraGalleryTransitionToken || (!state.cameraGalleryTransitioning && !state.cameraGalleryDeferred)) {
        return;
      }
      warmGalleryForOpening(reason);
    });
  });
}

// Sideways entry: the gallery slides in while the app is still portrait-sized and Android turns the screen
// ~0.2-1 s later. Hide its contents (and hold its render) until the turn has landed.
function holdGalleryUntilRotated() {
  const angle = state.galleryEntryCameraAngle ?? cameraPageAngle;
  if (!state.galleryRotationEnabled || (angle !== 90 && angle !== 270) || window.innerWidth > window.innerHeight) return;
  const token = state.galleryEntryRotationToken = (state.galleryEntryRotationToken || 0) + 1;
  document.body.classList.add("gallery-entry-rotating");
  const startedAt = performance.now();
  let stableSince = 0;
  const release = () => {
    if (token !== state.galleryEntryRotationToken) return;
    window.requestAnimationFrame(() => window.requestAnimationFrame(() => {
      if (token !== state.galleryEntryRotationToken) return;
      document.body.classList.remove("gallery-entry-rotating");
      refreshGalleryCardLayout();
      if (state.galleryDirty || !state.galleryRenderedCount) renderGalleryWhenTransitionSafe("gallery-entry-rotated");
      debugEvent("camera-gallery-transition:rotated", {ms: Math.round(performance.now() - startedAt)});
    }));
  };
  const check = () => {
    if (token !== state.galleryEntryRotationToken) return;
    const now = performance.now();
    if (window.innerWidth > window.innerHeight) {
      if (!stableSince) stableSince = now;
      if (now - stableSince >= 60) { release(); return; }
    } else stableSince = 0;
    // Android never turned (rotation off, sensor quiet...): show the gallery as it is rather than hiding it.
    if (now - startedAt >= 1500) { release(); return; }
    window.setTimeout(check, 25);
  };
  window.setTimeout(check, 25);
}

function cancelGalleryEntryRotationHold() {
  state.galleryEntryRotationToken = (state.galleryEntryRotationToken || 0) + 1;
  document.body.classList.remove("gallery-entry-rotating");
}

function openGalleryFromCamera(options = {}) {
  if(!state.cameraGalleryDeferred && !state.cameraGalleryTransitioning)state.galleryEntryCameraAngle=cameraPageAngle;
  mobileGallery.querySelector(".mobile-gallery__header").style.transform = "";
  if (!isMobileView()) {
    stopCamera(options);
    return;
  }

  const reason = options.reason ?? "camera-gallery-open";
  const transitionStartedAt = performance.now();
  state.cameraGalleryOpenStartedAt = transitionStartedAt;
  debugEvent("camera-gallery-transition:start", {
    reason,
    captureInProgress: state.cameraCaptureInProgress,
    gifCaptureInProgress: state.gifCaptureInProgress,
    videoCaptureInProgress: state.videoCaptureInProgress,
    galleryLoaded: state.galleryLoaded,
    rendered: state.galleryRenderedCount,
  });

  if ((state.gifCaptureInProgress || state.videoCaptureInProgress) && !options.force) {
    debugEvent("camera-gallery-transition:blocked", {
      reason,
      blockedBy: state.videoCaptureInProgress ? "video-capture" : "gif-capture",
    });
    setStatus(state.videoCaptureInProgress ? "Recording video. Release shutter to stop." : "Recording GIF. Wait for it to finish.");
    return false;
  }

  if ((state.cameraPendingCaptureCount > 0 || state.cameraBurstInProgress) && !options.force) {
    state.pendingCameraStopOptions = { deferredGallery: true, reason };
    debugEvent("camera-gallery-transition:pending-queued-captures", {
      reason,
      queued: state.cameraPendingCaptureCount,
    });
    drainPendingCameraCaptures();
    return true;
  }

  setNativeCloudSyncMode("gallery");

  if (state.cameraCaptureInProgress && !options.force) {
    primeGalleryDuringCapture(reason);
  }

  if ((!state.cameraActive && !state.cameraStarting) || state.cameraGalleryTransitioning || state.cameraGalleryDeferred) {
    state.mobileSettingsOpen = false;
    updateMobileCameraState();
    return;
  }

  clearCameraGalleryTransitionTimer();
  state.cameraGalleryTransitioning = true;
  holdGalleryUntilRotated();
  setCameraListOpen(false);
  setFavoriteCameraDrawerOpen(false);
  setCameraGalleryPeek(true);
  if (SEAMLESS_GALLERY_SLIDE && !/translate3d/.test(mobileGallery.style.transform)) {
    // Opened without a drag: start the gallery just below the screen and commit that before sliding.
    setSeamlessGalleryLift(0);
    void mobileGallery.offsetHeight;
  }
  // The viewfinder slides as a still (in sync with the body by construction). A snapshot started at
  // touch-down is normally ready; otherwise wait for it briefly before falling back to the native slide.
  const slideToken = state.cameraGallerySlideToken = (state.cameraGallerySlideToken || 0) + 1;
  const beginSlide = () => {
    if (slideToken !== state.cameraGallerySlideToken || !state.cameraGalleryTransitioning) return;
    if (!state.previewSnapshot && isPreviewSnapshotFresh()) showPreviewSnapshot();
    if (SEAMLESS_GALLERY_SLIDE) { beginSeamlessGallerySlide(); return; }
    workspace.style.transition = `transform ${CAMERA_GALLERY_TRANSITION_MS}ms cubic-bezier(0.2, 0.8, 0.2, 1)`;
    workspace.style.transform = "translate3d(0, -100svh, 0)";
    setSeamlessGalleryLift(window.innerHeight, `transform ${CAMERA_GALLERY_TRANSITION_MS}ms cubic-bezier(0.2, 0.8, 0.2, 1)`);
    animateNativePreviewOffsetTo(-window.innerHeight, CAMERA_GALLERY_TRANSITION_MS, CAMERA_GALLERY_EASE);

    const transitionToken = state.cameraGalleryTransitionToken;
    scheduleGalleryWarmAfterTransitionStart(reason, transitionToken);
    state.cameraGalleryTransitionTimer = window.setTimeout(() => {
      if (transitionToken !== state.cameraGalleryTransitionToken) {
        return;
      }
      state.cameraGalleryTransitionTimer = 0;
      state.cameraGalleryTransitioning = false;
      workspace.style.transition = "";
      debugEvent("camera-gallery-transition:end", {
        reason,
        ms: Math.round(performance.now() - transitionStartedAt),
        galleryLoaded: state.galleryLoaded,
        rendered: state.galleryRenderedCount,
      });
      if (!enterWarmGalleryMode({ ...options, force: true, skipGalleryLoad: true }, reason, transitionStartedAt)) {
        workspace.style.transform = "";
        setCameraGalleryPeek(false);
        stopCamera({ ...options, force: true });
      }
    }, CAMERA_GALLERY_TRANSITION_MS);
  };
  // Seamless page: wait for the screen to draw smoothly, then move both halves on one animation clock.
  // No gallery redraw during the slide (it froze the page mid-way and the rest showed as a jump), and
  // none before it either (the gallery is still below the screen, so its virtual rows came out empty);
  // enterWarmGalleryMode redraws it once it has landed.
  const snapToGallery = () => {
    if (slideToken !== state.cameraGallerySlideToken || !state.cameraGalleryTransitioning) return;
    triggerHaptic("medium", 15);
    setGallerySnapArmed(false);
    state.gallerySnapArmed = false;
    cancelSeamlessAnimations();
    hidePreviewSnapshot();
    workspace.style.transition = "none";
    workspace.style.transform = "translate3d(0, -100svh, 0)";
    mobileGallery.style.transition = "none";
    mobileGallery.style.transform = "translate3d(0, 0, 0)";
    // Commit the final position now: enterWarmGalleryMode re-enables the gallery's 180 ms CSS
    // transition, and without this style flush the jump to 0 was animated by it.
    void mobileGallery.offsetHeight;
    document.body.classList.remove("gallery-snap-prewarm");
    state.cameraGalleryTransitioning = false;
    debugEvent("camera-gallery-transition:end", {reason, ms: Math.round(performance.now() - transitionStartedAt),
      galleryLoaded: state.galleryLoaded, rendered: state.galleryRenderedCount, snap: true});
    if (!enterWarmGalleryMode({ ...options, force: true, skipGalleryLoad: true }, reason, transitionStartedAt)) {
      workspace.style.transform = "";
      setCameraGalleryPeek(false);
      stopCamera({ ...options, force: true });
    }
  };
  const beginSeamlessGallerySlide = () => {
    if (GALLERY_SNAP) { snapToGallery(); return; }
    waitForSmoothFrames(150).then(() => {
      if (slideToken !== state.cameraGallerySlideToken || !state.cameraGalleryTransitioning) return;
      const height = Math.max(window.innerHeight, 1);
      const lift = -readGalleryOffsetY(workspace) || 0;
      const timing = {duration: CAMERA_GALLERY_TRANSITION_MS, easing: "cubic-bezier(0.2, 0.8, 0.2, 1)", fill: "both"};
      cancelSeamlessAnimations();
      workspace.style.transition = "none";
      mobileGallery.style.transition = "none";
      seamlessReturnAnimations = [
        workspace.animate([{transform: `translate3d(0, ${-lift}px, 0)`}, {transform: `translate3d(0, ${-height}px, 0)`}], timing),
        mobileGallery.animate([{transform: `translate3d(0, ${height - lift}px, 0)`}, {transform: "translate3d(0, 0, 0)"}], timing),
      ];
      const startTime = (document.timeline.currentTime || performance.now()) + 16;
      seamlessReturnAnimations.forEach((animation) => { animation.startTime = startTime; });
      workspace.style.transform = "translate3d(0, -100svh, 0)";
      mobileGallery.style.transform = "translate3d(0, 0, 0)";
      animateNativePreviewOffsetTo(-height, CAMERA_GALLERY_TRANSITION_MS, CAMERA_GALLERY_EASE);
      const transitionToken = state.cameraGalleryTransitionToken;
      state.cameraGalleryTransitionTimer = window.setTimeout(() => {
        if (transitionToken !== state.cameraGalleryTransitionToken) return;
        state.cameraGalleryTransitionTimer = 0;
        state.cameraGalleryTransitioning = false;
        workspace.style.transition = "";
        debugEvent("camera-gallery-transition:end", {reason, ms: Math.round(performance.now() - transitionStartedAt),
          galleryLoaded: state.galleryLoaded, rendered: state.galleryRenderedCount, seamless: true});
        const entered = enterWarmGalleryMode({ ...options, force: true, skipGalleryLoad: true }, reason, transitionStartedAt);
        cancelSeamlessAnimations();
        if (!entered) {
          workspace.style.transform = "";
          setCameraGalleryPeek(false);
          stopCamera({ ...options, force: true });
        }
      }, CAMERA_GALLERY_TRANSITION_MS + 20);
    });
  };
  if (GALLERY_SNAP || state.previewSnapshot || !state.nativeCameraActive || !getNativeBridge()?.previewSnapshot) {
    beginSlide();
  } else {
    Promise.race([isPreviewSnapshotFresh() ? Promise.resolve(true) : requestPreviewSnapshot(),
      new Promise((resolve) => window.setTimeout(() => resolve(false), PREVIEW_SNAPSHOT_WAIT_MS))]).then(beginSlide);
  }

}

function openCameraFromGallery(options = {}) {
  state.zoomAnnouncementPending = true;
  if (state.cameraOrientationSettling) return;
  if (GALLERY_SNAP && !options.prepainted && isMobileView() && window.innerWidth <= window.innerHeight
    && !document.body.classList.contains("gallery-snap-return")) {
    // Draw the switch before the camera-wake work (it blocks drawing for ~250 ms): click, gallery gone,
    // camera body up with its viewfinder covered. The real return runs right after that frame.
    triggerHaptic("medium", 15);
    // Last frame the camera saw, dimmed under the spinner, instead of a black viewfinder while it wakes.
    document.body.classList.toggle("wake-still", Boolean(previewSnapshotImage?.src));
    document.body.classList.add("gallery-snap-return");armGallerySnapReturnBackstop();
    // The viewfinder mode the camera will come back in (the gallery dropped these classes), so the
    // first frame is not the small camera body.
    if (state.viewfinderExpandedPreferred && getNativePlatform() === "android" && !state.videoMode) {
      document.body.classList.add("viewfinder-expanded", "edge-viewfinder");
      document.body.classList.toggle("quiet-viewfinder", Boolean(state.viewfinderQuietPreferred));
    }
    if (state.cameraGalleryDeferred) {
      document.body.classList.remove("camera-gallery-deferred");
      workspace.style.transition = "none";
      workspace.style.transform = "";
    }
    // Two frames: the native wake work runs on the Android UI thread that also draws this page, so
    // starting it one frame later lets the switch reach the screen first.
    window.requestAnimationFrame(() => window.requestAnimationFrame(() => window.setTimeout(() => {
      openCameraFromGallery({ ...options, prepainted: true });
      // The return bailed out without taking over. Usually a flag left behind by an interrupted
      // transition (orientation settle, half-finished slide): clear them and try once more.
      if (!document.body.classList.contains("gallery-camera-returning") && !options.recovered) {
        debugEvent("gallery-camera-transition:recover", {
          active: state.cameraActive, starting: state.cameraStarting, deferred: state.cameraGalleryDeferred,
          settling: state.cameraOrientationSettling, transitioning: state.cameraGalleryTransitioning,
        });
        const warm = state.cameraActive;
        resetMobileTransitionState();
        state.cameraGalleryDeferred = warm;
        openCameraFromGallery({ ...options, prepainted: true, recovered: true });
      }
      // Still no takeover: put the gallery back and park the camera again.
      if (!document.body.classList.contains("gallery-camera-returning")) {
        document.body.classList.remove("gallery-snap-return", "wake-still");
        setCameraGalleryDeferred(state.cameraGalleryDeferred);
        if (state.cameraGalleryDeferred) workspace.style.transform = "translate3d(0, -100svh, 0)";
      }
    }, 0)));
    return;
  }
  if (getNativePlatform() === "android" && window.innerWidth > window.innerHeight) {
    settleCameraOrientationBeforeReturn(options);
    return;
  }
  state.galleryOrientationRequested = false;
  syncGalleryOrientation();
  setNativeCloudSyncMode("camera");
  if (!isMobileView()) {
    startCamera().catch((error) => console.error(error));
    return;
  }
  const reason = options.reason ?? "gallery-camera-open";
  if (returnFromWarmGallery(reason)) {
    return;
  }
  const returnStartedAt = options.startedAt || performance.now();
  const returnToken = options.returnToken || state.galleryCameraReturnToken;
  if (state.cameraActive || state.cameraStarting) {
    if (document.body.classList.contains("gallery-camera-returning")) {
      scheduleGalleryCameraReturnFinish(returnToken, reason, returnStartedAt);
    }
    return;
  }

  clearGalleryCameraReturnTimer();
  state.galleryCameraReturnWarm = false;
  state.galleryCameraReturnWaitingLogged = false;
  state.galleryCameraReturnRevealStarted = false;
  state.galleryCameraReturnRevealAt = 0;
  debugEvent("gallery-camera-transition:start", {
    reason,
    galleryLoaded: state.galleryLoaded,
    rendered: state.galleryRenderedCount,
  });
  state.mobileSettingsOpen = false;
  document.body.classList.add("gallery-camera-returning");
  mobileGallery.style.transition = "";
  mobileGallery.style.transform = "translate3d(0, 0, 0)";
  if (GALLERY_SNAP) {
    // Cold return (camera was released): same as warm, camera screen now, viewfinder waits.
    if (!document.body.classList.contains("gallery-snap-return")) triggerHaptic("medium", 15);
    document.body.classList.add("gallery-snap-return");armGallerySnapReturnBackstop();
  } else parkWorkspaceAboveGallery();
  const nextReturnToken = state.galleryCameraReturnToken;
  startCamera({ automatic: options.automatic, preserveGalleryTransition: true }).catch((error) => {
    console.error(error);
    setStatus("Unable to open the camera.");
    finishGalleryCameraReturn(nextReturnToken, reason, returnStartedAt);
  });

  scheduleGalleryCameraReturnFinish(nextReturnToken, reason, returnStartedAt);
}

async function settleCameraOrientationBeforeReturn(options) {
  const token = ++state.cameraOrientationSettleToken;
  document.body.classList.add("gallery-return-rotated");
  state.cameraOrientationSettling = true;
  state.galleryOrientationRequested = false;
  clearCameraGalleryStopTimer();
  syncGalleryOrientation();
  const startedAt = performance.now();
  let stableSince = 0;
  let lastSize = "";
  let ready = false;
  try {
    while (token === state.cameraOrientationSettleToken
      && document.visibilityState !== "hidden" && performance.now() - startedAt < 1500) {
      await new Promise((resolve) => window.setTimeout(resolve, 25));
      if (window.innerHeight >= window.innerWidth) {
        const size = `${window.innerWidth}x${window.innerHeight}`;
        if (lastSize !== size) stableSince = performance.now();
        lastSize = size;
        if (performance.now() - stableSince >= 100) {
          ready = true;
          break;
        }
      } else {
        stableSince = 0;
        lastSize = "";
      }
    }
  } finally {
    if (token === state.cameraOrientationSettleToken) state.cameraOrientationSettling = false;
  }
  if (token !== state.cameraOrientationSettleToken || document.visibilityState === "hidden") return;
  debugEvent("gallery-camera-transition:orientation-settled", {
    ready, ms: Math.round(performance.now() - startedAt),
    width: window.innerWidth, height: window.innerHeight,
  });
  if (ready && document.visibilityState !== "hidden") {
    resyncNativeCameraPreview("gallery-return-orientation");
    openCameraFromGallery(options);
  } else {
    // Leave the gallery usable if Android did not deliver its layout change.
    document.body.classList.remove("gallery-return-rotated");
    state.galleryOrientationRequested = true;
    syncGalleryOrientation();
  }
}

function openGalleryFromSettings() {
  state.galleryOrientationRequested = true;
  mobileGallery.querySelector(".mobile-gallery__header").style.transform = "";
  setNativeCloudSyncMode("gallery");
  state.mobileSettingsOpen = false;
  state.mobileSettingsReturnPage = "gallery";
  updateMobileCameraState();
  loadGalleryOnDemand().catch((error) => console.error(error));
}

function handleInAppBack() {
  if(quickCameraSettings?.isOpen()){quickCameraSettings.close();return;}
  if(state.videoMode) {
    if(state.videoCaptureInProgress)stopNativeVideoRecording('back').catch(console.error);
    else toggleVideoMode();
    return;
  }
  if(stylePreviewBrowser?.isOpen()){stylePreviewBrowser.close();return;}
  if(sdOverlayBrowser?.isOpen()){sdOverlayBrowser.close();return;}
  if(sdCardBrowser?.isOpen()){sdCardBrowser.back();return;}
  if(cameraSamplePicker) {leaveCameraSamplePicker();return;}
  if(cameraBrowser?.isOpen()) {setCameraListOpen(false);return;}
  if (overlayBrowser?.isOpen()) { overlayBrowser.close();return; }
  if (state.viewfinderExpanded && !(VIEWFINDER_OVERLAY_MODE_HIDDEN && getNativePlatform() === "android")) {
    setViewfinderExpanded(false);
    return;
  }
  debugEvent("navigation:back", {
    viewer: Boolean(state.selectedGalleryItem),
    selection: state.gallerySelectionMode,
    cameraList: state.cameraListOpen,
    favorites: state.favoriteCameraDrawerOpen,
    settings: state.mobileSettingsOpen,
    camera: state.cameraActive || state.cameraStarting,
  });

  if (state.selectedGalleryItem || !galleryViewer.hidden) {
    closeGalleryItem();
    return;
  }
  if (state.gallerySelectionMode) {
    exitGallerySelectionMode();
    return;
  }
  if (state.cameraListOpen) {
    setCameraListOpen(false);
    return;
  }
  if (state.favoriteCameraDrawerOpen) {
    setFavoriteCameraDrawerOpen(false);
    return;
  }

  const openAdvancedSettings = document.querySelector(".advanced-settings-panel[open]");
  if (state.mobileSettingsOpen && openAdvancedSettings instanceof HTMLDetailsElement) {
    openAdvancedSettings.open = false;
    return;
  }

  if (state.mobileSettingsOpen) {
    if (state.mobileSettingsReturnPage === "camera") {
      state.mobileSettingsOpen = false;
      openCameraFromGallery({ reason: "android-back-settings" });
    } else {
      openGalleryFromSettings();
    }
    return;
  }

  // A camera kept warm behind the gallery returns instantly; a stopped one starts cold.
  if ((state.cameraActive && state.cameraGalleryDeferred) || (!state.cameraActive && !state.cameraStarting && !state.cameraStopping)) {
    openCameraFromGallery({ reason: "android-back-gallery" });
  }
}

function prepareCameraReturnFromGallery(reason = "gallery-swipe-prewarm") {
  // A tentative swipe must not bind a portrait preview into a landscape window.
  if (state.cameraOrientationSettling || (getNativePlatform() === "android" && window.innerWidth > window.innerHeight)) return;
  if (!isMobileView() || state.gallerySwipe.prewarmStarted || state.cameraActive || state.cameraStarting) {
    return;
  }
  state.gallerySwipe.prewarmStarted = true;
  setNativeCloudSyncMode("camera");
  state.gallerySwipe.prewarmReason = reason;
  clearGalleryCameraReturnTimer();
  const returnStartedAt = performance.now();
  state.gallerySwipe.prewarmStartedAt = returnStartedAt;
  state.galleryCameraReturnWaitingLogged = false;
  state.galleryCameraReturnRevealStarted = false;
  state.galleryCameraReturnRevealAt = 0;
  state.mobileSettingsOpen = false;
  document.body.classList.add("gallery-camera-returning");
  const returnToken = state.galleryCameraReturnToken;
  state.gallerySwipe.prewarmToken = returnToken;
  debugEvent("gallery-camera-transition:prewarm-start", {
    reason,
    distance: Math.round(state.gallerySwipe.distance),
    galleryLoaded: state.galleryLoaded,
    rendered: state.galleryRenderedCount,
  });
  startCamera({ preserveGalleryTransition: true }).catch((error) => {
    console.error(error);
    setStatus("Unable to open the camera.");
    finishGalleryCameraReturn(returnToken, reason, returnStartedAt);
  });
}

function cancelPreparedCameraReturnFromGallery(reason = "gallery-swipe-cancel") {
  if (!state.gallerySwipe.prewarmStarted) {
    mobileGallery.style.transform = "";
    return;
  }
  const returnToken = state.gallerySwipe.prewarmToken;
  const prewarmStartedAt = state.gallerySwipe.prewarmStartedAt || performance.now();
  state.gallerySwipe.prewarmStarted = false;
  state.gallerySwipe.prewarmReason = "";
  state.gallerySwipe.prewarmStartedAt = 0;
  state.gallerySwipe.prewarmToken = 0;
  setNativeCloudSyncMode("gallery");
  clearGalleryCameraReturnTimer();
  document.body.classList.remove("gallery-camera-returning");
  mobileGallery.style.transition = "";
  mobileGallery.style.transform = "";
  debugEvent("gallery-camera-transition:prewarm-cancel", {
    reason,
    ms: Math.round(performance.now() - prewarmStartedAt),
    cameraActive: state.cameraActive,
    cameraStarting: state.cameraStarting,
  });
  if (state.cameraActive || state.cameraStarting) {
    stopCamera({ force: true, skipGalleryLoad: true });
  } else if (returnToken === state.galleryCameraReturnToken) {
    updateMobileCameraState();
  }
}

function scheduleGalleryCameraReturnFinish(token, reason, startedAt) {
  state.galleryCameraReturnTimer = window.setTimeout(() => {
    if (token !== state.galleryCameraReturnToken) {
      return;
    }
    const elapsed = performance.now() - startedAt;
    const cameraUiReady = state.cameraActive || state.cameraStarting;
    const expectsNativePreview = isNativeCameraAvailable() && !USE_WEB_FILTERED_CAMERA_PREVIEW;
    const cameraRevealReady = cameraUiReady && (!expectsNativePreview || state.nativeCameraReady)
      && !state.nativeExpandedPreviewPending;
    if (cameraUiReady && expectsNativePreview && !state.nativeCameraReady && !state.galleryCameraReturnWaitingLogged) {
      state.galleryCameraReturnWaitingLogged = true;
      debugEvent("gallery-camera-transition:waiting-native", {
        reason,
        elapsed: Math.round(elapsed),
        nativeActive: state.nativeCameraActive,
        nativeReady: state.nativeCameraReady,
      });
    }

    if (!state.galleryCameraReturnRevealStarted && (cameraRevealReady || elapsed >= GALLERY_CAMERA_RETURN_MAX_WAIT_MS)) {
      startGalleryCameraReturnReveal(token, reason, startedAt, elapsed >= GALLERY_CAMERA_RETURN_MAX_WAIT_MS);
    }

    if (state.galleryCameraReturnRevealStarted && performance.now() - state.galleryCameraReturnRevealAt >= CAMERA_GALLERY_TRANSITION_MS + 40) {
      finishGalleryCameraReturn(token, reason, startedAt);
      return;
    }
    scheduleGalleryCameraReturnFinish(token, reason, startedAt);
  }, 16); // ~one frame: reveal as soon as the camera is live, not up to 50 ms later
}

function startGalleryCameraReturnReveal(token, reason, startedAt, timedOut = false) {
  if (token !== state.galleryCameraReturnToken || state.galleryCameraReturnRevealStarted) {
    return;
  }
  state.galleryCameraReturnRevealStarted = true;
  state.galleryCameraReturnRevealAt = performance.now();
  const slide = `transform ${CAMERA_GALLERY_TRANSITION_MS}ms cubic-bezier(0.2, 0.8, 0.2, 1)`;
  if (GALLERY_SNAP) {
    // Live view is ready: lift the cover now (cold returns get their click here, warm ones had it on tap).
    if (!document.body.classList.contains("gallery-snap-return")) triggerHaptic("medium", 15);
    hidePreviewSnapshot();
    cancelSeamlessAnimations();
    workspace.style.transition = "none";
    workspace.style.transform = "";
    mobileGallery.style.transition = "none";
    mobileGallery.style.transform = `translate3d(0, ${Math.max(window.innerHeight, 1)}px, 0)`;
    // Back-date the reveal so the return poll finishes on this same tick (it owns the finish).
    state.galleryCameraReturnRevealAt = performance.now() - CAMERA_GALLERY_TRANSITION_MS - 40;
  } else if (SEAMLESS_GALLERY_SLIDE) {
    // Park the camera just above the gallery (both layers, still covered), then move all three together.
    const above = -Math.max(1, window.innerHeight - readGalleryOffsetY());
    hidePreviewSnapshot();
    cancelNativePreviewOffsetAnimation();
    workspace.style.transition = "none";
    workspace.style.transform = `translate3d(0, ${above}px, 0)`;
    state.nativePreviewOffsetY = above;state.nativePreviewOffsetX = 0;
    state.nativePreviewOffsetSentY = above;state.nativePreviewOffsetSentX = 0;
    const parked = state.nativeCameraActive
      ? Promise.resolve(getNativeBridge()?.setPreviewOffset?.({ x: 0, y: above })).catch(console.error)
      : Promise.resolve();
    const galleryFrom = readGalleryOffsetY();
    // Hold the finish timer until the slide really starts.
    state.galleryCameraReturnRevealAt = performance.now() + 1e6;
    parked.then(waitForSmoothFrames).then(() => {
      if (token !== state.galleryCameraReturnToken) return;
      // One clock for both page halves (and the same start for the native preview): separate CSS
      // transitions started a frame apart and opened a black band between camera and gallery.
      const height = Math.max(window.innerHeight, 1);
      const timing = {duration: CAMERA_GALLERY_TRANSITION_MS, easing: "cubic-bezier(0.2, 0.8, 0.2, 1)", fill: "both"};
      workspace.style.transition = "none";
      mobileGallery.style.transition = "none";
      seamlessReturnAnimations.forEach((animation) => animation.cancel());
      seamlessReturnAnimations = [
        workspace.animate([{transform: `translate3d(0, ${above}px, 0)`}, {transform: "translate3d(0, 0, 0)"}], timing),
        mobileGallery.animate([{transform: `translate3d(0, ${galleryFrom}px, 0)`}, {transform: `translate3d(0, ${height}px, 0)`}], timing),
      ];
      const startTime = (document.timeline.currentTime || performance.now()) + SEAMLESS_RETURN_LEAD_MS;
      seamlessReturnAnimations.forEach((animation) => { animation.startTime = startTime; });
      workspace.style.transform = "translate3d(0, 0, 0)";
      mobileGallery.style.transform = `translate3d(0, ${height}px, 0)`;
      state.galleryCameraReturnRevealAt = performance.now() + SEAMLESS_RETURN_LEAD_MS;
      const nativeBridge = getNativeBridge();
      if (state.nativeCameraActive && nativeBridge?.animatePreviewOffset) {
        state.nativePreviewOffsetY = 0;state.nativePreviewOffsetSentY = 0;
        state.nativePreviewSlide = {x: 0, y: 0, until: performance.now() + SEAMLESS_RETURN_LEAD_MS + CAMERA_GALLERY_TRANSITION_MS + 50};
        nativeBridge.animatePreviewOffset({x: 0, y: 0, durationMs: CAMERA_GALLERY_TRANSITION_MS,
          delayMs: SEAMLESS_RETURN_LEAD_MS, easing: CAMERA_GALLERY_EASE}).catch(console.error);
      } else {
        animateNativePreviewOffsetTo(0, CAMERA_GALLERY_TRANSITION_MS, CAMERA_GALLERY_EASE);
      }
    });
  } else {
  mobileGallery.style.transition = slide;
  mobileGallery.style.transform = "translate3d(0, 0, 0)";
  window.requestAnimationFrame(() => {
    if (token !== state.galleryCameraReturnToken) {
      return;
    }
    mobileGallery.style.transform = `translate3d(0, ${Math.max(window.innerHeight, 1)}px, 0)`;
  });
  }
  debugEvent("gallery-camera-transition:reveal-start", {
    reason,
    ms: Math.round(state.galleryCameraReturnRevealAt - startedAt),
    timedOut,
    nativeActive: state.nativeCameraActive,
    nativeReady: state.nativeCameraReady,
  });
}

function finishGalleryCameraReturn(token, reason = "gallery-camera-open", startedAt = performance.now()) {
  cameraSamples?.setActive(Boolean(cameraBrowser?.isOpen() || cameraSamplePicker));
  if (token !== state.galleryCameraReturnToken) {
    return;
  }
  if (state.galleryCameraReturnTimer) {
    window.clearTimeout(state.galleryCameraReturnTimer);
  }
  state.galleryCameraReturnTimer = 0;
  state.galleryCameraReturnRevealStarted = false;
  state.galleryCameraReturnRevealAt = 0;
  state.gallerySwipe.prewarmStarted = false;
  state.gallerySwipe.prewarmReason = "";
  state.gallerySwipe.prewarmStartedAt = 0;
  state.gallerySwipe.prewarmToken = 0;
  document.body.classList.remove("gallery-camera-returning");
  document.body.classList.remove("gallery-return-rotated");
  cancelGalleryEntryRotationHold();
  document.body.classList.remove("gallery-snap-return", "wake-still");
  if (SEAMLESS_GALLERY_SLIDE) {
    workspace.style.transition = ""; workspace.style.transform = "";
    mobileGallery.style.transition = ""; mobileGallery.style.transform = "";
    seamlessReturnAnimations.forEach((animation) => animation.cancel());
    seamlessReturnAnimations = [];
  }
  state.galleryOrientationRequested = false;
  updateMobileCameraState();
  announceZoomLevel();
  mobileGallery.style.transition = "";
  mobileGallery.style.transform = "";
  if(cameraSamplePickerReturning) {
    cameraSamplePickerReturning=false;
    cameraBrowser.resume();state.cameraListOpen=true;cameraSamples.setActive(true);
  }
  const warm = Boolean(state.galleryCameraReturnWarm);
  state.galleryCameraReturnWarm = false;
  if (warm) {
    state.debug.warmGalleryReturnCount += 1;
    state.debug.lastWarmGalleryReturnMs = Math.round(performance.now() - startedAt);
  } else {
    state.debug.coldGalleryReturnCount += 1;
    state.debug.lastColdGalleryReturnMs = Math.round(performance.now() - startedAt);
  }
  debugEvent(warm ? "gallery-camera-transition:warm-end" : "gallery-camera-transition:end", {
    reason,
    ms: Math.round(performance.now() - startedAt),
    cameraActive: state.cameraActive,
    cameraStarting: state.cameraStarting,
    nativeActive: state.nativeCameraActive,
    nativeReady: state.nativeCameraReady,
  });
}

function setCameraListOpen(open) {
  if(open)quickCameraSettings?.close();
  state.cameraListOpen = Boolean(cameraBrowser && open && state.cameraActive && isMobileView());
  if (state.cameraListOpen) cameraBrowser.open();
  else cameraBrowser?.close();
}

function setFavoriteCameraDrawerOpen(open) {
  if (open) setCameraListOpen(true);
}

function syncCameraListSelection() {
  cameraBrowser?.refresh();
}

function beginCameraSwipe(clientX, clientY, pointerId, target, captureTarget) {
  if (state.cameraSwipe.active || !state.cameraActive || !isMobileView() || isCameraSwipeBlockedTarget(target)) {
    return false;
  }

  state.cameraSwipe.active = true;
  state.cameraSwipe.pointerId = pointerId;
  state.cameraSwipe.startX = clientX;
  state.cameraSwipe.startY = clientY;
  state.cameraSwipe.axis = null;
  state.cameraSwipe.distance = 0;
  state.cameraSwipe.startedInCameraList = target instanceof Element && Boolean(target.closest(".camera-list-drawer"));
  state.cameraSwipe.startedInFavoriteDrawer = target instanceof Element && Boolean(target.closest(".favorite-camera-drawer"));
  state.cameraSwipe.horizontalDirection = null;
  workspace.style.transition = "none";
  cancelNativePreviewOffsetAnimation();

  if (
    !state.cameraSwipe.startedInCameraList
    && !state.cameraSwipe.startedInFavoriteDrawer
    && !(target instanceof Element && target.closest("#cameraPreviewGalleryButton"))
    && captureTarget?.setPointerCapture
    && typeof pointerId === "number"
  ) {
    captureTarget.setPointerCapture(pointerId);
  }

  return true;
}

function moveCameraSwipe(clientX, clientY, pointerId, event) {
  if (!state.cameraSwipe.active || pointerId !== state.cameraSwipe.pointerId) {
    return;
  }

  const deltaX = clientX - state.cameraSwipe.startX;
  const deltaY = clientY - state.cameraSwipe.startY;

  if (!state.cameraSwipe.axis && Math.max(Math.abs(deltaX), Math.abs(deltaY)) > 10) {
    state.cameraSwipe.axis = Math.abs(deltaX) > Math.abs(deltaY) * 1.2 ? "horizontal" : "vertical";
    if (state.cameraSwipe.axis === "horizontal") {
      state.cameraSwipe.horizontalDirection = deltaX < 0 ? "left" : "right";
    }
    if (state.cameraSwipe.axis === "vertical" && (state.cameraListOpen || state.favoriteCameraDrawerOpen)) {
      cancelCameraSwipe(pointerId, event.currentTarget);
      return;
    }
    if (state.cameraSwipe.axis === "vertical") {
      state.cameraSwipe.verticalDirection = deltaY > 0 ? 'down' : 'up';
      if (deltaY < 0) setCameraGalleryPeek(true);
    }
  }

  if (state.cameraSwipe.axis === "horizontal") {
    const direction = state.cameraSwipe.horizontalDirection ?? (deltaX < 0 ? "left" : "right");
    let distance = 0;
    if (state.cameraListOpen) {
      distance = Math.max(0, -deltaX);
    } else if (state.favoriteCameraDrawerOpen) {
      distance = Math.max(0, deltaX);
    } else {
      distance = direction === "left" ? Math.max(0, -deltaX) : Math.max(0, deltaX);
    }
    state.cameraSwipe.distance = distance;
    if (distance > 8) {
      event.preventDefault();
    }
    return;
  }

  if (state.cameraSwipe.axis !== "vertical") {
    return;
  }

  if (state.cameraSwipe.verticalDirection === 'down') {
    state.cameraSwipe.distance = Math.max(0, deltaY);
    if (state.cameraSwipe.distance > 8) event.preventDefault();
    return;
  }

  const distance = Math.max(0, -deltaY);
  state.cameraSwipe.distance = distance;
  if (distance > 8) {
    event.preventDefault();
  }

  const eased = Math.min(window.innerHeight, distance * 0.92);
  workspace.style.transform = `translate3d(0, ${-eased}px, 0)`;
  scheduleNativePreviewOffsetUpdate(-eased);
}

function cancelCameraSwipe(pointerId, captureTarget) {
  state.cameraSwipe.active = false;
  state.cameraSwipe.pointerId = null;
  state.cameraSwipe.axis = null;
  state.cameraSwipe.distance = 0;
  state.cameraSwipe.startedInCameraList = false;
  state.cameraSwipe.startedInFavoriteDrawer = false;
  state.cameraSwipe.horizontalDirection = null;
  workspace.style.transition = "";
  workspace.style.transform = "";
  setCameraGalleryPeek(false);
  animateNativePreviewOffsetTo(0, 180);
  scheduleNativePreviewRectUpdate();
  if (captureTarget?.hasPointerCapture?.(pointerId)) {
    captureTarget.releasePointerCapture(pointerId);
  }
}

function endCameraSwipe(pointerId, captureTarget) {
  if (!state.cameraSwipe.active || pointerId !== state.cameraSwipe.pointerId) {
    return;
  }

  const axis = state.cameraSwipe.axis;
  const horizontalDirection = state.cameraSwipe.horizontalDirection;
  const horizontalThreshold = Math.min(90, window.innerWidth * 0.22);
  const gesturesAllowed = !state.gifCaptureInProgress && !state.videoCaptureInProgress;
  const shouldOpenCameraList = axis === "horizontal"
    && gesturesAllowed
    && horizontalDirection === "right"
    && !state.cameraListOpen
    && !state.favoriteCameraDrawerOpen
    && state.cameraSwipe.distance > horizontalThreshold;
  const shouldOpenFavoriteDrawer = axis === "horizontal"
    && gesturesAllowed
    && horizontalDirection === "left"
    && !state.cameraListOpen
    && !state.favoriteCameraDrawerOpen
    && state.cameraSwipe.distance > horizontalThreshold;
  const shouldCloseCameraList = axis === "horizontal" && gesturesAllowed && state.cameraListOpen && state.cameraSwipe.distance > horizontalThreshold;
  const shouldCloseFavoriteDrawer = axis === "horizontal" && gesturesAllowed && state.favoriteCameraDrawerOpen && state.cameraSwipe.distance > horizontalThreshold;
  const shouldOpenGallery = axis === "vertical"
    && state.cameraSwipe.verticalDirection !== 'down'
    && gesturesAllowed
    && !state.cameraListOpen
    && !state.favoriteCameraDrawerOpen
    && state.cameraSwipe.distance > Math.min(140, window.innerHeight * 0.18);
  const shouldOpenOverlays = axis === 'vertical' && state.cameraSwipe.verticalDirection === 'down'
    && gesturesAllowed && state.cameraSwipe.distance > Math.min(100, window.innerHeight * .15);
  state.cameraSwipe.active = false;
  state.cameraSwipe.pointerId = null;
  state.cameraSwipe.axis = null;
  state.cameraSwipe.startedInCameraList = false;
  state.cameraSwipe.startedInFavoriteDrawer = false;
  state.cameraSwipe.horizontalDirection = null;
  if (captureTarget?.hasPointerCapture?.(pointerId)) {
    captureTarget.releasePointerCapture(pointerId);
  }
  workspace.style.transition = "transform 220ms ease";

  if (shouldOpenOverlays) {
    workspace.style.transform = '';setCameraGalleryPeek(false);
    animateNativePreviewOffsetTo(0,160);openPhotoOverlayBrowser();return;
  }

  if (shouldOpenCameraList || shouldCloseCameraList || shouldOpenFavoriteDrawer || shouldCloseFavoriteDrawer) {
    state.cameraSwipe.suppressNextListClick = (shouldCloseCameraList || shouldCloseFavoriteDrawer) && state.cameraSwipe.distance > 8;
    setCameraListOpen(shouldOpenCameraList);
    setFavoriteCameraDrawerOpen(shouldOpenFavoriteDrawer);
    workspace.style.transition = "";
    workspace.style.transform = "";
    setCameraGalleryPeek(false);
    animateNativePreviewOffsetTo(0, 160);
    scheduleNativePreviewRectUpdate();
    return;
  }

  if (shouldOpenGallery) {
    openGalleryFromCamera({ reason: "camera-swipe" });
    return;
  }

  workspace.style.transform = "";
  animateNativePreviewOffsetTo(0, 220);
  window.setTimeout(() => {
    workspace.style.transition = "";
    setCameraGalleryPeek(false);
    scheduleNativePreviewRectUpdate();
  }, 220);
}

function firstTouch(event) {
  return event.changedTouches[0] ?? event.touches[0] ?? null;
}

function findSwipeTouch(event) {
  for (const touch of event.changedTouches) {
    if (touch.identifier === state.cameraSwipe.pointerId) {
      return touch;
    }
  }
  return null;
}

function handleCameraSwipeTouchStart(event) {
  const touch = firstTouch(event);
  if (!touch) {
    return;
  }
  beginCameraSwipe(touch.clientX, touch.clientY, touch.identifier, event.target, null);
}

function handleCameraSwipeTouchMove(event) {
  const touch = findSwipeTouch(event);
  if (!touch) {
    return;
  }
  moveCameraSwipe(touch.clientX, touch.clientY, touch.identifier, event);
}

function handleCameraSwipeTouchEnd(event) {
  const touch = findSwipeTouch(event);
  if (!touch) {
    return;
  }
  endCameraSwipe(touch.identifier, null);
}

function handleGallerySwipeStart(event) {
  if(cameraSamplePicker || galleryHoldMenu?.isOpen())return;
  if (
    !isMobileView()
    || (state.cameraActive && !state.cameraGalleryDeferred)
    || (!isGalleryLandscapeLayout() && (mobileGallery.scrollTop > 0 || window.scrollY > 0))
    || state.gallerySelectionMode
    || event.target.closest?.("input, select")
    || (event.target.closest?.("button") && !event.target.closest?.(".mobile-gallery__item"))
    || state.gallerySwipe.active
  ) {
    return;
  }
  const touch = firstTouch(event);
  if (!touch) {
    return;
  }
  state.gallerySwipe.active = true;
  mobileGallery.querySelector(".mobile-gallery__header").style.transform = "";
  state.gallerySwipe.pointerId = touch.identifier;
  state.gallerySwipe.startY = touch.clientY;
  state.gallerySwipe.startX = touch.clientX;
  state.gallerySwipe.landscape = isGalleryLandscapeLayout();
  state.gallerySwipe.axis = null;
  state.gallerySwipe.allowLeft = state.gallerySwipe.landscape && mobileGallery.scrollLeft <= 18;
  state.gallerySwipe.allowRight = state.gallerySwipe.landscape
    && mobileGallery.scrollWidth - mobileGallery.clientWidth - mobileGallery.scrollLeft <= 18;
  state.gallerySwipe.startScrollTop = mobileGallery.scrollTop;
  state.gallerySwipe.distance = 0;
  state.gallerySwipe.prewarmStarted = false;
  state.gallerySwipe.prewarmReason = "";
  state.gallerySwipe.prewarmStartedAt = 0;
  state.gallerySwipe.prewarmToken = 0;
}

function handleGallerySwipeMove(event) {
  if (!state.gallerySwipe.active) {
    return;
  }
  const touch = Array.from(event.changedTouches).find((candidate) => candidate.identifier === state.gallerySwipe.pointerId);
  if (!touch) {
    return;
  }
  const dx = touch.clientX - state.gallerySwipe.startX;
  const dy = touch.clientY - state.gallerySwipe.startY;
  if (state.gallerySwipe.landscape && !state.gallerySwipe.axis) {
    if (Math.max(Math.abs(dx), Math.abs(dy)) < 8) return;
    if (dy > 0 && dy > Math.abs(dx)) state.gallerySwipe.axis = "down";
    else if (state.gallerySwipe.allowLeft && dx > Math.abs(dy)) state.gallerySwipe.axis = "right";
    else if (state.gallerySwipe.allowRight && -dx > Math.abs(dy)) state.gallerySwipe.axis = "left";
    else { state.gallerySwipe.active = false; return; }
  }
  const distance = Math.max(0, state.gallerySwipe.axis === "right" ? dx : state.gallerySwipe.axis === "left" ? -dx : dy);
  state.gallerySwipe.distance = distance;
  if ((state.gallerySwipe.landscape || state.gallerySwipe.startScrollTop <= 0) && distance > 8) {
    event.preventDefault();
    const offset = Math.min(window.innerHeight * 0.35, distance * 0.45);
    mobileGallery.style.transform = ['right','left'].includes(state.gallerySwipe.axis)
      ? `translate3d(${state.gallerySwipe.axis === 'left' ? -offset : offset}px, 0, 0)` : `translate3d(0, ${offset}px, 0)`;
    if (distance >= GALLERY_CAMERA_PREWARM_DISTANCE) {
      prepareCameraReturnFromGallery("gallery-swipe-prewarm");
    }
  }
}

function handleGallerySwipeEnd(event) {
  if (!state.gallerySwipe.active) {
    return;
  }
  const shouldOpenCamera = event?.type !== "touchcancel" && state.gallerySwipe.distance > Math.min(120, window.innerHeight * 0.16);
  const prewarmStarted = state.gallerySwipe.prewarmStarted;
  const prewarmStartedAt = state.gallerySwipe.prewarmStartedAt;
  const prewarmToken = state.gallerySwipe.prewarmToken;
  const prewarmReason = state.gallerySwipe.prewarmReason || "gallery-swipe-prewarm";
  state.gallerySwipe.active = false;
  state.gallerySwipe.pointerId = null;
  state.gallerySwipe.startY = 0;
  state.gallerySwipe.distance = 0;
  state.gallerySwipe.prewarmStarted = false;
  state.gallerySwipe.prewarmReason = "";
  state.gallerySwipe.prewarmStartedAt = 0;
  state.gallerySwipe.prewarmToken = 0;
  if (shouldOpenCamera) {
    openCameraFromGallery({
      reason: prewarmStarted ? prewarmReason : "gallery-swipe",
      startedAt: prewarmStartedAt,
      returnToken: prewarmToken,
    });
    return;
  }
  mobileGallery.querySelector(".mobile-gallery__header").style.transform = "";
  if (prewarmStarted) {
    state.gallerySwipe.prewarmStarted = true;
    state.gallerySwipe.prewarmReason = prewarmReason;
    state.gallerySwipe.prewarmStartedAt = prewarmStartedAt;
    state.gallerySwipe.prewarmToken = prewarmToken;
    cancelPreparedCameraReturnFromGallery("gallery-swipe-cancel");
    return;
  }
  mobileGallery.style.transform = "";
}

async function selectFilter(filename, options = {}) {
  if (filename === RANDOM_CAMERA_FILENAME) {
    state.randomCameraEnabled = true;
    cameraLookSelect.value = RANDOM_CAMERA_FILENAME;
    syncCameraListSelection();
    updateMobileCameraState();
    setStatus("Random Cam enabled. Each shot will pick a different camera preset.");
    schedulePreviewLook();
    return;
  }

  if (!options.keepRandomMode) {
    state.randomCameraEnabled = false;
  }
  // A user pick of an unframed camera gives back the overlay the frame prompt replaced.
  if (!options.skipStatus) restoreOverlayAfterFramedCamera(filename);

  lookSelect.value = filename;
  cameraLookSelect.value = state.randomCameraEnabled ? RANDOM_CAMERA_FILENAME : filename;
  writeStoredSelectedCamera(filename);
  document.dispatchEvent(new CustomEvent('kono:camera-selected',{detail:{filename}}));
  syncCameraListSelection();
  intensitySlider.value = defaults.intensity;
  applyFilterEffectDefaults(filename);
  syncIntensityControlState();
  updateEffectControlState();
  syncEffectInputs();
  updateMobileCameraState();
  if (!options.keepRandomMode) schedulePreviewLook();

  if (!state.source && !state.cameraActive) {
    return;
  }

  if (options.skipPreviewWork || state.nativeCameraActive) {
    getCaptureLutBase64(filename, await ensureLutBytes(filename));
    debugEvent("filter:selected-capture-only", {
      camera: state.filterMap.get(filename)?.name ?? filename,
      random: state.randomCameraEnabled,
    });
    if (!options.skipStatus) {
      setStatus(
        state.randomCameraEnabled
          ? `Random Cam picked ${state.filterMap.get(filename)?.name ?? filename}.`
          : `${state.filterMap.get(filename)?.name ?? filename} loaded.`
      );
    }
    return;
  }

  await ensureLutTexture(filename);
  if (state.cameraActive && !state.nativeCameraActive && cameraPreview.videoWidth && cameraPreview.videoHeight) {
    renderLiveCameraFrameNow();
    startLiveCameraRender();
  }
  if (!state.cameraActive) {
    await ensureCameraOverlayImages(filename);
    if (state.sourceResolution.width && state.sourceResolution.height) {
      fitCanvasToFilterOutputSize(filename, state.sourceResolution.width, state.sourceResolution.height, STILL_IMAGE_MAX_SIDE);
    }
  }
  renderImageAfterSettingsChange();
  setStatus(
    state.randomCameraEnabled
      ? `Random Cam picked ${state.filterMap.get(filename)?.name ?? filename}.`
      : `${state.filterMap.get(filename)?.name ?? filename} loaded.`
  );
}

function handleFilterSelection(filename) {
  selectFilter(filename).catch((error) => {
    console.error(error);
    setStatus("Failed to load the selected filter.");
  });
}

function isTextInputFocused() {
  const activeTag = document.activeElement?.tagName;
  return activeTag === "INPUT" || activeTag === "SELECT" || activeTag === "TEXTAREA";
}

function updateIntensityLabel() {
  const selectedFilter = state.filterMap.get(lookSelect.value);
  const isBnWFamily = selectedFilter?.groupFilename === "BNW";
  intensityValue.textContent = `${isBnWFamily ? 100 : intensitySlider.value}%`;
}

function syncIntensityControlState() {
  const selectedFilter = state.filterMap.get(lookSelect.value);
  const isBnWFamily = selectedFilter?.groupFilename === "BNW";
  intensitySlider.disabled = isBnWFamily;
  updateIntensityLabel();
}

function updateEffectControlState() {
  for (const effect of VISIBLE_EFFECTS) {
    const refs = state.effectInputs.get(effect.id);
    if (!refs) {
      continue;
    }

    if (effect.kind === "toggle") {
      refs.input.checked = state.effects[effect.id].enabled;
    } else {
      refs.input.value = String(state.effects[effect.id].value);
      if (refs.value) {
        refs.value.textContent = formatEffectValue(effect, state.effects[effect.id].value);
      }
    }
  }
}

function syncEffectInputs() {
  refreshSettingsCameraName();
  for (const effect of VISIBLE_EFFECTS) {
    const refs = state.effectInputs.get(effect.id);
    if (!refs) {
      continue;
    }

    if (effect.kind === "toggle") {
      refs.input.checked = state.effects[effect.id].enabled;
    } else {
      refs.input.value = String(state.effects[effect.id].value);
      refs.value.textContent = formatEffectValue(effect, state.effects[effect.id].value);
    }
  }
}



function formatEffectValue(effect, value) {
  if (effect.kind === "toggle") {
    return value ? "On" : "Off";
  }

  if (Number.isInteger(effect.step)) {
    return `${value > 0 ? "+" : ""}${Math.round(value)}`;
  }

  return `${value > 0 ? "+" : ""}${value.toFixed(2)}`;
}

function cloneEffectDefaults() {
  return JSON.parse(JSON.stringify(EFFECT_DEFAULTS));
}

function cloneOverlaySelections(selections) {
  return {
    grain: selections?.grain ?? 0,
    dust: selections?.dust ?? 0,
    lightLeak: selections?.lightLeak ?? 0,
    vignette: selections?.vignette ?? 0,
    stackTransform: selections?.stackTransform ?? 0,
    rainbowFallback: selections?.rainbowFallback ?? 0,
  };
}

function getEffectById(effectId) {
  return EFFECT_CATALOG.find((effect) => effect.id === effectId);
}

function setStatus(message) {
  statusMessage.textContent = message;
  debugEvent("status", message);
}

function debugEvent(type, details = null) {
  const entry = {
    t: new Date().toISOString(),
    session: DEBUG_SESSION_ID,
    type,
    details,
  };
  state.debug.events.push(entry);
  if (state.debug.events.length > DEBUG_EVENT_LIMIT) {
    state.debug.events.splice(0, state.debug.events.length - DEBUG_EVENT_LIMIT);
  }
  if (debugPersistTimer === null) {
    debugPersistTimer = window.setTimeout(() => persistDebugHistory(), 1000);
  }
}

function getLatestNativeTimingEvent() {
  for (let index = state.debug.events.length - 1; index >= 0; index -= 1) {
    const event = state.debug.events[index];
    if (
      (event.type === "native-capture-stack:success"
        || event.type === "native-capture-simple:success"
        || event.type === "native-stack:success")
      && event.details?.metrics
    ) {
      return event;
    }
  }
  return null;
}

function buildDebugReport() {
  const selected = state.filterMap.get(lookSelect.value);
  const videoTrack = state.cameraStream?.getVideoTracks?.()[0];
  const trackSettings = videoTrack?.getSettings?.() ?? null;
  const latestNativeTiming = getLatestNativeTimingEvent();
  const liveAverage = state.debug.liveFrameCount
    ? state.debug.liveFrameTotalMs / state.debug.liveFrameCount
    : 0;
  const memory = performance.memory
    ? {
      usedMB: Math.round(performance.memory.usedJSHeapSize / 1024 / 1024),
      totalMB: Math.round(performance.memory.totalJSHeapSize / 1024 / 1024),
      limitMB: Math.round(performance.memory.jsHeapSizeLimit / 1024 / 1024),
    }
    : null;

  return JSON.stringify({
    generatedAt: new Date().toISOString(),
    location: window.location.href,
    userAgent: navigator.userAgent,
    viewport: {
      width: window.innerWidth,
      height: window.innerHeight,
      dpr: window.devicePixelRatio,
      mobile: isMobileView(),
    },
    camera: {
      active: state.cameraActive,
      nativeActive: state.nativeCameraActive,
      nativeReady: state.nativeCameraReady,
      warmGallery: state.cameraGalleryDeferred,
      galleryTransitioning: state.cameraGalleryTransitioning,
      galleryReturnTransitioning: document.body.classList.contains("gallery-camera-returning"),
      keepWarmMs: CAMERA_GALLERY_KEEP_WARM_MS,
      facingMode: state.cameraFacingMode,
      flashEnabled: state.cameraFlashEnabled,
      cropFactor: getCameraCropFactor(),
      halfSizeSave: state.halfSizeSave,
      minimalMode: state.minimalMode,
      focalLabelEnabled: state.focalLabelEnabled,
      zoomHapticsEnabled: state.zoomHapticsEnabled,
      singleUseLabEnabled: state.singleUseLabEnabled,
      captureInProgress: state.cameraCaptureInProgress,
      gifCaptureInProgress: state.gifCaptureInProgress,
      videoCaptureInProgress: state.videoCaptureInProgress,
      shutterLongPressAction: state.shutterLongPressAction,
      gifDuration: state.gifDuration,
      gifBoomerang: state.gifBoomerang,
      focusDistance: state.focusDistance,
      lastGifCapture: state.debug.lastGifCapture,
      lastVideoCapture: state.debug.lastVideoCapture,
      lastGalleryGifBoomerang: state.debug.lastGalleryGifBoomerang,
      lastFocusLock: state.debug.lastFocusLock,
      videoWidth: cameraPreview.videoWidth,
      videoHeight: cameraPreview.videoHeight,
      trackSettings,
    },
    ui: {
      theme: state.theme,
      resolvedTheme: getResolvedTheme(),
      accentColor: state.accentColor,
    },
    renderer: {
      canvasWidth: canvas.width,
      canvasHeight: canvas.height,
      sourceWidth: state.sourceResolution.width,
      sourceHeight: state.sourceResolution.height,
      glMaxTextureSize: gl ? gl.getParameter(gl.MAX_TEXTURE_SIZE) : null,
      selectedCamera: selected?.name ?? lookSelect.value,
      selectedFilename: lookSelect.value,
      isBnw: Boolean(selected?.isBnw),
      memory,
    },
    livePreview: {
      frames: state.debug.liveFrameCount,
      lastMs: Math.round(state.debug.lastLiveFrameMs),
      avgMs: Math.round(liveAverage),
      maxMs: Math.round(state.debug.maxLiveFrameMs),
    },
    nativeTiming: latestNativeTiming
      ? {
        type: latestNativeTiming.type,
        camera: latestNativeTiming.details?.camera ?? null,
        at: latestNativeTiming.t,
        metrics: latestNativeTiming.details.metrics,
      }
      : null,
    hardwareShutter: {
      native: state.debug.lastHardwareShutterNative,
      latestNativeEvent: state.debug.lastHardwareShutterNativeEvent ?? null,
      latestCaptureRequest: state.debug.lastHardwareShutterResult,
      shortCode: hardwareShutterDebugCode?.textContent ?? null,
    },
    debugHistory: {
      sessionId: DEBUG_SESSION_ID,
      persisted: true,
      sessions: state.debug.sessions,
      lastOpenedAt: state.debug.lastOpenedAt,
      storedEvents: state.debug.events.length,
    },
    saveQueue: {
      nativeDeveloping: state.nativePhotoDevelopments.size,
      queued: state.cameraSaveQueue.length,
      pendingCaptures: state.cameraPendingCaptureCount,
      processing: state.cameraSaveProcessing,
      captures: state.debug.captureCount,
      lastCaptureMs: Math.round(state.debug.lastCaptureMs),
      lastCaptureBytes: state.debug.lastCaptureBytes,
      saves: state.debug.saveCount,
      lastSaveMs: Math.round(state.debug.lastSaveMs),
      maxSaveMs: Math.round(state.debug.maxSaveMs),
      lastQueueDelayMs: Math.round(state.debug.lastQueueDelayMs),
    },
    transitionPerf: {
      warmGalleryOpens: state.debug.warmGalleryOpenCount,
      warmGalleryReturns: state.debug.warmGalleryReturnCount,
      coldGalleryReturns: state.debug.coldGalleryReturnCount,
      lastWarmGalleryOpenMs: state.debug.lastWarmGalleryOpenMs,
      lastWarmGalleryReturnMs: state.debug.lastWarmGalleryReturnMs,
      lastColdGalleryReturnMs: state.debug.lastColdGalleryReturnMs,
      galleryTransitionEndRenders: state.debug.galleryTransitionEndRenderCount,
      lastGalleryTransitionEndRenderWaitMs: state.debug.lastGalleryTransitionEndRenderWaitMs,
      lastGalleryTransitionEndRenderMs: state.debug.lastGalleryTransitionEndRenderMs,
    },
    gallery: {
      items: state.galleryItems.length,
      objectUrls: state.galleryObjectUrls.length,
      rendered: state.galleryRenderedCount,
      dirty: state.galleryDirty,
      hiddenRenderScheduled: state.galleryHiddenRenderScheduled,
      frameRenderScheduled: state.galleryFrameRenderScheduled,
      captureEndRenderScheduled: Boolean(state.galleryCaptureEndRenderTimer),
      transitionEndRenderScheduled: Boolean(state.galleryTransitionEndRenderTimer),
      surfaceVisible: isGallerySurfaceVisible(),
      batchSize: GALLERY_RENDER_BATCH_SIZE,
      displayLimit: state.galleryDisplayLimit,
      displayLimitCount: Number.isFinite(getGalleryDisplayLimitCount()) ? getGalleryDisplayLimitCount() : "infinite",
      metadataWindowStart: state.galleryWindowStartOffset,
      metadataWindowMax: null,
      virtualStart: state.galleryVirtualAbsoluteStart,
      virtualEnd: state.galleryVirtualAbsoluteEnd,
      nativeOffset: state.nativeGalleryOffset,
      nativeTotal: state.nativeGalleryTotal,
      nativeHasMore: state.nativeGalleryHasMore,
      nativeLoading: state.nativeGalleryLoading,
      legacyLoaded: state.legacyGalleryLoaded,
    },
    effects: {
      manual: state.effects,
      overlaySelections: state.overlaySelections,
    },
    recentEvents: state.debug.events.slice(-80),
  }, null, 2);
}

async function refreshDebugReport() {
  await refreshNativeHardwareShutterDebug().catch((error) => {
    console.warn("Unable to refresh hardware shutter diagnostics.", error);
  });
  if (debugReport) {
    debugReport.value = buildDebugReport();
  }
}

async function copyDebugReport() {
  await refreshDebugReport();
  if (!debugReport) {
    return;
  }
  try {
    await navigator.clipboard.writeText(debugReport.value);
    setStatus("Debug report copied.");
  } catch {
    debugReport.focus();
    debugReport.select();
    document.execCommand("copy");
    setStatus("Debug report selected/copied.");
  }
}

function buildCameraSettingsReport() {
  const selected = state.filterMap.get(lookSelect.value);
  return JSON.stringify({
    camera: {
      name: selected?.name ?? lookSelect.value,
      filename: lookSelect.value,
      id: selected?.id ?? null,
      group: selected?.group ?? null,
      isBnw: Boolean(selected?.isBnw),
      overlay: getCameraOverlayKey(),
    },
    settings: {
      intensity: Number(intensitySlider.value),
      cropMode: CAMERA_CROP_MODES[state.cameraCropModeIndex] ?? CAMERA_CROP_MODES[0],
      theme: state.theme,
      accentColor: state.accentColor,
      flashEnabled: state.cameraFlashEnabled,
      facingMode: state.cameraFacingMode,
      minimalMode: state.minimalMode,
      shutterLongPressAction: state.shutterLongPressAction,
      gifDuration: state.gifDuration,
      gifBoomerang: state.gifBoomerang,
      focusDistance: state.focusDistance,
      focalLabelEnabled: state.focalLabelEnabled,
      zoomHapticsEnabled: state.zoomHapticsEnabled,
      singleUseLabEnabled: state.singleUseLabEnabled,
      manualEffects: cloneEffectsState(state.effects),
    },
  }, null, 2);
}

async function copyCameraSettingsReport() {
  const report = buildCameraSettingsReport();
  try {
    await navigator.clipboard.writeText(report);
    setStatus("Camera settings copied.");
  } catch {
    const textarea = document.createElement("textarea");
    textarea.value = report;
    textarea.setAttribute("readonly", "");
    textarea.style.position = "fixed";
    textarea.style.left = "-9999px";
    document.body.append(textarea);
    textarea.focus();
    textarea.select();
    document.execCommand("copy");
    textarea.remove();
    setStatus("Camera settings copied.");
  }
}

function disableControls(message) {
  revealAppUi();
  fileInput.disabled = true;
  lookSelect.disabled = true;
  cameraLookSelect.disabled = true;
  intensitySlider.disabled = true;
  startCameraButton.disabled = true;
  capturePhotoButton.disabled = true;
  cameraCaptureButton.disabled = true;
  cameraPreviewGalleryButton.disabled = true;
  cameraFlashToggleButton.disabled = true;
  cameraFacingToggleButton.disabled = true;
  cameraCropToggleButton.disabled = true;
  stopCameraButton.disabled = true;
  cameraSettingsButton.disabled = true;
  galleryCameraButton.disabled = true;
  gallerySettingsButton.disabled = true;
  gallerySaveButton.disabled = true;
  galleryCloseButton.disabled = true;
  galleryTwoColumnToggle.disabled = true;
  if (galleryDisplayLimitSelect) {
    galleryDisplayLimitSelect.disabled = true;
  }
  if (singleUseLabToggle) {
    singleUseLabToggle.disabled = true;
  }
  if (galleryImportButton) {
    galleryImportButton.disabled = true;
  }
  halfSizeSaveToggle.disabled = true;
  if(minimalModeToggle)minimalModeToggle.disabled = true;
  levelGuideToggle.disabled = true;
  if (shutterLongPressActionSelect) {
    shutterLongPressActionSelect.disabled = true;
  }
  if (gifDurationSelect) {
    gifDurationSelect.disabled = true;
  }
  if (gifBoomerangToggle) {
    gifBoomerangToggle.disabled = true;
  }
  if (focusDistanceSelect) {
    focusDistanceSelect.disabled = true;
  }
  focalLabelToggle.disabled = true;
  refreshDebugButton.disabled = true;
  copyDebugButton.disabled = true;
  copySettingsButton.disabled = true;
  settingsGalleryButton.disabled = true;
  resetButton.disabled = true;
  toggleEditsButton.disabled = true;
  downloadButton.disabled = true;
  for (const refs of state.effectInputs.values()) {
    refs.input.disabled = true;
  }

  setStatus(message);
}

async function fetchJson(path) {
  const response = await fetch(path);
  if (!response.ok) {
    throw new Error(`Failed to load ${path}: ${response.status}`);
  }
  return response.json();
}

async function loadOverlayImage(path) {
  if (state.overlayImageCache.has(path)) {
    return state.overlayImageCache.get(path);
  }
  if (state.overlayImagePromises.has(path)) {
    return state.overlayImagePromises.get(path);
  }

  const image = new Image();
  image.decoding = "async";
  const loadPromise = (async () => {
    image.src = path;
    await image.decode();
    state.overlayImageCache.set(path, image);
    return image;
  })();
  state.overlayImagePromises.set(path, loadPromise);
  try {
    return await loadPromise;
  } finally {
    state.overlayImagePromises.delete(path);
  }
}

function createRandomOverlaySelections() {
  return {
    grain: Math.floor(Math.random() * 997),
    dust: Math.floor(Math.random() * 997),
    lightLeak: Math.floor(Math.random() * 997),
    vignette: Math.floor(Math.random() * 997),
    stackTransform: Math.floor(Math.random() * 9973),
    rainbowFallback: nextRainbowFallbackColor(),
  };
}

function nextRainbowFallbackColor() {
  const key = "kono-rainbow-color-pool";
  let pool;
  try { pool = JSON.parse(localStorage.getItem(key) ?? "null"); } catch {}
  if (!Array.isArray(pool) || !pool.length || new Set(pool).size !== pool.length || pool.some((value) => !Number.isInteger(value) || value < 0 || value > 6)) {
    const weekday = new Date().getDay();
    const remaining = [0, 1, 2, 3, 4, 5, 6].filter((value) => value !== weekday);
    for (let index = remaining.length - 1; index > 0; index--) {
      const next = Math.floor(Math.random() * (index + 1));
      [remaining[index], remaining[next]] = [remaining[next], remaining[index]];
    }
    pool = [weekday, ...remaining];
  }
  const selected = pool.shift();
  if (!pool.length) {
    pool = [0, 1, 2, 3, 4, 5, 6];
    for (let index = pool.length - 1; index > 0; index--) {
      const next = Math.floor(Math.random() * (index + 1));
      [pool[index], pool[next]] = [pool[next], pool[index]];
    }
    if (pool[0] === selected) [pool[0], pool[1]] = [pool[1], pool[0]];
  }
  try { localStorage.setItem(key, JSON.stringify(pool)); } catch {}
  return selected;
}

function rerollOverlaySelections() {
  state.overlaySelections = createRandomOverlaySelections();
}

function clamp01(value) {
  return Math.min(1, Math.max(0, value));
}

function mix(a, b, t) {
  return a + (b - a) * t;
}

function smoothstep(edge0, edge1, value) {
  const t = clamp01((value - edge0) / (edge1 - edge0));
  return t * t * (3 - 2 * t);
}

function luminance([r, g, b]) {
  return r * 0.2126 + g * 0.7152 + b * 0.0722;
}

function hueDistance(a, b) {
  const diff = Math.abs(a - b);
  return Math.min(diff, 360 - diff);
}

function rgbToHsl([r, g, b]) {
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const lightness = (max + min) / 2;
  const delta = max - min;
  let hue = 0;
  let saturation = 0;

  if (delta > 0.00001) {
    saturation = delta / (1 - Math.abs(2 * lightness - 1));
    if (max === r) {
      hue = 60 * (((g - b) / delta) % 6);
    } else if (max === g) {
      hue = 60 * ((b - r) / delta + 2);
    } else {
      hue = 60 * ((r - g) / delta + 4);
    }
  }

  return [(hue + 360) % 360, saturation, lightness];
}

function hslToRgb([hue, saturation, lightness]) {
  const chroma = (1 - Math.abs(2 * lightness - 1)) * saturation;
  const segment = hue / 60;
  const x = chroma * (1 - Math.abs((segment % 2) - 1));
  const match = lightness - chroma / 2;
  let rgb = [0, 0, 0];

  if (segment >= 0 && segment < 1) rgb = [chroma, x, 0];
  else if (segment < 2) rgb = [x, chroma, 0];
  else if (segment < 3) rgb = [0, chroma, x];
  else if (segment < 4) rgb = [0, x, chroma];
  else if (segment < 5) rgb = [x, 0, chroma];
  else rgb = [chroma, 0, x];

  return rgb.map((value) => clamp01(value + match));
}

function applyContrastRecipe(color, amount) {
  return color.map((channel) => clamp01((channel - 0.5) * amount + 0.5));
}

function applyLiftGammaGain(color, { lift = 0, gamma = 1, gain = 1 }) {
  return color.map((channel) => clamp01(Math.pow(clamp01(channel + lift), gamma) * gain));
}

function applySplitTone(color, options) {
  const luma = luminance(color);
  const shadowMask = (1 - smoothstep(0.08, 0.55, luma)) * (options.shadowStrength ?? 0);
  const highlightMask = smoothstep(0.55, 0.95, luma) * (options.highlightStrength ?? 0);
  let output = [...color];

  if (options.shadowColor) {
    output = output.map((channel, index) => clamp01(mix(channel, options.shadowColor[index], shadowMask)));
  }
  if (options.highlightColor) {
    output = output.map((channel, index) => clamp01(mix(channel, options.highlightColor[index], highlightMask)));
  }

  return output;
}

function applyHueBands(color, recipe) {
  let [hue, saturation, lightness] = rgbToHsl(color);
  const bands = [
    { target: 30, width: 30, hueShift: recipe.orangeHueShift ?? 0, satScale: recipe.orangeSatScale ?? 1 },
    { target: 55, width: 30, hueShift: recipe.yellowHueShift ?? 0, satScale: recipe.yellowSatScale ?? 1 },
    { target: 120, width: 40, hueShift: recipe.greenHueShift ?? 0, satScale: recipe.greenSatScale ?? 1 },
    { target: 215, width: 45, hueShift: recipe.blueHueShift ?? 0, satScale: recipe.blueSatScale ?? 1 },
    { target: 0, width: 30, hueShift: recipe.redHueShift ?? 0, satScale: recipe.redSatScale ?? 1 },
  ];

  for (const band of bands) {
    const mask = clamp01(1 - hueDistance(hue, band.target) / band.width);
    hue += band.hueShift * mask;
    saturation *= mix(1, band.satScale, mask);
  }

  lightness = clamp01(lightness + (recipe.lightnessOffset ?? 0));
  saturation = clamp01(saturation * (recipe.saturation ?? 1));
  return hslToRgb([(hue + 360) % 360, clamp01(saturation), lightness]);
}

function applyRecipe(color, recipeName) {
  const recipes = {
    kodakFunsaverV1: FUNSAVER_RECIPE,
    kodakFunsaverFlashV1: FUNSAVER_FLASH_RECIPE,
    ...KONO_ORIGINAL_RECIPES,
    lithprint: { bw: true, contrast: 1, gamma: 1, gain: 1 },
    funsaver800: { warmBias: [1.08, 1.03, 0.9], saturation: 1.12, contrast: 1.1, orangeSatScale: 1.2, yellowSatScale: 1.12, blueSatScale: 0.86, blueHueShift: -5, shadowColor: [0.11, 0.1, 0.15], shadowStrength: 0.06, highlightColor: [1.0, 0.94, 0.82], highlightStrength: 0.08, lift: 0.01, gamma: 0.96, gain: 1.03 },
    gold200: { warmBias: [1.07, 1.03, 0.93], saturation: 1.06, contrast: 1.04, orangeSatScale: 1.16, yellowSatScale: 1.14, greenHueShift: -4, greenSatScale: 0.96, blueSatScale: 0.9, highlightColor: [1.0, 0.95, 0.83], highlightStrength: 0.06, lift: 0.008, gamma: 0.98, gain: 1.02 },
    ultramax400: { warmBias: [1.06, 1.01, 0.94], saturation: 1.13, contrast: 1.12, redSatScale: 1.08, orangeSatScale: 1.12, yellowSatScale: 1.06, blueHueShift: 8, blueSatScale: 1.08, shadowColor: [0.12, 0.1, 0.16], shadowStrength: 0.08, lift: 0.0, gamma: 0.95, gain: 1.04 },
    colorplus200: { warmBias: [1.05, 1.02, 0.94], saturation: 0.94, contrast: 1.02, orangeSatScale: 1.05, yellowSatScale: 1.08, blueSatScale: 0.82, blueHueShift: -6, highlightColor: [0.98, 0.94, 0.86], highlightStrength: 0.04, lift: 0.016, gamma: 1.0, gain: 1.0 },
    proimage100: { warmBias: [1.05, 1.03, 0.95], saturation: 1.02, contrast: 1.04, yellowSatScale: 1.1, orangeSatScale: 1.08, blueSatScale: 0.92, highlightColor: [0.99, 0.95, 0.87], highlightStrength: 0.05, lift: 0.008, gamma: 0.98, gain: 1.01 },
    portra160: { warmBias: [1.02, 1.01, 0.98], saturation: 0.88, contrast: 0.96, orangeHueShift: -2, orangeSatScale: 0.92, yellowSatScale: 0.9, greenSatScale: 0.94, blueSatScale: 0.9, highlightColor: [1.0, 0.96, 0.92], highlightStrength: 0.08, lift: 0.02, gamma: 1.02, gain: 1.0 },
    portra400: { warmBias: [1.03, 1.01, 0.98], saturation: 0.84, contrast: 0.95, orangeHueShift: -3, orangeSatScale: 0.9, yellowSatScale: 0.88, greenSatScale: 0.92, blueSatScale: 0.88, shadowColor: [0.2, 0.19, 0.21], shadowStrength: 0.03, highlightColor: [1.0, 0.95, 0.92], highlightStrength: 0.1, lift: 0.03, gamma: 1.03, gain: 1.0 },
    portra800: { warmBias: [1.05, 1.02, 0.96], saturation: 0.92, contrast: 1.0, orangeSatScale: 0.98, yellowSatScale: 0.94, blueSatScale: 0.9, shadowColor: [0.18, 0.16, 0.2], shadowStrength: 0.05, highlightColor: [1.0, 0.94, 0.9], highlightStrength: 0.08, lift: 0.026, gamma: 1.01, gain: 1.01 },
    // Creative daylight scan interpretation of Kodak E-4046, not measured sensitometry.
    ektar100: { warmBias: [1, 1, 1], saturation: 1.16, contrast: 1.08, redSatScale: 1.05, orangeSatScale: 0.94, yellowSatScale: 1.04, greenSatScale: 1.06, blueSatScale: 1.08, lift: 0, gamma: 1, gain: 1 },
    trix400: { bw: true, contrast: 1.22, lift: 0.0, gamma: 0.94, gain: 1.04, highlightColor: [0.98, 0.98, 0.98], highlightStrength: 0.04 },
  };

  const recipe = recipes[recipeName];
  if (!recipe) return color;

  let output = [...color];
  if (recipe.bw) {
    const luma = luminance(output);
    output = [luma, luma, luma];
  } else {
    output = output.map((channel, index) => clamp01(channel * recipe.warmBias[index]));
    output = applyHueBands(output, recipe);
  }

  output = applyLiftGammaGain(output, recipe);
  output = applyContrastRecipe(output, recipe.contrast ?? 1);
  output = applySplitTone(output, recipe);
  return output.map((channel) => Math.round(clamp01(channel) * 255));
}

function generateCustomLut(recipeName) {
  const rgb = new Uint8Array(LUT_PIXEL_BYTES);

  for (let blueIndex = 0; blueIndex < LUT_HEIGHT; blueIndex += 1) {
    for (let greenIndex = 0; greenIndex < LUT_HEIGHT; greenIndex += 1) {
      for (let redIndex = 0; redIndex < LUT_HEIGHT; redIndex += 1) {
        const lutX = blueIndex * LUT_HEIGHT + redIndex;
        const lutY = greenIndex;
        const baseIndex = (lutY * LUT_WIDTH + lutX) * 3;
        const color = [redIndex / (LUT_HEIGHT - 1), greenIndex / (LUT_HEIGHT - 1), blueIndex / (LUT_HEIGHT - 1)];
        const transformed = applyRecipe(color, recipeName);
        rgb[baseIndex] = transformed[0];
        rgb[baseIndex + 1] = transformed[1];
        rgb[baseIndex + 2] = transformed[2];
      }
    }
  }

  return rgb;
}

fileInput.addEventListener("change", (event) => loadFile(event.target.files[0]));
startCameraButton.addEventListener("click", startCamera);
function clearShutterLongPressTimer() {
  if (state.shutterLongPressTimer) {
    window.clearTimeout(state.shutterLongPressTimer);
    state.shutterLongPressTimer = 0;
  }
  state.shutterLongPressPointerId = null;
}

function clearHardwareShutterLongPressTimer() {
  if (state.hardwareShutterLongPressTimer) {
    window.clearTimeout(state.hardwareShutterLongPressTimer);
    state.hardwareShutterLongPressTimer = 0;
  }
}

function beginHardwareShutterLongPress(source = "programmableKey") {
  armBufferShutter();
  if (state.hardwareShutterPressActive || state.cameraBurstInProgress) {
    return false;
  }
  clearHardwareShutterLongPressTimer();
  state.hardwareShutterPressActive = true;
  state.hardwareShutterLongPressTriggered = false;
  state.hardwareShutterPressSource = source;
  state.hardwareShutterLongPressTimer = window.setTimeout(() => {
    state.hardwareShutterLongPressTimer = 0;
    if (!state.hardwareShutterPressActive) return;
    state.hardwareShutterLongPressTriggered = true;
    debugEvent("hardware-shutter:long-press", { source, action: state.shutterLongPressAction });
    handleShutterLongPressAction();
  }, SHUTTER_LONG_PRESS_MS);
  return true;
}

function endHardwareShutterLongPress(source = state.hardwareShutterPressSource || "programmableKey") {
  if (!state.hardwareShutterPressActive) {
    return false;
  }
  const wasLongPress = state.hardwareShutterLongPressTriggered;
  const hadPendingTap = Boolean(state.hardwareShutterLongPressTimer);
  clearHardwareShutterLongPressTimer();
  state.hardwareShutterPressActive = false;
  state.hardwareShutterLongPressTriggered = false;
  state.hardwareShutterPressSource = "";
  if (wasLongPress) {
    if (!state.videoMode && (state.shutterLongPressAction === "video" || state.videoCaptureInProgress)) {
      stopNativeVideoRecording("hardware-release").catch((error) => console.error(error));
    }
    return true;
  }
  return hadPendingTap && requestCameraCapture({ source: `hardware:${source}` });
}

function cancelHardwareShutterLongPress(source = state.hardwareShutterPressSource || "programmableKey") {
  if (!state.hardwareShutterPressActive) {
    return false;
  }
  const wasLongPress = state.hardwareShutterLongPressTriggered;
  clearHardwareShutterLongPressTimer();
  state.hardwareShutterPressActive = false;
  state.hardwareShutterLongPressTriggered = false;
  state.hardwareShutterPressSource = "";
  if (!state.videoMode && !state.quickVideo && wasLongPress && (state.shutterLongPressAction === "video" || state.videoCaptureInProgress)) {
    stopNativeVideoRecording("hardware-cancel").catch((error) => console.error(error));
  }
  debugEvent("hardware-shutter:gesture-cancelled", { source });
  return true;
}

function releaseShutterPointerCapture(event) {
  const target = event?.currentTarget;
  if (!target || event?.pointerId == null || !target.releasePointerCapture) {
    return;
  }
  try {
    if (!target.hasPointerCapture || target.hasPointerCapture(event.pointerId)) {
      target.releasePointerCapture(event.pointerId);
    }
  } catch {
    // Some WebViews throw if capture has already been released.
  }
}

function beginShutterLongPress(event) {
  if (event.button != null && event.button !== 0) {
    return;
  }
  event.preventDefault?.();
  clearShutterLongPressTimer();
  state.shutterLongPressTriggered = false;
  state.shutterPointerHandled = false;
  state.shutterLongPressPointerId = event.pointerId;
  event.currentTarget?.setPointerCapture?.(event.pointerId);
  state.shutterLongPressTimer = window.setTimeout(() => {
    state.shutterLongPressTimer = 0;
    state.shutterLongPressTriggered = true;
    handleShutterLongPressAction();
  }, SHUTTER_LONG_PRESS_MS);
}

function endShutterLongPress(event) {
  if (state.shutterLongPressPointerId != null && event.pointerId !== state.shutterLongPressPointerId) {
    return;
  }
  releaseShutterPointerCapture(event);
  const wasLongPress = state.shutterLongPressTriggered;
  const hadPendingTap = Boolean(state.shutterLongPressTimer);
  clearShutterLongPressTimer();
  event?.preventDefault?.();
  state.shutterPointerHandled = true;
  if (wasLongPress) {
    if (!state.videoMode && !state.quickVideo && (state.shutterLongPressAction === "video" || state.videoCaptureInProgress)) {
      stopNativeVideoRecording("release").catch((error) => console.error(error));
    }
    return;
  }
  if (hadPendingTap) {
    requestCameraCapture({ source: "button" });
  }
}

function cancelShutterLongPress(event) {
  if (state.shutterLongPressPointerId != null && event.pointerId !== state.shutterLongPressPointerId) {
    return;
  }
  releaseShutterPointerCapture(event);
  clearShutterLongPressTimer();
  if (!state.videoMode && !state.quickVideo && state.shutterLongPressTriggered && (state.shutterLongPressAction === "video" || state.videoCaptureInProgress)) {
    stopNativeVideoRecording("cancel").catch((error) => console.error(error));
  }
  state.shutterPointerHandled = true;
}

function handleCameraCaptureClick(event) {
  if (state.shutterPointerHandled || state.shutterLongPressTriggered) {
    event?.preventDefault?.();
    state.shutterPointerHandled = false;
    state.shutterLongPressTriggered = false;
    return;
  }
  requestCameraCapture({ source: "button" });
}

capturePhotoButton.addEventListener("click", handleCameraCaptureClick);
let shellTap = null;
cameraCaptureButton.addEventListener('pointerdown', (event) => {
  if (!document.body.classList.contains('minimal-camera-shell')) return;
  shellTap = {x:event.clientX,y:event.clientY,at:performance.now(),valid:true};
});
cameraCaptureButton.addEventListener('pointermove', (event) => {
  if (shellTap && Math.hypot(event.clientX-shellTap.x,event.clientY-shellTap.y)>8) shellTap.valid=false;
});
cameraCaptureButton.addEventListener('pointercancel', () => { shellTap=null; });
cameraCaptureButton.addEventListener("click", (event) => {
  if (document.body.classList.contains('minimal-camera-shell')) {
    shellTap=null;
    event.preventDefault();
    return;
  }
  handleCameraCaptureClick(event);
});
for (const button of [capturePhotoButton, cameraCaptureButton]) {
  button?.addEventListener("pointerdown", (event) => {
    armBufferShutter();
    if (button === cameraCaptureButton && document.body.classList.contains('minimal-camera-shell')) return;
    beginShutterLongPress(event);
  });
  button?.addEventListener("pointerup", (event) => {
    if (button === cameraCaptureButton && document.body.classList.contains('minimal-camera-shell')) return;
    endShutterLongPress(event);
  });
  button?.addEventListener("pointercancel", cancelShutterLongPress);
  button?.addEventListener("pointerleave", cancelShutterLongPress);
  button?.addEventListener("contextmenu", (event) => event.preventDefault());
}
let viewfinderHold = null;
let viewfinderClickSuppressed = false;
function cancelViewfinderHold() {
  if (viewfinderHold) clearTimeout(viewfinderHold.timer);
  viewfinderHold = null;
}
cameraPreviewGalleryButton.addEventListener("pointerdown", (event) => {
  if (!event.isPrimary || event.button !== 0 || state.cameraBurstInProgress) return;
  armBufferShutter();
  cancelViewfinderHold();
  viewfinderClickSuppressed = false;
  // Keep hold events on the button; swipe events still bubble to the parent.
  cameraPreviewGalleryButton.setPointerCapture?.(event.pointerId);
  viewfinderHold = { id: event.pointerId, x: event.clientX, y: event.clientY };
  viewfinderHold.timer = setTimeout(() => {
    if (!state.cameraActive || state.cameraGalleryDeferred || document.hidden) return;
    viewfinderClickSuppressed = true;
    if (!state.cameraBurstInProgress) {
      if(state.quickVideo){/* hold does nothing while quick video records */}
      else if(state.videoMode)handleVideoGesture(true).catch(console.error);
      else if (cycleViewfinderMode() === false) { cancelViewfinderHold(); return; }
      triggerHaptic("medium", 35);
    }
    cancelViewfinderHold();
  }, 450);
});
cameraPreviewGalleryButton.addEventListener("pointermove", (event) => {
  if (!viewfinderHold || event.pointerId !== viewfinderHold.id) return;
  if (Math.hypot(event.clientX - viewfinderHold.x, event.clientY - viewfinderHold.y) > 12) {
    viewfinderClickSuppressed = true;
    cancelViewfinderHold();
  }
});
cameraPreviewGalleryButton.addEventListener("pointerup", (event) => {
  const hold = viewfinderHold;
  const tap = hold && event.pointerId === hold.id && !viewfinderClickSuppressed
    && Math.hypot(event.clientX - hold.x, event.clientY - hold.y) <= 12;
  cancelViewfinderHold();
  if (tap && state.viewfinderExpanded && state.cameraActive
    && !state.cameraGalleryDeferred && !document.hidden) {
    requestCameraCapture({ source: "viewfinder" });
  }
});
for (const type of ["pointercancel", "pointerleave"]) {
  cameraPreviewGalleryButton.addEventListener(type, (event) => {
    if (type === "pointerleave" && !viewfinderHold) return;
    viewfinderClickSuppressed = true;
    cancelViewfinderHold();
  });
}
cameraPreviewGalleryButton.addEventListener("contextmenu", (event) => event.preventDefault());
cameraPreviewGalleryButton.addEventListener("click", (event) => {
  // Pointer taps are handled on release; retain keyboard/accessibility activation.
  if (event.detail !== 0) return;
  if (state.viewfinderExpanded) requestCameraCapture({ source: "viewfinder" });
});
for (const button of [cameraFlashToggleButton, expandedFlashButton]) button.addEventListener("click", () => {
  toggleCameraFlash().catch((error) => {
    console.error(error);
    setStatus("Unable to toggle hardware flash.");
  });
});
for (const button of [cameraFacingToggleButton, expandedFacingButton]) button.addEventListener("click", () => {
  toggleCameraFacing().catch((error) => {
    console.error(error);
    setStatus("Unable to switch camera.");
  });
});
expandedFocusButton.addEventListener("click", () => {
  changeQuickCameraSetting("focus");
  quickCameraSettings?.refresh();
});
{
  const holdButton = document.querySelector("#holdDevelopmentButton");
  let engineHold = 0, engineHoldFired = false;
  holdButton?.addEventListener("pointerdown", () => {
    engineHoldFired = false;
    clearTimeout(engineHold);
    engineHold = setTimeout(() => {
      engineHoldFired = true;
      triggerHaptic("medium", 25);
      setSpeedEngine(state.speedEngine === "buffer" ? "classic" : "buffer").catch(console.error);
    }, 550);
  });
  for (const type of ["pointerup", "pointercancel", "pointerleave"]) holdButton?.addEventListener(type, () => clearTimeout(engineHold));
  holdButton?.addEventListener("contextmenu", (event) => event.preventDefault());
  holdButton?.addEventListener("click", (event) => {
    if (engineHoldFired) { engineHoldFired = false; event.preventDefault(); return; }
    triggerHaptic("light", 10);
    setHoldDevelopment(!state.holdDevelopment).catch(console.error);
  });
}
viewfinderSilentButton.addEventListener("click", () => {
  state.silent = !state.silent;
  writeStoredSilent(state.silent);
  syncSilentMode();
});
// Double exposure: once the first frame is on hold, the second must match its shape.
function doubleExposureAspectLocked() {
  return Boolean(doubleExposure?.enabled() && (doubleExposure.pending() || doubleExposure.inFlight?.()));
}
function syncDoubleExposureUi() {
  document.body.classList.toggle("double-exposure-on", Boolean(doubleExposure?.enabled()));
  document.body.classList.toggle("double-exposure-second", doubleExposureAspectLocked());
  viewfinderAspectButton.disabled = Boolean(state.quickVideo) || doubleExposureAspectLocked() || (!getStillAspectChoice(lookSelect.value) || Boolean(frameAspectLock()));
  syncBurstButton();
  updateMobileCameraState();
}
function cycleStillAspect() {
  // Locked while any video runs (quick video keeps the aspect it started with).
  if (state.videoMode || state.quickVideo || state.videoCaptureInProgress) return false;
  if (doubleExposureAspectLocked()) {
    setStatus("Aspect locked until the second exposure.");
    getNativeBridge()?.hapticImpact?.({style:"light"}).catch(()=>{});
    return false;
  }
  if (state.cameraCaptureInProgress || state.cameraBurstInProgress || !getStillAspectChoice(lookSelect.value)) return false;
  if (frameAspectLock()) {
    setStatus("Aspect locked to the frame. Pick No frame to change it.");
    return false;
  }
  state.stillAspectIndex = (state.stillAspectIndex + 1) % STILL_ASPECTS.length;
  writeStoredStillAspect(state.stillAspectIndex);
  scheduleNativePreviewRectUpdate();
  return true;
}
viewfinderAspectButton.addEventListener("click", cycleStillAspect);
expandedZoomLabel.addEventListener("click", () => toggleCameraCropMode({source: "viewfinder-zoom"}));
viewfinderVideoButton?.addEventListener("click", () => {
  (state.quickVideo ? stopQuickVideo() : startQuickVideo()).catch(console.error);
});
viewfinderQualityButton?.addEventListener("click", () => {
  if (viewfinderQualityButton.disabled) return;
  state.photoFormat = PHOTO_FORMATS[(PHOTO_FORMATS.indexOf(state.photoFormat) + 1) % PHOTO_FORMATS.length];
  try { localStorage.setItem(PHOTO_FORMAT_KEY, state.photoFormat); } catch {}
  syncQualityButton();
  const bridge = getNativeBridge?.();
  Promise.resolve(bridge?.setRawCapture?.({ enabled: state.photoFormat !== "jpeg" })).catch(console.error);
});
viewfinderBurstButton.addEventListener("click", () => {
  if (viewfinderBurstButton.disabled) return;
  state.cameraBurstSize = BURST_COUNTS[(BURST_COUNTS.indexOf(state.cameraBurstSize) + 1) % BURST_COUNTS.length];
  syncBurstButton();
});
cameraCropToggleButton.addEventListener("click", toggleCameraCropMode);
stopCameraButton.addEventListener("click", stopCamera);
cameraSettingsButton.addEventListener("click", () => {
  state.mobileSettingsReturnPage = "camera";
  stopCamera({ settings: true });
  setupNativeCloudSyncSettings().catch((error) => console.error(error));
});
galleryCameraButton.addEventListener("click", () => openCameraFromGallery({ reason: "gallery-camera-button" }));
setGalleryBirdseye(readGalleryBirdseye());
Promise.resolve(getNativeBridge()?.getHoldDevelopment?.()).then((result) => {
  if (!result) return;
  state.holdDevelopment = Boolean(result.enabled);
  state.heldShotsWaiting = Number(result.waiting) || 0;
  state.speedEngine = result.engine === "buffer" ? "buffer" : "classic";
  updateHoldDevelopmentUi();
}).catch(() => {});
getNativeBridge()?.addListener?.("nativeSpeedEngineFallback", (event) => {
  state.speedEngineFallback = true;
  updateHoldDevelopmentUi();
  setStatus("Buffer engine unavailable, using Classic.");
  debugEvent("speed-engine:fallback", event ?? {});
  getNativeBridge()?.debugLog?.({tag: "KonoBuffer", message: `JS fallback shown: ${event?.reason ?? ""}`})?.catch?.(() => {});
})?.catch?.(() => {});
let galleryBirdseyeSwitchPending = false;
galleryBirdseyeButton?.addEventListener("click", () => {
  if (galleryBirdseyeSwitchPending) return;
  galleryBirdseyeSwitchPending = true;
  // Answer the tap first (button state + tick); the relayout of every card runs on the next frame.
  const next = !state.galleryBirdseye;
  galleryBirdseyeButton.setAttribute("aria-pressed", String(next));
  triggerHaptic("light", 10);
  // The photo at the top of the screen, found by hit-testing instead of measuring every card.
  const bounds = mobileGallery.getBoundingClientRect();
  const probe = document.elementFromPoint(bounds.left + bounds.width / 2, Math.max(bounds.top, 0) + 90);
  const top = probe?.closest?.(".mobile-gallery__item");
  requestAnimationFrame(() => setTimeout(() => {
    galleryBirdseyeSwitchPending = false;
    setGalleryBirdseye(next);
    top?.scrollIntoView({ block: "start" });
  }, 0));
});
galleryPreviewStylesButton.addEventListener('click',async()=>{
  const item=state.selectedGalleryItem;
  if(!item || item.processing || isGalleryVideoItem(item) || isGalleryGifItem(item))return;
  galleryPreviewStylesButton.disabled=true;
  try {await stylePreviewBrowser.open(item);}
  catch(error){console.error('Style previews unavailable',error);galleryPreviewStylesButton.title='Unable to open style previews for this image.';}
  finally {galleryPreviewStylesButton.disabled=false;}
});
gallerySettingsButton.addEventListener("click", () => {
  setNativeCloudSyncMode("camera");
  state.mobileSettingsReturnPage = "gallery";
  state.mobileSettingsOpen = true;
  updateMobileCameraState();
  setupNativeCloudSyncSettings().catch((error) => console.error(error));
  refreshNativeHardwareShutterDebug().catch(() => {});
});
settingsGalleryButton.addEventListener("click", openGalleryFromSettings);
galleryTwoColumnToggle.addEventListener("change", () => {
  state.galleryTwoColumn = galleryTwoColumnToggle.checked;
  writeStoredGalleryTwoColumn(state.galleryTwoColumn);
  syncGalleryLayoutSetting();
  renderGalleryWhenTransitionSafe("gallery-layout-change");
});
galleryDisplayLimitSelect?.addEventListener("change", () => {
  state.galleryDisplayLimit = GALLERY_DISPLAY_LIMIT_VALUES.has(galleryDisplayLimitSelect.value)
    ? galleryDisplayLimitSelect.value
    : "default";
  writeStoredGalleryDisplayLimit(state.galleryDisplayLimit);
  syncGalleryDisplayLimitSetting();
  state.galleryRenderedCount = 0;
  renderGalleryWhenTransitionSafe("gallery-display-limit-change");
  loadGalleryToDisplayLimit()
    .then(() => renderGalleryWhenTransitionSafe("gallery-display-limit-loaded"))
    .catch((error) => {
      console.error(error);
      setStatus("Failed to update gallery image limit.");
    });
  setStatus(state.galleryDisplayLimit === "infinite"
    ? "Gallery limit set to Infinite. This is experimental."
    : "Gallery image limit updated.");
});
galleryImportButton?.addEventListener("click", () => galleryImportInput?.click());
document.querySelector('#sdCardPhotosButton')?.addEventListener('click',()=>openSdCardPhotos().catch(error=>{
  galleryImportStatus.hidden=false;galleryImportStatus.textContent=error.message;
}));
const checkSdCard=createSdCardWatcher({
  status:()=>getNativeBridge()?.sdCardStatus?.(),open:openSdCardPhotos,
  visible:()=>document.visibilityState==='visible' && getNativePlatform()==='android',
  safe:()=>state.filters.length>0 && !state.captureInProgress && !state.videoCaptureInProgress && !state.mobileSettingsOpen
    && !state.selectedGalleryItem && !stylePreviewBrowser?.isOpen() && !cameraBrowser?.isOpen() && !overlayBrowser?.isOpen() && !sdCardBrowser?.isOpen(),
});
let sdCardTimer;
function updateSdCardWatch(){clearInterval(sdCardTimer);if(document.visibilityState==='visible'){checkSdCard();sdCardTimer=setInterval(checkSdCard,4000);}}
document.addEventListener('visibilitychange',updateSdCardWatch);
updateSdCardWatch();
galleryImportInput?.addEventListener("change", () => {
  importGalleryPhotos(galleryImportInput.files).catch((error) => {
    console.error(error);
    galleryImportButton.disabled = false;
    galleryImportInput.value = "";
    galleryImportStatus.hidden = false;
    galleryImportStatus.textContent = `Import failed: ${error?.message ?? String(error)}`;
  });
});
cloudSyncSaveButton?.addEventListener("click", () => {
  saveNativeCloudSyncSettings().catch((error) => console.error(error));
});
themeSelect?.addEventListener("change", () => {
  state.theme = THEME_VALUES.has(themeSelect.value) ? themeSelect.value : "system";
  writeStoredTheme(state.theme);
  syncThemeSetting();
  setStatus(`Theme set to ${themeSelect.options[themeSelect.selectedIndex]?.textContent ?? state.theme}.`);
});
accentSwatches?.addEventListener("click", (event) => {
  const button = event.target instanceof Element ? event.target.closest(".accent-swatch") : null;
  if (!button) {
    return;
  }
  state.accentColor = normalizeAccentColor(button.dataset.accent);
  writeStoredAccentColor(state.accentColor);
  syncAccentColorSetting();
  setStatus("Accent color updated.");
});
accentColorInput?.addEventListener("input", () => {
  state.accentColor = normalizeAccentColor(accentColorInput.value);
  writeStoredAccentColor(state.accentColor);
  syncAccentColorSetting();
});
halfSizeSaveToggle?.addEventListener("change", () => {
  state.halfSizeSave = halfSizeSaveToggle.checked;
  writeStoredHalfSizeSave(state.halfSizeSave);
  syncHalfSizeSaveSetting();
  setStatus(state.halfSizeSave ? "Half-size camera saves enabled." : "Full-size camera saves enabled.");
});
highestQualityToggle?.addEventListener("change", () => {
  state.highestQuality = highestQualityToggle.checked;
  writeStoredHighestQuality(state.highestQuality);
  syncHalfSizeSaveSetting();
});
fullResolutionToggle?.addEventListener("change", () => {
  state.fullResolution = fullResolutionToggle.checked;
  writeStoredFullResolution(state.fullResolution);
  syncHalfSizeSaveSetting();
});
if(highQualityZoomToggle)highQualityZoomToggle.checked=state.highQualityZoom;
highQualityZoomToggle?.addEventListener('change',()=>{
  state.highQualityZoom=highQualityZoomToggle.checked;
  writeStoredHighQualityZoom(state.highQualityZoom);
});
if (focusSoftnessToggle) focusSoftnessToggle.checked = state.focusSoftnessEnabled;
const videoGrainToggle=document.querySelector('#videoGrainToggle');
if(videoGrainToggle)videoGrainToggle.checked=state.videoGrainEnabled;
videoGrainToggle?.addEventListener('change',()=>{
  state.videoGrainEnabled=videoGrainToggle.checked;writeStoredVideoGrain(state.videoGrainEnabled);
});
const videoStabilizationToggle=document.querySelector('#videoStabilizationToggle');
videoStabilizationToggle.checked=state.videoStabilizationEnabled;
videoStabilizationToggle.addEventListener('change',()=>{
  state.videoStabilizationEnabled=videoStabilizationToggle.checked;
  writeStoredVideoStabilization(state.videoStabilizationEnabled);
});
focusSoftnessToggle?.addEventListener("change", () => {
  state.focusSoftnessEnabled = focusSoftnessToggle.checked;
  writeStoredFocusSoftness(state.focusSoftnessEnabled);
  cameraSamples?.invalidate();
  stylePreviewBrowser?.refreshRecipes();
});
minimalModeToggle?.addEventListener("change", () => {
  state.minimalMode = minimalModeToggle.checked;
  writeStoredMinimalMode(state.minimalMode);
  syncMinimalModeSetting();
  updateMobileCameraState();
  setStatus(state.minimalMode ? "Minimal Mode overlay enabled." : "Minimal Mode overlay disabled.");
});
focalLabelToggle?.addEventListener("change", () => {
  state.focalLabelEnabled = focalLabelToggle.checked;
  writeStoredFocalLabel(state.focalLabelEnabled);
  syncFocalLabelSetting();
  setStatus(state.focalLabelEnabled ? "Focal length label enabled." : "Focal length label disabled.");
});
monochromePreviewToggle?.addEventListener("change", () => {
  state.monochromePreviewEnabled = monochromePreviewToggle.checked;
  try { window.localStorage.setItem("kono-monochrome-preview", state.monochromePreviewEnabled ? "1" : "0"); }
  catch { /* Keep the setting in memory if storage is unavailable. */ }
  syncMonochromePreviewSetting();
});
galleryRotationToggle?.addEventListener("change", () => {
  state.galleryRotationEnabled = galleryRotationToggle.checked;
  try { window.localStorage.setItem("kono-gallery-rotation", state.galleryRotationEnabled ? "1" : "0"); }
  catch { /* Keep the setting in memory if storage is unavailable. */ }
  syncGalleryOrientation();
});

if (zoomHapticsToggle) zoomHapticsToggle.checked = state.zoomHapticsEnabled;
zoomHapticsToggle?.addEventListener("change", () => {
  state.zoomHapticsEnabled = zoomHapticsToggle.checked;
  state.zoomHapticsGeneration++;
  try { window.localStorage.setItem("kono-zoom-haptics", state.zoomHapticsEnabled ? "1" : "0"); }
  catch { /* The setting still works for this session if storage is unavailable. */ }
});
if (singleUseLabToggle) singleUseLabToggle.checked = state.singleUseLabEnabled;
singleUseLabToggle?.addEventListener("change", () => {
  state.singleUseLabEnabled = singleUseLabToggle.checked;
  writeStoredSingleUseLab(state.singleUseLabEnabled);
  schedulePreviewLook();
});
refreshDebugButton?.addEventListener("click", () => {
  refreshDebugReport().catch((error) => console.error(error));
});
copyDebugButton?.addEventListener("click", () => {
  copyDebugReport().catch((error) => {
    console.error(error);
    setStatus("Failed to copy debug report.");
  });
});
copySettingsButton?.addEventListener("click", () => {
  copyCameraSettingsReport().catch((error) => {
    console.error(error);
    setStatus("Failed to copy camera settings.");
  });
});
levelGuideToggle.addEventListener("change", () => {
  state.levelGuideEnabled = levelGuideToggle.checked;
  writeStoredLevelGuide(state.levelGuideEnabled);
  syncLevelGuideSetting();
  syncNativeLevelGuide();
});
syncVisualLevelSettings();
for (const [toggle, property, key] of [
  [visualLevelToggle, 'visualLevelEnabled', 'kono-visual-level'],
  [visualLevelClickToggle, 'visualLevelClickEnabled', 'kono-visual-level-click'],
]) toggle.addEventListener('change', () => {
  state[property] = toggle.checked;
  try { localStorage.setItem(key, toggle.checked ? '1' : '0'); } catch {}
  syncVisualLevelSettings();
  syncNativeLevelGuide();
});
shutterLongPressActionSelect?.addEventListener("change", () => {
  state.shutterLongPressAction = SHUTTER_LONG_PRESS_ACTION_VALUES.has(shutterLongPressActionSelect.value)
    ? shutterLongPressActionSelect.value
    : "gif";
  writeStoredShutterLongPressAction(state.shutterLongPressAction);
  syncShutterLongPressSettings();
  setStatus(state.shutterLongPressAction === "gif"
    ? "Long press shutter set to GIF mode."
    : "Long press shutter will focus, take one photo, then restore autofocus.");
});
gifDurationSelect?.addEventListener("change", () => {
  state.gifDuration = GIF_DURATION_VALUES.has(gifDurationSelect.value) ? gifDurationSelect.value : "2";
  writeStoredGifDuration(state.gifDuration);
  syncShutterLongPressSettings();
  setStatus(`GIF timing set to ${state.gifDuration} seconds.`);
});
gifBoomerangToggle?.addEventListener("change", () => {
  state.gifBoomerang = gifBoomerangToggle.checked;
  writeStoredGifBoomerang(state.gifBoomerang);
  syncShutterLongPressSettings();
  setStatus(state.gifBoomerang ? "GIF boomerang loop enabled." : "GIF normal loop enabled.");
});
focusDistanceSelect?.addEventListener("change", () => {
  state.focusDistance = FOCUS_DISTANCE_VALUES.has(focusDistanceSelect.value) ? focusDistanceSelect.value : "closest";
  writeStoredFocusDistance(state.focusDistance);
  syncShutterLongPressSettings();
  setStatus(state.focusDistance === "far" ? "Long press will take one far-focus photo." : "Long press will take one close-focus photo.");
});
galleryDeleteButton.addEventListener("click", closeGalleryItem);
galleryViewerImage.addEventListener("click", (event) => {
  event.stopPropagation();
  // A pinch, pan or double-tap isn't a tap; and while zoomed, taps leave the view alone.
  if (galleryZoom?.consumeClick() || galleryZoom?.isZoomed()) return;
  if (galleryViewerImage.naturalWidth > 0) {
    setGalleryPhotoOnly(!galleryViewer.classList.contains("is-photo-only"));
  }
});
galleryViewerImage.addEventListener("keydown", (event) => {
  if (!["Enter", " "].includes(event.key)) return;
  event.preventDefault();
  galleryViewerImage.click();
});
galleryViewer.addEventListener("keydown", (event) => {
  if (event.key !== "Escape" || !galleryViewer.classList.contains("is-photo-only")) return;
  event.preventDefault();
  closeGalleryItem();
});
galleryViewer.querySelector(".gallery-viewer__actions")?.addEventListener("click", (event) => event.stopPropagation());
galleryPresetSelect?.addEventListener("click", (event) => event.stopPropagation());
galleryPresetSelect?.addEventListener("change", () => {
  applyGalleryPresetToSelectedItem(galleryPresetSelect.value).catch((error) => {
    console.error(error);
    setStatus("Failed to apply selected gallery preset.");
  });
});
galleryGifBoomerangToggle?.addEventListener("click", (event) => event.stopPropagation());
galleryGifBoomerangToggle?.addEventListener("change", () => {
  setSelectedGalleryGifBoomerang(galleryGifBoomerangToggle.checked).catch((error) => {
    console.error(error);
    setStatus("Failed to update GIF boomerang.");
  });
});
gallerySelectionCancelButton?.addEventListener("click", exitGallerySelectionMode);
qrShareCloseButton?.addEventListener("click", closeQrShare);
gallerySelectionQrButton?.addEventListener("click", () => {
  const keys = new Set(state.gallerySelectedItemKeys);
  const items = state.galleryItems.filter((item) => keys.has(getGalleryItemKey(item)));
  shareGalleryItemsByQr(items).then((shared) => { if (shared) exitGallerySelectionMode(); }).catch(console.error);
});
gallerySelectionDeleteButton?.addEventListener("click", () => {
  deleteSelectedGalleryItemsFromApp().catch((error) => {
    console.error(error);
    setStatus("Failed to delete selected gallery images.");
  });
});
galleryViewer.addEventListener("click", (event) => {
  if (event.target === galleryViewer) {
    closeGalleryItem();
  }
});
galleryCloseButton.addEventListener("click", () => {
  deleteSelectedGalleryItem().catch((error) => {
    console.error(error);
    setStatus("Failed to delete selected gallery image.");
  });
});
gallerySaveButton.addEventListener("click", () => {
  saveSelectedGalleryItem().catch((error) => {
    if (error?.name !== "AbortError") {
      console.error(error);
      setStatus("Failed to save selected gallery image.");
    }
  });
});

lookSelect.addEventListener("change", async () => {
  handleFilterSelection(lookSelect.value);
});

cameraLookSelect.addEventListener("change", async () => {
  handleFilterSelection(cameraLookSelect.value);
});

intensitySlider.addEventListener("input", () => {
  updateIntensityLabel();
  renderImageAfterSettingsChange();
});

window.addEventListener("keydown", async (event) => {
  if (event.key !== "ArrowUp" && event.key !== "ArrowDown") {
    return;
  }

  if (isTextInputFocused()) {
    return;
  }

  const options = Array.from(lookSelect.options);
  if (!options.length) {
    return;
  }

  const currentIndex = Math.max(0, options.findIndex((option) => option.value === lookSelect.value));
  const delta = event.key === "ArrowDown" ? 1 : -1;
  const nextIndex = Math.min(options.length - 1, Math.max(0, currentIndex + delta));
  if (nextIndex === currentIndex) {
    return;
  }

  event.preventDefault();
  handleFilterSelection(options[nextIndex].value);
});

window.addEventListener("keydown", (event) => {
  if (event.code !== "Backslash") {
    return;
  }

  if (!state.source || isTextInputFocused() || state.beforeHoldActive) {
    return;
  }

  event.preventDefault();
  state.beforeHoldActive = true;
  state.showingOriginal = true;
  toggleEditsButton.setAttribute("aria-pressed", "true");
  toggleEditsButton.textContent = "Show filter";
  renderImage();
});

window.addEventListener("keyup", (event) => {
  if (event.code !== "Backslash") {
    return;
  }

  if (!state.source || !state.beforeHoldActive) {
    return;
  }

  event.preventDefault();
  state.beforeHoldActive = false;
  state.showingOriginal = false;
  toggleEditsButton.setAttribute("aria-pressed", "false");
  toggleEditsButton.textContent = "Show original";
  renderImage();
});

resetButton.addEventListener("click", resetControls);
toggleEditsButton.addEventListener("click", toggleEditsVisibility);
downloadButton.addEventListener("click", downloadImage);
window.addEventListener("resize", () => {
  updateCanvasDisplaySize();
  resyncNativeCameraPreview("resize");
  window.requestAnimationFrame(refreshGalleryCardLayout);
});
window.addEventListener("pageshow", () => {
  resyncNativeCameraPreview("pageshow");
  restoreCameraModeFromLifecycle("pageshow");
});
document.addEventListener("visibilitychange", () => {
  cancelViewfinderHold();
  syncScreenBrightness();
  if (document.visibilityState === "visible") {
    state.zoomAnnouncementPending = true;
    announceZoomLevel();
    resyncNativeCameraPreview("visibility-visible");
    restoreCameraModeFromLifecycle("visibility-visible");
    return;
  }
  state.zoomHapticsGeneration++;
  cancelHardwareShutterLongPress("visibility-hidden");
  prepareCameraModeForLifecycle("visibility-hidden");
  setNativeCloudSyncMode("background").catch(() => {});
  if (state.videoCaptureInProgress) {
    stopNativeVideoRecording("visibility-hidden").finally(() => {
      stopCamera({ force: true, keepCameraMode: true, skipGalleryLoad: true });
    });
    return;
  }
  stopCamera({ force: true, keepCameraMode: true, skipGalleryLoad: true });
});
window.addEventListener("pagehide", () => {
  state.zoomHapticsGeneration++;
  debugEvent("session:pagehide", {
    cameraActive: state.cameraActive,
    saveProcessing: state.cameraSaveProcessing,
    queued: state.cameraSaveQueue.length,
  });
  cancelHardwareShutterLongPress("pagehide");
  prepareCameraModeForLifecycle("pagehide");
  setNativeCloudSyncMode("background").catch(() => {});
  if (state.videoCaptureInProgress) {
    stopNativeVideoRecording("pagehide").finally(() => {
      stopCamera({ force: true, keepCameraMode: true, skipGalleryLoad: true });
    });
    persistDebugHistory();
    return;
  }
  stopCamera({ force: true, keepCameraMode: true, skipGalleryLoad: true });
  persistDebugHistory();
});
window.addEventListener("konoAndroidBack", handleInAppBack);
window.addEventListener("error", (event) => {
  debugEvent("window:error", {
    message: event.message,
    source: event.filename,
    line: event.lineno,
    column: event.colno,
  });
});
window.addEventListener("unhandledrejection", (event) => {
  debugEvent("window:unhandledrejection", {
    reason: event.reason?.message ?? String(event.reason),
  });
});
installMobileZoomGuards();
workspace.addEventListener("pointerdown", handleCameraSwipeStart);
workspace.addEventListener("pointermove", handleCameraSwipeMove);
workspace.addEventListener("pointerup", handleCameraSwipeEnd);
workspace.addEventListener("pointercancel", handleCameraSwipeEnd);
if (!window.PointerEvent) {
  workspace.addEventListener("touchstart", handleCameraSwipeTouchStart, { passive: false });
  workspace.addEventListener("touchmove", handleCameraSwipeTouchMove, { passive: false });
  workspace.addEventListener("touchend", handleCameraSwipeTouchEnd);
  workspace.addEventListener("touchcancel", handleCameraSwipeTouchEnd);
}
mobileGallery.addEventListener("touchstart", handleGallerySwipeStart, { passive: true });
mobileGallery.addEventListener("touchmove", handleGallerySwipeMove, { passive: false });
mobileGallery.addEventListener("touchend", handleGallerySwipeEnd);
mobileGallery.addEventListener("touchcancel", handleGallerySwipeEnd);
mobileGallery.addEventListener("scroll", scheduleRenderMoreGalleryItems, { passive: true });
workspace.addEventListener("wheel", handleWorkspaceWheel, { passive: false });
canvas.addEventListener("pointerdown", startCanvasPan);
canvas.addEventListener("pointermove", moveCanvasPan);
canvas.addEventListener("pointerup", stopCanvasPan);
canvas.addEventListener("pointercancel", stopCanvasPan);
canvas.addEventListener("dblclick", resetCanvasView);

// Incoming preferences are applied only when no capture or save is in flight.
window.konoSettingsSyncCanApply = () => !state.cameraSaveProcessing &&
  !state.cameraCaptureInProgress &&
  state.cameraSaveQueue.length === 0 && !state.videoCaptureInProgress &&
  !state.gifCaptureInProgress && !state.cameraStopping;

window.konoSettingsSyncApply = async (keys) => {
  const changed = new Set(keys);
  if(keys.some(key=>/^kono-camera-(rating|sample|effects):/.test(key))) {
    for(const key of keys) if(key.startsWith('kono-camera-sample:')) {
      const id=key.slice('kono-camera-sample:'.length);
      if(!localStorage.getItem(`kono-camera-sample-pending:${id}`))localStorage.removeItem(`kono-camera-sample-local:${id}`);
    }
    cameraBrowser?.refresh();cameraSamples?.invalidate();stylePreviewBrowser?.refreshRecipes();
  }
  if (changed.has('kono-favorite-frames')) overlayBrowser?.refresh();
  const preferences = {
    favoriteCameraFilenames: readStoredFavoriteCameras,
    galleryTwoColumn: readStoredGalleryTwoColumn,
    galleryDisplayLimit: readStoredGalleryDisplayLimit,
    theme: readStoredTheme, accentColor: readStoredAccentColor,
    halfSizeSave: readStoredHalfSizeSave, highestQuality: readStoredHighestQuality, fullResolution: readStoredFullResolution, minimalMode: readStoredMinimalMode,
    highQualityZoom:readStoredHighQualityZoom,
    focusSoftnessEnabled: readStoredFocusSoftness,
    videoGrainEnabled:readStoredVideoGrain,
    videoStabilizationEnabled:readStoredVideoStabilization,
    levelGuideEnabled: readStoredLevelGuide, focalLabelEnabled: readStoredFocalLabel,
    visualLevelEnabled: readStoredVisualLevel, visualLevelClickEnabled: readStoredVisualLevelClick,
    monochromePreviewEnabled: readStoredMonochromePreview,
    highlightPriorityEnabled: readStoredHighlightPriority,
    exposurePriority:readStoredExposurePriority,zoom70Enabled:readStoredZoom70,
    defocusEachShot:readStoredDefocusEachShot,darkGrainEnabled:readStoredDarkGrain,
    galleryRotationEnabled: readStoredGalleryRotation,
    zoomHapticsEnabled: readStoredZoomHaptics, singleUseLabEnabled: readStoredSingleUseLab,
    shutterLongPressAction: readStoredShutterLongPressAction,
    gifDuration: readStoredGifDuration, gifBoomerang: readStoredGifBoomerang,
    focusDistance: readStoredFocusDistance, levelZone: readStoredLevelZone,
  };
  for (const [name, read] of Object.entries(preferences)) state[name] = read();
  syncThemeSetting();
  syncAccentColorSetting();
  syncHalfSizeSaveSetting();
  syncMinimalModeSetting();
  syncLevelGuideSetting();
  syncVisualLevelSettings();
  syncFocalLabelSetting();
  syncShutterLongPressSettings();
  if (zoomHapticsToggle) zoomHapticsToggle.checked = state.zoomHapticsEnabled;
  if (singleUseLabToggle) singleUseLabToggle.checked = state.singleUseLabEnabled;
  if (focusSoftnessToggle) focusSoftnessToggle.checked = state.focusSoftnessEnabled;
  if(videoGrainToggle)videoGrainToggle.checked=state.videoGrainEnabled;
  videoStabilizationToggle.checked=state.videoStabilizationEnabled;
  if(highQualityZoomToggle)highQualityZoomToggle.checked=state.highQualityZoom;
  if (changed.has('kono-focus-softness')) {
    cameraSamples?.invalidate();
    stylePreviewBrowser?.refreshRecipes();
  }
  if (['kono-monochrome-preview','kono-highlight-priority','kono-exposure-priority'].some(key=>changed.has(key))) syncMonochromePreviewSetting();
  if(changed.has('kono-zoom-70'))clampCameraZoomRange();
  quickCameraSettings?.refresh();
  if(changed.has('kono-dark-grain')) {cameraSamples?.invalidate();stylePreviewBrowser?.refreshRecipes();}
  if (['analoguecam-level-guide','kono-visual-level','kono-visual-level-click'].some(key=>changed.has(key))) syncNativeLevelGuide();
  if (changed.has('analoguecam-favorite-cameras')) {
    syncCameraListSelection();
  }
  if (changed.has('analoguecam-gallery-two-column') || changed.has('kono-gallery-rotation')) {
    syncGalleryLayoutSetting();
    syncGalleryOrientation();
    renderGalleryWhenTransitionSafe('settings-sync-layout');
  }
  if (changed.has('analoguecam-gallery-display-limit')) {
    syncGalleryDisplayLimitSetting();
    await loadGalleryToDisplayLimit();
    renderGalleryWhenTransitionSafe('settings-sync-limit');
  }
  if (changed.has('kono-photo-overlay')) {
    selectedOverlayId = localStorage.getItem('kono-photo-overlay') ?? 'stock';
    state.cameraOverlayCache.clear();
  }
  const filename = readStoredSelectedCamera();
  if (changed.has('analoguecam-selected-camera') && state.filterMap.has(filename)) {
    await selectFilter(filename, {skipStatus: true});
  } else if (changed.has('kono-camera-effect-overrides') || changed.has(`kono-camera-effects:${lookSelect.value}`)) {
    applyFilterEffectDefaults(lookSelect.value);
    updateEffectControlState();
    syncEffectInputs();
    renderImageAfterSettingsChange();
  }
  updateMobileCameraState();
  debugEvent('settings-sync:applied', {keys});
  document.dispatchEvent(new Event('settings:refresh'));
};

function refreshSettingsCameraName() {
  const heading = document.querySelector('#effectsRoot')?.closest('section')?.querySelector('h2');
  if (heading) heading.textContent = `Adjust ${state.filterMap.get(lookSelect.value)?.name ?? 'selected camera'}`;
}

organizeSettings({ refreshCamera: refreshSettingsCameraName, restoreCamera: () => {
  const overrides = readCameraEffectOverrides();
  delete overrides[lookSelect.value];
  localStorage.setItem('kono-camera-effect-overrides', JSON.stringify(overrides));
  localStorage.setItem(`kono-camera-effects:${lookSelect.value}`, '{}');
  applyFilterEffectDefaults(lookSelect.value);
  updateEffectControlState();
  syncEffectInputs();
  renderImageAfterSettingsChange();
} });
setupNearbySync({bridge:getNativeBridge,busy:()=>state.cameraCaptureInProgress || state.cameraGalleryTransitioning || state.cameraStarting || state.cameraStopping || Boolean(state.selectedGalleryItem),
  refreshGallery:()=>loadGalleryOnDemand({force:true,reason:'nearby-sync'})});
for (const toggle of [cloudSyncEnabledToggle, cloudSyncCameraToggle]) {
  toggle?.addEventListener('change', async () => {
    const bridge = getNativeBridge();
    if (getNativePlatform() !== 'android' || !bridge?.configureCloudSync) return;
    const enabled = cloudSyncEnabledToggle.checked;
    const allowCameraSync = cloudSyncCameraToggle.checked;
    cloudSyncEnabledToggle.disabled = cloudSyncCameraToggle.disabled = true;
    try {
      updateCloudSyncStatus(await bridge.configureCloudSync({ enabled, allowCameraSync }));
    } catch (error) {
      await setupNativeCloudSyncSettings();
      cloudSyncStatus.textContent = `Could not save sync preference: ${error?.message ?? error}`;
    } finally {
      cloudSyncEnabledToggle.disabled = cloudSyncCameraToggle.disabled = false;
    }
  });
}
