package eu.kanade.tachiyomi.mslime

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * AI translation path for novel HTML. Kept separate from the existing manga OCR translator.
 * Provider credentials remain on the server; the app sends only the user's Supabase session.
 */
object MslAiNovelTranslation {
    private const val ENDPOINT = "/functions/v1/ai-translate"
    private const val TARGET = "ar"
    private const val MAX_BATCH_CHARS = 10_000
    private const val MARKER_PREFIX = "[[[MSL_P"
    private val markerPattern = Regex("""\[\[\[MSL_P(\d{6})]]]""")
    private val blockTags = setOf("p", "div", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "pre", "br")
    private val ignoredTags = setOf("script", "style", "noscript", "svg", "canvas", "nav", "footer", "header", "aside", "button", "form", "input", "select", "textarea")

    private data class Part(val text: String, val marker: String)

    internal fun normalizeLanguage(value: String): String? {
        val normalized = value.trim().lowercase(Locale.ROOT).replace('_', '-').substringBefore('(').trim()
        val primary = normalized.substringBefore('-')
        val aliases = mapOf("english" to "en", "japanese" to "ja", "korean" to "ko", "chinese" to "zh",
            "arabic" to "ar", "french" to "fr", "spanish" to "es", "german" to "de", "portuguese" to "pt",
            "russian" to "ru", "italian" to "it", "turkish" to "tr", "indonesian" to "id", "vietnamese" to "vi", "thai" to "th")
        return aliases[primary] ?: primary.takeIf { it.matches(Regex("[a-z]{2,3}")) }
    }

    internal fun extractParagraphs(html: String): List<String> {
        val result = mutableListOf<String>()
        var current = StringBuilder()
        fun flush() {
            val value = current.toString().replace(Regex("[\\t\\r ]+"), " ").trim()
            if (value.isNotBlank()) result += value
            current = StringBuilder()
        }
        fun visit(node: Node) {
            when (node) {
                is TextNode -> current.append(node.wholeText)
                is Element -> {
                    val tag = node.normalName()
                    if (tag in ignoredTags) return
                    if (tag in blockTags) flush()
                    node.childNodes().forEach(::visit)
                    if (tag in blockTags) flush()
                }
                else -> node.childNodes().forEach(::visit)
            }
        }
        Jsoup.parse(html).body().childNodes().forEach(::visit)
        flush()
        return result
    }

    internal fun decodeSegments(text: String, expected: List<String>): List<String>? {
        val found = markerPattern.findAll(text).toList()
        if (found.size != expected.size) return null
        if (found.map { MARKER_PREFIX + it.groupValues[1] + "]]]" } != expected) return null
        return found.mapIndexed { index, marker ->
            val end = found.getOrNull(index + 1)?.range?.first ?: text.length
            text.substring(marker.range.last + 1, end).trim().takeIf(String::isNotBlank) ?: return null
        }
    }

    suspend fun translateHtml(
        context: Context,
        sourceId: String,
        novelPath: String,
        chapterPath: String,
        sourceLanguage: String,
        html: String,
        mode: String = "literary",
    ): String = withContext(Dispatchers.IO) {
        require(sourceId.isNotBlank() && novelPath.isNotBlank() && chapterPath.isNotBlank()) { "تعذّر تحديد هوية العمل أو الفصل." }
        require(mode in setOf("literary", "direct", "dialogue")) { "نمط الترجمة غير صالح." }
        val language = normalizeLanguage(sourceLanguage) ?: error("لغة المصدر غير محددة بصورة صالحة.")
        require(language != TARGET) { "لغة الفصل عربية بالفعل." }
        val paragraphs = extractParagraphs(html)
        require(paragraphs.isNotEmpty()) { "لم أجد نصاً قابلاً للترجمة في هذا الفصل." }
        val token = MslSupabase.token(context) ?: error("سجّل الدخول ثم أعد المحاولة.")
        val workKey = digest("novel|$sourceId|$novelPath")
        val chapterKey = digest("chapter|$sourceId|$chapterPath")
        val parts = paragraphs.mapIndexed { index, value ->
            Part(value, MARKER_PREFIX + (index + 1).toString().padStart(6, '0') + "]]]")
        }
        val output = mutableListOf<String>()
        var cursor = 0
        while (cursor < parts.size) {
            val batch = mutableListOf<Part>()
            var chars = 0
            while (cursor < parts.size) {
                val part = parts[cursor]
                val count = part.text.length + part.marker.length + 2
                if (batch.isNotEmpty() && chars + count > MAX_BATCH_CHARS) break
                require(count <= MAX_BATCH_CHARS) { "توجد فقرة تتجاوز الحد المسموح للترجمة." }
                batch += part
                chars += count
                cursor++
            }
            val text = batch.joinToString("\n\n") { it.marker + "\n" + it.text }
            val payload = JSONObject().put("text", text).put("workKey", workKey)
                .put("chapterKey", chapterKey + "-" + batch.first().marker)
                .put("sourceLanguage", language).put("targetLanguage", TARGET).put("mode", mode)
            val response = MslSupabase.call(
                "POST",
                ENDPOINT,
                payload.toString(),
                token,
                readTimeoutMillis = 60_000,
            )
            if (response.first !in 200..299) error(errorMessage(response.first, response.second))
            val translated = runCatching { JSONObject(response.second).optString("translatedText").trim() }.getOrNull().orEmpty()
            require(translated.isNotBlank()) { "أعاد خادم الترجمة نتيجة فارغة." }
            output += decodeSegments(translated, batch.map { it.marker })
                ?: error("لم يحافظ النموذج على ترتيب الفقرات؛ أوقفت عرض الترجمة لحماية النص.")
        }
        buildString {
            append("<!doctype html><html><head><meta charset=\"utf-8\"></head><body>")
            output.forEach { append("<p>").append(escapeHtml(it)).append("</p>") }
            append("</body></html>")
        }
    }

    private fun escapeHtml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    private fun digest(s: String) = MessageDigest.getInstance("SHA-256")
        .digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun errorMessage(status: Int, body: String): String {
        val code = runCatching { JSONObject(body).optString("error") }.getOrDefault("")
        return when (code) {
            "translation_provider_not_configured" -> "خدمة نموذج الترجمة غير مهيأة على الخادم بعد."
            "translation_provider_unavailable", "translation_provider_error" -> "خادم نموذج الترجمة غير متاح حالياً."
            "unauthorized" -> "انتهت جلسة الحساب؛ سجّل الدخول مجدداً."
            "text_required_or_too_long" -> "تجاوز نص أحد المقاطع الحد المسموح به."
            else -> when (status) {
                429 -> "طلبات الترجمة كثيرة حالياً. حاول لاحقاً."
                502, 503, 504 -> "خدمة الترجمة غير متاحة حالياً."
                else -> "فشلت ترجمة الفصل (HTTP $status)."
            }
        }
    }
}
