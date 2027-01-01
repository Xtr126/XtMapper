package xtr.keymapper.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogClipboardTruncationTest {

    @Test
    fun textWithinLimitIsNotTruncated() {
        val input = "line1\nline2\nline3"
        val (result, truncated) = truncateForClipboard(input, maxChars = 100)
        assertEquals(input, result)
        assertFalse(truncated)
    }

    @Test
    fun textAtExactLimitIsNotTruncated() {
        val input = "a".repeat(MAX_CLIPBOARD_LOG_CHARS)
        val (result, truncated) = truncateForClipboard(input)
        assertEquals(MAX_CLIPBOARD_LOG_CHARS, result.length)
        assertFalse(truncated)
    }

    @Test
    fun textExceedingLimitKeepsTrailingCharacters() {
        val input = "OLD_HEADER_" + "x".repeat(50) + "_LATEST_TAIL"
        val (result, truncated) = truncateForClipboard(input, maxChars = 20)
        assertTrue(truncated)
        assertEquals(20, result.length)
        assertTrue(result.endsWith("_LATEST_TAIL"))
    }
}
