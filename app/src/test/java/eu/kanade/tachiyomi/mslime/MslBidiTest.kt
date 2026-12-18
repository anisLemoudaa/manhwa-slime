package eu.kanade.tachiyomi.mslime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MslBidiTest {
    @Test
    fun `titles are wrapped in a first-strong isolate`() {
        assertEquals("\u2068Shadow Of The Monarch!\u2069", "Shadow Of The Monarch!".bidiIsolated())
        assertEquals("\u2068الأناله\u2069", "الأناله".bidiIsolated())
    }

    @Test
    fun `empty text is left alone`() {
        assertEquals("", "".bidiIsolated())
    }
}
