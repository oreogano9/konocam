import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const androidDir = path.join(rootDir, "android");

function findJavaHome() {
  const candidates = [
    process.env.JAVA_HOME,
    "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home",
    "/usr/local/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home",
  ].filter(Boolean);
  if (process.platform === "darwin") {
    const lookup = spawnSync("/usr/libexec/java_home", ["-v", "21"], { encoding: "utf8" });
    if (lookup.status === 0 && lookup.stdout.trim()) candidates.push(lookup.stdout.trim());
  }
  const javaHome = candidates.find((candidate) =>
    fs.existsSync(path.join(candidate, "bin", process.platform === "win32" ? "javac.exe" : "javac"))
  );
  if (!javaHome) throw new Error("Java 21 is required. Install it or set JAVA_HOME to a Java 21 JDK.");
  return javaHome;
}

const tasks = process.argv.slice(2);
if (!tasks.length) throw new Error("Pass at least one Gradle task.");

const javaHome = findJavaHome();
const gradleCommand = process.platform === "win32" ? "gradlew.bat" : "./gradlew";
const separator = process.platform === "win32" ? ";" : ":";
const result = spawnSync(gradleCommand, tasks, {
  cwd: androidDir,
  env: {
    ...process.env,
    JAVA_HOME: javaHome,
    PATH: `${path.join(javaHome, "bin")}${separator}${process.env.PATH ?? ""}`,
  },
  stdio: "inherit",
});

if (result.error) throw result.error;
if (result.status !== 0) process.exit(result.status ?? 1);
