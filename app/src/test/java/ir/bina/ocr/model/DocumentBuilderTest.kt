package ir.bina.ocr.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentBuilderTest {

    private fun page(label: String, text: String) = PageResult(
        label = label,
        text = text,
        lineCount = 1,
        confidence = 1f,
        millis = 0L,
    )

    @Test
    fun defaultSeparatorPutsTheFollowingPageNumberBeforeTheRule() {
        val text = DocumentBuilder.build(
            results = listOf(page("one", "First page"), page("two", "Second page")),
            options = OcrOptions(),
        )
        assertEquals("First page\n2\n\n---\n\nSecond page\n", text)
    }

    @Test
    fun tokensAndEscapesAreExpanded() {
        val rendered = DocumentBuilder.render(
            template = "\\t\$FILE takes \$PAGE of \$TOTAL\\n",
            pageNumber = 3,
            total = 7,
            label = "scan.jpg",
        )
        assertEquals("\tscan.jpg takes 3 of 7\n", rendered)
    }

    @Test
    fun disabledSeparatorJoinsPagesWithOneBlankLine() {
        val text = DocumentBuilder.build(
            results = listOf(page("one", "First"), page("two", "Second")),
            options = OcrOptions(separatorEnabled = false),
        )
        assertEquals("First\n\nSecond\n", text)
    }

    @Test
    fun emptyPagesAreSkippedButKeepTheirNumber() {
        val text = DocumentBuilder.build(
            results = listOf(page("one", "First"), page("blank", "   "), page("three", "Third")),
            options = OcrOptions(),
        )
        assertEquals("First\n3\n\n---\n\nThird\n", text)
    }
}
