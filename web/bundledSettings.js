import {isSettingsKey} from './settingsSync.js';

// Non-personal defaults merged from the cloud snapshot on 2026-10-14.
export const BUNDLED_SETTINGS = Object.freeze({
  'analoguecam-selected-camera': 'camera-37',
  'analoguecam-gallery-two-column': '1',
  'analoguecam-gallery-display-limit': 'infinite',
  'analoguecam-accent-color': '#b66f8d',
  'analoguecam-half-size-save': '0',
  'analoguecam-level-guide': '0',
  'analoguecam-shutter-long-press-action': 'focus',
  'kono-single-use-lab-processing': '0',
  'kono-monochrome-preview': '0',
  'kono-highlight-priority': '1',
  'kono-gallery-rotation': '1',
  'kono-photo-overlay': 'stock',
  'kono-visual-level': '1',
  'kono-visual-level-click': '0',
  'kono-battery-appearance-v1': '{"plasticOpacity":14,"plasticBlend":"screen","lightTexture":8,"glowStrength":40,"glowReach":10,"pulseMinOpacity":50}',
});

const MARKER = 'kono-bundled-settings-v1';
export function applyBundledSettings(storage, settings = BUNDLED_SETTINGS) {
  if (storage.getItem(MARKER)) return;
  for (const [key, value] of Object.entries(settings)) {
    if (isSettingsKey(key) && !/favorite|rating|sample|aws|cloud|credential|secret|token/i.test(key)
      && typeof value === 'string' && value.length < 32768 && storage.getItem(key) === null) {
      storage.setItem(key, value);
    }
  }
  storage.setItem(MARKER, '1');
}

if (typeof window !== 'undefined') {
  try { applyBundledSettings(window.localStorage); }
  catch (error) { console.warn('Bundled settings unavailable', error); }
}
