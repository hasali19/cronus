package dev.hasali.cronus.install

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.hasali.cronus.CronusApplication
import dev.hasali.cronus.data.AppRelease
import dev.hasali.cronus.wifiConstraints
import kotlinx.coroutines.flow.first

/** Installs the updates that don't need the user, and notifies about the others. */
class AutoUpdateWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    private val application = applicationContext as CronusApplication
    private val appInstaller = application.appInstaller

    override suspend fun doWork(): Result {
        val states = appInstaller.states.value
        val packageNames = application.appUpdates.observe().first()
            .filter { canInstall(it) && states[it.app.packageName] !is InstallState.Deferred }
            .map { it.app.packageName }
            // Updating Cronus stops this worker
            .sortedBy { it == application.packageName }
            .filter { appInstaller.claim(it) }
        try {
            packageNames.forEach { appInstaller.installAutomatically(it) }
        } finally {
            appInstaller.releaseWaiting(packageNames)
        }

        application.appUpdates.notifyAvailable(repeat = false) { !canInstall(it) }
        return Result.success()
    }

    private fun canInstall(release: AppRelease): Boolean {
        val packageName = release.app.packageName
        return application.installedApps.canUpdateSilently(packageName, release.targetSdk) &&
            !appInstaller.needsUserAction(packageName)
    }

    companion object {
        /** If already running, it runs again afterwards to include updates found in the meantime. */
        fun start(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "auto-update",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<AutoUpdateWorker>()
                    .setConstraints(wifiConstraints())
                    .build(),
            )
        }
    }
}
