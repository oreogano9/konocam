import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

export function parseResource(row) {
  const cpuLine = row.cpu?.split("\n").find(line => line.trim().startsWith(`${row.pid} `));
  const uidLine = row.processes?.split("\n").find(line => line.trim().startsWith(`${row.pid} `));
  const uid = uidLine ? Number(uidLine.trim().split(/\s+/)[1]) : null;
  const gpuLine = row.gpu?.split("\n").find(line => new RegExp(`^0 ${uid} \\d+ \\d+$`).test(line.trim()));
  const pss = row.memory?.match(/TOTAL PSS:\s+(\d+)/)?.[1];
  const graphics = row.memory?.match(/Graphics:\s+(\d+)/)?.[1];
  const gpuBytes = row.gpu?.match(new RegExp(`Proc ${row.pid} total: (\\d+)`))?.[1];
  return { at: row.at, pid: row.pid, uid, cpuPercentOneCore: cpuLine ? Number(cpuLine.trim().split(/\s+/)[8]) : null,
    pssMiB: pss ? Number(pss) / 1024 : null, graphicsMiB: graphics ? Number(graphics) / 1024 : null,
    gpuMiB: gpuBytes ? Number(gpuBytes) / 1048576 : null,
    gpuActiveNs: gpuLine ? Number(gpuLine.trim().split(/\s+/)[2]) : null };
}

export function summarizeResources(rows) {
  const parsed = rows.map(parseResource);
  const summary = { samples: rows.length, metrics: {}, gpuAccountedActiveMs: 0,
    gpuFrequencyAvailable: rows.some(row => /^\d+\s*$/.test(row.gpuFrequency ?? "")) };
  for (const metric of ["cpuPercentOneCore", "pssMiB", "graphicsMiB", "gpuMiB"]) {
    const values = parsed.map(row => row[metric]).filter(Number.isFinite).sort((a, b) => a - b);
    if (values.length) summary.metrics[metric] = { n: values.length, min: values[0], max: values.at(-1),
      median: values[Math.floor((values.length - 1) / 2)], mean: values.reduce((a, b) => a + b, 0) / values.length };
  }
  for (let i = 1; i < parsed.length; i++) {
    const previous = parsed[i - 1], current = parsed[i];
    if (current.uid === previous.uid && Number.isFinite(current.gpuActiveNs) && Number.isFinite(previous.gpuActiveNs)) {
      summary.gpuAccountedActiveMs += Math.max(0, current.gpuActiveNs - previous.gpuActiveNs) / 1e6;
    }
  }
  summary.notes = ["CPU: 100% means one fully occupied core, not the whole 8-core phone.",
    "PSS includes proportionally shared pages; RSS and allocated heap are different quantities.",
    "GPU active time is Android per-UID work accounting, not shader-only duration or reliable whole-GPU utilization.",
    "Main-process CPU/PSS exclude isolated WebView renderer and camera-service processes.",
    "Periodic ADB/top/meminfo sampling adds overhead. Compare changes under the same conditions."];
  return summary;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url) && process.argv[2]) {
  const directory = path.resolve(process.argv[2]);
  const summary = summarizeResources(JSON.parse(fs.readFileSync(path.join(directory, "resources.json"), "utf8")));
  fs.writeFileSync(path.join(directory, "resource-summary.json"), JSON.stringify(summary, null, 2));
  console.log(JSON.stringify(summary, null, 2));
}
