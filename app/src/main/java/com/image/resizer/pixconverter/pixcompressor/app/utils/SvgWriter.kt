package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/**
 * Standards-compliant SVG 1.1 / 2.0 container writer.
 * Wraps the bitmap inside a clean responsive SVG with exact viewBox dimensions,
 * ready for browsers, Figma, Canva, Illustrator, and web embeds.
 */
object SvgWriter {

    fun write(bitmap: Bitmap, out: OutputStream, quality: Int = 92) {
        val w = bitmap.width
        val h = bitmap.height

        val usePng = bitmap.hasAlpha() || quality >= 98
        val dataMime = if (usePng) "image/png" else "image/jpeg"
        val format = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val encodedBytes = ByteArrayOutputStream().use { baos ->
            bitmap.compress(format, if (usePng) 100 else quality.coerceIn(50, 100), baos)
            baos.toByteArray()
        }
        val b64 = Base64.encodeToString(encodedBytes, Base64.NO_WRAP)

        val svg = buildString(b64.length + 256) {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append('\n')
            append("""<svg xmlns="http://www.w3.org/2000/svg" width="$w" height="$h" viewBox="0 0 $w $h">""")
            append('\n')
            append("""  <image width="$w" height="$h" preserveAspectRatio="xMidYMid meet" href="data:$dataMime;base64,$b64"/>""")
            append('\n')
            append("</svg>\n")
        }

        out.write(svg.toByteArray(StandardCharsets.UTF_8))
        out.flush()
    }
}
