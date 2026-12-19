package dev.hasali.cronus.data

import java.net.URI
import java.net.URISyntaxException

data class RepositoryAddress(val url: String, val host: String, val fingerprint: String?)

/**
 * Accepts the forms F-Droid repos are usually shared in, e.g. `fdroidrepos://example.org/repo`
 * or `https://example.org/repo?fingerprint=ABCD...`, and normalises them.
 */
fun parseRepositoryAddress(input: String): RepositoryAddress? {
    var text = input.trim()
    if (text.isEmpty()) return null

    text = when {
        text.startsWith("fdroidrepos://", ignoreCase = true) -> "https://" + text.substring(14)
        text.startsWith("fdroidrepo://", ignoreCase = true) -> "http://" + text.substring(13)
        !text.contains("://") -> "https://$text"
        else -> text
    }

    val uri = try {
        URI(text)
    } catch (_: URISyntaxException) {
        return null
    }

    val scheme = uri.scheme?.lowercase()
    if (scheme != "https" && scheme != "http") return null
    val host = uri.host?.lowercase() ?: return null

    val port = if (uri.port == -1) "" else ":${uri.port}"
    val path = uri.rawPath.orEmpty().trimEnd('/')
    val fingerprint = uri.rawQuery
        ?.split('&')
        ?.map { it.split('=', limit = 2) }
        ?.firstOrNull { it.size == 2 && it[0].equals("fingerprint", ignoreCase = true) }
        ?.let { normalizeFingerprint(it[1]) }

    return RepositoryAddress(url = "$scheme://$host$port$path", host = host, fingerprint = fingerprint)
}

/** Returns the fingerprint as 64 uppercase hex characters, or null if it isn't a SHA-256 digest. */
fun normalizeFingerprint(input: String): String? {
    val hex = input.filterNot { it.isWhitespace() || it == ':' }.uppercase()
    return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
}
