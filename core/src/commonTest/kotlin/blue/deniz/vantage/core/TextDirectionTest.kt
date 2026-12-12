package blue.deniz.vantage.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextDirectionTest {
    @Test
    fun arabicAndHebrewStartRightToLeft() {
        assertTrue("مهرجان الميناء".startsRightToLeft())
        assertTrue("מוזיאון תל אביב".startsRightToLeft())
    }

    @Test
    fun latinStartsLeftToRight() {
        assertFalse("Harbour festival".startsRightToLeft())
        assertFalse("Šventė".startsRightToLeft())
    }

    @Test
    fun theFirstLetterDecidesNotTheMajority() {
        assertTrue("مهرجان English words here".startsRightToLeft())
        assertFalse("English مهرجان كبير جدا".startsRightToLeft())
    }

    @Test
    fun digitsPunctuationAndEmojiBeforeTheFirstLetterAreSkipped() {
        assertTrue("🎉 27, مهرجان".startsRightToLeft())
        assertFalse("🎉 27, Festival".startsRightToLeft())
    }

    @Test
    fun noLetterIsLeftToRight() {
        assertFalse("".startsRightToLeft())
        assertFalse("123 – 456".startsRightToLeft())
    }

    @Test
    fun aBlockTakesItsDirectionFromItsFirstText() {
        val quote = Markdown.parse("> اقتباس")
        assertEquals(listOf(true), quote.map { it.startsRightToLeft() })
        val list = Markdown.parse("- שלום\n- hello")
        assertEquals(listOf(true), list.map { it.startsRightToLeft() })
        assertEquals(listOf(false), Markdown.parse("- hello\n- שלום").map { it.startsRightToLeft() })
    }
}
