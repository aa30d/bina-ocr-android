package ir.bina.ocr.ocr

import ir.bina.ocr.model.ThresholdMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Turns a grayscale page into an ink mask (`true` == ink).
 *
 * The local (Sauvola) threshold is implemented with sliding window column sums,
 * so it needs O(width) memory instead of a full integral image: pages stay small
 * in RAM even at 3600 px on the long side.
 */
object Binarizer {

    fun mask(gray: GrayImage, mode: ThresholdMode): BooleanArray = when (mode) {
        ThresholdMode.SAUVOLA -> sauvola(gray)
        ThresholdMode.OTSU -> otsuMask(gray)
    }

    fun otsuThreshold(gray: GrayImage): Int {
        val hist = GrayImage.histogram(gray, 0, 0, gray.width - 1, gray.height - 1)
        var total = 0L
        var sum = 0.0
        for (v in 0 until 256) {
            total += hist[v]
            sum += v.toDouble() * hist[v]
        }
        if (total == 0L) return 128
        var sumBackground = 0.0
        var weightBackground = 0L
        var best = 0.0
        var threshold = 128
        for (t in 0 until 256) {
            weightBackground += hist[t]
            if (weightBackground == 0L) continue
            val weightForeground = total - weightBackground
            if (weightForeground == 0L) break
            sumBackground += t.toDouble() * hist[t]
            val meanBackground = sumBackground / weightBackground
            val meanForeground = (sum - sumBackground) / weightForeground
            val diff = meanBackground - meanForeground
            val variance = weightBackground.toDouble() * weightForeground.toDouble() * diff * diff
            if (variance > best) {
                best = variance
                threshold = t
            }
        }
        return threshold
    }

    fun otsuMask(gray: GrayImage): BooleanArray {
        val threshold = otsuThreshold(gray)
        val out = BooleanArray(gray.width * gray.height)
        for (i in out.indices) {
            out[i] = (gray.data[i].toInt() and 0xFF) <= threshold
        }
        return out
    }

    /**
     * Sauvola: t = mean * (1 + k * (std / R - 1)); ink when pixel < t.
     * Background is assumed light, so callers invert light-on-dark pages first.
     */
    fun sauvola(gray: GrayImage, radius: Int = 10, k: Float = 0.2f, r: Float = 128f): BooleanArray {
        val w = gray.width
        val h = gray.height
        val out = BooleanArray(w * h)
        val rad = max(2, radius)
        val columnSum = IntArray(w)
        val columnSquares = LongArray(w)
        val rowWindow = 2 * rad + 1

        for (y in 0 until h) {
            val add = y + rad
            val remove = y - rad - 1
            if (add < h) {
                val base = add * w
                for (x in 0 until w) {
                    val value = gray.data[base + x].toInt() and 0xFF
                    columnSum[x] += value
                    columnSquares[x] += value.toLong() * value
                }
            }
            if (remove >= 0) {
                val base = remove * w
                for (x in 0 until w) {
                    val value = gray.data[base + x].toInt() and 0xFF
                    columnSum[x] -= value
                    columnSquares[x] -= value.toLong() * value
                }
            }

            val rowsInWindow = (min(h - 1, y + rad) - max(0, y - rad) + 1).toLong()

            var sum = 0L
            var squares = 0L
            val initialRight = min(w - 1, rad)
            for (x in 0..initialRight) {
                sum += columnSum[x]
                squares += columnSquares[x]
            }

            val base = y * w
            for (x in 0 until w) {
                if (x > 0) {
                    val leaving = x - rad - 1
                    if (leaving >= 0) {
                        sum -= columnSum[leaving]
                        squares -= columnSquares[leaving]
                    }
                    val entering = x + rad
                    if (entering < w) {
                        sum += columnSum[entering]
                        squares += columnSquares[entering]
                    }
                }
                val columnsInWindow = (min(w - 1, x + rad) - max(0, x - rad) + 1).toLong()
                val count = (rowsInWindow * columnsInWindow).toFloat()
                if (count <= 0f) continue
                val mean = sum.toFloat() / count
                val variance = squares.toFloat() / count - mean * mean
                val std = sqrt(max(0f, variance))
                val threshold = mean * (1f + k * (std / r - 1f))
                out[base + x] = (gray.data[base + x].toInt() and 0xFF) < threshold
            }
        }
        return out
    }

    /** Drops long horizontal rules and vertical rules so they do not merge lines. */
    fun removeRules(mask: BooleanArray, width: Int, height: Int): BooleanArray {
        val out = mask.copyOf()
        val rowLimit = max(8, (width * 0.6f).toInt())
        val columnLimit = max(8, (height * 0.6f).toInt())

        for (y in 0 until height) {
            val base = y * width
            var count = 0
            for (x in 0 until width) if (out[base + x]) count++
            if (count >= rowLimit) {
                for (x in 0 until width) out[base + x] = false
            }
        }
        for (x in 0 until width) {
            var count = 0
            for (y in 0 until height) if (out[y * width + x]) count++
            if (count >= columnLimit) {
                for (y in 0 until height) out[y * width + x] = false
            }
        }
        return out
    }

    /** Removes salt noise: ink pixels with fewer than two ink neighbours. */
    fun despeckle(mask: BooleanArray, width: Int, height: Int): BooleanArray {
        val out = mask.copyOf()
        for (y in 1 until height - 1) {
            val base = y * width
            for (x in 1 until width - 1) {
                if (!mask[base + x]) continue
                var neighbours = 0
                if (mask[base + x - 1]) neighbours++
                if (mask[base + x + 1]) neighbours++
                if (mask[base - width + x]) neighbours++
                if (mask[base + width + x]) neighbours++
                if (neighbours == 0) out[base + x] = false
            }
        }
        return out
    }
}
