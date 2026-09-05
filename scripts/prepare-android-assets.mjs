import crypto from "node:crypto";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const publicRoot = path.join(repoRoot, "android", "app", "src", "main", "assets", "public");
const cameraOverlayRoot = path.join(publicRoot, "assets", "camera-overlays");
const cameraCatalogPath = path.join(publicRoot, "nomo-cameras", "cameras.json");
const cameraAssetsRoot = path.join(publicRoot, "nomo-cameras");
const appScriptPath = path.join(publicRoot, "app.js");
const indexPath = path.join(publicRoot, "index.html");
const spektrafilmRoot = path.join(publicRoot, "spektrafilm");
const spektraModulePath = path.join(publicRoot, "spektraGrain.js");
const disabledSpektraModulePath = path.join(repoRoot, "scripts", "android-spektra-disabled.js");

const usedCameraShells = new Set([
  "fujifilm-quicksnap-rotated-overlay.png",
  "kodak-m35-rotated-overlay.png",
  "konak-bnw-rotated-overlay.png",
  "minimal-mode-rotated-overlay.png",
  "randocam-rotated-overlay.png",
  "seethrough-green-rotated-overlay.png",
  "seethrough-pink-rotated-overlay.png",
]);

if (!fs.existsSync(cameraCatalogPath)) {
  throw new Error("Android web assets are missing. Run Capacitor copy before preparing them.");
}

let removedBytes = 0;
let removedFiles = 0;
let optimizedPngs = 0;

if (fs.existsSync(spektrafilmRoot)) {
  for (const file of walkFiles(spektrafilmRoot)) {
    removedBytes += fs.statSync(file).size;
    removedFiles += 1;
  }
  fs.rmSync(spektrafilmRoot, { recursive: true });
}

if (!fs.existsSync(disabledSpektraModulePath)) {
  throw new Error("Android Spektra-disabled module is missing.");
}
fs.copyFileSync(disabledSpektraModulePath, spektraModulePath);

for (const name of fs.readdirSync(cameraOverlayRoot)) {
  const file = path.join(cameraOverlayRoot, name);
  if (!fs.statSync(file).isFile() || usedCameraShells.has(name)) continue;
  removedBytes += fs.statSync(file).size;
  removedFiles += 1;
  fs.rmSync(file);
}

const cameras = JSON.parse(fs.readFileSync(cameraCatalogPath, "utf8"));
const references = [];
for (const camera of cameras) {
  if (camera.lutPath) {
    references.push({
      get path() { return camera.lutPath; },
      replace(nextPath) { camera.lutPath = nextPath; },
    });
  }
  for (const paths of Object.values(camera.overlayAssets ?? {})) {
    for (let index = 0; index < paths.length; index++) {
      references.push({
        get path() { return paths[index]; },
        replace(nextPath) { paths[index] = nextPath; },
      });
    }
  }
}

const hashGroups = new Map();
for (const reference of references) {
  const file = path.join(cameraAssetsRoot, reference.path);
  if (!fs.existsSync(file)) throw new Error(`Missing Android camera asset: ${reference.path}`);
  const data = fs.readFileSync(file);
  const hash = crypto.createHash("sha256").update(data).digest("hex");
  const group = hashGroups.get(hash) ?? { canonical: reference.path, paths: new Set() };
  group.paths.add(reference.path);
  hashGroups.set(hash, group);
}

const replacements = new Map();
for (const group of hashGroups.values()) {
  if (group.paths.size < 2) continue;
  for (const duplicate of group.paths) {
    if (duplicate !== group.canonical) replacements.set(duplicate, group.canonical);
  }
}

for (const reference of references) {
  const replacement = replacements.get(reference.path);
  if (replacement) reference.replace(replacement);
}

for (const duplicate of replacements.keys()) {
  const file = path.join(cameraAssetsRoot, duplicate);
  if (!fs.existsSync(file)) continue;
  removedBytes += fs.statSync(file).size;
  removedFiles += 1;
  fs.rmSync(file);
}

const cwebpAvailable = spawnSync("cwebp", ["-version"], { stdio: "ignore" }).status === 0;
if (cwebpAvailable) {
  const optimizedCameraAssets = new Map();
  for (const reference of references) {
    const currentPath = reference.path;
    if (optimizedCameraAssets.has(currentPath)) {
      reference.replace(optimizedCameraAssets.get(currentPath));
      continue;
    }
    const optimizedPath = optimizePng(path.join(cameraAssetsRoot, currentPath));
    const nextPath = optimizedPath ? path.relative(cameraAssetsRoot, optimizedPath) : currentPath;
    optimizedCameraAssets.set(currentPath, nextPath);
    if (nextPath !== currentPath) reference.replace(nextPath);
  }

  let generatedAppSource = fs.readFileSync(appScriptPath, "utf8");
  let generatedIndexSource = fs.readFileSync(indexPath, "utf8");
  for (const name of usedCameraShells) {
    const optimizedPath = optimizePng(path.join(cameraOverlayRoot, name));
    if (!optimizedPath) continue;
    const optimizedName = path.basename(optimizedPath);
    generatedAppSource = generatedAppSource.replaceAll(name, optimizedName);
    generatedIndexSource = generatedIndexSource.replaceAll(name, optimizedName);
  }
  fs.writeFileSync(appScriptPath, generatedAppSource);
  fs.writeFileSync(indexPath, generatedIndexSource);
}

for (const file of walkFiles(publicRoot)) {
  if (path.basename(file) === ".DS_Store") fs.rmSync(file);
}

fs.writeFileSync(cameraCatalogPath, `${JSON.stringify(cameras, null, 2)}\n`);

const missingReferences = [];
for (const camera of cameras) {
  const paths = [camera.lutPath, ...Object.values(camera.overlayAssets ?? {}).flat()].filter(Boolean);
  for (const assetPath of paths) {
    if (!fs.existsSync(path.join(cameraAssetsRoot, assetPath))) missingReferences.push(assetPath);
  }
}
if (missingReferences.length) {
  throw new Error(`Prepared Android camera assets are incomplete: ${missingReferences.join(", ")}`);
}

console.log(
  `Prepared Android assets: removed ${removedFiles} redundant files, optimized ${optimizedPngs} PNGs (${(removedBytes / 1024 / 1024).toFixed(1)} MiB saved).`,
);

function optimizePng(file) {
  if (!file.toLowerCase().endsWith(".png") || !fs.existsSync(file) || fs.statSync(file).size < 128 * 1024) return null;
  const output = file.replace(/\.png$/i, ".webp");
  const result = spawnSync("cwebp", ["-quiet", "-lossless", "-z", "6", file, "-o", output]);
  if (result.status !== 0 || !fs.existsSync(output)) {
    if (fs.existsSync(output)) fs.rmSync(output);
    return null;
  }
  const originalBytes = fs.statSync(file).size;
  const optimizedBytes = fs.statSync(output).size;
  if (optimizedBytes >= originalBytes) {
    fs.rmSync(output);
    return null;
  }
  fs.rmSync(file);
  removedBytes += originalBytes - optimizedBytes;
  optimizedPngs += 1;
  return output;
}

function walkFiles(root) {
  const files = [];
  for (const entry of fs.readdirSync(root, { withFileTypes: true })) {
    const target = path.join(root, entry.name);
    if (entry.isDirectory()) files.push(...walkFiles(target));
    else if (entry.isFile()) files.push(target);
  }
  return files;
}
