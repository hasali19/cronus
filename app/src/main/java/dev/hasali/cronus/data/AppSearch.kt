package dev.hasali.cronus.data

import java.text.Normalizer
import org.fdroid.download.DownloadRequest

data class AppSearchResult(
    val packageName: String,
    val name: String,
    val summary: String?,
    val icon: DownloadRequest?,
    val repositoryName: String,
)

/**
 * Returns the text to index. FTS4 only matches the beginning of words, so compound words are also
 * split ("ImmichWear" gives "immich" and "wear") and the whole text is also joined, which lets
 * "fdroid" match F-Droid.
 */
fun searchTerms(text: String): String {
    val words = text.searchWords()
    val parts = text.replace(CASE_BOUNDARY, " ").searchWords()
    return (words + parts + words.joinToString("")).distinct().joinToString(" ")
}

/** Splits text into lowercase words without punctuation or diacritics. */
fun String.searchWords(): List<String> =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .lowercase()
        .split(NON_ALPHANUMERIC)
        .filter { it.isNotEmpty() }

private val CASE_BOUNDARY = Regex("(?<=\\p{Ll})(?=\\p{Lu})|(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})")
private val DIACRITICS = Regex("\\p{Mn}+")
private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
