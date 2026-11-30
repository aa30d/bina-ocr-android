package ir.bina.ocr.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reader emits visual order, `Bidi.flip` converts it to logical order the
 * same way the reference `rtl.py` does.
 */
class BidiTest {

    @Test
    fun latinLinesAreUntouched() {
        assertEquals("hello world", Bidi.flip("hello world", baseRtl = true))
    }

    @Test
    fun persianReversesIntoVisualOrder() {
        assertEquals("مالس", Bidi.flip("سلام", baseRtl = true))
        assertEquals("سلام", Bidi.flip("مالس", baseRtl = true))
    }

    @Test
    fun latinRunStaysReadableInsideRtlLine() {
        assertEquals("مالس abc", Bidi.flip("abc سلام", baseRtl = true))
    }

    @Test
    fun rtlRunReversesInsideLtrLine() {
        assertEquals("hello مالس world", Bidi.flip("hello سلام world", baseRtl = false))
    }

    @Test
    fun bracketsStayBalancedThroughTheFlip() {
        // The reader emits glyph order; a logical "(سلام)" reaches us as "(مالس)"
        // once the mirrored glyphs are taken into account.
        assertEquals("(مالس)", Bidi.flip("(سلام)", baseRtl = true))
        assertEquals("(سلام)", Bidi.flip("(مالس)", baseRtl = true))
    }

    @Test
    fun rtlBaseIsDecidedByTheMajorityScript() {
        assertTrue(Bidi.rtlBase("سلام دنیا"))
        assertFalse(Bidi.rtlBase("hello سلام world"))
    }

    @Test
    fun flippingTwiceRestoresRtlLines() {
        val samples = listOf("سلام دنیا", "abc سلام", "«کتاب»", "شماره ۱۲۳")
        samples.forEach { sample ->
            assertEquals(sample, Bidi.flip(Bidi.flip(sample, baseRtl = true), baseRtl = true))
        }
    }

    @Test
    fun normalizationDropsTatweelAndResolvesPresentationForms() {
        assertFalse(Bidi.normalize("سـلام").contains('\u0640'))
        assertEquals("لا", Bidi.normalize("\uFEFB"))
    }
}
