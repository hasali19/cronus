package dev.hasali.cronus.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Build.VERSION.SDK_INT
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.IntentCompat
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.download.download
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import org.fdroid.download.HttpManager

sealed interface InstallState {
    data class Downloading(val percent: Int) : InstallState
    data object Installing : InstallState

    /** The system needs the user to confirm in the activity started by [intent]. */
    data class NeedsConfirmation(val intent: Intent) : InstallState
    data class Failed(@get:StringRes val reason: Int) : InstallState
}

/**
 * Downloads apps from the repositories and installs them with the system's package installer, which
 * also uninstalls them.
 */
class AppInstaller(
    private val context: Context,
    private val appStore: AppStore,
    private val httpManager: HttpManager,
    private val cacheDir: File,
) {
    private val packageInstaller = context.packageManager.packageInstaller
    private val _states = MutableStateFlow(emptyMap<String, InstallState>())

    /** The apps being installed by package name. */
    val states: StateFlow<Map<String, InstallState>> = _states.asStateFlow()

    fun start(packageName: String) {
        setState(packageName, InstallState.Downloading(0))
        InstallWorker.start(context, packageName)
    }

    /** Emits null if the app isn't being installed. */
    fun observe(packageName: String): Flow<InstallState?> =
        states.map { it[packageName] }.distinctUntilChanged()

    /** Opens the system's uninstall prompt. */
    fun uninstall(packageName: String) {
        // Uninstalling can resolve the failure, such as a conflict with the installed app
        _states.update { if (it[packageName] is InstallState.Failed) it - packageName else it }
        context.startActivity(
            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Returns once the system took over, the outcome is delivered to [onSessionResult]. */
    suspend fun install(packageName: String) {
        try {
            val app = appStore.observeDetails(packageName).first()
            if (app == null) {
                setState(packageName, InstallState.Failed(R.string.app_unavailable))
                return
            }
            val apk = app.version.apk
            val dir = File(cacheDir, packageName).apply { mkdirs() }
            val file = File(dir, checkNotNull(apk.indexFile.sha256))
            // Partial downloads of the same file are resumed, others are obsolete
            dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
            httpManager.download(apk, file) {
                setState(packageName, InstallState.Downloading(it))
            }
            setState(packageName, InstallState.Installing)
            runInterruptible(Dispatchers.IO) { commitSession(packageName, file) }
            file.delete()
        } catch (e: CancellationException) {
            setState(packageName, null)
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to install $packageName", e)
            val reason = if (e is IOException) R.string.error_download else R.string.error_install
            setState(packageName, InstallState.Failed(reason))
        }
    }

    fun onSessionResult(intent: Intent) {
        val packageName = intent.getStringExtra(EXTRA_APP) ?: return
        val status =
            intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val state = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { InstallState.NeedsConfirmation(it) }
                    ?: InstallState.Failed(R.string.error_install)

            // Aborted means that the user declined
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> null

            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Log.w(TAG, "Failed to install $packageName: $status $message")
                InstallState.Failed(failureReason(status))
            }
        }
        setState(packageName, state)
    }

    private fun commitSession(packageName: String, file: File) {
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // Only applies to updates of apps installed by Cronus, the system still asks otherwise
            if (SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = packageInstaller.createSession(params)
        try {
            packageInstaller.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                session.commit(resultIntent(id, packageName).intentSender)
            }
        } catch (e: Exception) {
            packageInstaller.abandonSession(id)
            throw e
        }
    }

    private fun resultIntent(sessionId: Int, packageName: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            sessionId,
            Intent(context, InstallResultReceiver::class.java).putExtra(EXTRA_APP, packageName),
            // The system adds the result to the intent
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun setState(packageName: String, state: InstallState?) {
        _states.update { if (state == null) it - packageName else it + (packageName to state) }
    }
}

@StringRes
private fun failureReason(status: Int): Int = when (status) {
    PackageInstaller.STATUS_FAILURE_BLOCKED -> R.string.error_install_blocked
    PackageInstaller.STATUS_FAILURE_CONFLICT -> R.string.error_install_conflict
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.error_install_incompatible
    PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.error_install_storage
    else -> R.string.error_install
}

private const val EXTRA_APP = "dev.hasali.cronus.extra.APP"
private const val TAG = "AppInstaller"
