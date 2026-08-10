package com.image.resizer.pixconverter.pixcompressor.app.application

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import androidx.work.Configuration
import androidx.work.WorkManager
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.managers.LanguageManager
import com.image.resizer.pixconverter.pixcompressor.app.managers.ThemeManager
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import io.paperdb.Paper

class ImageCompressorConverterApp : Application(), Configuration.Provider {

    companion object {
        /** Singleton instance for app-wide access */
        lateinit var instance: ImageCompressorConverterApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        // Initialize PaperDB - lightweight NoSQL database
        Paper.init(this)

        // Apply saved theme (Light / Dark / System)
        ThemeManager.applyTheme(PaperUtils.getTheme())

        // Apply saved language
        LanguageManager.applyLanguage(this, PaperUtils.getLanguage())

        // Create notification channels required for batch processing
        createNotificationChannels()

        // Initialize WorkManager with custom configuration
        WorkManager.initialize(this, workManagerConfiguration)
    }

    // ─── WorkManager Configuration ────────────────────────────────────────────

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .setMaxSchedulerLimit(50)
            .build()

    // ─── Notification Channels ────────────────────────────────────────────────

    /**
     * Creates all notification channels required by the app.
     * Channels are only created on Android 8.0 (API 26) and above.
     */
    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager =
                getSystemService(NOTIFICATION_SERVICE) as NotificationManager

            // Batch Processing Channel
            val batchChannel = NotificationChannel(
                AppConstants.CHANNEL_BATCH_PROCESSING,
                "Batch Processing",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress for batch image operations"
                setShowBadge(false)
            }

            // Completion Channel
            val completionChannel = NotificationChannel(
                AppConstants.CHANNEL_COMPLETION,
                "Processing Complete",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when image processing is complete"
            }

            notificationManager.createNotificationChannels(
                listOf(batchChannel, completionChannel)
            )
        }
    }
}
