package com.campus.assistant.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateModelsTest {

    private val releaseJson = """
        {
          "tag_name": "v0.7.6",
          "name": "v0.7.6",
          "draft": false,
          "prerelease": false,
          "body": "versionCode: 16\n\n- 修复若干问题\n- 优化体验",
          "assets": [
            {
              "name": "SHA256SUMS.txt",
              "browser_download_url": "https://github.com/demo/campus-assistant/releases/download/v0.7.6/SHA256SUMS.txt",
              "size": 120
            },
            {
              "name": "campus-assistant-v0.7.6.apk",
              "browser_download_url": "https://github.com/demo/campus-assistant/releases/download/v0.7.6/campus-assistant-v0.7.6.apk",
              "size": 44000000
            }
          ]
        }
    """.trimIndent()

    @Test
    fun versionCompare_ordersNumericParts() {
        assertTrue(VersionCompare.isNewer("0.7.5", "0.7.4"))
        assertTrue(VersionCompare.isNewer("v0.10.0", "v0.9.9"))
        assertTrue(VersionCompare.isNewer("1.0", "0.99.99"))
        assertFalse(VersionCompare.isNewer("0.7.4", "0.7.4"))
        assertFalse(VersionCompare.isNewer("0.7.4", "0.7.5"))
        assertEquals(0, VersionCompare.compare("v0.7.5-rc1", "0.7.5"))
        assertEquals("0.7.5", VersionCompare.normalize(" v0.7.5 "))
    }

    @Test
    fun parse_readsReleaseInfoAndAssets() {
        val info = GitHubReleaseParser.parse(releaseJson)
        assertNotNull(info)
        info!!
        assertEquals("v0.7.6", info.tagName)
        assertEquals("0.7.6", info.versionName)
        assertEquals(16, info.versionCode)
        assertEquals("campus-assistant-v0.7.6.apk", info.apkName)
        assertEquals(44000000L, info.apkSize)
        assertTrue(info.apkUrl.endsWith("campus-assistant-v0.7.6.apk"))
        assertNotNull(info.sha256SumsUrl)
        assertTrue(info.notes.contains("修复若干问题"))
    }

    @Test
    fun parse_returnsNullWhenNoApkAsset() {
        val json = """{"tag_name":"v1.0.0","body":"notes","assets":[{"name":"notes.txt","browser_download_url":"https://example.com/notes.txt","size":1}]}"""
        assertNull(GitHubReleaseParser.parse(json))
    }

    @Test
    fun parse_returnsNullForDraftInvalidOrEmptyJson() {
        assertNull(GitHubReleaseParser.parse("""{"tag_name":"v1.0.0","draft":true,"assets":[]}"""))
        assertNull(GitHubReleaseParser.parse("not json"))
        assertNull(GitHubReleaseParser.parse("""{"assets":[]}"""))
        assertNull(GitHubReleaseParser.parse("""{"tag_name":"v1.0.0","assets":[]}"""))
    }

    @Test
    fun parseVersionCode_readsFromBodyOrReturnsZero() {
        assertEquals(17, GitHubReleaseParser.parseVersionCode("versionCode: 17\n- update"))
        assertEquals(18, GitHubReleaseParser.parseVersionCode("VersionCode=18"))
        assertEquals(0, GitHubReleaseParser.parseVersionCode("普通更新说明"))
    }

    @Test
    fun updateLogic_prefersVersionCode_thenFallsBackToVersionName() {
        val withCode = UpdateInfo(tagName = "v0.7.6", versionName = "0.7.6", versionCode = 16)
        assertTrue(UpdateLogic.isNewer(withCode, currentVersionCode = 15, currentVersionName = "0.7.5"))
        assertFalse(UpdateLogic.isNewer(withCode.copy(versionCode = 15), currentVersionCode = 15, currentVersionName = "0.7.5"))
        // 老版本 Release 正文没有 versionCode 时按版本号比较
        val noCode = UpdateInfo(tagName = "v0.7.6", versionName = "0.7.6", versionCode = 0)
        assertTrue(UpdateLogic.isNewer(noCode, currentVersionCode = 15, currentVersionName = "0.7.5"))
    }

    @Test
    fun findSum_parsesSha256sumLines() {
        val hash = "a".repeat(64)
        val text = """
            $hash  campus-assistant-v0.7.6.apk
            ${"b".repeat(64)}  SHA256SUMS.txt
        """.trimIndent()
        assertEquals(hash, Sha256Util.findSum(text, "campus-assistant-v0.7.6.apk"))
        assertEquals(hash, Sha256Util.findSum("$hash *campus-assistant-v0.7.6.apk", "campus-assistant-v0.7.6.apk"))
        assertNull(Sha256Util.findSum(text, "other.apk"))
        assertNull(Sha256Util.findSum("not a checksum", "campus-assistant-v0.7.6.apk"))
    }

    @Test
    fun sha256_ofFileMatchesKnownVector() {
        val file = File.createTempFile("sha256", ".txt")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Sha256Util.ofFile(file)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun updateThrottle_allowsFirstThenWaitsInterval() {
        val throttle = UpdateThrottle(60_000L)
        assertTrue(throttle.shouldCheck(1_000L))
        assertFalse(throttle.shouldCheck(1_000L + 59_999L))
        assertTrue(throttle.shouldCheck(1_000L + 60_000L))
        assertFalse(throttle.shouldCheck(1_000L + 60_001L))
    }

    @Test
    fun parseLatestLocation_requiresMatchingRepoTag() {
        assertEquals(
            "v0.8.0",
            GitHubReleaseParser.parseLatestLocation(
                "https://github.com/YuXiaJianWen/campus-assistant/releases/tag/v0.8.0",
                "YuXiaJianWen",
                "campus-assistant"
            )
        )
        assertNull(
            GitHubReleaseParser.parseLatestLocation(
                "https://github.com/other/campus-assistant/releases/tag/v0.8.0",
                "YuXiaJianWen",
                "campus-assistant"
            )
        )
        assertNull(
            GitHubReleaseParser.parseLatestLocation(
                "https://github.com/YuXiaJianWen/campus-assistant/releases/tag/v0.8.0/extra",
                "YuXiaJianWen",
                "campus-assistant"
            )
        )
        assertNull(GitHubReleaseParser.parseLatestLocation("https://github.com/YuXiaJianWen/campus-assistant/releases", "YuXiaJianWen", "campus-assistant"))
    }

    @Test
    fun buildFromTag_derivesAssetUrls() {
        val info = GitHubReleaseParser.buildFromTag("v0.8.0", "YuXiaJianWen", "campus-assistant")
        assertNotNull(info)
        assertEquals("0.8.0", info!!.versionName)
        assertEquals(
            "https://github.com/YuXiaJianWen/campus-assistant/releases/download/v0.8.0/campus-assistant-v0.8.0.apk",
            info.apkUrl
        )
        assertEquals(
            "https://github.com/YuXiaJianWen/campus-assistant/releases/download/v0.8.0/SHA256SUMS.txt",
            info.sha256SumsUrl
        )
        assertNull(GitHubReleaseParser.buildFromTag("not-a-tag", "YuXiaJianWen", "campus-assistant"))
    }
}
