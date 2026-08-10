package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import androidx.heifwriter.HeifWriter
import java.io.File

object HeicWriter {

    private const val TAG = "HeicWriter"

    fun isSupported(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            list.codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { type ->
                    type.equals("video/hevc", ignoreCase = true) ||
                            type.equals("image/heic", ignoreCase = true)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "isSupported check failed", e)
            false
        }
    }

    fun write(context: Context, bitmap: Bitmap, outFile: File, quality: Int = 85) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            throw UnsupportedOperationException("HEIC encoding requires Android 9.0+ (API 28)")
        }
        if (!isSupported()) {
            throw UnsupportedOperationException(
                "This device does not have a hardware HEIC encoder"
            )
        }

        val w = bitmap.width
        val h = bitmap.height

        val src = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
        else bitmap.copy(Bitmap.Config.ARGB_8888, false)

        val writer = HeifWriter.Builder(
            outFile.absolutePath, w, h,
            HeifWriter.INPUT_MODE_BITMAP
        )
            .setQuality(quality.coerceIn(0, 100))
            .setMaxImages(1)
            .setPrimaryIndex(0)
            .build()

        try {
            writer.start()
            writer.addBitmap(src)
            writer.stop(10_000)
        } finally {
            writer.close()
            if (src !== bitmap) src.recycle()
        }
    }
}