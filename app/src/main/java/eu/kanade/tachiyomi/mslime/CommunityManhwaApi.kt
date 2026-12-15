package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Data access for user-published Community Manhwa (CBZ). Uses the existing Supabase session, RLS and storage policies. */
object CommunityManhwaApi {
    private const val COMMUNITY_SUPABASE_BASE = "https://fqzdvcjekjgpdvomobre.supabase.co"
    private const val COMMUNITY_SUPABASE_KEY = "sb_publishable_NpIFxgCHhuVs3yYqm8ynIA__DQ2A0xs"
    const val MAX_CBZ_BYTES = 50L * 1024 * 1024
    const val MAX_COVER_BYTES = 2L * 1024 * 1024
    private const val COVERS = "manhwa-covers"
    private const val CBZ = "manhwa-cbz"

    val genres = listOf(
        "action" to "أكشن", "fantasy" to "فانتازيا", "romance" to "رومانسي", "drama" to "دراما",
        "comedy" to "كوميدي", "adventure" to "مغامرة", "mystery" to "غموض", "horror" to "رعب",
        "sci_fi" to "خيال علمي", "historical" to "تاريخي", "school" to "مدرسي", "slice_of_life" to "شريحة من الحياة",
        "sports" to "رياضة", "supernatural" to "خارق للطبيعة", "martial_arts" to "فنون قتالية", "isekai" to "إيسيكاي",
        "thriller" to "إثارة", "psychological" to "نفسي",
    )
    val workTypes = listOf("manhwa" to "مانهوا", "manga" to "مانغا", "manhua" to "مانهوا صينية", "webtoon" to "ويبتون", "other" to "أخرى")
    val statuses = listOf("ongoing" to "مستمر", "completed" to "مكتمل", "hiatus" to "متوقف مؤقتاً", "cancelled" to "ملغى")
    val ageRatings = listOf("general" to "للجميع", "teen" to "+13", "mature" to "+18")
    val reportReasons = listOf("copyright" to "حقوق نشر", "inappropriate" to "محتوى غير لائق", "abuse" to "إساءة", "spam" to "إزعاج", "other" to "سبب آخر")

    fun genreLabel(id: String) = genres.firstOrNull { it.first == id }?.second ?: id
    fun typeLabel(id: String) = workTypes.firstOrNull { it.first == id }?.second ?: id
    fun statusLabel(id: String) = statuses.firstOrNull { it.first == id }?.second ?: id
    fun ageLabel(id: String) = ageRatings.firstOrNull { it.first == id }?.second ?: id

    data class Manhwa(
        val id: String,
        val publisherId: String,
        val publisherName: String,
        val titleAr: String,
        val titleEn: String,
        val altTitles: List<String>,
        val description: String,
        val coverPath: String?,
        val workType: String,
        val completionStatus: String,
        val authorName: String,
        val artistName: String,
        val releaseYear: Int?,
        val ageRating: String,
        val genres: List<String>,
        val language: String,
        val reviewStatus: String,
        val rejectionReason: String?,
        val viewCount: Long,
        val chapterCount: Int,
        val pendingChapters: Int,
        val totalPages: Int,
        val latestChapter: Double?,
        val favoriteCount: Int,
        val isFavorite: Boolean,
        val progressChapterId: String?,
        val progressPage: Int,
    )

    data class Chapter(
        val id: String,
        val manhwaId: String,
        val number: Double,
        val title: String,
        val pageCount: Int,
        val sizeBytes: Long,
        val cbzPath: String,
        val reviewStatus: String,
        val rejectionReason: String?,
    ) {
        val numberLabel: String get() = if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()
        val displayTitle: String get() = if (title.isBlank()) "الفصل $numberLabel" else "الفصل $numberLabel: $title"
    }

    data class OfflineWork(
        val manhwa: Manhwa,
        val chapters: List<Chapter>,
        val localCoverPath: String? = null,
    )

    data class QueueChapter(val chapter: Chapter, val manhwaTitle: String, val publisherName: String)
    data class QueueReport(val id: String, val manhwaId: String, val manhwaTitle: String, val reason: String, val description: String)

    /** Editable metadata of a work. */
    data class Form(
        val titleAr: String,
        val titleEn: String,
        val altTitles: List<String>,
        val description: String,
        val workType: String,
        val completionStatus: String,
        val authorName: String,
        val artistName: String,
        val releaseYear: Int?,
        val ageRating: String,
        val genres: List<String>,
        val language: String = "ar",
    )

    private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key)
    private fun JSONObject.strOrNull(key: String): String? = str(key).takeIf(String::isNotBlank)
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }.filter(String::isNotBlank)

    private fun parseManhwa(o: JSONObject): Manhwa {
        val progress = o.optJSONObject("my_progress")
        return Manhwa(
            id = o.getString("id"),
            publisherId = o.str("publisher_id"),
            publisherName = o.str("publisher_name"),
            titleAr = o.str("title_ar"),
            titleEn = o.str("title_en"),
            altTitles = o.optJSONArray("alt_titles").strings(),
            description = o.str("description"),
            coverPath = o.strOrNull("cover_path"),
            workType = o.str("work_type").ifBlank { "manhwa" },
            completionStatus = o.str("completion_status").ifBlank { "ongoing" },
            authorName = o.str("author_name"),
            artistName = o.str("artist_name"),
            releaseYear = if (o.isNull("release_year")) null else o.optInt("release_year"),
            ageRating = o.str("age_rating").ifBlank { "general" },
            genres = o.optJSONArray("genres").strings(),
            language = o.str("language").ifBlank { "ar" },
            reviewStatus = o.str("review_status").ifBlank { "draft" },
            rejectionReason = o.strOrNull("rejection_reason"),
            viewCount = o.optLong("view_count"),
            chapterCount = o.optInt("chapter_count"),
            pendingChapters = o.optInt("pending_chapters"),
            totalPages = o.optInt("total_pages"),
            latestChapter = if (o.isNull("latest_chapter")) null else o.optDouble("latest_chapter"),
            favoriteCount = o.optInt("favorite_count"),
            isFavorite = o.optBoolean("is_favorite"),
            progressChapterId = progress?.strOrNull("chapter_id"),
            progressPage = progress?.optInt("page_index") ?: 0,
        )
    }

    private fun parseChapter(o: JSONObject) = Chapter(
        id = o.getString("id"),
        manhwaId = o.str("manhwa_id"),
        number = o.optDouble("chapter_number", 0.0),
        title = o.str("title"),
        pageCount = o.optInt("page_count"),
        sizeBytes = o.optLong("size_bytes"),
        cbzPath = o.str("cbz_path"),
        reviewStatus = o.str("review_status"),
        rejectionReason = o.strOrNull("rejection_reason"),
    )

    private fun uid(ctx: Context) = MslSupabase.uid(ctx)

    /** Maps database/storage error codes to user-facing Arabic text. */
    fun friendlyError(code: Int, body: String): String {
        val message = runCatching { JSONObject(body).optString("message") }.getOrDefault("").ifBlank { body }
        return when {
            "cover_required" in message -> "أضف غلافاً للمانهوا قبل الإرسال للمراجعة"
            "chapter_required" in message -> "أضف فصلاً واحداً على الأقل قبل الإرسال للمراجعة"
            "nothing_to_submit" in message -> "لا توجد فصول جديدة لإرسالها"
            "work_limit" in message -> "وصلت إلى الحد الأقصى من الأعمال (30)"
            "chapter_limit" in message -> "وصل العمل إلى الحد الأقصى من الفصول (500)"
            "reason_required" in message -> "اكتب سبب الرفض ليظهر للناشر"
            "status_change_not_allowed" in message -> "لا يمكن تغيير حالة العمل بهذه الطريقة"
            "forbidden" in message || code == 403 || code == 401 -> "ليست لديك صلاحية لتنفيذ هذا الإجراء"
            "23505" in body || code == 409 -> "يوجد فصل بنفس الرقم في هذا العمل. غيّر رقم الفصل."
            code == 413 -> "الملف أكبر من الحد المسموح (50 ميجابايت)"
            else -> "تعذّر تنفيذ الطلب ($code). تحقق من الاتصال وأعد المحاولة."
        }
    }

    private fun rpc(ctx: Context, name: String, body: JSONObject): Pair<Int, String>? {
        val token = MslSupabase.token(ctx) ?: return null
        return MslSupabase.call("POST", "/rest/v1/rpc/$name", body.toString(), token)
    }

    private fun rpcArray(ctx: Context, name: String, body: JSONObject): JSONArray? = runCatching {
        val r = rpc(ctx, name, body) ?: return null
        if (r.first in 200..299) JSONArray(r.second) else null
    }.getOrNull()

    private fun rpcResult(ctx: Context, name: String, body: JSONObject): Result<String> = runCatching {
        val r = rpc(ctx, name, body) ?: error("يلزم تسجيل الدخول")
        if (r.first !in 200..299) error(friendlyError(r.first, r.second))
        r.second
    }

    fun coverUrl(path: String?): String? = path?.takeIf(String::isNotBlank)?.let { "${COMMUNITY_SUPABASE_BASE}/storage/v1/object/public/$COVERS/$it" }

    // ---- Reading ----

    fun list(ctx: Context, scope: String = "public", query: String = "", genre: String? = null, sort: String = "latest"): List<Manhwa> {
        val body = JSONObject().put("p_scope", scope).put("p_query", query.trim()).put("p_sort", sort)
            .put("p_genre", genre ?: JSONObject.NULL).put("p_limit", 60).put("p_offset", 0)
        val rows = rpcArray(ctx, "community_manhwa_list", body) ?: return emptyList()
        val all = List(rows.length()) { parseManhwa(rows.getJSONObject(it)) }
        return if (scope == "public" && MslAdultContentFilter.isEnabled(ctx)) all.filterNot { it.ageRating == "mature" } else all
    }

    fun details(ctx: Context, id: String): Manhwa? {
        val online = runCatching {
            val r = rpc(ctx, "community_manhwa_details", JSONObject().put("p_id", id))
            if (r != null && r.first in 200..299 && r.second.isNotBlank() && r.second.trim() != "null") {
                parseManhwa(JSONObject(r.second))
            } else {
                null
            }
        }.getOrNull()
        // دون اتصال: تفاصيل العمل كما حُفظت وقت التنزيل، بلا أي تبديل.
        return online ?: offlineSnapshot(ctx, id)?.manhwa
    }

    fun chapters(ctx: Context, manhwaId: String): List<Chapter> {
        val rows = rpcArray(ctx, "community_manhwa_chapter_list", JSONObject().put("p_id", manhwaId))
        if (rows != null) return List(rows.length()) { parseChapter(rows.getJSONObject(it)) }
        return offlineSnapshot(ctx, manhwaId)?.chapters.orEmpty()
    }

    /** نسخة العمل المحفوظة وقت التنزيل (التفاصيل الكاملة + الفصول المنزلة) دون أي تعديل على بياناته. */
    fun offlineSnapshot(ctx: Context, manhwaId: String): OfflineWork? =
        downloadedWorks(ctx).firstOrNull { it.manhwa.id == manhwaId }

    fun incrementView(ctx: Context, id: String) {
        runCatching { rpc(ctx, "community_manhwa_increment_view", JSONObject().put("p_id", id)) }
    }

    fun setFavorite(ctx: Context, id: String, add: Boolean): Boolean = runCatching {
        val token = MslSupabase.token(ctx) ?: return false
        val user = uid(ctx).takeIf(String::isNotBlank) ?: return false
        if (add) {
            val body = JSONObject().put("user_id", user).put("manhwa_id", id).toString()
            MslSupabase.call("POST", "/rest/v1/community_manhwa_favorites", body, token, "resolution=ignore-duplicates,return=minimal").first in 200..299
        } else {
            MslSupabase.call("DELETE", "/rest/v1/community_manhwa_favorites?user_id=eq.$user&manhwa_id=eq.$id", null, token).first in 200..299
        }
    }.getOrDefault(false)

    fun saveProgress(ctx: Context, manhwaId: String, chapterId: String, pageIndex: Int) {
        runCatching {
            val token = MslSupabase.token(ctx) ?: return
            val user = uid(ctx).takeIf(String::isNotBlank) ?: return
            val body = JSONObject().put("user_id", user).put("manhwa_id", manhwaId).put("chapter_id", chapterId)
                .put("page_index", pageIndex.coerceAtLeast(0)).put("updated_at", java.time.Instant.now().toString()).toString()
            MslSupabase.call("POST", "/rest/v1/community_manhwa_progress?on_conflict=user_id,manhwa_id", body, token, "resolution=merge-duplicates,return=minimal")
        }
    }

    fun report(ctx: Context, manhwaId: String, chapterId: String?, reason: String, description: String): Result<Unit> = runCatching {
        val token = MslSupabase.token(ctx) ?: error("يلزم تسجيل الدخول للإبلاغ")
        val body = JSONObject().put("reporter_id", uid(ctx)).put("manhwa_id", manhwaId)
            .put("chapter_id", chapterId ?: JSONObject.NULL).put("reason", reason).put("description", description.take(1000)).toString()
        val r = MslSupabase.call("POST", "/rest/v1/community_manhwa_reports", body, token, "return=minimal")
        if (r.first !in 200..299) error(friendlyError(r.first, r.second))
    }

    // ---- Publishing ----

    private fun formJson(form: Form, publisherName: String, coverPath: String?): JSONObject = JSONObject()
        .put("publisher_name", publisherName.take(80))
        .put("title_ar", form.titleAr.trim()).put("title_en", form.titleEn.trim())
        .put("alt_titles", JSONArray(form.altTitles.map(String::trim).filter(String::isNotBlank).take(10)))
        .put("description", form.description.trim()).put("work_type", form.workType)
        .put("completion_status", form.completionStatus).put("author_name", form.authorName.trim())
        .put("artist_name", form.artistName.trim()).put("release_year", form.releaseYear ?: JSONObject.NULL)
        .put("age_rating", form.ageRating).put("genres", JSONArray(form.genres.take(6))).put("language", form.language)
        .apply { if (!coverPath.isNullOrBlank()) put("cover_path", coverPath) }

    fun saveManhwa(ctx: Context, existing: Manhwa?, form: Form, coverPath: String?): Result<String> = runCatching {
        val token = MslSupabase.token(ctx) ?: error("يلزم تسجيل الدخول للنشر")
        val publisherName = MslCloudSync.profile(ctx)?.name.orEmpty()
        val body = formJson(form, publisherName, coverPath ?: existing?.coverPath)
        if (existing == null) body.put("publisher_id", uid(ctx)).put("review_status", "draft")
        val path = if (existing == null) "/rest/v1/community_manhwa" else "/rest/v1/community_manhwa?id=eq.${existing.id}"
        val r = MslSupabase.call(if (existing == null) "POST" else "PATCH", path, body.toString(), token, "return=representation")
        if (r.first !in 200..299) error(friendlyError(r.first, r.second))
        JSONArray(r.second).optJSONObject(0)?.getString("id") ?: existing?.id ?: error("تعذّر حفظ العمل")
    }

    fun deleteManhwa(ctx: Context, manhwa: Manhwa, chapters: List<Chapter>): Boolean = runCatching {
        val token = MslSupabase.token(ctx) ?: return false
        val ok = MslSupabase.call("DELETE", "/rest/v1/community_manhwa?id=eq.${manhwa.id}", null, token).first in 200..299
        if (ok) {
            chapters.forEach { deleteObject(token, CBZ, it.cbzPath) }
            manhwa.coverPath?.let { deleteObject(token, COVERS, it) }
        }
        ok
    }.getOrDefault(false)

    fun submit(ctx: Context, manhwaId: String): Result<Int> =
        rpcResult(ctx, "community_manhwa_submit", JSONObject().put("p_id", manhwaId)).map { runCatching { JSONObject(it).optInt("submitted_chapters") }.getOrDefault(0) }

    /** Reads, scales and uploads a cover (JPEG, max 800px, under 2 MB). Returns the storage path. */
    fun uploadCover(ctx: Context, uri: Uri): Result<String> = runCatching {
        val token = MslSupabase.token(ctx) ?: error("يلزم تسجيل الدخول")
        val source = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: error("تعذّر قراءة الصورة")
        val ratio = minOf(800f / source.width.coerceAtLeast(1), 1200f / source.height.coerceAtLeast(1), 1f)
        val bitmap = if (ratio < 1f) Bitmap.createScaledBitmap(source, (source.width * ratio).toInt(), (source.height * ratio).toInt(), true) else source
        var quality = 85
        var bytes: ByteArray
        do {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            quality -= 10
        } while (bytes.size > MAX_COVER_BYTES && quality > 30)
        if (bytes.size > MAX_COVER_BYTES) error("الغلاف كبير جداً. اختر صورة أصغر.")
        val path = "${uid(ctx)}/${UUID.randomUUID()}.jpg"
        val code = upload(token, COVERS, path, "image/jpeg", bytes.size.toLong(), bytes.inputStream(), null)
        if (code !in 200..299) error(friendlyError(code, ""))
        path
    }

    data class PickedCbz(val uri: Uri, val name: String, val sizeBytes: Long)

    fun describePicked(ctx: Context, uri: Uri): PickedCbz {
        var name = "chapter.cbz"
        var size = -1L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(OpenableColumns.SIZE)
                if (n >= 0) name = c.getString(n) ?: name
                if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
            }
        }
        return PickedCbz(uri, name, size)
    }

    /** Guesses a chapter number from names like "Chapter 12.cbz" or "ch_3.5.cbz". */
    fun guessChapterNumber(fileName: String): Double? =
        Regex("(\\d+(?:\\.\\d+)?)").findAll(fileName.substringBeforeLast('.')).lastOrNull()?.value?.toDoubleOrNull()?.takeIf { it > 0 }

    fun inspect(ctx: Context, picked: PickedCbz): Result<CbzInspector.Info> = runCatching {
        if (picked.sizeBytes > MAX_CBZ_BYTES) error("حجم الملف أكبر من 50 ميجابايت")
        val stream = ctx.contentResolver.openInputStream(picked.uri) ?: error("تعذّر فتح الملف")
        CbzInspector.inspect(stream, picked.sizeBytes).getOrThrow()
    }

    fun uploadChapter(
        ctx: Context,
        manhwaId: String,
        picked: PickedCbz,
        info: CbzInspector.Info,
        number: Double,
        title: String,
        onProgress: (Float) -> Unit,
    ): Result<Chapter> = runCatching {
        val token = MslSupabase.token(ctx) ?: error("يلزم تسجيل الدخول")
        val size = picked.sizeBytes.takeIf { it > 0 } ?: info.sizeBytes
        val path = "${uid(ctx)}/$manhwaId/${UUID.randomUUID()}.cbz"
        val stream = ctx.contentResolver.openInputStream(picked.uri) ?: error("تعذّر فتح الملف")
        val code = stream.use { upload(token, CBZ, path, "application/vnd.comicbook+zip", size, it, onProgress) }
        if (code !in 200..299) error(friendlyError(code, ""))
        val body = JSONObject().put("manhwa_id", manhwaId).put("chapter_number", number).put("title", title.trim().take(160))
            .put("cbz_path", path).put("page_count", info.pageCount).put("size_bytes", size).put("review_status", "draft")
        val r = MslSupabase.call("POST", "/rest/v1/community_manhwa_chapters", body.toString(), token, "return=representation")
        if (r.first !in 200..299) {
            deleteObject(token, CBZ, path)
            error(friendlyError(r.first, r.second))
        }
        parseChapter(JSONArray(r.second).getJSONObject(0))
    }

    fun deleteChapter(ctx: Context, chapter: Chapter): Boolean = runCatching {
        val token = MslSupabase.token(ctx) ?: return false
        val ok = MslSupabase.call("DELETE", "/rest/v1/community_manhwa_chapters?id=eq.${chapter.id}", null, token).first in 200..299
        if (ok) deleteObject(token, CBZ, chapter.cbzPath)
        ok
    }.getOrDefault(false)

    fun updateChapterMeta(ctx: Context, chapter: Chapter, number: Double, title: String): Result<Unit> = runCatching {
        val token = MslSupabase.token(ctx) ?: error("يلزم تسجيل الدخول")
        val body = JSONObject().put("chapter_number", number).put("title", title.trim().take(160)).toString()
        val r = MslSupabase.call("PATCH", "/rest/v1/community_manhwa_chapters?id=eq.${chapter.id}", body, token, "return=minimal")
        if (r.first !in 200..299) error(friendlyError(r.first, r.second))
    }

    // ---- Moderation ----

    fun isModerator(ctx: Context): Boolean = MslAdmin.hasPermission(ctx, "resolve_reports")

    fun pendingWorks(ctx: Context): List<Manhwa> = list(ctx, scope = "pending")

    fun pendingChapters(ctx: Context): List<QueueChapter> {
        val rows = rpcArray(ctx, "community_manhwa_admin_queue", JSONObject().put("p_kind", "chapter")) ?: return emptyList()
        return List(rows.length()) {
            val o = rows.getJSONObject(it)
            QueueChapter(parseChapter(o), o.str("title_ar"), o.str("publisher_name"))
        }
    }

    fun openReports(ctx: Context): List<QueueReport> {
        val rows = rpcArray(ctx, "community_manhwa_admin_queue", JSONObject().put("p_kind", "report")) ?: return emptyList()
        return List(rows.length()) {
            val o = rows.getJSONObject(it)
            QueueReport(o.getString("id"), o.str("manhwa_id"), o.str("title_ar"), o.str("reason"), o.str("description"))
        }
    }

    fun review(ctx: Context, kind: String, id: String, approve: Boolean, reason: String?): Result<Unit> =
        rpcResult(ctx, "community_manhwa_review", JSONObject().put("p_kind", kind).put("p_id", id).put("p_approve", approve).put("p_reason", reason ?: JSONObject.NULL)).map { }

    // ---- Files ----

    private fun cacheDir(ctx: Context) = File(ctx.cacheDir, "manhwa_cbz").apply { mkdirs() }

    private fun offlineDir(ctx: Context) = File(ctx.filesDir, "community_manhwa_chapters").apply { mkdirs() }

    private fun validCbz(file: File): Boolean {
        if (!file.exists() || file.length() <= 0) return false
        val book = CbzBook.open(file) ?: return false
        book.close()
        return true
    }

    /** True when a persistent offline copy exists (not just a disposable reader cache). */
    fun isChapterDownloaded(ctx: Context, chapter: Chapter): Boolean =
        validCbz(File(offlineDir(ctx), "${chapter.id}.cbz"))

    /** Explicit user download: persist the chapter under filesDir so Android cache cleanup cannot remove it. */
    fun downloadChapterForOffline(
        ctx: Context,
        chapter: Chapter,
        onProgress: (Float) -> Unit = {},
        manhwa: Manhwa? = null,
    ): Result<File> {
        val result = downloadTo(ctx, chapter, File(offlineDir(ctx), "${chapter.id}.cbz"), onProgress, persistent = true)
        if (result.isSuccess && manhwa != null) {
            runCatching { rememberOfflineDownload(ctx, manhwa, chapter) }
            MslCache.pinContaining(manhwa.id)
        }
        return result
    }

    /** Returns only community works whose saved CBZ files still exist locally. */
    fun downloadedWorks(ctx: Context): List<OfflineWork> = runCatching {
        val index = File(ctx.filesDir, "community_manhwa_downloads/index.json")
        if (!index.isFile) return emptyList()
        val rows = JSONArray(index.readText(Charsets.UTF_8))
        buildList {
            repeat(rows.length()) { indexInRows ->
                val row = rows.optJSONObject(indexInRows) ?: return@repeat
                val manhwaObject = row.optJSONObject("manhwa") ?: return@repeat
                val work = parseManhwa(manhwaObject)
                val chapterRows = row.optJSONArray("chapters") ?: JSONArray()
                val chapters = buildList {
                    repeat(chapterRows.length()) { chapterIndex ->
                        val chapterObject = chapterRows.optJSONObject(chapterIndex) ?: return@repeat
                        val chapter = runCatching { parseChapter(chapterObject) }.getOrNull() ?: return@repeat
                        if (validCbz(File(offlineDir(ctx), "${chapter.id}.cbz"))) add(chapter)
                    }
                }.sortedBy { it.number }
                if (chapters.isNotEmpty()) {
                    add(OfflineWork(work, chapters, row.optString("local_cover_path").takeIf(String::isNotBlank)))
                }
            }
        }.sortedBy { it.manhwa.titleAr.lowercase() }
    }.getOrDefault(emptyList())

    /** يجلب ويثبّت تفاصيل وفصول كل عمل منزَّل (عند توفر الإنترنت) ليفتح دون اتصال بصفحته الأصلية كاملة. */
    fun warmDownloadedWorks(ctx: Context) {
        runCatching {
            downloadedWorks(ctx).forEach { work ->
                val id = work.manhwa.id
                if (!MslCache.hasPinned(id)) {
                    runCatching { rpc(ctx, "community_manhwa_details", JSONObject().put("p_id", id)) }
                    runCatching { rpcArray(ctx, "community_manhwa_chapter_list", JSONObject().put("p_id", id)) }
                }
                MslCache.pinContaining(id)
            }
        }
    }

    /** Rebuilds missing local metadata for CBZ files downloaded by app versions before the offline index existed. */
    fun backfillDownloadedWorks(ctx: Context) {
        val token = MslSupabase.token(ctx) ?: return
        val localFiles = offlineDir(ctx).listFiles { file -> file.isFile && file.extension.equals("cbz", ignoreCase = true) }
            ?.filter(::validCbz) ?: return
        if (localFiles.isEmpty()) return

        val index = File(ctx.filesDir, "community_manhwa_downloads/index.json")
        val indexedIds = runCatching {
            val rows = JSONArray(index.readText(Charsets.UTF_8))
            buildSet {
                repeat(rows.length()) { rowIndex ->
                    val chapters = rows.optJSONObject(rowIndex)?.optJSONArray("chapters") ?: return@repeat
                    repeat(chapters.length()) { chapterIndex ->
                        chapters.optJSONObject(chapterIndex)?.optString("id")?.takeIf(String::isNotBlank)?.let { add(it) }
                    }
                }
            }
        }.getOrDefault(emptySet())
        val missing = localFiles.filter { it.nameWithoutExtension !in indexedIds &&
            runCatching { UUID.fromString(it.nameWithoutExtension) }.isSuccess }
        if (missing.isEmpty()) return

        missing.map { it.nameWithoutExtension }.chunked(80).forEach batchLoop@{ ids ->
            val path = "/rest/v1/community_manhwa_chapters?select=id,manhwa_id,chapter_number,title,page_count,size_bytes,cbz_path,review_status,rejection_reason&id=in.(${ids.joinToString(",")})"
            val response = MslSupabase.call("GET", path, null, token)
            if (response.first !in 200..299) return@batchLoop
            val chapters = runCatching {
                val rows = JSONArray(response.second)
                List(rows.length()) { parseChapter(rows.getJSONObject(it)) }
            }.getOrDefault(emptyList())
            chapters.groupBy { it.manhwaId }.forEach workLoop@{ (manhwaId, workChapters) ->
                val work = details(ctx, manhwaId) ?: return@workLoop
                workChapters.filter { chapter -> File(offlineDir(ctx), "${chapter.id}.cbz").let(::validCbz) }
                    .forEach { chapter -> runCatching { rememberOfflineDownload(ctx, work, chapter) } }
            }
        }
    }

    @Synchronized
    private fun rememberOfflineDownload(ctx: Context, manhwa: Manhwa, chapter: Chapter) {
        val directory = File(ctx.filesDir, "community_manhwa_downloads").apply { mkdirs() }
        val index = File(directory, "index.json")
        val existing = if (index.isFile) runCatching { JSONArray(index.readText(Charsets.UTF_8)) }.getOrNull() else null
        val rows = mutableListOf<JSONObject>()
        if (existing != null) repeat(existing.length()) { rows += existing.optJSONObject(it) ?: JSONObject() }
        val old = rows.firstOrNull { it.optJSONObject("manhwa")?.optString("id") == manhwa.id }
        val chapters = old?.optJSONArray("chapters") ?: JSONArray()
        val updated = JSONArray()
        var alreadySaved = false
        repeat(chapters.length()) { idx ->
            val item = chapters.optJSONObject(idx) ?: return@repeat
            if (item.optString("id") == chapter.id) alreadySaved = true
            updated.put(item)
        }
        if (!alreadySaved) updated.put(chapterJson(chapter))
        val localCover = old?.optString("local_cover_path")?.takeIf(String::isNotBlank)
            ?: cacheCoverForOffline(ctx, manhwa.id, coverUrl(manhwa.coverPath))
        val row = JSONObject()
            .put("manhwa", manhwaJson(manhwa))
            .put("chapters", updated)
            .put("local_cover_path", localCover ?: JSONObject.NULL)
        rows.removeAll { it.optJSONObject("manhwa")?.optString("id") == manhwa.id }
        rows.add(0, row)
        val output = JSONArray().apply { rows.forEach(::put) }
        index.writeText(output.toString(), Charsets.UTF_8)
    }

    private fun manhwaJson(work: Manhwa) = JSONObject()
        .put("id", work.id)
        .put("publisher_id", work.publisherId)
        .put("publisher_name", work.publisherName)
        .put("title_ar", work.titleAr)
        .put("title_en", work.titleEn)
        .put("alt_titles", JSONArray(work.altTitles))
        .put("description", work.description)
        .put("cover_path", work.coverPath ?: JSONObject.NULL)
        .put("work_type", work.workType)
        .put("completion_status", work.completionStatus)
        .put("author_name", work.authorName)
        .put("artist_name", work.artistName)
        .put("release_year", work.releaseYear ?: JSONObject.NULL)
        .put("age_rating", work.ageRating)
        .put("genres", JSONArray(work.genres))
        .put("language", work.language)
        .put("review_status", work.reviewStatus)
        .put("rejection_reason", work.rejectionReason ?: JSONObject.NULL)
        .put("view_count", work.viewCount)
        .put("chapter_count", work.chapterCount)
        .put("pending_chapters", work.pendingChapters)
        .put("total_pages", work.totalPages)
        .put("latest_chapter", work.latestChapter ?: JSONObject.NULL)
        .put("favorite_count", work.favoriteCount)
        .put("is_favorite", work.isFavorite)
        .put("progress_chapter_id", work.progressChapterId ?: JSONObject.NULL)
        .put("progress_page", work.progressPage)

    private fun chapterJson(chapter: Chapter) = JSONObject()
        .put("id", chapter.id)
        .put("manhwa_id", chapter.manhwaId)
        .put("chapter_number", chapter.number)
        .put("title", chapter.title)
        .put("page_count", chapter.pageCount)
        .put("size_bytes", chapter.sizeBytes)
        .put("cbz_path", chapter.cbzPath)
        .put("review_status", chapter.reviewStatus)
        .put("rejection_reason", chapter.rejectionReason ?: JSONObject.NULL)

    private fun cacheCoverForOffline(ctx: Context, id: String, url: String?): String? = runCatching {
        if (url.isNullOrBlank()) return null
        val directory = File(ctx.filesDir, "community_manhwa_covers").apply { mkdirs() }
        val safeId = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val target = File(directory, "$safeId.cover")
        if (target.isFile && target.length() > 0) return target.absolutePath
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        connection.inputStream.use { input ->
            val temp = File(directory, "$safeId.cover.part")
            temp.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 3 * 1024 * 1024) return null
                    output.write(buffer, 0, count)
                }
            }
            if (temp.isFile && temp.length() > 0 && temp.renameTo(target)) target.absolutePath else null
        }.also { connection.disconnect() }
    }.getOrNull()

    /** Opens a persistent download first, otherwise downloads/reuses the short-lived reader cache. */
    fun downloadChapter(ctx: Context, chapter: Chapter, onProgress: (Float) -> Unit = {}): Result<File> {
        val offline = File(offlineDir(ctx), "${chapter.id}.cbz")
        if (validCbz(offline)) return Result.success(offline)
        val cached = File(cacheDir(ctx), "${chapter.id}.cbz")
        if (validCbz(cached)) return Result.success(cached)
        return downloadTo(ctx, chapter, cached, onProgress, persistent = false)
    }

    private fun downloadTo(
        ctx: Context,
        chapter: Chapter,
        target: File,
        onProgress: (Float) -> Unit,
        persistent: Boolean,
    ): Result<File> = runCatching {
        if (validCbz(target)) return@runCatching target
        val token = MslSupabase.token(ctx) ?: error("يلزم تسجيل الدخول")
        val connection = URL("${COMMUNITY_SUPABASE_BASE}/storage/v1/object/authenticated/$CBZ/${chapter.cbzPath}").openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.setRequestProperty("apikey", COMMUNITY_SUPABASE_KEY)
        connection.setRequestProperty("Authorization", "Bearer $token")
        val code = try {
            connection.responseCode
        } catch (offline: IOException) {
            error("لا يوجد اتصال بالإنترنت، وهذا الفصل غير محمّل على جهازك.")
        }
        if (code !in 200..299) error(friendlyError(code, connection.errorStream?.bufferedReader()?.readText().orEmpty()))
        val total = connection.contentLengthLong.takeIf { it > 0 } ?: chapter.sizeBytes
        if (target.exists()) target.delete()
        val temp = File(target.parentFile, "${chapter.id}.part")
        connection.inputStream.use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024)
                var done = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        if (!temp.renameTo(target)) error("تعذّر حفظ الملف محلياً")
        if (!validCbz(target)) {
            target.delete()
            error("ملف الفصل تالف أو غير صالح")
        }
        if (!persistent) trimCache(ctx, keep = target)
        target
    }

    private fun trimCache(ctx: Context, keep: File) {
        val files = cacheDir(ctx).listFiles { f -> f.extension == "cbz" }?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        files.forEachIndexed { index, f ->
            total += f.length()
            if (f != keep && (index >= 8 || total > 300L * 1024 * 1024)) f.delete()
        }
    }

    private fun upload(token: String, bucket: String, path: String, mime: String, size: Long, input: InputStream, onProgress: ((Float) -> Unit)?): Int {
        val connection = URL("${COMMUNITY_SUPABASE_BASE}/storage/v1/object/$bucket/$path").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 15000
        connection.readTimeout = 60000
        connection.doOutput = true
        connection.setRequestProperty("apikey", COMMUNITY_SUPABASE_KEY)
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", mime)
        connection.setRequestProperty("x-upsert", "false")
        connection.setFixedLengthStreamingMode(size)
        connection.outputStream.use { output ->
            val buffer = ByteArray(32 * 1024)
            var done = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                done += read
                if (size > 0) onProgress?.invoke((done.toFloat() / size).coerceIn(0f, 1f))
            }
        }
        val code = connection.responseCode
        runCatching { (if (code in 200..299) connection.inputStream else connection.errorStream)?.close() }
        return code
    }

    private fun deleteObject(token: String, bucket: String, path: String) {
        runCatching {
            val connection = URL("${COMMUNITY_SUPABASE_BASE}/storage/v1/object/$bucket/$path").openConnection() as HttpURLConnection
            connection.requestMethod = "DELETE"
            connection.setRequestProperty("apikey", COMMUNITY_SUPABASE_KEY)
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.responseCode
            connection.disconnect()
        }
    }
}
