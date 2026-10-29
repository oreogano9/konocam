export function rgbToHsv(r, g, b) {
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const delta = max - min;
  let h = 0;
  if (delta !== 0) {
    if (max === r) {
      h = ((g - b) / delta) % 6;
    } else if (max === g) {
      h = (b - r) / delta + 2;
    } else {
      h = (r - g) / delta + 4;
    }
    h /= 6;
    if (h < 0) {
      h += 1;
    }
  }

  return [h, max === 0 ? 0 : delta / max, max];
}

export function rgbToRainbowLab(r, g, b) {
  const linear = [r, g, b].map((channel) => (
    channel > 0.04045 ? Math.pow((channel + 0.055) / 1.055, 2.4) : channel / 12.92
  ));
  const x = (linear[0] * 0.4124 + linear[1] * 0.3576 + linear[2] * 0.1805) * 100;
  const y = (linear[0] * 0.2126 + linear[1] * 0.7152 + linear[2] * 0.0722) * 100;
  const z = (linear[0] * 0.0193 + linear[1] * 0.1192 + linear[2] * 0.9505) * 100;
  const lab = xyzToLabComponent(x / 95.047, y / 100, z / 108.883);
  return [
    (((116 * lab[1]) - 16) / 100) * 0.78125,
    (500 * (lab[0] - lab[1])) / 127,
    (200 * (lab[1] - lab[2])) / 127,
  ];
}

export function xyzToLabComponent(x, y, z) {
  return [x, y, z].map((value) => (
    value > 0.008856 ? Math.pow(value, 1 / 3) : (7.787 * value) + (16 / 116)
  ));
}

export function maxChannelDistance(a, b) {
  return Math.max(Math.abs(a[0] - b[0]), Math.abs(a[1] - b[1]), Math.abs(a[2] - b[2]));
}

export function clampByte(value) {
  return Math.max(0, Math.min(255, Math.round(value)));
}
