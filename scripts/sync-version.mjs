#!/usr/bin/env node
/**
 * Keeps ZELVO Web/iOS PWA and Android Auto-Update release manifest in sync with
 * Android app/build.gradle.kts (`versionName` & `versionCode`).
 * Run: node scripts/sync-version.mjs [optional-explicit-version] [optional-release-notes]
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const gradlePath = path.join(root, 'app', 'build.gradle.kts');
const pkgPath = path.join(root, 'web', 'package.json');
const swPath = path.join(root, 'web', 'public', 'sw.js');
const fbPath = path.join(root, 'web', 'src', 'firebase.ts');
const releaseMetaPath = path.join(root, 'web', 'release-meta.json');

const gradle = fs.readFileSync(gradlePath, 'utf8');
let version = process.argv[2]?.trim();
if (!version) {
  const match = gradle.match(/versionName\s*=\s*"([^"]+)"/);
  if (!match) {
    console.error('Could not find versionName in app/build.gradle.kts');
    process.exit(1);
  }
  version = match[1];
}

const codeMatch = gradle.match(/versionCode\s*=\s*(\d+)/);
const versionCode = codeMatch ? Number(codeMatch[1]) : 1;

let existingNotes = '';
try {
  const prev = JSON.parse(fs.readFileSync(releaseMetaPath, 'utf8'));
  if (prev?.notes) existingNotes = String(prev.notes);
} catch {
  // first run
}
const notes =
  process.argv[3]?.trim() ||
  existingNotes ||
  'Performance, receipt & stability improvements with 100% Data-Safe in-app updates.';

// 1. web/package.json
const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'));
pkg.version = version;
fs.writeFileSync(pkgPath, JSON.stringify(pkg, null, 2) + '\n');

// 2. web/public/sw.js
const sw = fs
  .readFileSync(swPath, 'utf8')
  .replace(/const CACHE_NAME = 'zelvo-pos-v[^']+';/, `const CACHE_NAME = 'zelvo-pos-v${version}';`);
fs.writeFileSync(swPath, sw);

// 3. web/src/firebase.ts
const fb = fs
  .readFileSync(fbPath, 'utf8')
  .replace(/export const APP_VERSION = '[^']+';/, `export const APP_VERSION = '${version}';`);
fs.writeFileSync(fbPath, fb);

// 4. web/release-meta.json (served by Cloud Run /api/android-release for zero-rate-limit 100+ shop auto-updates!)
const meta = {
  app: 'ZELVO',
  version,
  versionCode,
  apkUrl: `https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v${version}/ZELVO.apk`,
  latestApkUrl: 'https://github.com/hashanbuddika1219-droid/LankaPOS/releases/latest/download/ZELVO.apk',
  releasePageUrl: `https://github.com/hashanbuddika1219-droid/LankaPOS/releases/tag/v${version}`,
  notes,
};
fs.writeFileSync(releaseMetaPath, JSON.stringify(meta, null, 2) + '\n');

console.log(`Synced ZELVO Web/iOS PWA & Android Release Manifest to v${version} (code ${versionCode})`);
