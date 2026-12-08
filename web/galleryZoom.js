// Pinch zoom for the full-screen gallery photo: two fingers zoom around their midpoint, one finger pans
// while zoomed, double-tap toggles 2.5x at the tapped point. The zoom is written to CSS variables that the
// image's transform already composes with (so the rotated photo-only view zooms correctly too).
export const MAX_ZOOM = 6;

export function zoomAround(state, focusX, focusY, nextZoom) {
  const zoom = Math.max(1, Math.min(MAX_ZOOM, nextZoom));
  const ratio = zoom / state.zoom;
  return { zoom, x: focusX - (focusX - state.x) * ratio, y: focusY - (focusY - state.y) * ratio };
}

export function clampPan(state, width, height) {
  const limitX = Math.max(0, (state.zoom - 1) * width / 2);
  const limitY = Math.max(0, (state.zoom - 1) * height / 2);
  if (state.zoom <= 1.001) return { zoom: 1, x: 0, y: 0 };
  return { zoom: state.zoom, x: Math.max(-limitX, Math.min(limitX, state.x)), y: Math.max(-limitY, Math.min(limitY, state.y)) };
}

export function createGalleryZoom(image, stage, { enabled = () => true } = {}) {
  let view = { zoom: 1, x: 0, y: 0 };
  const pointers = new Map();
  let pinch = null;
  let pan = null;
  let moved = false;
  let suppressClick = false;
  let lastTap = 0;

  function apply() {
    image.style.setProperty("--zoom", view.zoom.toFixed(4));
    image.style.setProperty("--zoom-x", `${view.x.toFixed(1)}px`);
    image.style.setProperty("--zoom-y", `${view.y.toFixed(1)}px`);
    image.classList.toggle("is-zoomed", view.zoom > 1.001);
  }
  function centre() {
    const rect = stage.getBoundingClientRect();
    return { cx: rect.left + rect.width / 2, cy: rect.top + rect.height / 2, width: rect.width, height: rect.height };
  }
  function set(next) {
    const { width, height } = centre();
    view = clampPan(next, width, height);
    apply();
  }
  function reset() {
    pointers.clear(); pinch = null; pan = null;
    view = { zoom: 1, x: 0, y: 0 };
    apply();
  }
  function midpoint() {
    const [a, b] = [...pointers.values()];
    return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, d: Math.hypot(a.x - b.x, a.y - b.y) };
  }

  image.addEventListener("pointerdown", (event) => {
    if (!enabled() || !image.naturalWidth) return;
    pointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
    image.setPointerCapture?.(event.pointerId);
    moved = false;
    if (pointers.size === 2) {
      const m = midpoint();
      pinch = { start: m, view: { ...view } };
      pan = null;
    } else if (pointers.size === 1 && view.zoom > 1.001) {
      pan = { x: event.clientX, y: event.clientY, view: { ...view } };
    }
  });
  image.addEventListener("pointermove", (event) => {
    if (!pointers.has(event.pointerId)) return;
    pointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
    if (pinch && pointers.size >= 2) {
      event.preventDefault();
      const m = midpoint();
      const { cx, cy } = centre();
      const scaled = zoomAround(pinch.view, pinch.start.x - cx, pinch.start.y - cy, pinch.view.zoom * (m.d / Math.max(1, pinch.start.d)));
      set({ zoom: scaled.zoom, x: scaled.x + (m.x - pinch.start.x), y: scaled.y + (m.y - pinch.start.y) });
      moved = true;
    } else if (pan) {
      event.preventDefault();
      const dx = event.clientX - pan.x, dy = event.clientY - pan.y;
      if (Math.hypot(dx, dy) > 4) moved = true;
      set({ zoom: pan.view.zoom, x: pan.view.x + dx, y: pan.view.y + dy });
    }
  });
  function release(event) {
    if (!pointers.delete(event.pointerId)) return;
    if (moved) suppressClick = true;
    if (pointers.size < 2) pinch = null;
    if (pointers.size === 1 && view.zoom > 1.001) {
      const [p] = pointers.values();
      pan = { x: p.x, y: p.y, view: { ...view } };
    } else if (!pointers.size) {
      pan = null;
      if (event.type === "pointerup" && !moved) {
        const now = performance.now();
        if (now - lastTap < 300) {
          lastTap = 0;
          suppressClick = true;
          const { cx, cy } = centre();
          if (view.zoom > 1.001) set({ zoom: 1, x: 0, y: 0 });
          else set(zoomAround(view, event.clientX - cx, event.clientY - cy, 2.5));
        } else {
          lastTap = now;
        }
      }
    }
  }
  image.addEventListener("pointerup", release);
  image.addEventListener("pointercancel", release);

  return {
    reset,
    isZoomed: () => view.zoom > 1.001,
    /** True once after a pinch, pan or double-tap, so the caller can ignore the click that follows. */
    consumeClick() {
      const value = suppressClick;
      suppressClick = false;
      return value;
    },
  };
}
