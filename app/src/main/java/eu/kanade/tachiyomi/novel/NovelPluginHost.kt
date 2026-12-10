@file:Suppress("ktlint:standard:no-wildcard-imports")

package eu.kanade.tachiyomi.novel

import okhttp3.HttpUrl.Companion.toHttpUrl
import android.content.Context
import android.util.Base64
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.*
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class NovelPluginHost(
    context: Context,
    private val store: NovelPluginStore = NovelPluginStore(context.applicationContext),
    networkHelper: NetworkHelper = Injekt.get(),
) {
    private val appContext = context.applicationContext
    private val client = networkHelper.client
    private val deviceUserAgent = runCatching {
        android.webkit.WebSettings.getDefaultUserAgent(appContext)
    }.getOrDefault("")

    private val engineExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "MSL-NovelJS") }
    private val engineDispatcher: CoroutineDispatcher = engineExecutor.asCoroutineDispatcher()
    private val mutex = Mutex()
    private var quickJs: QuickJs? = null
    private val pluginIdsByUrl = ConcurrentHashMap<String, String>()
    private val storage = ConcurrentHashMap<String, String>()
    private val loadedIReaderBundles = ConcurrentHashMap.newKeySet<String>()
    private val loadedIReaderInitializers = ConcurrentHashMap.newKeySet<String>()

    private fun loadStorage(pluginId: String, key: String): String? = synchronized(storage) {
        storage["$pluginId::$key"]
    }

    private fun setStorage(pluginId: String, key: String, value: String?) = synchronized(storage) {
        val full = "$pluginId::$key"
        if (value == null) {
            storage.remove(full)
        } else {
            storage[full] = value
        }
    }

    private fun asset(path: String): String =
        appContext.assets.open(path).bufferedReader().use { it.readText() }

    private suspend fun engine(): QuickJs {
        quickJs?.let { return it }
        val q = QuickJs.create(engineDispatcher)
        q.function("__lnLog") { args -> null }
        q.function("__lnGetStorage") { args ->
            loadStorage(args.getOrNull(0) as? String ?: "", args.getOrNull(1) as? String ?: "")
        }
        q.function("__lnSetStorage") { args ->
            setStorage(
                args.getOrNull(0) as? String ?: "",
                args.getOrNull(1) as? String ?: "",
                args.getOrNull(2) as? String,
            )
            null
        }
        q.asyncFunction("__lnDelay") { args ->
            delay(((args.getOrNull(0) as? Number)?.toLong() ?: 0L).coerceIn(0L, 30_000L))
            null
        }
        q.asyncFunction("__lnFetch") { args ->
            withContext(Dispatchers.IO) {
                runFetch(
                    args.getOrNull(0) as? String ?: "",
                    args.getOrNull(1) as? String ?: "{}",
                )
            }
        }
        q.asyncFunction("__ireaderFetch") { args ->
            withContext(Dispatchers.IO) {
                runFetch(
                    args.getOrNull(0) as? String ?: "",
                    args.getOrNull(1) as? String ?: "{\"binary\":true}",
                )
            }
        }
        q.evaluate<Any?>("(function(){globalThis.self=globalThis;globalThis.window=globalThis;})()")
        q.evaluate<Any?>(asset("lnhost/vendor/dayjs.min.js"))
        q.evaluate<Any?>(asset("lnhost/vendor/htmlparser2.min.js"))
        q.evaluate<Any?>(asset("lnhost/vendor/cheerio.min.js"))
        q.evaluate<Any?>(asset("lnhost/vendor/protobuf.min.js"))
        q.evaluate<Any?>(asset("lnhost/vendor/noble-ciphers.min.js"))
        q.evaluate<Any?>(asset("lnhost/headless.js"))
        q.evaluate<Any?>(asset("lnhost/request-bridge.js"))
        q.evaluate<Any?>(IReaderFetchPolyfill)
        quickJs = q
        return q
    }

    suspend fun loadPlugin(meta: NovelRepositoryEntry, code: String): NovelPluginInfo = withTimeout(30_000L) {
        mutex.withLock {
            val q = engine()
            val jsonResult = q.evaluate<String>(
                "JSON.stringify(globalThis.__lnLoadPlugin(" +
                    "${jsString(
                        meta.id,
                    )},${jsString(code)},${jsString(meta.iconUrl ?: "")},${jsString(meta.lang ?: "")}" +
                    "))",
            )
            val info = JSON.decodeFromString<NovelPluginInfo>(jsonResult)
            pluginIdsByUrl[meta.url] = info.id
            info
        }
    }

    suspend fun popular(pluginId: String, page: Int, filters: JsonObject? = null): List<NovelItem> = call(
        pluginId,
        "popularNovels",
        listOf(
            JsonPrimitive(page),
            buildJsonObject {
                put("showLatestNovels", false)
                if (filters != null) put("filters", filters)
            },
        ),
    ) { raw -> JSON.decodeFromJsonElement(ListSerializer(NovelItem.serializer()), raw) }

    suspend fun latest(pluginId: String, page: Int): List<NovelItem> = call(
        pluginId,
        "popularNovels",
        listOf(
            JsonPrimitive(page),
            buildJsonObject {
                put("showLatestNovels", true)
            },
        ),
    ) { raw -> JSON.decodeFromJsonElement(ListSerializer(NovelItem.serializer()), raw) }

    suspend fun search(pluginId: String, query: String, page: Int): List<NovelItem> =
        call(pluginId, "searchNovels", listOf(JsonPrimitive(query), JsonPrimitive(page))) { raw ->
            JSON.decodeFromJsonElement(ListSerializer(NovelItem.serializer()), raw)
        }

    suspend fun details(pluginId: String, path: String): NovelDetails =
        call(pluginId, "parseNovel", listOf(JsonPrimitive(path))) { raw ->
            JSON.decodeFromJsonElement(NovelDetails.serializer(), raw)
        }

    suspend fun chapter(pluginId: String, path: String): String =
        call(pluginId, "parseChapter", listOf(JsonPrimitive(path))) { raw -> raw.jsonPrimitive.contentOrNull.orEmpty() }

    /** Loads an IReader JS bundle and executes this catalogue's indexed initFunction. */
    suspend fun loadIReaderBundle(
        bundleUrl: String,
        code: String,
        initFunction: String = "",
    ): List<String> = withTimeout(60_000L) {
        mutex.withLock {
            val q = engine()
            if (loadedIReaderBundles.add(bundleUrl)) {
                try {
                    q.evaluate<Any?>(code)
                    q.evaluate<Any?>(IReaderRegistryBridge)
                } catch (failure: Exception) {
                    loadedIReaderBundles.remove(bundleUrl)
                    throw failure
                }
            }
            if (initFunction.isNotBlank()) {
                val initKey = "$bundleUrl::$initFunction"
                if (loadedIReaderInitializers.add(initKey)) {
                    try {
                        q.evaluate<Any?>(iReaderInitFunctionScript(initFunction))
                    } catch (failure: Exception) {
                        loadedIReaderInitializers.remove(initKey)
                        throw failure
                    }
                }
            }
            val ids = q.evaluate<String>(
                "JSON.stringify(globalThis.__mslIReaderSourceIds ? globalThis.__mslIReaderSourceIds() : [])",
            )
            JSON.decodeFromString<List<String>>(ids)
        }
    }

    suspend fun iReaderSourceInfo(sourceKey: String): JsonObject = iReaderCall(
        sourceKey,
        "__info",
        emptyList(),
    ).jsonObject

    suspend fun iReaderList(sourceKey: String, page: Int, query: String? = null): List<NovelItem> {
        val pageNumber = page.coerceAtLeast(1)
        val raw = if (query.isNullOrBlank()) {
            iReaderCallRaw(sourceKey, "__popular", "[$pageNumber]")
        } else {
            iReaderCallRaw(sourceKey, "__search", "[${jsString(query)},$pageNumber]")
        }
        return decodeIReaderItems(raw, sourceKey)
    }

    suspend fun iReaderLatest(sourceKey: String, page: Int): List<NovelItem> {
        val raw = iReaderCallRaw(sourceKey, "__latest", "[${page.coerceAtLeast(1)}]")
        return decodeIReaderItems(raw, sourceKey)
    }

    private fun decodeIReaderItems(raw: JsonElement, sourceKey: String): List<NovelItem> {
        val items = when (raw) {
            is JsonArray -> raw
            is JsonObject -> sequenceOf("mangas", "items", "results", "data", "list")
                .mapNotNull { raw[it] as? JsonArray }.firstOrNull() ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return items.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.stringAny("title", "name", "mangaName", "bookName") ?: return@mapNotNull null
            val path = obj.stringAny("key", "url", "path", "link", "id") ?: return@mapNotNull null
            NovelItem(
                name = name,
                path = path,
                cover = obj.stringAny("cover", "coverUrl", "thumbnail", "thumbnailUrl", "image", "imageUrl"),
                sourceId = sourceKey,
            )
        }
    }

    suspend fun iReaderDetails(sourceKey: String, path: String): NovelDetails {
        val seed = buildJsonObject {
            put("key", path)
            put("url", path)
            put("title", path.substringAfterLast('/').ifBlank { path })
        }
        val raw = iReaderCallRaw(sourceKey, "getMangaDetails", "[${seed},[]]")
        val obj = raw as? JsonObject ?: error("أعاد مصدر IReader تفاصيل غير صالحة")
        val manga = JSON.encodeToString(JsonElement.serializer(), obj)
        val chaptersRaw = iReaderCallRaw(sourceKey, "getChapterList", "[$manga,[]]")
        val chaptersArray = when (chaptersRaw) {
            is JsonArray -> chaptersRaw
            is JsonObject -> chaptersRaw["chapters"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        val chapters = chaptersArray.mapNotNull { item ->
            val chapter = item as? JsonObject ?: return@mapNotNull null
            val name = chapter.stringAny("name", "title", "chapterName") ?: return@mapNotNull null
            val key = chapter.stringAny("key", "url", "path", "link", "id") ?: return@mapNotNull null
            NovelChapter(
                name = name,
                path = key,
                chapterNumber = chapter.doubleAny("number", "chapterNumber", "index"),
                releaseTime = chapter.stringAny("date", "releaseTime", "uploadDate"),
            )
        }
        return NovelDetails(
            path = obj.stringAny("key", "url", "path") ?: path,
            name = obj.stringAny("title", "name", "mangaName"),
            cover = obj.stringAny("cover", "coverUrl", "thumbnail", "image", "imageUrl"),
            genres = obj.stringListAny("genres", "genre", "tags"),
            summary = obj.stringAny("description", "summary", "synopsis"),
            author = obj.stringAny("author", "authors"),
            artist = obj.stringAny("artist", "illustrator"),
            status = obj.stringAny("status", "publicationStatus"),
            chapters = chapters,
        )
    }

    suspend fun iReaderChapter(sourceKey: String, path: String): String {
        val chapter = buildJsonObject {
            put("key", path)
            put("url", path)
            put("name", path.substringAfterLast('/').ifBlank { path })
        }
        val raw = iReaderCallRaw(sourceKey, "getPageList", "[$chapter,[]]")
        val directContent = when (raw) {
            is JsonPrimitive -> raw.content.takeIf { it.isNotBlank() }
            is JsonObject -> raw.stringAny("content", "text", "html", "body", "textContent")
            else -> null
        }
        if (!directContent.isNullOrBlank()) return directContent
        val pages = when (raw) {
            is JsonArray -> raw
            is JsonObject -> raw["pages"] as? JsonArray ?: raw["content"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        val inlineText = pages.mapNotNull { page ->
            when (page) {
                is JsonPrimitive -> page.content.takeIf { it.isNotBlank() }
                is JsonObject -> page.stringAny("content", "text", "html", "body", "textContent")
                else -> null
            }
        }
        if (inlineText.isNotEmpty()) return inlineText.joinToString("\n\n")
        val urls = pages.mapNotNull { (it as? JsonObject)?.stringAny("url", "src", "link") }
        if (urls.isNotEmpty()) {
            return withContext(Dispatchers.IO) {
                urls.joinToString("\n") { url ->
                    val request = Request.Builder().url(url).get().build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("تعذر تحميل صفحة من الفصل: HTTP ${response.code}")
                        org.jsoup.Jsoup.parse(response.body.string()).body().html()
                    }
                }
            }
        }
        error("لم يُرجع مصدر IReader محتوى نصيًا لهذا الفصل")
    }

    private suspend fun iReaderCall(sourceKey: String, method: String, args: List<JsonElement>): JsonElement {
        val argsJson = JSON.encodeToString(ListSerializer(JsonElement.serializer()), args)
        return iReaderCallRaw(sourceKey, method, argsJson)
    }

    private suspend fun iReaderCallRaw(sourceKey: String, method: String, argsJson: String): JsonElement =
        withTimeout(180_000L) {
            mutex.withLock {
                val q = engine()
                val requestId = UUID.randomUUID().toString()
                try {
                    q.evaluate<Any?>(
                        "globalThis.__mslIReaderBegin(${jsString(requestId)},${jsString(sourceKey)},${jsString(method)},${jsString(argsJson)});",
                    )
                    var completed: JsonElement? = null
                    for (attempt in 0 until 1800) {
                        val state = q.evaluate<String>("globalThis.__mslIReaderState(${jsString(requestId)})")
                        if (state != "__pending__") {
                            val result = JSON.decodeFromString<NovelCallResult>(state)
                            if (!result.ok) error(result.error ?: "IReader $method failed")
                            completed = result.value ?: JsonNull
                            break
                        }
                        delay(100)
                    }
                    completed ?: error("انتهت مهلة تنفيذ إضافة IReader")
                } finally {
                    withContext(NonCancellable) {
                        runCatching { q.evaluate<Any?>("globalThis.__mslIReaderForget(${jsString(requestId)});") }
                    }
                }
            }
        }

    private suspend fun <T> call(
        pluginId: String,
        method: String,
        args: List<JsonElement>,
        decode: (JsonElement) -> T,
    ): T = withTimeout(180_000L) {
        mutex.withLock {
            val q = engine()
            val argsJson = JSON.encodeToString(ListSerializer(JsonElement.serializer()), args)
            val requestId = UUID.randomUUID().toString()
            try {
                q.evaluate<Any?>(
                    "globalThis.__lnBeginRequest(${jsString(requestId)},${jsString(pluginId)},${jsString(method)},${jsString(argsJson)});",
                )
                waitForPending(q, requestId)
                val resultJson = q.evaluate<String>("globalThis.__lnGetRequestState(${jsString(requestId)})")
                val result = JSON.decodeFromString<NovelCallResult>(resultJson)
                if (!result.ok) error(result.error ?: "$method failed")
                decode(result.value ?: JsonNull)
            } finally {
                withContext(NonCancellable) {
                    runCatching { q.evaluate<Any?>("globalThis.__lnForgetRequest(${jsString(requestId)});") }
                }
            }
        }
    }

    private suspend fun waitForPending(q: QuickJs, requestId: String) {
        repeat(1800) {
            val state = q.evaluate<String>("globalThis.__lnGetRequestState(${jsString(requestId)})")
            if (state != "__pending__") return
            delay(100)
        }
        error("Plugin request timed out")
    }

    private fun jsString(value: String): String = JSON.encodeToString(String.serializer(), value)

    private fun runFetch(url: String, optsJson: String): String {
        return try {
            val opts = JSON.decodeFromString<NovelFetchOptions>(optsJson)
            val redirectClient = client.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

            var currentUrl = url.toHttpUrl()
            var currentMethod = opts.method?.uppercase() ?: "GET"
            var dropBody = currentMethod == "GET" || currentMethod == "HEAD"

            val requestHeaders = LinkedHashMap<String, String>()
            opts.headers?.forEach { (key, value) -> requestHeaders[key] = value }

            if (requestHeaders.keys.none { it.equals("User-Agent", true) } &&
                deviceUserAgent.isNotBlank()
            ) {
                requestHeaders["User-Agent"] = deviceUserAgent
            }

            val visited = linkedSetOf<String>()
            var redirects = 0
            var finalResponse: okhttp3.Response? = null

            while (finalResponse == null) {
                if (!visited.add(currentUrl.toString())) {
                    error("Redirect loop detected")
                }

                val request = Request.Builder().url(currentUrl).apply {
                    requestHeaders.forEach { (key, value) -> header(key, value) }

                    val body = when {
                        dropBody -> null
                        opts.bodyBase64 != null ->
                            Base64.decode(opts.bodyBase64, Base64.NO_WRAP).toRequestBody()
                        opts.multipart != null ->
                            MultipartBody.Builder().setType(MultipartBody.FORM).apply {
                                opts.multipart.forEach { pair ->
                                    addFormDataPart(
                                        pair.getOrElse(0) { "" },
                                        pair.getOrElse(1) { "" },
                                    )
                                }
                            }.build()
                        opts.body != null -> opts.body.toRequestBody()
                        currentMethod in setOf("POST", "PUT", "PATCH") ->
                            ByteArray(0).toRequestBody()
                        else -> null
                    }

                    method(currentMethod, body)
                }.build()

                val response = redirectClient.newCall(request).execute()
                val location = response.header("Location")
                val nextUrl = if (
                    response.code in setOf(301, 302, 303, 307, 308) &&
                    !location.isNullOrBlank()
                ) {
                    currentUrl.resolve(location!!)
                } else {
                    null
                }

                if (nextUrl == null) {
                    finalResponse = response
                } else {
                    val statusCode = response.code
                    response.close()

                    redirects++
                    if (redirects > 10) {
                        error("Too many redirects (limit: 10)")
                    }

                    if (nextUrl.toString() in visited) {
                        error("Redirect loop detected")
                    }

                    if (!nextUrl.host.equals(currentUrl.host, ignoreCase = true)) {
                        requestHeaders.keys.removeAll {
                            it.equals("Authorization", true) ||
                                it.equals("Cookie", true)
                        }
                    }

                    if (statusCode == 303 ||
                        ((statusCode == 301 || statusCode == 302) &&
                            currentMethod == "POST")
                    ) {
                        currentMethod = "GET"
                        dropBody = true
                    }

                    currentUrl = nextUrl
                }
            }

            val responseToProcess = finalResponse
                ?: error("Network request did not produce a response")

            responseToProcess.use { response ->
                val responseBytes = response.body.bytes()
                val binary = opts.binary == true
                val bodyText = if (binary) "" else responseBytes.toString(Charsets.UTF_8)

                val captchaLikely =
                    response.code == 403 ||
                    response.code == 429 ||
                    (!binary && Regex(
                        "captcha|verify you are human|checking your browser|" +
                            "just a moment|cf-chl-|challenge-platform|cloudflare ray id",
                        RegexOption.IGNORE_CASE,
                    ).containsMatchIn(bodyText.take(120_000)))

                val headers = buildJsonObject {
                    response.headers.names().forEach { name ->
                        put(name.lowercase(), response.header(name).orEmpty())
                    }
                    if (captchaLikely) {
                        put("x-msl-access-note", "captcha_or_access_block")
                    }
                }

                buildJsonObject {
                    put("status", response.code)
                    put(
                        "statusText",
                        if (captchaLikely) {
                            "Access challenge or blocking detected"
                        } else {
                            response.message
                        },
                    )
                    put("url", response.request.url.toString())
                    put("body", bodyText)
                    put(
                        "bodyBase64",
                        if (binary) {
                            JsonPrimitive(
                                Base64.encodeToString(responseBytes, Base64.NO_WRAP),
                            )
                        } else {
                            JsonNull
                        },
                    )
                    put("headers", headers)
                }.toString()
            }
        } catch (t: Exception) {
            buildJsonObject {
                put("status", 0)
                put("statusText", t.message ?: t.javaClass.simpleName)
                put("url", url)
                put("body", "")
                put("bodyBase64", JsonNull)
                put("headers", buildJsonObject {})
                put("error", t.message ?: t.javaClass.simpleName)
            }.toString()
        }
    }

    fun close() {
        quickJs?.close()
        quickJs = null
        loadedIReaderBundles.clear()
        loadedIReaderInitializers.clear()
        engineExecutor.shutdownNow()
    }

    private fun iReaderInitFunctionScript(initFunction: String): String = """
        (function() {
            var root = (typeof IReaderSources !== 'undefined') ? IReaderSources : null;
            if (root && root.SourceRegistry) {
                globalThis.SourceRegistry = root.SourceRegistry;
                if (typeof root.getHttpClient === 'function') globalThis.getHttpClient = root.getHttpClient;
                if (typeof root.parseHtml === 'function') globalThis.parseHtml = root.parseHtml;
                if (root.ireader) globalThis.ireader = root.ireader;
            }
            var registry = globalThis.SourceRegistry;
            if (registry && !registry.__ireaderWrapped && typeof registry.register === 'function') {
                var real = registry.register.bind(registry);
                registry.register = function(id, name, lang, factory) {
                    if (typeof name === 'function' && typeof factory === 'undefined') {
                        return real(id, id, 'en', name);
                    }
                    return real(id, name, lang, factory);
                };
                registry.__ireaderWrapped = true;
            }
            var initName = ${jsString(initFunction)};
            var fn = globalThis[initName];
            if (typeof fn !== 'function' && root) fn = findNamed(root, initName, 0, []);
            if (typeof fn !== 'function') throw new Error('دالة تهيئة IReader غير موجودة: ' + initName);
            fn();
            function findNamed(obj, name, depth, seen) {
                if (!obj || typeof obj !== 'object' || depth > 5 || seen.indexOf(obj) !== -1) return null;
                seen.push(obj);
                if (typeof obj[name] === 'function') return obj[name].bind(obj);
                for (var key in obj) {
                    if (!Object.prototype.hasOwnProperty.call(obj, key)) continue;
                    var child = obj[key];
                    if (child && typeof child === 'object') {
                        var found = findNamed(child, name, depth + 1, seen);
                        if (typeof found === 'function') return found;
                    }
                }
                return null;
            }
        })();
    """.trimIndent()

    companion object {
        val JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
        }

        private val IReaderFetchPolyfill = """
            (function(g){
              if(!g.atob)g.atob=function(input){var chars="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/=";var str=String(input).replace(/[^A-Za-z0-9+\/=]/g,"");var out="",i=0;while(i<str.length){var e1=chars.indexOf(str.charAt(i++)),e2=chars.indexOf(str.charAt(i++)),e3=chars.indexOf(str.charAt(i++)),e4=chars.indexOf(str.charAt(i++));var c1=(e1<<2)|(e2>>4),c2=((e2&15)<<4)|(e3>>2),c3=((e3&3)<<6)|e4;out+=String.fromCharCode(c1);if(e3!==64&&e3!==-1)out+=String.fromCharCode(c2);if(e4!==64&&e4!==-1)out+=String.fromCharCode(c3);}return out;};
              function b64bytes(s){var raw=g.atob(s||"");var a=new Uint8Array(raw.length);for(var i=0;i<raw.length;i++)a[i]=raw.charCodeAt(i);return a;}
              function bytesText(a){var s="";for(var i=0;i<a.length;i+=0x8000)s+=String.fromCharCode.apply(null,a.subarray(i,Math.min(i+0x8000,a.length)));try{return decodeURIComponent(escape(s));}catch(e){return s;}}
              if(!g.TextEncoder)g.TextEncoder=function(){this.encode=function(s){var x=unescape(encodeURIComponent(String(s)));var a=new Uint8Array(x.length);for(var i=0;i<x.length;i++)a[i]=x.charCodeAt(i);return a;};};
              if(!g.TextDecoder)g.TextDecoder=function(){this.decode=function(a){return bytesText(a instanceof Uint8Array?a:new Uint8Array(a||[]));};};
              if(!g.Headers)g.Headers=function(init){this._h={};var self=this;if(init){if(init.forEach)init.forEach(function(v,k){self.set(k,v);});else Object.keys(init).forEach(function(k){self.set(k,init[k]);});}};
              if(g.Headers&&!g.Headers.prototype.get)g.Headers.prototype.get=function(k){return this._h[String(k).toLowerCase()]||null;};
              if(g.Headers&&!g.Headers.prototype.set)g.Headers.prototype.set=function(k,v){this._h[String(k).toLowerCase()]=String(v);};
              if(g.Headers&&!g.Headers.prototype.append)g.Headers.prototype.append=function(k,v){this.set(k,v);};
              if(g.Headers&&!g.Headers.prototype.forEach)g.Headers.prototype.forEach=function(fn){var self=this;Object.keys(this._h).forEach(function(k){fn(self._h[k],k);});};
              if(!g.AbortController)g.AbortController=function(){this.signal={aborted:false,addEventListener:function(){},removeEventListener:function(){}};this.abort=function(){this.signal.aborted=true;};};
              if(!g.queueMicrotask)g.queueMicrotask=function(fn){Promise.resolve().then(fn);};
              var cancelledTimers={};
              if(!g.setTimeout)g.setTimeout=function(fn,ms){var id=Math.floor(Math.random()*2147483647);cancelledTimers[id]=false;g.__lnDelay(Math.max(0,Number(ms)||0)).then(function(){if(!cancelledTimers[id])fn();delete cancelledTimers[id];});return id;};
              if(!g.clearTimeout)g.clearTimeout=function(id){cancelledTimers[id]=true;};
              if(!g.URLSearchParams)g.URLSearchParams=function(value){this._pairs=[];var self=this;if(typeof value==="string")String(value).replace(/^\?/ ,"").split("&").forEach(function(p){if(!p)return;var a=p.split("=");self.append(decodeURIComponent(a[0]||""),decodeURIComponent(a.slice(1).join("=")||""));});this.append=function(k,v){this._pairs.push([String(k),String(v)]);};this.get=function(k){var p=this._pairs.find(function(x){return x[0]===String(k);});return p?p[1]:null;};this.set=function(k,v){this.delete(k);this.append(k,v);};this.delete=function(k){this._pairs=this._pairs.filter(function(x){return x[0]!==String(k);});};this.toString=function(){return this._pairs.map(function(x){return encodeURIComponent(x[0])+"="+encodeURIComponent(x[1]);}).join("&");};};
              if(!g.URL)g.URL=function(value,base){var v=String(value);if(base&&!/^[a-z][a-z0-9+.-]*:\/\//i.test(v)){var b=String(base).replace(/[#?].*$/,"");v=v.charAt(0)==="/"?b.match(/^[a-z][a-z0-9+.-]*:\/\/[^/]+/i)[0]+v:b.substring(0,b.lastIndexOf("/")+1)+v;}var m=v.match(/^([a-z][a-z0-9+.-]*:)\/\/([^/?#]+)([^?#]*)(\?[^#]*)?(#.*)?$/i);if(!m)throw new Error("Invalid URL: "+v);this.href=v;this.protocol=m[1];this.host=m[2];this.hostname=m[2].split(":")[0];this.port=m[2].split(":")[1]||"";this.pathname=m[3]||"/";this.search=m[4]||"";this.hash=m[5]||"";this.origin=this.protocol+"//"+this.host;this.toString=function(){return this.href;};};
              if(!g.Request)g.Request=function(input,init){init=init||{};this.url=typeof input==="string"?input:input.url;this.method=init.method||(input&&input.method)||"GET";this.headers=init.headers||(input&&input.headers)||{};this.body=init.body||(input&&input.body)||null;this.signal=init.signal||(input&&input.signal)||null;};
              g.fetch=async function(input,init){
                init=init||{};var request=input&&typeof input==="object"?input:null;var url=typeof input==="string"?input:(request&&request.url)||String(input);
                var headers={};var h=init.headers||(request&&request.headers);if(h&&h.forEach)h.forEach(function(v,k){headers[k]=v;});else if(h)Object.keys(h).forEach(function(k){headers[k]=h[k];});
                var body=init.body!==undefined?init.body:(request&&request.body);if(body&&typeof body!=="string"){if(body instanceof Uint8Array)body=bytesText(body);else body=String(body);}
                var opts={method:init.method||(request&&request.method)||"GET",headers:headers,body:body||null,binary:true};
                var result=JSON.parse(await g.__ireaderFetch(url,JSON.stringify(opts)));
                if(result.error||result.status===0)throw new Error(result.statusText||result.error||"Network request failed");
                var bytes=b64bytes(result.bodyBase64);var response={ok:result.status>=200&&result.status<300,status:result.status,statusText:result.statusText||"",url:result.url||url,headers:new g.Headers(result.headers||{}),redirected:false,type:"basic"};
                response.arrayBuffer=async function(){return bytes.buffer.slice(bytes.byteOffset,bytes.byteOffset+bytes.byteLength);};
                response.text=async function(){return bytesText(bytes);};
                response.json=async function(){return JSON.parse(bytesText(bytes));};
                response.clone=function(){return response;};
                return response;
              };
            })(globalThis);
        """.trimIndent()

        private val IReaderRegistryBridge = """
            (function(g){
              var pending=new Map();
              function registry(){return (g.IReaderSources&&g.IReaderSources.SourceRegistry)||g.SourceRegistry||null;}
              function resolve(key){var r=registry();if(!r)throw new Error("IReaderSources.SourceRegistry غير متاح بعد تحميل الحزمة");
                var s=r.getSource(String(key));if(s)return s;
                var all=r.getAllSources?r.getAllSources():[];
                for(var i=0;i<all.length;i++){var x=all[i];var pkg=String(x.pkg||"").split(".");if(String(x.id)===String(key)||String(x.name)===String(key)||String(x.pkg)===String(key)||pkg[1]===String(key))return x;}
                throw new Error("لم يتم العثور على مصدر IReader: "+key);
              }
              g.__mslIReaderSourceIds=function(){var r=registry();return r&&r.getSourceIds?r.getSourceIds().map(String):[];};
              g.__mslIReaderBegin=function(id,key,method,argsJson){var p={state:"__pending__"};pending.set(id,p);
                Promise.resolve().then(function(){var s=resolve(key);if(method==="__info")return {id:String(s.id),name:s.name,lang:s.lang,baseUrl:s.baseUrl};
                  var args=JSON.parse(argsJson||"[]");
                  // Prefer IReader's own SourceBridge: it applies the canonical filter/listing
                  // semantics and returns the same serialized models as the official app.
                  var bridge=g.SourceBridge||(g.IReaderSources&&g.IReaderSources.SourceBridge);
                  function parseBridgeResult(result){return Promise.resolve(result).then(function(raw){return typeof raw==="string"?JSON.parse(raw):raw;});}
                  if(method==="__search"){
                    if(bridge&&typeof bridge.search==="function")return parseBridgeResult(bridge.search(String(key),String(args[0]||""),Number(args[1]||1)));
                    if(typeof s.search==="function")return s.search(args[0],args[1]);
                    throw new Error("هذا المصدر لا يوفّر البحث عبر واجهة IReader");
                  }
                  if(method==="__popular"){
                    if(bridge&&typeof bridge.getPopular==="function")return parseBridgeResult(bridge.getPopular(String(key),Number(args[0]||1)));
                    var popularListings=typeof s.getListings==="function"?s.getListings():[];
                    var popularListing=popularListings.find(function(x){return String(x.name||"").toLowerCase()==="popular";})||popularListings[0]||null;
                    if(typeof s.getMangaList!=="function")throw new Error("هذا المصدر لا يوفّر قائمة الأعمال");
                    return s.getMangaList(popularListing,Number(args[0]||1));
                  }
                  if(method==="__latest"){
                    if(bridge&&typeof bridge.getLatest==="function")return parseBridgeResult(bridge.getLatest(String(key),Number(args[0]||1)));
                    var latestListings=typeof s.getListings==="function"?s.getListings():[];
                    var latestListing=latestListings.find(function(x){return String(x.name||"").toLowerCase()==="latest";})||latestListings.slice(1)[0]||latestListings[0]||null;
                    if(typeof s.getMangaList!=="function")throw new Error("هذا المصدر لا يوفّر قائمة أحدث الروايات");
                    return s.getMangaList(latestListing,Number(args[0]||1));
                  }
                  if(typeof s[method]!=="function")throw new Error("الميزة "+method+" غير متاحة في هذا المصدر");return s[method].apply(s,args);
                }).then(function(value){if(pending.get(id)===p)p.state=JSON.stringify({ok:true,value:value===undefined?null:value});},function(e){if(pending.get(id)===p)p.state=JSON.stringify({ok:false,error:String((e&&e.message)||e)});});
              };
              g.__mslIReaderState=function(id){var p=pending.get(id);return p?p.state:"__missing__";};
              g.__mslIReaderForget=function(id){pending.delete(id);};
            })(globalThis);
        """.trimIndent()
    }
}

@Serializable
data class NovelCallResult(
    val ok: Boolean,
    val value: JsonElement? = null,
    val error: String? = null,
)

@Serializable
data class NovelFetchOptions(
    val method: String? = null,
    val headers: Map<String, String>? = null,
    val body: String? = null,
    val bodyBase64: String? = null,
    val multipart: List<List<String>>? = null,
    val binary: Boolean? = null,
)


private fun JsonObject.stringAny(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    this[key]?.let { value ->
        when (value) {
            is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
            else -> null
        }
    }
}

private fun JsonObject.doubleAny(vararg keys: String): Double? = keys.firstNotNullOfOrNull { key ->
    this[key]?.let { runCatching { it.jsonPrimitive.content.toDoubleOrNull() }.getOrNull() }
}

private fun JsonObject.stringListAny(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ").takeIf { it.isNotBlank() }
        is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }
        else -> null
    }
}
