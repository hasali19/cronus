package dev.hasali.cronus.data

import androidx.core.os.LocaleListCompat
import org.fdroid.IndexFile
import org.fdroid.LocaleChooser.getBestLocale
import org.fdroid.download.DownloadRequest
import org.fdroid.download.Mirror
import org.fdroid.index.v2.MetadataV2
import org.fdroid.index.v2.PackageVersionV2

data class AppDetails(
    val packageName: String,
    val name: String,
    val summary: String?,
    val icon: DownloadRequest?,
    val screenshots: List<DownloadRequest>,
    /** May contain HTML. */
    val description: String?,
    val author: String?,
    val license: String?,
    val repositoryName: String,
    val version: Version,
) {
    data class Version(
        val name: String,
        val code: Long,
        val apk: DownloadRequest,
        val size: Long?,
        val added: Long,
        val whatsNew: String?,
        val antiFeatures: List<AntiFeature>,
    )

    data class AntiFeature(val id: String, val reason: String?)
}

fun appDetails(
    packageName: String,
    name: String,
    summary: String?,
    icon: DownloadRequest?,
    repositoryName: String,
    repositoryAddress: String,
    metadata: MetadataV2,
    versions: Collection<PackageVersionV2>,
    locales: LocaleListCompat,
): AppDetails {
    val version = versions.suggested()
    return AppDetails(
        packageName = packageName,
        name = name,
        summary = summary,
        icon = icon,
        screenshots = metadata.screenshots?.wear.getBestLocale(locales).orEmpty()
            .map { it.toRequest(repositoryAddress) },
        description = metadata.description.getBestLocale(locales),
        author = metadata.authorName,
        license = metadata.license,
        repositoryName = repositoryName,
        version = AppDetails.Version(
            name = version.versionName,
            code = version.versionCode,
            apk = version.file.toRequest(repositoryAddress),
            size = version.size,
            added = version.added,
            whatsNew = version.whatsNew.getBestLocale(locales),
            antiFeatures = version.antiFeatures.map { [id, reason] ->
                AppDetails.AntiFeature(id, reason.getBestLocale(locales))
            },
        ),
    )
}

fun IndexFile.toRequest(repositoryAddress: String): DownloadRequest =
    DownloadRequest(this, listOf(Mirror(repositoryAddress)))

/** The latest stable version, or the latest one if all are in a release channel such as beta. */
fun Collection<PackageVersionV2>.suggested(): PackageVersionV2 =
    maxWith(compareBy({ it.releaseChannels.isEmpty() }, { it.versionCode }))
