// Creative ISO-800 daylight scan interpretation, not measured film sensitometry.
export const KODAK_FUNSAVER = {
  id: 1002,
  name: 'FUNSAVER Daylight',
  filename: 'kono-kodak-funsaver',
  group: 'KONO Cameras',
  cameraListGroup: 'KONO Cameras',
  groupFilename: 'downloaded-nomo-cameras',
  custom: true,
  recipe: 'kodakFunsaverV1',
  isBnw: false,
  filters: [],
  overlayAssets: {},
  defaults: {nomoGrain: 3.8, disposableSoftness: 0.08, vignette: 0.5, dust: 0, lightLeak: 0},
};

export const FUNSAVER_RECIPE = {
  warmBias: [1.025, 1.008, 0.985],
  saturation: 1.055,
  contrast: 1.035,
  orangeSatScale: 1.045,
  yellowSatScale: 1.055,
  greenHueShift: -2,
  greenSatScale: 0.97,
  blueSatScale: 0.98,
  blueHueShift: -2,
  shadowColor: [0.115, 0.128, 0.13],
  shadowStrength: 0.025,
  highlightColor: [1, 0.975, 0.94],
  highlightStrength: 0.025,
  lift: 0.004,
  gamma: 1.01,
  gain: 0.995,
};

export const FUNSAVER_FLASH_RECIPE = {
  ...FUNSAVER_RECIPE,
  warmBias: [1.012, 1, 0.985],
  saturation: 1.07,
  contrast: 1.065,
  gamma: 1.025,
  shadowColor: [0.09, 0.11, 0.13],
  shadowStrength: 0.035,
};

export const KODAK_FUNSAVER_PROFILES = [
  {...KODAK_FUNSAVER, id: 1003, name: 'FUNSAVER Classic', filename: 'kono-funsaver-classic', recipe: 'funsaver800',
    defaults: {...KODAK_FUNSAVER.defaults, nomoGrain: 5.5, disposableSoftness: 0.16, vignette: 0.7}},
  KODAK_FUNSAVER,
  {...KODAK_FUNSAVER, id: 1004, name: 'FUNSAVER Flash', filename: 'kono-funsaver-flash', recipe: 'kodakFunsaverFlashV1',
    defaults: {...KODAK_FUNSAVER.defaults, nomoGrain: 5.5, disposableSoftness: 0.12, vignette: 0.8}},
];
