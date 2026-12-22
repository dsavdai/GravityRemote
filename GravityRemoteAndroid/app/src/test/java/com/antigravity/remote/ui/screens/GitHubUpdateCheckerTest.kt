package com.antigravity.remote.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GitHubUpdateCheckerTest {
    @Test
    fun ignoresDraftsAndOtherBranchesAndPrefersMd3ApkOnPrerelease() {
        val result = parseBranchReleaseUpdate(
            """[
                {"tag_name":"md3-v9.0.0","draft":true},
                {"tag_name":"v8.0.0","target_commitish":"main"},
                {"tag_name":"md3-v1.2.4-abcdef0","target_commitish":"feat/md3-expressive",
                 "prerelease":true,"body":"更新说明","assets":[
                    {"browser_download_url":"https://example.org/ordinary.apk"},
                    {"name":"MD3.zip","browser_download_url":"https://example.org/MD3.zip"},
                    {"name":"Remote-MD3.APK","browser_download_url":"https://example.org/download.apk"}
                 ]}
            ]""", "1.2.3"
        )
        assertEquals("发现新版本 v1.2.4", result.title)
        assertEquals("更新说明", result.message)
        assertEquals("https://example.org/download.apk", result.downloadUrl)
    }

    @Test
    fun comparesNumericallyAndKeepsFirstTieWithReleasePageFallback() {
        val result = parseBranchReleaseUpdate(
            """[
                {"tag_name":"md3-v1.9.9"},
                {"tag_name":"nightly","target_commitish":"feat/md3-expressive","name":"Remote v1.10.0",
                 "assets":[{"browser_download_url":"https://example.org/md3.zip"}],
                 "html_url":"https://example.org/first"},
                {"tag_name":"md3-v1.10.0","html_url":"https://example.org/second"}
            ]""", "1.2.3"
        )
        assertEquals("发现新版本 v1.10.0", result.title)
        assertEquals("https://example.org/first", result.downloadUrl)
    }

    @Test
    fun equalAndNewerLocalVersionsAreCurrentEvenWithNumericBuildSuffix() {
        for (current in listOf("1.2.4", "1.2.5")) {
            val result = parseBranchReleaseUpdate(
                """[{"tag_name":"MD3-v1.2.4-206851f","target_commitish":"abcdef0"}]""", current
            )
            assertEquals("已是最新版本", result.title)
            assertEquals("当前版本 v$current（dsavdai/GravityRemote · feat/md3-expressive）", result.message)
            assertNull(result.downloadUrl)
        }
    }

    @Test
    fun missingVersionsDoNotClaimAppIsCurrent() {
        for (json in listOf("[]", """[{"tag_name":"md3-nightly"}]""")) {
            val result = parseBranchReleaseUpdate(json, "1.2.3")
            assertEquals("版本检查", result.title)
            assertTrue(result.message.contains("v1.2.3（dsavdai/GravityRemote · feat/md3-expressive）"))
            assertNull(result.downloadUrl)
        }
    }
}
