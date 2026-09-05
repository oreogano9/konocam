export const SPEKTRA_GRAIN_EFFECT = {
  id: "spektraGrain",
  label: "Spektra Grain",
  defaultEnabled: false,
  defaultPreset: "Medium",
  defaultMode: "neutral",
  presets: ["Very Low", "Low", "Medium", "Strong", "Extreme"],
  modes: [
    { value: "neutral", label: "Neutral" },
    { value: "originalDensity", label: "Original Density" },
  ],
  anchor: "disabled:android",
};

export async function loadSpektraProfile() {
  throw new Error("Spektra is unavailable in the Android build.");
}

export function applySpektraGrainToRgba(rgba) {
  return rgba;
}
