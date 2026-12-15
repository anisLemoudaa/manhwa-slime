package eu.kanade.tachiyomi.mslime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NovelImportTextTest {

    @Test
    fun `arabic headings with digits and ordinals`() {
        assertEquals(12, NovelChapterSplitter.parseHeading("الفصل 12: بداية الرحلة")?.number)
        assertEquals(1, NovelChapterSplitter.parseHeading("الفصل الأول")?.number)
        assertEquals(12, NovelChapterSplitter.parseHeading("الفصل الثاني عشر")?.number)
        assertEquals(7, NovelChapterSplitter.parseHeading("الفصل ٧")?.number)
    }

    @Test
    fun `english headings with digits and roman numerals`() {
        assertEquals(7, NovelChapterSplitter.parseHeading("Chapter 7 - The Gate")?.number)
        assertEquals(4, NovelChapterSplitter.parseHeading("Chapter IV")?.number)
    }

    @Test
    fun `ordinary sentences are not headings`() {
        assertNull(NovelChapterSplitter.parseHeading("فصل الشتاء بدأ"))
        assertNull(NovelChapterSplitter.parseHeading("He said chapter one was boring."))
    }

    @Test
    fun `arabic presentation forms are folded to base letters`() {
        val shaped = "\uFEE3\uFEAE\uFEA4\uFE92\uFE8E"
        assertEquals("\u0645\u0631\u062D\u0628\u0627", NovelTextCleaner.normalize(shaped))
    }

    @Test
    fun `repeated headers and page numbers are removed`() {
        val bodies = listOf(
            "الريح تعصف فوق الجبال العالية في الليل",
            "النهر يجري بين الحقول الخضراء بهدوء",
            "المدينة القديمة تنام تحت ضوء القمر",
            "الفارس يعبر الجسر الحجري عند الفجر",
            "الغيوم تتجمع فوق البحر الواسع",
            "القافلة تصل إلى الواحة بعد رحلة طويلة",
        )
        val pages = bodies.mapIndexed { i, body -> "اسم الرواية\n$body\n${10 + i}" }
        val cleaned = NovelTextCleaner.clean(pages)
        assertFalse(cleaned.contains("اسم الرواية"))
        assertFalse(Regex("(?m)^\\d+$").containsMatchIn(cleaned))
        assertTrue(cleaned.contains(bodies[2]))
    }

    @Test
    fun `wrapped lines are joined into paragraphs`() {
        val a = "هذه جملة طويلة تمتد على عدة اسطر داخل الفقرة الواحدة"
        val b = "وهي تستمر هنا ايضا دون ان تنتهي بعلامة ترقيم هنا"
        val c = "وتنتهي هنا."
        val d = "فقرة جديدة تبدأ هنا بعد سطر فارغ كامل."
        val cleaned = NovelTextCleaner.clean(listOf("$a\n$b\n$c\n\n$d"))
        assertEquals("$a $b $c\n\n$d", cleaned)
    }

    @Test
    fun `chapters are split in order and gaps are reported`() {
        val text = "الفصل 1\n\nنص الفصل الأول.\n\nالفصل 2\n\nنص الفصل الثاني.\n\nالفصل 4\n\nنص الفصل الرابع."
        val raw = NovelChapterSplitter.splitText(text)
        assertEquals(3, raw.size)
        val result = NovelChapterSplitter.number(raw, 1, false)
        assertEquals(listOf(1, 2, 4), result.chapters.map { it.number })
        assertEquals("الفصل 1", result.chapters[0].title)
        assertFalse(result.sequential)
        assertTrue(NovelChapterSplitter.validate(result.chapters).any { it.contains("2") && it.contains("4") })
    }

    @Test
    fun `text without headings is chunked into similar sized chapters`() {
        val paragraph = "ا".repeat(1000)
        val text = (1..40).joinToString("\n\n") { paragraph }
        val raw = NovelChapterSplitter.splitText(text)
        assertEquals(5, raw.size)
        assertTrue(raw.all { it.title.startsWith("الفصل ") })
    }

    @Test
    fun `duplicate heading numbers fall back to sequential numbering`() {
        val text = "الفصل 1\n\nنص أول.\n\nالفصل 2\n\nنص ثان.\n\nالفصل 2\n\nنص ثالث."
        val result = NovelChapterSplitter.number(NovelChapterSplitter.splitText(text), 10, false)
        assertEquals(listOf(10, 11, 12), result.chapters.map { it.number })
        assertTrue(result.sequential)
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test
    fun `oversize chapters are split under the database limit`() {
        val big = (1..200).joinToString("\n\n") { "ب".repeat(8000) }
        val raw = listOf(NovelChapterSplitter.RawChapter(1, "الفصل 1", big))
        val result = NovelChapterSplitter.number(raw, 1, false)
        assertTrue(result.chapters.size > 1)
        assertTrue(result.chapters.all { it.content.length <= NovelImportLimits.MAX_CHAPTER_CHARS })
    }
}
