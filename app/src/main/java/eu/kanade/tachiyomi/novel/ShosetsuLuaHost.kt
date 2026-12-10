@file:Suppress("ktlint:standard:no-wildcard-imports")

package eu.kanade.tachiyomi.novel

import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.select.Elements
import org.jsoup.select.NodeVisitor
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaFunction
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.Varargs
import org.luaj.vm2.lib.DebugLib
import org.luaj.vm2.lib.OneArgFunction
import org.luaj.vm2.lib.VarArgFunction
import org.luaj.vm2.lib.jse.CoerceJavaToLua
import org.luaj.vm2.lib.jse.JsePlatform
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sandboxed LuaJ host for Shosetsu-compatible novel extensions.
 * The host deliberately exposes the web/DOM and novel model APIs used by Shosetsu extensions,
 * while withholding Java, filesystem, process, package and debug access from extension code.
 */
internal class ShosetsuLuaHost(
    private val store: NovelPluginStore,
    networkHelper: NetworkHelper,
) {
    private val client = networkHelper.client
    private val mutex = Mutex()
    private val runtimes = ConcurrentHashMap<String, LuaRuntime>()

    private data class LuaRuntime(
        val pluginUrl: String,
        val globals: Globals,
        val extension: LuaValue,
        val meta: NovelPluginInfo,
        val instructionCount: AtomicInteger,
    )

    suspend fun load(item: NovelInstalledPlugin): NovelPluginInfo = mutex.withLock {
        val scriptFile = store.pluginFile(item)
        require(scriptFile.isFile) { "ملف إضافة Lua غير موجود: ${item.metadata.name}" }
        val code = scriptFile.readText()
        val (globals, instructionCount) = createGlobals()
        // Remove host-facing facilities. Extensions retain Lua's language/runtime libraries only.
        listOf("io", "os", "luajava", "debug", "package", "require", "coroutine", "dofile", "loadfile").forEach { globals.set(it, LuaValue.NIL) }
        val modules = mutableMapOf<String, LuaValue>()
        installApi(globals, item.pluginUrl, modules)
        val extension = globals.load(code, item.metadata.name).call()
        require(extension.istable()) { "إضافة Shosetsu لا تُرجع جدول تعريف صالحًا" }
        validateExtension(extension)

        val id = extension.get("id").takeUnless { it.isnil() }?.tojstring()
            ?: item.metadata.id.removePrefix("shosetsu-")
        val name = extension.get("name").takeUnless { it.isnil() }?.tojstring() ?: item.metadata.name
        val site = extension.get("baseURL").takeUnless { it.isnil() }?.tojstring() ?: item.metadata.site
        val icon = extension.get("imageURL").takeUnless { it.isnil() }?.tojstring() ?: item.metadata.iconUrl
        val info = item.metadata.copy(
            id = "shosetsu-$id",
            name = name,
            site = site,
            iconUrl = icon,
        )
        instructionCount.set(0)
        runtimes[info.id] = LuaRuntime(item.pluginUrl, globals, extension, info, instructionCount)
        info
    }

    suspend fun ensureLoaded(items: List<NovelInstalledPlugin>) = mutex.withLock {
        items.filter { it.runtimeType == RUNTIME_TYPE }.forEach { item ->
            if (!runtimes.containsKey(item.metadata.id)) {
                // A broken third-party extension must not prevent other installed sources from loading.
                runCatching { loadUnlocked(item) }
            }
        }
    }

    private fun loadUnlocked(item: NovelInstalledPlugin) {
        val scriptFile = store.pluginFile(item)
        require(scriptFile.isFile) { "ملف إضافة Lua غير موجود: ${item.metadata.name}" }
        val (globals, instructionCount) = createGlobals()
        listOf("io", "os", "luajava", "debug", "package", "require", "coroutine", "dofile", "loadfile").forEach { globals.set(it, LuaValue.NIL) }
        val modules = mutableMapOf<String, LuaValue>()
        installApi(globals, item.pluginUrl, modules)
        val extension = globals.load(scriptFile.readText(), item.metadata.name).call()
        require(extension.istable()) { "إضافة Shosetsu لا تُرجع جدول تعريف صالحًا" }
        validateExtension(extension)
        val id = extension.get("id").takeUnless { it.isnil() }?.tojstring()
            ?: item.metadata.id.removePrefix("shosetsu-")
        val info = item.metadata.copy(
            id = "shosetsu-$id",
            name = extension.get("name").takeUnless { it.isnil() }?.tojstring() ?: item.metadata.name,
            site = extension.get("baseURL").takeUnless { it.isnil() }?.tojstring() ?: item.metadata.site,
            iconUrl = extension.get("imageURL").takeUnless { it.isnil() }?.tojstring() ?: item.metadata.iconUrl,
        )
        instructionCount.set(0)
        runtimes[info.id] = LuaRuntime(item.pluginUrl, globals, extension, info, instructionCount)
    }

    suspend fun popular(id: String, page: Int): List<NovelItem> = mutex.withLock {
        val runtime = runtime(id)
        val listings = runtime.extension.get("listings")
        val listing = luaSequence(listings).firstOrNull {
            val name = it.get("name").tojstring().lowercase()
            name.contains("popular") || name.contains("trending") || name.contains("most viewed") || name.contains("hot")
        } ?: luaSequence(listings).firstOrNull()
            ?: error("المصدر لا يعرّف أي قائمة روايات")
        val callback = listing.get("getListing").takeUnless { it.isnil() }
            ?: listing.get("callback").takeUnless { it.isnil() }
            ?: listing.get("function").takeUnless { it.isnil() }
            ?: error("قائمة الروايات لا تحتوي دالة getListing")
        runtime.instructionCount.set(0)
        parseNovelItems(callback.call(pageData(runtime, page)), runtime)
    }

    suspend fun latest(id: String, page: Int): List<NovelItem> = mutex.withLock {
        val runtime = runtime(id)
        val listings = luaSequence(runtime.extension.get("listings"))
        val listing = listings.firstOrNull {
            val name = it.get("name").tojstring().lowercase()
            name.contains("latest") || name.contains("new") || name.contains("recent") || name.contains("update")
        } ?: error("المصدر ${runtime.meta.name} لا يعرّف قائمة أحدث مستقلة")
        val callback = listing.get("getListing").takeUnless { it.isnil() }
            ?: listing.get("callback").takeUnless { it.isnil() }
            ?: listing.get("function").takeUnless { it.isnil() }
            ?: error("قائمة الروايات لا تحتوي دالة getListing")
        runtime.instructionCount.set(0)
        parseNovelItems(callback.call(pageData(runtime, page)), runtime)
    }

    suspend fun search(id: String, query: String, page: Int): List<NovelItem> = mutex.withLock {
        val runtime = runtime(id)
        val search = runtime.extension.get("search")
        require(search.isfunction()) { "هذا المصدر لا يدعم البحث" }
        val data = pageData(runtime, page).apply { set(0, LuaValue.valueOf(query)) }
        runtime.instructionCount.set(0)
        parseNovelItems(search.call(data), runtime)
    }

    suspend fun details(id: String, path: String): NovelDetails = mutex.withLock {
        val runtime = runtime(id)
        val parseNovel = runtime.extension.get("parseNovel")
        require(parseNovel.isfunction()) { "هذا المصدر لا يوفّر تفاصيل الرواية" }
        runtime.instructionCount.set(0)
        val value = parseNovel.call(LuaValue.valueOf(path), LuaValue.TRUE)
        val chapters = luaSequence(value.get("chapters")).mapIndexed { index, chapter ->
            NovelChapter(
                name = field(chapter, "title", "name").ifBlank { "الفصل ${index + 1}" },
                path = field(chapter, "link", "url", "path"),
                releaseTime = field(chapter, "release", "releaseTime").ifBlank { null },
                chapterNumber = numberField(chapter, "order", "chapterNumber", "number"),
            )
        }.filter { it.path.isNotBlank() }.toList()
        NovelDetails(
            path = path,
            name = field(value, "title", "name").ifBlank { runtime.meta.name },
            cover = field(value, "imageURL", "cover").ifBlank { null },
            genres = listField(value, "genres").joinToString(", ").ifBlank { null },
            summary = field(value, "description", "summary").ifBlank { null },
            author = listField(value, "authors", "author").joinToString(", ").ifBlank { null },
            artist = listField(value, "artists", "artist").joinToString(", ").ifBlank { null },
            status = statusLabel(value.get("status")),
            chapters = chapters,
        )
    }

    suspend fun chapter(id: String, path: String): String = mutex.withLock {
        val runtime = runtime(id)
        val getPassage = runtime.extension.get("getPassage")
        require(getPassage.isfunction()) { "هذا المصدر لا يوفّر محتوى الفصول" }
        runtime.instructionCount.set(0)
        val content = getPassage.call(LuaValue.valueOf(path))
        when {
            content.isstring() -> content.tojstring()
            content.isuserdata() && content.touserdata() is ByteArray ->
                (content.touserdata() as ByteArray).toString(Charsets.UTF_8)
            else -> content.tojstring()
        }
    }

    fun forget(id: String) {
        runtimes.remove(id)
    }

    private fun createGlobals(): Pair<Globals, AtomicInteger> {
        val globals = JsePlatform.standardGlobals()
        // Install an internal instruction hook, then hide the debug library from extension code.
        globals.load(DebugLib())
        val instructionCount = AtomicInteger(0)
        val hook = object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue {
                if (instructionCount.incrementAndGet() > MAX_INSTRUCTIONS_PER_CALL) {
                    throw LuaError("Shosetsu Lua instruction budget exceeded")
                }
                return LuaValue.NIL
            }
        }
        globals.get("debug").get("sethook").call(hook, LuaValue.valueOf(""), LuaValue.valueOf(HOOK_INTERVAL))
        return globals to instructionCount
    }

    private fun validateExtension(extension: LuaValue) {
        require(extension.get("name").isstring()) { "إضافة Shosetsu لا تحتوي اسمًا" }
        require(extension.get("baseURL").isstring()) { "إضافة Shosetsu لا تحتوي baseURL" }
        require(extension.get("listings").istable()) { "إضافة Shosetsu لا تحتوي قوائم روايات" }
        require(extension.get("parseNovel").isfunction()) { "إضافة Shosetsu لا تحتوي parseNovel" }
        require(extension.get("getPassage").isfunction()) { "إضافة Shosetsu لا تحتوي getPassage" }
        val hasSearch = extension.get("hasSearch").takeUnless { it.isnil() }?.toboolean() ?: true
        if (hasSearch) {
            require(extension.get("search").isfunction()) { "الإضافة تعلن دعم البحث لكنها لا تحتوي دالة search" }
        }
    }

    private fun runtime(id: String): LuaRuntime =
        runtimes[id] ?: error("إضافة Lua غير محمّلة. أعد فتح قسم الروايات وحاول مجددًا.")

    private fun pageData(runtime: LuaRuntime, page: Int): LuaTable {
        val startIndex = runtime.extension.get("startIndex")
            .takeUnless { it.isnil() }
            ?.toint()
            ?.coerceAtLeast(0)
            ?: 1
        val sourcePage = (page.coerceAtLeast(1) - 1 + startIndex).coerceAtLeast(startIndex)
        return LuaTable().apply {
            set(1, LuaValue.valueOf(sourcePage))
            set("PAGE", LuaValue.valueOf(sourcePage))
            set("PAGE_INDEX", LuaValue.valueOf(sourcePage))
        }
    }

    private fun parseNovelItems(result: LuaValue, runtime: LuaRuntime): List<NovelItem> = luaSequence(result).map { item ->
        NovelItem(
            name = field(item, "title", "name").ifBlank { "عمل بلا عنوان" },
            path = field(item, "link", "url", "path"),
            cover = field(item, "imageURL", "cover", "thumbnail").ifBlank { null },
            sourceId = runtime.meta.id,
            sourceName = runtime.meta.name,
        )
    }.filter { it.path.isNotBlank() }.toList()

    private fun luaSequence(value: LuaValue): Sequence<LuaValue> = kotlin.sequences.sequence {
        if (value.isnil()) return@sequence
        if (value.istable()) {
            var index = 1
            while (true) {
                val item = value.get(index++)
                if (item.isnil()) break
                yield(item)
            }
        } else if (value.isuserdata()) {
            val raw = value.touserdata()
            when (raw) {
                is Elements -> for (element in raw) yield(CoerceJavaToLua.coerce(element))
                is Iterable<*> -> for (element in raw) if (element != null) yield(CoerceJavaToLua.coerce(element))
            }
        }
    }

    private fun field(value: LuaValue, vararg keys: String): String =
        keys.asSequence().map { value.get(it) }.firstOrNull { !it.isnil() }?.tojstring().orEmpty()

    private fun listField(value: LuaValue, vararg keys: String): List<String> =
        keys.asSequence().map { value.get(it) }.firstOrNull { !it.isnil() }?.let { luaSequence(it).map { v -> v.tojstring() }.toList() }
            ?: emptyList()

    private fun numberField(value: LuaValue, vararg keys: String): Double? =
        keys.asSequence().map { value.get(it) }.firstOrNull { !it.isnil() }?.todouble()

    private fun statusLabel(value: LuaValue): String? = when {
        value.isnil() -> null
        value.isnumber() -> when (value.toint()) {
            0 -> "مستمرة"
            1 -> "مكتملة"
            2 -> "متوقفة مؤقتًا"
            else -> "غير معروف"
        }
        else -> value.tojstring().ifBlank { null }
    }

    private fun installApi(globals: Globals, pluginUrl: String, modules: MutableMap<String, LuaValue>) {
        globals.set("QUERY", LuaValue.valueOf(0))
        globals.set("PAGE", LuaValue.valueOf(1))
        globals.set("PAGE_INDEX", LuaValue.valueOf(1))
        globals.set("KEY_NOVEL_URL", LuaValue.valueOf(0))
        globals.set("KEY_CHAPTER_URL", LuaValue.valueOf(1))
        globals.set("ChapterType", LuaTable().apply {
            set("HTML", LuaValue.valueOf(0)); set("TEXT", LuaValue.valueOf(1)); set("IMAGE", LuaValue.valueOf(2))
        })
        globals.set("OR", LuaValue.valueOf("OR"))
        globals.set("AND", LuaValue.valueOf("AND"))
        globals.set("wrap", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs {
                val receiver = args.arg(1)
                val target = args.arg(2).checkfunction()
                return object : VarArgFunction() {
                    override fun invoke(callArgs: Varargs): Varargs {
                        val values = Array(callArgs.narg() + 1) { index ->
                            if (index == 0) receiver else callArgs.arg(index)
                        }
                        return target.invoke(LuaValue.varargsOf(values))
                    }
                }
            }
        })
        globals.set("DropdownFilter", filterFactory("Picker"))
        globals.set("TextFilter", filterFactory("Text"))
        globals.set("CheckboxFilter", filterFactory("Checkbox"))
        globals.set("SwitchFilter", filterFactory("Switch"))
        globals.set("TriStateFilter", filterFactory("TriState"))
        globals.set("RadioGroupFilter", filterFactory("RadioGroup"))
        globals.set("FilterGroup", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs = LuaTable().apply {
                set("type", LuaValue.valueOf("Group"))
                set("name", args.arg(1))
                set("filters", args.arg(2))
            }
        })
        val status = object : OneArgFunction() { override fun call(arg: LuaValue): LuaValue = arg }
        status.set("PUBLISHING", LuaValue.valueOf(0))
        status.set("COMPLETED", LuaValue.valueOf(1))
        status.set("PAUSED", LuaValue.valueOf(2))
        status.set("UNKNOWN", LuaValue.valueOf(3))
        globals.set("NovelStatus", status)

        globals.set("Require", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue {
                val name = arg.checkjstring()
                modules[name]?.let { return it }
                val source: String = (store.luaLibrary(pluginUrl, name) as? java.io.File)?.readText()
                    ?: kotlin.error("مكتبة Shosetsu المطلوبة غير مثبتة: $name")
                val module = (globals.load(source, "@lib/$name.lua") as LuaFunction).call()
                modules[name] = if (module.isnil()) LuaValue.TRUE else module
                return modules[name]!!
            }
        })

        globals.set("Document", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue = CoerceJavaToLua.coerce(Jsoup.parse(arg.checkjstring()))
        })
        globals.set("GETDocument", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue = CoerceJavaToLua.coerce(fetchDocument(arg.checkjstring()))
        })
        globals.set("RequestDocument", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue {
                val response = executeRequest(arg)
                response.use {
                    val html = it.body?.string().orEmpty()
                    return CoerceJavaToLua.coerce(Jsoup.parse(html, it.request.url.toString()))
                }
            }
        })
        globals.set("GET", requestFactory("GET"))
        globals.set("POST", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs =
                requestTable("POST", args.arg(1), args.arg(2), args.arg(3))
        })
        globals.set("Request", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue = responseTable(executeRequest(arg))
        })
        globals.set("FormBodyBuilder", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue = formBodyBuilder()
        })
        globals.set("Novel", builderFactory("link", "title", "imageURL"))
        globals.set("NovelInfo", builderFactory("title", "imageURL", "description", "chapters", "authors", "artists", "genres", "tags", "status"))
        globals.set("NovelChapter", builderFactory("title", "link", "release", "order"))
        globals.set("Listing", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs = LuaTable().apply {
                // Shosetsu signature: Listing(name, isIncrementing, getListing).
                set("name", args.arg(1))
                set("isIncrementing", args.arg(2))
                set("getListing", args.arg(3))
                // Compatibility aliases for older third-party scripts.
                set("callback", args.arg(3))
            }
        })
        globals.set("AsList", object : OneArgFunction() { override fun call(arg: LuaValue): LuaValue = arg })
        globals.set("Reverse", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue {
                val values = luaSequence(arg).toList().reversed()
                if (arg.istable()) {
                    for (i in 1..arg.length()) arg.set(i, LuaValue.NIL)
                    values.forEachIndexed { index, value -> arg.set(index + 1, value) }
                }
                return arg
            }
        })
        globals.set("map", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs {
                val source = args.arg(1)
                val mapper = args.arg(2).checkfunction()
                val result = LuaTable()
                if (source.istable()) {
                    var key = LuaValue.NIL
                    var index = 1
                    while (true) {
                        val next = source.next(key)
                        key = next.arg1()
                        if (key.isnil()) break
                        result.set(index++, mapper.invoke(LuaValue.varargsOf(arrayOf(next.arg(2), key))).arg1())
                    }
                } else {
                    luaSequence(source).forEachIndexed { index, value -> result.set(index + 1, mapper.call(value)) }
                }
                return result
            }
        })
        globals.set("first", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs {
                val predicate = args.arg(2).checkfunction()
                val found = luaSequence(args.arg(1)).firstOrNull { predicate.call(it).toboolean() }
                return found ?: LuaValue.NIL
            }
        })
        globals.set("pageOfElem", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs {
                val element = args.arg(1).touserdata() as Element
                val style = args.arg(3).takeUnless { it.isnil() }?.tojstring().orEmpty()
                return LuaValue.valueOf(if (style.isBlank()) element.outerHtml() else "<style>$style</style>${element.outerHtml()}")
            }
        })
        globals.set("NodeVisitor", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs {
                val head = args.arg(1).takeUnless { it.isnil() }?.checkfunction()
                val tail = args.arg(2).takeUnless { it.isnil() }?.checkfunction()
                val visitor = object : NodeVisitor {
                    override fun head(node: Node, depth: Int) { head?.call(CoerceJavaToLua.coerce(node), LuaValue.valueOf(depth)) }
                    override fun tail(node: Node, depth: Int) { tail?.call(CoerceJavaToLua.coerce(node), LuaValue.valueOf(depth)) }
                }
                return CoerceJavaToLua.coerce(visitor)
            }
        })
    }

    private fun filterFactory(type: String): LuaFunction = object : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs = LuaTable().apply {
            set("type", LuaValue.valueOf(type))
            set("id", args.arg(1))
            set("label", args.arg(2))
            if (type == "Picker" || type == "RadioGroup") set("options", args.arg(3))
            set("value", if (type == "Checkbox" || type == "Switch") LuaValue.FALSE else LuaValue.valueOf(""))
        }
    }

    private fun builderFactory(vararg fields: String): LuaFunction = object : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs {
            val initial = args.arg(1).takeIf { it.istable() }
            val table = LuaTable()
            fields.forEach { field ->
                val setter = "set${field.replaceFirstChar { it.uppercase() }}"
                table.set(setter, object : VarArgFunction() {
                    override fun invoke(values: Varargs): Varargs {
                        val target = values.arg(1)
                        val value = values.arg(2)
                        target.set(field, value)
                        return target
                    }
                })
                if (initial != null && !initial.get(field).isnil()) table.set(field, initial.get(field))
            }
            return table
        }
    }

    private fun requestFactory(method: String): LuaFunction = object : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs = requestTable(method, args.arg(1), args.arg(2), LuaValue.NIL)
    }

    private fun requestTable(method: String, url: LuaValue, headers: LuaValue, body: LuaValue): LuaTable = LuaTable().apply {
        set("__method", LuaValue.valueOf(method))
        set("__url", url)
        set("__headers", headers)
        set("__body", body)
    }

    private fun formBodyBuilder(): LuaTable {
        val pairs = LuaTable()
        return LuaTable().apply {
            set("__pairs", pairs)
            set("add", object : VarArgFunction() {
                override fun invoke(args: Varargs): Varargs {
                    val self = args.arg(1)
                    val current = self.get("__pairs")
                    current.set(current.length() + 1, LuaTable().apply { set(1, args.arg(2)); set(2, args.arg(3)) })
                    return self
                }
            })
            set("build", object : OneArgFunction() { override fun call(arg: LuaValue): LuaValue = LuaTable().apply { set("__formPairs", arg.get("__pairs")) } })
        }
    }

    private fun executeRequest(spec: LuaValue): okhttp3.Response {
        val method = spec.get("__method").takeUnless { it.isnil() }?.tojstring() ?: "GET"
        val url = spec.get("__url").checkjstring()
        require(url.startsWith("https://") || url.startsWith("http://")) { "Shosetsu request URL must use HTTP(S)" }
        val builder = Request.Builder().url(url)
        val headers = spec.get("__headers")
        if (headers.istable()) {
            var key = LuaValue.NIL
            while (true) {
                val next = headers.next(key)
                key = next.arg1()
                if (key.isnil()) break
                builder.header(key.tojstring(), next.arg(2).tojstring())
            }
        }
        val bodyValue = spec.get("__body")
        val body: RequestBody? = if (bodyValue.istable() && bodyValue.get("__formPairs").istable()) {
            FormBody.Builder().apply {
                luaSequence(bodyValue.get("__formPairs")).forEach { pair -> add(pair.get(1).tojstring(), pair.get(2).tojstring()) }
            }.build()
        } else if (!bodyValue.isnil() && bodyValue.isstring()) {
            bodyValue.tojstring().toByteArray().toRequestBody()
        } else null
        val request = builder.method(method, if (method == "GET" || method == "HEAD") null else body ?: FormBody.Builder().build()).build()
        return client.newCall(request).execute()
    }

    private fun responseTable(response: okhttp3.Response): LuaTable {
        val bytes = response.use { it.body?.bytes() ?: ByteArray(0) }
        val text = bytes.toString(Charsets.UTF_8)
        return LuaTable().apply {
            set("code", LuaValue.valueOf(response.code))
            set("isSuccessful", LuaValue.valueOf(response.isSuccessful))
            set("message", LuaValue.valueOf(response.message))
            set("header", object : VarArgFunction() {
                override fun invoke(args: Varargs): Varargs =
                    LuaValue.valueOf(response.header(args.arg(2).checkjstring()).orEmpty())
            })
            set("body", object : OneArgFunction() {
                override fun call(arg: LuaValue): LuaValue = LuaTable().apply {
                    set("string", object : OneArgFunction() { override fun call(arg: LuaValue): LuaValue = LuaValue.valueOf(text) })
                    set("bytes", object : OneArgFunction() { override fun call(arg: LuaValue): LuaValue = CoerceJavaToLua.coerce(bytes) })
                }
            })
        }
    }

    private fun fetchDocument(url: String): org.jsoup.nodes.Document {
        val response = client.newCall(Request.Builder().url(url).get().build()).execute()
        response.use {
            if (!it.isSuccessful) error("HTTP ${it.code} while fetching $url")
            val body = it.body?.string().orEmpty()
            require(body.length <= MAX_DOCUMENT_CHARS) { "Shosetsu response exceeds the document size limit" }
            return Jsoup.parse(body, it.request.url.toString())
        }
    }

    companion object {
        const val RUNTIME_TYPE = "shosetsu-lua"
        private const val MAX_DOCUMENT_CHARS = 15_000_000
        private const val HOOK_INTERVAL = 1_000
        private const val MAX_INSTRUCTIONS_PER_CALL = 2_000_000
    }
}
