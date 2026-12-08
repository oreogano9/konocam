// Tiny saved previews (about 24 px, ~600 bytes each) for gallery cards. They survive restarts, so every
// card, however old, shows its picture at once (soft) while the real thumbnail loads over it.
const DB_NAME = "kono-gallery-placeholders";
const STORE = "placeholders";
const SIDE = 24;

export function createGalleryPlaceholders() {
  const cache = new Map();
  const pending = new Map();
  let db = null;
  let flushTimer = 0;
  let canvas = null;

  const open = () => new Promise((resolve) => {
    if (!globalThis.indexedDB) { resolve(null); return; }
    const request = indexedDB.open(DB_NAME, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => resolve(null);
  });

  // Loads every saved preview into memory once (one IndexedDB read for the whole gallery).
  const ready = open().then((opened) => {
    db = opened;
    if (!db) return;
    return new Promise((resolve) => {
      const tx = db.transaction(STORE, "readonly");
      const store = tx.objectStore(STORE);
      const keys = store.getAllKeys();
      const values = store.getAll();
      tx.oncomplete = () => {
        keys.result.forEach((key, index) => cache.set(String(key), values.result[index]));
        resolve();
      };
      tx.onerror = () => resolve();
    });
  }).catch(() => {});

  const flush = () => {
    flushTimer = 0;
    if (!db || !pending.size) return;
    const batch = [...pending];
    pending.clear();
    try {
      const tx = db.transaction(STORE, "readwrite");
      const store = tx.objectStore(STORE);
      for (const [key, value] of batch) store.put(value, key);
    } catch {}
  };

  return {
    ready,
    get(key) {
      return key ? cache.get(String(key)) || "" : "";
    },
    // Called when a card's real thumbnail has loaded: shrink it once and keep it.
    remember(key, image) {
      if (!key || cache.has(String(key)) || !image?.naturalWidth || !image.naturalHeight) return;
      try {
        canvas ??= document.createElement("canvas");
        const scale = SIDE / Math.max(image.naturalWidth, image.naturalHeight);
        canvas.width = Math.max(1, Math.round(image.naturalWidth * scale));
        canvas.height = Math.max(1, Math.round(image.naturalHeight * scale));
        canvas.getContext("2d").drawImage(image, 0, 0, canvas.width, canvas.height);
        const url = canvas.toDataURL("image/jpeg", .6);
        cache.set(String(key), url);
        pending.set(String(key), url);
        if (!flushTimer) flushTimer = setTimeout(flush, 1500);
      } catch {
        // Tainted or undecodable image: just skip its placeholder.
      }
    },
  };
}
