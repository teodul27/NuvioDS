package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdaterRepositoryTest {
    @Test
    fun channelsUseTheSameReleaseEndpointsAsTv() {
        assertEquals("releases/latest", AppUpdaterRepository.releasePath(UpdateChannel.STABLE))
        assertEquals("releases?per_page=100", AppUpdaterRepository.releasePath(UpdateChannel.BETA))
    }

    @Test
    fun nuvioDsBuildsUseTheirOwnReleaseRepository() {
        assertEquals("teodul27/NuvioDS", AppUpdaterRepository.repositoryName(isNuvioDsBuild = true))
        assertEquals("NuvioMedia/NuvioMobile", AppUpdaterRepository.repositoryName(isNuvioDsBuild = false))
    }

    @Test
    fun stableAcceptsReleasesFromAnyBranch() {
        listOf("main", "master", "cmp-rewrite", "1234567").forEach { branch ->
            val response = """{
                "tag_name": "v1.1.0", "target_commitish": "$branch",
                "assets": [{"name": "app.apk", "browser_download_url": "https://example.com/app.apk"}]
            }"""
            assertEquals("v1.1.0", select(response, UpdateChannel.STABLE)?.tag)
        }
    }

    @Test
    fun stableRejectsLegacyBetaNamesEvenIfGithubMarksThemStable() {
        val response = """{
            "tag_name": "1.1.0", "name": "Beta 1.1.0 Hotfix",
            "assets": [{"name": "app.apk", "browser_download_url": "https://example.com/app.apk"}]
        }"""
        assertNull(select(response, UpdateChannel.STABLE))
    }

    @Test
    fun betaSkipsReleasesWithoutAnApkAndSortsByVersion() {
        val response = """[
            {"tag_name": "1.1.0-beta.9", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta9.apk"}]},
            {"tag_name": "1.2.0", "assets": [
                {"name": "app.ipa", "browser_download_url": "https://example.com/app.ipa"}]},
            {"tag_name": "1.1.0-beta.10", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta10.apk"}]}
        ]"""
        assertEquals("1.1.0-beta.10", select(response, UpdateChannel.BETA)?.tag)
    }

    @Test
    fun betaReceivesFinalPromotion() {
        val response = """[
            {"tag_name": "1.1.0-beta.10", "prerelease": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta.apk"}]},
            {"tag_name": "1.1.0", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/stable.apk"}]}
        ]"""
        assertEquals("1.1.0", select(response, UpdateChannel.BETA)?.tag)
    }

    @Test
    fun apkSelectionPreservesDeviceAbiPreference() {
        val response = """{
            "tag_name": "1.1.0", "assets": [
                {"name": "app-universal.apk", "browser_download_url": "https://example.com/universal.apk"},
                {"name": "app-arm64-v8a.apk", "browser_download_url": "https://example.com/arm64.apk"},
                {"name": "app-x86_64.apk", "browser_download_url": "https://example.com/x86.apk"}
            ]
        }"""
        assertEquals("app-arm64-v8a.apk", select(response, UpdateChannel.STABLE)?.assetName)
        assertEquals(
            "app-universal.apk",
            AppUpdaterRepository.selectUpdate(response, UpdateChannel.STABLE, listOf("armeabi-v7a"))?.assetName,
        )
    }

    @Test
    fun nuvioDsSelectionChoosesTheNewestBuildAcrossReleases() {
        val response = """[
            {"tag_name": "1.1.0-debug", "prerelease": true, "assets": [
                {"name": "NuvioDS-build-172.apk", "browser_download_url": "https://example.com/172.apk"},
                {"name": "NuvioDS-build-173.apk", "browser_download_url": "https://example.com/173.apk"}]},
            {"tag_name": "1.1.0-beta.13", "prerelease": true, "assets": [
                {"name": "NuvioDS-build-174.apk", "browser_download_url": "https://example.com/174.apk"}]}
        ]"""

        val update = AppUpdaterRepository.selectUpdate(
            response,
            UpdateChannel.BETA,
            listOf("arm64-v8a"),
            isNuvioDsBuild = true,
        )

        assertEquals("NuvioDS-build-174.apk", update?.assetName)
        assertEquals(174L, update?.buildCode)
        assertEquals("1.1.0-beta.13+build.174", update?.tag)
    }

    @Test
    fun regularBuildsKeepExistingAssetSelectionBehavior() {
        val response = """{
            "tag_name": "1.1.0", "assets": [
                {"name": "app-build-173.apk", "browser_download_url": "https://example.com/173.apk"},
                {"name": "app-build-174.apk", "browser_download_url": "https://example.com/174.apk"}
            ]
        }"""

        val update = AppUpdaterRepository.selectUpdate(
            response,
            UpdateChannel.STABLE,
            listOf("arm64-v8a"),
        )

        assertEquals("app-build-173.apk", update?.assetName)
        assertNull(update?.buildCode)
        assertEquals("1.1.0", update?.tag)
    }

    @Test
    fun nuvioDsBuildNumbersDetermineUpdateAvailability() {
        val update = select(
            """[{
                "tag_name": "1.1.0-debug", "prerelease": true,
                "assets": [{"name": "NuvioDS-build-174.apk", "browser_download_url": "https://example.com/174.apk"}]
            }]""",
            UpdateChannel.BETA,
            isNuvioDsBuild = true,
        )!!

        assertTrue(isUpdateNewer(update, "1.1.0", 173L, isNuvioDsBuild = true))
        assertFalse(isUpdateNewer(update, "1.1.0", 174L, isNuvioDsBuild = true))
        assertFalse(isUpdateNewer(update, "1.1.0", 173L, isNuvioDsBuild = false))
    }

    @Test
    fun automaticChecksAreEnabledOnlyForSupportedNuvioDsDebugBuilds() {
        assertFalse(
            shouldSkipAutomaticUpdateCheck(
                isSupported = true,
                isDebugBuild = true,
                isNuvioDsBuild = true,
            ),
        )
        assertTrue(
            shouldSkipAutomaticUpdateCheck(
                isSupported = true,
                isDebugBuild = true,
                isNuvioDsBuild = false,
            ),
        )
        assertTrue(
            shouldSkipAutomaticUpdateCheck(
                isSupported = false,
                isDebugBuild = false,
                isNuvioDsBuild = false,
            ),
        )
    }

    private fun select(
        response: String,
        channel: UpdateChannel,
        isNuvioDsBuild: Boolean = false,
    ): AppUpdate? = AppUpdaterRepository.selectUpdate(
        response,
        channel,
        listOf("arm64-v8a"),
        isNuvioDsBuild,
    )
}
