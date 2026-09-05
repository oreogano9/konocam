import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const androidDir = path.join(rootDir, "android");
const propertiesPath = path.join(androidDir, "keystore.properties");
const keystoreDir = path.join(androidDir, "keystore");
const keystorePath = path.join(keystoreDir, "kono-cam-release.jks");
const outputDir = path.join(rootDir, "dist", "android");
const outputPath = path.join(outputDir, "KONO-CAM-Beta.apk");

function run(command, args, options = {}) {
  const result = spawnSync(command, args, {
    cwd: options.cwd ?? rootDir,
    env: { ...process.env, ...options.env },
    stdio: "inherit",
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    throw new Error(`${command} exited with status ${result.status}`);
  }
}

function findExecutable(name, candidates = []) {
  for (const candidate of candidates) {
    if (candidate && fs.existsSync(candidate)) return candidate;
  }
  const lookup = spawnSync("sh", ["-lc", `command -v ${name}`], { encoding: "utf8" });
  if (lookup.status === 0 && lookup.stdout.trim()) return lookup.stdout.trim();
  throw new Error(`Unable to find ${name}. Install the Android SDK and Java 17 or newer.`);
}

function findJavaHome() {
  const candidates = [
    process.env.JAVA_HOME,
    "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home",
    "/usr/local/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home",
  ].filter(Boolean);
  const systemLookup = spawnSync("/usr/libexec/java_home", ["-v", "21"], { encoding: "utf8" });
  if (systemLookup.status === 0 && systemLookup.stdout.trim()) {
    candidates.push(systemLookup.stdout.trim());
  }
  const javaHome = candidates.find((candidate) =>
    fs.existsSync(path.join(candidate, "bin", "javac"))
  );
  if (!javaHome) throw new Error("Java 21 is required. Install openjdk@21 and retry.");
  return javaHome;
}

function findApkSigner() {
  const sdkRoot = process.env.ANDROID_SDK_ROOT
    ?? process.env.ANDROID_HOME
    ?? "/opt/homebrew/share/android-commandlinetools";
  const buildToolsDir = path.join(sdkRoot, "build-tools");
  if (!fs.existsSync(buildToolsDir)) return findExecutable("apksigner");
  const versions = fs.readdirSync(buildToolsDir).sort((left, right) =>
    right.localeCompare(left, undefined, { numeric: true })
  );
  return findExecutable("apksigner", versions.map((version) =>
    path.join(buildToolsDir, version, "apksigner")
  ));
}

function parseProperties(contents) {
  return Object.fromEntries(contents
    .split(/\r?\n/u)
    .map((line) => line.trim())
    .filter((line) => line && !line.startsWith("#"))
    .map((line) => {
      const separator = line.indexOf("=");
      return [line.slice(0, separator), line.slice(separator + 1)];
    }));
}

function ensureReleaseKey(javaHome) {
  fs.mkdirSync(keystoreDir, { recursive: true, mode: 0o700 });
  if (fs.existsSync(propertiesPath)) {
    const properties = parseProperties(fs.readFileSync(propertiesPath, "utf8"));
    for (const key of ["storeFile", "storePassword", "keyAlias", "keyPassword"]) {
      if (!properties[key]) throw new Error(`Missing ${key} in ${propertiesPath}`);
    }
    const configuredPath = path.resolve(androidDir, properties.storeFile);
    if (!fs.existsSync(configuredPath)) {
      throw new Error(`Configured release keystore does not exist: ${configuredPath}`);
    }
    return false;
  }

  if (fs.existsSync(keystorePath)) {
    throw new Error(`Found ${keystorePath} without keystore.properties. Restore its matching properties backup instead of replacing the update key.`);
  }

  const password = crypto.randomBytes(32).toString("base64url");
  const keytool = findExecutable("keytool", [
    path.join(javaHome, "bin", "keytool"),
    "/usr/bin/keytool",
  ]);
  run(keytool, [
    "-genkeypair",
    "-keystore", keystorePath,
    "-storetype", "PKCS12",
    "-storepass", password,
    "-keypass", password,
    "-alias", "kono-cam",
    "-keyalg", "RSA",
    "-keysize", "4096",
    "-validity", "10000",
    "-dname", "CN=KONO CAM, OU=Android, O=KONO CAM, L=Rome, ST=Rome, C=IT",
  ]);
  fs.writeFileSync(propertiesPath, [
    "# Keep this file and the keystore private. Back up both to update existing installs.",
    "storeFile=keystore/kono-cam-release.jks",
    `storePassword=${password}`,
    "keyAlias=kono-cam",
    `keyPassword=${password}`,
    "",
  ].join("\n"), { mode: 0o600 });
  return true;
}

const javaHome = findJavaHome();
const createdKey = ensureReleaseKey(javaHome);
run("npm", ["run", "android:copy"]);
run("./gradlew", [":app:assembleRelease"], {
  cwd: androidDir,
  env: {
    JAVA_HOME: javaHome,
    PATH: `${path.join(javaHome, "bin")}:${process.env.PATH}`,
    KONO_REQUIRE_RELEASE_SIGNING: "1",
  },
});

const builtApk = path.join(androidDir, "app", "build", "outputs", "apk", "release", "app-release.apk");
if (!fs.existsSync(builtApk)) throw new Error(`Release APK was not produced at ${builtApk}`);
fs.mkdirSync(outputDir, { recursive: true });
fs.copyFileSync(builtApk, outputPath);
run(findApkSigner(), ["verify", "--verbose", "--print-certs", outputPath]);

const digest = crypto.createHash("sha256").update(fs.readFileSync(outputPath)).digest("hex");
console.log(`\nSigned APK: ${outputPath}`);
console.log(`SHA-256: ${digest}`);
console.log(`Release key: ${createdKey ? "created" : "reused"}`);
console.log("\nIMPORTANT: Back up these two private files together. Losing them prevents updates to installed copies:");
console.log(`- ${keystorePath}`);
console.log(`- ${propertiesPath}`);
