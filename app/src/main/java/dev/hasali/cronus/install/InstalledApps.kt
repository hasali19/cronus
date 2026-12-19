package dev.hasali.cronus.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** [launchIntent] is null for apps without a launcher activity, such as watch faces. */
data class InstalledApp(
    val versionCode: Long,
    val launchIntent: Intent?,
    val isSystemApp: Boolean,
)

class InstalledApps(private val context: Context) {
    /** Emits null if the app isn't installed. */
    fun observe(packageName: String): Flow<InstalledApp?> = packageChanges(packageName)
        .conflate()
        .map { get(packageName) }
        .flowOn(Dispatchers.IO)

    private fun get(packageName: String): InstalledApp? {
        val packageManager = context.packageManager
        val info = try {
            packageManager.getPackageInfo(packageName, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        return InstalledApp(
            PackageInfoCompat.getLongVersionCode(info),
            packageManager.getLaunchIntentForPackage(packageName),
            isSystemApp = info.applicationInfo?.let { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
                ?: false,
        )
    }

    /** Also emits once when collected. */
    private fun packageChanges(packageName: String): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.data?.schemeSpecificPart == packageName) trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        send(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }
}
