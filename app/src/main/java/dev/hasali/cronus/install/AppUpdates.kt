package dev.hasali.cronus.install

import dev.hasali.cronus.data.AppRelease
import dev.hasali.cronus.data.AppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Finds the installed apps that have a newer version in the repositories. */
class AppUpdates(private val appStore: AppStore, private val installedApps: InstalledApps) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<List<AppRelease>> = installedApps.observeVersions()
        .flatMapLatest { installed ->
            appStore.observeReleases(installed.keys).map { releases ->
                releases.filter {
                    it.versionCode > installed.getValue(it.app.packageName) && it.canReplaceInstalled()
                }
            }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    /** The system rejects updates with a different signature, such as for apps from other stores. */
    private fun AppRelease.canReplaceInstalled(): Boolean =
        signers.all { installedApps.isSignedBy(app.packageName, it) }
}
