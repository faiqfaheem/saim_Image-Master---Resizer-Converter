package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure Kotlin 32-bit Truevision Targa (.tga) encoder.
 * Writes uncompressed 32-bit BGRA with top-left origin and full 8-bit alpha channel,
 * compatible with Unity, Unreal Engine, Blender, Photoshop, and GIMP.
 */
object TgaWriter {

    fun write(bitmap: Bitmap, out: OutputStream) {
        val w = bitmap.width
        val h = bitmap.height

        val header = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(0.toByte())          // ID length
            put(0.toByte())          // Color map type = none
            put(2.toByte())          // Image type = 2 (Uncompressed True-Color)
            putShort(0)              // Color map first entry
            putShort(0)              // Color map length
            put(0.toByte())          // Color map entry size
            putShort(0)              // X-origin
            putShort(0)              // Y-origin
            putShort(w.toShort())    // Width
            putShort(h.toShort())    // Height
            put(32.toByte())         // Bits per pixel (32-bit BGRA)
            put(0x28.toByte())       // Descriptor: bit 5 = top-left origin, bits 0-3 = 8-bit alpha
        }

        val buffered = BufferedOutputStream(out, 32 * 1024)
        buffered.write(header.array())

        val rowPixels = IntArray(w)
        val rowBytes = ByteArray(w * 4)

        for (y in 0 until h) {
            bitmap.getPixels(rowPixels, 0, w, 0, y, w, 1)
            var idx = 0
            for (x in 0 until w) {
                val px = rowPixels[x]
                rowBytes[idx++] = (px and 0xFF).toByte()          // B
                rowBytes[idx++] = (px ushr 8 and 0xFF).toByte()   // G
                rowBytes[idx++] = (px ushr 16 and 0xFF).toByte()  // R
                rowBytes[idx++] = (px ushr 24 and 0xFF).toByte()  // A
            }
            buffered.write(rowBytes)
        }
        buffered.flush()
    }
}
