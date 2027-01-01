package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
    fun betaPrefersBetaEvenWhenStableIsNewer() {
        val response = """[
            {"tag_name": "v1.1.0-beta.13.ds.7", "prerelease": true, "assets": [
                {"name": "beta.apk", "browser_download_url": "https://example.com/beta.apk"}]},
            {"tag_name": "v1.1.0-ds.8", "prerelease": true, "assets": [
                {"name": "stable-base.apk", "browser_download_url": "https://example.com/stable.apk"}]},
            {"tag_name": "v1.1.1", "assets": [
                {"name": "upstream.apk", "browser_download_url": "https://example.com/upstream.apk"}]}
        ]"""
        assertEquals("v1.1.0-beta.13.ds.7", select(response)?.tag)
        assertEquals("v1.1.0-ds.8", select(response, UpdateChannel.STABLE)?.tag)
    }

    @Test
    fun betaStillFindsDsBetaWhenStableBasedReleaseHasNoApk() {
        val response = """[
            {"tag_name": "v1.1.0-ds.8", "prerelease": true, "assets": []},
            {"tag_name": "v1.1.0-beta.13.ds.7", "prerelease": true, "assets": [
                {"name": "beta.apk", "browser_download_url": "https://example.com/beta.apk"}]}
        ]"""
        assertEquals("v1.1.0-beta.13.ds.7", select(response)?.tag)
    }

    @Test
    fun betaFallsBackToStableWhenBetaHasNoApk() {
        val response = """[
            {"tag_name": "v1.1.0-beta.13.ds.9", "prerelease": true, "assets": []},
            {"tag_name": "v1.1.0-ds.9", "prerelease": true, "assets": [
                {"name": "stable.apk", "browser_download_url": "https://example.com/stable.apk"}]}
        ]"""
        assertEquals("v1.1.0-ds.9", select(response)?.tag)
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
            AppUpdaterRepository.selectUpdate(withCodes(response), UpdateChannel.BETA, listOf("armeabi-v7a"))?.assetName,
        )
    }

    @Test
    fun stableIgnoresBetaAndMissingCodeFailsExplicitly() {
        val betaOnly = """[{"tag_name":"v1.1.0-beta.13.ds.7","assets":[
            {"name":"app.apk","browser_download_url":"https://example.com/app.apk"}]}]"""
        assertNull(select(betaOnly, UpdateChannel.STABLE))
        assertFailsWith<IllegalStateException> {
            AppUpdaterRepository.selectUpdate(betaOnly, UpdateChannel.BETA, emptyList())
        }
    }

    private fun withCodes(response: String): String =
        response.replace("\"tag_name\":", "\"body\": \"NuvioDS-VersionCode: 123\", \"tag_name\":")

    private fun select(response: String, channel: UpdateChannel = UpdateChannel.BETA): AppUpdate? =
        AppUpdaterRepository.selectUpdate(withCodes(response), channel, listOf("arm64-v8a"))
}
