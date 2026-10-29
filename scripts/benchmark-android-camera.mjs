import fs from "node:fs";
import path from "node:path";
import { spawnSync, spawn, execFile } from "node:child_process";
import { promisify } from "node:util";
import { fileURLToPath } from "node:url";
import { summarizeResources } from "./analyze-android-resources.mjs";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const adb = process.env.ADB ?? "/opt/homebrew/share/android-commandlinetools/platform-tools/adb";
const serial = process.env.ANDROID_SERIAL;
if (!serial) throw new Error("Set ANDROID_SERIAL to the test phone. The production app is never cleared or replaced.");
const repetitions = Number(process.env.KONO_BENCH_REPETITIONS ?? 3);
const testMethod = process.argv.includes("--lifecycle") ? "automatedLifecycleAndTransitions" : "automatedFullQualityCameraMatrix";
if (!Number.isInteger(repetitions) || repetitions < 1 || repetitions > 20) throw new Error("Repetitions must be 1..20");
const output = path.join(root, "output", "performance", new Date().toISOString().replaceAll(":", "-"));
fs.mkdirSync(output, { recursive: true });
function run(command, args, options = {}) {
  const result = spawnSync(command, args, { cwd: root, encoding: "utf8", maxBuffer: 32 * 1024 * 1024, ...options });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error(`${command} failed: ${result.stderr ?? ""}\n${result.stdout ?? ""}`);
  return result.stdout;
}
const device = (...args) => run(adb, ["-s", serial, ...args]);
if (!process.argv.includes("--skip-build")) {
  run("npm", ["run", "android:copy"], { stdio: "inherit" });
  run(process.execPath, ["scripts/run-android-gradle.mjs", ":app:assembleDebug", ":app:assembleDebugAndroidTest"], { stdio: "inherit" });
}
device("install", "-r", "android/app/build/outputs/apk/debug/app-debug.apk");
device("install", "-r", "android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk");
device("shell", "pm", "grant", "com.konocam.app.debug", "android.permission.CAMERA");
fs.writeFileSync(path.join(output, "device-before.txt"), device("shell", "dumpsys", "battery") + device("shell", "dumpsys", "thermalservice"));
console.log(`Running ${testMethod}. Keep the phone unlocked; do not touch it.`);
// No pm clear, shared-gallery seeding, exported receiver, or production automation hook.
const exec = promisify(execFile);
const resources = [];
const shell = async (...args) => {
  try { return (await exec(adb, ["-s", serial, "shell", ...args], { timeout: 10000, maxBuffer: 4 * 1024 * 1024 })).stdout; }
  catch (error) { return `UNAVAILABLE: ${error.message}`; }
};
const instrument = spawn(adb, ["-s", serial, "shell", "am", "instrument", "-w", "-r",
  "-e", "class", `com.konocam.app.KonoPerformanceInstrumentedTest#${testMethod}`, "-e", "repetitions", String(repetitions),
  "com.konocam.app.debug.test/androidx.test.runner.AndroidJUnitRunner"]);
let instrumentOutput = "";
instrument.stdout.on("data", data => { instrumentOutput += data; });
instrument.stderr.on("data", data => { instrumentOutput += data; });
let stopped = false;
const completion = new Promise((resolve, reject) => {
  instrument.on("error", reject);
  instrument.on("close", code => { stopped = true; resolve(code); });
});
const deadline = setTimeout(() => instrument.kill("SIGTERM"), 15 * 60 * 1000);
const monitor = (async () => {
  while (!stopped) {
    const row = { at: new Date().toISOString() };
    row.processes = await shell("ps", "-A", "-o", "PID,UID,NAME");
    const pid = (await shell("pidof", "com.konocam.app.debug")).trim().split(/\s+/)[0];
    if (/^\d+$/.test(pid)) {
      row.pid = Number(pid);
      row.cpu = await shell("top", "-b", "-n", "1", "-p", pid);
      row.memory = await shell("dumpsys", "meminfo", "com.konocam.app.debug");
    }
    row.gpu = await shell("dumpsys", "gpu");
    row.gpuFrequency = await shell("cat", "/sys/class/devfreq/13000000.mali/cur_freq");
    resources.push(row);
    fs.writeFileSync(path.join(output, "resources.json"), JSON.stringify(resources, null, 2));
    await new Promise(resolve => setTimeout(resolve, 2000));
  }
})();
const exitCode = await completion;
clearTimeout(deadline);
await monitor;
fs.writeFileSync(path.join(output, "instrumentation.txt"), instrumentOutput);
fs.writeFileSync(path.join(output, "resource-summary.json"), JSON.stringify(summarizeResources(resources), null, 2));
fs.writeFileSync(path.join(output, "framestats.txt"), device("shell", "dumpsys", "gfxinfo", "com.konocam.app.debug", "framestats"));
device("pull", "/sdcard/Android/data/com.konocam.app.debug/files/kono-performance.json", path.join(output, "samples.json"));
fs.writeFileSync(path.join(output, "device-after.txt"), device("shell", "dumpsys", "battery") + device("shell", "dumpsys", "thermalservice"));
const report = JSON.parse(fs.readFileSync(path.join(output, "samples.json"), "utf8"));
const percentile = (values, p) => values[Math.max(0, Math.ceil(values.length * p) - 1)];
const summary = [];
for (const mode of [...new Set(report.samples.map(sample => sample.mode))]) {
  const rows = report.samples.filter(sample => sample.mode === mode);
  for (const metric of ["readyMs", "feedbackMs", "jpegMs", "processingMs", "normalizeMs", "jpegDecodeMs", "transformMs", "gpuAndLutMs", "overlayMs", "encodeAndOtherMs", "totalMs", "pssKb", "openMs", "returnMs", "maxGapMs", "over34ms", "over50ms", "backgroundCpuMs"]) {
    const values = rows.map(row => row[metric]).filter(value => Number.isFinite(value) && value >= 0).sort((a, b) => a - b);
    if (!values.length) continue;
    summary.push({ mode, metric, n: values.length, mean: values.reduce((a, b) => a + b, 0) / values.length,
      median: percentile(values, 0.5), p95: percentile(values, 0.95), min: values[0], max: values.at(-1) });
  }
}
fs.writeFileSync(path.join(output, "summary.json"), JSON.stringify(summary, null, 2));
const lines = ["# Android Camera Performance", "", `Device: ${report.device}; Android SDK ${report.sdk}.`, "",
  "Isolated debug app: real full-quality CameraX JPEGs and production effects. No Photos, gallery, or cloud writes.",
  "Feedback timing includes UI-thread dispatch; it is not an exact sensor timestamp. Launches are activity recreations, not cold-process starts.",
  "Small sample p95 is usually the maximum; do not treat it as a population estimate.", "",
  "| Mode | Metric | N | Mean | Median | P95 | Min | Max |", "|---|---|---:|---:|---:|---:|---:|---:|"];
for (const row of summary) lines.push(`| ${row.mode} | ${row.metric} | ${row.n} | ${row.mean.toFixed(1)} | ${row.median} | ${row.p95} | ${row.min} | ${row.max} |`);
lines.push("", `Passed: ${report.passed}.`, report.error ?? "");
fs.writeFileSync(path.join(output, "REPORT.md"), lines.join("\n"));
console.log(lines.join("\n"));
console.log(`Results: ${output}`);
if (exitCode !== 0 || !report.passed || !instrumentOutput.includes("OK (")) process.exitCode = 1;
