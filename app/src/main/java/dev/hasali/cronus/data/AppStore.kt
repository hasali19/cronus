package dev.hasali.cronus.data

import androidx.core.os.LocaleListCompat
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.fdroid.LocaleChooser.getBestLocale
import org.fdroid.index.IndexParser
import org.fdroid.index.v2.FileV2
import org.fdroid.index.v2.MetadataV2
import org.fdroid.index.v2.PackageVersionV2

class AppStore(
    private val database: CronusDatabase,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val queries = database.appQueries
    private val json = IndexParser.json

    /** Finds the apps containing every word of the query, best matches first. */
    fun search(query: String): Flow<List<AppSearchResult>> {
        val words = query.searchWords()
        if (words.isEmpty()) return flowOf(emptyList())
        val compactQuery = words.joinToString("")
        return queries.search(
            wordsMatch = words.joinToString(" ") { "$it*" },
            compactMatch = "$compactQuery*",
            compactQuery = compactQuery,
        ) { packageName, name, summary, icon, repositoryName, repositoryAddress ->
            AppSearchResult(
                packageName,
                name,
                summary,
                FileV2.deserialize(icon)?.toRequest(repositoryAddress),
                repositoryName,
            )
        }
            .asFlow()
            .mapToList(dispatcher)
    }

    fun observeCount(): Flow<Long> = queries.countSearchable().asFlow().mapToOne(dispatcher)

    /** Emits null if no enabled repository has the app. */
    fun observeDetails(packageName: String): Flow<AppDetails?> =
        queries.selectDetails(packageName)
            .asFlow()
            .mapToOneOrNull(dispatcher)
            .map { row ->
                row?.let {
                    appDetails(
                        packageName = packageName,
                        name = it.name,
                        summary = it.summary,
                        icon = FileV2.deserialize(it.icon)?.toRequest(it.repository_address),
                        repositoryName = it.repository_name,
                        repositoryAddress = it.repository_address,
                        metadata = decodeMetadata(it.metadata),
                        versions = decodeVersions(it.versions).values,
                        locales = LocaleListCompat.getDefault(),
                    )
                }
            }
            .flowOn(dispatcher)

    /** @throws IncompleteDiffException if a diff can't be applied without the full index. */
    suspend fun applyIndex(repositoryId: Long, info: IndexInfo, content: IndexContent) =
        withContext(dispatcher) {
            database.transaction {
                // The repository may have been removed while its index was downloading
                database.repositoryQueries.selectById(repositoryId).executeAsOneOrNull()
                    ?: return@transaction

                val locales = LocaleListCompat.getDefault()
                when (content) {
                    is IndexContent.Full -> {
                        queries.deleteByRepository(repositoryId)
                        content.apps.forEach {
                            upsert(repositoryId, it, locales)
                        }
                    }

                    is IndexContent.Diff -> content.changes.forEach { [packageName, change] ->
                        applyChange(repositoryId, packageName, change, locales)
                    }
                }

                database.repositoryQueries.setIndexed(
                    name = info.name,
                    fingerprint = info.fingerprint,
                    timestamp = info.timestamp,
                    sdk = info.sdk,
                    id = repositoryId,
                )
            }
        }

    private fun applyChange(
        repositoryId: Long,
        packageName: String,
        change: AppChange?,
        locales: LocaleListCompat,
    ) {
        if (change == null) {
            queries.delete(repositoryId, packageName)
            return
        }
        val current = queries.selectForDiff(repositoryId, packageName).executeAsOneOrNull()?.let {
            IndexedApp(packageName, decodeMetadata(it.metadata), decodeVersions(it.versions))
        }
        val app = change.applyTo(packageName, current)
        if (app == null) {
            queries.delete(repositoryId, packageName)
        } else {
            upsert(repositoryId, app, locales)
        }
    }

    private fun upsert(repositoryId: Long, app: IndexedApp, locales: LocaleListCompat) {
        val name = app.metadata.name.getBestLocale(locales) ?: app.packageName
        val summary = app.metadata.summary.getBestLocale(locales)
        queries.delete(repositoryId, app.packageName)
        queries.insert(
            repository_id = repositoryId,
            package_name = app.packageName,
            name = name,
            compact_name = name.searchWords().joinToString(""),
            summary = summary,
            icon = app.metadata.icon.getBestLocale(locales)?.serialize(),
            metadata = json.encodeToString(MetadataV2.serializer(), app.metadata),
            versions = json.encodeToString(versionsSerializer, app.versions),
            name_terms = searchTerms(name),
            summary_terms = searchTerms(summary.orEmpty()),
            package_name_terms = searchTerms(app.packageName),
        )
    }

    private fun decodeMetadata(metadata: String): MetadataV2 =
        json.decodeFromString(MetadataV2.serializer(), metadata)

    private fun decodeVersions(versions: String): Map<String, PackageVersionV2> =
        json.decodeFromString(versionsSerializer, versions)
}

private val versionsSerializer = MapSerializer(String.serializer(), PackageVersionV2.serializer())

data class IndexInfo(val name: String, val fingerprint: String, val timestamp: Long, val sdk: Long)

sealed interface IndexContent {
    data class Full(val apps: List<IndexedApp>) : IndexContent

    /** Changes by package name, null if the app was removed. */
    data class Diff(val changes: Map<String, AppChange?>) : IndexContent
}
