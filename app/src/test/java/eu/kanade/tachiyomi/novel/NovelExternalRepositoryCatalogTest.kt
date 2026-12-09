package eu.kanade.tachiyomi.novel

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NovelExternalRepositoryCatalogTest {

    @Test
    fun exposesThreeUniqueExternalRepositories() {
        val entries = NovelExternalRepositoryCatalog.entries
        assertEquals(3, entries.size)
        assertEquals(entries.size, entries.map { it.url }.distinct().size)
        assertTrue(entries.all { it.url.startsWith("https://") })
    }

    @Test
    fun resolvesShosetsuRootAndIndexUrls() {
        assertNotNull(
            NovelExternalRepositoryCatalog.findByUrl(
                "https://gitlab.com/shosetsuorg/extensions/-/raw/dev/",
            ),
        )
        assertNotNull(
            NovelExternalRepositoryCatalog.findByUrl(
                "https://gitlab.com/shosetsuorg/extensions/-/raw/dev/index.json",
            ),
        )
    }

    @Test
    fun resolvesNovelSourceryProtobufIndex() {
        assertNotNull(
            NovelExternalRepositoryCatalog.findByUrl(
                "https://raw.githubusercontent.com/NovelSourcery/extensions/repo/index.pb",
            ),
        )
    }

    @Test
    fun resolvesCanonicalAndOriginalIReaderUrls() {
        assertNotNull(
            NovelExternalRepositoryCatalog.findByUrl(
                "https://raw.githubusercontent.com/IReaderorg/IReader-extensions/repov2/index.min.json",
            ),
        )
        assertNotNull(
            NovelExternalRepositoryCatalog.findByUrl(
                "https://raw.githubusercontent.com/IReaderorg/IReader-extensions/refs/heads/repov2/index.min.json",
            ),
        )
    }

    @Test
    fun doesNotTreatAnLReaderRepositoryAsAnExternalFormat() {
        assertNull(
            NovelExternalRepositoryCatalog.findByUrl(
                "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json",
            ),
        )
    }
}
