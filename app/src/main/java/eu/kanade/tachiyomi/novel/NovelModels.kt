package eu.kanade.tachiyomi.novel

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource

@Serializable
data class NovelRepositoryEntry(
    val id: String,
    val name: String,
    val site: String? = null,
    val lang: String? = null,
    val version: String? = null,
    val url: String,
    val iconUrl: String? = null,
    val runtimeType: String = "lnreader-js",
    val checksum: String? = null,
    val sourceKey: String? = null,
    val initFunction: String = "",
    val nsfw: Boolean = false,
    @kotlinx.serialization.Transient val repositoryUrl: String? = null,
    @kotlinx.serialization.Transient val libraryChecksums: Map<String, String> = emptyMap(),
    @kotlinx.serialization.Transient val libraryUrls: Map<String, String> = emptyMap(),
)

internal fun String?.toNovelLanguageCode(): String? {
    val normalized = this.orEmpty()
        .replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]"), "")
        .trim()
        .lowercase()
        .replace('_', '-')
        .substringBefore('(')
        .trim()

    return when {
        normalized in setOf("ar", "ara", "arabic", "العربية", "عربية", "عربي", "اللغة العربية") || normalized.startsWith("ar-") -> "ar"
        normalized in setOf("en", "eng", "english", "الإنجليزية", "الانجليزية", "إنجليزية", "انجليزية", "إنجليزي", "انجليزي") || normalized.startsWith("en-") -> "en"
        else -> null
    }
}

@Serializable
data class NovelPluginInfo(
    val id: String,
    val name: String,
    val version: String? = null,
    val site: String? = null,
    val lang: String? = null,
    val iconUrl: String? = null,
    val filters: JsonObject? = null,
    val pluginSettings: JsonObject? = null,
    val sourceKey: String? = null,
    val initFunction: String = "",
    val nsfw: Boolean = false,
)

@Serializable
data class NovelItem(
    val name: String,
    val path: String,
    val cover: String? = null,
    val sourceId: String? = null,
    val sourceName: String? = null,
    val rating: JsonElement? = null,
    val genres: JsonElement? = null,
    val tags: JsonElement? = null,
    val contentRating: JsonElement? = null,
    val nsfw: JsonElement? = null,
    val adult: JsonElement? = null,
)

internal fun NovelItem.ratingValue(): Double? = runCatching { rating?.jsonPrimitive?.content?.toDoubleOrNull() }.getOrNull()

internal fun hasAdultContentMarker(vararg values: String?): Boolean {
    val text = values.filterNotNull().joinToString(" ").lowercase()
    val markers = listOf(
        "18+", "18 +", "r18", "nsfw", "adult only", "adult content", "mature", "explicit",
        "erotica", "erotic", "hentai", "smut", "porn", "sexual content", "ecchi", "yaoi 18", "yuri 18",
        "للكبار", "للكبار فقط", "محتوى للبالغين", "محتوى جنسي", "إباحي", "اباحي", "جنس صريح", "+١٨", "١٨+", "١٨ +",
    )
    return markers.any { it in text }
}

internal fun NovelItem.isAdultContent(): Boolean {
    val explicitFlag = listOf(nsfw, adult, contentRating).any { value ->
        value?.toString()?.lowercase()?.let { it == "true" || it.contains("nsfw") || it.contains("adult") || it.contains("18+") || it.contains("18 +") || it.contains("explicit") } == true
    }
    return explicitFlag || hasAdultContentMarker(name, path, sourceName, genres?.toString(), tags?.toString(), contentRating?.toString())
}

internal fun NovelDetails.isAdultContent(): Boolean =
    hasAdultContentMarker(name, path, genres, summary, author)

@Serializable
data class NovelChapter(
    val name: String,
    val path: String,
    val releaseTime: String? = null,
    val chapterNumber: Double? = null,
    val page: String? = null,
) : java.io.Serializable

internal fun orderNovelChapters(
    chapters: List<NovelChapter>,
    descending: Boolean?,
): List<Pair<Int, NovelChapter>> {
    val indexed = chapters.mapIndexed { index, chapter -> index to chapter }
    if (descending == null) return indexed

    val numbered = indexed.filter { it.second.chapterNumber != null }
    val unnumbered = indexed.filter { it.second.chapterNumber == null }
    val sortedNumbered = if (descending) {
        numbered.sortedByDescending { it.second.chapterNumber }
    } else {
        numbered.sortedBy { it.second.chapterNumber }
    }
    return sortedNumbered + unnumbered
}

@Serializable
data class NovelDetails(
    val path: String,
    val name: String? = null,
    val cover: String? = null,
    val genres: String? = null,
    val summary: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String? = null,
    val chapters: List<NovelChapter>? = null,
    val totalPages: Int = 1,
)

@Serializable
data class NovelInstalledPlugin(
    val pluginUrl: String,
    val metadata: NovelPluginInfo,
    val repositoryUrl: String? = null,
    val jsFile: String,
    val runtimeType: String = "lnreader-js",
    val apkFile: String = "",
)

data class NovelSourceRuntime(
    /** Persisted extension metadata. Native APK sources use a synthetic, non-executable record. */
    val installed: NovelInstalledPlugin,
    val nativeSource: Source? = null,
    val nativePackageName: String? = null,
) {
    val isShosetsuLua: Boolean get() = nativeSource == null && installed.runtimeType == "shosetsu-lua"
    val isIReader: Boolean get() = nativeSource == null && installed.runtimeType == "ireader-js"
    val isIReaderApk: Boolean get() = nativeSource == null && installed.runtimeType == IREADER_APK_RUNTIME_TYPE
    val id: String get() = nativeSource?.id?.toString() ?: installed.metadata.id
    val name: String get() = nativeSource?.name ?: installed.metadata.name
    val lang: String get() = nativeSource?.lang?.ifBlank { "متعدد" } ?: installed.metadata.lang.orEmpty().ifBlank { "متعدد" }
    val site: String get() = (nativeSource as? HttpSource)?.getHomeUrl() ?: installed.metadata.site.orEmpty()
    val iconUrl: String? get() = installed.metadata.iconUrl
    val version: String? get() = installed.metadata.version
    val filters: JsonObject? get() = installed.metadata.filters
    val isBuiltin: Boolean get() = installed.pluginUrl.startsWith("builtin://")
    val languageCode: String? get() = lang.toNovelLanguageCode()
}
