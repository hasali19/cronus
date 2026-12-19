package dev.hasali.cronus.install

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.hasali.cronus.CronusApplication

/** Keeps the download going when the screen turns off, which would otherwise freeze the app. */
class InstallWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val packageName = checkNotNull(inputData.getString(PACKAGE_NAME))
        (applicationContext as CronusApplication).appInstaller.install(packageName)
        return Result.success()
    }

    companion object {
        private const val PACKAGE_NAME = "packageName"

        fun start(context: Context, packageName: String) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "install-$packageName",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<InstallWorker>()
                    .setInputData(workDataOf(PACKAGE_NAME to packageName))
                    .build(),
            )
        }
    }
}
