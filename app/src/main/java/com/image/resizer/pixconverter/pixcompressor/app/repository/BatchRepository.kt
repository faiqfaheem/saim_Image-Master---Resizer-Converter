package com.image.resizer.pixconverter.pixcompressor.app.repository

import android.content.Context
import android.net.Uri
import androidx.work.*
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.workers.BatchCompressWorker
import com.image.resizer.pixconverter.pixcompressor.app.workers.BatchConvertWorker
import com.image.resizer.pixconverter.pixcompressor.app.workers.BatchResizeWorker
import java.util.concurrent.TimeUnit

/**
 * Repository for batch image processing operations via WorkManager.
 */
class BatchRepository(private val context: Context) {

    private val workManager = WorkManager.getInstance(context)

    /**
     * Enqueues a batch compress job.
     *
     * @param imageUris List of image URIs to compress
     * @param quality JPEG quality (1–100)
     * @param keepMetadata Whether to preserve EXIF metadata
     * @return The WorkRequest ID
     */
    fun enqueueBatchCompress(
        imageUris: List<Uri>,
        quality: Int,
        keepMetadata: Boolean = true
    ): java.util.UUID {
        val uriStrings = imageUris.map { it.toString() }.toTypedArray()
        val inputData = workDataOf(
            AppConstants.KEY_IMAGE_URIS to uriStrings,
            AppConstants.KEY_QUALITY to quality,
            AppConstants.KEY_KEEP_METADATA to keepMetadata
        )
        val request = OneTimeWorkRequestBuilder<BatchCompressWorker>()
            .setInputData(inputData)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(false)
                    .build()
            )
            .addTag(AppConstants.WORK_BATCH_COMPRESS)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            AppConstants.WORK_BATCH_COMPRESS,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
        return request.id
    }

    /**
     * Enqueues a batch convert job.
     */
    fun enqueueBatchConvert(
        imageUris: List<Uri>,
        targetFormat: String,
        quality: Int = 90
    ): java.util.UUID {
        val uriStrings = imageUris.map { it.toString() }.toTypedArray()
        val inputData = workDataOf(
            AppConstants.KEY_IMAGE_URIS to uriStrings,
            AppConstants.KEY_OUTPUT_FORMAT to targetFormat,
            AppConstants.KEY_QUALITY to quality
        )
        val request = OneTimeWorkRequestBuilder<BatchConvertWorker>()
            .setInputData(inputData)
            .addTag(AppConstants.WORK_BATCH_CONVERT)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            AppConstants.WORK_BATCH_CONVERT,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
        return request.id
    }

    /**
     * Enqueues a batch resize job.
     */
    fun enqueueBatchResize(
        imageUris: List<Uri>,
        targetWidth: Int,
        targetHeight: Int,
        maintainAspect: Boolean = true
    ): java.util.UUID {
        val uriStrings = imageUris.map { it.toString() }.toTypedArray()
        val inputData = workDataOf(
            AppConstants.KEY_IMAGE_URIS to uriStrings,
            AppConstants.KEY_TARGET_WIDTH to targetWidth,
            AppConstants.KEY_TARGET_HEIGHT to targetHeight,
            AppConstants.KEY_MAINTAIN_ASPECT to maintainAspect
        )
        val request = OneTimeWorkRequestBuilder<BatchResizeWorker>()
            .setInputData(inputData)
            .addTag(AppConstants.WORK_BATCH_RESIZE)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            AppConstants.WORK_BATCH_RESIZE,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
        return request.id
    }

    /**
     * Cancels all running batch work.
     */
    fun cancelAll() {
        workManager.cancelAllWorkByTag(AppConstants.WORK_BATCH_COMPRESS)
        workManager.cancelAllWorkByTag(AppConstants.WORK_BATCH_CONVERT)
        workManager.cancelAllWorkByTag(AppConstants.WORK_BATCH_RESIZE)
    }

    /**
     * Observes a work request by ID.
     */
    fun observeWorkById(id: java.util.UUID) =
        workManager.getWorkInfoByIdLiveData(id)
}
