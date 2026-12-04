package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import com.radzivon.bartoshyk.avif.coder.AvSpeed
import com.radzivon.bartoshyk.avif.coder.AvifEncodingOptions
import com.radzivon.bartoshyk.avif.coder.Coder
import com.radzivon.bartoshyk.avif.coder.PreciseMode
import java.io.OutputStream

/**
 * Next-gen AVIF encoder/decoder backed by libavif (io.github.awxkee:avif-coder).
 * Produces 20–30% smaller files than WEBP with full 8-bit/HDR color & alpha transparency.
 */
object AvifWriter {

    private val coder by lazy { Coder() }

    fun write(bitmap: Bitmap, out: OutputStream, quality: Int = 82) {
        val safeBmp = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        try {
            val q = quality.coerceIn(1, 100)
            val options = AvifEncodingOptions(
                quality = q,
                preciseMode = if (q >= 100) PreciseMode.LOSSLESS else PreciseMode.LOSSY,
                speed = AvSpeed.FAST,
                ignoreGainmapErrors = true
            )
            val bytes = coder.encodeAvif(bitmap = safeBmp, options = options)
            out.write(bytes)
            out.flush()
        } finally {
            if (safeBmp !== bitmap) safeBmp.recycle()
        }
    }

    fun decodeFallback(bytes: ByteArray): Bitmap? = runCatching {
        coder.decode(bytes)
    }.getOrNull()
}
