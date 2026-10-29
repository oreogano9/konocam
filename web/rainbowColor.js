import { rgbToHsv, rgbToRainbowLab, maxChannelDistance, clampByte } from "./colorMath.js";

export const RAINBOW_CONFIG = {
  random: "2",
  tilt1: 2,
  tilt2: 8,
  colors: [
    { key: "red", hex: "#cd2d20", rgb: [0xcd / 255, 0x2d / 255, 0x20 / 255] },
    { key: "yellow", hex: "#fabd24", rgb: [0xfa / 255, 0xbd / 255, 0x24 / 255] },
    { key: "pink", hex: "#ae276e", rgb: [0xae / 255, 0x27 / 255, 0x6e / 255] },
    { key: "green", hex: "#328a3b", rgb: [0x32 / 255, 0x8a / 255, 0x3b / 255] },
    { key: "orange", hex: "#ea851a", rgb: [0xea / 255, 0x85 / 255, 0x1a / 255] },
    { key: "blue", hex: "#0376b4", rgb: [0x03 / 255, 0x76 / 255, 0xb4 / 255] },
    { key: "purple", hex: "#7f1f74", rgb: [0x7f / 255, 0x1f / 255, 0x74 / 255] },
  ],
};

const RAINBOW_ANALYSIS_PALETTE = [
  [.980, .741, .141], [.682, .153, .431], [.196, .541, .231],
  [.918, .522, .102], [.012, .463, .706], [.498, .122, .455], [.804, .176, .125],
].map((rgb) => ({ lab: rgbToRainbowLab(...rgb), saturation: rgbToHsv(...rgb)[1] }));

export function applyRainbowSoftLight(base, color, alpha) {
  const clampedBase = Math.max(0, Math.min(1, base));
  return clampedBase * (alpha * clampedBase + 2 * alpha * color * (1 - clampedBase)) + clampedBase * (1 - alpha);
}

export function selectRainbowColorIndex(rgba, width, height, fallback = 0) {
  if (RAINBOW_CONFIG.random !== "2") {
    return RAINBOW_CONFIG.random === "1" ? fallback : new Date().getDay();
  }

  const thumbnailWidth = 100;
  const scaledHeight = Math.max(1, Math.floor(100 * height / width));
  const thumbnailHeight = scaledHeight + scaledHeight % 2;
  const whiteBalance = getRainbowWhiteBalanceMultipliers(sampleAverageRgb(rgba, width, height), .3);
  const bins = new Float32Array(8);
  const encoded = new Map();
  const maskAt = (x, y) => {
    x = Math.min(width - 1, Math.max(0, x));
    y = Math.min(height - 1, Math.max(0, y));
    const key = y * width + x;
    if (!encoded.has(key)) {
      const offset = key * 4;
      const color = [0, 1, 2].map((channel) => clampByte(rgba[offset + channel] * whiteBalance[channel]) / 255);
      const match = rainbowMainColorMatch(...color, x, y, width, height);
      encoded.set(key, [Math.round((match?.index ?? 0) * 255 / 7), Math.round((match?.weight ?? 0) * 255)]);
    }
    return encoded.get(key);
  };
  // Resize the quantized classification mask, not the input RGB image. Only
  // the four contributing texels per thumbnail pixel need to be evaluated.
  for (let y = 0; y < thumbnailHeight; y++) {
    for (let x = 0; x < thumbnailWidth; x++) {
      const sx = (x + .5) * width / thumbnailWidth - .5;
      const sy = (y + .5) * height / thumbnailHeight - .5;
      const ix = Math.floor(sx), iy = Math.floor(sy);
      const fx = sx - ix, fy = sy - iy;
      const samples = [maskAt(ix, iy), maskAt(ix + 1, iy), maskAt(ix, iy + 1), maskAt(ix + 1, iy + 1)];
      const interpolated = [0, 1].map((channel) => Math.round(
        (samples[0][channel] * (1 - fx) + samples[1][channel] * fx) * (1 - fy)
        + (samples[2][channel] * (1 - fx) + samples[3][channel] * fx) * fy
      ));
      for (let bin = 0; bin < 8; bin++) {
        if (interpolated[0] < 255 * (bin + .5) / 7) {
          bins[bin] += interpolated[1] / 255;
          break;
        }
      }
    }
  }

  let selected = 0;
  let selectedWeight = 0;
  for (let index = 1; index < bins.length; index++) {
    if (bins[index] > selectedWeight) {
      selected = index;
      selectedWeight = bins[index];
    }
  }

  return selectedWeight < 30 ? fallback : selected === 7 ? 0 : selected;
}

function rainbowMainColorMatch(r, g, b, x, y, width, height) {
  const colorHsv = rgbToHsv(r, g, b);
  const colorLab = rgbToRainbowLab(r, g, b);
  let minShift = 0.25;
  let minIndex = 0;

  for (let index = 0; index < RAINBOW_ANALYSIS_PALETTE.length; index++) {
    const color = RAINBOW_ANALYSIS_PALETTE[index];
    const colorShift = maxChannelDistance(colorLab, color.lab);
    const saturationShift = Math.abs(colorHsv[1] - color.saturation);
    if (colorShift < minShift && saturationShift < 0.4) {
      minShift = colorShift;
      minIndex = index + 1;
    }
  }

  if (!minIndex) {
    return null;
  }

  const heavy = 1 - Math.hypot((x + .5) / width - .5, (y + .5) / height - .5);
  return {
    index: minIndex,
    weight: (1 - (minShift / 0.25) * 0.5) * heavy,
  };
}

function sampleAverageRgb(rgba, width, height) {
  const scaledHeight = Math.max(1, Math.floor(100 * height / width));
  const thumbnailHeight = scaledHeight + scaledHeight % 2;
  let r = 0;
  let g = 0;
  let b = 0;
  let count = 0;

  for (let y = 0; y < thumbnailHeight; y++) {
    for (let x = 0; x < 100; x++) {
      const sx = Math.min(width - 1, Math.floor((x + .5) * width / 100));
      const sy = Math.min(height - 1, Math.floor((y + .5) * height / thumbnailHeight));
      const offset = (sy * width + sx) * 4;
      r += rgba[offset] / 255;
      g += rgba[offset + 1] / 255;
      b += rgba[offset + 2] / 255;
      count++;
    }
  }

  return count ? [r / count, g / count, b / count] : [1, 1, 1];
}

function getRainbowWhiteBalanceMultipliers(rgb, amount) {
  const luma = 0.299 * rgb[0] + 0.587 * rgb[1] + 0.114 * rgb[2];
  return rgb.map((channel) => channel > 0 ? (((luma / channel) - 1) * amount) + 1 : 1);
}
