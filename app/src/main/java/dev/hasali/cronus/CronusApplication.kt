package dev.hasali.cronus

import android.app.Application
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import dev.hasali.cronus.data.CronusDatabase
import dev.hasali.cronus.data.RepositoryStore

class CronusApplication : Application() {
    val database: CronusDatabase by lazy {
        CronusDatabase(AndroidSqliteDriver(CronusDatabase.Schema, this, "cronus.db"))
    }

    val repositoryStore: RepositoryStore by lazy {
        RepositoryStore(database.repositoryQueries)
    }
}
