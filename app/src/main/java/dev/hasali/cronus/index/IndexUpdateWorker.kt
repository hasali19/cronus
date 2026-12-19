package dev.hasali.cronus.index

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.hasali.cronus.CronusApplication

/** Keeps the update going when the screen turns off, which would otherwise freeze the app. */
class IndexUpdateWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        (applicationContext as CronusApplication).indexUpdater.updateAll()
        return Result.success()
    }

    companion object {
        fun start(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "update-indexes",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<IndexUpdateWorker>().build(),
            )
        }
    }
}
