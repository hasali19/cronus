package dev.hasali.cronus.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepositoryAddressTest {
    private val fingerprint = "43238D512C1E5EB2D6569F4A3AFBF5523418B82E0A3ED1552770ABB9A9C9CCAB"

    @Test
    fun `adds https scheme and strips trailing slash`() {
        val parsed = parseRepositoryAddress("  Example.org/fdroid/repo/ ")!!
        assertEquals("https://example.org/fdroid/repo", parsed.url)
        assertEquals("example.org", parsed.host)
        assertNull(parsed.fingerprint)
    }

    @Test
    fun `extracts fingerprint from query`() {
        val parsed = parseRepositoryAddress("https://example.org:8443/repo?fingerprint=${fingerprint.lowercase()}")!!
        assertEquals("https://example.org:8443/repo", parsed.url)
        assertEquals(fingerprint, parsed.fingerprint)
    }

    @Test
    fun `converts fdroidrepos scheme`() {
        assertEquals("https://example.org/repo", parseRepositoryAddress("fdroidrepos://example.org/repo")!!.url)
        assertEquals("http://example.org/repo", parseRepositoryAddress("fdroidrepo://example.org/repo")!!.url)
    }

    @Test
    fun `rejects invalid addresses`() {
        assertNull(parseRepositoryAddress(""))
        assertNull(parseRepositoryAddress("ftp://example.org/repo"))
        assertNull(parseRepositoryAddress("https://"))
        assertNull(parseRepositoryAddress("not a url"))
    }

    @Test
    fun `normalizes fingerprints`() {
        val colons = fingerprint.chunked(2).joinToString(":")
        assertEquals(fingerprint, normalizeFingerprint(colons.lowercase()))
        assertNull(normalizeFingerprint("ABCD"))
        assertNull(normalizeFingerprint("Z".repeat(64)))
    }
}
