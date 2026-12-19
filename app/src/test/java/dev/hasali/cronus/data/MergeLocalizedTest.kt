package dev.hasali.cronus.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class MergeLocalizedTest {
    private val current = mapOf("en-US" to "Name", "de" to "Alt")

    @Test
    fun `keeps current values when the field is unchanged`() {
        assertEquals(current, mergeLocalized(current, null))
    }

    @Test
    fun `adds, replaces and removes translations`() {
        val patch = Json.parseToJsonElement("""{"de": "Neu", "fr": "Nom", "en-US": null}""")
        assertEquals(mapOf("de" to "Neu", "fr" to "Nom"), mergeLocalized(current, patch))
    }

    @Test
    fun `clears the field when it is null`() {
        assertEquals(emptyMap<String, String>(), mergeLocalized(current, Json.parseToJsonElement("null")))
    }
}
