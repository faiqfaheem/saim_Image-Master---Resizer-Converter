package com.image.resizer.pixconverter.pixcompressor.app.workers

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageResizer
import com.image.resizer.pixconverter.pixcompressor.app.utils.NotificationUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * WorkManager worker for batch image resizing.
 */
class BatchResizeWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val uriStrings = inputData.getStringArray(AppConstants.KEY_IMAGE_URIS)
            ?: return@withContext Result.failure()
        val targetWidth = inputData.getInt(AppConstants.KEY_TARGET_WIDTH, 1280)
        val targetHeight = inputData.getInt(AppConstants.KEY_TARGET_HEIGHT, 720)
        val maintainAspect = inputData.getBoolean(AppConstants.KEY_MAINTAIN_ASPECT, true)

        val uris = uriStrings.map { Uri.parse(it) }
        var processedCount = 0
        var failedCount = 0
        val total = uris.size

        for ((index, uri) in uris.withIndex()) {
            ensureActive()
            try {
                setForeground(createForegroundInfo(index * 100 / total, index + 1, total))
                setProgress(workDataOf("progress" to index + 1, "total" to total))

                val result = ImageResizer.resize(
                    context, uri, targetWidth, targetHeight, maintainAspect
                )
                PaperUtils.incrementTotalResized()
                PaperUtils.addSavedSpace(result.savedBytes)
                processedCount++
            } catch (e: Exception) {
                e.printStackTrace()
                failedCount++
            }
        }

        NotificationUtils.showCompletionNotification(
            context,
            "Batch Resize Complete",
            "$processedCount images resized to ${targetWidth}×${targetHeight}${if (failedCount > 0) ", $failedCount failed" else ""}"
        )

        if (failedCount == total) Result.failure()
        else Result.success(workDataOf("count" to processedCount))
    }

    private fun createForegroundInfo(progress: Int, current: Int, total: Int): ForegroundInfo {
        val notification = NotificationUtils.buildProgressNotification(
            context,
            AppConstants.CHANNEL_BATCH_PROCESSING,
            "Resizing Images",
            "Processing $current of $total...",
            progress, 100, AppConstants.NOTIF_BATCH_RESIZE
        )
        return ForegroundInfo(AppConstants.NOTIF_BATCH_RESIZE, notification)
    }
}
