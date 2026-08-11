package com.image.resizer.pixconverter.pixcompressor.app.workers

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.activities.MainActivity

class DailyNotificationWorker(context: Context, params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        showRandomNotification()
        return Result.success()
    }

    private fun showRandomNotification() {
        val notificationsList = listOf(
            Pair("Save Storage Space 📱", "Check your gallery for large images that can be compressed!"),
            Pair("Keep Your Photos Sharp 🖼️", "Convert your heavy PNGs to WEBP without losing quality."),
            Pair("New Features Available ✨", "Open Image Master to convert and resize your images easily."),
            Pair("Quick Photo Cleanup 🧹", "Compress your recent album photos to free up storage today.")
        )

        val (title, message) = notificationsList.random()

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationManager = ContextCompat.getSystemService(
            applicationContext,
            NotificationManager::class.java
        )

        val notification = NotificationCompat.Builder(applicationContext, "daily_reminder_channel")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        notificationManager?.notify(2001, notification)
    }
}