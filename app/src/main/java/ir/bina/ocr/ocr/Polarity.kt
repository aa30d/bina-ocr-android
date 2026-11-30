package ir.bina.ocr.ocr

/**
 * Port of the model repository's `polarity.py`: a page whose ground is darker
 * than its text (a dark banner, a slide, a table header) is read inverted.
 */
object Polarity {

    fun darkBackground(gray: GrayImage): Boolean {
        val hist = GrayImage.histogram(gray, 0, 0, gray.width - 1, gray.height - 1)
        val low = GrayImage.percentile(hist, 0.02f)
        val median = GrayImage.percentile(hist, 0.5f)
        val high = GrayImage.percentile(hist, 0.98f)
        return high - median > 2f * (median - low) + 8f
    }

    fun darkLine(gray: GrayImage, x0: Int, y0: Int, x1: Int, y1: Int): Boolean {
        val left = x0.coerceIn(0, gray.width - 1)
        val top = y0.coerceIn(0, gray.height - 1)
        val right = x1.coerceIn(left, gray.width - 1)
        val bottom = y1.coerceIn(top, gray.height - 1)
        if (right <= left || bottom <= top) return false
        val hist = GrayImage.histogram(gray, left, top, right, bottom)
        val low = GrayImage.percentile(hist, 0.02f)
        val median = GrayImage.percentile(hist, 0.5f)
        val high = GrayImage.percentile(hist, 0.98f)
        return high - median > 2f * (median - low) + 8f
    }
}
