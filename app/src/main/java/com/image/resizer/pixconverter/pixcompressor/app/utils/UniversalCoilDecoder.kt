package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.graphics.drawable.BitmapDrawable
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options

/**
 * Custom Coil Decoder that renders PSD, TGA, ICO, TIFF, AVIF, and HEIC thumbnails & previews
 * everywhere Coil's `imageView.load(uri)` is used across the entire app.
 */
class UniversalCoilDecoder(
    private val result: SourceResult,
    private val options: Options
) : Decoder {

    override suspend fun decode(): DecodeResult? {
        val bytes = result.source.source().readByteArray()
        if (bytes.isEmpty()) return null
        val bmp = UniversalImageDecoder.decodeBytes(bytes, maxDimension = 1440) ?: return null
        return DecodeResult(
            drawable = BitmapDrawable(options.context.resources, bmp),
            isSampled = true
        )
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            val source = result.source.source()
            val peek = source.peek()
            val head = ByteArray(64)
            val read = peek.read(head)
            if (read < 4) return null
            val slice = if (read == head.size) head else head.copyOf(read)

            val mime = result.mimeType.orEmpty().lowercase()
            val needsUniversal =
                UniversalImageDecoder.isPsd(slice) ||
                    UniversalImageDecoder.isIco(slice) ||
                    UniversalImageDecoder.isTiff(slice) ||
                    UniversalImageDecoder.isTga(slice) ||
                    mime.contains("photoshop") ||
                    mime.contains("psd") ||
                    mime.contains("tga") ||
                    mime.contains("targa") ||
                    mime.contains("x-icon") ||
                    mime.contains("tiff") ||
                    mime.contains("avif") ||
                    isAvifHeader(slice)

            return if (needsUniversal) UniversalCoilDecoder(result, options) else null
        }

        private fun isAvifHeader(b: ByteArray): Boolean {
            if (b.size < 12) return false
            val ftyp = String(b, 4, 4, Charsets.US_ASCII)
            if (ftyp != "ftyp") return false
            val brand = String(b, 8, 4, Charsets.US_ASCII)
            return brand == "avif" || brand == "avis" || brand == "mif1"
        }
    }
}
