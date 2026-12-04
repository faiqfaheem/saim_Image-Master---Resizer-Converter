package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Pure Kotlin Windows / Web Favicon (.ico) encoder.
 * Uses the modern PNG-in-ICO specification (supported by Windows Vista+, macOS, Chrome, Firefox, Edge)
 * with full 32-bit RGBA alpha transparency and aspect-preserving fit within 256×256.
 */
object IcoWriter {

    private const val MAX_ICON_SIZE = 256

    fun write(bitmap: Bitmap, out: OutputStream) {
        val iconBmp = fitToIconSize(bitmap)
        val pngBytes = ByteArrayOutputStream().use { baos ->
            iconBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            baos.toByteArray()
        }

        val w = iconBmp.width.coerceIn(1, MAX_ICON_SIZE)
        val h = iconBmp.height.coerceIn(1, MAX_ICON_SIZE)
        if (iconBmp !== bitmap) iconBmp.recycle()

        // ICONDIR (6 bytes) + ICONDIRENTRY (16 bytes) = 22 bytes header
        val header = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
            // ICONDIR
            putShort(0)                 // Reserved = 0
            putShort(1)                 // Type = 1 (ICO)
            putShort(1)                 // Image count = 1
            // ICONDIRENTRY
            put((if (w >= 256) 0 else w).toByte()) // Width (0 means 256)
            put((if (h >= 256) 0 else h).toByte()) // Height (0 means 256)
            put(0.toByte())             // Color palette count (0 = no palette)
            put(0.toByte())             // Reserved
            putShort(1)                 // Color planes
            putShort(32)                // Bits per pixel (32-bit RGBA)
            putInt(pngBytes.size)       // Payload byte length
            putInt(22)                  // Offset to image payload
        }

        out.write(header.array())
        out.write(pngBytes)
        out.flush()
    }

    private fun fitToIconSize(src: Bitmap): Bitmap {
        val maxDim = max(src.width, src.height)
        if (maxDim <= MAX_ICON_SIZE) return src
        val scale = MAX_ICON_SIZE.toFloat() / maxDim
        val newW = (src.width * scale).toInt().coerceIn(1, MAX_ICON_SIZE)
        val newH = (src.height * scale).toInt().coerceIn(1, MAX_ICON_SIZE)
        return Bitmap.createScaledBitmap(src, newW, newH, true)
    }
}
