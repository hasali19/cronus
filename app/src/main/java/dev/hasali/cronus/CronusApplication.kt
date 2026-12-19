package dev.hasali.cronus

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.key.Keyer
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.data.CronusDatabase
import dev.hasali.cronus.data.RepositoryStore
import dev.hasali.cronus.index.IndexUpdateWorker
import dev.hasali.cronus.index.IndexUpdater
import dev.hasali.cronus.index.WatchAppChecker
import dev.hasali.cronus.install.AppInstaller
import dev.hasali.cronus.install.AppUpdates
import dev.hasali.cronus.install.InstalledApps
import dev.hasali.cronus.install.UpdateNotifications
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.fdroid.CompatibilityCheckerImpl
import org.fdroid.download.DownloadRequest
import org.fdroid.download.HttpManager
import org.fdroid.download.coil.DownloadRequestFetcher

class CronusApplication : Application(), SingletonImageLoader.Factory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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

    val appStore: AppStore by lazy { AppStore(database.appQueries) }

    private val httpManager: HttpManager by lazy { HttpManager(userAgent = "Cronus") }

    val indexUpdater: IndexUpdater by lazy {
        IndexUpdater(
            database,
            repositoryStore,
            appStore,
            httpManager,
            WatchAppChecker(CompatibilityCheckerImpl(packageManager)),
            File(cacheDir, "indexes"),
        )
    }

    val updateNotifications: UpdateNotifications by lazy { UpdateNotifications(this) }

    val appInstaller: AppInstaller by lazy {
        AppInstaller(this, appStore, httpManager, updateNotifications, File(cacheDir, "apks"))
    }

    val installedApps: InstalledApps by lazy { InstalledApps(this) }

    val appUpdates: AppUpdates by lazy {
        AppUpdates(appStore, installedApps, appInstaller, updateNotifications)
    }

    override fun onCreate() {
        super.onCreate()
        IndexUpdateWorker.schedulePeriodic(this)
        scope.launch { updateNotifications.showProgress(appInstaller.states) }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(DownloadRequestFetcher.Factory(httpManager))
                // Without a key, icons aren't cached in memory
                add(Keyer<DownloadRequest> { request, _ -> request.indexFile.sha256 })
            }
            .build()
}
