package ir.bina.ocr.ocr

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Half-open rectangle in source-pixel coordinates. */
data class LineBox(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    val width: Int get() = x1 - x0
    val height: Int get() = y1 - y0
}

/**
 * Horizontal-projection line segmentation.
 *
 * Runs on the detection-resolution ink mask: rows with enough ink form a text
 * band, bands that are only separated by a thin gap (ascenders, descenders,
 * diacritics) are merged, and unusually tall bands (merged paragraphs, table
 * cells) are cut at the emptiest row between them.
 */
object LineDetector {

    fun detect(mask: BooleanArray, width: Int, height: Int): List<LineBox> {
        if (width < 8 || height < 8) return emptyList()

        val profile = IntArray(height)
        for (y in 0 until height) {
            val base = y * width
            var count = 0
            for (x in 0 until width) if (mask[base + x]) count++
            profile[y] = count
        }
        val smoothed = IntArray(height)
        for (y in 0 until height) {
            var sum = profile[y]
            var samples = 1
            if (y > 0) { sum += profile[y - 1]; samples++ }
            if (y < height - 1) { sum += profile[y + 1]; samples++ }
            smoothed[y] = sum / samples
        }

        val rowThreshold = max(2, (width * 0.0015f).toInt())
        val rawBands = ArrayList<IntArray>()
        var start = -1
        for (y in 0..height) {
            val inked = y < height && smoothed[y] >= rowThreshold
            if (inked && start < 0) start = y
            if (!inked && start >= 0) {
                rawBands.add(intArrayOf(start, y))
                start = -1
            }
        }
        if (rawBands.isEmpty()) return emptyList()

        val median = medianOf(rawBands.map { it[1] - it[0] })
        val mergeGap = max(2, (median * 0.35f).roundToInt())
        val merged = ArrayList<IntArray>()
        for (band in rawBands) {
            val last = merged.lastOrNull()
            if (last != null && band[0] - last[1] <= mergeGap) {
                last[1] = band[1]
            } else {
                merged.add(band.copyOf())
            }
        }

        val splitLimit = max(8, (median * 2.2f).roundToInt())
        val bands = ArrayList<IntArray>()
        for (band in merged) {
            val bandHeight = band[1] - band[0]
            val wanted = (bandHeight.toFloat() / max(1f, median.toFloat())).roundToInt()
            if (bandHeight <= splitLimit || wanted <= 1) {
                bands.add(band)
                continue
            }
            val parts = min(8, wanted)
            val cuts = ArrayList<Int>(parts - 1)
            for (part in 1 until parts) {
                val target = band[0] + bandHeight * part / parts
                val spread = max(2, (median * 0.6f).roundToInt())
                val low = max(band[0] + 1, target - spread)
                val high = min(band[1] - 1, target + spread)
                var cut = target
                var bestValue = Int.MAX_VALUE
                for (y in low..high) {
                    if (smoothed[y] < bestValue) {
                        bestValue = smoothed[y]
                        cut = y
                    }
                }
                cuts.add(cut.coerceIn(band[0] + 1, band[1] - 1))
            }
            cuts.sort()
            var previous = band[0]
            for (cut in cuts) {
                if (cut > previous) {
                    bands.add(intArrayOf(previous, cut))
                    previous = cut
                }
            }
            if (previous < band[1]) bands.add(intArrayOf(previous, band[1]))
        }

        val minHeight = 3
        val minWidth = max(8, (width * 0.02f).roundToInt())
        val boxes = ArrayList<LineBox>(bands.size)
        for (band in bands) {
            val top = band[0]
            val bottom = band[1]
            if (bottom - top < minHeight) continue
            var left = Int.MAX_VALUE
            var right = -1
            var inkCount = 0
            for (y in top until bottom) {
                val base = y * width
                for (x in 0 until width) {
                    if (!mask[base + x]) continue
                    if (x < left) left = x
                    if (x > right) right = x
                    inkCount++
                }
            }
            if (right < 0) continue
            if (right + 1 - left < minWidth) continue
            if (inkCount < max(6, (bottom - top))) continue
            boxes.add(LineBox(left, top, right + 1, bottom))
        }
        return boxes
    }

    fun medianHeight(boxes: List<LineBox>): Float {
        if (boxes.isEmpty()) return 0f
        return medianOf(boxes.map { it.height })
    }

    private fun medianOf(values: List<Int>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2f
        } else {
            sorted[middle].toFloat()
        }
    }
}
