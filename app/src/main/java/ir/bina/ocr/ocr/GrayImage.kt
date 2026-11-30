package ir.bina.ocr.ocr

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A plain 8-bit grayscale raster (values 0..255 stored in a [ByteArray]).
 *
 * The OCR pipeline keeps exactly one of these per page at the recognition
 * resolution, which is far cheaper than holding several ARGB bitmaps.
 */
class GrayImage(val width: Int, val height: Int, val data: ByteArray) {

    init {
        require(width > 0 && height > 0) { "Empty raster" }
        require(data.size == width * height) { "Raster size mismatch" }
    }

    fun at(x: Int, y: Int): Int = data[y * width + x].toInt() and 0xFF

    fun copy(): GrayImage = GrayImage(width, height, data.copyOf())

    companion object {

        /** Converts (and, when needed, downscales) a bitmap to grayscale. */
        fun fromBitmap(bitmap: Bitmap, maxSide: Int): GrayImage {
            val longest = max(bitmap.width, bitmap.height)
            var source = bitmap
            var scaled: Bitmap? = null
            if (maxSide > 0 && longest > maxSide) {
                val factor = maxSide.toFloat() / longest.toFloat()
                val w = max(1, (bitmap.width * factor).roundToInt())
                val h = max(1, (bitmap.height * factor).roundToInt())
                val scaledBitmap = Bitmap.createScaledBitmap(bitmap, w, h, true)
                scaled = scaledBitmap
                source = scaledBitmap
            }
            val w = source.width
            val h = source.height
            val out = ByteArray(w * h)
            val row = IntArray(w)
            for (y in 0 until h) {
                source.getPixels(row, 0, w, 0, y, w, 1)
                val base = y * w
                for (x in 0 until w) {
                    val color = row[x]
                    val r = (color shr 16) and 0xFF
                    val g = (color shr 8) and 0xFF
                    val b = color and 0xFF
                    out[base + x] = ((r * 299 + g * 587 + b * 114) / 1000).toByte()
                }
            }
            if (scaled != null && scaled !== bitmap) scaled.recycle()
            return GrayImage(w, h, out)
        }

        fun invert(gray: GrayImage): GrayImage {
            val out = ByteArray(gray.data.size)
            for (i in out.indices) {
                out[i] = (255 - (gray.data[i].toInt() and 0xFF)).toByte()
            }
            return GrayImage(gray.width, gray.height, out)
        }

        /** Area-averaging downscale; returns the input when it already fits. */
        fun scaledDown(gray: GrayImage, maxSide: Int): GrayImage {
            val longest = max(gray.width, gray.height)
            if (maxSide <= 0 || longest <= maxSide) return gray
            val factor = maxSide.toFloat() / longest.toFloat()
            val nw = max(1, (gray.width * factor).roundToInt())
            val nh = max(1, (gray.height * factor).roundToInt())
            if (nw == gray.width && nh == gray.height) return gray
            val out = ByteArray(nw * nh)
            for (y in 0 until nh) {
                val sy0 = y * gray.height / nh
                val sy1 = max(sy0 + 1, (y + 1) * gray.height / nh)
                for (x in 0 until nw) {
                    val sx0 = x * gray.width / nw
                    val sx1 = max(sx0 + 1, (x + 1) * gray.width / nw)
                    var sum = 0
                    var count = 0
                    for (yy in sy0 until sy1) {
                        val base = yy * gray.width
                        for (xx in sx0 until sx1) {
                            sum += gray.data[base + xx].toInt() and 0xFF
                            count++
                        }
                    }
                    out[y * nw + x] = (sum / max(1, count)).toByte()
                }
            }
            return GrayImage(nw, nh, out)
        }

        /** Rotates the raster around its centre; out-of-page pixels become white. */
        fun rotate(gray: GrayImage, degrees: Float): GrayImage {
            if (abs(degrees) < 0.05f) return gray
            val radians = Math.toRadians(degrees.toDouble())
            val cosA = cos(radians).toFloat()
            val sinA = sin(radians).toFloat()
            val cx = (gray.width - 1) * 0.5f
            val cy = (gray.height - 1) * 0.5f
            val out = ByteArray(gray.width * gray.height)
            java.util.Arrays.fill(out, 255.toByte())
            val w = gray.width
            val h = gray.height
            for (y in 0 until h) {
                val dy = y - cy
                val base = y * w
                for (x in 0 until w) {
                    val dx = x - cx
                    val sx = cosA * dx + sinA * dy + cx
                    val sy = -sinA * dx + cosA * dy + cy
                    if (sx < 0f || sy < 0f || sx > w - 1f || sy > h - 1f) continue
                    out[base + x] = bilinear(gray, sx, sy)
                }
            }
            return GrayImage(w, h, out)
        }

        fun bilinear(gray: GrayImage, x: Float, y: Float): Byte {
            val x0 = floor(x).toInt()
            val y0 = floor(y).toInt()
            val x1 = min(x0 + 1, gray.width - 1)
            val y1 = min(y0 + 1, gray.height - 1)
            val fx = x - x0
            val fy = y - y0
            val p00 = gray.at(x0, y0).toFloat()
            val p10 = gray.at(x1, y0).toFloat()
            val p01 = gray.at(x0, y1).toFloat()
            val p11 = gray.at(x1, y1).toFloat()
            val top = p00 + (p10 - p00) * fx
            val bottom = p01 + (p11 - p01) * fx
            return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255).toByte()
        }

        fun histogram(gray: GrayImage, x0: Int, y0: Int, x1: Int, y1: Int): IntArray {
            val hist = IntArray(256)
            val left = max(0, min(x0, gray.width - 1))
            val right = max(left, min(x1, gray.width - 1))
            val top = max(0, min(y0, gray.height - 1))
            val bottom = max(top, min(y1, gray.height - 1))
            for (y in top..bottom) {
                val base = y * gray.width
                for (x in left..right) {
                    hist[gray.data[base + x].toInt() and 0xFF]++
                }
            }
            return hist
        }

        /** Linear-interpolated percentile of a 256 bin histogram (numpy semantics). */
        fun percentile(hist: IntArray, q: Float): Float {
            var total = 0
            for (count in hist) total += count
            if (total <= 0) return 0f
            val cumulative = IntArray(256)
            var running = 0
            for (v in 0 until 256) {
                running += hist[v]
                cumulative[v] = running
            }
            fun valueAtRank(rank: Int): Float {
                var v = 0
                while (v < 255 && cumulative[v] <= rank) v++
                return v.toFloat()
            }
            val target = q.coerceIn(0f, 1f) * (total - 1)
            val index = floor(target).toInt()
            val fraction = target - index
            val low = valueAtRank(index)
            val high = valueAtRank(min(index + 1, total - 1))
            val delta = high - low
            return if (fraction >= 0.5f) high - delta * (1f - fraction) else low + delta * fraction
        }
    }
}
