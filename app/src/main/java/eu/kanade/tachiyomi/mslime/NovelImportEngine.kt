package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipInputStream

class ImportException(message: String) : Exception(message)

/** ما استُخرج من الملف قبل التنظيف. PDF/TXT يملأ [pages]، وEPUB يملأ [sections]. */
data class ExtractedDocument(
    val format: String,
    val title: String?,
    val author: String?,
    val pages: List<String>,
    val sections: List<Pair<String?, String>>?,
    val pageCount: Int,
)

data class PickedFile(val name: String, val size: Long)

object NovelFileExtractor {
    fun describe(ctx: Context, uri: Uri): PickedFile {
        var name = "ملف"
        var size = -1L
        runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = c.getString(n) ?: name
                    if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                }
            }
        }
        return PickedFile(name, size)
    }

    private fun formatOf(ctx: Context, uri: Uri, name: String): String {
        val lower = name.lowercase()
        val mime = ctx.contentResolver.getType(uri).orEmpty().lowercase()
        return when {
            lower.endsWith(".pdf") || mime == "application/pdf" -> "pdf"
            lower.endsWith(".epub") || mime == "application/epub+zip" -> "epub"
            lower.endsWith(".txt") || mime.startsWith("text/") -> "txt"
            else -> throw ImportException("نوع الملف غير مدعوم. اختر PDF أو EPUB أو TXT.")
        }
    }

    suspend fun extract(ctx: Context, uri: Uri, file: PickedFile, onProgress: (Int, Int) -> Unit): ExtractedDocument {
        if (file.size > NovelImportLimits.MAX_FILE_BYTES) {
            throw ImportException("حجم الملف يتجاوز ${NovelImportLimits.MAX_FILE_BYTES / (1024 * 1024)}MB.")
        }
        return when (formatOf(ctx, uri, file.name)) {
            "pdf" -> extractPdf(ctx, uri, onProgress)
            "epub" -> extractEpub(ctx, uri)
            else -> extractTxt(ctx, uri)
        }
    }

    private suspend fun extractPdf(ctx: Context, uri: Uri, onProgress: (Int, Int) -> Unit): ExtractedDocument =
        withContext(Dispatchers.IO) {
            PDFBoxResourceLoader.init(ctx.applicationContext)
            val input = ctx.contentResolver.openInputStream(uri) ?: throw ImportException("تعذّر فتح الملف.")
            input.use { stream ->
                val doc = try {
                    PDDocument.load(stream, MemoryUsageSetting.setupTempFileOnly())
                } catch (e: IOException) {
                    val msg = e.message.orEmpty().lowercase()
                    if ("password" in msg) throw ImportException("الملف محمي بكلمة مرور.")
                    throw ImportException("الملف تالف أو ليس PDF صالحًا.")
                }
                doc.use {
                    if (doc.isEncrypted) throw ImportException("الملف محمي بكلمة مرور.")
                    val total = doc.numberOfPages
                    if (total < 1) throw ImportException("الملف لا يحتوي صفحات.")
                    if (total > NovelImportLimits.MAX_PDF_PAGES) {
                        throw ImportException("عدد الصفحات ($total) يتجاوز الحد ${NovelImportLimits.MAX_PDF_PAGES}. قسّم الملف إلى أجزاء.")
                    }
                    val stripper = PDFTextStripper()
                    stripper.sortByPosition = true
                    val pages = ArrayList<String>(total)
                    var chars = 0L
                    for (p in 1..total) {
                        ensureActive()
                        stripper.startPage = p
                        stripper.endPage = p
                        val text = stripper.getText(doc).orEmpty()
                        chars += text.trim().length
                        pages += text
                        onProgress(p, total)
                    }
                    if (chars < total * 30L) {
                        throw ImportException(
                            "لا يحتوي الملف على نص قابل للاستخراج (يبدو ممسوحًا ضوئيًا). " +
                                "هذه النسخة لا تدعم التعرّف على النص من الصور. استخدم ملفًا نصيًا أو EPUB.",
                        )
                    }
                    val info = doc.documentInformation
                    ExtractedDocument(
                        format = "pdf",
                        title = info?.title?.trim()?.takeIf { it.isNotBlank() },
                        author = info?.author?.trim()?.takeIf { it.isNotBlank() },
                        pages = pages,
                        sections = null,
                        pageCount = total,
                    )
                }
            }
        }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1256"))
        }
    }

    private suspend fun extractTxt(ctx: Context, uri: Uri): ExtractedDocument = withContext(Dispatchers.IO) {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw ImportException("تعذّر فتح الملف.")
        val text = decodeText(bytes)
        if (text.trim().length < 200) throw ImportException("الملف فارغ أو قصير جدًا.")
        ExtractedDocument("txt", null, null, listOf(text), null, 1)
    }

    private fun resolvePath(baseDir: String, href: String): String {
        val decoded = runCatching { URLDecoder.decode(href.substringBefore('#'), "UTF-8") }.getOrDefault(href)
        val parts = ArrayList<String>()
        (if (baseDir.isEmpty()) decoded else "$baseDir/$decoded").split('/').forEach { seg ->
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += seg
            }
        }
        return parts.joinToString("/")
    }

    private suspend fun extractEpub(ctx: Context, uri: Uri): ExtractedDocument = withContext(Dispatchers.IO) {
        val entries = HashMap<String, ByteArray>()
        var total = 0L
        val input = ctx.contentResolver.openInputStream(uri) ?: throw ImportException("تعذّر فتح الملف.")
        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    ensureActive()
                    if (!entry.isDirectory) {
                        val lower = entry.name.lowercase()
                        if (lower.endsWith(".xhtml") || lower.endsWith(".html") || lower.endsWith(".htm") ||
                            lower.endsWith(".opf") || lower.endsWith(".xml")
                        ) {
                            val bytes = zip.readBytes()
                            total += bytes.size
                            if (total > 120L * 1024 * 1024) throw ImportException("محتوى EPUB كبير جدًا.")
                            entries[entry.name] = bytes
                        }
                    }
                    entry = zip.nextEntry
                }
            }
        } catch (e: IOException) {
            throw ImportException("ملف EPUB تالف.")
        }
        val containerXml = entries["META-INF/container.xml"]?.let { Jsoup.parse(String(it, Charsets.UTF_8), "", Parser.xmlParser()) }
        val opfPath = containerXml?.selectFirst("rootfile")?.attr("full-path")?.takeIf { it.isNotBlank() }
            ?: entries.keys.firstOrNull { it.lowercase().endsWith(".opf") }
            ?: throw ImportException("ملف EPUB غير صالح (لا يوجد ملف OPF).")
        val opf = Jsoup.parse(String(entries[opfPath] ?: throw ImportException("ملف EPUB غير صالح."), Charsets.UTF_8), "", Parser.xmlParser())
        val baseDir = opfPath.substringBeforeLast('/', "")
        val manifest = opf.select("manifest > item").associate { it.attr("id") to it }
        val spine = opf.select("spine > itemref").map { it.attr("idref") }
        val sections = ArrayList<Pair<String?, String>>()
        spine.forEach { idref ->
            ensureActive()
            val item = manifest[idref] ?: return@forEach
            if (item.attr("properties").contains("nav")) return@forEach
            val path = resolvePath(baseDir, item.attr("href"))
            val bytes = entries[path] ?: return@forEach
            val html = Jsoup.parse(String(bytes, Charsets.UTF_8))
            val body = html.body()
            val title = body.selectFirst("h1, h2, h3")?.text()?.trim()?.takeIf { it.isNotBlank() }
                ?: html.title().trim().takeIf { it.isNotBlank() }
            val blocks = body.select("p, h1, h2, h3, h4, h5, h6, li, pre").map { it.text().trim() }.filter { it.isNotBlank() }
            val text = if (blocks.isEmpty()) body.wholeText().trim() else blocks.joinToString("\n\n")
            if (text.length >= 80) sections += title to text
        }
        if (sections.isEmpty()) throw ImportException("لم يُعثر على نص داخل ملف EPUB.")
        val docTitle = opf.getElementsByTag("dc:title").firstOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }
        val docAuthor = opf.getElementsByTag("dc:creator").firstOrNull()?.text()?.trim()?.takeIf { it.isNotBlank() }
        ExtractedDocument("epub", docTitle, docAuthor, emptyList(), sections, sections.size)
    }

    /** غلاف مقترح من الصفحة الأولى لملف PDF (JPEG بصيغة data URI وبحجم لا يتجاوز 1MB). */
    suspend fun renderPdfCover(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount < 1) return@runCatching null
                    renderer.openPage(0).use { page ->
                        val width = 640
                        val height = (width.toFloat() * page.height / page.width).toInt().coerceIn(200, 1200)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        var quality = 82
                        var bytes: ByteArray
                        do {
                            val out = ByteArrayOutputStream()
                            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                            bytes = out.toByteArray()
                            quality -= 12
                        } while (bytes.size > 1024 * 1024 && quality > 30)
                        if (bytes.size > 1024 * 1024) null else "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                    }
                }
            }
        }.getOrNull()
    }
}

/** تنظيف + تقسيم + ترقيم في خطوة واحدة (تُشغَّل على Dispatchers.Default). */
object NovelImportPipeline {
    fun process(doc: ExtractedDocument, startNumber: Int, forceSequential: Boolean): NovelChapterSplitter.SplitResult {
        val raw = if (doc.sections != null) {
            NovelChapterSplitter.fromSections(doc.sections)
        } else {
            val text = NovelTextCleaner.clean(doc.pages)
            NovelChapterSplitter.splitText(text)
        }
        if (raw.isEmpty()) throw ImportException("لم يُستخرج أي نص صالح من الملف.")
        val result = NovelChapterSplitter.number(raw, startNumber, forceSequential)
        val extra = ArrayList<String>(result.warnings)
        val headingBased = raw.count { it.parsedNumber != null }
        if (doc.sections == null && headingBased < 2) {
            extra += "لم تُكتشف عناوين فصول واضحة، فقُسّم النص تلقائيًا إلى أجزاء متساوية تقريبًا. راجع العناوين قبل النشر."
        }
        return result.copy(warnings = extra)
    }
}

enum class ImportPublishMode { PUBLISH_NOW, DRAFT, SCHEDULED }

data class ImportOptions(
    val mode: ImportPublishMode,
    val immediateCount: Int,
    val perDay: Int,
    val freeCount: Int,
    val publishNovel: Boolean,
)

data class ImportSummary(
    val sent: Int,
    val inserted: Int,
    val skippedExisting: Int,
    val published: Int,
    val underReview: Int,
    val scheduled: Int,
)

object NovelImportApi {
    private const val MIGRATION_HINT =
        "قاعدة البيانات تحتاج تحديثًا. طبّق ملف 20261213000000_novel_import.sql على مشروع Supabase ثم أعد المحاولة."

    /** أرقام الفصول الموجودة للرواية (حتى 1000) لتجاهلها واستئناف رفع منقطع. */
    fun existingNumbers(ctx: Context, novelId: String): Set<Int> {
        val tok = MslSupabase.token(ctx) ?: return emptySet()
        val r = MslSupabase.call(
            "GET",
            "/rest/v1/community_novel_chapters?select=chapter_number&novel_id=eq.$novelId&order=chapter_number.asc&limit=1000",
            null,
            tok,
        )
        if (r.first !in 200..299) return emptySet()
        val rows = JSONArray(r.second)
        return (0 until rows.length()).map { rows.getJSONObject(it).optInt("chapter_number") }.toSet()
    }

    fun updateTitle(ctx: Context, novelId: String, title: String): Boolean {
        val tok = MslSupabase.token(ctx) ?: return false
        val body = JSONObject().put("title", title.trim().take(120)).toString()
        return MslSupabase.call("PATCH", "/rest/v1/community_novels?id=eq.$novelId", body, tok).first in 200..299
    }

    fun updateCover(ctx: Context, novelId: String, coverData: String): Boolean {
        val tok = MslSupabase.token(ctx) ?: return false
        val body = JSONObject().put("cover_path", coverData).toString()
        return MslSupabase.call("PATCH", "/rest/v1/community_novels?id=eq.$novelId", body, tok).first in 200..299
    }

    private fun friendlyError(code: Int, body: String): String = when {
        code == 401 || code == 403 -> "انتهت الجلسة أو لا تملك صلاحية على هذه الرواية. سجّل الدخول وأعد المحاولة."
        body.contains("daily chapter limit") -> "بلغت الحد اليومي (600 فصل). الفصول المحفوظة لن تتكرر، أكمل غدًا بإعادة رفع الملف نفسه."
        body.contains("import_batch") || body.contains("PGRST204") || body.contains("free_chapter_count") -> MIGRATION_HINT
        code == 0 -> "تعذّر الاتصال بالخادم. تحقق من الإنترنت وأعد المحاولة."
        code == 400 -> "رفض الخادم أحد الفصول (قد يتجاوز الحد المسموح). راجع الفصول الطويلة."
        else -> "فشل النشر ($code)."
    }

    private fun postBatch(ctx: Context, tok: String, rows: JSONArray): Result<Int> {
        var attempt = 0
        while (true) {
            attempt++
            val r = MslSupabase.call(
                "POST",
                "/rest/v1/community_novel_chapters?on_conflict=novel_id,chapter_number&select=chapter_number",
                rows.toString(),
                tok,
                "resolution=ignore-duplicates,return=representation",
                readTimeoutMillis = 90_000,
            )
            if (r.first in 200..299) {
                val inserted = runCatching { JSONArray(r.second).length() }.getOrDefault(rows.length())
                return Result.success(inserted)
            }
            val retryable = r.first == 0 || r.first in 500..599
            if (!retryable || attempt >= 3) return Result.failure(ImportException(friendlyError(r.first, r.second)))
            Thread.sleep(1500L * attempt)
        }
    }

    /** ينشر الفصول بالترتيب على دفعات صغيرة. آمن للتكرار: الفصول الموجودة تُتجاهل ولا تُكرَّر. */
    fun publish(
        ctx: Context,
        novelId: String,
        novelStatus: String,
        chapters: List<DraftChapter>,
        options: ImportOptions,
        onProgress: (Int, Int) -> Unit,
    ): Result<ImportSummary> = runCatching {
        val tok = MslSupabase.token(ctx) ?: throw ImportException("يلزم تسجيل الدخول.")
        val existing = existingNumbers(ctx, novelId)
        val ordered = chapters.sortedBy { it.number }
        val toSend = ordered.filter { it.number !in existing }
        val skipped = ordered.size - toSend.size
        val batchId = UUID.randomUUID().toString()

        if (options.freeCount > 0) {
            val body = JSONObject().put("free_chapter_count", options.freeCount.coerceIn(0, 1000)).toString()
            val r = MslSupabase.call("PATCH", "/rest/v1/community_novels?id=eq.$novelId", body, tok)
            if (r.first !in 200..299) throw ImportException(friendlyError(r.first, r.second))
        }

        val now = System.currentTimeMillis()
        var rows = JSONArray()
        var rowChars = 0
        var sent = 0
        var inserted = 0
        onProgress(0, toSend.size)

        fun flush() {
            if (rows.length() == 0) return
            val count = rows.length()
            inserted += postBatch(ctx, tok, rows).getOrThrow()
            sent += count
            onProgress(sent, toSend.size)
            rows = JSONArray()
            rowChars = 0
        }

        toSend.forEachIndexed { idx, ch ->
            val row = JSONObject()
                .put("novel_id", novelId)
                .put("chapter_number", ch.number)
                .put("title", ch.title.trim().take(160).ifBlank { "فصل ${ch.number}" })
                .put("content", ch.content)
                .put("import_batch", batchId)
            when (options.mode) {
                ImportPublishMode.PUBLISH_NOW -> row.put("status", "published")
                ImportPublishMode.DRAFT -> row.put("status", "draft")
                ImportPublishMode.SCHEDULED -> {
                    val immediate = options.immediateCount.coerceAtLeast(0)
                    val perDay = options.perDay.coerceAtLeast(1)
                    if (idx < immediate) {
                        row.put("status", "published")
                    } else {
                        val day = (idx - immediate) / perDay + 1
                        row.put("status", "draft")
                        row.put("scheduled_at", Instant.ofEpochMilli(now + day * 86_400_000L).toString())
                    }
                }
            }
            rows.put(row)
            rowChars += ch.content.length
            if (rows.length() >= 15 || rowChars >= 120_000) flush()
        }
        flush()

        if (options.publishNovel && novelStatus != "published" && options.mode != ImportPublishMode.DRAFT) {
            CommunityNovelApi.setNovelStatus(ctx, novelId, "published")
        }

        var published = 0
        var review = 0
        var scheduled = 0
        runCatching {
            val r = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/community_novel_import_finish",
                JSONObject().put("p_novel_id", novelId).put("p_batch", batchId).toString(),
                tok,
            )
            if (r.first in 200..299) {
                val o = JSONObject(r.second)
                published = o.optInt("published")
                review = o.optInt("under_review")
                scheduled = o.optInt("scheduled")
            }
        }
        ImportSummary(sent, inserted, skipped, published, review, scheduled)
    }.recoverCatching { e ->
        if (e is ImportException) throw e
        throw ImportException("تعذّر إكمال النشر: ${e.message ?: "خطأ غير معروف"}")
    }

}
