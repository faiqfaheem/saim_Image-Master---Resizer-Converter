package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object TiffWriter {

    private const val N_ENTRIES      = 13
    private const val HEADER_SIZE    = 8
    private const val IFD_SIZE       = 2 + N_ENTRIES * 12 + 4   // 162
    private const val IFD_OFFSET     = HEADER_SIZE               // 8
    private const val BPS_OFFSET     = IFD_OFFSET + IFD_SIZE     // 170
    private const val XRES_OFFSET    = BPS_OFFSET + 6            // 176
    private const val YRES_OFFSET    = XRES_OFFSET + 8           // 184
    private const val PIXEL_OFFSET   = YRES_OFFSET + 8           // 192

    fun write(bitmap: Bitmap, out: OutputStream) {
        val w = bitmap.width
        val h = bitmap.height
        val pixelSize  = w * h * 3
        val fileSize   = PIXEL_OFFSET + pixelSize

        val buf = ByteBuffer.allocate(fileSize).order(ByteOrder.LITTLE_ENDIAN)

        buf.put('I'.code.toByte())
        buf.put('I'.code.toByte())
        buf.putShort(42)
        buf.putInt(IFD_OFFSET)

        buf.putShort(N_ENTRIES.toShort())

        // Tags MUST be in ascending numerical order per spec
        ifdLong  (buf, 256, w)                        // ImageWidth
        ifdLong  (buf, 257, h)                        // ImageLength
        ifdRef   (buf, 258, T_SHORT, 3, BPS_OFFSET)  // BitsPerSample
        ifdShort (buf, 259, 1)                        // Compression = None
        ifdShort (buf, 262, 2)                        // PhotometricInterp = RGB
        ifdLong  (buf, 273, PIXEL_OFFSET)             // StripOffsets
        ifdShort (buf, 277, 3)                        // SamplesPerPixel = 3
        ifdLong  (buf, 278, h)                        // RowsPerStrip
        ifdLong  (buf, 279, pixelSize)                // StripByteCounts
        ifdRef   (buf, 282, T_RATIONAL, 1, XRES_OFFSET) // XResolution
        ifdRef   (buf, 283, T_RATIONAL, 1, YRES_OFFSET) // YResolution
        ifdShort (buf, 284, 1)                        // PlanarConfiguration = Chunky
        ifdShort (buf, 296, 2)                        // ResolutionUnit = Inch

        buf.putInt(0) // next IFD pointer = 0

        check(buf.position() == BPS_OFFSET) {
            "BPS_OFFSET mismatch: pos=${buf.position()} expected=$BPS_OFFSET"
        }
        buf.putShort(8); buf.putShort(8); buf.putShort(8)

        check(buf.position() == XRES_OFFSET) {
            "XRES_OFFSET mismatch: pos=${buf.position()} expected=$XRES_OFFSET"
        }
        buf.putInt(72); buf.putInt(1)

        check(buf.position() == YRES_OFFSET) {
            "YRES_OFFSET mismatch: pos=${buf.position()} expected=$YRES_OFFSET"
        }
        buf.putInt(72); buf.putInt(1)

        check(buf.position() == PIXEL_OFFSET) {
            "PIXEL_OFFSET mismatch: pos=${buf.position()} expected=$PIXEL_OFFSET"
        }
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        for (px in pixels) {
            buf.put((px shr 16 and 0xFF).toByte())  // R
            buf.put((px shr 8  and 0xFF).toByte())  // G
            buf.put((px        and 0xFF).toByte())  // B
        }

        out.write(buf.array())
        out.flush()
    }

    private const val T_SHORT    = 3
    private const val T_LONG     = 4
    private const val T_RATIONAL = 5
    private fun ifdShort(buf: ByteBuffer, tag: Int, value: Int) {
        buf.putShort(tag.toShort())
        buf.putShort(T_SHORT.toShort())
        buf.putInt(1)
        buf.putShort(value.toShort())
        buf.putShort(0)  // pad to 4 bytes
    }
    private fun ifdLong(buf: ByteBuffer, tag: Int, value: Int) {
        buf.putShort(tag.toShort())
        buf.putShort(T_LONG.toShort())
        buf.putInt(1)
        buf.putInt(value)
    }
    private fun ifdRef(buf: ByteBuffer, tag: Int, type: Int, count: Int, offset: Int) {
        buf.putShort(tag.toShort())
        buf.putShort(type.toShort())
        buf.putInt(count)
        buf.putInt(offset)
    }
}