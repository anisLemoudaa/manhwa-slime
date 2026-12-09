package eu.kanade.tachiyomi.novel

import android.content.Context
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Request
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

internal fun shouldRefreshBundledPlugin(
    installedUrl: String,
    bundledUrl: String,
    installedCode: String?,
    bundledCode: String,
): Boolean = installedUrl == bundledUrl && installedCode != bundledCode

private data class BundledNovelSource(
    val manifest: NovelRepositoryEntry,
    val assetPath: String,
)

class NovelSourceManager(
    context: Context,
    private val store: NovelPluginStore = NovelPluginStore(context.applicationContext),
    private val network: NetworkHelper = Injekt.get(),
    private val host: NovelPluginHost = NovelPluginHost(context.applicationContext, store, network),
) {
    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val bundledSources = listOf(
        BundledNovelSource(
            NovelRepositoryEntry(
                "kolnovel",
                "ملوك الروايات",
                "https://kolnovel.com",
                "ar",
                "1.1.0",
                "builtin://kolnovel",
            ),
            "novel-plugins/kolnovel.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "sunovels",
                "شمس الروايات",
                "https://sunovels.com",
                "ar",
                "1.1.0",
                "builtin://sunovels",
            ),
            "novel-plugins/sunovels.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "cenele",
                "فضاء الروايات",
                "https://cenele.com",
                "ar",
                "1.2.0",
                "builtin://cenele",
            ),
            "novel-plugins/cenele.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "galaxynovels",
                "مجرة الروايات",
                "https://galaxynovels.com",
                "ar",
                "1.0.0",
                "builtin://galaxynovels",
            ),
            "novel-plugins/galaxynovels.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry("mknov", "مملكة الروايات", "https://mknov.com", "ar", "1.1.0", "builtin://mknov"),
            "novel-plugins/mknov.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "kimostories",
                "كيمو ستوريز",
                "https://kimostories.site",
                "ar",
                "1.0.0",
                "builtin://kimostories",
            ),
            "novel-plugins/kimostories.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "asagiri",
                "ASAGIRI",
                "https://asagiri.vip",
                "ar",
                "1.0.0",
                "builtin://asagiri",
            ),
            "novel-plugins/asagiri.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "anfasalrawi",
                "أنفاس الراوي",
                "https://www.anfasalrawi.com",
                "ar",
                "1.0.0",
                "builtin://anfasalrawi",
            ),
            "novel-plugins/anfasalrawi.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "saraab",
                "سراب",
                "https://saraab.io",
                "ar",
                "1.0.0",
                "builtin://saraab",
            ),
            "novel-plugins/saraab.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "favnol",
                "FAVNOL",
                "https://favnol.com",
                "ar",
                "1.0.0",
                "builtin://favnol",
            ),
            "novel-plugins/favnol.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "novlar",
                "نوفلار",
                "https://novlar.com",
                "ar",
                "1.0.0",
                "builtin://novlar",
            ),
            "novel-plugins/novlar.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "novelness",
                "Novelness",
                "https://novelness.net",
                "ar",
                "1.0.0",
                "builtin://novelness",
            ),
            "novel-plugins/novelness.js",
        ),
        BundledNovelSource(
            NovelRepositoryEntry(
                "reesha",
                "ريشة",
                "https://syrdroid.com",
                "ar",
                "1.0.0",
                "builtin://reesha",
            ),
            "novel-plugins/reesha.js",
        ),
    )

    suspend fun repositories(): List<String> = store.repositories()

    fun installed(): List<NovelSourceRuntime> = store.installed().map(::NovelSourceRuntime)

    suspend fun removeRepository(url: String) = withContext(Dispatchers.IO) {
        store.setRepositories(store.repositories().filterNot { it == url })
    }

    suspend fun uninstall(sourceId: String) = withContext(Dispatchers.IO) {
        val installed = store.installed()
        val removed = installed.firstOrNull { it.metadata.id == sourceId } ?: return@withContext
        val remaining = installed.filterNot { it.metadata.id == sourceId }
        store.setInstalled(remaining)
        if (remaining.none { it.pluginUrl == removed.pluginUrl }) store.deletePlugin(removed.pluginUrl)
    }

    suspend fun loadRepository(url: String): List<NovelRepositoryEntry> = withContext(Dispatchers.IO) {
        val normalized = normalizeHttpUrl(url)
        NovelExternalRepositoryCatalog.findByUrl(normalized)?.let { externalRepository ->
            error(
                "${externalRepository.name} يستخدم صيغة ${externalRepository.formatLabel}، " +
                    "ولا يمكن تحميله عبر محرك LNReader الحالي. أُدرج الرابط في قائمة المستودعات الخارجية فقط.",
            )
        }
        val request = Request.Builder().url(normalized).get().build()
        network.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("تعذر تحميل المستودع: HTTP ${response.code}")
            val entries = json.decodeFromString<List<NovelRepositoryEntry>>(response.body.string())
            val repos = store.repositories().toMutableList().apply {
                if (!contains(normalized)) add(normalized)
            }
            store.setRepositories(repos)
            entries.map { it.copy(repositoryUrl = normalized) }
        }
    }

    suspend fun loadRepositories(): List<NovelRepositoryEntry> = withContext(Dispatchers.IO) {
        val repositoryUrls = (DEFAULT_REPOSITORY_URLS + store.repositories()).distinct()
        val entries = mutableListOf<NovelRepositoryEntry>()
        var firstFailure: Exception? = null

        repositoryUrls.forEach { repositoryUrl ->
            try {
                entries += loadRepository(repositoryUrl)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (firstFailure == null) firstFailure = failure
            }
        }

        if (entries.isEmpty()) firstFailure?.let { throw it }
        entries.distinctBy { it.id to it.url }
    }

    suspend fun install(entry: NovelRepositoryEntry, repositoryUrl: String? = null): NovelSourceRuntime =
        installFromUrl(entry.url, entry, repositoryUrl)

    suspend fun installFromUrl(
        pluginUrl: String,
        manifest: NovelRepositoryEntry? = null,
        repositoryUrl: String? = null,
    ): NovelSourceRuntime = withContext(Dispatchers.IO) {
        val normalized = normalizeHttpUrl(pluginUrl)
        val request = Request.Builder().url(normalized).get().build()
        val code = network.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("تعذر تنزيل مصدر الرواية: HTTP ${response.code}")
            response.body.string()
        }
        require(
            code.contains("module.exports") ||
                code.contains("exports.default") ||
                code.contains("Object.defineProperty(exports"),
        ) {
            "الرابط لا يبدو كملف LNReader JavaScript صالح"
        }
        val seed = manifest ?: NovelRepositoryEntry(
            id = "url-${NovelPluginStore.sha256(normalized).take(12)}",
            name = "مصدر رواية",
            site = null,
            lang = null,
            version = null,
            url = normalized,
            iconUrl = null,
        )
        val pluginFile = store.savePlugin(normalized, code)
        val info = host.loadPlugin(seed, code)
        val installed = store.installed().toMutableList()
        installed.removeAll { it.metadata.id == info.id }
        installed += NovelInstalledPlugin(normalized, info, repositoryUrl, pluginFile.name)
        store.setInstalled(installed)
        NovelSourceRuntime(installed.last { it.metadata.id == info.id })
    }

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        val installed = store.installed().toMutableList()
        val loadedBundledIds = mutableSetOf<String>()
        bundledSources.forEach { source ->
            runCatching {
                val code = appContext.assets.open(source.assetPath).bufferedReader().use { it.readText() }
                val installedIndex = installed.indexOfFirst { it.metadata.id == source.manifest.id }
                if (installedIndex < 0) {
                    val info = host.loadPlugin(source.manifest, code)
                    val file = store.savePlugin(source.manifest.url, code)
                    installed += NovelInstalledPlugin(source.manifest.url, info, null, file.name)
                    loadedBundledIds += info.id
                } else {
                    val current = installed[installedIndex]
                    val existingCode = runCatching {
                        store.pluginFile(current).takeIf { it.exists() }?.readText()
                    }.getOrNull()
                    if (shouldRefreshBundledPlugin(current.pluginUrl, source.manifest.url, existingCode, code)) {
                        val info = host.loadPlugin(source.manifest, code)
                        val file = store.savePlugin(source.manifest.url, code)
                        installed[installedIndex] = NovelInstalledPlugin(
                            source.manifest.url,
                            info,
                            current.repositoryUrl,
                            file.name,
                        )
                        loadedBundledIds += info.id
                    }
                }
            }
        }
        store.setInstalled(installed)
        installed.forEach { item ->
            if (item.metadata.id in loadedBundledIds) return@forEach
            val f = store.pluginFile(item)
            if (!f.exists()) return@forEach
            val code = f.readText()
            val meta = NovelRepositoryEntry(
                id = item.metadata.id,
                name = item.metadata.name,
                site = item.metadata.site,
                lang = item.metadata.lang,
                version = item.metadata.version,
                url = item.pluginUrl,
                iconUrl = item.metadata.iconUrl,
            )
            runCatching { host.loadPlugin(meta, code) }
        }
    }

    suspend fun popular(sourceId: String, page: Int = 1, filters: kotlinx.serialization.json.JsonObject? = null) =
        host.popular(sourceId, page, filters)
    suspend fun latest(sourceId: String, page: Int = 1) = host.latest(sourceId, page)
    suspend fun search(sourceId: String, query: String, page: Int = 1) = host.search(sourceId, query, page)
    suspend fun details(sourceId: String, path: String) = host.details(sourceId, path)
    suspend fun chapter(sourceId: String, path: String) = host.chapter(sourceId, path)

    fun close() = host.close()

    private fun normalizeHttpUrl(value: String): String {
        val normalized = value.trim()
        require(normalized.startsWith("http://") || normalized.startsWith("https://")) {
            "أدخل عنوان URL يبدأ بـ http:// أو https://"
        }
        return normalized
    }

    private companion object {
        val DEFAULT_REPOSITORY_URLS = listOf(
            "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json",
            "https://raw.githubusercontent.com/keyferv/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json",
            "https://raw.githubusercontent.com/saqlainahsan7/reader_extensions_feed/main/lnreader/.dist/plugins.min.json",
        )
    }
}
