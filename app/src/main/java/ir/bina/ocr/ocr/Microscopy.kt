package ir.bina.ocr.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import ir.bina.ocr.model.DetectorChoice
import ir.bina.ocr.model.OcrOptions
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bina 0.4 Microscopy on ONNX Runtime.
 *
 * The release is a 9.56M parameter page OCR: two 0.71M DB-style line detectors
 * (`det_main`, `det_print`) and one 8.14M CTC line reader. The detectors see a
 * 3-channel page resized to a multiple of 32 px (long side ≤ 1024) normalised to
 * [-1, 1] and return a probability map; connected components of that map become
 * line boxes, which are ordered right-to-left and read in width-sorted batches.
 */
class MicroscopyDetector(
    modelFile: File,
    private val threshold: Float,
    private val heightFactor: Float,
    threads: Int = 2,
) : Closeable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        require(modelFile.isFile) { "Detector is missing: ${modelFile.name}" }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads.coerceIn(1, 4))
            setInterOpNumThreads(1)
        }
        session = env.createSession(modelFile.absolutePath, options)
    }

    /**
     * @param pixels ARGB pixels of a [width]x[height] page render (both multiples
     *   of 32), as produced by [MicroscopyProcessor.detectorCanvas].
     * @return line boxes in the same coordinate space.
     */
    fun detect(pixels: IntArray, width: Int, height: Int): List<LineBox> {
        if (width < 32 || height < 32) return emptyList()
        val plane = width * height
        val input = FloatBuffer.allocate(plane * 3)
        for (i in 0 until plane) {
            val pixel = pixels[i]
            input.put(i, ((pixel shr 16) and 0xFF) / 127.5f - 1f)
            input.put(plane + i, ((pixel shr 8) and 0xFF) / 127.5f - 1f)
            input.put(plane * 2 + i, (pixel and 0xFF) / 127.5f - 1f)
        }
        input.rewind()

        val shape = longArrayOf(1L, 3L, height.toLong(), width.toLong())
        val tensor = OnnxTensor.createTensor(env, input, shape)
        val result = try {
            session.run(mapOf("x" to tensor))
        } finally {
            tensor.close()
        }
        val probability = try {
            result.map { it.value }.firstOrNull()
        } finally {
            result.close()
        }

        val batch = probability as? Array<*> ?: return emptyList()
        val first = batch.getOrNull(0) as? Array<*> ?: return emptyList()
        // [1, 1, H, W] gives one map; [1, H, W] gives the rows directly.
        val rows: Array<*> = when (val second = first.getOrNull(0)) {
            is Array<*> -> second
            is FloatArray -> first
            else -> return emptyList()
        }
        val mapWidth = (rows.getOrNull(0) as? FloatArray)?.size ?: 0
        val mapHeight = rows.size
        if (mapWidth <= 0 || mapHeight <= 0) return emptyList()

        val mask = BooleanArray(mapWidth * mapHeight)
        for (y in 0 until mapHeight) {
            val row = rows[y] as? FloatArray ?: continue
            val base = y * mapWidth
            for (x in 0 until min(mapWidth, row.size)) {
                if (row[x] > threshold) mask[base + x] = true
            }
        }

        val boxes = components(mask, mapWidth, mapHeight)
        if (mapWidth == width && mapHeight == height) return boxes
        // DB heads often emit half-resolution maps; report boxes in page pixels.
        val scaleX = width.toFloat() / mapWidth.toFloat()
        val scaleY = height.toFloat() / mapHeight.toFloat()
        return boxes.map { box ->
            LineBox(
                x0 = floor(box.x0 * scaleX).toInt().coerceIn(0, width - 1),
                y0 = floor(box.y0 * scaleY).toInt().coerceIn(0, height - 1),
                x1 = ceil(box.x1 * scaleX).toInt().coerceIn(1, width),
                y1 = ceil(box.y1 * scaleY).toInt().coerceIn(1, height),
            )
        }.filter { it.width >= 2 && it.height >= 2 }
    }

    /** 8-connected components → padded line boxes, mirroring the reference geometry. */
    private fun components(mask: BooleanArray, width: Int, height: Int): List<LineBox> {
        val visited = BooleanArray(mask.size)
        val stack = IntArray(mask.size)
        val boxes = ArrayList<LineBox>()
        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var top = 0
            stack[top++] = start
            visited[start] = true
            var minX = width
            var maxX = -1
            var minY = height
            var maxY = -1
            var area = 0
            while (top > 0) {
                val index = stack[--top]
                val x = index % width
                val y = index / width
                area++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= height) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx < 0 || nx >= width) continue
                        val neighbour = ny * width + nx
                        if (mask[neighbour] && !visited[neighbour]) {
                            visited[neighbour] = true
                            if (top < stack.size) stack[top++] = neighbour
                        }
                    }
                }
            }
            if (area < 4) continue
            val centreX = (minX + maxX + 1) / 2f
            val centreY = (minY + maxY + 1) / 2f
            val lineHeight = (maxY - minY + 1).toFloat() * heightFactor
            val lineWidth = (maxX - minX + 1).toFloat() + 0.6f * lineHeight
            val x0 = floor(centreX - lineWidth / 2f).toInt().coerceIn(0, width - 1)
            val x1 = ceil(centreX + lineWidth / 2f).toInt().coerceIn(x0 + 1, width)
            val y0 = floor(centreY - lineHeight / 2f).toInt().coerceIn(0, height - 1)
            val y1 = ceil(centreY + lineHeight / 2f).toInt().coerceIn(y0 + 1, height)
            if (x1 - x0 >= 2 && y1 - y0 >= 2) boxes.add(LineBox(x0, y0, x1, y1))
        }
        return boxes
    }

    override fun close() {
        runCatching { session.close() }
    }

    companion object {
        fun create(choice: DetectorChoice, main: File, printed: File, threads: Int): List<MicroscopyDetector> =
            when (choice) {
                DetectorChoice.AUTO -> listOf(
                    MicroscopyDetector(main, threshold = 0.3f, heightFactor = 1.6f, threads = threads),
                    MicroscopyDetector(printed, threshold = 0.2f, heightFactor = 1.9f, threads = threads),
                )
                DetectorChoice.MAIN -> listOf(
                    MicroscopyDetector(main, threshold = 0.3f, heightFactor = 1.6f, threads = threads),
                )
                DetectorChoice.PRINT -> listOf(
                    MicroscopyDetector(printed, threshold = 0.2f, heightFactor = 1.9f, threads = threads),
                )
            }
    }
}

/** The Microscopy CTC reader: 64 px line crops in, logical-order text out. */
class MicroscopyReader(
    modelFile: File,
    private val alphabet: List<String>,
    threads: Int = 2,
) : Closeable {

    data class Line(val text: String, val confidence: Float)

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        require(modelFile.isFile) { "Reader is missing: ${modelFile.name}" }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads.coerceIn(1, 4))
            setInterOpNumThreads(1)
        }
        session = env.createSession(modelFile.absolutePath, options)
    }

    /** Reads a batch of crops. Crops are sorted by width internally, like the reference. */
    fun read(crops: List<LineCropper.Crop>): List<Line> {
        if (crops.isEmpty()) return emptyList()
        val output = arrayOfNulls<Line>(crops.size)
        val order = crops.indices.sortedBy { crops[it].width }
        var cursor = 0
        while (cursor < order.size) {
            val first = crops[order[cursor]].width
            val batchLimit = when {
                first <= 1024 -> 4
                first <= 4096 -> 2
                else -> 1
            }
            val size = min(batchLimit, order.size - cursor)
            val indices = order.subList(cursor, cursor + size)
            readBatch(crops, indices, output)
            cursor += size
        }
        return output.map { it ?: Line("", 0f) }
    }

    private fun readBatch(
        crops: List<LineCropper.Crop>,
        indices: List<Int>,
        output: Array<Line?>,
    ) {
        val batch = indices.size
        val maxWidth = indices.maxOf { crops[it].width }
        val padded = ceil(maxWidth / 8f).toInt() * 8
        val pixels = FloatArray(batch * 64 * padded)
        val widths = LongArray(batch)
        for ((slot, index) in indices.withIndex()) {
            val crop = crops[index]
            widths[slot] = crop.width.toLong()
            val base = slot * 64 * padded
            for (row in 0 until 64) {
                System.arraycopy(crop.ink, row * crop.width, pixels, base + row * padded, crop.width)
            }
        }

        val xTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(pixels),
            longArrayOf(batch.toLong(), 1L, 64L, padded.toLong()),
        )
        val wTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(widths),
            longArrayOf(batch.toLong()),
        )
        val result = try {
            session.run(mapOf("x" to xTensor, "widths" to wTensor))
        } finally {
            xTensor.close()
            wTensor.close()
        }
        try {
            val outputs = result.map { it.value }
            val logits = outputs.getOrNull(0) as? Array<*> ?: return
            val lengths = if (outputs.size > 1) readLengths(outputs[1], batch) else LongArray(batch) { -1L }
            for (slot in 0 until batch) {
                val frames = logits.getOrNull(slot) as? Array<*> ?: continue
                output[indices[slot]] = decode(
                    frames = frames,
                    length = lengths[slot].toInt(),
                    maxWidth = crops[indices[slot]].width,
                )
            }
        } finally {
            result.close()
        }
    }

    private fun readLengths(value: Any?, batch: Int): LongArray {
        val direct = value as? LongArray
        if (direct != null) return direct
        val nested = value as? Array<*>
        if (nested != null) {
            val lengths = LongArray(batch)
            for (i in 0 until min(batch, nested.size)) {
                val row = nested[i]
                lengths[i] = when (row) {
                    is LongArray -> row.firstOrNull() ?: 0L
                    is IntArray -> (row.firstOrNull() ?: 0).toLong()
                    is Long -> row
                    is Int -> row.toLong()
                    else -> 0L
                }
            }
            return lengths
        }
        return LongArray(batch) { -1L }
    }

    private fun decode(frames: Array<*>, length: Int, maxWidth: Int): Line {
        val available = frames.size
        val usable = when {
            length < 0 -> available
            else -> min(length, available)
        }
        val visual = StringBuilder(usable)
        var previous = -1
        var confidenceSum = 0.0
        var kept = 0
        for (t in 0 until usable) {
            val scores = frames[t] as? FloatArray ?: continue
            if (scores.isEmpty()) continue
            var bestId = 0
            var bestScore = scores[0]
            for (c in 1 until scores.size) {
                if (scores[c] > bestScore) {
                    bestScore = scores[c]
                    bestId = c
                }
            }
            if (bestId == 0) {
                previous = 0
                continue
            }
            if (bestId == previous) {
                previous = bestId
                continue
            }
            previous = bestId
            val character = alphabet.getOrNull(bestId - 1) ?: continue
            visual.append(character)
            confidenceSum += exp(bestScore.toDouble()).coerceIn(0.0, 1.0)
            kept++
        }
        val visualText = visual.toString()
        val confidence = if (kept > 0) (confidenceSum / kept).toFloat() else 0f
        return Line(text = Bidi.flip(visualText, baseRtl = true), confidence = confidence)
    }

    override fun close() {
        runCatching { session.close() }
    }
}

/** One Microscopy page: detect, order right-to-left, crop, read, assemble. */
class MicroscopyProcessor(
    private val options: OcrOptions,
    private val reader: MicroscopyReader,
    private val detectors: List<MicroscopyDetector>,
) {

    data class PageLine(val box: LineBox, val text: String, val confidence: Float)

    data class Outcome(
        val text: String,
        val lineCount: Int,
        val confidence: Float,
        val detector: Int,
    )

    fun process(
        bitmap: Bitmap,
        gray: GrayImage,
        onLine: (done: Int, total: Int) -> Unit = { _, _ -> },
        isActive: () -> Boolean = { true },
    ): Outcome {
        val canvas = detectorCanvas(bitmap, MAX_DETECTOR_SIDE)
        val outcomes = ArrayList<Outcome>(detectors.size)
        var bestScore = -1.0
        var best: Outcome? = null
        detectors.forEachIndexed { index, detector ->
            if (!isActive()) throw kotlinx.coroutines.CancellationException("Cancelled")
            val boxes = detector.detect(canvas.pixels, canvas.width, canvas.height)
            val ordered = orderInReadingDirection(boxes)
            val scaleX = gray.width.toFloat() / canvas.width.toFloat()
            val scaleY = gray.height.toFloat() / canvas.height.toFloat()
            val mapped = ordered.map { box ->
                LineBox(
                    x0 = (box.x0 * scaleX).toInt().coerceIn(0, gray.width - 1),
                    y0 = (box.y0 * scaleY).toInt().coerceIn(0, gray.height - 1),
                    x1 = ceil(box.x1 * scaleX).toInt().coerceIn(1, gray.width),
                    y1 = ceil(box.y1 * scaleY).toInt().coerceIn(1, gray.height),
                )
            }.filter { it.width >= 3 && it.height >= 3 }

            val crops = ArrayList<LineCropper.Crop>(mapped.size)
            val kept = ArrayList<LineBox>(mapped.size)
            mapped.forEach { box ->
                val crop = LineCropper.crop(gray, box)
                if (crop != null) {
                    crops.add(crop)
                    kept.add(box)
                }
            }
            val lines = reader.read(crops)
            val pageLines = ArrayList<PageLine>(lines.size)
            for (i in lines.indices) {
                val line = lines[i]
                if (line.text.isBlank()) continue
                if (line.confidence < MIN_CONFIDENCE) continue
                pageLines.add(PageLine(kept[i], line.text.trim(), line.confidence))
            }
            onLine(index + 1, detectors.size)

            val text = pageLines.joinToString("\n") { it.text }
            val confidence = if (pageLines.isEmpty()) 0f else pageLines.map { it.confidence }.average().toFloat()
            val score = pageLines.filter { it.confidence >= 0.8f }
                .sumOf { it.text.length.toDouble() * it.confidence }
            val outcome = Outcome(text, pageLines.size, confidence, index)
            outcomes.add(outcome)
            if (score > bestScore) {
                bestScore = score
                best = outcome
            }
        }
        return best ?: Outcome("", 0, 0f, 0)
    }

    private data class Canvas(val pixels: IntArray, val width: Int, val height: Int)

    /**
     * The detector input: long side ≤ [longSide], both sides multiples of 32,
     * drawn by the platform so the resampling matches OpenCV's INTER_AREA closely.
     */
    private fun detectorCanvas(bitmap: Bitmap, longSide: Int): Canvas {
        val longest = max(bitmap.width, bitmap.height)
        val scale = if (longest <= longSide) 1f else longSide.toFloat() / longest.toFloat()
        val width = max(32, (bitmap.width * scale / 32f).roundToInt() * 32)
        val height = max(32, (bitmap.height * scale / 32f).roundToInt() * 32)
        val scaled = if (width == bitmap.width && height == bitmap.height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== bitmap) scaled.recycle()
        return Canvas(pixels, width, height)
    }

    /** Right-to-left reading order: columns at gaps wider than 0.4 line heights, then rows. */
    private fun orderInReadingDirection(boxes: List<LineBox>): List<LineBox> {
        if (boxes.size <= 1) return boxes
        val heights = boxes.map { it.height }.sorted()
        val medianHeight = max(1f, heights[heights.size / 2].toFloat())

        val columns = ArrayList<IntArray>()
        for (box in boxes.sortedBy { it.x0 }) {
            val last = columns.lastOrNull()
            if (last != null && box.x0 <= last[1] + 0.4f * medianHeight) {
                last[1] = max(last[1], box.x1)
            } else {
                columns.add(intArrayOf(box.x0, box.x1))
            }
        }
        if (columns.size > 1) {
            return columns.sortedByDescending { it[0] }.flatMap { column ->
                orderInReadingDirection(
                    boxes.filter { it.x0 >= column[0] - 1 && it.x1 <= column[1] + 1 },
                )
            }
        }

        data class Row(val centre: Float, val boxes: MutableList<LineBox>)
        val rows = ArrayList<Row>()
        for (box in boxes.sortedBy { (it.y0 + it.y1) / 2f }) {
            val centre = (box.y0 + box.y1) / 2f
            val last = rows.lastOrNull()
            if (last != null && centre - last.centre < 0.55f * medianHeight) {
                last.boxes.add(box)
            } else {
                rows.add(Row(centre, mutableListOf(box)))
            }
        }
        return rows.flatMap { row -> row.boxes.sortedByDescending { it.x1 } }
    }

    companion object {
        const val MAX_DETECTOR_SIDE = 1024
        const val MIN_CONFIDENCE = 0.5f
    }
}
