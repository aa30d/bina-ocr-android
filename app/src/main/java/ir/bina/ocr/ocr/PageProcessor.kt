package ir.bina.ocr.ocr

import ir.bina.ocr.model.OcrOptions
import kotlinx.coroutines.CancellationException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One page: preprocess, detect lines, crop every line, run the reader and
 * assemble the page text. Paragraph breaks are preserved by looking at the
 * vertical gap between consecutive lines.
 */
class PageProcessor(
    private val options: OcrOptions,
    private val recognizer: BinaRecognizer,
) {

    data class Result(
        val text: String,
        val lineCount: Int,
        val confidence: Float,
        val deskewDegrees: Float,
        val squashedLines: Int,
    )

    fun process(
        source: GrayImage,
        onLine: (done: Int, total: Int) -> Unit = { _, _ -> },
        isActive: () -> Boolean = { true },
    ): Result {
        val prepared = Preprocessor.prepare(source, options)
        val boxes = LineDetector.detect(prepared.mask, prepared.detectWidth, prepared.detectHeight)
        val gray = prepared.gray

        val fullBoxes = boxes.map { box ->
            LineBox(
                x0 = (box.x0 * prepared.scaleX).toInt(),
                y0 = (box.y0 * prepared.scaleY).toInt(),
                x1 = ceil(box.x1 * prepared.scaleX).toInt().coerceAtMost(gray.width),
                y1 = ceil(box.y1 * prepared.scaleY).toInt().coerceAtMost(gray.height),
            )
        }.filter { it.width >= 4 && it.height >= 3 }

        val medianHeightDetect = LineDetector.medianHeight(boxes)
        val paragraphGap = max(6f, medianHeightDetect * prepared.scaleY * 1.25f)

        val text = StringBuilder()
        var confidenceSum = 0.0
        var confidenceCount = 0
        var lineCount = 0
        var squashedLines = 0
        var previousBottom = -1

        fullBoxes.forEachIndexed { index, box ->
            if (!isActive()) throw CancellationException("Cancelled")
            if (previousBottom >= 0) {
                val gap = box.y0 - previousBottom
                if (gap > paragraphGap) text.append('\n')
            }

            val pieces = splitIfNeeded(box, prepared)
            val lineParts = ArrayList<String>(pieces.size)
            for (piece in pieces) {
                val crop = LineCropper.crop(gray, piece) ?: continue
                if (crop.squashed) squashedLines++
                val line = recognizer.recognize(crop.ink, crop.width)
                if (line.text.isNotBlank()) lineParts.add(line.text.trim())
                confidenceSum += line.confidence
                confidenceCount++
            }
            if (lineParts.isNotEmpty()) {
                text.append(lineParts.joinToString(" "))
                text.append('\n')
                lineCount++
            }
            previousBottom = box.y1
            onLine(index + 1, fullBoxes.size)
        }

        val confidence = if (confidenceCount > 0) (confidenceSum / confidenceCount).toFloat() else 0f
        return Result(
            text = text.toString().trimEnd(),
            lineCount = lineCount,
            confidence = confidence,
            deskewDegrees = prepared.deskewDegrees,
            squashedLines = squashedLines,
        )
    }

    /**
     * A line wider than the model's largest signature (8192 px at 64 px high)
     * is cut at the widest whitespace gaps, so no glyph is ever squashed.
     */
    private fun splitIfNeeded(box: LineBox, prepared: Preprocessor.Prepared): List<LineBox> {
        val estimated = LineCropper.estimatedWidth(prepared.gray, box)
        if (estimated <= LineCropper.MAX_WIDTH || box.width < 8) return listOf(box)

        val needed = ceil(estimated.toFloat() / LineCropper.MAX_WIDTH.toFloat()).toInt().coerceAtLeast(2)
        val detectY0 = (box.y0 / prepared.scaleY).toInt().coerceIn(0, prepared.detectHeight - 1)
        val detectY1 = (box.y1 / prepared.scaleY).toInt().coerceIn(detectY0 + 1, prepared.detectHeight)
        val detectX0 = (box.x0 / prepared.scaleX).toInt().coerceIn(0, prepared.detectWidth - 1)
        val detectX1 = (box.x1 / prepared.scaleX).toInt().coerceIn(detectX0 + 1, prepared.detectWidth)

        val inkedColumns = BooleanArray(detectX1 - detectX0)
        for (y in detectY0 until detectY1) {
            val base = y * prepared.detectWidth
            for (x in detectX0 until detectX1) {
                if (prepared.mask[base + x]) inkedColumns[x - detectX0] = true
            }
        }

        val minGap = max(2, prepared.detectWidth / 200)
        val gaps = ArrayList<IntArray>()
        var gapStart = -1
        for (i in 0..inkedColumns.size) {
            val blank = i < inkedColumns.size && !inkedColumns[i]
            if (blank && gapStart < 0) gapStart = i
            if (!blank && gapStart >= 0) {
                if (i - gapStart >= minGap) gaps.add(intArrayOf(gapStart, i))
                gapStart = -1
            }
        }
        if (gaps.isEmpty()) return listOf(box)

        val widest = gaps.sortedByDescending { it[1] - it[0] }.take(needed - 1)
            .map { ((it[0] + it[1]) / 2f * prepared.scaleX).roundToInt() }
            .filter { it > box.x0 + 4 && it < box.x1 - 4 }
            .sorted()
        if (widest.isEmpty()) return listOf(box)

        val pieces = ArrayList<LineBox>(widest.size + 1)
        var start = box.x0
        for (cut in widest) {
            if (cut - start >= 4) pieces.add(LineBox(start, box.y0, cut, box.y1))
            start = cut
        }
        if (box.x1 - start >= 4) pieces.add(LineBox(start, box.y0, box.x1, box.y1))
        return if (pieces.isEmpty()) listOf(box) else pieces
    }
}
