package dev.hasali.cronus.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class RepositoryStore(
    private val queries: RepositoryQueries,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    sealed interface AddResult {
        data class Added(val id: Long) : AddResult
        data object AlreadyExists : AddResult
    }

    fun observeAll(): Flow<List<Repository>> =
        queries.selectAll().asFlow().mapToList(dispatcher)

    suspend fun getEnabled(): List<Repository> = withContext(dispatcher) {
        queries.selectEnabled().executeAsList()
    }

    fun observe(id: Long): Flow<Repository?> =
        queries.selectById(id).asFlow().mapToOneOrNull(dispatcher)

    suspend fun add(name: String, address: String, fingerprint: String?): AddResult =
        withContext(dispatcher) {
            queries.transactionWithResult {
                if (queries.existsByAddress(address).executeAsOne()) {
                    AddResult.AlreadyExists
                } else {
                    queries.insert(name, address, fingerprint)
                    AddResult.Added(queries.lastInsertRowId().executeAsOne())
                }
            }
        }

    suspend fun setEnabled(id: Long, enabled: Boolean) = withContext(dispatcher) {
        queries.setEnabled(enabled, id)
    }

    suspend fun delete(repository: Repository) = withContext(dispatcher) {
        require(!repository.official) { "The official repository cannot be removed" }
        queries.delete(repository.id)
    }
}
