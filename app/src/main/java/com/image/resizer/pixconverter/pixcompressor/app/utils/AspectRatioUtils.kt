package com.image.resizer.pixconverter.pixcompressor.app.utils

/**
 * Utility for aspect-ratio calculations.
 */
object AspectRatioUtils {

    /**
     * Given a source width/height and a target ratio (ratioX:ratioY),
     * returns the new (width, height) fitting within the source bounds.
     */
    fun calculateDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        ratioX: Float,
        ratioY: Float
    ): Pair<Int, Int> {
        if (ratioX <= 0 || ratioY <= 0) return sourceWidth to sourceHeight

        val targetRatio = ratioX / ratioY
        return if (sourceWidth.toFloat() / sourceHeight.toFloat() > targetRatio) {
            val newWidth = (sourceHeight * targetRatio).toInt()
            newWidth to sourceHeight
        } else {
            val newHeight = (sourceWidth / targetRatio).toInt()
            sourceWidth to newHeight
        }
    }

    /**
     * Calculates the crop rect (x, y, width, height) within source image
     * to achieve the target ratio, centered.
     */
    fun getCropRect(
        sourceWidth: Int,
        sourceHeight: Int,
        ratioX: Float,
        ratioY: Float
    ): android.graphics.Rect {
        val (newWidth, newHeight) = calculateDimensions(sourceWidth, sourceHeight, ratioX, ratioY)
        val x = (sourceWidth - newWidth) / 2
        val y = (sourceHeight - newHeight) / 2
        return android.graphics.Rect(x, y, x + newWidth, y + newHeight)
    }

    /**
     * Returns a GCD-reduced string representation of a ratio (e.g. "16:9").
     */
    fun simplifyRatio(width: Int, height: Int): String {
        val g = gcd(width, height)
        return "${width / g}:${height / g}"
    }

    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}
