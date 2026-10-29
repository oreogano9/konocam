import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const apk = path.join(root, "dist/android/KONO-CAM-Beta.apk");
const output = path.join(root, "dist/android/latest.json");
const gradle = fs.readFileSync(path.join(root, "android/app/build.gradle"), "utf8");
const versionCode = Number(gradle.match(/versionCode\s+(\d+)/)?.[1]);
const versionName = gradle.match(/versionName\s+"([^"]+)"/)?.[1];
if (!versionCode || !versionName || !fs.existsSync(apk)) throw new Error("Build the release APK first");
const release = {
  schemaVersion: 1,
  packageName: "com.konocam.app",
  versionCode, versionName,
  sha256: crypto.createHash("sha256").update(fs.readFileSync(apk)).digest("hex"),
  size: fs.statSync(apk).size,
  publishedAt: new Date().toISOString(),
};
fs.writeFileSync(output, JSON.stringify(release, null, 2) + "\n");
if (!process.argv.includes("--publish")) {
  console.log(`Prepared ${output}; use --publish to upload the fixed latest APK and manifest.`);
} else {
  const bucket = "konrad-photo-portfolio-082237395700-eu-west-3-an";
  const prefix = "albums/KONO CAM/_updates/";
  for (const [file, key, type] of [
    [apk, "latest.apk", "application/vnd.android.package-archive"],
    [output, "latest.json", "application/json"],
  ]) {
    const result = spawnSync("/opt/homebrew/bin/aws", [
      "--profile", process.env.KONO_AWS_PROFILE ?? "codex-album-uploader",
      "s3api", "put-object", "--bucket", bucket, "--key", prefix + key,
      "--body", file, "--content-type", type, "--cache-control", "no-cache",
      "--region", "eu-west-3",
    ], { stdio: "inherit" });
    if (result.status !== 0) throw new Error(`Publishing ${key} failed; no later objects published`);
  }
  console.log(`Published ${versionName} (${versionCode}) to the private AWS update prefix.`);
}
