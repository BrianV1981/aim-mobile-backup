package com.aim.mobilebackup.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.aim.mobilebackup.MainActivity

/**
 * Local-only Android notification helper that alerts the Operator ONLY when a scheduled
 * WorkManager background delta sync fails, and clears automatically on the next successful sync.
 */
object SyncNotificationHelper {
    const val CHANNEL_ID = "aim_sync_failure_alerts"
    const val CHANNEL_NAME = "Background Sync Failure Alerts"
    const val FAILURE_NOTIFICATION_ID = 8765
    const val PROGRESS_CHANNEL_ID = "aim_sync_active_progress"
    const val PROGRESS_CHANNEL_NAME = "Active Catch-Up Sync Progress"
    const val PROGRESS_NOTIFICATION_ID = 8766

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun formatFailureTitle(deviceId: String): String {
        val slug = deviceId.trim().ifBlank { "device" }
        return "A.I.M. Sync Failed ($slug)"
    }

    fun formatFailureBody(reason: String, retryable: Boolean): String {
        val cleanReason = reason.trim().ifBlank { "Receiver unreachable or returned an error." }
        val suffix = if (retryable) " WorkManager will retry automatically." else " Open Settings to fix configuration."
        return cleanReason.take(220) + suffix
    }

    fun notifyBackgroundFailure(
        context: Context,
        deviceId: String,
        reason: String,
        retryable: Boolean
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = formatFailureBody(reason, retryable)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(formatFailureTitle(deviceId))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(FAILURE_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently
        }
    }

    fun cancelFailureNotification(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(FAILURE_NOTIFICATION_ID)
        } catch (_: Exception) {
            // Best effort
        }
    }

    /**
     * Builds an Android 14/15 (`targetSdk = 36`) compliant `FOREGROUND_SERVICE_TYPE_DATA_SYNC`
     * [ForegroundInfo] for silent multi-batch catch-up progress.
     */
    fun createCatchUpForegroundInfo(
        context: Context,
        deviceId: String,
        detail: String
    ): ForegroundInfo {
        ensureProgressChannel(context)
        val slug = deviceId.trim().ifBlank { "device" }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            1,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("A.I.M. Delta Sync ($slug)")
            .setContentText(detail.take(180))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                PROGRESS_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun ensureProgressChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            PROGRESS_CHANNEL_ID,
            PROGRESS_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Silent progress indicator during multi-gigabyte catch-up syncs."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts only when scheduled background delta syncs fail."
        }
        manager.createNotificationChannel(channel)
    }
}
