package dev.hasali.cronus.data

import androidx.core.os.LocaleListCompat
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.fdroid.LocaleChooser.getBestLocale
import org.fdroid.index.IndexParser
import org.fdroid.index.v2.LocalizedTextV2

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
            mapper = ::AppSearchResult,
        )
            .asFlow()
            .mapToList(dispatcher)
    }

    fun observeCount(): Flow<Long> = queries.countSearchable().asFlow().mapToOne(dispatcher)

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
        val current = queries.selectForDiff(repositoryId, packageName).executeAsOneOrNull()
        val currentVersions = current?.installable_versions?.split(' ').orEmpty().toSet()
        val versions = currentVersions - change.removedVersions + change.installableVersions
        if (versions.isEmpty()) {
            queries.delete(repositoryId, packageName)
            return
        }
        if (current == null && !change.isNewApp) throw IncompleteDiffException(packageName)
        val app = IndexedApp(
            packageName,
            names = mergeLocalized(current?.localized_names.decode(), change.name),
            summaries = mergeLocalized(current?.localized_summaries.decode(), change.summary),
            installableVersions = versions,
        )
        upsert(repositoryId, app, locales)
    }

    private fun upsert(repositoryId: Long, app: IndexedApp, locales: LocaleListCompat) {
        val name = app.names.getBestLocale(locales) ?: app.packageName
        val summary = app.summaries.getBestLocale(locales)
        queries.delete(repositoryId, app.packageName)
        queries.insert(
            repository_id = repositoryId,
            package_name = app.packageName,
            name = name,
            compact_name = name.searchWords().joinToString(""),
            summary = summary,
            localized_names = app.names.encode(),
            localized_summaries = app.summaries.encode(),
            installable_versions = app.installableVersions.joinToString(" "),
            name_terms = searchTerms(name),
            summary_terms = searchTerms(summary.orEmpty()),
            package_name_terms = searchTerms(app.packageName),
        )
    }

    private fun LocalizedTextV2.encode(): String =
        JsonObject(mapValues { JsonPrimitive(it.value) }).toString()

    private fun String?.decode(): LocalizedTextV2 {
        if (this == null) return emptyMap()
        return json.parseToJsonElement(this).jsonObject.mapValues { it.value.jsonPrimitive.content }
    }
}

data class IndexInfo(val name: String, val fingerprint: String, val timestamp: Long, val sdk: Long)

data class IndexedApp(
    val packageName: String,
    val names: LocalizedTextV2,
    val summaries: LocalizedTextV2,
    val installableVersions: Set<String>,
)

/** [name] and [summary] are JSON merge patches. */
data class AppChange(
    val isNewApp: Boolean = false,
    val name: JsonElement? = null,
    val summary: JsonElement? = null,
    val installableVersions: Set<String> = emptySet(),
    val removedVersions: Set<String> = emptySet(),
)

sealed interface IndexContent {
    data class Full(val apps: List<IndexedApp>) : IndexContent

    /** Changes by package name, null if the app was removed. */
    data class Diff(val changes: Map<String, AppChange?>) : IndexContent
}

/**
 * Thrown if an app that was left out of the index became installable. The diff lacks its unchanged
 * metadata.
 */
class IncompleteDiffException(packageName: String) : Exception("No metadata for $packageName")

/** Applies a JSON merge patch (RFC 7396), which is the format of index diffs. */
fun mergeLocalized(current: LocalizedTextV2, patch: JsonElement?): LocalizedTextV2 = when (patch) {
    null -> current
    is JsonNull -> emptyMap()
    else -> buildMap {
        putAll(current)
        patch.jsonObject.forEach { (locale, value) ->
            val text = value.jsonPrimitive.contentOrNull
            if (text == null) remove(locale) else put(locale, text)
        }
    }
}
