import {EXPOSURE_PRIORITIES, STILL_ASPECTS} from './quickCameraSettings.js';

export const CAMERA_PERMISSION_STORAGE_KEY = "analoguecam-camera-permission";

export const SELECTED_CAMERA_STORAGE_KEY = "analoguecam-selected-camera";

export const FAVORITE_CAMERAS_STORAGE_KEY = "analoguecam-favorite-cameras";

export const GALLERY_TWO_COLUMN_STORAGE_KEY = "analoguecam-gallery-two-column";

export const GALLERY_DISPLAY_LIMIT_STORAGE_KEY = "analoguecam-gallery-display-limit";

export const THEME_STORAGE_KEY = "analoguecam-theme";

export const ACCENT_COLOR_STORAGE_KEY = "analoguecam-accent-color";

export const HALF_SIZE_SAVE_STORAGE_KEY = "analoguecam-half-size-save";
export const HIGHEST_QUALITY_STORAGE_KEY = "kono-highest-quality";
export const FOCUS_SOFTNESS_STORAGE_KEY = "kono-focus-softness";

export const MINIMAL_MODE_STORAGE_KEY = "analoguecam-minimal-mode";

export const LEVEL_GUIDE_STORAGE_KEY = "analoguecam-level-guide";

export const LEVEL_ZONE_STORAGE_KEY = "analoguecam-level-zone";

export const FOCAL_LABEL_STORAGE_KEY = "analoguecam-focal-label";

export const SHUTTER_LONG_PRESS_ACTION_STORAGE_KEY = "analoguecam-shutter-long-press-action";

export const GIF_DURATION_STORAGE_KEY = "analoguecam-gif-duration";

export const GIF_BOOMERANG_STORAGE_KEY = "analoguecam-gif-boomerang";

export const FOCUS_DISTANCE_STORAGE_KEY = "analoguecam-focus-distance";

export const SINGLE_USE_LAB_STORAGE_KEY = "kono-single-use-lab-processing";

export const GALLERY_DISPLAY_LIMIT_VALUES = new Set(["default", "double", "quad", "infinite"]);

export const RANDOM_CAMERA_FILENAME = "__random-camera__";

export const THEME_VALUES = new Set(["system", "light", "dark"]);

export const SHUTTER_LONG_PRESS_ACTION_VALUES = new Set(["gif", "focus"]);

export const GIF_DURATION_VALUES = new Set(["0.5", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10"]);

export const FOCUS_DISTANCE_VALUES = new Set(["closest", "far"]);

export const DEFAULT_ACCENT_COLOR = "#c28538";

function readValue(key) {
  try { return window.localStorage.getItem(key); } catch { return null; }
}

function readBoolean(key, fallback = false) {
  const value = readValue(key);
  return value === null ? fallback : value === "1";
}

function readChoice(key, choices, fallback) {
  try {
    const value = window.localStorage.getItem(key);
    return choices.has(value) ? value : fallback;
  } catch { return fallback; }
}

function writeValue(key, value) {
  try { window.localStorage.setItem(key, value); }
  catch { /* In-memory controls remain active when storage is unavailable. */ }
}

function writeChoice(key, choices, value, fallback) {
  try { window.localStorage.setItem(key, choices.has(value) ? value : fallback); }
  catch { /* Validation and storage failures must not break the controls. */ }
}

export function readStoredCameraPermission() { return readValue(CAMERA_PERMISSION_STORAGE_KEY); }

export function writeStoredCameraPermission(value) { writeValue(CAMERA_PERMISSION_STORAGE_KEY, value); }

export function readStoredSelectedCamera() { return readValue(SELECTED_CAMERA_STORAGE_KEY); }

export function writeStoredSelectedCamera(filename) {
  if (!filename || filename === RANDOM_CAMERA_FILENAME) {
    return;
  }
  try {
    window.localStorage.setItem(SELECTED_CAMERA_STORAGE_KEY, filename);
  } catch {
    // Storage can be unavailable in private mode; the in-memory selection still works.
  }
}

export function readStoredFavoriteCameras() {
  try {
    const parsed = JSON.parse(window.localStorage.getItem(FAVORITE_CAMERAS_STORAGE_KEY) ?? "[]");
    const favorites=new Set(Array.isArray(parsed) ? parsed.filter((filename) => typeof filename === "string") : []);
    for(let i=0;i<localStorage.length;i++) {
      const key=localStorage.key(i);
      if(!key.startsWith('kono-camera-rating:'))continue;
      const id=key.slice('kono-camera-rating:'.length);
      if(Number(localStorage.getItem(key))>0)favorites.add(id);else favorites.delete(id);
    }
    return favorites;
  } catch {
    return new Set();
  }
}

export function readStoredGalleryTwoColumn() { return readBoolean(GALLERY_TWO_COLUMN_STORAGE_KEY); }

export function writeStoredGalleryTwoColumn(value) { writeValue(GALLERY_TWO_COLUMN_STORAGE_KEY, value ? "1" : "0"); }

export function readStoredGalleryDisplayLimit() { return readChoice(GALLERY_DISPLAY_LIMIT_STORAGE_KEY, GALLERY_DISPLAY_LIMIT_VALUES, "default"); }

export function writeStoredGalleryDisplayLimit(value) { writeChoice(GALLERY_DISPLAY_LIMIT_STORAGE_KEY, GALLERY_DISPLAY_LIMIT_VALUES, value, "default"); }

export function readStoredTheme() { return readChoice(THEME_STORAGE_KEY, THEME_VALUES, "dark"); }

export function writeStoredTheme(value) { writeValue(THEME_STORAGE_KEY, value); }

export function normalizeAccentColor(value) {
  const color = String(value ?? "").trim().toLowerCase();
  return /^#[0-9a-f]{6}$/i.test(color) ? color : DEFAULT_ACCENT_COLOR;
}

export function readStoredAccentColor() {
  try {
    return normalizeAccentColor(window.localStorage.getItem(ACCENT_COLOR_STORAGE_KEY));
  } catch {
    return DEFAULT_ACCENT_COLOR;
  }
}

export function writeStoredAccentColor(value) {
  try {
    window.localStorage.setItem(ACCENT_COLOR_STORAGE_KEY, normalizeAccentColor(value));
  } catch {
    // Storage can be unavailable in private mode; the in-memory setting still works.
  }
}

export function readStoredHalfSizeSave() { return readBoolean(HALF_SIZE_SAVE_STORAGE_KEY); }

export function writeStoredHalfSizeSave(value) { writeValue(HALF_SIZE_SAVE_STORAGE_KEY, value ? "1" : "0"); }
export function readStoredHighestQuality() { return readBoolean(HIGHEST_QUALITY_STORAGE_KEY); }
export const FULL_RESOLUTION_STORAGE_KEY = "kono-full-resolution";
// Off unless chosen (1.0.6-beta.19): 48 MP added little visible detail for ~10x the file size.
export function readStoredFullResolution() { return readBoolean(FULL_RESOLUTION_STORAGE_KEY, false); }
export function writeStoredFullResolution(value) { writeValue(FULL_RESOLUTION_STORAGE_KEY, value ? "1" : "0"); }
export function writeStoredHighestQuality(value) { writeValue(HIGHEST_QUALITY_STORAGE_KEY, value ? "1" : "0"); }
export function readStoredFocusSoftness() { return readBoolean(FOCUS_SOFTNESS_STORAGE_KEY); }
export function readStoredVideoGrain() {return readBoolean('kono-video-grain');}
export function writeStoredVideoGrain(value) {writeValue('kono-video-grain',value?'1':'0');}
export function readStoredVideoStabilization() {return readBoolean('kono-video-stabilization',true);}
export function writeStoredVideoStabilization(value) {writeValue('kono-video-stabilization',value?'1':'0');}
export function writeStoredFocusSoftness(value) { writeValue(FOCUS_SOFTNESS_STORAGE_KEY, value ? "1" : "0"); }

export function readStoredMinimalMode() { return readBoolean(MINIMAL_MODE_STORAGE_KEY, true); }

export function writeStoredMinimalMode(value) { writeValue(MINIMAL_MODE_STORAGE_KEY, value ? "1" : "0"); }

export function readStoredLevelGuide() { return readBoolean(LEVEL_GUIDE_STORAGE_KEY, true); }

export function writeStoredLevelGuide(value) { writeValue(LEVEL_GUIDE_STORAGE_KEY, value ? "1" : "0"); }

export function readStoredFocalLabel() { return readBoolean(FOCAL_LABEL_STORAGE_KEY); }

export function readStoredMonochromePreview() { return readBoolean("kono-monochrome-preview"); }

export function readStoredGalleryRotation() { return readBoolean("kono-gallery-rotation"); }

export function readStoredVisualLevel() {
  try { return localStorage.getItem('kono-visual-level') === '1'; } catch { return false; }
}

export function readStoredVisualLevelClick() {
  try { return localStorage.getItem('kono-visual-level-click') === '1'; } catch { return false; }
}

export function readStoredHighlightPriority() { return readBoolean("kono-highlight-priority"); }

export function readStoredExposurePriority() {
  const value=readValue('kono-exposure-priority');
  return EXPOSURE_PRIORITIES.includes(value) ? value : readStoredHighlightPriority() ? 'highlight' : 'normal';
}
export function writeStoredExposurePriority(value) {
  const mode=EXPOSURE_PRIORITIES.includes(value)?value:'normal';
  writeValue('kono-exposure-priority',mode);
  writeValue('kono-highlight-priority',mode.startsWith('highlight')?'1':'0');
}
export function readStoredStillAspect() {
  const index = Number(readValue('kono-still-aspect'));
  return STILL_ASPECTS[index] ? index : 0;
}
export function writeStoredStillAspect(index) { writeValue('kono-still-aspect', String(index)); }
export function readStoredSilent() { return readBoolean('kono-silent'); }
export function writeStoredSilent(value) { writeValue('kono-silent', value ? '1' : '0'); }
export function readStoredZoom70() {return readBoolean('kono-zoom-70');}
export function writeStoredZoom70(value) {writeValue('kono-zoom-70',value?'1':'0');}
export function readStoredDefocusEachShot() {return readBoolean('kono-defocus-each-shot');}
export function writeStoredDefocusEachShot(value) {writeValue('kono-defocus-each-shot',value?'1':'0');}
export function readStoredDarkGrain() {return readBoolean('kono-dark-grain');}
export function writeStoredDarkGrain(value) {writeValue('kono-dark-grain',value?'1':'0');}
export function readStoredHighQualityZoom() {return readBoolean('kono-high-quality-zoom');}
export function writeStoredHighQualityZoom(value) {writeValue('kono-high-quality-zoom',value?'1':'0');}

export function readStoredZoomHaptics() { return readValue("kono-zoom-haptics") !== "0"; }

export function readStoredSingleUseLab() { return readBoolean(SINGLE_USE_LAB_STORAGE_KEY); }

export function writeStoredSingleUseLab(value) { writeValue(SINGLE_USE_LAB_STORAGE_KEY, value ? "1" : "0"); }

export function writeStoredFocalLabel(value) { writeValue(FOCAL_LABEL_STORAGE_KEY, value ? "1" : "0"); }

export function readStoredShutterLongPressAction() {
  try {
    const value = window.localStorage.getItem(SHUTTER_LONG_PRESS_ACTION_STORAGE_KEY);
    if (value === "video") {
      return "focus";
    }
    return SHUTTER_LONG_PRESS_ACTION_VALUES.has(value) ? value : "gif";
  } catch {
    return "gif";
  }
}

export function writeStoredShutterLongPressAction(value) { writeChoice(SHUTTER_LONG_PRESS_ACTION_STORAGE_KEY, SHUTTER_LONG_PRESS_ACTION_VALUES, value, "gif"); }

export function readStoredGifDuration() { return readChoice(GIF_DURATION_STORAGE_KEY, GIF_DURATION_VALUES, "2"); }

export function writeStoredGifDuration(value) { writeChoice(GIF_DURATION_STORAGE_KEY, GIF_DURATION_VALUES, value, "2"); }

export function readStoredGifBoomerang() { return readBoolean(GIF_BOOMERANG_STORAGE_KEY); }

export function writeStoredGifBoomerang(value) { writeValue(GIF_BOOMERANG_STORAGE_KEY, value ? "1" : "0"); }

export function readStoredFocusDistance() { return readChoice(FOCUS_DISTANCE_STORAGE_KEY, FOCUS_DISTANCE_VALUES, "closest"); }

export function writeStoredFocusDistance(value) { writeChoice(FOCUS_DISTANCE_STORAGE_KEY, FOCUS_DISTANCE_VALUES, value, "closest"); }

export function readStoredLevelZone() {
  return "wide";
}

export function writeStoredLevelZone(value) {
  try {
    window.localStorage.setItem(LEVEL_ZONE_STORAGE_KEY, value);
  } catch {
    // Storage can be unavailable in private mode; the in-memory setting still works.
  }
}
