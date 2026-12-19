package dev.hasali.cronus.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.hasali.cronus.CronusApplication
import kotlinx.coroutines.launch

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val application = context.applicationContext as CronusApplication
        application.appInstaller.onResult(intent)
        val result = goAsync()
        application.scope.launch {
            try {
                application.appUpdates.refreshNotification()
            } finally {
                result.finish()
            }
        }
    }
}
