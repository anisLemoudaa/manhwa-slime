@file:Suppress("DEPRECATION", "unused")

package eu.kanade.tachiyomi.novel

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import dalvik.system.DexClassLoader
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import ireader.core.http.BrowserEngine
import ireader.core.http.CookieSynchronizer
import ireader.core.http.HttpClients
import ireader.core.http.WebViewCookieJar
import ireader.core.http.WebViewManger
import ireader.core.source.CatalogSource
import ireader.core.source.HttpSource as IReaderHttpSource
import ireader.core.source.Dependencies as IReaderDependencies
import ireader.core.source.model.ChapterInfo as IReaderChapterInfo
import ireader.core.source.model.Filter as IReaderFilter
import ireader.core.source.model.ImageBase64 as IReaderImageBase64
import ireader.core.source.model.ImageUrl as IReaderImageUrl
import ireader.core.source.model.MangaInfo as IReaderMangaInfo
import ireader.core.source.model.MovieUrl as IReaderMovieUrl
import ireader.core.source.model.Page as IReaderPage
import ireader.core.source.model.PageUrl as IReaderPageUrl
import ireader.core.source.model.Subtitle as IReaderSubtitle
import ireader.core.source.model.Text as IReaderText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * Runs IReader's original native APK sources in-process.
 *
 * IReader APKs implement ireader.core.source.Source and require the constructor
 * `Source(ireader.core.source.Dependencies)`. This host deliberately shares the
 * IReader source-api classes from the parent class loader so extension instances
 * can be safely cast to CatalogSource instead of loading duplicate API classes.
 */
internal class IReaderApkSourceHost(
    context: Context,
    private val store: NovelPluginStore,
) {
    private val appContext = context.applicationContext
    private val loadMutex = Mutex()
    private val loaded = ConcurrentHashMap<String, LoadedIReaderSource>()
    private val preferences = IReaderPreferenceStore(
        appContext.getSharedPreferences("ireader_native_source_preferences", Context.MODE_PRIVATE),
    )
    private val cookieStorage = AcceptAllCookiesStorage()
    private val webViewCookieJar = WebViewCookieJar(cookieStorage)
    private val cookieSynchronizer = CookieSynchronizer(webViewCookieJar, cookieStorage).also {
        webViewCookieJar.setCookieSynchronizer(it)
    }
    private val webViewManager = WebViewManger(appContext)
    private val browserEngine = BrowserEngine(webViewManager, webViewCookieJar, cookieSynchronizer)
    private val httpClients = HttpClients(
        appContext,
        browserEngine,
        cookieStorage,
        webViewCookieJar,
        preferences,
        webViewManager,
    )

    suspend fun load(
        installed: NovelInstalledPlugin,
        apkFile: File,
        expectedPackageName: String,
        expectedSourceId: Long,
    ): IReaderApkSourceMetadata = loadMutex.withLock {
        require(apkFile.isFile && apkFile.length() > 0L) { "ملف إضافة IReader غير موجود أو فارغ" }
        require(apkFile.length() <= MAX_APK_BYTES) { "حجم إضافة IReader يتجاوز الحد المسموح" }
        val existing = loaded[installed.metadata.id]
        if (existing != null && existing.apkFile.canonicalPath == apkFile.canonicalPath &&
            existing.apkFile.length() == apkFile.length() && existing.apkFile.lastModified() == apkFile.lastModified()
        ) {
            return@withLock existing.metadata
        }

        withContext(Dispatchers.IO) {
            val packageInfo = readPackageInfo(apkFile)
            val actualPackage = packageInfo.packageName
            require(actualPackage == expectedPackageName) {
                "اسم الحزمة داخل APK لا يطابق الفهرس: $actualPackage"
            }
            val featurePresent = packageInfo.reqFeatures.orEmpty().any { it.name == IREADER_FEATURE }
            require(featurePresent) { "هذا الملف ليس إضافة IReader أصلية (ميزة ireader غير موجودة)" }

            val appInfo = packageInfo.applicationInfo
                ?: error("ملف APK لا يحتوي applicationInfo")
            appInfo.sourceDir = apkFile.absolutePath
            appInfo.publicSourceDir = apkFile.absolutePath
            val manifest = appInfo.metaData ?: error("بيانات إضافة IReader غير موجودة")
            val rawClassName = manifest.getString(META_SOURCE_CLASS)?.trim()
                ?: error("الإضافة لا تعرّف source.class")
            val sourceClassName = if (rawClassName.startsWith('.')) actualPackage + rawClassName else rawClassName
            require(sourceClassName.matches(CLASS_NAME_REGEX)) { "اسم صنف المصدر غير صالح" }

            val libraryMajor = packageInfo.versionName
                ?.substringBefore('.')
                ?.toIntOrNull()
            require(libraryMajor == SUPPORTED_SOURCE_API_MAJOR) {
                "إصدار واجهة IReader غير متوافق: ${packageInfo.versionName ?: "غير معروف"} (المطلوب 2.x)"
            }
            val readOnlyApk = makeReadOnlyApkCopy(apkFile, installed.metadata.id)
            val optimizedDir = File(
                appContext.codeCacheDir,
                "ireader_dex/${safeFileName(installed.metadata.id)}_${apkFile.length()}_${apkFile.lastModified()}",
            ).apply { mkdirs() }
            val classLoader = DexClassLoader(
                readOnlyApk.absolutePath,
                optimizedDir.absolutePath,
                null,
                appContext.classLoader,
            )
            val dependencies = IReaderDependencies(
                httpClients,
                IReaderPreferenceStore(
                    appContext.getSharedPreferences("ireader_native_source_preferences", Context.MODE_PRIVATE),
                    prefix = "ireader_native_catalogs:$actualPackage",
                ),
            )
            val sourceClass = Class.forName(sourceClassName, true, classLoader)
            val constructor = sourceClass.getConstructor(IReaderDependencies::class.java)
            val instance = constructor.newInstance(dependencies)
            val catalog = instance as? CatalogSource
                ?: error("الصنف $sourceClassName لا يطبق IReader CatalogSource")
            require(catalog.id == expectedSourceId) {
                "معرّف المصدر داخل الإضافة (${catalog.id}) لا يطابق الفهرس ($expectedSourceId)"
            }
            require(catalog.name.isNotBlank() && catalog.lang.isNotBlank()) {
                "بيانات المصدر الأساسية غير مكتملة"
            }
            val baseUrl = (catalog as? IReaderHttpSource)?.baseUrl.orEmpty()
            val metadata = IReaderApkSourceMetadata(
                sourceId = catalog.id,
                packageName = actualPackage,
                name = catalog.name,
                lang = catalog.lang,
                baseUrl = baseUrl,
                description = manifest.getString(META_DESCRIPTION).orEmpty(),
                nsfw = manifest.getInt(META_NSFW, 0) == 1 || installed.metadata.nsfw,
                versionName = packageInfo.versionName.orEmpty(),
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) packageInfo.longVersionCode.toInt() else packageInfo.versionCode,
            )
            loaded[installed.metadata.id] = LoadedIReaderSource(
                sourceId = installed.metadata.id,
                source = catalog,
                classLoader = classLoader,
                apkFile = apkFile,
                metadata = metadata,
            )
            metadata
        }
    }

    suspend fun ensureLoaded(installedPlugins: List<NovelInstalledPlugin>) {
        for (installed in installedPlugins) {
            val apkFile = store.apkFile(installed)
            if (!apkFile.isFile) continue
            val expectedId = installed.metadata.id.removePrefix(IREADER_APK_ID_PREFIX).toLongOrNull() ?: continue
            val pkg = installed.metadata.sourceKey ?: continue
            runCatching { load(installed, apkFile, pkg, expectedId) }
        }
    }

    fun forget(sourceId: String) {
        loaded.remove(sourceId)
        runCatching {
            val dexRoot = File(appContext.codeCacheDir, "ireader_dex")
            dexRoot.listFiles().orEmpty()
                .filter { it.name == safeFileName(sourceId) || it.name.startsWith("${safeFileName(sourceId)}_") }
                .forEach { it.deleteRecursively() }
        }
        runCatching { File(appContext.codeCacheDir, "ireader_apk_cache/${safeFileName(sourceId)}.apk").delete() }
    }

    fun close() {
        loaded.keys.toList().forEach(::forget)
        runCatching { httpClients.default.close() }
        if (httpClients.cloudflareClient !== httpClients.default) runCatching { httpClients.cloudflareClient.close() }
    }

    suspend fun popular(sourceId: String, page: Int): List<NovelItem> = withContext(Dispatchers.IO) {
        val source = requireSource(sourceId).source
        val listing = source.getListings().firstOrNull { it.name.contains("popular", true) }
            ?: source.getListings().firstOrNull()
        source.getMangaList(listing, page.coerceAtLeast(1)).mangas.map { it.toNovelItem(sourceId, source.name, requireSource(sourceId).metadata.nsfw) }
    }

    suspend fun latest(sourceId: String, page: Int): List<NovelItem> = withContext(Dispatchers.IO) {
        val source = requireSource(sourceId).source
        val listings = source.getListings()
        // Match IReader's SourceBridge.getLatest selection policy exactly:
        // explicit "Latest", otherwise the second listing, otherwise the first.
        val listing = listings.firstOrNull { it.name.equals("latest", ignoreCase = true) }
            ?: listings.drop(1).firstOrNull()
            ?: listings.firstOrNull()
        source.getMangaList(listing, page.coerceAtLeast(1)).mangas.map { it.toNovelItem(sourceId, source.name, requireSource(sourceId).metadata.nsfw) }
    }

    suspend fun search(sourceId: String, query: String, page: Int): List<NovelItem> = withContext(Dispatchers.IO) {
        val source = requireSource(sourceId).source
        val filters = source.getFilters().onEach { it.copyForNovelSearch(query) }.toMutableList()
        if (filters.none { it.containsNovelQueryField() }) {
            filters += IReaderFilter.Title().apply { value = query }
        }
        source.getMangaList(filters, page.coerceAtLeast(1)).mangas.map { it.toNovelItem(sourceId, source.name, requireSource(sourceId).metadata.nsfw) }
    }

    suspend fun details(sourceId: String, path: String): NovelDetails = withContext(Dispatchers.IO) {
        val source = requireSource(sourceId).source
        val seed = IReaderMangaInfo(
            key = path,
            title = path.substringAfterLast('/').ifBlank { path },
        )
        val details = source.getMangaDetails(seed, emptyList())
        val chapters = source.getChapterList(details, emptyList()).map { chapter ->
            NovelChapter(
                name = chapter.name,
                path = chapter.key,
                releaseTime = chapter.dateUpload.takeIf { it > 0L }?.let(::formatDate),
                chapterNumber = chapter.number.takeIf { it >= 0f }?.toDouble(),
            )
        }
        NovelDetails(
            path = details.key,
            name = details.title,
            cover = details.cover,
            genres = details.genres.joinToString(", ").ifBlank { null },
            summary = details.description,
            author = details.author,
            artist = details.artist,
            status = details.status.toNovelStatusLabel(),
            chapters = chapters,
        )
    }

    suspend fun chapter(sourceId: String, chapterPath: String): String = withContext(Dispatchers.IO) {
        val source = requireSource(sourceId).source
        val chapter = IReaderChapterInfo(
            key = chapterPath,
            name = chapterPath.substringAfterLast('/').ifBlank { chapterPath },
        )
        val pages = source.getPageList(chapter, emptyList())
        val blocks = pages.mapNotNull { page -> resolvePage(source, page) }.filter { it.isNotBlank() }
        blocks.joinToString("\n\n").ifBlank { error("أعاد مصدر IReader فصلاً فارغاً") }
    }

    private suspend fun resolvePage(source: CatalogSource, page: IReaderPage): String? = when (page) {
        is IReaderText -> page.text
        is IReaderImageUrl -> "<p><img src=\"${escapeHtml(page.url)}\" /></p>"
        is IReaderImageBase64 -> "<p><img src=\"data:image/png;base64,${page.data}\" /></p>"
        is IReaderMovieUrl -> page.url
        is IReaderSubtitle -> page.name ?: page.url
        is IReaderPageUrl -> {
            val httpSource = source as? IReaderHttpSource
                ?: error("هذا المصدر أعاد PageUrl لكنه لا يوفّر HttpSource.getPage")
            when (val resolved = httpSource.getPage(page)) {
                is IReaderText -> resolved.text
                is IReaderImageUrl -> "<p><img src=\"${escapeHtml(resolved.url)}\" /></p>"
                is IReaderImageBase64 -> "<p><img src=\"data:image/png;base64,${resolved.data}\" /></p>"
                is IReaderMovieUrl -> resolved.url
                is IReaderSubtitle -> resolved.name ?: resolved.url
            }
        }
        else -> null
    }

    private fun requireSource(sourceId: String): LoadedIReaderSource =
        loaded[sourceId] ?: error("مصدر IReader الأصلي غير محمّل. أعد فتح قسم المصادر أو أعد تثبيت الإضافة.")

    private fun readPackageInfo(file: File): PackageInfo {
        val flags = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.packageManager.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.PackageInfoFlags.of(flags.toLong()),
            )
        } else {
            appContext.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
        }
        return info ?: error("تعذر قراءة AndroidManifest.xml داخل إضافة IReader")
    }

    private fun makeReadOnlyApkCopy(source: File, sourceId: String): File {
        val dir = File(appContext.codeCacheDir, "ireader_apk_cache").apply { mkdirs() }
        val destination = File(dir, "${safeFileName(sourceId)}.apk")
        val needsCopy = !destination.exists() ||
            destination.length() != source.length() ||
            destination.lastModified() != source.lastModified()
        if (needsCopy) {
            // Previous cache copies are read-only; make them writable before replacing.
            if (destination.exists()) destination.setWritable(true, true)
            source.copyTo(destination, overwrite = true)
            destination.setLastModified(source.lastModified())
        }
        destination.setReadable(true, true)
        destination.setWritable(false, false)
        destination.setReadOnly()
        require(destination.isFile && destination.length() == source.length()) { "فشل تجهيز APK للتحميل الآمن" }
        ZipFile(destination).use { zip ->
            require(zip.getEntry("classes.dex") != null) { "ملف APK لا يحتوي classes.dex" }
        }
        return destination
    }

    private fun IReaderMangaInfo.toNovelItem(sourceId: String, sourceName: String, nsfw: Boolean) = NovelItem(
        name = title,
        path = key,
        cover = cover.takeIf { it.isNotBlank() },
        sourceId = sourceId,
        sourceName = sourceName,
        genres = JsonArray(genres.map(::JsonPrimitive)),
        nsfw = JsonPrimitive(nsfw),
    )

    private fun IReaderFilter<*>.copyForNovelSearch(query: String) {
        when (this) {
            is IReaderFilter.Text -> {
                val normalizedName = name.lowercase()
                if (normalizedName.contains("search") || normalizedName.contains("title") || normalizedName.contains("query")) {
                    value = query
                }
            }
            is IReaderFilter.Group -> filters.forEach { it.copyForNovelSearch(query) }
            else -> Unit
        }
    }

    private fun IReaderFilter<*>.containsNovelQueryField(): Boolean = when (this) {
        is IReaderFilter.Text -> {
            val normalizedName = name.lowercase()
            normalizedName.contains("search") || normalizedName.contains("title") || normalizedName.contains("query")
        }
        is IReaderFilter.Group -> filters.any { it.containsNovelQueryField() }
        else -> false
    }

    private fun Long.toNovelStatusLabel(): String = when (this) {
        IReaderMangaInfo.ONGOING -> "مستمرة"
        IReaderMangaInfo.COMPLETED, IReaderMangaInfo.PUBLISHING_FINISHED -> "مكتملة"
        IReaderMangaInfo.LICENSED -> "مرخّصة"
        IReaderMangaInfo.CANCELLED -> "ملغاة"
        IReaderMangaInfo.ON_HIATUS -> "متوقفة مؤقتاً"
        else -> "غير معروف"
    }

    private fun formatDate(timestamp: Long): String {
        val millis = if (timestamp in 1L..9_999_999_999L) timestamp * 1000L else timestamp
        return java.text.DateFormat.getDateTimeInstance().format(java.util.Date(millis))
    }

    private fun escapeHtml(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun safeFileName(value: String): String = value.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(100)

    private data class LoadedIReaderSource(
        val sourceId: String,
        val source: CatalogSource,
        val classLoader: ClassLoader,
        val apkFile: File,
        val metadata: IReaderApkSourceMetadata,
    )

    companion object {
        const val IREADER_FEATURE = "ireader"
        const val META_SOURCE_CLASS = "source.class"
        const val META_DESCRIPTION = "source.description"
        const val META_NSFW = "source.nsfw"
        const val SUPPORTED_SOURCE_API_MAJOR = 2
        const val MAX_APK_BYTES = 60L * 1024L * 1024L
        val CLASS_NAME_REGEX = Regex("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*")
    }
}

internal data class IReaderApkSourceMetadata(
    val sourceId: Long,
    val packageName: String,
    val name: String,
    val lang: String,
    val baseUrl: String,
    val description: String,
    val nsfw: Boolean,
    val versionName: String,
    val versionCode: Int,
)

internal const val IREADER_APK_RUNTIME_TYPE = "ireader-apk"
internal const val IREADER_APK_ID_PREFIX = "ireader-apk-"
