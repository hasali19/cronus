package dev.hasali.cronus.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.hasali.cronus.CronusApplication

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as CronusApplication).appInstaller.onSessionResult(intent)
    }
}
