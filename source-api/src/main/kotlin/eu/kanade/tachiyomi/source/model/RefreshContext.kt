package eu.kanade.tachiyomi.source.model

/**
 * Read-only state supplied when a source refreshes chapters for an existing work.
 * This matches the Tsundoku/NovelSourcery extensions-lib 1.6 binary API.
 */
data class RefreshContext(
    val mangaId: Long,
    val existingChapters: List<SChapter>,
    val lastFetchTime: Long,
    val forceRefresh: Boolean = false,
)
