package dev.hasali.cronus.data

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.fdroid.index.IndexParser
import org.fdroid.index.v2.MetadataV2
import org.fdroid.index.v2.PackageVersionV2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AppChangeTest {
    private val current = IndexedApp(
        "org.app",
        MetadataV2(
            name = mapOf("en-US" to "Name", "de" to "Alt"),
            added = 1,
            lastUpdated = 1,
            license = "MIT",
        ),
        mapOf("v1" to version(1)),
    )

    @Test
    fun `merges metadata and keeps unchanged fields`() {
        val change = AppChange(
            metadata = parse("""{"name": {"de": "Neu", "fr": "Nom", "en-US": null}, "license": null, "lastUpdated": 2}"""),
        )
        val expected = MetadataV2(
            name = mapOf("de" to "Neu", "fr" to "Nom"),
            added = 1,
            lastUpdated = 2,
        )
        assertEquals(current.copy(metadata = expected), change.applyTo("org.app", current))
    }

    @Test
    fun `adds, changes and removes versions`() {
        val change = AppChange(
            versions = mapOf(
                "v1" to parse("""{"whatsNew": {"en-US": "Fixes"}}"""),
                "v2" to parse(versionJson(2)),
            ),
        )
        val updated = change.applyTo("org.app", current)!!
        assertEquals(
            mapOf("v1" to version(1).copy(whatsNew = mapOf("en-US" to "Fixes")), "v2" to version(2)),
            updated.versions,
        )

        val removal = AppChange(versions = mapOf("v1" to null))
        assertEquals(setOf("v2"), removal.applyTo("org.app", updated)!!.versions.keys)
        assertNull(removal.applyTo("org.app", current))
    }

    @Test
    fun `ignores changes to apps and versions that were left out`() {
        val change = AppChange(
            metadata = parse("""{"license": "MIT"}"""),
            versions = mapOf("v9" to parse("""{"whatsNew": {"en-US": "Fixes"}}""")),
        )
        assertNull(change.applyTo("org.other", null))
        assertEquals(current, change.applyTo("org.app", current))
    }

    @Test
    fun `adds new apps but needs the full index for ones that were left out`() {
        val versions = mapOf("v1" to parse(versionJson(1)))
        val newApp = AppChange(
            isNewApp = true,
            metadata = parse("""{"added": 1, "lastUpdated": 1, "license": null}"""),
            versions = versions,
        )
        assertEquals(
            IndexedApp("org.new", MetadataV2(added = 1, lastUpdated = 1), mapOf("v1" to version(1))),
            newApp.applyTo("org.new", null),
        )
        assertThrows(IncompleteDiffException::class.java) {
            AppChange(versions = versions).applyTo("org.new", null)
        }
    }

    @Test
    fun `rejects patches with invalid results`() {
        assertThrows(SerializationException::class.java) {
            AppChange(metadata = parse("""{"added": null}""")).applyTo("org.app", current)
        }
    }

    @Test
    fun `suggests the latest stable version`() {
        val beta = version(3).copy(releaseChannels = listOf("Beta"))
        assertEquals(2, listOf(version(1), beta, version(2)).suggested().versionCode)
        assertEquals(3, listOf(beta).suggested().versionCode)
    }

    private fun version(code: Long): PackageVersionV2 =
        IndexParser.json.decodeFromString(PackageVersionV2.serializer(), versionJson(code))

    private fun versionJson(code: Long) = """
        {
            "added": $code,
            "file": {"name": "/app.apk", "sha256": "v$code", "size": 10},
            "manifest": {"versionName": "$code.0", "versionCode": $code}
        }
    """

    private fun parse(json: String): JsonObject = IndexParser.json.parseToJsonElement(json).jsonObject
}
