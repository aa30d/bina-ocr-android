package ir.bina.ocr.ocr

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Port of the model repository's `geometry.crop_line64` / `polarity.is_dark_line`
 * crop contract.
 *
 * - 20 % vertical and 30 % horizontal margins measured in the line's ink height
 * - the crop is resized to 64 px high with the aspect ratio preserved
 * - a light-on-dark line is inverted, so the reader always sees dark ink on paper
 * - the true width is kept (never squashed) unless it would exceed the largest
 *   signature of the model, 8192 px
 */
object LineCropper {

    const val MAX_WIDTH = 8192
    private const val PAD_X = 0.3f
    private const val PAD_Y = 0.2f

    data class Crop(
        val ink: FloatArray,
        val width: Int,
        val dark: Boolean,
        val squashed: Boolean,
    )

    fun estimatedWidth(gray: GrayImage, box: LineBox): Int {
        val lineHeight = maxOf(1f, (box.y1 - box.y0).toFloat())
        val canvasWidth = box.width + 2f * PAD_X * lineHeight
        val canvasHeight = box.height + 2f * PAD_Y * lineHeight
        if (canvasHeight <= 0f) return 0
        return (canvasWidth * 64f / canvasHeight).roundToInt()
    }

    fun crop(gray: GrayImage, box: LineBox, darkOverride: Boolean? = null): Crop? {
        val lineHeight = (box.y1 - box.y0).toFloat()
        if (lineHeight < 3f || box.width < 2) return null

        val ix0 = floor(box.x0 - PAD_X * lineHeight).toInt()
        val ix1 = ceil(box.x1 + PAD_X * lineHeight).toInt()
        val iy0 = floor(box.y0 - PAD_Y * lineHeight).toInt()
        val iy1 = ceil(box.y1 + PAD_Y * lineHeight).toInt()
        val canvasWidth = ix1 - ix0
        val canvasHeight = iy1 - iy0
        if (canvasWidth <= 0 || canvasHeight <= 0) return null

        val dark = darkOverride ?: Polarity.darkLine(gray, box.x0, box.y0, box.x1, box.y1)
        var targetWidth = (canvasWidth * 64f / canvasHeight).roundToInt().coerceAtLeast(1)
        val squashed = targetWidth > MAX_WIDTH
        if (squashed) targetWidth = MAX_WIDTH

        val fill = if (dark) 0 else 255
        val canvas = ByteArray(canvasWidth * canvasHeight) { fill.toByte() }

        val sourceLeft = maxOf(0, ix0)
        val sourceTop = maxOf(0, iy0)
        val sourceRight = min(gray.width, ix1)
        val sourceBottom = min(gray.height, iy1)
        if (sourceRight > sourceLeft && sourceBottom > sourceTop) {
            for (y in sourceTop until sourceBottom) {
                System.arraycopy(
                    gray.data,
                    y * gray.width + sourceLeft,
                    canvas,
                    (y - iy0) * canvasWidth + (sourceLeft - ix0),
                    sourceRight - sourceLeft,
                )
            }
        }

        val resized = resizeBilinear(canvas, canvasWidth, canvasHeight, targetWidth, 64)
        val ink = FloatArray(64 * targetWidth)
        for (i in ink.indices) {
            val value = resized[i].toInt() and 0xFF
            ink[i] = if (dark) value / 255f else 1f - value / 255f
        }
        return Crop(ink = ink, width = targetWidth, dark = dark, squashed = squashed)
    }

    fun resizeBilinear(source: ByteArray, sourceWidth: Int, sourceHeight: Int, width: Int, height: Int): ByteArray {
        if (sourceWidth == width && sourceHeight == height) return source.copyOf()
        val out = ByteArray(width * height)
        val xScale = sourceWidth.toFloat() / width.toFloat()
        val yScale = sourceHeight.toFloat() / height.toFloat()
        for (y in 0 until height) {
            val fy = ((y + 0.5f) * yScale - 0.5f).coerceIn(0f, (sourceHeight - 1).toFloat())
            val y0 = floor(fy).toInt()
            val y1 = min(y0 + 1, sourceHeight - 1)
            val wy = fy - y0
            val rowBase = y * width
            for (x in 0 until width) {
                val fx = ((x + 0.5f) * xScale - 0.5f).coerceIn(0f, (sourceWidth - 1).toFloat())
                val x0 = floor(fx).toInt()
                val x1 = min(x0 + 1, sourceWidth - 1)
                val wx = fx - x0
                val p00 = source[y0 * sourceWidth + x0].toInt() and 0xFF
                val p10 = source[y0 * sourceWidth + x1].toInt() and 0xFF
                val p01 = source[y1 * sourceWidth + x0].toInt() and 0xFF
                val p11 = source[y1 * sourceWidth + x1].toInt() and 0xFF
                val top = p00 + (p10 - p00) * wx
                val bottom = p01 + (p11 - p01) * wx
                val value = (top + (bottom - top) * wy).roundToInt().coerceIn(0, 255)
                out[rowBase + x] = value.toByte()
            }
        }
        return out
    }
}
