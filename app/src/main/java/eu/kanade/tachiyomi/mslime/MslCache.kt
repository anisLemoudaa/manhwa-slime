package eu.kanade.tachiyomi.mslime

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * ذاكرة تخزين دائمة (قرص + ذاكرة) لردود القراءة من الخادم.
 *
 * - الصفحات التي تُقرأ مرة لا تُعاد تحميلها عند تبديل الشاشة؛ تُجلب من جديد فقط عند انتهاء المدة أو بعد
 *   عملية كتابة متعلقة بها (مفضلة، تقييم، تعليق...) أو عندما يحدّث المستخدم الشاشة بنفسه ([invalidateAll]).
 * - عند انقطاع الإنترنت يُعاد آخر رد محفوظ (حتى لو انتهت مدته) فتعمل الصفحات دون اتصال.
 * - الأعمال المنزلة تُثبَّت ([pinContaining]) فلا تُحذف ردودها أبدًا ويبقى وصفها وتفاصيلها كما كانت.
 */
object MslCache {
    private const val MINUTE = 60_000L
    private const val MAX_ENTRIES = 700
    private const val MAX_BYTES = 90L * 1024 * 1024
    private const val STALE_LIMIT_MS = 90L * 24 * 60 * MINUTE
    private const val MEMORY_ENTRIES = 96

    private class Meta(
        val key: String,
        val src: String,
        var fetchedAt: Long,
        val tags: Set<String>,
        var pinned: Boolean,
        var invalidated: Boolean,
        var size: Long,
    )

    class Policy(val ttlMs: Long, val tags: Set<String>)

    @Volatile private var dir: File? = null
    private val lock = Any()
    private val index = HashMap<String, Meta>()
    @Volatile private var loaded = false
    private val bodies = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MEMORY_ENTRIES
    }
    private val saver = Executors.newSingleThreadExecutor { r -> Thread(r, "msl-cache-saver").apply { isDaemon = true } }
    @Volatile private var savePending = false
    private val scopes = HashMap<String, String>()

    fun init(context: Context) {
        if (dir == null) dir = File(context.applicationContext.filesDir, "msl_http_cache").apply { mkdirs() }
    }

    // ------------------------------------------------------------------------------------------
    // سياسة ما يُخزَّن ومدّته
    // ------------------------------------------------------------------------------------------

    private fun policy(ttlMinutes: Long, vararg tags: String) = Policy(ttlMinutes * MINUTE, tags.toSet())

    private val restReadPolicies: Map<String, Policy> = mapOf(
        "community_novels" to policy(30, "cn"),
        "community_novel_chapters" to policy(30, "cn"),
        "community_novel_library" to policy(30, "cn", "library"),
        "community_novel_likes" to policy(30, "cn"),
        "community_manhwa" to policy(30, "cm"),
        "community_manhwa_chapters" to policy(30, "cm"),
        "community_manhwa_favorites" to policy(30, "cm", "fav"),
        "community_manhwa_progress" to policy(10, "cm", "progress"),
        "community_reading_progress" to policy(10, "progress"),
        "community_author_follows" to policy(30, "follows"),
        "user_favorites" to policy(30, "fav"),
        "user_profiles" to policy(30, "profile"),
        "user_source_settings" to policy(30, "settings"),
        "user_inventory" to policy(30, "inventory"),
    )

    private val rpcReadPolicies: Map<String, Policy> = mapOf(
        "get_reader_competition" to policy(30, "competition"),
        "get_public_profile_v2" to policy(30, "profile"),
        "get_public_profile_media" to policy(30, "profile"),
        "get_public_profile_cover_media" to policy(30, "profile"),
        "get_public_reading_stats" to policy(30, "profile"),
        "get_public_favorites" to policy(30, "profile", "fav"),
        "get_public_user_comments" to policy(10, "profile", "comments"),
        "get_achievements" to policy(30, "achievements"),
        "get_my_privacy_settings" to policy(30, "me"),
        "get_my_vip_status" to policy(30, "me"),
        "get_my_admin_role" to policy(60, "me"),
        "has_admin_permission" to policy(60, "me"),
        "list_shop_catalog" to policy(60, "shop"),
        "search_public_users" to policy(10, "search"),
        "list_community_chapter_metadata" to policy(30, "cn"),
        "community_novel_rating_stats" to policy(30, "cn", "titles"),
        "community_novel_like_stats" to policy(30, "cn", "titles"),
        "get_title_metrics" to policy(30, "titles"),
        "list_community_comments" to policy(5, "comments"),
        "list_comments_with_replies" to policy(5, "comments"),
        "community_manhwa_list" to policy(30, "cm"),
        "community_manhwa_details" to policy(30, "cm", "progress"),
        "community_manhwa_chapter_list" to policy(30, "cm"),
    )

    private val rpcWriteTags: Map<String, Set<String>> = mapOf(
        "rate_title" to setOf("cn", "titles"),
        "community_set_novel_rating" to setOf("cn", "titles"),
        "add_community_comment" to setOf("comments"),
        "moderate_comment" to setOf("comments"),
        "resolve_comment_report" to setOf("comments"),
        "create_comment_report" to setOf("comments"),
        "update_my_privacy_settings" to setOf("me", "profile"),
        "equip_profile_frame" to setOf("profile", "inventory", "me"),
        "equip_achievement_title" to setOf("profile", "achievements", "me"),
        "claim_achievement" to setOf("profile", "achievements", "competition"),
        "use_inventory_item" to setOf("profile", "inventory", "me"),
        "purchase_shop_item" to setOf("profile", "inventory", "shop", "me"),
        "purchase_vip" to setOf("profile", "me", "shop"),
        "award_rank_xp_for_chapter" to setOf("profile", "achievements", "competition"),
        "complete_reading_task_session" to setOf("profile", "achievements", "competition"),
        "update_reader_competition_prize" to setOf("competition"),
        "community_novel_import_finish" to setOf("cn"),
        "community_manhwa_review" to setOf("cm"),
        "community_manhwa_submit" to setOf("cm"),
    )

    private val restWriteTags: Map<String, Set<String>> = mapOf(
        "user_favorites" to setOf("fav", "profile"),
        "user_profiles" to setOf("profile", "me"),
        "user_source_settings" to setOf("settings"),
        "user_inventory" to setOf("inventory", "profile"),
        "community_novels" to setOf("cn"),
        "community_novel_chapters" to setOf("cn"),
        "community_novel_library" to setOf("cn", "library"),
        "community_novel_likes" to setOf("cn"),
        "community_manhwa" to setOf("cm"),
        "community_manhwa_chapters" to setOf("cm"),
        "community_manhwa_favorites" to setOf("cm", "fav"),
        "community_manhwa_progress" to setOf("cm", "progress"),
        "community_reading_progress" to setOf("progress"),
        "community_author_follows" to setOf("follows", "cn", "profile"),
        "comments" to setOf("comments"),
        "comment_votes" to setOf("comments"),
        "community_comments" to setOf("comments"),
    )

    /** سياسة التخزين لطلب قراءة، أو null إذا كان الطلب لا يُخزَّن (كتابة، محفظة، دردشة، إشعارات...). */
    fun readPolicy(method: String, path: String, body: String?): Policy? {
        if (!path.startsWith("/rest/v1/")) return null
        val rest = path.removePrefix("/rest/v1/")
        if (rest.startsWith("rpc/")) {
            if (method != "POST") return null
            return rpcReadPolicies[rest.removePrefix("rpc/").substringBefore('?')]
        }
        if (method != "GET") return null
        return restReadPolicies[rest.substringBefore('?')]
    }

    private fun writeTags(method: String, path: String): Set<String>? {
        if (method == "GET" || !path.startsWith("/rest/v1/")) return null
        val rest = path.removePrefix("/rest/v1/")
        return if (rest.startsWith("rpc/")) {
            rpcWriteTags[rest.removePrefix("rpc/").substringBefore('?')]
        } else {
            restWriteTags[rest.substringBefore('?')]
        }
    }

    /** تُستدعى بعد نجاح أي طلب كتابة: تُنهي صلاحية الردود المرتبطة به فقط. */
    fun onWrite(method: String, path: String) {
        writeTags(method, path)?.let { invalidate(it) }
    }

    // ------------------------------------------------------------------------------------------
    // المفاتيح
    // ------------------------------------------------------------------------------------------

    private fun scopeOf(token: String?): String {
        if (token.isNullOrEmpty()) return "anon"
        synchronized(scopes) {
            scopes[token]?.let { return it }
        }
        val sub = runCatching {
            val payload = token.split('.')[1]
            val decoded = android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)
            JSONObject(String(decoded, Charsets.UTF_8)).optString("sub")
        }.getOrDefault("").ifBlank { "user" }
        synchronized(scopes) {
            if (scopes.size > 8) scopes.clear()
            scopes[token] = sub
        }
        return sub
    }

    fun keyOf(token: String?, method: String, path: String, body: String?): String {
        val raw = "${scopeOf(token)}|$method|$path|${body.orEmpty()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(40)
    }

    fun sourceOf(method: String, path: String, body: String?): String = "$method $path ${body.orEmpty()}".take(400)

    // ------------------------------------------------------------------------------------------
    // القراءة والكتابة
    // ------------------------------------------------------------------------------------------

    /** الرد المحفوظ إن كان صالحًا (ضمن المدة ولم يُبطَل). */
    fun getFresh(key: String, ttlMs: Long): String? {
        val meta = metaOf(key) ?: return null
        if (meta.invalidated || System.currentTimeMillis() - meta.fetchedAt > ttlMs) return null
        return readBody(meta)
    }

    /** آخر رد محفوظ ولو انتهت مدته: يُستعمل عند انقطاع الإنترنت. */
    fun getStale(key: String): String? {
        val meta = metaOf(key) ?: return null
        if (!meta.pinned && System.currentTimeMillis() - meta.fetchedAt > STALE_LIMIT_MS) return null
        return readBody(meta)
    }

    fun put(key: String, src: String, tags: Set<String>, body: String) {
        val directory = dir ?: return
        ensureLoaded()
        runCatching {
            val file = File(directory, "$key.json")
            val temp = File(directory, "$key.tmp")
            temp.writeText(body, Charsets.UTF_8)
            if (file.exists()) file.delete()
            temp.renameTo(file)
            synchronized(lock) {
                val old = index[key]
                index[key] = Meta(key, src, System.currentTimeMillis(), tags, old?.pinned ?: false, false, file.length())
                bodies[key] = body
                trim()
            }
            scheduleSave()
        }
    }

    private fun metaOf(key: String): Meta? {
        ensureLoaded()
        return synchronized(lock) { index[key] }
    }

    private fun readBody(meta: Meta): String? {
        synchronized(lock) { bodies[meta.key]?.let { return it } }
        val directory = dir ?: return null
        val text = runCatching { File(directory, "${meta.key}.json").readText(Charsets.UTF_8) }.getOrNull() ?: return null
        synchronized(lock) { bodies[meta.key] = text }
        return text
    }

    // ------------------------------------------------------------------------------------------
    // الإبطال والتثبيت
    // ------------------------------------------------------------------------------------------

    /** يُنهي صلاحية الردود ذات الوسوم المعطاة (تبقى متاحة دون اتصال). */
    fun invalidate(tags: Set<String>) {
        ensureLoaded()
        var changed = false
        synchronized(lock) {
            index.values.forEach { m ->
                if (!m.invalidated && m.tags.any { it in tags }) {
                    m.invalidated = true
                    changed = true
                }
            }
        }
        if (changed) scheduleSave()
    }

    /** تحديث يدوي من المستخدم: كل شيء يُجلب من جديد عند أول طلب. */
    fun invalidateAll() {
        ensureLoaded()
        synchronized(lock) { index.values.forEach { it.invalidated = true } }
        scheduleSave()
    }

    /** يثبّت كل الردود التي يحتوي طلبها على [token] (معرّف عمل منزَّل) فلا تُحذف أبدًا. */
    fun pinContaining(token: String) {
        if (token.isBlank()) return
        ensureLoaded()
        var changed = false
        synchronized(lock) {
            index.values.forEach { m ->
                if (!m.pinned && m.src.contains(token)) {
                    m.pinned = true
                    changed = true
                }
            }
        }
        if (changed) scheduleSave()
    }

    fun unpinContaining(token: String) {
        if (token.isBlank()) return
        ensureLoaded()
        synchronized(lock) { index.values.forEach { m -> if (m.pinned && m.src.contains(token)) m.pinned = false } }
        scheduleSave()
    }

    fun hasPinned(token: String): Boolean {
        ensureLoaded()
        return synchronized(lock) { index.values.any { it.pinned && it.src.contains(token) } }
    }

    fun clear() {
        ensureLoaded()
        val directory = dir ?: return
        synchronized(lock) {
            index.clear()
            bodies.clear()
        }
        directory.listFiles()?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------------------------------
    // التخزين الداخلي
    // ------------------------------------------------------------------------------------------

    private fun trim() {
        var total = index.values.sumOf { it.size }
        if (index.size <= MAX_ENTRIES && total <= MAX_BYTES) return
        val directory = dir ?: return
        val victims = index.values.filter { !it.pinned }.sortedBy { it.fetchedAt }
        for (m in victims) {
            if (index.size <= MAX_ENTRIES && total <= MAX_BYTES) break
            index.remove(m.key)
            bodies.remove(m.key)
            total -= m.size
            File(directory, "${m.key}.json").delete()
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            val directory = dir
            if (directory != null) {
                runCatching {
                    val file = File(directory, "index.json")
                    if (file.isFile) {
                        val rows = JSONArray(file.readText(Charsets.UTF_8))
                        for (i in 0 until rows.length()) {
                            val o = rows.optJSONObject(i) ?: continue
                            val key = o.optString("k")
                            if (key.isBlank() || !File(directory, "$key.json").isFile) continue
                            val tags = o.optJSONArray("g")?.let { a -> List(a.length()) { a.optString(it) }.toSet() } ?: emptySet()
                            index[key] = Meta(key, o.optString("s"), o.optLong("t"), tags, o.optBoolean("p"), o.optBoolean("i"), o.optLong("z"))
                        }
                    }
                }
            }
            loaded = true
        }
    }

    private fun scheduleSave() {
        if (savePending) return
        savePending = true
        saver.execute {
            Thread.sleep(800)
            savePending = false
            val directory = dir ?: return@execute
            runCatching {
                val rows = JSONArray()
                synchronized(lock) {
                    index.values.forEach { m ->
                        rows.put(
                            JSONObject().put("k", m.key).put("s", m.src).put("t", m.fetchedAt)
                                .put("g", JSONArray(m.tags.toList())).put("p", m.pinned).put("i", m.invalidated).put("z", m.size),
                        )
                    }
                }
                val temp = File(directory, "index.tmp")
                temp.writeText(rows.toString(), Charsets.UTF_8)
                val target = File(directory, "index.json")
                if (target.exists()) target.delete()
                temp.renameTo(target)
            }
        }
    }
}
