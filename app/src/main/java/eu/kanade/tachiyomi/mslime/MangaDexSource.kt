package eu.kanade.tachiyomi.mslime

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.time.Instant

/** Native MangaDex source. All browsing and page URLs come from the official public API. */
class MangaDexSource : HttpSource() {
    override val name = "MangaDex"
    override val baseUrl = API_BASE
    override val lang = "en"
    override val supportsLatest = true

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun getPopularManga(page: Int): MangasPage = requestMangaList(
        url = apiUrl("/manga")
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", ((page - 1).coerceAtLeast(0) * PAGE_SIZE).toString())
            .addQueryParameter("order[followedCount]", "desc")
            .addQueryParameter("includes[]", "cover_art")
            .addQueryParameter("contentRating[]", "safe")
            .addQueryParameter("contentRating[]", "suggestive")
            .build(),
    )

    override suspend fun getLatestUpdates(page: Int): MangasPage = requestMangaList(
        url = apiUrl("/manga")
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", ((page - 1).coerceAtLeast(0) * PAGE_SIZE).toString())
            .addQueryParameter("order[latestUploadedChapter]", "desc")
            .addQueryParameter("includes[]", "cover_art")
            .addQueryParameter("contentRating[]", "safe")
            .addQueryParameter("contentRating[]", "suggestive")
            .build(),
    )

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val url = apiUrl("/manga")
            .addQueryParameter("title", query.trim())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", ((page - 1).coerceAtLeast(0) * PAGE_SIZE).toString())
            .addQueryParameter("includes[]", "cover_art")
            .addQueryParameter("contentRating[]", "safe")
            .addQueryParameter("contentRating[]", "suggestive")
            .build()
        return requestMangaList(url)
    }

    private suspend fun requestMangaList(url: okhttp3.HttpUrl): MangasPage {
        val response = client.newCall(Request.Builder().url(url).headers(headers).build()).awaitSuccess()
        val root = response.use { json.parseToJsonElement(it.body.string()).jsonObject }
        val data = root["data"]?.jsonArray.orEmpty()
        val mangas = data.mapNotNull { element ->
            runCatching { parseManga(element.jsonObject) }.getOrNull()
        }
        val total = root["total"]?.primitiveContent()?.toIntOrNull() ?: mangas.size
        val offset = url.queryParameter("offset")?.toIntOrNull() ?: 0
        return MangasPage(mangas, offset + mangas.size < total)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = mangaId(manga.url)
        val updatedManga = if (fetchDetails) {
            val request = GET("$API_BASE/manga/$id?includes[]=cover_art", headers)
            val response = client.newCall(request).awaitSuccess()
            val root = response.use { json.parseToJsonElement(it.body.string()).jsonObject }
            root["data"]?.jsonObject?.let { parseManga(it).apply { initialized = true } } ?: manga
        } else manga
        val updatedChapters = if (fetchChapters) fetchChapters(id) else chapters
        return SMangaUpdate(updatedManga, updatedChapters)
    }

    private suspend fun fetchChapters(mangaId: String): List<SChapter> {
        val result = mutableListOf<SChapter>()
        var offset = 0
        while (offset < MAX_CHAPTERS) {
            val url = apiUrl("/manga/$mangaId/feed")
                .addQueryParameter("limit", FEED_PAGE_SIZE.toString())
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("order[chapter]", "desc")
                .addQueryParameter("includes[]", "scanlation_group")
                .addQueryParameter("translatedLanguage[]", "en")
                .addQueryParameter("translatedLanguage[]", "ar")
                .build()
            val response = client.newCall(Request.Builder().url(url).headers(headers).build()).awaitSuccess()
            val root = response.use { json.parseToJsonElement(it.body.string()).jsonObject }
            val rows = root["data"]?.jsonArray.orEmpty()
            rows.forEach { element ->
                runCatching { parseChapter(element.jsonObject) }.getOrNull()?.let(result::add)
            }
            offset += rows.size
            val total = root["total"]?.primitiveContent()?.toIntOrNull() ?: offset
            if (rows.isEmpty() || offset >= total) break
        }
        return result.distinctBy { it.url }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = chapter.memo[CHAPTER_ID_KEY]?.primitiveContent() ?: chapter.url.trim('/')
        require(UUID_REGEX.matches(chapterId)) { "Invalid MangaDex chapter id" }
        val response = client.newCall(GET("$API_BASE/at-home/server/$chapterId", headers)).awaitSuccess()
        val root = response.use { json.parseToJsonElement(it.body.string()).jsonObject }
        return parsePageManifest(root)
    }

    override fun mangaDetailsRequest(manga: SManga): Request = GET("$API_BASE/manga/${mangaId(manga.url)}?includes[]=cover_art", headers)

    override fun getMangaUrl(manga: SManga): String = "https://mangadex.org/title/${mangaId(manga.url)}"

    @Deprecated("MangaDex uses its paged API in getMangaUpdate")
    override fun chapterListParse(response: Response): List<SChapter> = error("MangaDex chapter parsing is handled by getMangaUpdate")

    internal fun parseManga(item: JsonObject): SManga {
        val attributes = item["attributes"]?.jsonObject ?: error("MangaDex manga has no attributes")
        val id = item["id"]?.primitiveContent() ?: error("MangaDex manga has no id")
        val titles = attributes["title"]?.jsonObject
        val alternatives = attributes["altTitles"]?.jsonArray.orEmpty().flatMap { element ->
            element.jsonObject.values.mapNotNull { it.primitiveContent() }
        }
        val title = titles?.get("en")?.primitiveContent()
            ?: alternatives.firstOrNull { it.isNotBlank() }
            ?: titles?.values?.firstNotNullOfOrNull { it.primitiveContent() }
            ?: id
        val coverFilename = item["relationships"]?.jsonArray.orEmpty()
            .firstNotNullOfOrNull { relation ->
                val obj = relation.jsonObject
                if (obj["type"]?.primitiveContent() == "cover_art") {
                    obj["attributes"]?.jsonObject?.get("fileName")?.primitiveContent()
                } else null
            }
        val description = attributes["description"]?.jsonObject?.let { descriptions ->
            descriptions["en"]?.primitiveContent() ?: descriptions.values.firstNotNullOfOrNull { it.primitiveContent() }
        }
        return SManga.create().apply {
            url = "/manga/$id"
            this.title = title
            thumbnail_url = coverFilename?.let { "$UPLOADS_BASE/covers/$id/$it.256.jpg" }
            this.description = description
            status = when (attributes["status"]?.primitiveContent()) {
                "completed" -> SManga.COMPLETED
                "cancelled" -> SManga.CANCELLED
                "hiatus" -> SManga.ON_HIATUS
                "ongoing" -> SManga.ONGOING
                else -> SManga.UNKNOWN
            }
            initialized = false
        }
    }

    internal fun parseChapter(item: JsonObject): SChapter {
        val id = item["id"]?.primitiveContent() ?: error("MangaDex chapter has no id")
        val attributes = item["attributes"]?.jsonObject ?: error("MangaDex chapter has no attributes")
        val numberText = attributes["chapter"]?.primitiveContent()
        val number = numberText?.toFloatOrNull() ?: -1f
        val volume = attributes["volume"]?.primitiveContent()
        val title = attributes["title"]?.primitiveContent()?.takeIf { it.isNotBlank() }
        val language = attributes["translatedLanguage"]?.primitiveContent().orEmpty()
        return SChapter.create().apply {
            url = "/chapter/$id"
            name = buildString {
                append("Ch. ")
                append(numberText ?: "?")
                if (!title.isNullOrBlank()) append(" - $title")
                append(" [$language]")
            }
            chapter_number = number
            scanlator = volume?.let { "Vol. $it" }
            date_upload = attributes["publishAt"]?.primitiveContent()?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
            memo = JsonObject(mapOf(CHAPTER_ID_KEY to JsonPrimitive(id)))
        }
    }

    private fun mangaId(url: String): String = url.substringAfterLast('/').substringBefore('?')

    private fun apiUrl(path: String) = "$API_BASE$path".toHttpUrl().newBuilder()

    companion object {
        private const val API_BASE = "https://api.mangadex.org"
        private const val UPLOADS_BASE = "https://uploads.mangadex.org"
        private const val PAGE_SIZE = 20
        private const val FEED_PAGE_SIZE = 100
        private const val MAX_CHAPTERS = 10_000
        private const val CHAPTER_ID_KEY = "mangadex.chapterId"
        private val UUID_REGEX = Regex("^[0-9a-fA-F-]{36}$")

        internal fun parsePageManifest(root: JsonObject): List<Page> {
            val chapterData = root["chapter"]?.jsonObject ?: error("MangaDex returned no chapter page metadata")
            val hash = chapterData["hash"]?.primitiveContent().orEmpty()
            require(hash.isNotBlank()) { "This chapter has no MangaDex-hosted pages; check its publisher link or choose another chapter." }
            val saverNames = chapterData["dataSaver"]?.jsonArray?.takeIf { it.isNotEmpty() }
            val useSaver = saverNames != null
            val names = saverNames ?: chapterData["data"]?.jsonArray ?: JsonArray(emptyList())
            require(names.isNotEmpty()) { "MangaDex returned no page images for this chapter." }
            val host = root["baseUrl"]?.primitiveContent() ?: error("MangaDex returned no image server")
            val directory = if (useSaver) "data-saver" else "data"
            return names.mapIndexed { index, file ->
                val filename = file.primitiveContent() ?: error("Invalid MangaDex page filename")
                Page(index, imageUrl = "$host/$directory/$hash/$filename")
            }
        }
    }
}

private fun JsonElement?.primitiveContent(): String? = (this as? JsonPrimitive)?.contentOrNull
