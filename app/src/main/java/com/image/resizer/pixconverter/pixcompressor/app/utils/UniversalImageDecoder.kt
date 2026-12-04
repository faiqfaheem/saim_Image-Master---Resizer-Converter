package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.caverock.androidsvg.SVG
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Universal image decoder supporting ALL 13+ formats natively on-device:
 * JPG, PNG, WEBP, GIF, BMP, HEIC, AVIF, PSD (raw & PackBits RLE, RGB/CMYK/Gray/Indexed),
 * TGA (uncompressed & RLE, 8/16/24/32-bit), ICO (PNG & DIB), TIFF (II/MM, raw & PackBits),
 * and SVG (vector rendering via AndroidSVG).
 */
object UniversalImageDecoder {

    private const val TAG = "UniversalImageDecoder"

    /**
     * Decodes any supported image URI into an upright ARGB_8888 Bitmap.
     * Pass [maxDimension] > 0 to safely scale down for previews/thumbnails.
     */
    fun decodeUri(context: Context, uri: Uri, maxDimension: Int = 0): Bitmap? {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return null
            if (bytes.isEmpty()) return null
            val nameHint = runCatching { FileUtils.getFileName(context, uri) }.getOrDefault("")
            decodeBytes(bytes, nameHint, maxDimension)
        } catch (e: Exception) {
            Log.e(TAG, "decodeUri failed for $uri", e)
            null
        }
    }

    /**
     * Fast dimension probe for any image format (including PSD, TGA, ICO, TIFF, SVG, AVIF).
     */
    fun getDimensions(context: Context, uri: Uri): Pair<Int, Int> {
        return try {
            // Fast path: standard BitmapFactory bounds check
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                return opts.outWidth to opts.outHeight
            }
            // Fallback: read bytes and probe specialized header
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return 0 to 0
            val nameHint = runCatching { FileUtils.getFileName(context, uri) }.getOrDefault("")
            probeDimensionsFromBytes(bytes, nameHint)
        } catch (e: Exception) {
            Log.w(TAG, "getDimensions failed for $uri: ${e.message}")
            0 to 0
        }
    }

    fun decodeBytes(bytes: ByteArray, nameHint: String = "", maxDimension: Int = 0): Bitmap? {
        if (bytes.size < 4) return null

        // 1. Detect specialized formats by magic bytes first (reliable even on picker URIs without extension)
        val bmp: Bitmap? = when {
            isPsd(bytes) -> decodePsd(bytes)
            isSvg(bytes, nameHint) -> decodeSvg(bytes, if (maxDimension > 0) maxDimension else 1024)
            isIco(bytes) -> decodeIco(bytes)
            isTiff(bytes) -> {
                // Try Android native first (handles JPEG/LZW TIFF on newer Android), then custom baseline TIFF
                decodeNativeWithExif(bytes, maxDimension) ?: decodeTiff(bytes)
            }
            isTga(bytes, nameHint) -> decodeTga(bytes)
            else -> {
                // Standard Android formats (JPG, PNG, WEBP, GIF, BMP, HEIC, AVIF on API 31+)
                decodeNativeWithExif(bytes, maxDimension)
                    // Fallback to libavif/heif native coder (handles AVIF/HEIC on all Android versions)
                    ?: AvifWriter.decodeFallback(bytes)
                    // Last-resort TGA check if no magic header matched
                    ?: decodeTga(bytes)
            }
        }

        bmp ?: return null
        return if (maxDimension > 0) scaleDownIfNeeded(bmp, maxDimension) else bmp
    }

    private fun probeDimensionsFromBytes(bytes: ByteArray, nameHint: String): Pair<Int, Int> {
        if (bytes.size >= 26 && isPsd(bytes)) {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            val h = bb.getInt(14)
            val w = bb.getInt(18)
            if (w > 0 && h > 0) return w to h
        }
        if (bytes.size >= 18 && isTga(bytes, nameHint)) {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val w = bb.getShort(12).toInt() and 0xFFFF
            val h = bb.getShort(14).toInt() and 0xFFFF
            if (w > 0 && h > 0) return w to h
        }
        if (isSvg(bytes, nameHint)) {
            runCatching {
                val svg = SVG.getFromInputStream(ByteArrayInputStream(bytes))
                val vb = svg.documentViewBox
                val w = (svg.documentWidth.takeIf { it > 0f } ?: vb?.width() ?: 512f).toInt()
                val h = (svg.documentHeight.takeIf { it > 0f } ?: vb?.height() ?: 512f).toInt()
                if (w > 0 && h > 0) return w to h
            }
        }
        if (isIco(bytes) && bytes.size >= 22) {
            val count = (bytes[4].toInt() and 0xFF) or ((bytes[5].toInt() and 0xFF) shl 8)
            var bestW = 0
            var bestH = 0
            for (i in 0 until min(count, 32)) {
                val off = 6 + i * 16
                if (off + 16 > bytes.size) break
                val w = (bytes[off].toInt() and 0xFF).let { if (it == 0) 256 else it }
                val h = (bytes[off + 1].toInt() and 0xFF).let { if (it == 0) 256 else it }
                if (w * h > bestW * bestH) {
                    bestW = w; bestH = h
                }
            }
            if (bestW > 0 && bestH > 0) return bestW to bestH
        }
        // Fallback: decode (handles AVIF, TIFF, etc.)
        val decoded = decodeBytes(bytes, nameHint, maxDimension = 0) ?: return 0 to 0
        val dims = decoded.width to decoded.height
        decoded.recycle()
        return dims
    }

    // ─── Magic Byte Checks ────────────────────────────────────────────────────

    fun isPsd(b: ByteArray): Boolean =
        b.size >= 26 && b[0] == '8'.code.toByte() && b[1] == 'B'.code.toByte() &&
            b[2] == 'P'.code.toByte() && b[3] == 'S'.code.toByte()

    fun isTiff(b: ByteArray): Boolean =
        b.size >= 8 && (
            (b[0] == 'I'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 42.toByte() && b[3] == 0.toByte()) ||
                (b[0] == 'M'.code.toByte() && b[1] == 'M'.code.toByte() && b[2] == 0.toByte() && b[3] == 42.toByte())
            )

    fun isIco(b: ByteArray): Boolean =
        b.size >= 22 && b[0] == 0.toByte() && b[1] == 0.toByte() &&
            b[2] == 1.toByte() && b[3] == 0.toByte()

    fun isSvg(b: ByteArray, nameHint: String = ""): Boolean {
        if (nameHint.endsWith(".svg", ignoreCase = true)) return true
        val headLen = min(b.size, 512)
        val head = String(b, 0, headLen, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return head.startsWith("<svg", ignoreCase = true) ||
            (head.startsWith("<?xml", ignoreCase = true) && head.contains("<svg", ignoreCase = true)) ||
            (head.startsWith("<!--") && head.contains("<svg", ignoreCase = true))
    }

    fun isTga(b: ByteArray, nameHint: String = ""): Boolean {
        if (b.size < 18) return false
        if (nameHint.endsWith(".tga", ignoreCase = true)) return true
        // TGA v2 footer signature "TRUEVISION-XFILE.\0"
        if (b.size >= 26) {
            val sig = String(b, b.size - 18, 16, Charsets.US_ASCII)
            if (sig == "TRUEVISION-XFILE") return true
        }
        // Heuristic check only when not another known format
        val colorMapType = b[1].toInt() and 0xFF
        val imageType = b[2].toInt() and 0xFF
        val bpp = b[16].toInt() and 0xFF
        val bb = ByteBuffer.wrap(b, 0, 18).order(ByteOrder.LITTLE_ENDIAN)
        val w = bb.getShort(12).toInt() and 0xFFFF
        val h = bb.getShort(14).toInt() and 0xFFFF
        return (colorMapType == 0 || colorMapType == 1) &&
            imageType in setOf(2, 3, 10, 11) &&
            bpp in setOf(8, 16, 24, 32) &&
            w in 1..16384 && h in 1..16384 &&
            !isPngOrJpgOrGifOrBmp(b)
    }

    private fun isPngOrJpgOrGifOrBmp(b: ByteArray): Boolean {
        if (b.size < 4) return false
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        return (b0 == 0xFF && b1 == 0xD8) || // JPEG
            (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) || // PNG
            (b0 == 0x47 && b1 == 0x49 && b2 == 0x46) || // GIF
            (b0 == 0x42 && b1 == 0x4D) || // BMP
            (b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46) // RIFF/WEBP
    }

    // ─── 1. Native Android + EXIF Orientation ─────────────────────────────────

    private fun decodeNativeWithExif(bytes: ByteArray, maxDimension: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options()
            if (maxDimension > 0) {
                opts.inJustDecodeBounds = true
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                val maxSrc = max(opts.outWidth, opts.outHeight)
                var sample = 1
                while (maxSrc / (sample * 2) >= maxDimension) sample *= 2
                opts.inJustDecodeBounds = false
                opts.inSampleSize = sample
            }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null

            val rotation = runCatching {
                ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                ).let {
                    when (it) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                }
            }.getOrDefault(0f)

            if (rotation == 0f) return bmp
            val rotated = Bitmap.createBitmap(
                bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true
            )
            if (rotated !== bmp) bmp.recycle()
            rotated
        } catch (_: Exception) {
            null
        }
    }

    // ─── 2. Adobe Photoshop (.psd) Decoder (Raw & PackBits RLE) ──────────────

    private fun decodePsd(bytes: ByteArray): Bitmap? {
        return try {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            val version = bb.getShort(4).toInt() and 0xFFFF // 1 = PSD, 2 = PSB
            if (version != 1 && version != 2) return null

            val channels = bb.getShort(12).toInt() and 0xFFFF
            val height = bb.getInt(14)
            val width = bb.getInt(18)
            val depth = bb.getShort(22).toInt() and 0xFFFF
            val colorMode = bb.getShort(24).toInt() and 0xFFFF // 1=Gray, 2=Indexed, 3=RGB, 4=CMYK

            if (width <= 0 || height <= 0 || width > 16384 || height > 16384 || channels <= 0) return null
            if (depth != 8 && depth != 16) return null

            var pos = 26
            // Section 2: Color Mode Data
            if (pos + 4 > bytes.size) return null
            val colorDataLen = bb.getInt(pos)
            pos += 4
            val indexedPalette = if (colorMode == 2 && colorDataLen == 768 && pos + 768 <= bytes.size) {
                bytes.copyOfRange(pos, pos + 768)
            } else null
            pos += colorDataLen

            // Section 3: Image Resources
            if (pos + 4 > bytes.size) return null
            val resLen = bb.getInt(pos)
            pos += 4 + resLen

            // Section 4: Layer and Mask Information
            val layerLen: Long = if (version == 1) {
                if (pos + 4 > bytes.size) return null
                val l = bb.getInt(pos).toLong() and 0xFFFFFFFFL
                pos += 4
                l
            } else {
                if (pos + 8 > bytes.size) return null
                val l = bb.getLong(pos)
                pos += 8
                l
            }
            pos += layerLen.toInt()

            // Section 5: Merged Image Data
            if (pos + 2 > bytes.size) return null
            val compression = bb.getShort(pos).toInt() and 0xFFFF
            pos += 2

            val neededChannels = when (colorMode) {
                1 -> min(channels, 2)      // Gray (+ optional Alpha)
                2 -> 1                     // Indexed
                3 -> min(channels, 4)      // RGB (+ optional Alpha)
                4 -> min(channels, 5)      // CMYK (+ optional Alpha)
                else -> min(channels, 4)
            }
            val bytesPerSample = depth / 8
            val rowRawBytes = width * bytesPerSample
            val planeSize = width * height
            val planes = Array(neededChannels) { ByteArray(planeSize) }

            when (compression) {
                0 -> {
                    // Raw uncompressed planar data
                    for (c in 0 until neededChannels) {
                        val dest = planes[c]
                        if (bytesPerSample == 1) {
                            val avail = min(planeSize, bytes.size - pos)
                            if (avail > 0) System.arraycopy(bytes, pos, dest, 0, avail)
                            pos += planeSize
                        } else {
                            // 16-bit big-endian: take high byte
                            for (i in 0 until planeSize) {
                                if (pos + 1 >= bytes.size) break
                                dest[i] = bytes[pos]
                                pos += 2
                            }
                        }
                    }
                }
                1 -> {
                    // PackBits RLE planar data
                    val totalScanlines = height * channels
                    val countSize = if (version == 1) 2 else 4
                    if (pos + totalScanlines * countSize > bytes.size) return null

                    val scanlineByteCounts = IntArray(totalScanlines)
                    for (i in 0 until totalScanlines) {
                        scanlineByteCounts[i] = if (version == 1) {
                            val v = bb.getShort(pos).toInt() and 0xFFFF
                            pos += 2
                            v
                        } else {
                            val v = bb.getInt(pos)
                            pos += 4
                            v
                        }
                    }

                    val rowBuf = ByteArray(rowRawBytes)
                    for (c in 0 until channels) {
                        for (y in 0 until height) {
                            val compressedLen = scanlineByteCounts[c * height + y]
                            if (c < neededChannels) {
                                decodePackBits(bytes, pos, compressedLen, rowBuf, rowRawBytes)
                                val dest = planes[c]
                                val rowOff = y * width
                                if (bytesPerSample == 1) {
                                    System.arraycopy(rowBuf, 0, dest, rowOff, width)
                                } else {
                                    for (x in 0 until width) {
                                        dest[rowOff + x] = rowBuf[x * 2]
                                    }
                                }
                            }
                            pos += compressedLen
                            if (pos > bytes.size) break
                        }
                    }
                }
                else -> {
                    Log.w(TAG, "Unsupported PSD compression type: $compression")
                    return null
                }
            }

            // Assemble ARGB pixels
            val pixels = IntArray(planeSize)
            when (colorMode) {
                3 -> { // RGB / RGBA
                    val rP = planes[0]
                    val gP = if (neededChannels > 1) planes[1] else rP
                    val bP = if (neededChannels > 2) planes[2] else rP
                    val aP = if (neededChannels >= 4) planes[3] else null
                    for (i in 0 until planeSize) {
                        val r = rP[i].toInt() and 0xFF
                        val g = gP[i].toInt() and 0xFF
                        val b = bP[i].toInt() and 0xFF
                        val a = aP?.let { it[i].toInt() and 0xFF } ?: 255
                        pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                1 -> { // Grayscale
                    val gP = planes[0]
                    val aP = if (neededChannels >= 2) planes[1] else null
                    for (i in 0 until planeSize) {
                        val v = gP[i].toInt() and 0xFF
                        val a = aP?.let { it[i].toInt() and 0xFF } ?: 255
                        pixels[i] = (a shl 24) or (v shl 16) or (v shl 8) or v
                    }
                }
                2 -> { // Indexed color
                    val idxP = planes[0]
                    val pal = indexedPalette
                    for (i in 0 until planeSize) {
                        val idx = idxP[i].toInt() and 0xFF
                        if (pal != null) {
                            val r = pal[idx].toInt() and 0xFF
                            val g = pal[256 + idx].toInt() and 0xFF
                            val b = pal[512 + idx].toInt() and 0xFF
                            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        } else {
                            pixels[i] = (0xFF shl 24) or (idx shl 16) or (idx shl 8) or idx
                        }
                    }
                }
                4 -> { // CMYK (Photoshop stores inverted 0=100% ink, 255=0% ink)
                    val cP = planes[0]
                    val mP = if (neededChannels > 1) planes[1] else cP
                    val yP = if (neededChannels > 2) planes[2] else cP
                    val kP = if (neededChannels > 3) planes[3] else cP
                    val aP = if (neededChannels >= 5) planes[4] else null
                    for (i in 0 until planeSize) {
                        val c = cP[i].toInt() and 0xFF
                        val m = mP[i].toInt() and 0xFF
                        val y = yP[i].toInt() and 0xFF
                        val k = kP[i].toInt() and 0xFF
                        val r = (c * k) / 255
                        val g = (m * k) / 255
                        val b = (y * k) / 255
                        val a = aP?.let { it[i].toInt() and 0xFF } ?: 255
                        pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                else -> return null
            }

            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            Log.e(TAG, "decodePsd failed", e)
            null
        }
    }

    private fun decodePackBits(
        src: ByteArray,
        srcOffset: Int,
        srcLen: Int,
        dst: ByteArray,
        dstLen: Int
    ) {
        var inPos = srcOffset
        val inEnd = min(srcOffset + srcLen, src.size)
        var outPos = 0
        while (inPos < inEnd && outPos < dstLen) {
            val n = src[inPos++].toInt() // signed byte -128..127
            when {
                n in 0..127 -> {
                    val count = min(n + 1, min(inEnd - inPos, dstLen - outPos))
                    System.arraycopy(src, inPos, dst, outPos, count)
                    inPos += count
                    outPos += count
                }
                n in -127..-1 -> {
                    if (inPos >= inEnd) break
                    val v = src[inPos++]
                    val count = min(1 - n, dstLen - outPos)
                    for (k in 0 until count) dst[outPos++] = v
                }
                else -> { /* -128 = no-op */ }
            }
        }
    }

    // ─── 3. SVG Vector Decoder (AndroidSVG) ───────────────────────────────────

    private fun decodeSvg(bytes: ByteArray, targetMaxDim: Int = 1024): Bitmap? {
        return try {
            val svg = SVG.getFromInputStream(ByteArrayInputStream(bytes))
            val vb = svg.documentViewBox
            val rawW = svg.documentWidth.takeIf { it > 0f } ?: vb?.width() ?: 512f
            val rawH = svg.documentHeight.takeIf { it > 0f } ?: vb?.height() ?: 512f
            val aspect = (rawW / rawH).coerceIn(0.05f, 20f)

            val outW: Int
            val outH: Int
            val desiredMax = targetMaxDim.coerceIn(256, 2048)
            if (rawW >= rawH) {
                outW = desiredMax
                outH = (desiredMax / aspect).toInt().coerceIn(1, 2048)
            } else {
                outH = desiredMax
                outW = (desiredMax * aspect).toInt().coerceIn(1, 2048)
            }

            if (vb == null && rawW > 0f && rawH > 0f) {
                svg.setDocumentViewBox(0f, 0f, rawW, rawH)
            }
            svg.setDocumentWidth(outW.toFloat())
            svg.setDocumentHeight(outH.toFloat())

            val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            svg.renderToCanvas(canvas)
            bitmap
        } catch (e: Exception) {
            Log.e(TAG, "decodeSvg failed", e)
            null
        }
    }

    // ─── 4. Windows / Web ICO Decoder (PNG-in-ICO & DIB) ─────────────────────

    private fun decodeIco(bytes: ByteArray): Bitmap? {
        return try {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val count = bb.getShort(4).toInt() and 0xFFFF
            if (count <= 0) return null

            var bestIdx = -1
            var bestScore = -1L
            for (i in 0 until min(count, 64)) {
                val off = 6 + i * 16
                if (off + 16 > bytes.size) break
                val w = (bytes[off].toInt() and 0xFF).let { if (it == 0) 256 else it }
                val h = (bytes[off + 1].toInt() and 0xFF).let { if (it == 0) 256 else it }
                val bpp = (bb.getShort(off + 6).toInt() and 0xFFFF).coerceAtLeast(8)
                val score = w.toLong() * h.toLong() * bpp.toLong()
                if (score > bestScore) {
                    bestScore = score
                    bestIdx = i
                }
            }
            if (bestIdx < 0) return null

            val entryOff = 6 + bestIdx * 16
            val imgSize = bb.getInt(entryOff + 8)
            val imgOffset = bb.getInt(entryOff + 12)
            if (imgOffset < 0 || imgSize <= 0 || imgOffset + imgSize > bytes.size) return null

            // Check if embedded payload is PNG
            if (imgSize >= 8 &&
                (bytes[imgOffset].toInt() and 0xFF) == 0x89 &&
                bytes[imgOffset + 1] == 'P'.code.toByte() &&
                bytes[imgOffset + 2] == 'N'.code.toByte() &&
                bytes[imgOffset + 3] == 'G'.code.toByte()
            ) {
                return BitmapFactory.decodeByteArray(bytes, imgOffset, imgSize)
            }

            // DIB (BITMAPINFOHEADER) payload
            if (imgSize < 40) return null
            val headerSize = bb.getInt(imgOffset)
            val w = bb.getInt(imgOffset + 4)
            val h = bb.getInt(imgOffset + 8) / 2 // ICO DIB height includes AND mask
            val bpp = bb.getShort(imgOffset + 14).toInt() and 0xFFFF
            if (w <= 0 || h <= 0 || w > 1024 || h > 1024) return null

            val pixelStart = imgOffset + headerSize
            val pixels = IntArray(w * h)
            when (bpp) {
                32 -> {
                    for (y in 0 until h) {
                        val srcRow = pixelStart + (h - 1 - y) * w * 4
                        if (srcRow + w * 4 > bytes.size) break
                        for (x in 0 until w) {
                            val p = srcRow + x * 4
                            val b = bytes[p].toInt() and 0xFF
                            val g = bytes[p + 1].toInt() and 0xFF
                            val r = bytes[p + 2].toInt() and 0xFF
                            val a = bytes[p + 3].toInt() and 0xFF
                            pixels[y * w + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                    Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
                }
                24 -> {
                    val stride = ((w * 3 + 3) / 4) * 4
                    for (y in 0 until h) {
                        val srcRow = pixelStart + (h - 1 - y) * stride
                        if (srcRow + w * 3 > bytes.size) break
                        for (x in 0 until w) {
                            val p = srcRow + x * 3
                            val b = bytes[p].toInt() and 0xFF
                            val g = bytes[p + 1].toInt() and 0xFF
                            val r = bytes[p + 2].toInt() and 0xFF
                            pixels[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                    }
                    Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
                }
                else -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (e: Exception) {
            Log.e(TAG, "decodeIco failed", e)
            null
        }
    }

    // ─── 5. Truevision TGA Decoder (Uncompressed & RLE, 8/16/24/32-bit) ──────

    private fun decodeTga(bytes: ByteArray): Bitmap? {
        return try {
            if (bytes.size < 18) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val idLen = bytes[0].toInt() and 0xFF
            val colorMapType = bytes[1].toInt() and 0xFF
            val imageType = bytes[2].toInt() and 0xFF
            val colorMapLen = bb.getShort(5).toInt() and 0xFFFF
            val colorMapBpp = bytes[7].toInt() and 0xFF
            val w = bb.getShort(12).toInt() and 0xFFFF
            val h = bb.getShort(14).toInt() and 0xFFFF
            val bpp = bytes[16].toInt() and 0xFF
            val descriptor = bytes[17].toInt() and 0xFF

            if (w <= 0 || h <= 0 || w > 16384 || h > 16384) return null
            if (imageType !in setOf(2, 3, 10, 11)) return null
            val bytesPerPixel = bpp / 8
            if (bytesPerPixel !in setOf(1, 2, 3, 4)) return null

            var pos = 18 + idLen
            if (colorMapType == 1) {
                pos += colorMapLen * ((colorMapBpp + 7) / 8)
            }
            if (pos >= bytes.size) return null

            val total = w * h
            val rawPixels = IntArray(total)
            val isRle = imageType == 10 || imageType == 11

            fun readPixel(): Int {
                if (pos + bytesPerPixel > bytes.size) return 0
                return when (bytesPerPixel) {
                    1 -> {
                        val v = bytes[pos++].toInt() and 0xFF
                        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                    }
                    2 -> {
                        val lo = bytes[pos++].toInt() and 0xFF
                        val hi = bytes[pos++].toInt() and 0xFF
                        val v = lo or (hi shl 8)
                        val r = ((v ushr 10) and 0x1F) * 255 / 31
                        val g = ((v ushr 5) and 0x1F) * 255 / 31
                        val b = (v and 0x1F) * 255 / 31
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    3 -> {
                        val b = bytes[pos++].toInt() and 0xFF
                        val g = bytes[pos++].toInt() and 0xFF
                        val r = bytes[pos++].toInt() and 0xFF
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    else -> {
                        val b = bytes[pos++].toInt() and 0xFF
                        val g = bytes[pos++].toInt() and 0xFF
                        val r = bytes[pos++].toInt() and 0xFF
                        val a = bytes[pos++].toInt() and 0xFF
                        (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }

            if (!isRle) {
                for (i in 0 until total) rawPixels[i] = readPixel()
            } else {
                var i = 0
                while (i < total && pos < bytes.size) {
                    val header = bytes[pos++].toInt() and 0xFF
                    val runLen = (header and 0x7F) + 1
                    if ((header and 0x80) != 0) {
                        val px = readPixel()
                        repeat(min(runLen, total - i)) { rawPixels[i++] = px }
                    } else {
                        repeat(min(runLen, total - i)) { rawPixels[i++] = readPixel() }
                    }
                }
            }

            val topOrigin = (descriptor and 0x20) != 0
            if (!topOrigin) {
                // Flip vertically from bottom-left to top-left
                val flipped = IntArray(total)
                for (y in 0 until h) {
                    System.arraycopy(rawPixels, (h - 1 - y) * w, flipped, y * w, w)
                }
                return Bitmap.createBitmap(flipped, w, h, Bitmap.Config.ARGB_8888)
            }
            Bitmap.createBitmap(rawPixels, w, h, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            Log.e(TAG, "decodeTga failed", e)
            null
        }
    }

    // ─── 6. Baseline TIFF Decoder (II/MM, Raw & PackBits, RGB/RGBA/Gray) ─────

    private fun decodeTiff(bytes: ByteArray): Bitmap? {
        return try {
            val order = if (bytes[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            val bb = ByteBuffer.wrap(bytes).order(order)
            val ifdOff = bb.getInt(4)
            if (ifdOff < 8 || ifdOff + 2 > bytes.size) return null

            val entryCount = bb.getShort(ifdOff).toInt() and 0xFFFF
            var width = 0
            var height = 0
            var compression = 1
            var photometric = 2
            var samplesPerPixel = 3
            var rowsPerStrip = 0
            var stripOffsets = IntArray(0)
            var stripByteCounts = IntArray(0)

            fun readTagValue(type: Int, count: Int, valOff: Int): IntArray {
                val typeSize = when (type) {
                    1, 2, 6, 7 -> 1
                    3, 8 -> 2
                    4, 9 -> 4
                    else -> 4
                }
                val totalBytes = count * typeSize
                val start = if (totalBytes <= 4) valOff else bb.getInt(valOff)
                if (start < 0 || start + totalBytes > bytes.size) return IntArray(0)
                return IntArray(count) { i ->
                    when (typeSize) {
                        1 -> bytes[start + i].toInt() and 0xFF
                        2 -> bb.getShort(start + i * 2).toInt() and 0xFFFF
                        else -> bb.getInt(start + i * 4)
                    }
                }
            }

            for (i in 0 until entryCount) {
                val off = ifdOff + 2 + i * 12
                if (off + 12 > bytes.size) break
                val tag = bb.getShort(off).toInt() and 0xFFFF
                val type = bb.getShort(off + 2).toInt() and 0xFFFF
                val count = bb.getInt(off + 4)
                val vals = readTagValue(type, count, off + 8)
                if (vals.isEmpty()) continue
                when (tag) {
                    256 -> width = vals[0]
                    257 -> height = vals[0]
                    259 -> compression = vals[0]
                    262 -> photometric = vals[0]
                    273 -> stripOffsets = vals
                    277 -> samplesPerPixel = vals[0]
                    278 -> rowsPerStrip = vals[0]
                    279 -> stripByteCounts = vals
                }
            }

            if (width <= 0 || height <= 0 || stripOffsets.isEmpty()) return null
            if (compression != 1 && compression != 32773) return null
            if (rowsPerStrip <= 0) rowsPerStrip = height

            val pixels = IntArray(width * height)
            var curY = 0
            for (s in stripOffsets.indices) {
                if (curY >= height) break
                val rowsHere = min(rowsPerStrip, height - curY)
                val sOff = stripOffsets[s]
                val sLen = stripByteCounts.getOrNull(s) ?: (rowsHere * width * samplesPerPixel)
                val expectedRaw = rowsHere * width * samplesPerPixel
                val raw = ByteArray(expectedRaw)

                if (compression == 1) {
                    val avail = min(expectedRaw, bytes.size - sOff)
                    if (avail > 0) System.arraycopy(bytes, sOff, raw, 0, avail)
                } else {
                    decodePackBits(bytes, sOff, sLen, raw, expectedRaw)
                }

                var p = 0
                for (r in 0 until rowsHere) {
                    val rowBase = (curY + r) * width
                    for (x in 0 until width) {
                        if (p + samplesPerPixel > raw.size) break
                        val px = when {
                            samplesPerPixel >= 4 -> {
                                val rr = raw[p].toInt() and 0xFF
                                val gg = raw[p + 1].toInt() and 0xFF
                                val bbC = raw[p + 2].toInt() and 0xFF
                                val aa = raw[p + 3].toInt() and 0xFF
                                (aa shl 24) or (rr shl 16) or (gg shl 8) or bbC
                            }
                            samplesPerPixel == 3 -> {
                                val rr = raw[p].toInt() and 0xFF
                                val gg = raw[p + 1].toInt() and 0xFF
                                val bbC = raw[p + 2].toInt() and 0xFF
                                (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bbC
                            }
                            else -> {
                                var v = raw[p].toInt() and 0xFF
                                if (photometric == 0) v = 255 - v
                                (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                            }
                        }
                        pixels[rowBase + x] = px
                        p += samplesPerPixel
                    }
                }
                curY += rowsHere
            }

            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) {
            Log.e(TAG, "decodeTiff failed", e)
            null
        }
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val maxSide = max(src.width, src.height)
        if (maxSide <= maxDim) return src
        val scale = maxDim.toFloat() / maxSide
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        if (scaled !== src) src.recycle()
        return scaled
    }
}
