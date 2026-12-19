package dev.hasali.cronus.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.fdroid.index.IndexParser
import org.fdroid.index.v2.MetadataV2
import org.fdroid.index.v2.PackageVersionV2

/** [versions] holds the versions this device can install by id. */
data class IndexedApp(
    val packageName: String,
    val metadata: MetadataV2,
    val versions: Map<String, PackageVersionV2>,
)

/**
 * The changes to an app in an index diff, as JSON merge patches. [versions] is keyed by version id,
 * with null for removed versions. New versions must be left out if this device can't install them.
 */
data class AppChange(
    val isNewApp: Boolean = false,
    val metadata: JsonObject? = null,
    val versions: Map<String, JsonObject?> = emptyMap(),
) {
    /**
     * Returns the updated app, or null if it has no installable versions.
     *
     * @throws IncompleteDiffException if the diff can't be applied without the full index.
     */
    fun applyTo(packageName: String, current: IndexedApp?): IndexedApp? {
        val newVersions = current?.versions.orEmpty().toMutableMap()
        versions.forEach { (id, patch) ->
            val version = newVersions[id]
            when {
                patch == null -> newVersions -= id
                version != null || patch.isNewVersion() ->
                    newVersions[id] = version.merge(PackageVersionV2.serializer(), patch)
            }
        }
        if (newVersions.isEmpty()) return null
        if (current == null && !isNewApp) throw IncompleteDiffException(packageName)
        val newMetadata = if (current != null && metadata == null) {
            current.metadata
        } else {
            current?.metadata.merge(MetadataV2.serializer(), metadata ?: JsonObject(emptyMap()))
        }
        return IndexedApp(packageName, newMetadata, newVersions)
    }
}

/**
 * Thrown if an app that was left out of the index became installable. The diff lacks its unchanged
 * metadata.
 */
class IncompleteDiffException(packageName: String) : Exception("No metadata for $packageName")

/** Only new versions have a manifest, since a version is identified by the hash of its APK. */
fun JsonObject.isNewVersion(): Boolean = "manifest" in this

/** Applies a JSON merge patch (RFC 7396). */
fun mergePatch(target: JsonElement?, patch: JsonElement): JsonElement {
    if (patch !is JsonObject) return patch
    val result = (target as? JsonObject).orEmpty().toMutableMap()
    patch.forEach { (key, value) ->
        if (value is JsonNull) result -= key else result[key] = mergePatch(result[key], value)
    }
    return JsonObject(result)
}

private fun <T : Any> T?.merge(serializer: KSerializer<T>, patch: JsonObject): T {
    val json = IndexParser.json
    val target = this?.let { json.encodeToJsonElement(serializer, it).jsonObject }
    return json.decodeFromJsonElement(serializer, mergePatch(target, patch))
}
