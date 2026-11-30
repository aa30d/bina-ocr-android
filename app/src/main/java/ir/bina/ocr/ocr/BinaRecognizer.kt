package ir.bina.ocr.ocr

import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Arrays

/**
 * One Bina 0.4 Rizeh LiteRT-INT4 CTC reader.
 *
 * Model interface (from the model card, `inference.py` and the recipe):
 * - five batch-one signatures `width512`, `width1024`, `width2048`, `width4096`,
 *   `width8192`
 * - inputs `args_0` float32 `[1, 1, 64, width]` ink map and `args_1` int32 `[1]`
 *   true width (padding beyond the true width must stay zero)
 * - outputs `output_0` tokens, `output_1` frame confidence, `output_2` lengths
 * - CTC blank is 0, non-blank ids index `vocab.json` from 1
 *
 * Ink maps are 64 px high float32, black = 1, paper = 0; widths are never
 * truncated. Repeated ids collapse exactly like the reference decoder, then the
 * visual string is converted to logical order with [Bidi.flip].
 */
class BinaRecognizer(
    modelFile: File,
    private val alphabet: List<String>,
    threads: Int = 2,
) : Closeable {

    data class Line(val text: String, val visualText: String, val confidence: Float)

    private val interpreter: Interpreter
    private val signatureKeys: Set<String>
    private val scratch = HashMap<Int, FloatArray>()
    private val buffers = HashMap<Int, ByteBuffer>()
    private val lastWidths = HashMap<Int, Int>()
    private val widthBuffer: ByteBuffer = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())

    init {
        require(modelFile.isFile) { "Reader file is missing: ${modelFile.absolutePath}" }
        val options = Interpreter.Options()
            .setNumThreads(threads.coerceIn(1, 4))
            .setUseXNNPACK(true)
        interpreter = Interpreter(modelFile, options)
        signatureKeys = interpreter.signatureKeys.toSet()
        require(signatureKeys.isNotEmpty()) {
            "This .tflite file has no signature defs; a Bina reader defines width512..width8192"
        }
    }

    fun recognize(ink: FloatArray, width: Int): Line {
        require(width in 1..LineCropper.MAX_WIDTH) { "Line width $width is out of range" }
        require(ink.size == 64 * width) { "Expected a 64x$width ink map, got ${ink.size}" }

        val bucket = bucketFor(width)
        val key = "width$bucket"
        require(key in signatureKeys) {
            "Reader has no $key signature (available: ${signatureKeys.joinToString()})"
        }

        val floats = scratch.getOrPut(bucket) { FloatArray(64 * bucket) }
        val previousWidth = lastWidths[bucket] ?: 0
        if (previousWidth > 0 && previousWidth != width) {
            for (row in 0 until 64) {
                val start = row * bucket
                Arrays.fill(floats, start, start + previousWidth, 0f)
            }
        }
        for (row in 0 until 64) {
            System.arraycopy(ink, row * width, floats, row * bucket, width)
        }
        lastWidths[bucket] = width

        val pixelBuffer = buffers.getOrPut(bucket) {
            ByteBuffer.allocateDirect(64 * bucket * 4).order(ByteOrder.nativeOrder())
        }
        pixelBuffer.clear()
        pixelBuffer.asFloatBuffer().put(floats)
        pixelBuffer.rewind()

        widthBuffer.clear()
        widthBuffer.putInt(width)
        widthBuffer.rewind()

        val inputs = HashMap<String, Any>(2)
        inputs["args_0"] = pixelBuffer
        inputs["args_1"] = widthBuffer
        interpreter.runSignature(inputs, HashMap(), key)

        val lengthsTensor = interpreter.getOutputTensorFromSignature("output_2", key)
        val lengthBuffer = lengthsTensor.asReadOnlyBuffer().order(ByteOrder.nativeOrder())
        if (lengthBuffer.capacity() < 4) return Line("", "", 0f)
        val length = when (lengthsTensor.dataType()) {
            DataType.INT32 -> lengthBuffer.getInt()
            DataType.INT64 -> lengthBuffer.getLong().toInt()
            DataType.FLOAT32 -> lengthBuffer.getFloat().toInt()
            else -> 0
        }

        val tokensTensor = interpreter.getOutputTensorFromSignature("output_0", key)
        val tokenBuffer = tokensTensor.asReadOnlyBuffer().order(ByteOrder.nativeOrder())
        val confidenceTensor = interpreter.getOutputTensorFromSignature("output_1", key)
        val confidenceBuffer = confidenceTensor.asReadOnlyBuffer().order(ByteOrder.nativeOrder())

        val tokenSlots = tokenBuffer.capacity() / 4
        val confidenceSlots = confidenceBuffer.capacity() / 4
        val count = minOf(length, tokenSlots, 32768).coerceAtLeast(0)

        val visual = StringBuilder(count)
        var previousId = -1
        var confidenceSum = 0.0
        var kept = 0
        for (index in 0 until count) {
            val id = tokenBuffer.getInt()
            val confidence = if (index < confidenceSlots) confidenceBuffer.getFloat() else 0f
            if (id == 0 || id == previousId) {
                previousId = id
                continue
            }
            previousId = id
            val character = alphabet.getOrNull(id - 1) ?: continue
            visual.append(character)
            confidenceSum += confidence
            kept++
        }

        val visualText = visual.toString()
        val logical = Bidi.flip(visualText, mirror = true, baseRtl = true)
        val confidence = if (kept > 0) (confidenceSum / kept).toFloat() else 0f
        return Line(text = logical, visualText = visualText, confidence = confidence)
    }

    override fun close() {
        interpreter.close()
        scratch.clear()
        buffers.clear()
    }

    private fun bucketFor(width: Int): Int {
        var bucket = 512
        while (bucket < width) bucket = bucket shl 1
        require(bucket <= LineCropper.MAX_WIDTH) {
            "Line is $width px wide but the largest signature is ${LineCropper.MAX_WIDTH}"
        }
        return bucket
    }
}
