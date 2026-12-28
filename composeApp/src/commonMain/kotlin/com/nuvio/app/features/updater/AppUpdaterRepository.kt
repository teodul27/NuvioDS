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
    private const val OFFICIAL_REPOSITORY = "NuvioMedia/NuvioMobile"
    private const val NUVIO_DS_REPOSITORY = "teodul27/NuvioDS"
    private val buildCodePattern = Regex("build-(\\d+)", RegexOption.IGNORE_CASE)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun getLatestChannelUpdate(channel: UpdateChannel): Result<AppUpdate> = runCatching {
        val repository = repositoryName(AppUpdaterPlatform.isNuvioDsBuild)
        val response = httpRequestRaw(
            method = "GET",
            url = "https://api.github.com/repos/$repository/${releasePath(channel)}",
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
        selectUpdate(
            response.body,
            channel,
            AppUpdaterPlatform.getSupportedAbis(),
            isNuvioDsBuild = AppUpdaterPlatform.isNuvioDsBuild,
        )
            ?: throw NoChannelReleaseException()
    }

    internal fun releasePath(channel: UpdateChannel): String = when (channel) {
        UpdateChannel.STABLE -> "releases/latest"
        UpdateChannel.BETA -> "releases?per_page=100"
    }

    internal fun repositoryName(isNuvioDsBuild: Boolean): String =
        if (isNuvioDsBuild) NUVIO_DS_REPOSITORY else OFFICIAL_REPOSITORY

    internal fun selectUpdate(
        responseBody: String,
        channel: UpdateChannel,
        supportedAbis: List<String>,
        isNuvioDsBuild: Boolean = false,
    ): AppUpdate? {
        val releases = when (channel) {
            UpdateChannel.STABLE -> listOf(json.decodeFromString<GitHubReleaseDto>(responseBody))
            UpdateChannel.BETA -> json.decodeFromString<List<GitHubReleaseDto>>(responseBody)
        }
        val eligibleReleases = ReleaseSelector.eligibleReleases(releases, channel)
        val orderedReleases = if (isNuvioDsBuild) {
            val buildReleases = eligibleReleases
                .filter { release -> release.assets.any { assetBuildCode(it) != null } }
                .sortedByDescending { release ->
                    release.assets.mapNotNull(::assetBuildCode).maxOrNull()
                }
            buildReleases + eligibleReleases.filterNot { release ->
                release.assets.any { assetBuildCode(it) != null }
            }
        } else {
            eligibleReleases
        }
        return orderedReleases.firstNotNullOfOrNull { release ->
            val asset = chooseBestApkAsset(
                release.assets,
                supportedAbis,
                preferNewestBuild = isNuvioDsBuild,
            ) ?: return@firstNotNullOfOrNull null
            val tag = release.tagName?.takeIf { VersionUtils.parse(it) != null }
                ?: release.name.orEmpty()
            val buildCode = assetBuildCode(asset).takeIf { isNuvioDsBuild }
            AppUpdate(
                tag = buildCode?.let { "$tag+build.$it" } ?: tag,
                title = release.name?.takeIf { it.isNotBlank() } ?: tag,
                notes = release.body.orEmpty(),
                releaseUrl = release.htmlUrl,
                assetName = asset.name,
                assetUrl = asset.browserDownloadUrl,
                assetSizeBytes = asset.size,
                buildCode = buildCode,
            )
        }
    }

    private fun chooseBestApkAsset(
        assets: List<GitHubAssetDto>,
        supportedAbis: List<String>,
        preferNewestBuild: Boolean,
    ): GitHubAssetDto? {
        val allApkAssets = assets.filter { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) ||
                asset.contentType == "application/vnd.android.package-archive"
        }
        val newestBuildCode = if (preferNewestBuild) {
            allApkAssets.mapNotNull(::assetBuildCode).maxOrNull()
        } else {
            null
        }
        val apkAssets = if (newestBuildCode == null) {
            allApkAssets
        } else {
            allApkAssets.filter { assetBuildCode(it) == newestBuildCode }
        }
        for (abi in supportedAbis) {
            apkAssets.firstOrNull { it.name.contains(abi, ignoreCase = true) }?.let { return it }
        }
        return apkAssets.firstOrNull { asset ->
            val name = asset.name.lowercase()
            name.contains("universal") || name.contains("all")
        } ?: apkAssets.firstOrNull()
    }

    private fun assetBuildCode(asset: GitHubAssetDto): Long? =
        buildCodePattern.find(asset.name)?.groupValues?.getOrNull(1)?.toLongOrNull()
}
