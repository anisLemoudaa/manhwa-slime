@file:Suppress("ktlint:standard:no-wildcard-imports")

package eu.kanade.tachiyomi.mslime

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ImportStage { PICK, WORKING, REVIEW, PUBLISHING, DONE }

private val importMimeTypes = arrayOf("application/pdf", "application/epub+zip", "text/plain", "application/octet-stream")

/** استيراد فصول رواية من ملف PDF / EPUB / TXT: اختيار، تحليل، مراجعة، ثم نشر متسلسل. */
@Composable
fun NovelImportScreen(novel: CommunityNovelApi.Novel, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableStateOf(ImportStage.PICK) }
    var uri by remember { mutableStateOf<Uri?>(null) }
    var file by remember { mutableStateOf<PickedFile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var workText by remember { mutableStateOf("") }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }

    // خيارات
    var afterLast by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(ImportPublishMode.PUBLISH_NOW) }
    var immediateText by remember { mutableStateOf("3") }
    var perDayText by remember { mutableStateOf("1") }
    var freeText by remember { mutableStateOf("0") }
    var publishNovel by remember { mutableStateOf(novel.status != "published") }
    var acknowledged by remember { mutableStateOf(false) }

    // نتائج التحليل
    val drafts = remember { mutableStateListOf<DraftChapter>() }
    var splitWarnings by remember { mutableStateOf(emptyList<String>()) }
    var sequential by remember { mutableStateOf(true) }
    var startNumber by remember { mutableIntStateOf(1) }
    var existingNumbers by remember { mutableStateOf(emptySet<Int>()) }
    var suggestedTitle by remember { mutableStateOf<String?>(null) }
    var suggestedCover by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<ImportSummary?>(null) }
    var expandedKey by remember { mutableStateOf<Long?>(null) }
    var renameTarget by remember { mutableStateOf<DraftChapter?>(null) }

    val liveWarnings by remember { derivedStateOf { NovelChapterSplitter.validate(drafts.toList()) } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            uri = picked
            error = null
            scope.launch { file = withContext(Dispatchers.IO) { NovelFileExtractor.describe(context, picked) } }
        }
    }

    fun renumberIfSequential() {
        if (!sequential) return
        drafts.forEachIndexed { i, c -> if (c.number != startNumber + i) drafts[i] = c.copy(number = startNumber + i) }
    }

    fun analyze() {
        val picked = uri ?: return
        scope.launch {
            error = null
            stage = ImportStage.WORKING
            workText = "جارٍ قراءة الملف…"
            done = 0
            total = 0
            try {
                val info = file ?: withContext(Dispatchers.IO) { NovelFileExtractor.describe(context, picked) }
                val extracted = NovelFileExtractor.extract(context, picked, info) { d, t ->
                    done = d
                    total = t
                    workText = "قراءة الصفحة $d من $t"
                }
                workText = "تنظيف النص وتقسيم الفصول…"
                val existing = withContext(Dispatchers.IO) { NovelImportApi.existingNumbers(context, novel.id) }
                val start = if (afterLast) (existing.maxOrNull() ?: 0) + 1 else 1
                val result = withContext(Dispatchers.Default) { NovelImportPipeline.process(extracted, start, afterLast) }
                drafts.clear()
                drafts.addAll(result.chapters)
                splitWarnings = result.warnings
                sequential = result.sequential
                startNumber = start
                existingNumbers = existing
                suggestedTitle = extracted.title?.takeIf { it.length in 2..120 && !it.equals(novel.title, ignoreCase = true) }
                suggestedCover = if (novel.coverPath.isNullOrBlank() && extracted.format == "pdf") {
                    NovelFileExtractor.renderPdfCover(context, picked)
                } else {
                    null
                }
                expandedKey = null
                stage = ImportStage.REVIEW
            } catch (e: ImportException) {
                error = e.message
                stage = ImportStage.PICK
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                error = "الملف كبير جدًا على ذاكرة هذا الجهاز. جرّب ملفًا أصغر."
                stage = ImportStage.PICK
            } catch (e: Exception) {
                error = "تعذّر تحليل الملف: ${e.message ?: "خطأ غير معروف"}"
                stage = ImportStage.PICK
            }
        }
    }

    fun startPublish() {
        if (drafts.isEmpty()) return
        val options = ImportOptions(
            mode = mode,
            immediateCount = immediateText.toIntOrNull() ?: 0,
            perDay = (perDayText.toIntOrNull() ?: 1).coerceAtLeast(1),
            freeCount = (freeText.toIntOrNull() ?: 0).coerceIn(0, 1000),
            publishNovel = publishNovel,
        )
        error = null
        done = 0
        total = drafts.count { it.number !in existingNumbers }
        stage = ImportStage.PUBLISHING
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                NovelImportApi.publish(context, novel.id, novel.status, drafts.toList(), options) { d, t ->
                    done = d
                    total = t
                }
            }
            result.fold(
                onSuccess = {
                    summary = it
                    stage = ImportStage.DONE
                },
                onFailure = {
                    error = (it.message ?: "فشل النشر") + "\nالفصول التي نُشرت قبل الخطأ محفوظة ولن تتكرر عند إعادة المحاولة."
                    stage = ImportStage.REVIEW
                },
            )
        }
    }

    val title = when (stage) {
        ImportStage.PICK, ImportStage.WORKING -> "استيراد من ملف"
        ImportStage.REVIEW -> "مراجعة الفصول"
        ImportStage.PUBLISHING -> "جارٍ النشر"
        ImportStage.DONE -> "اكتمل الاستيراد"
    }
    val canGoBack = stage == ImportStage.PICK || stage == ImportStage.REVIEW || stage == ImportStage.DONE

    PdfPage(title, if (canGoBack) ({ if (stage == ImportStage.REVIEW) stage = ImportStage.PICK else onBack() }) else null) {
        when (stage) {
            ImportStage.PICK -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Text(novel.title, color = MslDesignTokens.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    "ارفع ملف PDF أو EPUB أو TXT (حتى 30MB). يقسّمه التطبيق إلى فصول مرتبة لتراجعها قبل النشر.",
                    color = PdfMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                )
                PdfButton(if (file == null) "اختيار ملف" else "تغيير الملف", { picker.launch(importMimeTypes) }, primary = file == null, modifier = Modifier.fillMaxWidth())
                file?.let {
                    val mb = if (it.size > 0) "%.1f MB".format(it.size / 1048576.0) else ""
                    Text("${it.name}  $mb", color = MslDesignTokens.textPrimary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                }
                error?.let { Text(it, color = Color(0xFFFFC857), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }

                SectionLabel("ترقيم الفصول")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PdfButton("من الملف", { afterLast = false }, primary = !afterLast, compact = true)
                    PdfButton("بعد آخر فصل موجود", { afterLast = true }, primary = afterLast, compact = true)
                }
                Text("«من الملف» يستخدم أرقام العناوين، والفصول الموجودة تُتجاهل (يصلح لإضافة الجديد فقط).", color = PdfMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))

                SectionLabel("طريقة النشر")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PdfButton("نشر فوري", { mode = ImportPublishMode.PUBLISH_NOW }, primary = mode == ImportPublishMode.PUBLISH_NOW, compact = true)
                    PdfButton("مسودات", { mode = ImportPublishMode.DRAFT }, primary = mode == ImportPublishMode.DRAFT, compact = true)
                    PdfButton("جدولة", { mode = ImportPublishMode.SCHEDULED }, primary = mode == ImportPublishMode.SCHEDULED, compact = true)
                }
                if (mode == ImportPublishMode.SCHEDULED) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) { PdfInput(immediateText, { immediateText = it.filter(Char::isDigit).take(4) }, "أول N فصل فورًا", "3") }
                        Box(Modifier.weight(1f)) { PdfInput(perDayText, { perDayText = it.filter(Char::isDigit).take(3) }, "فصول يوميًا", "1") }
                    }
                    Text("الباقي يُنشر تلقائيًا بالترتيب (يتحقق الخادم كل 10 دقائق).", color = PdfMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                }

                SectionLabel("الفصول المجانية")
                PdfInput(freeText, { freeText = it.filter(Char::isDigit).take(4) }, "عدد الفصول الأولى المجانية (0 = بدون تغيير)", "0")

                if (novel.status != "published" && mode != ImportPublishMode.DRAFT) {
                    CheckRow(publishNovel, { publishNovel = it }, "نشر الرواية نفسها بعد الاستيراد")
                }
                CheckRow(acknowledged, { acknowledged = it }, "أُقرّ بأنني أملك حقوق نشر هذا العمل أو لدي إذن بنشره، وأتحمّل مسؤولية محتواه.")
                Spacer(Modifier.height(10.dp))
                PdfButton("تحليل الملف", { analyze() }, primary = true, modifier = Modifier.fillMaxWidth(), enabled = uri != null && acknowledged)
            }

            ImportStage.WORKING -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (total > 0) {
                    LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth(0.8f), color = PdfAccent, trackColor = PdfLine)
                } else {
                    CircularProgressIndicator(color = PdfAccentSoft)
                }
                Text(workText, color = MslDesignTokens.textPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
            }

            ImportStage.REVIEW -> Column(Modifier.fillMaxSize()) {
                val newCount = drafts.count { it.number !in existingNumbers }
                val skipCount = drafts.size - newCount
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        Surface(shape = RoundedCornerShape(12.dp), color = PdfSurface, border = BorderStroke(1.dp, PdfLine), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("اكتُشف ${drafts.size} فصل · ${"%,d".format(drafts.sumOf { it.content.length })} حرف", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    if (skipCount > 0) "سيُنشر $newCount فصل جديد، ويُتجاهل $skipCount لأنه موجود مسبقًا." else "سيُنشر $newCount فصل بالترتيب.",
                                    color = PdfMuted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                    val warningList = (splitWarnings + liveWarnings).distinct()
                    if (warningList.isNotEmpty()) {
                        item {
                            Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF3A2F12), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("تنبيهات للمراجعة", color = Color(0xFFFFC857), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    warningList.take(8).forEach { Text("• $it", color = Color(0xFFFFE3A3), fontSize = 11.sp) }
                                    if (warningList.size > 8) Text("• و${warningList.size - 8} تنبيهات أخرى.", color = Color(0xFFFFE3A3), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    if (suggestedTitle != null || suggestedCover != null) {
                        item {
                            Surface(shape = RoundedCornerShape(12.dp), color = PdfSurface, border = BorderStroke(1.dp, PdfLine), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("اقتراحات من الملف (اختيارية)", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    suggestedTitle?.let { st ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("العنوان: $st", color = PdfMuted, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            PdfButton("استخدام", {
                                                scope.launch {
                                                    val ok = withContext(Dispatchers.IO) { NovelImportApi.updateTitle(context, novel.id, st) }
                                                    notice = if (ok) "تم تحديث عنوان الرواية." else "تعذّر تحديث العنوان."
                                                    if (ok) suggestedTitle = null
                                                }
                                            }, compact = true)
                                        }
                                    }
                                    suggestedCover?.let { sc ->
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            CommunityCoverImage(sc, novel.title, Modifier.width(56.dp).aspectRatio(2f / 3f))
                                            Text("الصفحة الأولى كغلاف", color = PdfMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                            PdfButton("استخدام", {
                                                scope.launch {
                                                    val ok = withContext(Dispatchers.IO) { NovelImportApi.updateCover(context, novel.id, sc) }
                                                    notice = if (ok) "تم تحديث الغلاف." else "تعذّر تحديث الغلاف."
                                                    if (ok) suggestedCover = null
                                                }
                                            }, compact = true)
                                        }
                                    }
                                    notice?.let { Text(it, color = PdfAccentSoft, fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                    items(drafts, key = { it.key }) { ch ->
                        val index = drafts.indexOfFirst { it.key == ch.key }
                        ChapterReviewRow(
                            chapter = ch,
                            expanded = expandedKey == ch.key,
                            skipped = ch.number in existingNumbers,
                            canMerge = index > 0,
                            onToggle = { expandedKey = if (expandedKey == ch.key) null else ch.key },
                            onRename = { renameTarget = ch },
                            onMerge = {
                                if (index > 0) {
                                    val prev = drafts[index - 1]
                                    drafts[index - 1] = prev.copy(content = prev.content + "\n\n" + ch.title + "\n\n" + ch.content)
                                    drafts.removeAt(index)
                                    renumberIfSequential()
                                }
                            },
                            onDelete = {
                                if (index >= 0) {
                                    drafts.removeAt(index)
                                    renumberIfSequential()
                                }
                            },
                        )
                    }
                }
                error?.let { Text(it, color = Color(0xFFFFC857), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)) }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    PdfButton("رجوع", { stage = ImportStage.PICK }, modifier = Modifier.weight(1f))
                    PdfButton(
                        if (newCount == 0) "لا فصول جديدة" else "نشر $newCount فصل",
                        { startPublish() },
                        primary = true,
                        modifier = Modifier.weight(2f),
                        enabled = newCount > 0,
                    )
                }
            }

            ImportStage.PUBLISHING -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                LinearProgressIndicator(progress = { if (total == 0) 0f else done.toFloat() / total }, modifier = Modifier.fillMaxWidth(0.8f), color = PdfAccent, trackColor = PdfLine)
                Text("نُشر $done من $total", color = MslDesignTokens.textPrimary, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
                Text(
                    "لا تغلق التطبيق. إن انقطع الاتصال أعد رفع الملف نفسه: الفصول المنشورة لن تتكرر.",
                    color = PdfMuted,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, start = 24.dp, end = 24.dp),
                )
            }

            ImportStage.DONE -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val s = summary
                Text("تم الاستيراد بنجاح", color = PdfAccentSoft, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (s != null) {
                    Text("فصول جديدة محفوظة: ${s.inserted}", color = MslDesignTokens.textPrimary, fontSize = 13.sp)
                    if (s.skippedExisting > 0) Text("فصول موجودة تم تجاهلها: ${s.skippedExisting}", color = PdfMuted, fontSize = 12.sp)
                    if (s.published > 0) Text("منشورة الآن: ${s.published}", color = MslDesignTokens.textPrimary, fontSize = 13.sp)
                    if (s.scheduled > 0) Text("مجدولة: ${s.scheduled}", color = MslDesignTokens.textPrimary, fontSize = 13.sp)
                    if (s.underReview > 0) {
                        Text(
                            "${s.underReview} فصل قيد المراجعة (حساب جديد أو تشابه مع محتوى منشور). ستظهر للقراء بعد موافقة الإدارة.",
                            color = Color(0xFFFFC857),
                            fontSize = 12.sp,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                PdfButton("تم", onDone, primary = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    renameTarget?.let { target ->
        var text by remember(target.key) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("عنوان الفصل ${target.number}") },
            text = { PdfInput(text, { text = it.take(160) }, "", "عنوان الفصل", 52) },
            confirmButton = {
                PdfButton("حفظ", {
                    val i = drafts.indexOfFirst { it.key == target.key }
                    if (i >= 0 && text.isNotBlank()) drafts[i] = drafts[i].copy(title = text.trim())
                    renameTarget = null
                }, primary = true, compact = true)
            },
            dismissButton = { PdfButton("إلغاء", { renameTarget = null }, compact = true) },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = MslDesignTokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange, colors = CheckboxDefaults.colors(checkedColor = PdfAccent))
        Text(label, color = MslDesignTokens.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ChapterReviewRow(
    chapter: DraftChapter,
    expanded: Boolean,
    skipped: Boolean,
    canMerge: Boolean,
    onToggle: () -> Unit,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = PdfSurface,
        border = BorderStroke(1.dp, PdfLine),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("#${chapter.number}", color = PdfAccentSoft, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
                Text(chapter.title, color = MslDesignTokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    if (skipped) "موجود" else "${chapter.content.length} حرف",
                    color = if (skipped) Color(0xFFFFC857) else PdfMuted,
                    fontSize = 10.sp,
                )
            }
            val preview = if (expanded) {
                chapter.content.take(500)
            } else {
                chapter.content.lineSequence().filter { it.isNotBlank() }.take(2).joinToString("\n")
            }
            Text(preview, color = PdfMuted, fontSize = 11.sp, lineHeight = 17.sp, maxLines = if (expanded) 12 else 2, overflow = TextOverflow.Ellipsis)
            if (expanded) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PdfButton("العنوان", onRename, compact = true)
                    PdfButton("دمج مع السابق", onMerge, compact = true, enabled = canMerge)
                    PdfButton("حذف", onDelete, compact = true)
                }
            }
        }
    }
}
