package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import java.io.BufferedOutputStream
import java.io.OutputStream

/**
 * Pure Kotlin GIF89a encoder with 6×7×6 + gray 256-color palette, Floyd-Steinberg error-diffusion
 * dithering, and full spec-compliant variable-width LZW compression (9–12 bit).
 */
object GifWriter {

    // 6 × 7 × 6 = 252 color cube + 4 mid-grays = 256 entries
    private const val R_LEVELS = 6
    private const val G_LEVELS = 7
    private const val B_LEVELS = 6

    private val paletteR = IntArray(256)
    private val paletteG = IntArray(256)
    private val paletteB = IntArray(256)

    init {
        var idx = 0
        for (r in 0 until R_LEVELS) {
            val rv = (r * 255) / (R_LEVELS - 1)
            for (g in 0 until G_LEVELS) {
                val gv = (g * 255) / (G_LEVELS - 1)
                for (b in 0 until B_LEVELS) {
                    val bv = (b * 255) / (B_LEVELS - 1)
                    paletteR[idx] = rv
                    paletteG[idx] = gv
                    paletteB[idx] = bv
                    idx++
                }
            }
        }
        val extraGrays = intArrayOf(40, 100, 160, 215)
        for (gr in extraGrays) {
            paletteR[idx] = gr
            paletteG[idx] = gr
            paletteB[idx] = gr
            idx++
        }
    }

    fun write(bitmap: Bitmap, out: OutputStream) {
        val w = bitmap.width.coerceAtMost(65535)
        val h = bitmap.height.coerceAtMost(65535)

        val buffered = BufferedOutputStream(out, 32 * 1024)

        // 1. Header: GIF89a
        buffered.write("GIF89a".toByteArray(Charsets.US_ASCII))

        // 2. Logical Screen Descriptor (7 bytes)
        writeShortLE(buffered, w)
        writeShortLE(buffered, h)
        // Packed: Global Color Table Flag=1, Color Res=7 (8-bit), Sort=0, Size of GCT=7 (2^(7+1)=256)
        buffered.write(0xF7)
        buffered.write(0) // Background color index
        buffered.write(0) // Pixel aspect ratio

        // 3. Global Color Table (256 * 3 = 768 bytes)
        for (i in 0 until 256) {
            buffered.write(paletteR[i])
            buffered.write(paletteG[i])
            buffered.write(paletteB[i])
        }

        // 4. Image Descriptor (10 bytes)
        buffered.write(0x2C)
        writeShortLE(buffered, 0) // Left
        writeShortLE(buffered, 0) // Top
        writeShortLE(buffered, w)
        writeShortLE(buffered, h)
        buffered.write(0x00) // No local color table, non-interlaced

        // 5. Quantize + Floyd-Steinberg Dither to 8-bit indices
        val indices = quantizeDithered(bitmap, w, h)

        // 6. LZW Image Data (min code size = 8)
        buffered.write(8)
        encodeLzw(indices, buffered)

        // 7. GIF Trailer
        buffered.write(0x3B)
        buffered.flush()
    }

    private fun quantizeDithered(bitmap: Bitmap, w: Int, h: Int): ByteArray {
        val out = ByteArray(w * h)
        val rowPixels = IntArray(w)

        // Two-row error buffers (curr & next) in fixed-point * 16
        var errRCurr = IntArray(w + 2)
        var errGCurr = IntArray(w + 2)
        var errBCurr = IntArray(w + 2)
        var errRNext = IntArray(w + 2)
        var errGNext = IntArray(w + 2)
        var errBNext = IntArray(w + 2)

        for (y in 0 until h) {
            bitmap.getPixels(rowPixels, 0, w, 0, y, w, 1)
            errRNext.fill(0)
            errGNext.fill(0)
            errBNext.fill(0)

            val rowOffset = y * w
            for (x in 0 until w) {
                val px = rowPixels[x]
                val a = (px ushr 24) and 0xFF
                // Composite transparent pixels over white for clean GIF output
                var r = (px ushr 16) and 0xFF
                var g = (px ushr 8) and 0xFF
                var b = px and 0xFF
                if (a < 255) {
                    val inv = 255 - a
                    r = (r * a + 255 * inv) / 255
                    g = (g * a + 255 * inv) / 255
                    b = (b * a + 255 * inv) / 255
                }

                r = (r + (errRCurr[x + 1] shr 4)).coerceIn(0, 255)
                g = (g + (errGCurr[x + 1] shr 4)).coerceIn(0, 255)
                b = (b + (errBCurr[x + 1] shr 4)).coerceIn(0, 255)

                // Direct fast lookup into 6×7×6 color cube
                val ri = (r * (R_LEVELS - 1) + 127) / 255
                val gi = (g * (G_LEVELS - 1) + 127) / 255
                val bi = (b * (B_LEVELS - 1) + 127) / 255
                val idx = (ri * G_LEVELS + gi) * B_LEVELS + bi
                out[rowOffset + x] = idx.toByte()

                val dr = r - paletteR[idx]
                val dg = g - paletteG[idx]
                val db = b - paletteB[idx]

                // Floyd-Steinberg weights: right 7/16, bottom-left 3/16, bottom 5/16, bottom-right 1/16
                errRCurr[x + 2] += dr * 7
                errGCurr[x + 2] += dg * 7
                errBCurr[x + 2] += db * 7

                errRNext[x] += dr * 3
                errGNext[x] += dg * 3
                errBNext[x] += db * 3

                errRNext[x + 1] += dr * 5
                errGNext[x + 1] += dg * 5
                errBNext[x + 1] += db * 5

                errRNext[x + 2] += dr
                errGNext[x + 2] += dg
                errBNext[x + 2] += db
            }

            val tr = errRCurr; errRCurr = errRNext; errRNext = tr
            val tg = errGCurr; errGCurr = errGNext; errGNext = tg
            val tb = errBCurr; errBCurr = errBNext; errBNext = tb
        }
        return out
    }

    private fun encodeLzw(pixels: ByteArray, out: OutputStream) {
        val clearCode = 256
        val eoiCode = 257
        val maxTableSize = 4096
        val hashSize = 5003

        val hashKeys = IntArray(hashSize) { -1 }
        val hashCodes = IntArray(hashSize)

        var codeSize = 9
        var nextCode = 258
        var maxCodeForSize = (1 shl codeSize) - 1

        val subBlock = ByteArray(255)
        var subBlockLen = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushSubBlock() {
            if (subBlockLen > 0) {
                out.write(subBlockLen)
                out.write(subBlock, 0, subBlockLen)
                subBlockLen = 0
            }
        }

        fun emitCode(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
                if (subBlockLen == 255) flushSubBlock()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        fun resetTable() {
            hashKeys.fill(-1)
            nextCode = 258
            codeSize = 9
            maxCodeForSize = (1 shl codeSize) - 1
        }

        emitCode(clearCode)
        if (pixels.isEmpty()) {
            emitCode(eoiCode)
            if (bitCount > 0) {
                subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
            }
            flushSubBlock()
            out.write(0)
            return
        }

        var prefix = pixels[0].toInt() and 0xFF

        for (i in 1 until pixels.size) {
            val k = pixels[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            var slot = ((k shl 4) xor prefix) % hashSize
            if (slot < 0) slot += hashSize
            val step = if (slot == 0) 1 else hashSize - slot

            var found = -1
            while (true) {
                val existing = hashKeys[slot]
                if (existing == key) {
                    found = hashCodes[slot]
                    break
                }
                if (existing == -1) break
                slot -= step
                if (slot < 0) slot += hashSize
            }

            if (found != -1) {
                prefix = found
            } else {
                emitCode(prefix)
                if (nextCode < maxTableSize) {
                    hashKeys[slot] = key
                    hashCodes[slot] = nextCode
                    if (nextCode > maxCodeForSize && codeSize < 12) {
                        codeSize++
                        maxCodeForSize = (1 shl codeSize) - 1
                    }
                    nextCode++
                } else {
                    emitCode(clearCode)
                    resetTable()
                }
                prefix = k
            }
        }

        emitCode(prefix)
        emitCode(eoiCode)

        if (bitCount > 0) {
            subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
        }
        flushSubBlock()
        out.write(0) // Block terminator
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
