package com.lankapos.app.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.lankapos.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Metadata for an available ZELVO Android update.
 */
data class AppUpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val releasePageUrl: String,
    val releaseNotes: String,
    val apkSizeBytes: Long = 0L,
    val isMandatory: Boolean = false,
    val patchUrl: String = "",
    val patchSizeBytes: Long = 0L,
    val fullApkSizeBytes: Long = 0L,
    val selectedAbi: String = "universal",
    val expectedApkSha256: String = ""
) {
    val isDeltaPatch: Boolean get() = patchUrl.isNotBlank() && patchSizeBytes > 0L
    val effectiveDownloadBytes: Long get() = if (isDeltaPatch) patchSizeBytes else apkSizeBytes
    val savedBytes: Long get() = if (isDeltaPatch && fullApkSizeBytes > patchSizeBytes) fullApkSizeBytes - patchSizeBytes else 0L
}

/**
 * Pure, JVM-testable version comparison and release payload parser for ZELVO Auto-Update.
 */
object AppUpdateUtils {
    /** Validates that an update or manifest URL uses strict HTTPS (blocks HTTP downgrade / MITM). */
    fun isHttpsUrl(urlStr: String): Boolean = runCatching {
        URL(urlStr.trim()).protocol.equals("https", ignoreCase = true)
    }.getOrDefault(false)

    /** Constant-time-safe SHA-256 hex digest comparison (returns true if expected is blank or exact match). */
    fun matchesExpectedSha256(actualSha256: String?, expectedSha256: String?): Boolean {
        val exp = expectedSha256?.trim()?.lowercase().orEmpty()
        if (exp.isBlank()) return true
        val act = actualSha256?.trim()?.lowercase().orEmpty()
        if (act.length != 64 || exp.length != 64) return false
        return MessageDigest.isEqual(act.toByteArray(Charsets.UTF_8), exp.toByteArray(Charsets.UTF_8))
    }

    /**
     * Compares two semantic version strings (e.g. "1.9.2" vs "1.10.0", tolerating leading "v" and suffixes).
     * Returns negative if a < b, 0 if equal, positive if a > b.
     */
    fun compareVersions(a: String, b: String): Int {
        val pa = parseSemverParts(a)
        val pb = parseSemverParts(b)
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun parseSemverParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore("-").substringBefore("+").trim()
        if (cleaned.isBlank()) return emptyList()
        return cleaned.split(".").map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    /** Returns true when currentVersion is strictly older than minRequiredVersion. */
    fun isBelowMinimumVersion(currentVersion: String, minRequiredVersion: String): Boolean {
        val min = minRequiredVersion.trim()
        if (min.isBlank()) return false
        return compareVersions(currentVersion, min) < 0
    }

    /**
     * Returns true ONLY if candidate is strictly newer than the installed app
     * (never offers same version or downgrade).
     */
    fun isNewerRelease(
        currentVersionName: String,
        currentVersionCode: Int,
        candidateVersionName: String,
        candidateVersionCode: Int
    ): Boolean {
        if (candidateVersionCode > 0 && candidateVersionCode > currentVersionCode) return true
        if (candidateVersionCode > 0 && candidateVersionCode < currentVersionCode) return false
        return compareVersions(candidateVersionName, currentVersionName) > 0
    }

    /** Parses the primary Cloud Run `/api/android-release` JSON payload. */
    fun parseCloudRunReleaseJson(rawJson: String): AppUpdateInfo? = runCatching {
        val obj = JSONObject(rawJson)
        val ver = obj.optString("version").trim().removePrefix("v").removePrefix("V")
        if (ver.isBlank()) return null
        val code = obj.optInt("versionCode", 0)
        val apkUrl = obj.optString("apkUrl").trim()
            .ifBlank { obj.optString("latestApkUrl").trim() }
            .ifBlank { "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v$ver/ZELVO.apk" }
        val pageUrl = obj.optString("releasePageUrl").trim()
            .ifBlank { "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/tag/v$ver" }
        val notes = obj.optString("notes").trim()
        val size = obj.optLong("apkSizeBytes", 0L).coerceAtLeast(0L)
        AppUpdateInfo(
            versionName = ver,
            versionCode = code,
            apkUrl = apkUrl,
            releasePageUrl = pageUrl,
            releaseNotes = notes,
            apkSizeBytes = size,
            fullApkSizeBytes = size
        )
    }.getOrNull()

    /**
     * Applies `zelvo-update-manifest.json` (uploaded to GitHub Releases) to select:
     * 1) A tiny binary delta patch (`.zpatch`) if [installedApkSha256] matches a published base hash
     * 2) Otherwise the smallest per-CPU Slim APK matching [supportedAbis] (`arm64-v8a` / `armeabi-v7a`)
     * 3) Otherwise the universal ARM APK fallback.
     */
    fun applySmartUpdateManifest(
        baseInfo: AppUpdateInfo,
        manifestJson: String,
        supportedAbis: List<String>,
        installedApkSha256: String?
    ): AppUpdateInfo = runCatching {
        val obj = JSONObject(manifestJson)
        val apksObj = obj.optJSONObject("apks")

        // Pick best matching Slim APK for this phone's CPU architecture
        var bestAbi = baseInfo.selectedAbi
        var bestApkUrl = baseInfo.apkUrl
        var bestApkSize = baseInfo.apkSizeBytes
        var bestApkSha = baseInfo.expectedApkSha256
        if (apksObj != null) {
            val preferredAbis = supportedAbis + "universal"
            for (abi in preferredAbis) {
                val entry = apksObj.optJSONObject(abi) ?: continue
                val url = entry.optString("url").trim()
                val size = entry.optLong("size", 0L).coerceAtLeast(0L)
                val sha = entry.optString("sha256").trim()
                if (url.isNotBlank()) {
                    bestAbi = abi
                    bestApkUrl = url
                    bestApkSize = size
                    if (sha.length == 64) bestApkSha = sha
                    break
                }
            }
        }

        // Check if an exact Smart Delta Patch exists for this phone's installed APK SHA-256
        var matchedPatchUrl = ""
        var matchedPatchSize = 0L
        var matchedTargetSize = bestApkSize
        var matchedTargetSha = bestApkSha
        if (!installedApkSha256.isNullOrBlank()) {
            val patchesArr = obj.optJSONArray("patches")
            if (patchesArr != null) {
                var smallestPatch = Long.MAX_VALUE
                for (i in 0 until patchesArr.length()) {
                    val p = patchesArr.optJSONObject(i) ?: continue
                    val pBase = p.optString("baseSha256").trim()
                    val pAbi = p.optString("abi").trim()
                    val pUrl = p.optString("patchUrl").trim()
                    val pSize = p.optLong("patchSize", 0L)
                    val pTargetSize = p.optLong("targetSize", 0L)
                    val pTargetSha = p.optString("targetSha256").trim()
                    val abiCompatible = pAbi == "universal" || pAbi in supportedAbis
                    if (abiCompatible && pBase.equals(installedApkSha256, ignoreCase = true) && pUrl.isNotBlank() && pSize in 1L until smallestPatch) {
                        smallestPatch = pSize
                        matchedPatchUrl = pUrl
                        matchedPatchSize = pSize
                        if (pTargetSize > 0L) matchedTargetSize = pTargetSize
                        if (pTargetSha.length == 64) matchedTargetSha = pTargetSha
                    }
                }
            }
        }

        baseInfo.copy(
            apkUrl = bestApkUrl,
            apkSizeBytes = bestApkSize,
            fullApkSizeBytes = if (matchedTargetSize > 0L) matchedTargetSize else bestApkSize,
            patchUrl = matchedPatchUrl,
            patchSizeBytes = matchedPatchSize,
            selectedAbi = bestAbi,
            expectedApkSha256 = matchedTargetSha
        )
    }.getOrDefault(baseInfo)

    /** Parses GitHub Releases `/releases/latest` JSON as a zero-maintenance fallback. */
    fun parseGitHubReleaseJson(rawJson: String): AppUpdateInfo? = runCatching {
        val obj = JSONObject(rawJson)
        if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) return null
        val tag = obj.optString("tag_name").trim()
        val ver = tag.removePrefix("v").removePrefix("V").trim()
        if (ver.isBlank()) return null

        var apkUrl = ""
        var apkSize = 0L
        val assets = obj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name")
                val dl = a.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
                    apkUrl = dl
                    apkSize = a.optLong("size", 0L).coerceAtLeast(0L)
                    if (name.equals("ZELVO.apk", ignoreCase = true)) break
                }
            }
        }
        if (apkUrl.isBlank()) return null
        val pageUrl = obj.optString("html_url").trim()
            .ifBlank { "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/tag/$tag" }
        val body = obj.optString("body").trim().take(600)
        AppUpdateInfo(
            versionName = ver,
            versionCode = 0,
            apkUrl = apkUrl,
            releasePageUrl = pageUrl,
            releaseNotes = body,
            apkSizeBytes = apkSize,
            fullApkSizeBytes = apkSize
        )
    }.getOrNull()
}

/**
 * ZELVO Zero-Data-Loss In-App Auto-Update Manager.
 *
 * Designed for 100–10,000+ Sri Lankan retail shops:
 * 1. Dual-source check: Primary Cloud Run endpoint (no GitHub IP rate limit behind carrier CGNAT)
 *    with automatic fallback to GitHub Releases API.
 * 2. Verifies APK URL is live before prompting (avoids 404 during CI build window).
 * 3. Streams APK to `cacheDir/updates/` (temporary `.part` file) with live progress, then atomically renames on completion.
 * 4. Cryptographically verifies package name, strictly higher versionCode, AND matching signing
 *    certificate SHA-256 BEFORE opening Android's Package Installer (guarantees seamless in-place
 *    upgrade with 100% preserved SQLite database, preferences, logos, and login session!).
 */
object AppUpdateManager {
    const val PERMANENT_DOWNLOAD_URL = "https://zelvo-pos-opsmiuckhq-as.a.run.app/download"
    private const val PRIMARY_MANIFEST_URL = "https://zelvo-pos-opsmiuckhq-as.a.run.app/api/android-release"
    private const val ADMIN_MANIFEST_URL = "https://zelvo-pos-opsmiuckhq-as.a.run.app/api/android-release-admin"
    private const val GITHUB_LATEST_API_URL = "https://api.github.com/repos/hashanbuddika1219-droid/LankaPOS/releases/latest"
    private const val FALLBACK_LATEST_APK_URL = "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/latest/download/ZELVO.apk"
    private const val ALLOWED_APK_HOST_1 = "github.com"
    private const val ALLOWED_APK_HOST_2 = "githubusercontent.com"
    private const val ALLOWED_APK_HOST_3 = "a.run.app"

    fun updatesDir(context: Context): File = File(context.cacheDir, "updates").apply { mkdirs() }

    /** Removes stale APK downloads once the app is already running an equal or newer version. */
    fun cleanupOldCachedApks(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, "updates")
            if (!dir.exists()) return
            dir.listFiles()?.forEach { f ->
                val isCurrentOrOlder = f.name.endsWith(".part") ||
                    f.name.contains("v${BuildConfig.VERSION_NAME}", ignoreCase = true) ||
                    (System.currentTimeMillis() - f.lastModified() > 3L * 24 * 60 * 60 * 1000L)
                if (isCurrentOrOlder) f.delete()
            }
        }
    }

    /**
     * Checks if a strictly newer ZELVO APK release is live and downloadable.
     * Also fetches `zelvo-update-manifest.json` (static release CDN, zero API rate limit) to pick:
     * 1) A tiny binary Delta Patch (`.zpatch`) matching the phone's installed APK SHA-256
     * 2) Otherwise the smallest per-CPU Slim APK (`arm64-v8a` / `armeabi-v7a`) for this phone.
     * When [isAdminChannel] is true (strictly Super Admin `hashanbuddika1219@gmail.com`), also checks
     * the private `/api/android-release-admin` channel so admin-only updates never reach regular shops.
     */
    suspend fun checkForUpdate(
        minRequiredVersion: String = "",
        context: Context? = null,
        isAdminChannel: Boolean = false
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val currentName = BuildConfig.VERSION_NAME
            val currentCode = BuildConfig.VERSION_CODE
            val forceRequired = AppUpdateUtils.isBelowMinimumVersion(currentName, minRequiredVersion)

            // 1. Try primary Cloud Run manifest (zero rate limits behind Sri Lankan mobile CGNAT!)
            var candidate = fetchUrlText(PRIMARY_MANIFEST_URL)?.let {
                AppUpdateUtils.parseCloudRunReleaseJson(it)
            }

            // 1b. Super-Admin-only update channel (exclusively for hashanbuddika1219@gmail.com)
            if (isAdminChannel) {
                val adminCandidate = fetchUrlText(ADMIN_MANIFEST_URL)?.let {
                    AppUpdateUtils.parseCloudRunReleaseJson(it)
                }
                if (adminCandidate != null && (
                        candidate == null ||
                        AppUpdateUtils.isNewerRelease(candidate.versionName, candidate.versionCode, adminCandidate.versionName, adminCandidate.versionCode)
                    )
                ) {
                    candidate = adminCandidate
                }
            }

            // 2. Fallback to GitHub Releases API if Cloud Run unreachable or older than minRequiredVersion
            if (candidate == null || !AppUpdateUtils.isNewerRelease(currentName, currentCode, candidate.versionName, candidate.versionCode)) {
                val gh = fetchUrlText(GITHUB_LATEST_API_URL)?.let {
                    AppUpdateUtils.parseGitHubReleaseJson(it)
                }
                if (gh != null && AppUpdateUtils.isNewerRelease(currentName, currentCode, gh.versionName, gh.versionCode)) {
                    candidate = gh
                }
            }

            // 3. If still no newer manifest found, check if Admin explicitly requires a higher minAppVersion
            if (candidate == null || !AppUpdateUtils.isNewerRelease(currentName, currentCode, candidate.versionName, candidate.versionCode)) {
                if (forceRequired) {
                    val targetVer = minRequiredVersion.trim().removePrefix("v").removePrefix("V")
                    return@runCatching AppUpdateInfo(
                        versionName = targetVer,
                        versionCode = currentCode + 1,
                        apkUrl = FALLBACK_LATEST_APK_URL,
                        releasePageUrl = "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/latest",
                        releaseNotes = "Admin requires BILLQIVA v$targetVer or newer for continued operation.",
                        isMandatory = true
                    )
                }
                return@runCatching null
            }

            // 4. Enrich with Smart Delta Patch & per-CPU Slim APK manifest from GitHub Release CDN
            val manifestUrl = "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v${candidate.versionName}/zelvo-update-manifest.json"
            val smartJson = fetchUrlTextFollowRedirects(manifestUrl)
            if (!smartJson.isNullOrBlank()) {
                val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
                val installedSha = context?.let { ctx ->
                    runCatching {
                        val src = File(ctx.applicationInfo.sourceDir)
                        if (src.exists() && src.canRead()) ZelvoDeltaPatch.sha256Hex(src) else null
                    }.getOrNull()
                }
                candidate = AppUpdateUtils.applySmartUpdateManifest(candidate, smartJson, abis, installedSha)
            }

            // 5. Verify target URL is actually live on GitHub (prevents 404 during CI build window!)
            val primaryCheckUrl = if (candidate.isDeltaPatch) candidate.patchUrl else candidate.apkUrl
            val headInfo = probeApkLive(primaryCheckUrl)
            if (!headInfo.first) {
                // If patch URL failed, check fallback Slim/Universal APK URL
                if (candidate.isDeltaPatch && probeApkLive(candidate.apkUrl).first) {
                    candidate = candidate.copy(patchUrl = "", patchSizeBytes = 0L)
                } else if (forceRequired && probeApkLive(FALLBACK_LATEST_APK_URL).first) {
                    candidate = candidate.copy(apkUrl = FALLBACK_LATEST_APK_URL, patchUrl = "", patchSizeBytes = 0L)
                } else {
                    return@runCatching null
                }
            } else if (!candidate.isDeltaPatch && candidate.apkSizeBytes <= 0L && headInfo.second > 0L) {
                candidate = candidate.copy(apkSizeBytes = headInfo.second, fullApkSizeBytes = headInfo.second)
            }

            candidate.copy(isMandatory = forceRequired)
        }
    }

    /**
     * Downloads (using Smart Delta Patch when available, with automatic Slim APK fallback)
     * and cryptographically verifies the ZELVO APK before installation.
     */
    suspend fun downloadAndVerifyApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeVer = info.versionName.replace(Regex("[^0-9A-Za-z._-]"), "_")
            val finalFile = File(updatesDir(context), "ZELVO-v$safeVer.apk")

            // Reuse already downloaded & verified APK (e.g., right after user grants Unknown Sources permission)
            if (finalFile.exists() && finalFile.length() > 1_000_000L) {
                if (verifyDownloadedApk(context, finalFile, info.expectedApkSha256).isSuccess) {
                    onProgress(finalFile.length(), finalFile.length())
                    return@runCatching finalFile
                } else {
                    finalFile.delete()
                }
            }

            val partFile = File(updatesDir(context), "ZELVO-v$safeVer.apk.part")
            if (partFile.exists()) partFile.delete()

            // Fast Path: Try Smart Delta Patch (downloads ONLY changed ~3-5 MB!)
            var patchedOk = false
            if (info.isDeltaPatch) {
                val baseApk = File(context.applicationInfo.sourceDir)
                val patchFile = File(updatesDir(context), "ZELVO-v$safeVer.zpatch.part")
                if (baseApk.exists() && baseApk.canRead()) {
                    val patchAttempt = runCatching {
                        if (patchFile.exists()) patchFile.delete()
                        streamDownloadToFile(info.patchUrl, info.patchSizeBytes, patchFile, onProgress)
                        ZelvoDeltaPatch.applyPatch(baseApk, patchFile, partFile).getOrThrow()
                        verifyDownloadedApk(context, partFile, info.expectedApkSha256).getOrThrow()
                    }
                    runCatching { patchFile.delete() }
                    if (patchAttempt.isSuccess) {
                        patchedOk = true
                    } else {
                        // Seamless fallback to full Slim APK if patch fails for any reason
                        runCatching { partFile.delete() }
                        onProgress(0L, info.apkSizeBytes)
                    }
                }
            }

            // Fallback / First-time Slim APK Path
            if (!patchedOk) {
                streamDownloadToFile(info.apkUrl, info.apkSizeBytes, partFile, onProgress)
                require(partFile.length() > 1_000_000L) {
                    partFile.delete()
                    "Downloaded APK is incomplete (${partFile.length()} bytes). Please retry on stable internet."
                }
                verifyDownloadedApk(context, partFile, info.expectedApkSha256).getOrElse { err ->
                    partFile.delete()
                    throw err
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            finalFile
        }
    }

    private fun streamDownloadToFile(
        url: String,
        expectedBytes: Long,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        val conn = openSafeConnection(url, maxRedirects = 6)
        try {
            val status = conn.responseCode
            require(status in 200..299) { "Download server returned HTTP $status. Please try again." }
            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: expectedBytes
            conn.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var downloaded = 0L
                    var lastEmitMs = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 120L) {
                            lastEmitMs = now
                            onProgress(downloaded, totalBytes)
                        }
                    }
                    output.flush()
                    onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchUrlTextFollowRedirects(urlStr: String): String? = runCatching {
        val conn = openSafeConnection(urlStr, maxRedirects = 6)
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /**
     * Fail-closed cryptographic verification:
     * 1. Valid Android APK archive
     * 2. Same packageName (`com.lankapos.app`)
     * 3. Strictly newer `versionCode` (never downgrades — preserves Room DB & user data!)
     * 4. Fail-closed signing certificate SHA-256 check (blocks unsigned/tampered APKs!)
     * 5. Optional exact APK file SHA-256 verification against published manifest
     */
    fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSha256: String = ""
    ): Result<PackageInfo> = runCatching {
        val pm = context.packageManager
        val archiveInfo = getArchiveInfoCompat(pm, apkFile.absolutePath)
            ?: error("Downloaded file is corrupted or not a valid Android APK.")

        require(archiveInfo.packageName == context.packageName) {
            "Security check failed: APK package (${archiveInfo.packageName}) does not match BILLQIVA."
        }

        val installedInfo = getInstalledInfoCompat(pm, context.packageName)
        val installedCode = if (installedInfo != null) {
            PackageInfoCompat.getLongVersionCode(installedInfo)
        } else {
            BuildConfig.VERSION_CODE.toLong()
        }
        val archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        require(archiveCode > installedCode) {
            "This update (code $archiveCode) is not newer than your installed BILLQIVA (code $installedCode)."
        }

        val installedCerts = extractCertSha256Set(installedInfo)
        val archiveCerts = extractCertSha256Set(archiveInfo)
        require(archiveCerts.isNotEmpty()) {
            "Security check failed: downloaded APK has no valid signing certificate. Update blocked."
        }
        if (installedCerts.isNotEmpty()) {
            val matches = installedCerts.any { it in archiveCerts }
            require(matches) {
                "Security check failed: APK signature does not match installed BILLQIVA. Update blocked to protect your shop data."
            }
        }
        if (expectedSha256.isNotBlank()) {
            val actualSha = ZelvoDeltaPatch.sha256Hex(apkFile)
            require(AppUpdateUtils.matchesExpectedSha256(actualSha, expectedSha256)) {
                "Security check failed: APK integrity checksum (SHA-256) mismatch. Update blocked."
            }
        }
        archiveInfo
    }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun buildManageUnknownSourcesIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Launches Android's system in-place Package Installer for the verified ZELVO APK. */
    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
        require(apkFile.exists() && apkFile.length() > 1_000_000L) { "Update APK file not found." }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun fetchUrlText(urlStr: String): String? = runCatching {
        require(AppUpdateUtils.isHttpsUrl(urlStr)) { "Only HTTPS metadata URLs are allowed." }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ZELVO-Android/${BuildConfig.VERSION_NAME}")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun probeApkLive(urlStr: String): Pair<Boolean, Long> = runCatching {
        require(AppUpdateUtils.isHttpsUrl(urlStr)) { "Only HTTPS update URLs are allowed." }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = 6_000
            readTimeout = 6_000
            setRequestProperty("User-Agent", "ZELVO-Android/${BuildConfig.VERSION_NAME}")
        }
        try {
            val code = conn.responseCode
            val live = code in 200..399
            val len = conn.contentLengthLong.coerceAtLeast(0L)
            live to len
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false to 0L)

    private fun openSafeConnection(startUrl: String, maxRedirects: Int): HttpURLConnection {
        var currentUrl = startUrl
        repeat(maxRedirects) {
            val parsed = URL(currentUrl)
            require(parsed.protocol.equals("https", ignoreCase = true)) { "Only HTTPS update downloads are allowed." }
            val host = parsed.host.lowercase()
            val trustedHost = host == ALLOWED_APK_HOST_1 ||
                host.endsWith(".$ALLOWED_APK_HOST_1") ||
                host.endsWith(".$ALLOWED_APK_HOST_2") ||
                host == ALLOWED_APK_HOST_2 ||
                host.endsWith(".$ALLOWED_APK_HOST_3") ||
                host.endsWith(".blob.core.windows.net")
            require(trustedHost) { "Blocked untrusted update host: $host" }

            val conn = (parsed.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "ZELVO-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                require(!loc.isNullOrBlank()) { "Invalid redirect while downloading update." }
                currentUrl = URL(parsed, loc).toString()
            } else {
                return conn
            }
        }
        error("Too many redirects while downloading BILLQIVA update.")
    }

    @Suppress("DEPRECATION")
    private fun getArchiveInfoCompat(pm: PackageManager, path: String): PackageInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            } else {
                pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            if (info != null) return info
        }
        return pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
    }

    @Suppress("DEPRECATION")
    private fun getInstalledInfoCompat(pm: PackageManager, pkg: String): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun extractCertSha256Set(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo
            val modern = si?.apkContentsSigners?.takeIf { it.isNotEmpty() } ?: si?.signingCertificateHistory
            modern ?: info.signatures
        } else {
            info.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return sigs.mapNotNull { sig ->
            runCatching {
                md.reset()
                md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }.toSet()
    }
}
