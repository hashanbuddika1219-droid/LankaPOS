package com.lankapos.app

import com.lankapos.app.core.AppUpdateUtils
import org.junit.Assert.*
import org.junit.Test

class AppUpdateUtilsTest {

    @Test
    fun compareVersions_handlesMultiDigitMinorAndPrefixes() {
        // Must compare numerically, NOT lexicographically ("1.10.0" > "1.9.2")
        assertTrue(AppUpdateUtils.compareVersions("1.10.0", "1.9.2") > 0)
        assertTrue(AppUpdateUtils.compareVersions("1.9.2", "1.10.0") < 0)
        assertEquals(0, AppUpdateUtils.compareVersions("v1.10.0", "1.10.0"))
        assertEquals(0, AppUpdateUtils.compareVersions("1.10", "1.10.0"))
        assertTrue(AppUpdateUtils.compareVersions("2.0.0", "1.99.9") > 0)
    }

    @Test
    fun isBelowMinimumVersion_enforcesForceUpdateCleanly() {
        assertFalse(AppUpdateUtils.isBelowMinimumVersion("1.10.0", ""))
        assertFalse(AppUpdateUtils.isBelowMinimumVersion("1.10.0", "1.10.0"))
        assertFalse(AppUpdateUtils.isBelowMinimumVersion("1.10.1", "1.10.0"))
        assertTrue(AppUpdateUtils.isBelowMinimumVersion("1.9.2", "1.10.0"))
        assertTrue(AppUpdateUtils.isBelowMinimumVersion("1.9.2", "v1.10.0"))
    }

    @Test
    fun isNewerRelease_neverAllowsDowngradeOrSameVersion() {
        assertTrue(AppUpdateUtils.isNewerRelease("1.9.2", 16, "1.10.0", 17))
        assertFalse(AppUpdateUtils.isNewerRelease("1.10.0", 17, "1.10.0", 17))
        assertFalse(AppUpdateUtils.isNewerRelease("1.10.0", 17, "1.9.2", 16))
        // Fallback when versionCode is unknown (0 from GitHub Releases API)
        assertTrue(AppUpdateUtils.isNewerRelease("1.9.2", 16, "1.10.0", 0))
        assertFalse(AppUpdateUtils.isNewerRelease("1.10.0", 17, "1.10.0", 0))
    }

    @Test
    fun parseCloudRunAndGitHubReleasePayloads() {
        val cloudJson = """
            {
              "app": "ZELVO",
              "version": "1.11.0",
              "versionCode": 18,
              "apkUrl": "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v1.11.0/ZELVO.apk",
              "releasePageUrl": "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/tag/v1.11.0",
              "notes": "Faster scanner & thermal print improvements"
            }
        """.trimIndent()
        val c = AppUpdateUtils.parseCloudRunReleaseJson(cloudJson)
        assertNotNull(c)
        assertEquals("1.11.0", c!!.versionName)
        assertEquals(18, c.versionCode)
        assertTrue(c.apkUrl.endsWith("/v1.11.0/ZELVO.apk"))

        val ghJson = """
            {
              "tag_name": "v1.11.0",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/tag/v1.11.0",
              "body": "Release notes",
              "assets": [
                {
                  "name": "ZELVO.apk",
                  "size": 28000000,
                  "browser_download_url": "https://github.com/hashanbuddika1219-droid/LankaPOS/releases/download/v1.11.0/ZELVO.apk"
                }
              ]
            }
        """.trimIndent()
        val g = AppUpdateUtils.parseGitHubReleaseJson(ghJson)
        assertNotNull(g)
        assertEquals("1.11.0", g!!.versionName)
        assertEquals(28000000L, g.apkSizeBytes)
        assertTrue(g.apkUrl.endsWith("/v1.11.0/ZELVO.apk"))
    }
}
