package dev.hasali.cronus.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Functions that don't suspend block the thread, so that they can be used in transactions. */
class RepositoryStore(
    private val queries: RepositoryQueries,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    fun observeAll(): Flow<List<Repository>> =
        queries.selectAll().asFlow().mapToList(dispatcher)

    suspend fun getEnabled(): List<Repository> = withContext(dispatcher) {
        queries.selectEnabled().executeAsList()
    }

    /** Only includes enabled repositories. */
    suspend fun getNeverUpdated(): List<Repository> = withContext(dispatcher) {
        queries.selectNeverUpdated().executeAsList()
    }

    fun get(id: Long): Repository? = queries.selectById(id).executeAsOneOrNull()

    fun observe(id: Long): Flow<Repository?> =
        queries.selectById(id).asFlow().mapToOneOrNull(dispatcher)

    suspend fun exists(address: String): Boolean = withContext(dispatcher) {
        queries.existsByAddress(address).executeAsOne()
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = withContext(dispatcher) {
        queries.setEnabled(enabled, id)
    }

    /** Must be called in a transaction. Returns the id of the new repository. */
    fun insert(name: String, address: String, fingerprint: String?): Long {
        queries.insert(name, address, fingerprint)
        return queries.lastInsertRowId().executeAsOne()
    }

    fun setIndexed(id: Long, info: IndexInfo) {
        queries.setIndexed(info.name, info.fingerprint, info.timestamp, info.sdk, id)
    }

    fun setLastUpdated(id: Long, timestamp: Long) {
        queries.setLastUpdated(timestamp, id)
    }

    suspend fun delete(repository: Repository) = withContext(dispatcher) {
        require(!repository.official) { "The official repository cannot be removed" }
        queries.delete(repository.id)
    }
}

data class IndexInfo(val name: String, val fingerprint: String, val timestamp: Long, val sdk: Long)
