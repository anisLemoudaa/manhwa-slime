package eu.kanade.tachiyomi.mslime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MslReadingTasksTest {
    @Test
    fun canonicalChapterKeyIsStableAndDoesNotUseLocalRowIds() {
        val first = MslReadingTasks.canonicalChapterKey(12, "https://source.test/manga/a", "/chapter/34")
        assertNotNull(first)
        assertEquals(first, MslReadingTasks.canonicalChapterKey(12, "https://source.test/manga/a", "/chapter/34"))
        assertNotEquals(first, MslReadingTasks.canonicalChapterKey(12, "https://source.test/manga/a", "/chapter/35"))
        assertNotEquals(first, MslReadingTasks.canonicalChapterKey(13, "https://source.test/manga/a", "/chapter/34"))
        assertNull(MslReadingTasks.canonicalChapterKey(12, "", "/chapter/34"))
    }

    @Test
    fun canonicalChapterKeyNormalizesWhitespaceAndUsesDigestFormat() {
        val normalized = MslReadingTasks.canonicalChapterKey(12, "https://source.test/manga/a", "/chapter/34")
            ?: error("Expected a key for valid URLs")
        val padded = MslReadingTasks.canonicalChapterKey(12, " https://source.test/manga/a ", " /chapter/34 ")
        assertEquals(normalized, padded)
        assertTrue(Regex("^manga:[0-9a-f]{64}$").matches(normalized))
    }

    @Test
    fun blankChapterUrlProducesNoKey() {
        assertNull(MslReadingTasks.canonicalChapterKey(12, "https://source.test/manga/a", "  "))
    }
}
