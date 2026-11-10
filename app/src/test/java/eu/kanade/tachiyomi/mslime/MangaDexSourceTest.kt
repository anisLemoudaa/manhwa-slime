package eu.kanade.tachiyomi.mslime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MangaDexSourceTest {
    private val source = MangaDexSource()
    private val json = Json

    @Test
    fun parsesMangaUsingEnglishAlternateTitleAndRealCoverRelationship() {
        val manga = source.parseManga(
            json.parseToJsonElement(
                """
                {
                  "id":"32d76d19-8a05-4db0-9fc2-e0b0648fe9d0",
                  "attributes":{
                    "title":{"ko-ro":"Na Honjaman Level-Up"},
                    "altTitles":[{"en":"Solo Leveling"}],
                    "description":{"en":"A hunter story"},
                    "status":"completed"
                  },
                  "relationships":[{"id":"cover-id","type":"cover_art","attributes":{"fileName":"cover.jpg"}}]
                }
                """.trimIndent(),
            ).jsonObject,
        )

        assertEquals("Solo Leveling", manga.title)
        assertEquals("https://uploads.mangadex.org/covers/32d76d19-8a05-4db0-9fc2-e0b0648fe9d0/cover.jpg.256.jpg", manga.thumbnail_url)
        assertEquals("A hunter story", manga.description)
        assertEquals(2, manga.status)
        assertFalse(manga.initialized)
    }

    @Test
    fun parsesChapterNumberLanguageTitleAndPreservesChapterId() {
        val chapter = source.parseChapter(
            json.parseToJsonElement(
                """
                {
                  "id":"3c652754-fbf7-4465-be54-f61e50eadc5a",
                  "attributes":{"chapter":"1.5","volume":"1","title":"First Steps","translatedLanguage":"en","publishAt":"2024-01-02T03:04:05+00:00"}
                }
                """.trimIndent(),
            ).jsonObject,
        )

        assertEquals("/chapter/3c652754-fbf7-4465-be54-f61e50eadc5a", chapter.url)
        assertEquals(1.5f, chapter.chapter_number)
        assertTrue(chapter.name.contains("First Steps"))
        assertTrue(chapter.name.contains("[en]"))
        assertTrue(chapter.date_upload > 0)
    }

    @Test
    fun mapsMangaDexAtHomeFilenamesToOrderedRealImageUrls() {
        val pages = MangaDexSource.parsePageManifest(
            json.parseToJsonElement(
                """
                {
                  "baseUrl":"https://uploads.example.invalid",
                  "chapter":{"hash":"abc123","dataSaver":["1.jpg","2.jpg"],"data":["original-1.jpg"]}
                }
                """.trimIndent(),
            ).jsonObject,
        )

        assertEquals(2, pages.size)
        assertEquals(0, pages[0].index)
        assertEquals("https://uploads.example.invalid/data-saver/abc123/1.jpg", pages[0].imageUrl)
        assertEquals("https://uploads.example.invalid/data-saver/abc123/2.jpg", pages[1].imageUrl)
    }

    @Test
    fun fallsBackToOriginalImageDirectoryWhenDataSaverIsAbsent() {
        val pages = MangaDexSource.parsePageManifest(
            json.parseToJsonElement(
                """
                {"baseUrl":"https://uploads.example.invalid","chapter":{"hash":"abc123","data":["original.jpg"],"dataSaver":[]}}
                """.trimIndent(),
            ).jsonObject,
        )

        assertEquals("https://uploads.example.invalid/data/abc123/original.jpg", pages.single().imageUrl)
    }

    @Test
    fun rejectsPublisherHostedChapterWithoutFabricatingInternalPages() {
        val exception = assertThrows(IllegalArgumentException::class.java) {
            MangaDexSource.parsePageManifest(
                json.parseToJsonElement(
                    """
                    {"baseUrl":"https://uploads.example.invalid","chapter":{"hash":"","data":[],"dataSaver":[]}}
                    """.trimIndent(),
                ).jsonObject,
            )
        }
        assertTrue(exception.message.orEmpty().contains("no MangaDex-hosted pages"))
    }

    @Test
    fun registersAStableNamedEnglishSource() {
        assertEquals("MangaDex", source.name)
        assertEquals("en", source.lang)
        assertTrue(source.id > 0)
    }
}
