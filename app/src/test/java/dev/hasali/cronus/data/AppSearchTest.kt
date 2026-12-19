package dev.hasali.cronus.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.util.Properties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.fdroid.download.DownloadRequest
import org.fdroid.download.Mirror
import org.fdroid.index.v2.FileV2
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AppSearchTest {
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
    )
    private lateinit var database: CronusDatabase

    @Before
    fun setUp() {
        CronusDatabase.Schema.create(driver)
        database = CronusDatabase(driver)
        insert("org.schabi.newpipe", "NewPipe", "Lightweight YouTube frontend")
        insert("de.danoeh.antennapod", "AntennaPod", "Podcast manager and player")
        insert("org.fdroid.fdroid", "F-Droid", "The app store")
        insert("org.tube", "Tubular", "Fork of NewPipe")
        insert("org.cafe", "Café", null)
        insert("app.immichwear", "Photos ImmichWear", null)
    }

    @After
    fun tearDown() = driver.close()

    @Test
    fun `ignores spacing, punctuation, case and diacritics`() {
        assertEquals(listOf("AntennaPod"), search("antenna pod"))
        assertEquals(listOf("AntennaPod"), search("antennapod"))
        assertEquals(listOf("F-Droid"), search("fdroid"))
        assertEquals(listOf("F-Droid"), search("F Droid"))
        assertEquals(listOf("Café"), search("CAFE"))
    }

    @Test
    fun `matches parts of compound words and unfinished words`() {
        assertEquals(listOf("Photos ImmichWear"), search("wear"))
        assertEquals(listOf("Photos ImmichWear"), search("immichwear"))
        assertEquals(listOf("AntennaPod"), search("ante"))
    }

    @Test
    fun `ranks name matches above summary matches`() {
        assertEquals(listOf("NewPipe", "Tubular"), search("new pipe"))
        insert("org.a", "A", "Plays a podcast")
        insert("org.b", "My Podcast App", null)
        insert("org.c", "Podcasts for everyone", null)
        insert("org.d", "Podcast", null)
        assertEquals(
            listOf("Podcast", "Podcasts for everyone", "My Podcast App", "A", "AntennaPod"),
            search("podcast"),
        )
    }

    @Test
    fun `requires every word to match`() {
        assertEquals(listOf("AntennaPod"), search("podcast player"))
        assertEquals(emptyList<String>(), search("podcast youtube"))
    }

    @Test
    fun `treats query syntax as text`() {
        assertEquals(emptyList<String>(), search(" - "))
        assertEquals(emptyList<String>(), search("newpipe OR antennapod"))
        assertEquals(listOf("AntennaPod"), search("\"antennapod* ("))
        assertEquals(emptyList<String>(), search("name:antennapod"))
    }

    @Test
    fun `uses the first enabled repository for duplicate packages`() {
        val other = addRepository()
        insert("org.schabi.newpipe", "NewPipe", null, other)
        assertEquals(listOf("F-Droid"), results("schabi").map { it.repositoryName })

        database.repositoryQueries.setEnabled(false, OFFICIAL)
        assertEquals(listOf("other"), results("schabi").map { it.repositoryName })
        assertEquals(emptyList<String>(), search("antennapod"))
    }

    @Test
    fun `returns icons from the repository of the app`() {
        val icon = FileV2("/icons/icon.png", sha256 = "abc", size = 1)
        insert("org.icon", "Icon", null, addRepository(), icon)
        assertEquals(
            DownloadRequest(icon, listOf(Mirror("https://example.org/repo"))),
            results("icon").single().icon,
        )
        assertNull(results("antennapod").single().icon)
    }

    @Test
    fun `lists every app once in alphabetical order`() {
        val other = addRepository()
        insert("org.eclair", "éclair", null, other)
        insert("org.schabi.newpipe", "NewPipe", null, other)
        assertEquals(
            listOf(
                "AntennaPod",
                "Café",
                "éclair",
                "F-Droid",
                "NewPipe",
                "Photos ImmichWear",
                "Tubular",
            ),
            allApps(),
        )

        database.repositoryQueries.setEnabled(false, OFFICIAL)
        assertEquals(listOf("éclair", "NewPipe"), allApps())
    }

    @Test
    fun `returns the suggested version of the requested apps`() {
        insert("org.a", "A", null, versions = """{"v1": ${version(1)}, "v2": ${version(2)}}""")
        val release = runBlocking {
            AppStore(database.appQueries).observeReleases(setOf("org.a", "org.unknown")).first()
        }.single()
        assertEquals("A", release.app.name)
        assertEquals("2.0", release.versionName)
        assertEquals(2L, release.versionCode)
        assertEquals(listOf("signer2"), release.signers)
    }

    @Test
    fun `removes deleted apps from the search index`() {
        val other = addRepository()
        insert("org.other", "Other", null, other)
        assertEquals(7L, indexedCount())
        database.repositoryQueries.delete(other)
        assertEquals(6L, indexedCount())
        database.appQueries.delete(OFFICIAL, "org.cafe")
        assertEquals(5L, indexedCount())
        database.appQueries.deleteByRepository(OFFICIAL)
        assertEquals(0L, indexedCount())
    }

    private fun search(query: String) = results(query).map { it.name }

    private fun results(query: String) = runBlocking { AppStore(database.appQueries).search(query).first() }

    private fun allApps() =
        runBlocking { AppStore(database.appQueries).observeAll().first() }.map { it.name }

    private fun addRepository(): Long {
        database.repositoryQueries.insert("other", "https://example.org/repo", null)
        return database.repositoryQueries.selectAll().executeAsList().single { !it.official }.id
    }

    private fun version(code: Long) = """
        {
            "added": 1,
            "file": {"name": "/app.apk", "sha256": "abc", "size": 10},
            "manifest": {
                "versionName": "$code.0",
                "versionCode": $code,
                "signer": {"sha256": ["signer$code"]}
            }
        }
    """

    private fun indexedCount() = driver.executeQuery(
        null,
        "SELECT COUNT(*) FROM app_search",
        { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0))
        },
        0,
    ).value

    private fun insert(
        packageName: String,
        name: String,
        summary: String?,
        repositoryId: Long = OFFICIAL,
        icon: FileV2? = null,
        versions: String = "{}",
    ) {
        database.appQueries.insert(
            repository_id = repositoryId,
            package_name = packageName,
            name = name,
            compact_name = name.searchWords().joinToString(""),
            summary = summary,
            icon = icon?.serialize(),
            metadata = "{}",
            versions = versions,
            name_terms = searchTerms(name),
            summary_terms = searchTerms(summary.orEmpty()),
            package_name_terms = searchTerms(packageName),
        )
    }

    private companion object {
        const val OFFICIAL = 1L
    }
}
