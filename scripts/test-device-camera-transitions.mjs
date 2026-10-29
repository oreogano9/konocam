import { execFile, spawn } from "node:child_process";
import { promisify } from "node:util";
import { mkdir, writeFile } from "node:fs/promises";
import { join } from "node:path";

const serial = process.argv[2];
if (!serial) throw new Error("Provide the Jelly Star ADB serial; leave the phone sideways on its camera page.");
const adb = process.env.ADB ?? "/opt/homebrew/share/android-commandlinetools/platform-tools/adb";
const output = process.argv[3] ?? "/tmp/kono-transition-check";
const execute = promisify(execFile);
const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
const run = (...args) => execute(adb, ["-s", serial, ...args], { timeout: 12000, maxBuffer: 8 * 1024 * 1024 });
await mkdir(output, { recursive: true });
async function screenshot(name) {
  const { stdout } = await execute(adb, ["-s", serial, "exec-out", "screencap", "-p"],
    { encoding: "buffer", timeout: 12000, maxBuffer: 8 * 1024 * 1024 });
  await writeFile(join(output, name + ".png"), stdout);
  return { width: stdout.readUInt32BE(16), height: stdout.readUInt32BE(20) };
}
async function awaitLayout(name, landscape) {
  const deadline = Date.now() + 4000;
  let size;
  do {
    size = await screenshot(name);
    if ((size.width > size.height) === landscape) {
      await wait(150);
      return screenshot(name);
    }
    await wait(100);
  } while (Date.now() < deadline);
  throw new Error(`Layout did not settle for ${name}: ${JSON.stringify(size)}`);
}
const initial = await screenshot("initial");
if (initial.width !== 480 || initial.height !== 854) throw new Error("This test expects the Jelly Star portrait camera viewport.");
const remoteVideo = "/sdcard/kono-transition-check.mp4";
const recorder = spawn(adb, ["-s", serial, "shell", "screenrecord", "--time-limit", "35", remoteVideo], { stdio: "ignore" });
const recordingFinished = new Promise(resolve => recorder.on("close", resolve));
const results = [];
try {
  for (let cycle = 0; cycle < 4; cycle++) {
    if (cycle === 2) {
      await run("shell", "input", "swipe", "235", "390", "235", "390", "650");
      await wait(250);
    }
    await run("shell", "input", "swipe", "235", "480", "235", "90", "200");
    await wait(cycle % 2 ? 3600 : 700);
    const gallery = await awaitLayout(`cycle-${cycle}-gallery`, true);
    if (gallery.width <= gallery.height) throw new Error("Gallery did not settle landscape; keep the physical phone sideways.");
    await run("shell", "input", "tap", "90", "195");
    await wait(1000);
    const camera = await awaitLayout(`cycle-${cycle}-camera`, false);
    if (camera.width >= camera.height) throw new Error("Camera did not return to portrait layout.");
    results.push({ cycle, path: cycle % 2 ? "cold" : "warm", gallery, camera });
    console.log(JSON.stringify(results.at(-1)));
  }
} finally {
  await recordingFinished;
  await run("pull", remoteVideo, join(output, "transitions.mp4"));
  const { stdout } = await run("shell", "logcat", "-d", "-v", "time", "-s", "KonoOrientation");
  await writeFile(join(output, "orientation.log"), stdout);
  await writeFile(join(output, "results.json"), JSON.stringify(results, null, 2));
}
console.log(`Transition evidence saved to ${output}`);
