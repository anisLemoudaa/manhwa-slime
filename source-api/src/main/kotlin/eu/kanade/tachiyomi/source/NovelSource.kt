package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.Page

/**
 * Marker API used by NovelSourcery/Tsundoku novel extensions.
 * Extending [Source] makes the novel marker's `isNovelSource` implementation the
 * unambiguous, more-specific implementation when an extension also inherits Source
 * through its HTTP source base class.
 */
interface NovelSource : Source {
    override val isNovelSource: Boolean
        get() = true

    override suspend fun fetchPageText(page: Page): String
}
