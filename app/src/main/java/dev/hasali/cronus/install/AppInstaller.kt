package dev.hasali.cronus.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.InstallConstraints
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Build.VERSION.SDK_INT
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.core.content.IntentCompat
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppStore
import dev.hasali.cronus.download.download
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.fdroid.download.HttpManager

sealed interface InstallState {
    /** Another update is being installed first, or the download is about to start. */
    data object Waiting : InstallState
    data class Downloading(val percent: Int) : InstallState
    data object Installing : InstallState

    /** The update is installed once the app isn't in use. */
    data object Deferred : InstallState

    /** The system needs the user to confirm in the activity started by [intent]. */
    data class NeedsConfirmation(val intent: Intent) : InstallState
    data class Failed(@get:StringRes val reason: Int) : InstallState
}

/** False if the user can start the installation. */
val InstallState?.isActive: Boolean
    get() = this != null && this !is InstallState.Failed && this !is InstallState.Deferred

/**
 * Downloads apps from the repositories and installs them with the system's package installer, which
 * also uninstalls them.
 */
class AppInstaller(
    private val context: Context,
    private val appStore: AppStore,
    private val httpManager: HttpManager,
    private val notifications: UpdateNotifications,
    private val cacheDir: File,
) {
    private val packageInstaller = context.packageManager.packageInstaller
    private val _states = MutableStateFlow(emptyMap<String, InstallState>())

    /** The apps being installed by package name. */
    val states: StateFlow<Map<String, InstallState>> = _states.asStateFlow()

    private val needingUserAction = ConcurrentHashMap.newKeySet<String>()

    fun start(packageName: String) {
        if (!claim(packageName)) return
        abandonSessions(packageName)
        InstallWorker.start(context, packageName)
    }

    /** Marks the app as waiting to be installed. Returns false if it's already being installed. */
    fun claim(packageName: String): Boolean {
        val previous = _states.getAndUpdate {
            if (it[packageName].isActive) it else it + (packageName to InstallState.Waiting)
        }
        return !previous[packageName].isActive
    }

    fun releaseWaiting(packageNames: Collection<String>) = _states.update { states ->
        states - packageNames.filter { states[it] is InstallState.Waiting }.toSet()
    }

    /** Whether the system refused to update the app without asking the user. */
    fun needsUserAction(packageName: String): Boolean = packageName in needingUserAction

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

    /** Returns once the update was installed, failed or is deferred. Never asks the user. */
    suspend fun installAutomatically(packageName: String) {
        install(packageName, automatic = true)
        withTimeoutOrNull(CONSTRAINTS_TIMEOUT) {
            states.first { it[packageName] !is InstallState.Deferred }
        }
        withTimeoutOrNull(RESULT_TIMEOUT) { states.first { !it[packageName].isActive } }
            ?: setState(packageName, InstallState.Failed(R.string.error_install))
    }

    /** Returns once the system took over, the outcome is delivered to [onResult]. */
    suspend fun install(packageName: String, automatic: Boolean = false) {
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
            runInterruptible(Dispatchers.IO) { commitSession(packageName, file, automatic) }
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

    fun onResult(intent: Intent) {
        val packageName = intent.getStringExtra(EXTRA_APP) ?: return
        when (intent.action) {
            ACTION_CONSTRAINTS -> if (SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                onConstraintsResult(packageName, intent)
            }

            ACTION_SESSION -> onSessionResult(packageName, intent)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun onConstraintsResult(packageName: String, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_SESSION, 0)
        // The user may have started the update in the meantime
        if (packageInstaller.getSessionInfo(id) == null) return
        val result = IntentCompat.getParcelableExtra(
            intent,
            PackageInstaller.EXTRA_INSTALL_CONSTRAINTS_RESULT,
            PackageInstaller.InstallConstraintsResult::class.java,
        )
        if (result?.areAllConstraintsSatisfied() == true) {
            setState(packageName, InstallState.Installing)
            packageInstaller.openSession(id).use {
                it.commit(resultIntent(ACTION_SESSION, id, packageName, automatic = true).intentSender)
            }
        } else {
            packageInstaller.abandonSession(id)
            setState(packageName, null)
        }
    }

    private fun onSessionResult(packageName: String, intent: Intent) {
        val status =
            intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (intent.getBooleanExtra(EXTRA_AUTOMATIC, false)) {
            when (status) {
                PackageInstaller.STATUS_SUCCESS -> notifications.showUpdated(packageName)
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    needingUserAction += packageName
                    setState(packageName, null)
                    packageInstaller.abandonSession(
                        intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0)
                    )
                    return
                }
                // Follows from abandoning the session, the user may have started another by now
                PackageInstaller.STATUS_FAILURE_ABORTED -> if (needsUserAction(packageName)) return
            }
        }
        if (status == PackageInstaller.STATUS_SUCCESS) needingUserAction -= packageName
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

    private fun commitSession(packageName: String, file: File, automatic: Boolean) {
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // Only applies to updates of apps installed by Cronus, the system still asks otherwise
            if (SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        abandonSessions(packageName)
        val id = packageInstaller.createSession(params)
        try {
            packageInstaller.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                if (!automatic || !canDefer(packageName)) {
                    session.commit(resultIntent(ACTION_SESSION, id, packageName, automatic).intentSender)
                    return
                }
            }
            setState(packageName, InstallState.Deferred)
            packageInstaller.waitForInstallConstraints(
                listOf(packageName),
                InstallConstraints.GENTLE_UPDATE,
                resultIntent(ACTION_CONSTRAINTS, id, packageName, automatic = true).intentSender,
                DEFER_TIMEOUT.inWholeMilliseconds,
            )
        } catch (e: Exception) {
            packageInstaller.abandonSession(id)
            throw e
        }
    }

    /** The system only allows it for apps that were installed by Cronus. */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun canDefer(packageName: String): Boolean =
        SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            context.packageManager.getInstallSourceInfo(packageName).installingPackageName ==
            context.packageName

    /** Discards deferred and interrupted installations. */
    private fun abandonSessions(packageName: String) = packageInstaller.mySessions
        .filter { it.appPackageName == packageName && !it.isCommitted }
        .forEach { packageInstaller.abandonSession(it.sessionId) }

    private fun resultIntent(
        action: String,
        sessionId: Int,
        packageName: String,
        automatic: Boolean,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            sessionId,
            Intent(action, null, context, InstallResultReceiver::class.java)
                .putExtra(EXTRA_APP, packageName)
                .putExtra(EXTRA_SESSION, sessionId)
                .putExtra(EXTRA_AUTOMATIC, automatic),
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

private const val ACTION_SESSION = "dev.hasali.cronus.action.SESSION_RESULT"
private const val ACTION_CONSTRAINTS = "dev.hasali.cronus.action.CONSTRAINTS_RESULT"
private const val EXTRA_APP = "dev.hasali.cronus.extra.APP"
private const val EXTRA_SESSION = "dev.hasali.cronus.extra.SESSION"
private const val EXTRA_AUTOMATIC = "dev.hasali.cronus.extra.AUTOMATIC"
private const val TAG = "AppInstaller"
private val RESULT_TIMEOUT = 5.minutes

/** Enough for the system to report that the app isn't in use. */
private val CONSTRAINTS_TIMEOUT = 10.seconds

/** Afterwards, the next scheduled update tries again. */
private val DEFER_TIMEOUT = 6.hours
