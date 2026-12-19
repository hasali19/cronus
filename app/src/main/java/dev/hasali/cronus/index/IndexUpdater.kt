package dev.hasali.cronus.index

import android.os.Build.VERSION.SDK_INT
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.os.LocaleListCompat
import app.cash.sqldelight.Transacter
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppChange
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.data.IncompleteDiffException
import dev.hasali.cronus.data.IndexInfo
import dev.hasali.cronus.data.IndexedApp
import dev.hasali.cronus.data.Repository
import dev.hasali.cronus.data.RepositoryStore
import dev.hasali.cronus.data.isNewVersion
import dev.hasali.cronus.data.parseRepositoryAddress
import dev.hasali.cronus.data.toRequest
import dev.hasali.cronus.download.download
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import org.fdroid.CompatibilityChecker
import org.fdroid.LocaleChooser.getBestLocale
import org.fdroid.download.HttpManager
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
    data class Failure(
        val repositoryId: Long,
        val repositoryName: String,
        @get:StringRes val reason: Int,
    )
}

/**
 * Downloads the apps accepted by the [compatibilityChecker] from the repositories into the [AppStore].
 */
class IndexUpdater(
    private val transacter: Transacter,
    private val repositoryStore: RepositoryStore,
    private val appStore: AppStore,
    private val httpManager: HttpManager,
    private val compatibilityChecker: CompatibilityChecker,
    private val cacheDir: File,
) {
    private val json = IndexParser.json
    private val mutex = Mutex()
    private val _state = MutableStateFlow(IndexUpdateState())
    val state: StateFlow<IndexUpdateState> = _state.asStateFlow()

    /**
     * Adds a repository only if its index can be fetched. Returns the error message otherwise.
     *
     * [onProgress] gets null while the index is being processed.
     */
    suspend fun add(
        name: String,
        address: String,
        fingerprint: String?,
        onProgress: (percent: Int?) -> Unit,
    ): Int? {
        if (repositoryStore.exists(address)) return R.string.error_already_exists
        val repository = Repository(
            id = 0,
            name = name,
            address = address,
            fingerprint = fingerprint,
            enabled = true,
            official = false,
            index_timestamp = null,
            index_sdk = null,
            last_updated = null,
        )
        try {
            val dir = File(cacheDir, "new").apply { mkdirs() }
            val [certificate, entry] = downloadEntry(repository, dir)
            val file = downloadIndex(entry.index, repository, dir, onProgress)
            val index = runInterruptible(Dispatchers.IO) { readIndex(file, entry) }
            val info = indexInfo(repository, index.name, certificate, entry)
            withContext(Dispatchers.IO) {
                transacter.transaction {
                    val id = repositoryStore.insert(info.name, address, info.fingerprint)
                    saveIndex(id, info, index.content)
                }
            }
            file.delete()
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to add $address", e)
            return e.reason()
        }
    }

    /** Returns whether any repository was updated. */
    suspend fun updateAll(): Boolean = mutex.withLock {
        _state.value = IndexUpdateState()
        updateEach(repositoryStore.getEnabled())
    }

    /** Does nothing if the repository is disabled. Returns whether it was updated. */
    suspend fun update(repositoryId: Long): Boolean = mutex.withLock {
        _state.update { state ->
            state.copy(failures = state.failures.filter { it.repositoryId != repositoryId })
        }
        val repository = withContext(Dispatchers.IO) { repositoryStore.get(repositoryId) }
        updateEach(listOfNotNull(repository?.takeIf { it.enabled }))
    }

    private suspend fun updateEach(repositories: List<Repository>): Boolean {
        var updated = false
        try {
            for (repository in repositories) {
                try {
                    update(repository)
                    updated = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to update ${repository.address}", e)
                    val failure =
                        IndexUpdateState.Failure(repository.id, repository.name, e.reason())
                    _state.update { it.copy(failures = it.failures + failure) }
                }
            }
        } finally {
            _state.update { it.copy(progress = null) }
        }
        return updated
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
            if (entry.timestamp == currentTimestamp) {
                withContext(Dispatchers.IO) {
                    repositoryStore.setLastUpdated(repository.id, System.currentTimeMillis())
                }
                return
            }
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
        val file = downloadIndex(indexFile, repository, dir) { setProgress(repository, it) }
        val index = runInterruptible(Dispatchers.IO) {
            if (isDiff) readDiff(file, entry) else readIndex(file, entry)
        }
        val info = indexInfo(repository, index.name, certificate, entry)
        withContext(Dispatchers.IO) {
            transacter.transaction {
                // The repository may have been removed while its index was downloading
                repositoryStore.get(repository.id) ?: return@transaction
                saveIndex(repository.id, info, index.content)
            }
        }
        file.delete()
    }

    /** Must be called in a transaction. */
    private fun saveIndex(repositoryId: Long, info: IndexInfo, content: IndexContent) {
        when (content) {
            is IndexContent.Full -> appStore.replaceAll(repositoryId, content.apps)
            is IndexContent.Diff -> appStore.applyChanges(repositoryId, content.changes)
        }
        repositoryStore.setIndexed(repositoryId, info)
        repositoryStore.setLastUpdated(repositoryId, System.currentTimeMillis())
    }

    /** [onProgress] gets null once the index is being processed. */
    private suspend fun downloadIndex(
        indexFile: EntryFileV2,
        repository: Repository,
        dir: File,
        onProgress: (percent: Int?) -> Unit,
    ): File {
        val file = File(dir, indexFile.sha256)
        // Partial downloads of the same file are resumed, others are obsolete
        dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
        httpManager.download(indexFile.toRequest(repository.address), file, onProgress)
        onProgress(null)
        return file
    }

    private fun indexInfo(
        repository: Repository,
        indexName: String?,
        certificate: String,
        entry: Entry,
    ) = IndexInfo(
        name = indexName?.takeIf { repository.hasDefaultName() } ?: repository.name,
        fingerprint = repository.fingerprint ?: IndexUtils.getFingerprint(certificate).uppercase(),
        timestamp = entry.timestamp,
        sdk = SDK_INT.toLong(),
    )

    private suspend fun downloadEntry(repository: Repository, dir: File): Pair<String, Entry> {
        val file = File(dir, "entry.jar")
        file.delete()
        try {
            httpManager.download(FileV2("entry.jar").toRequest(repository.address), file)
            return runInterruptible(Dispatchers.IO) {
                EntryVerifier(file, null, repository.fingerprint?.lowercase())
                    .getStreamAndVerify { IndexParser.parseEntry(it) }
            }
        } finally {
            file.delete()
        }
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
                apps += IndexedApp(packageName, p.metadata, versions)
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
                        metadata = it,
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
                        versions = versions.filterValues {
                            it == null || !it.isNewVersion() || isInstallable(it)
                        },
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

    private fun isInstallable(newVersion: JsonObject): Boolean = compatibilityChecker.isCompatible(
        json.decodeFromJsonElement(ManifestV2.serializer(), newVersion.getValue("manifest"))
    )

    private fun setProgress(repository: Repository, percent: Int?) {
        _state.update {
            it.copy(progress = IndexUpdateState.Progress(repository.name, percent))
        }
    }
}

private class IndexData(val name: String?, val content: IndexContent)

private sealed interface IndexContent {
    class Full(val apps: List<IndexedApp>) : IndexContent

    /** Changes by package name, null if the app was removed. */
    class Diff(val changes: Map<String, AppChange?>) : IndexContent
}

private fun Repository.hasDefaultName() = name == parseRepositoryAddress(address)?.host

private class OutdatedIndexException : Exception("The index is older than the current one")

@StringRes
private fun Exception.reason(): Int = when (this) {
    is NotFoundException -> R.string.error_index_not_found
    is SigningException -> R.string.error_index_signature
    is OutdatedIndexException -> R.string.error_index_outdated
    is IOException -> R.string.error_download
    else -> R.string.error_index_invalid
}

/**
 * Diffs don't mark new apps, but only those have all of these fields. If a new app lacks one, the
 * full index is used.
 */
private val NEW_APP_FIELDS = listOf("added", "name", "summary", "license")

private const val TAG = "IndexUpdater"
