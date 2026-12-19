package dev.hasali.cronus.index

import android.os.Build.VERSION.SDK_INT
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.os.LocaleListCompat
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppChange
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.data.IncompleteDiffException
import dev.hasali.cronus.data.IndexContent
import dev.hasali.cronus.data.IndexInfo
import dev.hasali.cronus.data.IndexedApp
import dev.hasali.cronus.data.Repository
import dev.hasali.cronus.data.RepositoryStore
import dev.hasali.cronus.data.parseRepositoryAddress
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import org.fdroid.CompatibilityChecker
import org.fdroid.IndexFile
import org.fdroid.LocaleChooser.getBestLocale
import org.fdroid.download.DownloadRequest
import org.fdroid.download.HttpDownloaderV2
import org.fdroid.download.HttpManager
import org.fdroid.download.Mirror
import org.fdroid.download.NotFoundException
import org.fdroid.index.IndexParser
import org.fdroid.index.IndexUtils
import org.fdroid.index.SigningException
import org.fdroid.index.parseEntry
import org.fdroid.index.v2.Entry
import org.fdroid.index.v2.EntryFileV2
import org.fdroid.index.v2.EntryVerifier
import org.fdroid.index.v2.FileV2
import org.fdroid.index.v2.IndexV2DiffStreamProcessor
import org.fdroid.index.v2.IndexV2DiffStreamReceiver
import org.fdroid.index.v2.IndexV2FullStreamProcessor
import org.fdroid.index.v2.IndexV2StreamReceiver
import org.fdroid.index.v2.ManifestV2
import org.fdroid.index.v2.PackageV2
import org.fdroid.index.v2.RepoV2

data class IndexUpdateState(
    val progress: Progress? = null,
    val failures: List<Failure> = emptyList(),
) {
    /** [percent] is null while the index is being processed. */
    data class Progress(val repositoryName: String, val percent: Int?)
    data class Failure(val repositoryName: String, @get:StringRes val reason: Int)
}

/**
 * Downloads the apps accepted by the [compatibilityChecker] from all enabled repositories into the
 * [AppStore].
 */
class IndexUpdater(
    private val repositoryStore: RepositoryStore,
    private val appStore: AppStore,
    private val httpManager: HttpManager,
    private val compatibilityChecker: CompatibilityChecker,
    private val cacheDir: File,
) {
    private val json = IndexParser.json
    private val _state = MutableStateFlow(IndexUpdateState())
    val state: StateFlow<IndexUpdateState> = _state.asStateFlow()

    suspend fun updateAll() {
        val failures = mutableListOf<IndexUpdateState.Failure>()
        try {
            for (repository in repositoryStore.getEnabled()) {
                try {
                    update(repository)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to update ${repository.address}", e)
                    failures += IndexUpdateState.Failure(repository.name, e.reason())
                }
            }
        } finally {
            _state.value = IndexUpdateState(failures = failures)
        }
    }

    private suspend fun update(repository: Repository) {
        setProgress(repository, 0)
        val dir = File(cacheDir, repository.id.toString()).apply { mkdirs() }
        val [certificate, entry] = downloadEntry(repository, dir)

        val currentTimestamp = repository.index_timestamp
        if (currentTimestamp != null && entry.timestamp < currentTimestamp) {
            throw OutdatedIndexException()
        }

        // A system update can change which apps are installable
        if (currentTimestamp != null && repository.index_sdk == SDK_INT.toLong()) {
            if (entry.timestamp == currentTimestamp) return
            val diff = entry.getDiff(currentTimestamp)
            if (diff != null) {
                try {
                    updateFrom(diff, isDiff = true, repository, certificate, entry, dir)
                    return
                } catch (e: IncompleteDiffException) {
                    Log.i(TAG, "Using the full index of ${repository.address}", e)
                } catch (e: SerializationException) {
                    Log.w(TAG, "Using the full index of ${repository.address}", e)
                }
            }
        }
        updateFrom(entry.index, isDiff = false, repository, certificate, entry, dir)
    }

    private suspend fun updateFrom(
        indexFile: EntryFileV2,
        isDiff: Boolean,
        repository: Repository,
        certificate: String,
        entry: Entry,
        dir: File,
    ) {
        val file = File(dir, indexFile.sha256)
        // Partial downloads of the same file are resumed, others are obsolete
        dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
        download(repository, indexFile, file) { read, total ->
            if (total > 0) setProgress(repository, (read * 100 / total).toInt().coerceIn(0, 100))
        }

        setProgress(repository, null)
        val index = runInterruptible(Dispatchers.IO) {
            if (isDiff) readDiff(file, entry) else readIndex(file, entry)
        }
        val info = IndexInfo(
            name = index.name?.takeIf { repository.hasDefaultName() } ?: repository.name,
            fingerprint = repository.fingerprint ?: IndexUtils.getFingerprint(certificate).uppercase(),
            timestamp = entry.timestamp,
            sdk = SDK_INT.toLong(),
        )
        appStore.applyIndex(repository.id, info, index.content)
        file.delete()
    }

    private suspend fun downloadEntry(repository: Repository, dir: File): Pair<String, Entry> {
        val file = File(dir, "entry.jar")
        file.delete()
        try {
            download(repository, FileV2("entry.jar"), file) { _, _ -> }
            return runInterruptible(Dispatchers.IO) {
                EntryVerifier(file, null, repository.fingerprint?.lowercase())
                    .getStreamAndVerify { IndexParser.parseEntry(it) }
            }
        } finally {
            file.delete()
        }
    }

    private suspend fun download(
        repository: Repository,
        indexFile: IndexFile,
        destination: File,
        onProgress: (read: Long, total: Long) -> Unit,
    ) = runInterruptible(Dispatchers.IO) {
        val request = DownloadRequest(indexFile, listOf(Mirror(repository.address)))
        val downloader = HttpDownloaderV2(httpManager, request, destination)
        downloader.setListener { read, total -> onProgress(read, total) }
        downloader.download()
    }

    private fun readIndex(file: File, entry: Entry): IndexData {
        var name: String? = null
        val apps = mutableListOf<IndexedApp>()
        val receiver = object : IndexV2StreamReceiver {
            override fun receive(repo: RepoV2, version: Long) {
                name = repo.name.getBestLocale(LocaleListCompat.getDefault())
            }

            override fun receive(packageName: String, p: PackageV2) {
                val versions = p.versions.filterValues { compatibilityChecker.isCompatible(it.manifest) }
                if (versions.isEmpty()) return
                apps += IndexedApp(
                    packageName,
                    p.metadata.name.orEmpty(),
                    p.metadata.summary.orEmpty(),
                    versions.keys,
                )
            }

            override fun onStreamEnded() = Unit
        }
        file.inputStream().buffered().use {
            IndexV2FullStreamProcessor(receiver).process(entry.version, it) { }
        }
        return IndexData(name, IndexContent.Full(apps))
    }

    private fun readDiff(file: File, entry: Entry): IndexData {
        val changes = mutableMapOf<String, AppChange?>()
        val receiver = object : IndexV2DiffStreamReceiver {
            override fun receiveRepoDiff(version: Long, repoJsonObject: JsonObject) = Unit

            override fun receivePackageMetadataDiff(
                packageName: String,
                packageJsonObject: JsonObject?,
            ) {
                changes[packageName] = packageJsonObject?.let {
                    AppChange(
                        isNewApp = NEW_APP_FIELDS.all { field -> field in it },
                        name = it["name"],
                        summary = it["summary"],
                    )
                }
            }

            // Called after the metadata of the same package was received, if it changed
            override fun receiveVersionsDiff(
                packageName: String,
                versionsDiffMap: Map<String, JsonObject?>?,
            ) {
                changes[packageName] = versionsDiffMap?.let { versions ->
                    (changes[packageName] ?: AppChange()).copy(
                        installableVersions = versions.filterValues { it != null && isInstallable(it) }.keys,
                        removedVersions = versions.filterValues { it == null }.keys,
                    )
                }
            }

            override fun onStreamEnded() = Unit
        }
        file.inputStream().buffered().use {
            IndexV2DiffStreamProcessor(receiver).process(entry.version, it) { }
        }
        return IndexData(null, IndexContent.Diff(changes))
    }

    /** Only new versions have a manifest, since a version is identified by the hash of its APK. */
    private fun isInstallable(versionDiff: JsonObject): Boolean {
        val manifest = versionDiff["manifest"] ?: return false
        return compatibilityChecker.isCompatible(
            json.decodeFromJsonElement(ManifestV2.serializer(), manifest)
        )
    }

    private fun setProgress(repository: Repository, percent: Int?) {
        _state.value = IndexUpdateState(IndexUpdateState.Progress(repository.name, percent))
    }
}

private class IndexData(val name: String?, val content: IndexContent)

private fun Repository.hasDefaultName() = name == parseRepositoryAddress(address)?.host

private class OutdatedIndexException : Exception("The index is older than the current one")

@StringRes
private fun Exception.reason(): Int = when (this) {
    is NotFoundException -> R.string.error_index_not_found
    is SigningException -> R.string.error_index_signature
    is OutdatedIndexException -> R.string.error_index_outdated
    is IOException -> R.string.error_index_download
    else -> R.string.error_index_invalid
}

/**
 * Diffs don't mark new apps, but only those have all of these fields. If a new app lacks one, the
 * full index is used.
 */
private val NEW_APP_FIELDS = listOf("added", "name", "summary", "license")

private const val TAG = "IndexUpdater"
