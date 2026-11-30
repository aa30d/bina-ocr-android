package ir.bina.ocr.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineDetectorTest {

    private fun page(width: Int, height: Int, bands: List<IntRange>, xRange: IntRange): BooleanArray {
        val mask = BooleanArray(width * height)
        for (band in bands) {
            for (y in band) {
                for (x in xRange) mask[y * width + x] = true
            }
        }
        return mask
    }

    @Test
    fun twoSeparatedBandsBecomeTwoLines() {
        val width = 200
        val height = 60
        val mask = page(width, height, listOf(10..19, 30..39), 20..179)

        val boxes = LineDetector.detect(mask, width, height)

        assertEquals(2, boxes.size)
        assertTrue(boxes[0].y0 < boxes[1].y0)
        assertEquals(20, boxes[0].x0)
        assertTrue(boxes[0].x1 >= 180)
        assertTrue(boxes[0].height >= 8)
    }

    @Test
    fun emptyPageHasNoLines() {
        val boxes = LineDetector.detect(BooleanArray(100 * 100), 100, 100)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun tinySpecksAreIgnored() {
        val width = 300
        val height = 100
        val mask = BooleanArray(width * height)
        // a 2x2 speck
        mask[10 * width + 10] = true
        mask[10 * width + 11] = true
        mask[11 * width + 10] = true
        mask[11 * width + 11] = true

        val boxes = LineDetector.detect(mask, width, height)
        assertTrue(boxes.isEmpty())
    }
}
