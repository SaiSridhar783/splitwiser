package com.splitwiseclone.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.splitwiseclone.MainActivity
import com.splitwiseclone.R
import com.splitwiseclone.SplitwiseApp
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Schedules periodic WorkManager checks that invoke `generateDueRecurring` on the Rust engine
 * and notify the user when recurring bills are generated.
 */
class ReminderScheduler(private val context: Context) {

    fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_reminders_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_reminders_desc)
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.createNotificationChannel(channel)
    }

    fun scheduleRecurringCheck(intervalHours: Int = DEFAULT_INTERVAL_HOURS) {
        ensureNotificationChannel()
        val safeHours = intervalHours.coerceAtLeast(1).toLong()
        val request = PeriodicWorkRequestBuilder<RecurringReminderWorker>(
            repeatInterval = safeHours,
            repeatIntervalTimeUnit = TimeUnit.HOURS,
        ).build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun cancelRecurringCheck() {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    internal fun showReminderNotification(generatedCount: Int) {
        if (!hasNotificationPermission()) return
        ensureNotificationChannel()

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val body = if (generatedCount > 0) {
            context.getString(R.string.reminder_notification_body_generated, generatedCount)
        } else {
            context.getString(R.string.reminder_notification_body_check)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.reminder_notification_title))
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "recurring_reminders"
        const val UNIQUE_WORK_NAME = "splitwise_recurring_check"
        const val DEFAULT_INTERVAL_HOURS = 24
        private const val NOTIFICATION_ID = 4102
    }
}

class RecurringReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SplitwiseApp ?: return Result.success()
        val today = LocalDate.now().toString()
        val response = app.container.engine.generateDueRecurring(today)
        return response.fold(
            onSuccess = { generated ->
                if (generated.generatedExpenses.isNotEmpty()) {
                    app.container.reminderScheduler.showReminderNotification(
                        generatedCount = generated.generatedExpenses.size,
                    )
                }
                Result.success()
            },
            onFailure = {
                Result.retry()
            },
        )
    }
}
