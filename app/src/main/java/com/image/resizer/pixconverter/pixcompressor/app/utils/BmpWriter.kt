package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object BmpWriter {

    fun write(bitmap: Bitmap, out: OutputStream) {
        val width = bitmap.width
        val height = bitmap.height

        val rowSize = (width * 3 + 3) / 4 * 4
        val pixelDataSize = rowSize * height
        val fileSize = 54 + pixelDataSize

        val buf = ByteBuffer.allocate(fileSize).order(ByteOrder.LITTLE_ENDIAN)

        buf.put('B'.code.toByte())
        buf.put('M'.code.toByte())
        buf.putInt(fileSize)
        buf.putInt(0)
        buf.putInt(54)

        buf.putInt(40)
        buf.putInt(width)
        buf.putInt(-height)
        buf.putShort(1)
        buf.putShort(24)
        buf.putInt(0)
        buf.putInt(pixelDataSize)
        buf.putInt(2835)
        buf.putInt(2835)
        buf.putInt(0)
        buf.putInt(0)

        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val rowPadding = rowSize - width * 3
        for (y in 0 until height) {
            for (x in 0 until width) {
                val p = pixels[y * width + x]
                buf.put((p and 0xFF).toByte())
                buf.put((p shr 8 and 0xFF).toByte())
                buf.put((p shr 16 and 0xFF).toByte())
            }
            repeat(rowPadding) { buf.put(0) }
        }
        out.write(buf.array())
        out.flush()
    }
}