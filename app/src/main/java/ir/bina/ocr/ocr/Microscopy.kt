package ir.bina.ocr.ocr

import android.graphics.Bitmap
import ir.bina.ocr.model.DetectorChoice
import ir.bina.ocr.model.OcrOptions
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Arrays
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bina 0.4 Microscopy on LiteRT.
 *
 * `Reza2kn/Bina-0.4-Microscopy-LiteRT` is the same page OCR as the ONNX release,
 * converted for the LiteRT interpreter: two DB-style line detectors with a
 * dynamic page size (`det_main`, `det_print`) and one CTC line reader
 * (`reader.tflite`) with the static width buckets `w256` … `w4096`.
 *
 * The detector sees an NHWC page `(1, H, W, 3)` in [-1, 1] where both sides are
 * multiples of 32 (long side ≤ 1024) and returns a half-resolution probability
 * map; connected components of that map become line boxes, which are ordered
 * right-to-left and read one by one.
 */
class MicroscopyDetector(
    modelFile: File,
    private val threshold: Float,
    private val heightFactor: Float,
    threads: Int = 2,
) : Closeable {

    private val interpreter: Interpreter
    private var inputWidth = -1
    private var inputHeight = -1
    private var inputBuffer: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var inputFloats = FloatArray(0)

    init {
        require(modelFile.isFile) { "Detector is missing: ${modelFile.name}" }
        val options = Interpreter.Options()
            .setNumThreads(threads.coerceIn(1, 4))
            .setUseXNNPACK(true)
        interpreter = Interpreter(modelFile, options)
    }

    /**
     * @param pixels ARGB pixels of a [width]x[height] page render (both multiples
     *   of 32), as produced by [MicroscopyProcessor.detectorCanvas].
     * @return line boxes in the same coordinate space.
     */
    fun detect(pixels: IntArray, width: Int, height: Int): List<LineBox> {
        if (width < 32 || height < 32) return emptyList()
        val plane = width * height
        if (pixels.size < plane) return emptyList()

        if (width != inputWidth || height != inputHeight) {
            interpreter.resizeInput(0, intArrayOf(1, height, width, 3))
            interpreter.allocateTensors()
            inputWidth = width
            inputHeight = height
            inputBuffer = ByteBuffer.allocateDirect(plane * 3 * 4).order(ByteOrder.nativeOrder())
            inputFloats = FloatArray(plane * 3)
        }

        val floats = inputFloats
        var cursor = 0
        for (i in 0 until plane) {
            val pixel = pixels[i]
            floats[cursor++] = ((pixel shr 16) and 0xFF) / 127.5f - 1f
            floats[cursor++] = ((pixel shr 8) and 0xFF) / 127.5f - 1f
            floats[cursor++] = (pixel and 0xFF) / 127.5f - 1f
        }
        inputBuffer.clear()
        inputBuffer.asFloatBuffer().put(floats)
        inputBuffer.rewind()

        val outputShape = interpreter.getOutputTensor(0).shape()
        val mapHeight = if (outputShape.size >= 3) outputShape[outputShape.size - 3] else height / 2
        val mapWidth = if (outputShape.size >= 2) outputShape[outputShape.size - 2] else width / 2
        if (mapWidth <= 0 || mapHeight <= 0) return emptyList()

        val probability = FloatArray(mapWidth * mapHeight)
        interpreter.run(inputBuffer, probability)

        val mask = BooleanArray(probability.size)
        for (i in probability.indices) {
            if (probability[i] > threshold) mask[i] = true
        }

        val boxes = components(mask, mapWidth, mapHeight)
        if (mapWidth == width && mapHeight == height) return boxes
        // The map is half resolution; report boxes in page pixels.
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
        runCatching { interpreter.close() }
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

/**
 * The Microscopy CTC reader.
 *
 * `reader.tflite` exposes five signatures, `w256` … `w4096`: `args_0` is a
 * float32 ink map `(1, 1, 64, Wb)` zero-padded to the bucket, `args_1` is the
 * int32 true width, and the output is the log-probability map
 * `(1, Wb / 4, 1625)`. The width mask makes the padding inert, so a line reads
 * the same in whichever bucket it lands in.
 */
class MicroscopyReader(
    modelFile: File,
    private val alphabet: List<String>,
    threads: Int = 2,
) : Closeable {

    data class Line(val text: String, val confidence: Float)

    private val interpreter: Interpreter
    private val signatureKeys: Set<String>
    private val floatBuffers = HashMap<Int, ByteBuffer>()
    private val widthBuffers = HashMap<Int, ByteBuffer>()
    private val scratch = HashMap<Int, FloatArray>()
    private val lastWidths = HashMap<Int, Int>()
    private val logits = HashMap<Int, FloatArray>()
    private var outputName: String? = null

    init {
        require(modelFile.isFile) { "Reader is missing: ${modelFile.name}" }
        val options = Interpreter.Options()
            .setNumThreads(threads.coerceIn(1, 4))
            .setUseXNNPACK(true)
        interpreter = Interpreter(modelFile, options)
        signatureKeys = interpreter.signatureKeys.toSet()
        require(signatureKeys.isNotEmpty()) {
            "This .tflite file has no signature defs; a Microscopy reader defines w256..w4096"
        }
    }

    /** Reads every crop; the result list matches [crops] one to one. */
    fun read(crops: List<LineCropper.Crop>): List<Line> = crops.map { crop ->
        runCatching { readOne(crop) }.getOrDefault(Line("", 0f))
    }

    private fun readOne(crop: LineCropper.Crop): Line {
        val width = min(crop.width, MAX_LINE_WIDTH)
        if (width < 2 || crop.ink.size < 64 * crop.width) return Line("", 0f)

        val bucket = bucketFor(width)
        val key = "w$bucket"
        if (key !in signatureKeys) return Line("", 0f)

        val floats = scratch.getOrPut(bucket) { FloatArray(64 * bucket) }
        val previousWidth = lastWidths[bucket] ?: 0
        if (previousWidth > 0 && previousWidth != width) {
            for (row in 0 until 64) {
                val start = row * bucket
                Arrays.fill(floats, start, start + min(previousWidth, bucket), 0f)
            }
        }
        for (row in 0 until 64) {
            System.arraycopy(crop.ink, row * crop.width, floats, row * bucket, width)
        }
        lastWidths[bucket] = width

        val pixelBuffer = floatBuffers.getOrPut(bucket) {
            ByteBuffer.allocateDirect(64 * bucket * 4).order(ByteOrder.nativeOrder())
        }
        pixelBuffer.clear()
        pixelBuffer.asFloatBuffer().put(floats)
        pixelBuffer.rewind()

        val widthBuffer = widthBuffers.getOrPut(bucket) {
            ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        }
        widthBuffer.clear()
        widthBuffer.putInt(width)
        widthBuffer.rewind()

        val inputs = HashMap<String, Any>(2)
        inputs["args_0"] = pixelBuffer
        inputs["args_1"] = widthBuffer
        interpreter.runSignature(inputs, HashMap(), key)

        val name = outputName ?: findOutputName(key)?.also { outputName = it } ?: return Line("", 0f)
        val tensor = interpreter.getOutputTensorFromSignature(name, key)
        val shape = tensor.shape()
        if (shape.size < 3) return Line("", 0f)
        val framesAvailable = min(shape[shape.size - 2], MAX_FRAMES)
        val classes = shape[shape.size - 1]
        if (framesAvailable <= 0 || classes <= 0) return Line("", 0f)

        val needed = framesAvailable * classes
        val scores = logits.getOrPut(needed) { FloatArray(needed) }
        val buffer = tensor.asReadOnlyBuffer().order(ByteOrder.nativeOrder())
        val floatsIn = buffer.asFloatBuffer()
        floatsIn.rewind()
        floatsIn.get(scores, 0, min(needed, floatsIn.remaining()))

        val usable = min((width + 3) / 4, framesAvailable)
        val visual = StringBuilder(usable)
        var previous = -1
        var confidenceSum = 0.0
        var kept = 0
        for (t in 0 until usable) {
            val base = t * classes
            var bestId = 0
            var bestScore = scores[base]
            for (c in 1 until classes) {
                val score = scores[base + c]
                if (score > bestScore) {
                    bestScore = score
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

        val text = Bidi.flip(visual.toString(), baseRtl = true)
        return Line(text = text, confidence = if (kept > 0) (confidenceSum / kept).toFloat() else 0f)
    }

    /** The converter names the signature output `output_0`; accept the usual alternatives. */
    private fun findOutputName(key: String): String? {
        for (name in OUTPUT_CANDIDATES) {
            val shape = runCatching {
                interpreter.getOutputTensorFromSignature(name, key).shape()
            }.getOrNull() ?: continue
            if (shape.size >= 3) return name
        }
        return null
    }

    override fun close() {
        runCatching { interpreter.close() }
        floatBuffers.clear()
        widthBuffers.clear()
        scratch.clear()
        logits.clear()
        lastWidths.clear()
    }

    companion object {
        val BUCKETS = intArrayOf(256, 512, 1024, 2048, 4096)

        /** Lines wider than this at 64 px height are cut, like the reference. */
        const val MAX_LINE_WIDTH = 4096
        private const val MAX_FRAMES = 4096
        private val OUTPUT_CANDIDATES = listOf(
            "output_0",
            "output",
            "log_probs",
            "logprobs",
            "log_probabilities",
            "Identity",
        )

        fun bucketFor(width: Int): Int = BUCKETS.firstOrNull { width <= it } ?: MAX_LINE_WIDTH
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
