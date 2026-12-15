package eu.kanade.tachiyomi.mslime

import java.text.Normalizer
import kotlin.math.ceil
import kotlin.math.max

/** حدود الاستيراد: تُطبَّق في التطبيق وتتوافق مع قيود قاعدة البيانات (content ≤ 1,000,000 حرف). */
object NovelImportLimits {
    const val MAX_FILE_BYTES = 30L * 1024 * 1024
    const val MAX_PDF_PAGES = 1500
    const val MAX_CHAPTERS = 1000
    const val MAX_CHAPTER_CHARS = 900_000
    const val CHUNK_TARGET_CHARS = 9_000
    const val MIN_CHAPTER_CHARS = 200
}

/** فصل جاهز للمراجعة والنشر. [parsedNumber] هو الرقم المكتشف من عنوان الفصل في الملف (إن وُجد). */
data class DraftChapter(
    val key: Long,
    val parsedNumber: Int?,
    val number: Int,
    val title: String,
    val content: String,
)

/** تنظيف النص المستخرج: حذف الترويسات وأرقام الصفحات والعلامات المائية وإصلاح الأسطر المكسورة. */
object NovelTextCleaner {
    private val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF\\u00AD]")
    private val spaces = Regex("[ \\t]+")
    private val digitRun = Regex("[0-9\\u0660-\\u0669\\u06F0-\\u06F9]+")
    private val pageNumberLine = Regex(
        "^[\\s\\-\\u2013\\u2014\\[(]*(?:(?:page|p\\.?|\\u0635\\u0641\\u062D\\u0629|\\u0635)\\s*)?" +
            "[0-9\\u0660-\\u0669\\u06F0-\\u06F9]{1,4}" +
            "(?:\\s*(?:/|of|\\u0645\\u0646)\\s*[0-9\\u0660-\\u0669\\u06F0-\\u06F9]{1,4})?[\\s\\-\\u2013\\u2014\\])]*$",
        RegexOption.IGNORE_CASE,
    )
    private val symbolOnly = Regex("^[\\p{P}\\p{S}\\s]+$")
    private val letter = Regex("\\p{L}")
    private const val TERMINATORS = ".!?؟…»\"”'’:؛)]*"
    private const val DIALOGUE_STARTS = "-–—«\"“"

    /** تطبيع عربي وإزالة الرموز غير المرئية (يحوّل أشكال العرض الخاصة بـ PDF إلى الحروف الأساسية). */
    fun normalize(raw: String): String {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return invisible.replace(nfkc, "")
            .replace("\r\n", "\n").replace('\r', '\n')
            .lines().joinToString("\n") { spaces.replace(it, " ").trim() }
    }

    /** نص بفقرات جاهزة أصلًا (EPUB / TXT منسّق): تطبيع فقط دون إعادة تدفّق. */
    fun normalizeParagraphs(raw: String): String =
        normalize(raw).replace(Regex("\n{3,}"), "\n\n").trim()

    /** صفحات PDF (أو نص واحد): تطبيع، حذف المتكرر، ثم إعادة تدفّق الأسطر إلى فقرات. */
    fun clean(pages: List<String>): String {
        val pageLines = pages.map { page ->
            normalize(page).split('\n').toMutableList()
        }
        removeRepeated(pageLines)
        val all = ArrayList<String>()
        pageLines.forEach { lines ->
            // حدود الصفحات تُدمج: لا فقرة تنقطع بسبب فاصل صفحة.
            val trimmed = lines.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
            all.addAll(trimmed)
        }
        return reflow(all).replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun key(line: String): String = digitRun.replace(line.lowercase(), "#").trim()

    private fun removeRepeated(pageLines: List<MutableList<String>>) {
        val n = pageLines.size
        val edgeThreshold = max(3, ceil(n * 0.25).toInt())
        val globalThreshold = max(4, ceil(n * 0.4).toInt())

        val edgeCounts = HashMap<String, Int>()
        val globalCounts = HashMap<String, Int>()
        if (n >= 4) {
            pageLines.forEach { lines ->
                val nonBlank = lines.withIndex().filter { it.value.isNotBlank() }
                val edgeIdx = (nonBlank.take(2) + nonBlank.takeLast(2)).map { it.index }.toSet()
                edgeIdx.map { key(lines[it]) }.toSet().forEach { edgeCounts.merge(it, 1, Int::plus) }
                lines.filter { it.isNotBlank() && it.length <= 80 }.map(::key).toSet()
                    .forEach { globalCounts.merge(it, 1, Int::plus) }
            }
        }
        val headerKeys = edgeCounts.filter { it.value >= edgeThreshold && it.key.length in 1..100 }.keys
        val noiseKeys = globalCounts.filter {
            it.value >= globalThreshold &&
                letter.containsMatchIn(it.key) &&
                !symbolOnly.matches(it.key) &&
                !NovelChapterSplitter.looksLikeHeading(it.key)
        }.keys

        pageLines.forEach { lines ->
            val nonBlankIdx = lines.indices.filter { lines[it].isNotBlank() }
            val edge = (nonBlankIdx.take(2) + nonBlankIdx.takeLast(2)).toSet()
            val remove = HashSet<Int>()
            lines.forEachIndexed { i, line ->
                if (line.isBlank()) return@forEachIndexed
                val k = key(line)
                if (i in edge && (pageNumberLine.matches(line) || k in headerKeys)) {
                    remove += i
                } else if (k in noiseKeys) {
                    remove += i
                }
            }
            if (remove.isNotEmpty()) {
                val kept = lines.filterIndexed { i, _ -> i !in remove }
                lines.clear()
                lines.addAll(kept)
            }
        }
    }

    private fun isSceneBreak(line: String) = line.length <= 12 && symbolOnly.matches(line)

    private fun endsParagraph(line: String) = line.isNotEmpty() && TERMINATORS.indexOf(line.last()) >= 0

    private fun reflow(lines: List<String>): String {
        if (lines.isEmpty()) return ""
        val blankRatio = lines.count { it.isBlank() }.toDouble() / lines.size
        // نص بكل سطر مفصول بسطر فارغ: الفراغات ليست حدود فقرات حقيقية.
        val blankIsBreak = blankRatio < 0.4
        val lens = lines.map { it.length }.filter { it in 25..400 }.sorted()
        val typical = if (lens.isEmpty()) 60 else lens[(lens.size * 0.75).toInt().coerceAtMost(lens.size - 1)]

        val out = StringBuilder()
        val current = StringBuilder()
        var last = ""
        fun flush() {
            if (current.isNotEmpty()) {
                out.append(current.toString().trim()).append("\n\n")
                current.setLength(0)
            }
        }
        for (line in lines) {
            if (line.isBlank()) {
                if (blankIsBreak) flush()
                continue
            }
            if (isSceneBreak(line) || NovelChapterSplitter.looksLikeHeading(line)) {
                flush()
                out.append(line).append("\n\n")
                last = ""
                continue
            }
            if (current.isNotEmpty()) {
                val startsDialogue = DIALOGUE_STARTS.indexOf(line.first()) >= 0
                val paragraphEnded = endsParagraph(last) && (startsDialogue || last.length < typical * 0.85) ||
                    last.length < typical * 0.5
                if (paragraphEnded) {
                    flush()
                } else if (last.endsWith("-") && last.length > 1 && last[last.length - 2].isLetter() && line.first().isLowerCase()) {
                    current.setLength(current.length - 1)
                } else {
                    current.append(' ')
                }
            }
            current.append(line)
            last = line
        }
        flush()
        return out.toString()
    }
}

/** تقسيم النص إلى فصول مرتبة مع تحذيرات (فصول ناقصة أو مكررة أو قصيرة). */
object NovelChapterSplitter {
    data class RawChapter(val parsedNumber: Int?, val title: String, val content: String, val preface: Boolean = false)
    data class Heading(val number: Int?, val title: String)
    data class SplitResult(val chapters: List<DraftChapter>, val warnings: List<String>, val sequential: Boolean)

    private const val DIGITS = "[0-9٠-٩۰-۹]"
    private val arabicHeading = Regex(
        "^(?:ال)?(?:فصل|جزء|حلقة|باب)\\s+(?:رقم\\s+)?" +
            "($DIGITS{1,4}|[ء-ي ]{2,30}?)\\s*(?:[:：\\-–—.،]\\s*(.*))?$",
    )
    private val englishHeading = Regex(
        "^(?:chapter|chap\\.?|ch\\.?|episode|ep\\.?)\\s+([0-9]{1,4}|[ivxlc]{1,7})\\b\\s*(?:[:\\-–—.]\\s*(.*))?$",
        RegexOption.IGNORE_CASE,
    )
    private val ordinals: Map<String, Int> = buildMap {
        val base = listOf(
            "الاول", "الثاني", "الثالث",
            "الرابع", "الخامس", "السادس",
            "السابع", "الثامن", "التاسع",
            "العاشر",
        )
        base.forEachIndexed { i, w -> put(w, i + 1) }
        put("الحادي عشر", 11)
        put("الثاني عشر", 12)
        put("الثالث عشر", 13)
        put("الرابع عشر", 14)
        put("الخامس عشر", 15)
        put("السادس عشر", 16)
        put("السابع عشر", 17)
        put("الثامن عشر", 18)
        put("التاسع عشر", 19)
        put("العشرون", 20)
    }

    private fun toAsciiDigits(s: String): String = buildString {
        s.forEach { c ->
            append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    else -> c
                },
            )
        }
    }

    private fun roman(s: String): Int? {
        val v = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100)
        var total = 0
        val chars = s.lowercase()
        chars.forEachIndexed { i, c ->
            val cur = v[c] ?: return null
            val next = chars.getOrNull(i + 1)?.let { v[it] } ?: 0
            total += if (cur < next) -cur else cur
        }
        return total.takeIf { it > 0 }
    }

    private fun parseNumberToken(token: String): Int? {
        val t = token.trim()
        if (t.isEmpty()) return null
        if (t.all { it.isDigit() }) return toAsciiDigits(t).toIntOrNull()
        val normalized = t.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        ordinals[normalized]?.let { return it }
        return roman(t)
    }

    fun parseHeading(line: String): Heading? {
        val text = line.trim()
        if (text.isEmpty() || text.length > 80 || text.contains('\n')) return null
        arabicHeading.matchEntire(text)?.let { m ->
            val number = parseNumberToken(m.groupValues[1]) ?: return null
            return Heading(number, text)
        }
        englishHeading.matchEntire(text)?.let { m ->
            val number = parseNumberToken(m.groupValues[1]) ?: return null
            return Heading(number, text)
        }
        return null
    }

    fun looksLikeHeading(line: String): Boolean = parseHeading(line) != null

    private fun hasTerminator(s: String) = s.isNotEmpty() && ".!?؟…»\"”:؛".indexOf(s.last()) >= 0

    /** تقسيم نص بفقرات (مفصولة بسطر فارغ) إلى فصول. */
    fun splitText(text: String): List<RawChapter> {
        val paras = text.split(Regex("\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }
        val headingCount = paras.count { parseHeading(it) != null }
        if (headingCount < 2) return chunk(paras)

        val result = ArrayList<RawChapter>()
        var title: String? = null
        var number: Int? = null
        var preface = true
        val body = ArrayList<String>()
        fun close() {
            val content = body.joinToString("\n\n").trim()
            if (title != null) {
                result += RawChapter(number, title!!, content)
            } else if (content.length >= 800) {
                result += RawChapter(null, "مقدمة", content, preface = true)
            }
            body.clear()
        }
        var i = 0
        while (i < paras.size) {
            val heading = parseHeading(paras[i])
            if (heading != null) {
                close()
                preface = false
                number = heading.number
                var t = heading.title
                val next = paras.getOrNull(i + 1)
                val after = paras.getOrNull(i + 2)
                if (next != null && next.length <= 50 && !next.contains('\n') && !hasTerminator(next) &&
                    parseHeading(next) == null && after != null && parseHeading(after) == null &&
                    next.first() !in "-–—«\"“"
                ) {
                    t = "$t: $next"
                    i++
                }
                title = t.take(160)
            } else {
                body += paras[i]
            }
            i++
        }
        close()
        return result
    }

    private fun chunk(paras: List<String>): List<RawChapter> {
        val chunks = ArrayList<RawChapter>()
        val current = StringBuilder()
        var index = 1
        fun flush() {
            if (current.isNotBlank()) {
                chunks += RawChapter(null, "الفصل $index", current.toString().trim())
                index++
                current.setLength(0)
            }
        }
        paras.forEach { p ->
            if (current.isNotEmpty() && current.length + p.length > NovelImportLimits.CHUNK_TARGET_CHARS) flush()
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(p)
        }
        flush()
        return chunks
    }

    /** كل قسم EPUB فصل؛ الأقسام القصيرة جدًا تُدمج في السابق. */
    fun fromSections(sections: List<Pair<String?, String>>): List<RawChapter> {
        if (sections.size == 1) return splitText(NovelTextCleaner.normalizeParagraphs(sections[0].second))
        val out = ArrayList<RawChapter>()
        sections.forEach { (rawTitle, rawText) ->
            val text = NovelTextCleaner.normalizeParagraphs(rawText)
            if (text.isBlank()) return@forEach
            if (text.length < 300 && out.isNotEmpty()) {
                val prev = out.removeAt(out.lastIndex)
                out += prev.copy(content = prev.content + "\n\n" + text)
                return@forEach
            }
            val title = rawTitle?.let { NovelTextCleaner.normalize(it) }?.takeIf { it.isNotBlank() }
            val heading = title?.let { parseHeading(it) }
            out += RawChapter(heading?.number, (title ?: "الفصل ${out.size + 1}").take(160), text)
        }
        return out
    }

    private fun splitOversize(list: List<RawChapter>): List<RawChapter> = list.flatMap { ch ->
        if (ch.content.length <= NovelImportLimits.MAX_CHAPTER_CHARS) return@flatMap listOf(ch)
        val parts = chunk(ch.content.split(Regex("\n{2,}")))
        parts.mapIndexed { i, p -> RawChapter(if (i == 0) ch.parsedNumber else null, "${ch.title} (${i + 1})".take(160), p.content) }
    }

    /** يعطي الفصول أرقامها: أرقام الملف إن كانت متزايدة وكاملة، وإلا ترقيم متسلسل من [startNumber]. */
    fun number(raw: List<RawChapter>, startNumber: Int, forceSequential: Boolean): SplitResult {
        val warnings = ArrayList<String>()
        val list = splitOversize(raw)
        if (list.size > NovelImportLimits.MAX_CHAPTERS) {
            warnings += "عدد الفصول (${list.size}) يتجاوز الحد الأقصى ${NovelImportLimits.MAX_CHAPTERS}. قسّم الملف وارفعه على عدة مرات."
        }
        val body = list.filter { !it.preface }
        val parsed = body.map { it.parsedNumber }
        val parsedValid = !forceSequential && body.size >= 2 && parsed.all { it != null } &&
            parsed.zipWithNext().all { (a, b) -> b!! > a!! } &&
            (list.none { it.preface } || parsed.first()!! >= 2)
        if (!forceSequential && !parsedValid && parsed.count { it != null } >= 2) {
            warnings += "أرقام الفصول في الملف غير متسلسلة أو ناقصة، لذا رُقّمت الفصول تلقائيًا."
        }
        var key = 0L
        val drafts = list.mapIndexed { idx, ch ->
            val num = if (parsedValid) {
                if (ch.preface) parsed.first()!! - 1 else ch.parsedNumber!!
            } else {
                startNumber + idx
            }
            DraftChapter(key++, ch.parsedNumber, num, ch.title, ch.content)
        }
        return SplitResult(drafts, warnings, sequential = !parsedValid)
    }

    /** تحذيرات حيّة على الأرقام النهائية: قفزات وتكرار وفصول قصيرة. */
    fun validate(chapters: List<DraftChapter>): List<String> {
        val out = ArrayList<String>()
        val sorted = chapters.sortedBy { it.number }
        val dups = sorted.groupBy { it.number }.filter { it.value.size > 1 }.keys
        dups.take(5).forEach { out += "رقم الفصل $it مكرّر أكثر من مرة." }
        val gaps = sorted.map { it.number }.distinct().zipWithNext().filter { (a, b) -> b > a + 1 }
        gaps.take(6).forEach { (a, b) -> out += "قفزة في الترقيم: من الفصل $a إلى $b (فصل ناقص؟)." }
        if (gaps.size > 6) out += "و${gaps.size - 6} قفزات أخرى في الترقيم."
        val shorts = chapters.count { it.content.length < NovelImportLimits.MIN_CHAPTER_CHARS }
        if (shorts > 0) out += "$shorts فصل قصير جدًا (أقل من ${NovelImportLimits.MIN_CHAPTER_CHARS} حرف). راجعها أو ادمجها مع السابق."
        return out
    }
}
