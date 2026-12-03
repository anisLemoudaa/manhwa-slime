package eu.kanade.tachiyomi.mslime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CbzNamesTest {
    @Test
    fun pagesAreOrderedNaturallyAndCaseInsensitively() {
        val (pages, problem) = CbzNames.validate(listOf("10.jpg", "2.JPG", "1.png", "Page_03.webp"))
        assertNull(problem)
        assertEquals(listOf("1.png", "2.JPG", "Page_03.webp", "10.jpg"), pages)
    }

    @Test
    fun systemJunkAndDirectoriesAreIgnored() {
        val (pages, problem) = CbzNames.validate(
            listOf("ch1/", "ch1/001.jpg", "ch1/002.jpg", "__MACOSX/ch1/._001.jpg", "ComicInfo.xml", "Thumbs.db", ".DS_Store"),
        )
        assertNull(problem)
        assertEquals(listOf("ch1/001.jpg", "ch1/002.jpg"), pages)
    }

    @Test
    fun archivesWithNonImageFilesAreRejected() {
        val (pages, problem) = CbzNames.validate(listOf("001.jpg", "readme.txt", "run.exe"))
        assertTrue(pages.isEmpty())
        assertNotNull(problem)
    }

    @Test
    fun emptyArchivesAndOversizedPageCountsAreRejected() {
        assertNotNull(CbzNames.validate(listOf("notes.txt")).second)
        assertNotNull(CbzNames.validate(emptyList()).second)
        val tooMany = List(CbzNames.MAX_PAGES + 1) { "$it.jpg" }
        assertNotNull(CbzNames.validate(tooMany).second)
    }

    @Test
    fun numbersWithLeadingZerosCompareByValue() {
        val ordered = listOf("a010.jpg", "a9.jpg", "a009.jpg").sortedWith(CbzNames.naturalOrder)
        assertEquals(listOf("a9.jpg", "a009.jpg", "a010.jpg"), ordered)
    }

    @Test
    fun chapterNumberIsGuessedFromFileNames() {
        assertEquals(12.0, CommunityManhwaApi.guessChapterNumber("Chapter 12.cbz"))
        assertEquals(3.5, CommunityManhwaApi.guessChapterNumber("ch_3.5.cbz"))
        assertNull(CommunityManhwaApi.guessChapterNumber("prologue.cbz"))
    }
}
