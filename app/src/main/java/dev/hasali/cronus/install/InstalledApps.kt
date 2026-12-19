package dev.hasali.cronus.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Build.VERSION.SDK_INT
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

    /** Emits the version codes of all installed apps by package name. */
    fun observeVersions(): Flow<Map<String, Long>> = packageChanges()
        .conflate()
        .map {
            context.packageManager.getInstalledPackages(0)
                .associate { it.packageName to PackageInfoCompat.getLongVersionCode(it) }
        }
        .flowOn(Dispatchers.IO)

    fun isSignedBy(packageName: String, sha256: String): Boolean =
        context.packageManager.hasSigningCertificate(
            packageName,
            sha256.hexToByteArray(),
            PackageManager.CERT_INPUT_SHA256,
        )

    /** Whether the system should allow the update without asking the user, which isn't guaranteed. */
    fun canUpdateSilently(packageName: String, targetSdk: Int): Boolean {
        if (SDK_INT < Build.VERSION_CODES.S || targetSdk < MIN_SILENT_UPDATE_TARGET_SDK) return false
        val packageManager = context.packageManager
        if (!packageManager.canRequestPackageInstalls()) return false
        if (packageName == context.packageName) return true
        val source = packageManager.getInstallSourceInfo(packageName)
        val updateOwner = if (SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            source.updateOwnerPackageName
        } else {
            null
        }
        return (updateOwner ?: source.installingPackageName) == context.packageName
    }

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

    /** Emits for changes of any app if [packageName] is null. Also emits once when collected. */
    private fun packageChanges(packageName: String? = null): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (packageName == null || intent.data?.schemeSpecificPart == packageName) {
                    trySend(Unit)
                }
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

/** From the documentation of `SessionParams.setRequireUserAction`, increases with each release. */
private val MIN_SILENT_UPDATE_TARGET_SDK = when {
    SDK_INT < 33 -> 29
    SDK_INT < 34 -> 30
    SDK_INT < 35 -> 31
    else -> SDK_INT - 2
}
