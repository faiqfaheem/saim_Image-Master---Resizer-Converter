package com.image.resizer.pixconverter.pixcompressor.app.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.image.resizer.pixconverter.pixcompressor.app.notifications.DailyNotificationHelper

class DailyNotificationWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        DailyNotificationHelper.showDailyNotification(
            context = applicationContext,
            notificationId = DailyNotificationHelper.ID_DAILY
        )
        return Result.success()
    }
}