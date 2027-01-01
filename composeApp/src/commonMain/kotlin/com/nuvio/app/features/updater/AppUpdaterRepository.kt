package com.nuvio.app.features.updater

import com.nuvio.app.features.addons.httpRequestRaw
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_github_api_error
import org.jetbrains.compose.resources.getString

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String? = null,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String? = null,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val size: Long? = null,
    @SerialName("content_type") val contentType: String? = null,
)

internal class NoChannelReleaseException : IllegalStateException()

internal object AppUpdaterRepository {
    private val dsReleaseTag = Regex("^v?\\d+\\.\\d+\\.\\d+(?:-beta\\.\\d+\\.ds\\.|-ds\\.)\\d+$")
    private val stableDsReleaseTag = Regex("^v?\\d+\\.\\d+\\.\\d+-ds\\.\\d+$")
    private val versionCodePattern = Regex("(?m)^NuvioDS-VersionCode: (\\d+)\\s*$")
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun getLatestChannelUpdate(channel: UpdateChannel): Result<AppUpdate> = runCatching {
        val releases = mutableListOf<GitHubReleaseDto>()
        var page = 1
        var hasMore: Boolean
        do {
            val response = httpRequestRaw(
                method = "GET",
                url = "https://api.github.com/repos/teodul27/NuvioDS/releases?per_page=100&page=$page",
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "User-Agent" to "NuvioMobile",
                ),
                body = "",
            )
            currentCoroutineContext().ensureActive()
            if (response.status == 404) throw NoChannelReleaseException()
            if (response.status !in 200..299) {
                error(getString(Res.string.updates_github_api_error, response.status))
            }
            val batch = json.decodeFromString<List<GitHubReleaseDto>>(response.body)
            releases.addAll(batch)
            hasMore = batch.size == 100
            page++
        } while (hasMore)
        selectUpdate(releases, channel, AppUpdaterPlatform.getSupportedAbis())
            ?: throw NoChannelReleaseException()
    }

    internal fun selectUpdate(
        responseBody: String,
        channel: UpdateChannel,
        supportedAbis: List<String>,
    ): AppUpdate? = selectUpdate(json.decodeFromString<List<GitHubReleaseDto>>(responseBody), channel, supportedAbis)

    private fun selectUpdate(
        releases: List<GitHubReleaseDto>,
        channel: UpdateChannel,
        supportedAbis: List<String>,
    ): AppUpdate? {
        val managed = releases.filter { dsReleaseTag.matches(it.tagName.orEmpty()) }
        val sorted = ReleaseSelector.eligibleReleases(managed, UpdateChannel.BETA)
        val candidates = when (channel) {
            UpdateChannel.STABLE -> sorted.filter { stableDsReleaseTag.matches(it.tagName.orEmpty()) }
            UpdateChannel.BETA -> sorted.filterNot { stableDsReleaseTag.matches(it.tagName.orEmpty()) }
                .plus(sorted.filter { stableDsReleaseTag.matches(it.tagName.orEmpty()) })
        }
        return candidates.firstNotNullOfOrNull { release ->
            val asset = chooseBestApkAsset(release.assets, supportedAbis) ?: return@firstNotNullOfOrNull null
            val code = versionCodePattern.find(release.body.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it > 0 } ?: error("Missing or invalid version code in DS release ${release.tagName}")
            val tag = release.tagName?.takeIf { VersionUtils.parse(it) != null }
                ?: release.name.orEmpty()
            AppUpdate(
                tag = tag,
                title = release.name?.takeIf { it.isNotBlank() } ?: tag,
                notes = release.body.orEmpty(),
                releaseUrl = release.htmlUrl,
                assetName = asset.name,
                assetUrl = asset.browserDownloadUrl,
                assetSizeBytes = asset.size,
                versionCode = code,
            )
        }
    }

    private fun chooseBestApkAsset(
        assets: List<GitHubAssetDto>,
        supportedAbis: List<String>,
    ): GitHubAssetDto? {
        val apkAssets = assets.filter { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) ||
                asset.contentType == "application/vnd.android.package-archive"
        }
        for (abi in supportedAbis) {
            apkAssets.firstOrNull { it.name.contains(abi, ignoreCase = true) }?.let { return it }
        }
        return apkAssets.firstOrNull { asset ->
            val name = asset.name.lowercase()
            name.contains("universal") || name.contains("all")
        } ?: apkAssets.firstOrNull()
    }
}
