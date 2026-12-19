package dev.hasali.cronus

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.data.CronusDatabase
import dev.hasali.cronus.data.RepositoryStore
import dev.hasali.cronus.index.IndexUpdater
import dev.hasali.cronus.index.WatchAppChecker
import java.io.File
import org.fdroid.CompatibilityCheckerImpl
import org.fdroid.download.HttpManager

class CronusApplication : Application() {
    val database: CronusDatabase by lazy {
        val schema = CronusDatabase.Schema
        val callback = object : AndroidSqliteDriver.Callback(schema) {
            override fun onOpen(db: SupportSQLiteDatabase) {
                db.setForeignKeyConstraintsEnabled(true)
            }
        }
        CronusDatabase(AndroidSqliteDriver(schema, this, "cronus.db", callback = callback))
    }

    val repositoryStore: RepositoryStore by lazy {
        RepositoryStore(database.repositoryQueries)
    }

    val appStore: AppStore by lazy { AppStore(database) }

    val indexUpdater: IndexUpdater by lazy {
        IndexUpdater(
            repositoryStore,
            appStore,
            HttpManager(userAgent = "Cronus"),
            WatchAppChecker(CompatibilityCheckerImpl(packageManager)),
            File(cacheDir, "indexes"),
        )
    }
}
