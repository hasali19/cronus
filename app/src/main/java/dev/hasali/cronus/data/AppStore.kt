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
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.fdroid.LocaleChooser.getBestLocale
import org.fdroid.index.IndexParser
import org.fdroid.index.v2.FileV2
import org.fdroid.index.v2.MetadataV2
import org.fdroid.index.v2.PackageVersionV2

class AppStore(
    private val queries: AppQueries,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = IndexParser.json

    /** Finds the apps containing every word of the query, best matches first. */
    fun search(query: String): Flow<List<AppListItem>> {
        val words = query.searchWords()
        if (words.isEmpty()) return flowOf(emptyList())
        val compactQuery = words.joinToString("")
        return queries.search(
            wordsMatch = words.joinToString(" ") { "$it*" },
            compactMatch = "$compactQuery*",
            compactQuery = compactQuery,
            mapper = ::appListItem,
        )
            .asFlow()
            .mapToList(dispatcher)
    }

    /** Emits the apps in alphabetical order. */
    fun observeAll(): Flow<List<AppListItem>> =
        queries.selectAll(::appListItem).asFlow().mapToList(dispatcher)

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

    /** Must be called in a transaction. */
    fun replaceAll(repositoryId: Long, apps: List<IndexedApp>) {
        val locales = LocaleListCompat.getDefault()
        queries.deleteByRepository(repositoryId)
        apps.forEach { upsert(repositoryId, it, locales) }
    }

    /**
     * Must be called in a transaction. Changes are by package name, null if the app was removed.
     *
     * @throws IncompleteDiffException if the changes can't be applied without the full index.
     */
    fun applyChanges(repositoryId: Long, changes: Map<String, AppChange?>) {
        val locales = LocaleListCompat.getDefault()
        changes.forEach { [packageName, change] ->
            applyChange(repositoryId, packageName, change, locales)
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

private fun appListItem(
    packageName: String,
    name: String,
    summary: String?,
    icon: String?,
    repositoryName: String,
    repositoryAddress: String,
) = AppListItem(
    packageName,
    name,
    summary,
    FileV2.deserialize(icon)?.toRequest(repositoryAddress),
    repositoryName,
)

private val versionsSerializer = MapSerializer(String.serializer(), PackageVersionV2.serializer())
