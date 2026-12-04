package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin Adobe Photoshop (.psd) v1 encoder.
 * Writes a standards-compliant 8-bit RGBA planar PSD (8BPS header + empty metadata sections +
 * raw planar R/G/B/A image data), opening directly in Adobe Photoshop, Photopea, and GIMP.
 */
object PsdWriter {

    fun write(bitmap: Bitmap, out: OutputStream) {
        val w = bitmap.width
        val h = bitmap.height

        // 26-byte File Header + 4-byte Color Mode + 4-byte Image Resources + 4-byte Layer/Mask + 2-byte Compression
        val header = ByteBuffer.allocate(40).order(ByteOrder.BIG_ENDIAN).apply {
            // Signature "8BPS"
            put('8'.code.toByte())
            put('B'.code.toByte())
            put('P'.code.toByte())
            put('S'.code.toByte())
            putShort(1)              // Version = 1 (PSD)
            put(ByteArray(6))        // Reserved 6 zero bytes
            putShort(4)              // Channels = 4 (R, G, B, A)
            putInt(h)                // Height
            putInt(w)                // Width
            putShort(8)              // Depth = 8 bits per channel
            putShort(3)              // Color Mode = 3 (RGB)
            putInt(0)                // Color Mode Data Section length = 0
            putInt(0)                // Image Resources Section length = 0
            putInt(0)                // Layer and Mask Info Section length = 0
            putShort(0)              // Compression = 0 (Raw planar image data)
        }

        val buffered = BufferedOutputStream(out, 64 * 1024)
        buffered.write(header.array())

        val rowPixels = IntArray(w)
        val channelRow = ByteArray(w)

        // Write 4 separate planar channels in PSD order: R (shift 16), G (shift 8), B (shift 0), A (shift 24)
        val shifts = intArrayOf(16, 8, 0, 24)
        for (shift in shifts) {
            for (y in 0 until h) {
                bitmap.getPixels(rowPixels, 0, w, 0, y, w, 1)
                for (x in 0 until w) {
                    channelRow[x] = (rowPixels[x] ushr shift and 0xFF).toByte()
                }
                buffered.write(channelRow)
            }
        }
        buffered.flush()
    }
}
