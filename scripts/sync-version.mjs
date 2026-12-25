#!/usr/bin/env node
/**
 * Keeps ZELVO Web/iOS PWA version in sync with Android app/build.gradle.kts versionName.
 * Run: node scripts/sync-version.mjs [optional-explicit-version]
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const gradlePath = path.join(root, 'app', 'build.gradle.kts');
const pkgPath = path.join(root, 'web', 'package.json');
const swPath = path.join(root, 'web', 'public', 'sw.js');
const fbPath = path.join(root, 'web', 'src', 'firebase.ts');

let version = process.argv[2]?.trim();
if (!version) {
  const gradle = fs.readFileSync(gradlePath, 'utf8');
  const match = gradle.match(/versionName\s*=\s*"([^"]+)"/);
  if (!match) {
    console.error('Could not find versionName in app/build.gradle.kts');
    process.exit(1);
  }
  version = match[1];
}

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

console.log(`Synced ZELVO Web/iOS PWA to version ${version}`);
