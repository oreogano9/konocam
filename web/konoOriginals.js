// KONO's own styles (not from the NOMO catalog). Creative looks, not measured film stocks.
const BASE = {
  group: 'KONO Cameras',
  cameraListGroup: 'KONO Cameras',
  groupFilename: 'downloaded-nomo-cameras',
  custom: true,
  isBnw: false,
  filters: [],
  overlayAssets: {},
};

// Tungsten-balanced film under sodium/LED streetlights: teal greens, deep amber oranges, blue-black shadows.
// Grain follows scene darkness (forced dark grain), so daylight shots stay close to neutral.
export const NIGHT_BUS = {
  ...BASE,
  id: 2001,
  name: 'Night Bus',
  filename: 'kono-night-bus',
  recipe: 'nightbus',
  forceDarkGrain: true,
  defaults: {nomoGrain: 4, vignette: 0.6, dust: 0, lightLeak: 0},
};

export const NIGHT_BUS_RECIPE = {
  warmBias: [0.97, 1.0, 1.04],
  saturation: 1.06,
  contrast: 1.12,
  redSatScale: 1.04,
  orangeHueShift: -4,
  orangeSatScale: 1.18,
  yellowHueShift: -6,
  yellowSatScale: 1.08,
  greenHueShift: 10,
  greenSatScale: 0.88,
  blueSatScale: 1.05,
  shadowColor: [0.05, 0.085, 0.16],
  shadowStrength: 0.13,
  highlightColor: [1.0, 0.9, 0.76],
  highlightStrength: 0.05,
  lift: 0,
  gamma: 0.93,
  gain: 1.02,
};

// One shot laid out as two contact-sheet strips: six bracketed, slightly reframed frames,
// film rebates with edge numbers, and a grease-pencil circle on the keeper. Native: KonoContactSheet.
export const CONTACT_SHEET = {
  ...BASE,
  id: 2002,
  name: 'Contact Sheet',
  filename: 'kono-contact-sheet',
  recipe: 'portra400',
  contactSheet: true,
  defaults: {nomoGrain: 3, vignette: 0, dust: 0, lightLeak: 0},
};

// Consumer ISO 400 colour negative, matched by eye to typical scans of the stock on Lomography's photo archive:
// warm punchy reds/oranges, golden skin, yellow-leaning greens, slightly cyan skies, teal-green shadows,
// creamy lifted highlights, visible grain. Creative interpretation, not measured sensitometry.
export const UM_400 = {
  ...BASE,
  id: 2003,
  name: 'UM 400',
  filename: 'kono-um-400',
  recipe: 'um400',
  defaults: {nomoGrain: 4.5, vignette: 0.35, dust: 0, lightLeak: 0},
};

export const UM_400_RECIPE = {
  warmBias: [1.055, 1.012, 0.93],
  saturation: 1.12,
  contrast: 1.1,
  redSatScale: 1.1,
  orangeHueShift: -2,
  orangeSatScale: 1.14,
  yellowSatScale: 1.1,
  greenHueShift: -6,
  greenSatScale: 1.08,
  blueHueShift: 6,
  blueSatScale: 0.94,
  shadowColor: [0.09, 0.125, 0.12],
  shadowStrength: 0.07,
  highlightColor: [1.0, 0.95, 0.84],
  highlightStrength: 0.07,
  lift: 0.014,
  gamma: 0.96,
  gain: 1.03,
};

// Contact Sheet removed from the list at the user's request (2026-12-09); the native composer stays unused.
export const KONO_ORIGINAL_PROFILES = [NIGHT_BUS, UM_400];
export const KONO_ORIGINAL_RECIPES = {nightbus: NIGHT_BUS_RECIPE, um400: UM_400_RECIPE};
