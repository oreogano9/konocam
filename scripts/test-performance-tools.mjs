import assert from "node:assert/strict";
import { test } from "node:test";
import { parseResource, summarizeResources } from "./analyze-android-resources.mjs";

const sample = {
  at: "2026-10-01T00:00:00Z", pid: 123,
  processes: "123 10013 com.konocam.app.debug",
  cpu: "123 u0_a13 10 -10 42G 677M 426M R 213 8.7 0:39 app",
  memory: "TOTAL PSS: 204800\n Graphics: 102400",
  gpu: "Proc 123 total: 104857600\n0 10013 10000000 20000000",
};
test("resource parser preserves multicore CPU and distinguishes memory units", () => {
  const parsed = parseResource(sample);
  assert.equal(parsed.cpuPercentOneCore, 213);
  assert.equal(parsed.pssMiB, 200);
  assert.equal(parsed.graphicsMiB, 100);
  assert.equal(parsed.gpuMiB, 100);
});
test("GPU accounting uses deltas for the target UID only", () => {
  const later = { ...sample, gpu: sample.gpu.replace("10000000 20000000", "12000000 20000000") };
  assert.equal(summarizeResources([sample, later]).gpuAccountedActiveMs, 2);
  assert.equal(summarizeResources([sample, { ...later, processes: "123 10014 other" }]).gpuAccountedActiveMs, 0);
});
test("unavailable counters are not reported as zero usage", () => {
  assert.equal(parseResource({}).pssMiB, null);
  assert.deepEqual(summarizeResources([{}]).metrics, {});
  assert.equal(summarizeResources([{}]).gpuFrequencyAvailable, false);
});
