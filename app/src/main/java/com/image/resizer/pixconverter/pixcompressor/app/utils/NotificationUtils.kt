package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.activities.MainActivity
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants

/**
 * Helper object for building and showing notifications.
 */
object NotificationUtils {

    private fun getManager(context: Context): NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /**
     * Builds a progress notification for batch operations.
     */
    fun buildProgressNotification(
        context: Context,
        channelId: String,
        title: String,
        message: String,
        progress: Int,
        max: Int = 100,
        notificationId: Int
    ): Notification {
        val pendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setProgress(max, progress, false)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /**
     * Shows a completion notification.
     */
    fun showCompletionNotification(
        context: Context,
        title: String,
        message: String,
        notificationId: Int = AppConstants.NOTIF_COMPLETION
    ) {
        if (!PaperUtils.getNotificationsEnabled()) return
        val pendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, AppConstants.CHANNEL_COMPLETION)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        getManager(context).notify(notificationId, notification)
    }

    /**
     * Cancels a notification by its ID.
     */
    fun cancelNotification(context: Context, notificationId: Int) {
        getManager(context).cancel(notificationId)
    }
}
