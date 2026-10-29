import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';

export const UPDATE_REPO = 'oreogano9/kono-updates';
export function releaseManifest(channel, gradle, bytes) {
  if (!['stable', 'beta'].includes(channel)) throw new Error('Choose --channel stable or --channel beta');
  const versionCode = Number(gradle.match(/versionCode\s+(\d+)/)?.[1]);
  const versionName = gradle.match(/versionName\s+"([^"]+)"/)?.[1];
  if (!versionCode || !versionName || !bytes.length) throw new Error('Build the signed release APK first');
  return {schemaVersion: 1, packageName: 'com.konocam.app', channel, versionCode, versionName,
    sha256: crypto.createHash('sha256').update(bytes).digest('hex'), size: bytes.length, publishedAt: new Date().toISOString()};
}
function gh(args, allowMissing = false) {
  const result = spawnSync('gh', args, {encoding: 'utf8'});
  if (result.status !== 0 && !allowMissing) throw new Error(`GitHub command failed: ${result.stderr?.slice(0, 500)}`);
  return result;
}
export function publish(args) {
  const channel = args[args.indexOf('--channel') + 1];
  const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
  const source = path.join(root, 'dist/android/KONO-CAM-Beta.apk');
  const bytes = fs.readFileSync(source);
  const manifest = releaseManifest(channel, fs.readFileSync(path.join(root, 'android/app/build.gradle'), 'utf8'), bytes);
  const tools = path.join(process.env.ANDROID_SDK_ROOT || process.env.ANDROID_HOME || '/opt/homebrew/share/android-commandlinetools', 'build-tools');
  const sdk = fs.readdirSync(tools).sort((a, b) => b.localeCompare(a, undefined, {numeric: true}))
    .map(version => path.join(tools, version)).find(dir => fs.existsSync(path.join(dir, 'aapt')) && fs.existsSync(path.join(dir, 'apksigner')));
  if (!sdk) throw new Error('Android build tools are required to verify the release APK');
  const badging = spawnSync(path.join(sdk, 'aapt'), ['dump', 'badging', source], {encoding: 'utf8'});
  const header = badging.stdout?.split('\n')[0] || '';
  if (badging.status !== 0 || !header.includes(`name='${manifest.packageName}'`)
    || !header.includes(`versionCode='${manifest.versionCode}'`) || !header.includes(`versionName='${manifest.versionName}'`)) throw new Error('APK does not match current version; build the signed release first');
  if (spawnSync(path.join(sdk, 'apksigner'), ['verify', source], {encoding: 'utf8'}).status !== 0) throw new Error('APK signature is invalid');
  const directory = path.join(root, 'dist/github', channel);
  fs.mkdirSync(directory, {recursive: true});
  const apk = path.join(directory, 'KONO.apk'), json = path.join(directory, 'latest.json');
  fs.copyFileSync(source, apk);
  fs.writeFileSync(json, JSON.stringify(manifest, null, 2) + '\n');
  if (!args.includes('--publish')) { console.log(`Prepared ${channel}: ${directory}`); return; }
  const repo = JSON.parse(gh(['api', `repos/${UPDATE_REPO}`]).stdout);
  if (repo.private !== false) throw new Error('KONO update repository must be public for anonymous updates');
  const readmeCheck = gh(['api', `repos/${UPDATE_REPO}/contents/README.md`], true);
  if (readmeCheck.status !== 0 && /404/.test(readmeCheck.stderr || '')) {
    const readme = '# KONO CAM updates\n\nPublic signed APK distribution only. Stable is the default; enable beta updates in Advanced settings to opt in. No account or code is needed to download.\n\nNo application source, photos, credentials or signing keys are stored in this repository.\n';
    gh(['api', `repos/${UPDATE_REPO}/contents/README.md`, '--method', 'PUT', '-f', 'message=Initialize updates-only release repository', '-f', `content=${Buffer.from(readme).toString('base64')}`]);
  } else if (readmeCheck.status !== 0) throw new Error('Cannot initialize release repository');
  const existing = gh(['release', 'view', channel, '--repo', UPDATE_REPO, '--json', 'id'], true);
  if (existing.status !== 0) {
    if (!/not found|404/i.test(existing.stderr || '')) throw new Error('Cannot check existing GitHub channel');
    gh(['release', 'create', channel, '--repo', UPDATE_REPO, '--target', repo.default_branch || 'main', '--draft', '--title', `KONO ${channel}`, '--notes', 'Signed KONO builds.']);
  } else gh(['release', 'edit', channel, '--repo', UPDATE_REPO, '--draft=true']);
  // Hide the release until both matching assets are present.
  gh(['release', 'upload', channel, apk, json, '--repo', UPDATE_REPO, '--clobber']);
  gh(['release', 'edit', channel, '--repo', UPDATE_REPO, '--draft=false', `--prerelease=${channel === 'beta'}`, `--latest=${channel === 'stable'}`,
    '--title', `KONO ${channel} - ${manifest.versionName}`, '--notes', `Signed ${manifest.versionName} (code ${manifest.versionCode}).\nSHA-256: ${manifest.sha256}\nNo AWS/GitHub credentials or favorites are bundled.`]);
  const remote = JSON.parse(gh(['api', `repos/${UPDATE_REPO}/releases/tags/${channel}`]).stdout);
  const asset = remote.assets.find(item => item.name === 'KONO.apk');
  if (!asset || asset.size !== bytes.length || (asset.digest && asset.digest !== `sha256:${manifest.sha256}`)) throw new Error('Published APK verification failed');
  console.log(`Published and verified public ${channel}: ${remote.html_url}`);
}
if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) publish(process.argv.slice(2));
