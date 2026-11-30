package com.tms.ahforever.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tms.ahforever.MainActivity
import com.tms.ahforever.R
import com.tms.ahforever.data.AlertNote
import com.tms.ahforever.data.AlertNotifying
import com.tms.ahforever.data.AlertPermission
import java.util.concurrent.TimeUnit

/**
 * Opens this app's notification switches in the phone's Settings. Android lets an app ask for permission;
 * changing the answer afterwards, either way, happens there. Phones without that page get the app's
 * general settings page.
 */
fun Context.openNotificationSettings() {
    runCatching {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/**
 * Shows price alerts as notifications on the phone. Notifications are made on the phone itself from the
 * prices the app fetches, so there's no account and nothing about your alerts leaves the device.
 */
class PhoneAlertNotifier(private val context: Context) : AlertNotifying {
    private companion object {
        const val CHANNEL = "price-alerts"
        const val ASKED_KEY = "askedToNotify"
    }

    private val preferences = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val notifications = NotificationManagerCompat.from(context)

    /** Shows Android's permission question and answers whether it was allowed. Set by the screen that's open. */
    var askSystem: (suspend () -> Boolean)? = null

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL, "Price alerts", NotificationManager.IMPORTANCE_DEFAULT)
            channel.description = "When an item you set an alert on is listed at or under your price."
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override suspend fun permission(): AlertPermission {
        if (notifications.areNotificationsEnabled() && isGranted) return AlertPermission.Allowed
        // Before Android 13 there is no question to ask: notifications are on unless turned off in Settings.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return AlertPermission.Denied
        return if (preferences.getBoolean(ASKED_KEY, false)) AlertPermission.Denied else AlertPermission.NotAsked
    }

    private val isGranted: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    override suspend fun requestPermission(): AlertPermission {
        val current = permission()
        if (current != AlertPermission.NotAsked) return current
        val ask = askSystem ?: return current
        val granted = ask()
        preferences.edit().putBoolean(ASKED_KEY, true).apply()
        return if (granted) AlertPermission.Allowed else AlertPermission.Denied
    }

    override fun post(notes: List<AlertNote>) {
        if (!isGranted || !notifications.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        for (note in notes) {
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_gavel)
                .setContentTitle(note.title)
                .setContentText(note.body)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            // The same id replaces an older notification for the same item instead of stacking up.
            try { notifications.notify(note.id, 0, notification) } catch (_: SecurityException) { }
        }
    }
}

/** Checks prices about once an hour while the app is closed, so alerts can still reach the phone. */
class PriceCheckWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val model = (applicationContext as AHForeverApp).model
        model.checkAlertsInBackground()
        return Result.success()
    }

    companion object {
        private const val NAME = "price-alerts"

        /** Keeps the hourly check going while there are alerts, and stops it when there are none. */
        fun schedule(context: Context, hasAlerts: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!hasAlerts) {
                work.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<PriceCheckWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(30, TimeUnit.MINUTES)
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
