package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppUpdaterRepositoryTest {
    @Test
    fun betaSelectsTheNewestDsBetaWithAnApk() {
        val response = """[
            {"tag_name": "v1.1.0-beta.9.ds.1", "prerelease": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta9.apk"}]},
            {"tag_name": "v1.1.0-beta.10.ds.1", "prerelease": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta10.apk"}]},
            {"tag_name": "v1.1.0-beta.11.ds.1", "prerelease": true, "assets": [
                {"name": "app.ipa", "browser_download_url": "https://example.com/app.ipa"}]},
            {"tag_name": "v1.1.0-debug", "prerelease": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/debug.apk"}]},
            {"tag_name": "v1.1.0-beta.99", "prerelease": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/old.apk"}]}
        ]"""
        assertEquals("v1.1.0-beta.10.ds.1", select(response)?.tag)
    }

    @Test
    fun betaSkipsDraftsAndUnmanagedReleases() {
        val response = """[
            {"tag_name": "v1.1.0-beta.10.ds.1", "draft": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/draft.apk"}]},
            {"tag_name": "v1.1.0-debug", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/debug.apk"}]}
        ]"""
        assertNull(select(response))
    }

    @Test
    fun apkSelectionPreservesDeviceAbiPreference() {
        val response = """[{
            "tag_name": "v1.1.0-beta.10.ds.1", "prerelease": true, "assets": [
                {"name": "app-universal.apk", "browser_download_url": "https://example.com/universal.apk"},
                {"name": "app-arm64-v8a.apk", "browser_download_url": "https://example.com/arm64.apk"}
            ]
        }]"""
        assertEquals("app-arm64-v8a.apk", select(response)?.assetName)
        assertEquals(
            "app-universal.apk",
            AppUpdaterRepository.selectUpdate(response, UpdateChannel.BETA, listOf("armeabi-v7a"))?.assetName,
        )
    }

    private fun select(response: String): AppUpdate? =
        AppUpdaterRepository.selectUpdate(response, UpdateChannel.BETA, listOf("arm64-v8a"))
}
