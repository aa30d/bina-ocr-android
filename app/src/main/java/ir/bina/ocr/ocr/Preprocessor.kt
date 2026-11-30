package ir.bina.ocr.ocr

import ir.bina.ocr.model.OcrOptions
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.tan

/**
 * Page preparation: a detection-resolution copy, a skew estimate, an ink mask
 * and the polarity of the page.
 *
 * Line detection runs on the small copy; the recognizer crops always come from
 * the full-resolution raster, which is what the model was trained for.
 */
object Preprocessor {

    private const val DETECT_LONG_SIDE = 1100

    data class Prepared(
        val gray: GrayImage,
        val mask: BooleanArray,
        val detectWidth: Int,
        val detectHeight: Int,
        val scaleX: Float,
        val scaleY: Float,
        val deskewDegrees: Float,
        val inverted: Boolean,
    )

    private data class MaskResult(
        val mask: BooleanArray,
        val width: Int,
        val height: Int,
        val inverted: Boolean,
    )

    fun prepare(source: GrayImage, options: OcrOptions): Prepared {
        var gray = source
        var mask = buildMask(gray, options)
        var deskew = 0f

        if (options.autoDeskew) {
            val angle = skewAngle(mask.mask, mask.width, mask.height)
            if (abs(angle) >= 0.4f) {
                val baseline = projectionScore(mask.mask, mask.width, mask.height, 0f)
                for (candidate in floatArrayOf(-angle, angle)) {
                    val rotated = GrayImage.rotate(gray, candidate)
                    val candidateMask = buildMask(rotated, options)
                    val score = projectionScore(candidateMask.mask, candidateMask.width, candidateMask.height, 0f)
                    if (score > baseline * 1.01) {
                        gray = rotated
                        mask = candidateMask
                        deskew = candidate
                        break
                    }
                }
            }
        }

        val cleaned = Binarizer.despeckle(mask.mask, mask.width, mask.height)
        val withoutRules = Binarizer.removeRules(cleaned, mask.width, mask.height)
        return Prepared(
            gray = gray,
            mask = withoutRules,
            detectWidth = mask.width,
            detectHeight = mask.height,
            scaleX = gray.width.toFloat() / mask.width.toFloat(),
            scaleY = gray.height.toFloat() / mask.height.toFloat(),
            deskewDegrees = deskew,
            inverted = mask.inverted,
        )
    }

    private fun buildMask(gray: GrayImage, options: OcrOptions): MaskResult {
        val detect = GrayImage.scaledDown(gray, DETECT_LONG_SIDE)
        val inverted = Polarity.darkBackground(detect)
        val work = if (inverted) GrayImage.invert(detect) else detect
        val mask = Binarizer.mask(work, options.threshold)
        return MaskResult(mask, work.width, work.height, inverted)
    }

    /** Estimated skew angle (degrees) of the text lines in the mask. */
    fun skewAngle(mask: BooleanArray, width: Int, height: Int): Float {
        var count = 0
        for (value in mask) if (value) count++
        if (count < 150) return 0f
        val xs = IntArray(count)
        val ys = IntArray(count)
        var index = 0
        for (y in 0 until height) {
            val base = y * width
            for (x in 0 until width) {
                if (mask[base + x]) {
                    xs[index] = x
                    ys[index] = y
                    index++
                }
            }
        }
        var bestAngle = 0f
        var bestScore = -1.0
        var degrees = -6f
        while (degrees <= 6.0001f) {
            val score = shearScore(xs, ys, width, height, degrees)
            if (score > bestScore) {
                bestScore = score
                bestAngle = degrees
            }
            degrees += 0.5f
        }
        return bestAngle
    }

    private fun shearScore(xs: IntArray, ys: IntArray, width: Int, height: Int, degrees: Float): Double {
        val slope = tan(Math.toRadians(degrees.toDouble())).toFloat()
        val span = (abs(slope) * width).toInt() + 2
        val rows = IntArray(height + span + 2)
        val offset = if (slope < 0f) (abs(slope) * width).toInt() + 1 else 1
        for (i in xs.indices) {
            val row = ys[i] + (slope * xs[i]).toInt() + offset
            if (row in rows.indices) rows[row]++
        }
        return variance(rows)
    }

    fun projectionScore(mask: BooleanArray, width: Int, height: Int, degrees: Float): Double {
        val slope = tan(Math.toRadians(degrees.toDouble())).toFloat()
        val span = (abs(slope) * width).toInt() + 2
        val rows = IntArray(height + span + 2)
        val offset = if (slope < 0f) (abs(slope) * width).toInt() + 1 else 1
        for (y in 0 until height) {
            val base = y * width
            for (x in 0 until width) {
                if (!mask[base + x]) continue
                val row = y + (slope * x).toInt() + offset
                if (row in rows.indices) rows[row]++
            }
        }
        return variance(rows)
    }

    private fun variance(values: IntArray): Double {
        if (values.isEmpty()) return 0.0
        var sum = 0.0
        var squares = 0.0
        for (value in values) {
            sum += value
            squares += value.toDouble() * value.toDouble()
        }
        val n = values.size.toDouble()
        val mean = sum / n
        return max(0.0, squares / n - mean * mean)
    }
}
