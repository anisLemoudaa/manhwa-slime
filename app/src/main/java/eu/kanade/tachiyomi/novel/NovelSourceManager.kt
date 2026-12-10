package eu.kanade.tachiyomi.novel

import android.content.Context
import android.net.Uri
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import mihon.app.di.appGraph
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest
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

class NovelSourceManager internal constructor(
    context: Context,
    private val store: NovelPluginStore = NovelPluginStore(context.applicationContext),
    private val network: NetworkHelper = Injekt.get(),
    private val host: NovelPluginHost = NovelPluginHost(context.applicationContext, store, network),
    private val luaHost: ShosetsuLuaHost = ShosetsuLuaHost(store, network),
    private val iReaderApkHost: IReaderApkSourceHost = IReaderApkSourceHost(context.applicationContext, store),
) {
    private val appContext = context.applicationContext
    private val extensionManager: ExtensionManager = appContext.appGraph.extensionManager
    private val extensionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var loadedNativeExtensions: List<Extension.Loaded> = emptyList()

    init {
        extensionScope.launch {
            extensionManager.loadedExtensionsFlow.collect { extensions ->
                loadedNativeExtensions = extensions.filter { it.isNovel }
            }
        }
    }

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
                "freekolnovel",
                "Free Kol Novel",
                "https://kolnovel.com",
                "ar",
                "1.0.0",
                "builtin://freekolnovel",
            ),
            "novel-plugins/freekolnovel.js",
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

    fun installed(): List<NovelSourceRuntime> {
        val installedPluginSources = store.installed().map { NovelSourceRuntime(it) }
        val nativeSources = loadedNativeExtensions.flatMap { extension ->
            extension.sources
                .filter { it.isNovelSource }
                .map { source -> source.toNativeNovelRuntime(extension) }
        }
        return (installedPluginSources + nativeSources).distinctBy { it.id }
    }

    /** Waits until the native extension loader has completed before taking the source snapshot. */
    suspend fun refreshInstalledSources(): List<NovelSourceRuntime> {
        loadedNativeExtensions = extensionManager.getLoadedExtensions().filter { it.isNovel }
        return installed()
    }

    /** Adds the NovelSourcery v2 store to the existing signed-APK extension manager. */
    suspend fun activateNovelSourceryRepository(): Result<Unit> = withContext(Dispatchers.IO) {
        val indexUrl = NovelExternalRepositoryCatalog.entries
            .first { it.id == "novelsourcery" }
            .url
        val repository = appContext.appGraph.extensionStoreRepository
        val alreadyAdded = repository.getAll().any { it.indexUrl == indexUrl }
        val result = if (alreadyAdded) {
            Result.success(Unit)
        } else {
            repository.insert(indexUrl)
        }
        if (result.isSuccess) extensionManager.findAvailableExtensions()
        result
    }

    fun availableNativeNovelExtensions(): List<Extension.Available> =
        appContext.appGraph.extensionManager.availableExtensionsFlow.value.filter { it.isNovel }

    fun installNativeNovelExtension(extension: Extension.Available): Flow<InstallStep> =
        appContext.appGraph.extensionManager.installExtension(extension)

    suspend fun notLoadedNativeNovelExtensions(): List<Extension.NotLoaded> =
        appContext.appGraph.extensionManager.getNotLoadedExtensions().filter { it.isNovel }

    fun trustNativeNovelExtension(extension: Extension.NotLoaded) {
        appContext.appGraph.extensionManager.trust(extension)
    }

    suspend fun removeRepository(url: String) = withContext(Dispatchers.IO) {
        store.setRepositories(store.repositories().filterNot { it == url })
    }

    suspend fun uninstall(sourceId: String) = withContext(Dispatchers.IO) {
        val nativeExtension = loadedNativeExtensions
            .firstOrNull { extension -> extension.sources.any { it.id.toString() == sourceId } }
        if (nativeExtension != null) {
            appContext.appGraph.extensionManager.uninstallExtension(nativeExtension)
            return@withContext
        }

        val installed = store.installed()
        val removed = installed.firstOrNull { it.metadata.id == sourceId } ?: return@withContext
        val remaining = installed.filterNot { it.metadata.id == sourceId }
        store.setInstalled(remaining)
        if (remaining.none { it.pluginUrl == removed.pluginUrl }) store.deletePlugin(removed.pluginUrl)
        if (removed.runtimeType == ShosetsuLuaHost.RUNTIME_TYPE) luaHost.forget(sourceId)
        if (removed.runtimeType == IREADER_APK_RUNTIME_TYPE) iReaderApkHost.forget(sourceId)
    }

    private suspend fun loadShosetsuRepository(inputUrl: String): List<NovelRepositoryEntry> {
        val normalized = normalizeHttpUrl(inputUrl)
        val baseUrl = if (normalized.endsWith("/index.json", ignoreCase = true)) {
            normalized.removeSuffix("index.json")
        } else {
            normalized.trimEnd('/') + "/"
        }
        val indexUrl = baseUrl + "index.json"
        val indexText = downloadText(indexUrl)
        val index = json.decodeFromString<ShosetsuRepositoryIndex>(indexText)
        val libraryChecksums = index.libraries.associate { it.name to it.hash }.filterValues { it.isNotBlank() }
        val libraryUrls = index.libraries.mapNotNull { library ->
            library.url?.takeIf { it.isNotBlank() }?.let { library.name to it }
        }.toMap()
        val saved = store.repositories().toMutableList().apply { if (baseUrl !in this) add(baseUrl) }
        store.setRepositories(saved)
        return index.scripts.filter { it.type.equals("LuaScript", ignoreCase = true) }.mapNotNull { script ->
            val fileName = script.fileName.trim().removeSuffix(".lua")
            if (!fileName.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) return@mapNotNull null
            val language = script.lang.trim()
            if (!language.matches(Regex("[A-Za-z0-9_-]{2,12}"))) return@mapNotNull null
            val relativeScript = "src/$language/$fileName.lua"
            NovelRepositoryEntry(
                id = "shosetsu-${script.id}",
                name = script.name,
                site = null,
                lang = language,
                version = script.version,
                url = URI(baseUrl).resolve(relativeScript).toString(),
                iconUrl = script.imageUrl.takeIf { it.isNotBlank() }?.let { URI(baseUrl).resolve(it).toString() },
                runtimeType = ShosetsuLuaHost.RUNTIME_TYPE,
                checksum = script.md5.takeIf { it.isNotBlank() },
                repositoryUrl = baseUrl,
                libraryChecksums = libraryChecksums,
                libraryUrls = libraryUrls,
            )
        }
    }

    private suspend fun loadIReaderRepository(inputUrl: String): List<NovelRepositoryEntry> = withContext(Dispatchers.IO) {
        val normalizedInput = normalizeHttpUrl(inputUrl)
        val isJavaScriptIndex = normalizedInput.contains("/js/js-index", ignoreCase = true)
        val indexUrl = when {
            isJavaScriptIndex -> normalizedInput
            normalizedInput.endsWith(".json", ignoreCase = true) -> normalizedInput
            else -> normalizedInput.trimEnd('/') + "/index.min.json"
        }
        val indexUri = URI(indexUrl)
        val repositoryRoot = if (isJavaScriptIndex) {
            indexUri.resolve("../").toString()
        } else {
            indexUri.resolve("./").toString()
        }
        val result = mutableListOf<NovelRepositoryEntry>()

        if (isJavaScriptIndex) {
            result += parseIReaderJavaScriptIndex(indexUrl, repositoryRoot)
        } else {
            val indexText = downloadText(indexUrl)
            val nativeSources = json.decodeFromString<List<IReaderNativeRepositorySource>>(indexText)
            require(nativeSources.isNotEmpty()) { "فهرس IReader الأصلي فارغ" }
            result += nativeSources.mapNotNull { source ->
                val pkg = source.pkg.trim()
                val apk = source.apk.trim()
                if (source.id <= 0L || source.name.isBlank() || pkg.isBlank() ||
                    !apk.matches(Regex("[A-Za-z0-9_. -]{1,180}\\.apk", RegexOption.IGNORE_CASE)) ||
                    !source.lang.matches(Regex("[A-Za-z0-9_-]{2,12}"))
                ) return@mapNotNull null
                if (!pkg.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))) return@mapNotNull null
                val iconName = apk.substringBeforeLast('.') + ".png"
                NovelRepositoryEntry(
                    id = "$IREADER_APK_ID_PREFIX${source.id}",
                    name = source.name,
                    site = null,
                    lang = source.lang,
                    version = source.version,
                    url = URI(repositoryRoot).resolve("apk/${Uri.encode(apk)}").toString(),
                    iconUrl = URI(repositoryRoot).resolve("icon/${Uri.encode(iconName)}").toString(),
                    runtimeType = IREADER_APK_RUNTIME_TYPE,
                    repositoryUrl = repositoryRoot,
                    sourceKey = pkg,
                    nsfw = source.nsfw,
                )
            }

            // The official repository publishes a separate JS index next to its APK index.
            // Load it independently so both official runtime formats remain discoverable.
            val jsIndexUrl = URI(repositoryRoot).resolve("js/js-index.min.json").toString()
            runCatching { parseIReaderJavaScriptIndex(jsIndexUrl, repositoryRoot) }
                .onSuccess(result::addAll)
        }

        val saved = store.repositories().toMutableList().apply {
            if (indexUrl !in this) add(indexUrl)
        }
        store.setRepositories(saved)
        result.distinctBy { it.id to it.url }
    }

    private suspend fun parseIReaderJavaScriptIndex(
        indexUrl: String,
        repositoryRoot: String,
    ): List<NovelRepositoryEntry> {
        val indexText = downloadText(indexUrl)
        val sources = json.decodeFromString<List<IReaderRepositorySource>>(indexText)
        require(sources.isNotEmpty()) { "فهرس IReader JavaScript فارغ" }
        val indexUri = URI(indexUrl)
        return sources.filter { it.file.endsWith(".js", true) || it.initFunction.isNotBlank() }.mapNotNull { source ->
            val sourceKey = iReaderRegistryId(source.pkg, source.name)
            if (sourceKey.isBlank() || source.id <= 0L) return@mapNotNull null
            val bundleUrl = indexUri.resolve(source.file.ifBlank { "sources-bundle.js" }).toString()
            NovelRepositoryEntry(
                id = "ireader-${source.id}",
                name = source.name,
                site = null,
                lang = source.lang,
                version = source.version,
                url = bundleUrl,
                iconUrl = source.iconUrl.takeIf { it.isNotBlank() },
                runtimeType = IREADER_RUNTIME_TYPE,
                repositoryUrl = repositoryRoot,
                sourceKey = sourceKey,
                initFunction = source.initFunction,
                nsfw = source.nsfw,
            )
        }
    }

    private fun iReaderRegistryId(pkg: String, name: String): String {
        val languages = setOf("en", "es", "ar", "fr", "id", "pt", "ru", "zh", "ja", "ko")
        return pkg.split('.').firstOrNull { part ->
            part.length > 2 && part.lowercase() !in languages && part.lowercase() != "ireader"
        }?.lowercase() ?: name.lowercase().filter { it.isLetterOrDigit() }
    }

    private suspend fun installIReaderApkSource(
        entry: NovelRepositoryEntry,
        repositoryUrl: String?,
    ): NovelSourceRuntime = withContext(Dispatchers.IO) {
        val packageName = entry.sourceKey?.trim().orEmpty()
        require(packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+"))) {
            "اسم حزمة IReader غير صالح في الفهرس"
        }
        val expectedSourceId = entry.id.removePrefix(IREADER_APK_ID_PREFIX).toLongOrNull()
            ?: error("معرّف مصدر IReader غير صالح")
        val apkUrl = normalizeHttpUrl(entry.url)
        val installedBefore = store.installed()
        val previousInstall = installedBefore.firstOrNull {
            it.runtimeType == IREADER_APK_RUNTIME_TYPE && it.metadata.id == "$IREADER_APK_ID_PREFIX$expectedSourceId"
        }
        val existingForUrl = installedBefore.firstOrNull {
            it.runtimeType == IREADER_APK_RUNTIME_TYPE && it.pluginUrl == apkUrl
        }
        var downloadedNewFile = false
        val apkFile = existingForUrl?.let { store.apkFile(it).takeIf { file -> file.isFile } } ?: run {
            val bytes = downloadIReaderApk(apkUrl)
            downloadedNewFile = true
            store.saveIReaderApk(apkUrl, bytes)
        }
        val metadataId = "$IREADER_APK_ID_PREFIX$expectedSourceId"
        val baseRecord = NovelInstalledPlugin(
            pluginUrl = apkUrl,
            metadata = NovelPluginInfo(
                id = metadataId,
                name = entry.name,
                version = entry.version,
                lang = entry.lang,
                iconUrl = entry.iconUrl,
                sourceKey = packageName,
                nsfw = entry.nsfw,
            ),
            repositoryUrl = repositoryUrl ?: entry.repositoryUrl,
            jsFile = "",
            runtimeType = IREADER_APK_RUNTIME_TYPE,
            apkFile = apkFile.name,
        )
        try {
            if (previousInstall != null && previousInstall.pluginUrl != apkUrl) {
                iReaderApkHost.forget(metadataId)
            }
            val sourceMetadata = iReaderApkHost.load(baseRecord, apkFile, packageName, expectedSourceId)
            val installedRecord = baseRecord.copy(
                metadata = baseRecord.metadata.copy(
                    name = sourceMetadata.name,
                    site = sourceMetadata.baseUrl.takeIf { it.isNotBlank() },
                    lang = sourceMetadata.lang,
                    version = sourceMetadata.versionName,
                    nsfw = sourceMetadata.nsfw,
                ),
            )
            val current = store.installed().toMutableList()
            current.removeAll { it.metadata.id == metadataId }
            current += installedRecord
            store.setInstalled(current)
            previousInstall?.takeIf { it.pluginUrl != apkUrl }?.let { previous ->
                if (current.none { it.pluginUrl == previous.pluginUrl }) store.deletePlugin(previous.pluginUrl)
            }
            NovelSourceRuntime(installedRecord)
        } catch (failure: Exception) {
            if (downloadedNewFile) apkFile.delete()
            if (previousInstall != null) {
                iReaderApkHost.forget(metadataId)
                val previousFile = store.apkFile(previousInstall)
                val previousId = previousInstall.metadata.id.removePrefix(IREADER_APK_ID_PREFIX).toLongOrNull()
                val previousPackage = previousInstall.metadata.sourceKey
                if (previousFile.isFile && previousId != null && !previousPackage.isNullOrBlank()) {
                    runCatching { iReaderApkHost.load(previousInstall, previousFile, previousPackage, previousId) }
                }
            } else {
                iReaderApkHost.forget(metadataId)
            }
            throw failure
        }
    }

    private fun downloadIReaderApk(url: String): ByteArray {
        val request = Request.Builder().url(url).get().build()
        return network.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("تعذر تنزيل إضافة IReader: HTTP ${response.code}")
            val body = response.body ?: error("استجابة APK فارغة")
            val expectedLength = body.contentLength()
            require(expectedLength <= IReaderApkSourceHost.MAX_APK_BYTES) { "حجم إضافة IReader يتجاوز الحد المسموح" }
            val bytes = body.byteStream().use { input ->
                ByteArrayOutputStream(if (expectedLength > 0L) expectedLength.coerceAtMost(1024L * 1024L).toInt() else 32 * 1024).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= IReaderApkSourceHost.MAX_APK_BYTES) {
                            "حجم إضافة IReader يتجاوز الحد المسموح"
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            }
            require(bytes.isNotEmpty()) { "ملف APK فارغ" }
            bytes
        }
    }

    private suspend fun installIReaderSource(
        entry: NovelRepositoryEntry,
        repositoryUrl: String?,
    ): NovelSourceRuntime = withContext(Dispatchers.IO) {
        require(!entry.sourceKey.isNullOrBlank()) { "معرّف مصدر IReader غير موجود في الفهرس" }
        val bundleUrl = normalizeHttpUrl(entry.url)
        val previousInstall = store.installed().firstOrNull {
            it.runtimeType == IREADER_RUNTIME_TYPE && it.metadata.id == entry.id
        }
        val existingBundle = previousInstall
            ?.takeIf { it.pluginUrl == bundleUrl && it.metadata.version == entry.version }
            ?.let { installed -> store.pluginFile(installed).takeIf { file -> file.isFile } }
        val bundleFile = existingBundle ?: run {
            val code = downloadText(bundleUrl)
            require(code.length >= 100_000 && code.contains("IReaderSources")) {
                "الملف الذي نزّله التطبيق ليس حزمة IReader JavaScript المتوقعة"
            }
            store.saveIReaderBundle(bundleUrl, code)
        }
        host.loadIReaderBundle(bundleUrl, bundleFile.readText(), entry.initFunction)
        val sourceInfo = host.iReaderSourceInfo(entry.sourceKey)
        val metadata = NovelPluginInfo(
            id = entry.id,
            name = entry.name,
            version = entry.version,
            site = sourceInfo["baseUrl"]?.toString()?.trim('"')?.takeIf { it.isNotBlank() && it != "null" } ?: entry.site,
            lang = entry.lang,
            iconUrl = entry.iconUrl,
            sourceKey = entry.sourceKey,
            initFunction = entry.initFunction,
        )
        val installed = store.installed().toMutableList()
        installed.removeAll { it.metadata.id == metadata.id }
        installed += NovelInstalledPlugin(
            pluginUrl = bundleUrl,
            metadata = metadata,
            repositoryUrl = repositoryUrl,
            jsFile = bundleFile.name,
            runtimeType = IREADER_RUNTIME_TYPE,
        )
        store.setInstalled(installed)
        NovelSourceRuntime(installed.last { it.metadata.id == metadata.id })
    }

    private suspend fun installShosetsuLua(
        entry: NovelRepositoryEntry,
        repositoryUrl: String?,
    ): NovelSourceRuntime = withContext(Dispatchers.IO) {
        val scriptUrl = normalizeHttpUrl(entry.url)
        val code = downloadText(scriptUrl)
        val headerText = Regex("(?m)^\\s*--\\s*(\\{[^\\r\\n]+})").find(code)?.groupValues?.get(1)
            ?: error("ملف Lua لا يحتوي ترويسة Shosetsu المعروفة")
        val header = json.decodeFromString<ShosetsuLuaHeader>(headerText)
        val expectedId = entry.id.removePrefix("shosetsu-").toLongOrNull()
        require(expectedId == null || expectedId == header.id) { "رقم الإضافة في الملف لا يطابق الفهرس" }
        require(entry.version.isNullOrBlank() || entry.version == header.version) { "إصدار الإضافة لا يطابق الفهرس" }
        val baseUrl = repositoryUrl?.let { value ->
            val clean = normalizeHttpUrl(value)
            if (clean.endsWith("/")) clean else "$clean/"
        } ?: run {
            val marker = "/src/"
            val position = scriptUrl.indexOf(marker)
            require(position > 0) { "تعذر تحديد جذر مستودع Shosetsu" }
            scriptUrl.substring(0, position + 1)
        }
        val expectedMd5 = entry.checksum
        if (!expectedMd5.isNullOrBlank()) {
            verifyShosetsuHash(code, expectedMd5, "ملف Lua")
        }
        val downloadedLibraries = mutableSetOf<String>()
        suspend fun fetchLibrary(name: String, depth: Int) {
            require(depth <= 8) { "تجاوزت تبعيات مكتبات Lua الحد المسموح" }
            val cleanName = name.trim().replace(Regex("[<>=].*$"), "")
            require(cleanName.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) { "اسم مكتبة Lua غير صالح" }
            if (!downloadedLibraries.add(cleanName)) return
            val libraryUrl = entry.libraryUrls[cleanName]?.let { URI(baseUrl).resolve(it).toString() }
                ?: URI(baseUrl).resolve("lib/$cleanName.lua").toString()
            val libraryCode = downloadText(libraryUrl)
            entry.libraryChecksums[cleanName]?.takeIf { it.isNotBlank() }?.let {
                verifyShosetsuHash(libraryCode, it, "مكتبة Lua: $cleanName")
            }
            store.saveLuaLibrary(scriptUrl, cleanName, libraryCode)
            val nestedHeader = Regex("(?m)^\\s*--\\s*(\\{[^\\r\\n]+})").find(libraryCode)?.groupValues?.get(1)
            if (nestedHeader != null) {
                val nested = runCatching { json.decodeFromString<ShosetsuLuaHeader>(nestedHeader) }.getOrNull()
                for (dependency in nested?.dependencies.orEmpty()) {
                    fetchLibrary(dependency, depth + 1)
                }
            }
        }
        try {
            for (dependency in header.dependencies) {
                fetchLibrary(dependency, 0)
            }
        } catch (failure: Exception) {
            store.deletePlugin(scriptUrl)
            throw failure
        }

        val metadata = NovelPluginInfo(
            id = "shosetsu-${header.id}",
            name = entry.name,
            version = header.version,
            lang = entry.lang,
            iconUrl = entry.iconUrl,
        )
        val file = store.saveLuaPlugin(scriptUrl, code)
        val installed = NovelInstalledPlugin(
            pluginUrl = scriptUrl,
            metadata = metadata,
            repositoryUrl = baseUrl,
            jsFile = file.name,
            runtimeType = ShosetsuLuaHost.RUNTIME_TYPE,
        )
        try {
            val loadedMetadata = luaHost.load(installed)
            val persisted = installed.copy(metadata = loadedMetadata)
            val current = store.installed().toMutableList()
            current.removeAll { it.metadata.id == loadedMetadata.id }
            current += persisted
            store.setInstalled(current)
            NovelSourceRuntime(persisted)
        } catch (failure: Exception) {
            store.deletePlugin(scriptUrl)
            throw failure
        }
    }

    private fun verifyShosetsuHash(content: String, expected: String, label: String) {
        val algorithm = if (expected.length == 64) "SHA-256" else "MD5"
        val actual = MessageDigest.getInstance(algorithm).digest(content.toByteArray())
            .joinToString("") { "%02x".format(it) }
        require(actual.equals(expected, ignoreCase = true)) { "فشل التحقق من بصمة $label ($algorithm)" }
    }

    private fun downloadText(url: String): String {
        val request = Request.Builder().url(url).get().build()
        return network.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("تعذر تنزيل ملف Shosetsu: HTTP ${response.code}")
            val body = response.body.string()
            require(body.length <= 15_000_000) { "ملف Shosetsu أكبر من الحد المسموح" }
            body
        }
    }

    suspend fun loadRepository(url: String): List<NovelRepositoryEntry> = withContext(Dispatchers.IO) {
        val normalized = normalizeHttpUrl(url)
        NovelExternalRepositoryCatalog.findByUrl(normalized)?.let { externalRepository ->
            if (externalRepository.id == "shosetsu") return@withContext loadShosetsuRepository(normalized)
            if (externalRepository.id == "novelsourcery") {
                activateNovelSourceryRepository().getOrThrow()
                return@withContext emptyList()
            }
            if (externalRepository.id == "ireader") return@withContext loadIReaderRepository(normalized)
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
        val shosetsuUrl = NovelExternalRepositoryCatalog.entries.first { it.id == "shosetsu" }.url
        val iReaderIndexUrl = NovelExternalRepositoryCatalog.entries.first { it.id == "ireader" }.url
        val repositoryUrls = (DEFAULT_REPOSITORY_URLS + shosetsuUrl + iReaderIndexUrl + store.repositories()).distinct()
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

    suspend fun install(entry: NovelRepositoryEntry, repositoryUrl: String? = null): NovelSourceRuntime = when (entry.runtimeType) {
        ShosetsuLuaHost.RUNTIME_TYPE -> installShosetsuLua(entry, repositoryUrl ?: entry.repositoryUrl)
        IREADER_RUNTIME_TYPE -> installIReaderSource(entry, repositoryUrl ?: entry.repositoryUrl)
        IREADER_APK_RUNTIME_TYPE -> installIReaderApkSource(entry, repositoryUrl ?: entry.repositoryUrl)
        else -> installFromUrl(entry.url, entry, repositoryUrl)
    }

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
                    val isLegacyFreeKol = current.metadata.id == "freekolnovel" &&
                        current.pluginUrl != source.manifest.url &&
                        Uri.parse(current.metadata.site.orEmpty()).host.equals("free.kolnovel.com", ignoreCase = true)
                    if (shouldRefreshBundledPlugin(current.pluginUrl, source.manifest.url, existingCode, code) || isLegacyFreeKol) {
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
            if (item.runtimeType != "lnreader-js") return@forEach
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
        installed.filter { it.runtimeType == IREADER_RUNTIME_TYPE }
            .forEach { item ->
                val file = store.pluginFile(item)
                if (file.isFile) {
                    runCatching {
                        host.loadIReaderBundle(item.pluginUrl, file.readText(), item.metadata.initFunction)
                    }
                }
            }
        iReaderApkHost.ensureLoaded(installed.filter { it.runtimeType == IREADER_APK_RUNTIME_TYPE })
        luaHost.ensureLoaded(installed.filter { it.runtimeType == ShosetsuLuaHost.RUNTIME_TYPE })
    }

    suspend fun popular(sourceId: String, page: Int = 1, filters: kotlinx.serialization.json.JsonObject? = null): List<NovelItem> {
        if (isShosetsuLua(sourceId)) return luaHost.popular(sourceId, page)
        if (isIReaderApk(sourceId)) return iReaderApkHost.popular(sourceId, page)
        if (isIReader(sourceId)) return iReaderList(sourceId, page)
        val source = findNativeNovelSource(sourceId) ?: return host.popular(sourceId, page, filters)
        return source.getPopularManga(page).mangas.map { it.toNovelItem(source) }
    }

    suspend fun latest(sourceId: String, page: Int = 1): List<NovelItem> {
        if (isShosetsuLua(sourceId)) return luaHost.latest(sourceId, page)
        if (isIReaderApk(sourceId)) return iReaderApkHost.latest(sourceId, page)
        if (isIReader(sourceId)) {
            val item = store.installed().firstOrNull { it.metadata.id == sourceId } ?: error("مصدر IReader غير مثبت")
            return host.iReaderLatest(item.metadata.sourceKey ?: error("IReader source key missing"), page)
                .map { it.copy(sourceId = sourceId, sourceName = item.metadata.name) }
        }
        val source = findNativeNovelSource(sourceId) ?: return host.latest(sourceId, page)
        check(source.supportsLatest) { "المصدر ${source.name} لا يوفّر قائمة أحدث الروايات." }
        return source.getLatestUpdates(page).mangas.map { it.toNovelItem(source) }
    }

    suspend fun search(sourceId: String, query: String, page: Int = 1): List<NovelItem> {
        if (isShosetsuLua(sourceId)) return luaHost.search(sourceId, query, page)
        if (isIReaderApk(sourceId)) return iReaderApkHost.search(sourceId, query, page)
        if (isIReader(sourceId)) return iReaderList(sourceId, page, query)
        val source = findNativeNovelSource(sourceId) ?: return host.search(sourceId, query, page)
        return source.getSearchManga(page, query, source.getFilterList()).mangas.map { it.toNovelItem(source) }
    }

    suspend fun details(sourceId: String, path: String): NovelDetails {
        if (isShosetsuLua(sourceId)) return luaHost.details(sourceId, path)
        if (isIReaderApk(sourceId)) return iReaderApkHost.details(sourceId, path)
        if (isIReader(sourceId)) {
            val item = store.installed().first { it.metadata.id == sourceId }
            return host.iReaderDetails(item.metadata.sourceKey ?: error("IReader source key missing"), path)
        }
        val source = findNativeNovelSource(sourceId) ?: return host.details(sourceId, path)
        val manga = SManga.create().apply {
            url = path
            title = path.substringAfterLast('/').ifBlank { source.name }
        }
        val update = source.getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = true)
        val item = update.manga
        return NovelDetails(
            path = item.url,
            name = item.title,
            cover = item.thumbnail_url,
            genres = item.genre,
            summary = item.description,
            author = item.author,
            artist = item.artist,
            status = item.status.toNovelStatusLabel(),
            chapters = update.chapters.map { chapter ->
                NovelChapter(
                    name = chapter.name,
                    path = chapter.url,
                    releaseTime = chapter.date_upload.takeIf { it > 0L }?.let(::formatNovelDate),
                    chapterNumber = chapter.chapter_number.toDouble().takeIf { it.isFinite() && it >= 0.0 },
                )
            },
        )
    }

    suspend fun chapter(sourceId: String, path: String): String {
        if (isShosetsuLua(sourceId)) return luaHost.chapter(sourceId, path)
        if (isIReaderApk(sourceId)) return iReaderApkHost.chapter(sourceId, path)
        if (isIReader(sourceId)) {
            val item = store.installed().first { it.metadata.id == sourceId }
            return host.iReaderChapter(item.metadata.sourceKey ?: error("IReader source key missing"), path)
        }
        val source = findNativeNovelSource(sourceId) ?: return host.chapter(sourceId, path)
        val chapter = SChapter.create().apply {
            url = path
            name = path.substringAfterLast('/').ifBlank { path }
        }
        val page = source.getPageList(chapter).firstOrNull()
            ?: error("لم يُرجع المصدر صفحة نصية لهذا الفصل: ${source.name}")
        return source.fetchPageText(page)
    }

    private fun isShosetsuLua(sourceId: String): Boolean =
        store.installed().any { it.metadata.id == sourceId && it.runtimeType == ShosetsuLuaHost.RUNTIME_TYPE }

    private fun isIReaderApk(sourceId: String): Boolean =
        store.installed().any { it.metadata.id == sourceId && it.runtimeType == IREADER_APK_RUNTIME_TYPE }

    private fun isIReader(sourceId: String): Boolean =
        store.installed().any { it.metadata.id == sourceId && it.runtimeType == IREADER_RUNTIME_TYPE }

    private suspend fun iReaderList(sourceId: String, page: Int, query: String? = null): List<NovelItem> {
        val item = store.installed().firstOrNull { it.metadata.id == sourceId && it.runtimeType == IREADER_RUNTIME_TYPE }
            ?: error("مصدر IReader غير مثبت")
        val key = item.metadata.sourceKey ?: error("معرّف مصدر IReader مفقود")
        return host.iReaderList(key, page, query).map { it.copy(sourceId = sourceId, sourceName = item.metadata.name) }
    }

    private fun findNativeNovelSource(sourceId: String): Source? =
        loadedNativeExtensions
            .asSequence()
            .flatMap { it.sources.asSequence() }
            .firstOrNull { it.id.toString() == sourceId && it.isNovelSource }

    private fun Source.toNativeNovelRuntime(extension: Extension.Loaded): NovelSourceRuntime {
        val metadata = NovelPluginInfo(
            id = id.toString(),
            name = name,
            version = extension.versionName,
            site = (this as? HttpSource)?.getHomeUrl(),
            lang = lang,
        )
        return NovelSourceRuntime(
            installed = NovelInstalledPlugin(
                pluginUrl = "apk-extension://${extension.pkgName}/$id",
                metadata = metadata,
                repositoryUrl = extension.store?.indexUrl,
                jsFile = "",
            ),
            nativeSource = this,
            nativePackageName = extension.pkgName,
        )
    }

    private fun SManga.toNovelItem(source: Source): NovelItem = NovelItem(
        name = title,
        path = url,
        cover = thumbnail_url,
        sourceId = source.id.toString(),
        sourceName = source.name,
        genres = getGenres()?.let { values -> JsonArray(values.map { JsonPrimitive(it) }) },
    )

    fun close() {
        host.close()
        iReaderApkHost.close()
    }

    private fun Int.toNovelStatusLabel(): String = when (this) {
        SManga.ONGOING -> "مستمرة"
        SManga.COMPLETED, SManga.PUBLISHING_FINISHED -> "مكتملة"
        SManga.LICENSED -> "مرخّصة"
        SManga.CANCELLED -> "ملغاة"
        SManga.ON_HIATUS -> "متوقفة مؤقتًا"
        else -> "غير معروف"
    }

    private fun formatNovelDate(timestamp: Long): String {
        val millis = if (timestamp in 1L..9_999_999_999L) timestamp * 1000L else timestamp
        return java.text.DateFormat.getDateTimeInstance().format(java.util.Date(millis))
    }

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

@Serializable
private data class IReaderNativeRepositorySource(
    val pkg: String = "",
    val apk: String = "",
    val name: String = "",
    val id: Long = 0L,
    val lang: String = "",
    val code: Int = 0,
    val version: String = "",
    val description: String = "",
    val nsfw: Boolean = false,
    val sourceDir: String = "",
    val assetsDir: String = "",
)

@Serializable
private data class IReaderRepositorySource(
    val pkg: String = "",
    val name: String = "",
    val id: Long = 0L,
    val lang: String = "",
    val code: Int = 0,
    val version: String = "",
    val description: String = "",
    val nsfw: Boolean = false,
    val file: String = "sources-bundle.js",
    val initFunction: String = "",
    val iconUrl: String = "",
)

@Serializable
private data class ShosetsuRepositoryIndex(
    val scripts: List<ShosetsuScript> = emptyList(),
    val libraries: List<ShosetsuLibrary> = emptyList(),
)

@Serializable
private data class ShosetsuScript(
    val name: String,
    val fileName: String,
    val imageURL: String = "",
    val id: Long,
    val lang: String,
    val ver: String,
    val libVer: String = "1.0.0",
    val md5: String = "",
    val type: String = "LuaScript",
) {
    val imageUrl: String get() = imageURL
    val version: String get() = ver
}

@Serializable
private data class ShosetsuLibrary(
    val name: String,
    val ver: String = "",
    val url: String? = null,
    val hash: String = "",
)

@Serializable
private data class ShosetsuLuaHeader(
    val id: Long = -1L,
    val ver: String = "1.0.0",
    val libVer: String = "1.0.0",
    val author: String = "",
    val repo: String = "",
    val dep: List<String> = emptyList(),
) {
    val version: String get() = ver
    val dependencies: List<String> get() = dep
}
}

internal const val IREADER_RUNTIME_TYPE = "ireader-js"
