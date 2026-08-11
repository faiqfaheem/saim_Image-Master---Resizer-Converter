package com.image.resizer.pixconverter.pixcompressor.app.application

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import androidx.core.content.getSystemService
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.managers.LanguageManager
import com.image.resizer.pixconverter.pixcompressor.app.managers.ThemeManager
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.workers.DailyNotificationWorker
import io.paperdb.Paper
import java.util.concurrent.TimeUnit

class ImageCompressorConverterApp : Application(), Configuration.Provider {

    companion object {
        lateinit var instance: ImageCompressorConverterApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Paper.init(this)
        ThemeManager.applyTheme(PaperUtils.getTheme())
        LanguageManager.applyLanguage(this, PaperUtils.getLanguage())
        createNotificationChannels()
        WorkManager.initialize(this, workManagerConfiguration)
        scheduleDailyNotification()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .setMaxSchedulerLimit(50)
            .build()

    private fun createNotificationChannels() {
        val notificationManager = getSystemService<NotificationManager>() ?: return

        // 1. Batch Progress Channel
        val batchChannel = NotificationChannel(
            AppConstants.CHANNEL_BATCH_PROCESSING,
            "Batch Processing",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress for batch image operations"
            setShowBadge(false)
        }

        // 2. Processing Complete Channel
        val completionChannel = NotificationChannel(
            AppConstants.CHANNEL_COMPLETION,
            "Processing Complete",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when image processing is complete"
        }

        // 3. Daily Tip / Reminder Channel
        val dailyChannel = NotificationChannel(
            "daily_reminder_channel",
            "Daily Tips & Updates",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Daily reminders to keep your photos compressed and optimized"
        }

        notificationManager.createNotificationChannels(
            listOf(batchChannel, completionChannel, dailyChannel)
        )
    }

    private fun scheduleDailyNotification() {
        val dailyWorkRequest = PeriodicWorkRequestBuilder<DailyNotificationWorker>(
            24, TimeUnit.HOURS).build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "DailyAppNotificationWork", ExistingPeriodicWorkPolicy.KEEP,
            dailyWorkRequest
        )
    }
}