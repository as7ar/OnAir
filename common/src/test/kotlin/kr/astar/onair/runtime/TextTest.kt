package kr.astar.onair.runtime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TextTest {
    @Test
    fun formatsAmounts() {
        assertEquals("1000", formatAmount(1000.0))
        assertEquals("10000000", formatAmount(10_000_000.0))
        assertEquals("4.99", formatAmount(4.99))
        assertEquals("0", formatAmount(0.0))
    }

    @Test
    fun splitsOnlyEmotes() {
        assertEquals(listOf("안녕 ", " 반가워"), splitEmotes(StreamingPlatform.CHZZK, "안녕 {:d_1:} 반가워"))
        assertEquals(listOf("hi ", ""), splitEmotes(StreamingPlatform.YOUTUBE, "hi :face-blue_smiling:"))
        assertEquals(listOf("12:30:45"), splitEmotes(StreamingPlatform.YOUTUBE, "12:30:45"))
        assertEquals(listOf("a :b: c"), splitEmotes(StreamingPlatform.CHZZK, "a :b: c"))
    }

    @Test
    fun replacesPlaceholdersOnce() {
        val values = mapOf("{user}" to "{msg}", "{msg}" to "secret", "{paid}" to "1000")
        assertEquals(true to "say {msg} 1000 {other}", renderCommand("console: say {user} {paid} {other}", values))
        assertEquals(false to "say secret", renderCommand("say {msg}", values))
    }
}
