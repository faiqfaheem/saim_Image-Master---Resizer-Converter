package com.image.resizer.pixconverter.pixcompressor.app.workers

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageCompressor
import com.image.resizer.pixconverter.pixcompressor.app.utils.NotificationUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class BatchCompressWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val uriStrings = inputData.getStringArray(AppConstants.KEY_IMAGE_URIS)
            ?: return@withContext Result.failure()
        val quality = inputData.getInt(AppConstants.KEY_QUALITY, AppConstants.QUALITY_DEFAULT)
        val keepMetadata = inputData.getBoolean(AppConstants.KEY_KEEP_METADATA, true)

        val uris = uriStrings.map { Uri.parse(it) }
        var processedCount = 0
        var failedCount = 0
        val total = uris.size

        for ((index, uri) in uris.withIndex()) {
            ensureActive()

            try {
                val progress = index * 100 / total
                setForeground(createForegroundInfo(progress, index + 1, total))
                setProgress(workDataOf("progress" to index + 1, "total" to total))

                ImageCompressor.compressByQuality(
                    context, uri, quality, keepMetadata
                ) { /* individual progress ignored in batch */ }

                PaperUtils.incrementTotalCompressed()
                processedCount++
            } catch (e: Exception) {
                e.printStackTrace()
                failedCount++
            }
        }

        NotificationUtils.showCompletionNotification(context,
            "Batch Compression Complete",
            "$processedCount images compressed${if (failedCount > 0) ", $failedCount failed" else ""}",
            AppConstants.NOTIF_COMPLETION
        )

        if (failedCount == total) Result.failure()
        else Result.success(workDataOf("count" to processedCount))
    }

    private fun createForegroundInfo(progress: Int, current: Int, total: Int): ForegroundInfo {
        val notification = NotificationUtils.buildProgressNotification(context,
            AppConstants.CHANNEL_BATCH_PROCESSING,
            "Compressing Images",
            "Processing $current of $total...",
            progress,
            100,
            AppConstants.NOTIF_BATCH_COMPRESS
        )
        return ForegroundInfo(AppConstants.NOTIF_BATCH_COMPRESS, notification)
    }
}
