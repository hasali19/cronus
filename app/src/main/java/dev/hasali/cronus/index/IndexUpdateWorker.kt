package dev.hasali.cronus.index

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.hasali.cronus.CronusApplication
import dev.hasali.cronus.install.AutoUpdateWorker
import dev.hasali.cronus.wifiConstraints
import java.time.Duration

/** Keeps the update going when the screen turns off, which would otherwise freeze the app. */
class IndexUpdateWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val application = applicationContext as CronusApplication
        val indexUpdater = application.indexUpdater
        val repositoryId = inputData.getLong(REPOSITORY_ID, ALL_REPOSITORIES)
        val updated = if (repositoryId == ALL_REPOSITORIES) {
            indexUpdater.updateAll()
        } else {
            indexUpdater.update(repositoryId)
        }
        if (updated) {
            if (inputData.getBoolean(SCHEDULED, false)) {
                AutoUpdateWorker.start(applicationContext)
            } else {
                application.appUpdates.notifyAvailable(repeat = true)
            }
        }
        return Result.success()
    }

    companion object {
        private const val REPOSITORY_ID = "repositoryId"
        private const val SCHEDULED = "scheduled"
        private const val ALL_REPOSITORIES = -1L
        private val PERIOD = Duration.ofHours(6)

        fun startAll(context: Context) = enqueue(context, "update-all", ALL_REPOSITORIES)

        fun start(context: Context, repositoryId: Long) =
            enqueue(context, "update-$repositoryId", repositoryId)

        /** For repositories that were never updated, without the user asking for it. */
        fun startAutomatically(context: Context, repositoryId: Long) =
            enqueue(context, "update-new-$repositoryId", repositoryId, wifiConstraints())

        fun schedulePeriodic(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "update-periodic",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<IndexUpdateWorker>(PERIOD)
                    .setInitialDelay(PERIOD)
                    .setConstraints(wifiConstraints())
                    .setInputData(workDataOf(SCHEDULED to true))
                    .build(),
            )
        }

        private fun enqueue(
            context: Context,
            name: String,
            repositoryId: Long,
            constraints: Constraints = Constraints.NONE,
        ) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                name,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<IndexUpdateWorker>()
                    .setConstraints(constraints)
                    .setInputData(workDataOf(REPOSITORY_ID to repositoryId))
                    .build(),
            )
        }
    }
}
