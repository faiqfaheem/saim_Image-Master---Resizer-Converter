package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Utility for crop operations.
 */
object CropUtils {

    /**
     * Crops a bitmap to a square from its center.
     */
    fun cropToSquare(bitmap: Bitmap): Bitmap {
        val size = minOf(bitmap.width, bitmap.height)
        val x = (bitmap.width - size) / 2
        val y = (bitmap.height - size) / 2
        return BitmapUtils.cropBitmap(bitmap, x, y, size, size)
    }

    /**
     * Crops a bitmap to a circle (produces transparent corners).
     */
    fun cropToCircle(bitmap: Bitmap): Bitmap {
        val size = minOf(bitmap.width, bitmap.height)
        val squareBitmap = cropToSquare(bitmap)

        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint().apply {
            isAntiAlias = true
        }

        // Draw circle mask
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)

        // Draw source bitmap with DST_IN (mask mode)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(squareBitmap, 0f, 0f, paint)
        squareBitmap.recycle()

        return output
    }

    /**
     * Saves a processed bitmap to the output folder and returns the URI.
     */
    suspend fun saveCroppedBitmap(
        context: Context,
        bitmap: Bitmap,
        originalName: String,
        suffix: String = "cropped"
    ): Uri? = withContext(Dispatchers.IO) {
        val outputName = FileUtils.generateOutputFileName(originalName, suffix, "png")
        val outputUri = FileUtils.createOutputFile(context, outputName, "image/png") ?: return@withContext null

        val bos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bos)

        context.contentResolver.openOutputStream(outputUri)?.use { it.write(bos.toByteArray()) }
        outputUri
    }
}
