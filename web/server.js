import express from 'express';
import compression from 'compression';
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const distDir = path.join(__dirname, 'dist');
const pkgPath = path.join(__dirname, 'package.json');
const releaseMetaPath = path.join(__dirname, 'release-meta.json');

let appVersion = '1.10.0';
try {
  const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'));
  if (pkg?.version) appVersion = String(pkg.version);
} catch {
  // fallback
}

let androidRelease = {
  app: 'ZELVO',
  version: appVersion,
  versionCode: 17,
  apkUrl: `https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v${appVersion}/ZELVO.apk`,
  latestApkUrl: 'https://github.com/hashanbuddika1219-droid/LankaPOS/releases/latest/download/ZELVO.apk',
  releasePageUrl: `https://github.com/hashanbuddika1219-droid/LankaPOS/releases/tag/v${appVersion}`,
  notes: '100% Data-Safe ZELVO update with automatic pre-update backup and cloud sync.',
};
let androidAdminRelease = null;
try {
  const raw = JSON.parse(fs.readFileSync(releaseMetaPath, 'utf8'));
  if (raw?.version) {
    const { adminRelease, ...publicMeta } = raw;
    androidRelease = { ...androidRelease, ...publicMeta };
    if (adminRelease?.version) {
      androidAdminRelease = { ...androidRelease, ...adminRelease };
    }
  }
} catch {
  // fallback
}

const app = express();
app.disable('x-powered-by');
app.use(compression());

// Production HTTP security headers
app.use((_req, res, next) => {
  res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('Permissions-Policy', 'camera=(self), microphone=(), geolocation=()');
  next();
});

// Never cache version endpoints or service worker so iOS/Desktop/Android users detect updates immediately!
app.get('/api/version', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate');
  res.json({
    version: appVersion,
    adminVersion: androidAdminRelease?.version || appVersion,
    erpVersion: androidAdminRelease?.version || appVersion,
    app: 'ZELVO',
    versionCode: androidRelease.versionCode,
    erpVersionCode: androidAdminRelease?.versionCode || androidRelease.versionCode,
  });
});

// Zero-rate-limit Public Android Auto-Update manifest (handles 100-10,000+ Sri Lankan shops behind mobile CGNAT!)
app.get('/api/android-release', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate');
  res.json(androidRelease);
});

// Dedicated Super-Admin & Manufacturing-ERP Android Auto-Update manifest
app.get('/api/android-release-admin', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate');
  res.json(androidAdminRelease || androidRelease);
});
app.get('/api/android-release-erp', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate');
  res.json(androidAdminRelease || androidRelease);
});

// Permanent single link for new shops to always download the latest verified public BILLQIVA Android APK
app.get('/download', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate');
  res.redirect(302, androidRelease.latestApkUrl);
});

// Direct download link for the Super-Admin-only APK build
app.get('/download-admin', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate');
  const target = androidAdminRelease?.apkUrl || androidRelease.latestApkUrl;
  res.redirect(302, target);
});

app.get('/sw.js', (_req, res) => {
  res.setHeader('Cache-Control', 'no-store, no-cache, must-revalidate');
  res.setHeader('Service-Worker-Allowed', '/');
  res.sendFile(path.join(distDir, 'sw.js'));
});

app.use(
  express.static(distDir, {
    maxAge: '7d',
    setHeaders: (res, filePath) => {
      if (filePath.endsWith('.html') || filePath.endsWith('manifest.webmanifest')) {
        res.setHeader('Cache-Control', 'no-cache');
      }
    },
  })
);

app.get('*', (_req, res) => {
  res.setHeader('Cache-Control', 'no-cache');
  res.sendFile(path.join(distDir, 'index.html'));
});

const port = Number(process.env.PORT) || 8080;
const host = process.env.K_SERVICE ? '0.0.0.0' : '127.0.0.1';

app.listen(port, host, () => {
  console.log(`ZELVO Web POS v${appVersion} listening at http://localhost:${port}`);
});
