// Per-preference timestamps. No gallery, permission, diagnostics, or cloud secrets.
export const SETTINGS_KEYS = [
  'analoguecam-selected-camera', 'analoguecam-favorite-cameras',
  'analoguecam-gallery-two-column', 'analoguecam-gallery-display-limit',
  'analoguecam-theme', 'analoguecam-accent-color', 'analoguecam-half-size-save',
  'analoguecam-minimal-mode', 'analoguecam-level-guide', 'analoguecam-level-zone',
  'analoguecam-focal-label', 'analoguecam-shutter-long-press-action',
  'analoguecam-gif-duration', 'analoguecam-gif-boomerang', 'analoguecam-focus-distance',
  'kono-single-use-lab-processing', 'kono-monochrome-preview',
  'kono-highlight-priority', 'kono-gallery-rotation', 'kono-zoom-haptics',
  'kono-photo-overlay',
  'kono-favorite-frames',
  'kono-visual-level', 'kono-visual-level-click',
  'kono-camera-effect-overrides',
  'kono-shell-battery',
  'kono-battery-appearance-v1', 'kono-film-counter',
  'kono-double-exposure', 'kono-double-exposure-guide',
  'kono-highest-quality',
  'kono-focus-softness',
  'kono-video-grain', 'kono-video-stabilization',
  'kono-exposure-priority', 'kono-zoom-70', 'kono-defocus-each-shot', 'kono-dark-grain',
  'kono-high-quality-zoom',
];
const META = 'kono-settings-sync-meta-v1';
export function isSettingsKey(key) {
  return SETTINGS_KEYS.includes(key) || /^kono-camera-(?:effects|rating|sample):[a-zA-Z0-9_-]{1,80}$/.test(key);
}
export function newer(a, b) {
  if (!b) return true;
  return a.changedAt > b.changedAt ||
    (a.changedAt === b.changedAt && a.deviceId > b.deviceId);
}
export function validEntry(entry) {
  return entry && (entry.value === null || (typeof entry.value === 'string' && entry.value.length < 32768)) &&
    Number.isSafeInteger(entry.changedAt) && entry.changedAt >= 0 &&
    typeof entry.deviceId === 'string' && entry.deviceId.length > 0 && entry.deviceId.length < 128;
}
export async function startSettingsSync() {
  const plugin = window.Capacitor?.Plugins?.KonoSettingsSync;
  if (window.Capacitor?.getPlatform?.() !== 'android' || !plugin) return;
  const storage = window.localStorage;
  const originalSet = Storage.prototype.setItem;
  const originalRemove = Storage.prototype.removeItem;
  let initial;
  try { initial = await plugin.exchange({}); }
  catch (error) { console.warn('Settings sync unavailable', error); return; }
  let meta;
  try { meta = JSON.parse(storage.getItem(META) || 'null'); } catch { /* reset metadata only */ }
  if (!meta || meta.deviceId !== initial.deviceId || !meta.entries) {
    meta = { deviceId: initial.deviceId, clockOffsetMs: 0, entries: {} };
  }
  const storedKeys = Array.from({length: storage.length || 0}, (_, index) => storage.key(index));
  for (const key of new Set([...SETTINGS_KEYS, ...storedKeys, ...Object.keys(meta.entries)])) {
    if (!isSettingsKey(key)) continue;
    // Old clients journaled absent defaults as zero-time reset records.
    // Absence is not a user edit; only explicit, timestamped removals sync.
    if (meta.entries[key]?.value === null && meta.entries[key]?.changedAt === 0) {
      delete meta.entries[key];
    }
    if (!validEntry(meta.entries[key])) {
      const value = storage.getItem(key);
      if (value !== null) meta.entries[key] = { value, changedAt: 0, deviceId: meta.deviceId };
    }
  }
  const persist = () => originalSet.call(storage, META, JSON.stringify(meta));
  let applying = false;
  let queued = false;
  let busy = false;
  const record = (key) => {
    if (applying || !isSettingsKey(key)) return;
    const value = storage.getItem(key);
    if (meta.entries[key]?.value === value) return;
    const changedAt = Math.max(Date.now() + (meta.clockOffsetMs || 0), (meta.entries[key]?.changedAt || 0) + 1);
    meta.entries[key] = { value, changedAt, deviceId: meta.deviceId };
    persist();
    queued = true;
  };
  Storage.prototype.setItem = function(key, value) {
    originalSet.call(this, key, value);
    if (this === storage) record(String(key));
  };
  Storage.prototype.removeItem = function(key) {
    originalRemove.call(this, key);
    if (this === storage) record(String(key));
  };
  async function exchange(initialRun = false) {
    if (!initialRun && document.visibilityState === 'hidden') return;
    if (busy) return;
    busy = true;
    try {
      const response = await plugin.exchange({snapshot: { schema: 1, entries: meta.entries }});
      const incoming = response.incoming;
      if (incoming?.schema === 1 && incoming.entries) {
        if (Number.isFinite(incoming.clockOffsetMs) && Math.abs(incoming.clockOffsetMs) < 86400000) {
          meta.clockOffsetMs = Math.round(incoming.clockOffsetMs);
        }
        // Defer reloads until pending photos/video have finished saving.
        if (!window.konoSettingsSyncCanApply || window.konoSettingsSyncCanApply() === true) {
          const changedKeys = [];
          applying = true;
          try {
            for (const key of Object.keys(incoming.entries)) {
              if (!isSettingsKey(key)) continue;
              const entry = incoming.entries[key];
              if (entry?.value === null && entry?.changedAt === 0) continue;
              if (!validEntry(entry) || !newer(entry, meta.entries[key])) continue;
              const before = storage.getItem(key);
              if (entry.value === null) originalRemove.call(storage, key);
              else originalSet.call(storage, key, entry.value);
              meta.entries[key] = entry;
              if (before !== entry.value) changedKeys.push(key);
            }
            persist();
          } finally { applying = false; }
          if (changedKeys.length && window.konoSettingsSyncApply) {
            await window.konoSettingsSyncApply(changedKeys);
            await plugin.exchange({snapshot: {schema: 1, entries: meta.entries}});
          }
        }
      }
      persist();
      if (queued) {
        queued = false;
        await plugin.exchange({snapshot: {schema: 1, entries: meta.entries}});
      }
    } catch (error) { console.warn('Settings exchange paused', error); }
    finally { busy = false; }
  }
  await exchange(true);
  window.setInterval(() => exchange(), 2000);
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') exchange();
  });
}
