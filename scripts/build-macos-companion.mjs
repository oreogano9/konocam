import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const packageRoot = path.join(root, "macos", "KonoCompanion");
const outputRoot = path.join(root, "dist", "macos");
const appRoot = path.join(outputRoot, "KONO CAM.app");
const contents = path.join(appRoot, "Contents");
const executable = path.join(packageRoot, ".build", "release", "KONOCompanion");
const iconSource = path.join(root, "ios", "App", "App", "Assets.xcassets", "AppIcon.appiconset", "AppIcon-512@2x.png");

function run(command, args, options = {}) {
  const result = spawnSync(command, args, { cwd: options.cwd ?? root, stdio: options.stdio ?? "inherit" });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error(`${command} exited with status ${result.status}`);
}

run("swift", ["build", "-c", "release", "--package-path", packageRoot]);
if (!fs.existsSync(executable)) throw new Error(`Missing companion executable: ${executable}`);

fs.rmSync(appRoot, { recursive: true, force: true });
fs.mkdirSync(path.join(contents, "MacOS"), { recursive: true });
fs.mkdirSync(path.join(contents, "Resources", "KONOAssets"), { recursive: true });
fs.copyFileSync(executable, path.join(contents, "MacOS", "KONOCompanion"));
fs.chmodSync(path.join(contents, "MacOS", "KONOCompanion"), 0o755);
fs.copyFileSync(path.join(packageRoot, "Info.plist"), path.join(contents, "Info.plist"));
fs.cpSync(path.join(root, "web", "nomo-cameras"), path.join(contents, "Resources", "KONOAssets", "nomo-cameras"), { recursive: true });
fs.cpSync(path.join(root, "web", "nomo"), path.join(contents, "Resources", "KONOAssets", "nomo"), { recursive: true });
buildIcon();
run("codesign", ["--force", "--deep", "--sign", "-", appRoot]);
run("codesign", ["--verify", "--deep", "--strict", appRoot]);

const size = directorySize(appRoot);
console.log(`\nmacOS app: ${appRoot}`);
console.log(`Bundle size: ${(size / 1024 / 1024).toFixed(1)} MiB`);

function buildIcon() {
  if (!fs.existsSync(iconSource)) throw new Error(`Missing KONO app icon: ${iconSource}`);
  const iconset = path.join(outputRoot, "KONOCAM.iconset");
  const variants = [
    ["icon_16x16.png", 16],
    ["icon_16x16@2x.png", 32],
    ["icon_32x32.png", 32],
    ["icon_32x32@2x.png", 64],
    ["icon_128x128.png", 128],
    ["icon_128x128@2x.png", 256],
    ["icon_256x256.png", 256],
    ["icon_256x256@2x.png", 512],
    ["icon_512x512.png", 512],
    ["icon_512x512@2x.png", 1024],
  ];
  fs.rmSync(iconset, { recursive: true, force: true });
  fs.mkdirSync(iconset, { recursive: true });
  for (const [filename, size] of variants) {
    run("sips", ["-z", String(size), String(size), iconSource, "--out", path.join(iconset, filename)], { stdio: "ignore" });
  }
  run("iconutil", ["-c", "icns", iconset, "-o", path.join(contents, "Resources", "KONOCAM.icns")]);
  fs.rmSync(iconset, { recursive: true, force: true });
}

function directorySize(directory) {
  let total = 0;
  for (const entry of fs.readdirSync(directory, { withFileTypes: true })) {
    const location = path.join(directory, entry.name);
    total += entry.isDirectory() ? directorySize(location) : fs.statSync(location).size;
  }
  return total;
}
