package dev.hasali.cronus.index

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.hasali.cronus.CronusApplication
import java.time.Duration

/** Keeps the update going when the screen turns off, which would otherwise freeze the app. */
class IndexUpdateWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val indexUpdater = (applicationContext as CronusApplication).indexUpdater
        val repositoryId = inputData.getLong(REPOSITORY_ID, ALL_REPOSITORIES)
        if (repositoryId == ALL_REPOSITORIES) {
            indexUpdater.updateAll()
        } else {
            indexUpdater.update(repositoryId)
        }
        return Result.success()
    }

    companion object {
        private const val REPOSITORY_ID = "repositoryId"
        private const val ALL_REPOSITORIES = -1L
        private val PERIOD = Duration.ofHours(6)

        fun startAll(context: Context) = enqueue(context, "update-all", ALL_REPOSITORIES)

        fun start(context: Context, repositoryId: Long) =
            enqueue(context, "update-$repositoryId", repositoryId)

        fun schedulePeriodic(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "update-periodic",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<IndexUpdateWorker>(PERIOD)
                    .setInitialDelay(PERIOD)
                    .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                    .build(),
            )
        }

        private fun enqueue(context: Context, name: String, repositoryId: Long) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                name,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<IndexUpdateWorker>()
                    .setInputData(workDataOf(REPOSITORY_ID to repositoryId))
                    .build(),
            )
        }
    }
}
