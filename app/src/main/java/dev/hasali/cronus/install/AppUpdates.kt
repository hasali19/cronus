package dev.hasali.cronus.install

import dev.hasali.cronus.data.AppRelease
import dev.hasali.cronus.data.AppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Finds the installed apps that have a newer version in the repositories. */
class AppUpdates(
    private val appStore: AppStore,
    private val installedApps: InstalledApps,
    private val appInstaller: AppInstaller,
    private val notifications: UpdateNotifications,
) {
    private val notificationMutex = Mutex()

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

    /**
     * Notifies about the updates that are deferred or accepted by the [filter]. Unless [repeat] is
     * true, updates that the user was already notified about are ignored.
     */
    suspend fun notifyAvailable(
        repeat: Boolean,
        filter: (AppRelease) -> Boolean = { true },
    ) = notificationMutex.withLock {
        val updates = observe().first()
        val states = appInstaller.states.value
        notifications.showAvailable(
            updates.filter {
                val state = states[it.app.packageName]
                state is InstallState.Deferred || (!state.isActive && filter(it))
            },
            repeat,
        )
    }

    /** Removes the updates that were installed since from the notification. */
    suspend fun refreshNotification() = notificationMutex.withLock {
        if (notifications.isAvailableShown) notifications.retainAvailable(observe().first())
    }

    /** The system rejects updates with a different signature, such as for apps from other stores. */
    private fun AppRelease.canReplaceInstalled(): Boolean =
        signers.all { installedApps.isSignedBy(app.packageName, it) }
}
