package dev.hasali.cronus.install

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import dev.hasali.cronus.R
import dev.hasali.cronus.data.AppRelease
import dev.hasali.cronus.presentation.MainActivity
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate

class UpdateNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val preferences = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    init {
        manager.createNotificationChannels(
            listOf(
                channel(PROGRESS, R.string.channel_progress, NotificationManager.IMPORTANCE_LOW),
                channel(UPDATED, R.string.channel_updated, NotificationManager.IMPORTANCE_LOW),
                channel(AVAILABLE, R.string.updates_available, NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
    }

    val isAvailableShown: Boolean
        get() = manager.activeNotifications.any { it.tag == AVAILABLE }

    private val notifiedVersions: Set<String>
        get() = preferences.getStringSet(AVAILABLE, null).orEmpty()

    /** Keeps a notification with the progress of the current update until cancelled. */
    suspend fun showProgress(states: Flow<Map<String, InstallState>>) {
        // Null for new apps. Remembered because they count as installed before their state is cleared
        val labels = mutableMapOf<String, String?>()
        states.conflate().collect { current ->
            val active = current.filterValues {
                it.isActive && it !is InstallState.NeedsConfirmation
            }
            labels.keys.retainAll(active.keys)
            active.keys.forEach { if (it !in labels) labels[it] = installedLabel(it) }

            val updates = active.filterKeys { labels[it] != null }.entries
            val update = updates.firstOrNull { it.value !is InstallState.Waiting }
                ?: updates.firstOrNull()
            if (update == null) {
                manager.cancel(PROGRESS, 0)
            } else {
                manager.notify(
                    PROGRESS,
                    0,
                    progressNotification(labels.getValue(update.key).orEmpty(), update.value),
                )
            }
            // The system drops notifications that are updated too often
            delay(500.milliseconds)
        }
    }

    fun showUpdated(packageName: String) {
        val label = installedLabel(packageName) ?: return
        val version = context.packageManager.getPackageInfo(packageName, 0).versionName
        val intent = Intent(MainActivity.ACTION_SHOW_APP)
            .putExtra(MainActivity.EXTRA_PACKAGE_NAME, packageName)
        val notification = builder(UPDATED, intent, requestCode = packageName.hashCode())
            .setContentTitle(label)
            .setContentText(context.getString(R.string.updated_to, version))
            .setAutoCancel(true)
            .build()
        manager.notify("$UPDATED-$packageName", 0, notification)
    }

    /** Unless [repeat] is true, updates that the user was already notified about are ignored. */
    fun showAvailable(releases: List<AppRelease>, repeat: Boolean) {
        val versions = releases.map { it.key }.toSet()
        val known = notifiedVersions.containsAll(versions)
        preferences.edit { putStringSet(AVAILABLE, versions) }
        if (releases.isEmpty()) {
            cancelAvailable()
            return
        }
        // If it's still shown, it may list updates that were installed since
        if (known && !repeat && !isAvailableShown) return
        val names = releases.joinToString { it.app.name }
        val notification = builder(AVAILABLE, Intent(MainActivity.ACTION_SHOW_UPDATES))
            .setContentTitle(
                context.resources.getQuantityString(
                    R.plurals.updates_available,
                    releases.size,
                    releases.size,
                )
            )
            .setContentText(names)
            .setStyle(NotificationCompat.BigTextStyle().bigText(names))
            .setOnlyAlertOnce(known)
            .setAutoCancel(true)
            .build()
        manager.notify(AVAILABLE, 0, notification)
    }

    /** Removes the updates that aren't in [releases] from the notification. */
    fun retainAvailable(releases: List<AppRelease>) {
        val notified = notifiedVersions
        showAvailable(releases.filter { it.key in notified }, repeat = false)
    }

    fun cancelAvailable() = manager.cancel(AVAILABLE, 0)

    private fun progressNotification(label: String, state: InstallState): Notification {
        val percent = (state as? InstallState.Downloading)?.percent
        val status = when (state) {
            is InstallState.Downloading -> context.getString(R.string.downloading) + " · " +
                context.getString(R.string.percent, state.percent)

            InstallState.Waiting -> context.getString(R.string.waiting)
            else -> context.getString(R.string.installing)
        }
        return builder(PROGRESS, Intent(MainActivity.ACTION_SHOW_UPDATES))
            .setContentTitle(context.getString(R.string.updating_app, label))
            .setContentText(status)
            .setProgress(100, percent ?: 0, percent == null)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun builder(
        channel: String,
        intent: Intent,
        requestCode: Int = 0,
    ): NotificationCompat.Builder {
        intent.setClass(context, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
    }

    private val AppRelease.key: String get() = "${app.packageName}:$versionCode"

    private fun installedLabel(packageName: String): String? = try {
        val packageManager = context.packageManager
        packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun channel(id: String, @StringRes name: Int, importance: Int) =
        NotificationChannel(id, context.getString(name), importance)
}

private const val PROGRESS = "progress"
private const val UPDATED = "updated"
private const val AVAILABLE = "available"
