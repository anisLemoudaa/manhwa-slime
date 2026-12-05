@file:Suppress("ktlint:standard:no-wildcard-imports")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package eu.kanade.tachiyomi.mslime

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Delete

@Composable
private fun MxSteps(active: Int, caption: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(4.dp)).background(if (it <= active) MslDesignTokens.accent else MxSurface2)) }
        }
        Text(caption, color = MxMuted, fontSize = 12.sp)
    }
}

// ---------------------------------------------------------------------------------------------
// 4) My works
// ---------------------------------------------------------------------------------------------

@Composable
internal fun MxMine(
    refreshKey: Int,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onEdit: (CommunityManhwaApi.Manhwa) -> Unit,
    onUpload: (CommunityManhwaApi.Manhwa) -> Unit,
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(emptyList<CommunityManhwaApi.Manhwa>()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(refreshKey) {
        loading = true
        items = withContext(Dispatchers.IO) { CommunityManhwaApi.list(context, scope = "mine") }
        loading = false
    }
    MxPage("أعمالي", onBack, actions = {
        IconButton(onClick = onNew, modifier = Modifier.size(44.dp)) { MslSvgIcon(MslSvgIcons.Add, "عمل جديد", tint = MxAccent) }
    }) {
        when {
            loading && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = MxAccent) }
            items.isEmpty() -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                MxEmpty("لم تنشر أي عمل بعد", "أضف مانهوا بملفات cbz وبياناتها، وسترسلها للمراجعة قبل ظهورها للقراء.")
                MxButton("+ أضف مانهوا جديدة", onNew)
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { work ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MxSurface).clickable { onOpen(work.id) }.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            MxCover(work.coverPath, work.titleAr, Modifier.width(54.dp).aspectRatio(3f / 4f))
                            Column(Modifier.weight(1f)) {
                                Text(work.titleAr, color = MxText, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        work.reviewStatus == "draft" -> "${work.chapterCount} فصل · لم تُرسل بعد"
                                        work.pendingChapters > 0 -> "${work.chapterCount} فصل · ${work.pendingChapters} بانتظار المراجعة"
                                        else -> "${work.chapterCount} فصل · ${mxCount(work.viewCount)} قراءة"
                                    },
                                    color = MxMuted, fontSize = 12.sp,
                                )
                            }
                            MxStatusBadge(work.reviewStatus)
                        }
                        work.rejectionReason?.let {
                            Text("سبب الرفض: $it", color = MslDesignTokens.danger, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MslDesignTokens.danger.copy(alpha = 0.12f)).padding(10.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MxButton("تعديل البيانات", { onEdit(work) }, Modifier.weight(1f), primary = false, compact = true)
                            MxButton("إدارة الفصول", { onUpload(work) }, Modifier.weight(1f), compact = true)
                        }
                    }
                }
                item { MxButton("+ أضف مانهوا جديدة", onNew, Modifier.fillMaxWidth()) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 5) Work details form
// ---------------------------------------------------------------------------------------------

@Composable
private fun MxChoice(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = MxMuted, fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (id, text) -> MxChip(text, selected == id) { onSelect(id) } }
        }
    }
}

@Composable
internal fun MxForm(
    existing: CommunityManhwaApi.Manhwa?,
    onBack: () -> Unit,
    onSaved: (CommunityManhwaApi.Manhwa, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var titleAr by remember { mutableStateOf(existing?.titleAr.orEmpty()) }
    var titleEn by remember { mutableStateOf(existing?.titleEn.orEmpty()) }
    var alt by remember { mutableStateOf(existing?.altTitles?.joinToString("، ").orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var workType by remember { mutableStateOf(existing?.workType ?: "manhwa") }
    var status by remember { mutableStateOf(existing?.completionStatus ?: "ongoing") }
    var age by remember { mutableStateOf(existing?.ageRating ?: "general") }
    var genres by remember { mutableStateOf(existing?.genres?.toSet() ?: emptySet()) }
    var author by remember { mutableStateOf(existing?.authorName.orEmpty()) }
    var artist by remember { mutableStateOf(existing?.artistName.orEmpty()) }
    var year by remember { mutableStateOf(existing?.releaseYear?.toString().orEmpty()) }
    var coverUri by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) coverUri = uri }

    fun save(next: Boolean) {
        error = null
        val yearValue = year.trim().takeIf(String::isNotEmpty)?.toIntOrNull()
        when {
            titleAr.isBlank() -> { error = "اكتب الاسم بالعربية"; return }
            genres.isEmpty() -> { error = "اختر تصنيفاً واحداً على الأقل"; return }
            year.isNotBlank() && (yearValue == null || yearValue !in 1900..2100) -> { error = "سنة الإصدار غير صحيحة"; return }
        }
        saving = true
        scope.launch {
            val cover = coverUri?.let { uri -> withContext(Dispatchers.IO) { CommunityManhwaApi.uploadCover(context, uri) } }
            if (cover != null && cover.isFailure) {
                error = cover.exceptionOrNull()?.message ?: "تعذّر رفع الغلاف"
                saving = false
                return@launch
            }
            val form = CommunityManhwaApi.Form(
                titleAr = titleAr, titleEn = titleEn,
                altTitles = alt.split("،", ",").map(String::trim).filter(String::isNotEmpty),
                description = description, workType = workType, completionStatus = status,
                authorName = author, artistName = artist, releaseYear = yearValue, ageRating = age, genres = genres.toList(),
            )
            val result = withContext(Dispatchers.IO) { CommunityManhwaApi.saveManhwa(context, existing, form, cover?.getOrNull()) }
            result.fold(
                onSuccess = { id ->
                    val saved = withContext(Dispatchers.IO) { CommunityManhwaApi.details(context, id) }
                    if (saved != null) onSaved(saved, next) else error = "تم الحفظ، لكن تعذّر تحديث البيانات. أعد فتح القسم."
                },
                onFailure = { error = it.message ?: "تعذّر حفظ العمل" },
            )
            saving = false
        }
    }

    MxPage(if (existing == null) "مانهوا جديدة" else "تعديل العمل", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            MxSteps(0, "الخطوة 1 من 3: بيانات العمل")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Column(
                    Modifier.width(96.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp)).background(MxSurface2).clickable { picker.launch("image/*") },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    if (coverUri != null || existing?.coverPath != null) {
                        MxCover(existing?.coverPath, titleAr, Modifier.fillMaxSize(), localUri = coverUri)
                    } else {
                        MslSvgIcon(MslSvgIcons.Add, null, tint = MxAccent)
                        Text("الغلاف", color = MxAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("3:4", color = MxMuted, fontSize = 10.sp)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MxField("الاسم بالعربية", titleAr, { titleAr = it.take(120) })
                    MxField("الاسم بالإنجليزية", titleEn, { titleEn = it.take(120) }, ltr = true)
                }
            }
            MxField("أسماء بديلة (افصل بينها بفاصلة)", alt, { alt = it.take(300) })
            MxField("الوصف", description, { description = it.take(5000) }, minLines = 4, maxLines = 8, supporting = "${description.length} / 5000")
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("التصنيفات (حتى 6) · المختار ${genres.size}", color = MxMuted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CommunityManhwaApi.genres.forEach { (id, label) ->
                        MxChip(label, id in genres) {
                            genres = when {
                                id in genres -> genres - id
                                genres.size >= 6 -> { Toast.makeText(context, "الحد الأقصى 6 تصنيفات", Toast.LENGTH_SHORT).show(); genres }
                                else -> genres + id
                            }
                        }
                    }
                }
            }
            MxChoice("النوع", CommunityManhwaApi.workTypes, workType) { workType = it }
            MxChoice("حالة العمل", CommunityManhwaApi.statuses, status) { status = it }
            MxChoice("الفئة العمرية", CommunityManhwaApi.ageRatings, age) { age = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MxField("المؤلف", author, { author = it.take(120) }, Modifier.weight(1f))
                MxField("الرسام", artist, { artist = it.take(120) }, Modifier.weight(1f))
            }
            MxField("سنة الإصدار", year, { year = it.filter(Char::isDigit).take(4) }, number = true)
            error?.let { Text(it, color = MslDesignTokens.danger, fontSize = 13.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MxButton(if (saving) "جارٍ الحفظ…" else "حفظ", { save(false) }, Modifier.weight(1f), primary = false, enabled = !saving)
                MxButton("التالي: الفصول", { save(true) }, Modifier.weight(1f), enabled = !saving)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 6) Chapter upload
// ---------------------------------------------------------------------------------------------

private enum class QueueStatus { CHECKING, READY, INVALID, UPLOADING, DONE, FAILED }

private class QueueItem(val picked: CommunityManhwaApi.PickedCbz) {
    var status by mutableStateOf(QueueStatus.CHECKING)
    var info by mutableStateOf<CbzInspector.Info?>(null)
    var message by mutableStateOf<String?>(null)
    var progress by mutableStateOf(0f)
    var number by mutableStateOf("")
    var title by mutableStateOf("")
}

@Composable
internal fun MxUpload(manhwa: CommunityManhwaApi.Manhwa, onBack: () -> Unit, onSubmitted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chapters by remember { mutableStateOf(emptyList<CommunityManhwaApi.Chapter>()) }
    val queue = remember { mutableStateListOf<QueueItem>() }
    var uploading by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CommunityManhwaApi.Chapter?>(null) }

    suspend fun reload() { chapters = withContext(Dispatchers.IO) { CommunityManhwaApi.chapters(context, manhwa.id) } }
    LaunchedEffect(manhwa.id) { reload() }

    fun nextNumber(): String {
        val used = chapters.map { it.number } + queue.mapNotNull { it.number.toDoubleOrNull() }
        val next = (used.maxOrNull() ?: 0.0).toLong() + 1
        return next.toString()
    }

    fun isDuplicate(item: QueueItem): Boolean {
        val n = item.number.toDoubleOrNull() ?: return false
        return chapters.any { it.number == n } || queue.any { it !== item && it.number.toDoubleOrNull() == n }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            val picked = CommunityManhwaApi.describePicked(context, uri)
            val item = QueueItem(picked)
            queue.add(item)
            scope.launch {
                val extension = picked.name.substringAfterLast('.', "").lowercase()
                if (extension != "cbz" && extension != "zip") {
                    item.status = QueueStatus.INVALID
                    item.message = "الصيغة المدعومة هي cbz فقط"
                    return@launch
                }
                val result = withContext(Dispatchers.IO) { CommunityManhwaApi.inspect(context, picked) }
                result.fold(
                    onSuccess = {
                        item.info = it
                        item.number = CommunityManhwaApi.guessChapterNumber(picked.name)?.let { n -> if (n % 1.0 == 0.0) n.toLong().toString() else n.toString() } ?: nextNumber()
                        item.status = QueueStatus.READY
                    },
                    onFailure = { item.status = QueueStatus.INVALID; item.message = it.message ?: "ملف غير صالح" },
                )
            }
        }
    }

    fun uploadAll() {
        val pending = queue.filter { it.status == QueueStatus.READY || it.status == QueueStatus.FAILED }
        if (pending.isEmpty() || uploading) return
        uploading = true
        scope.launch {
            for (item in pending) {
                val number = item.number.toDoubleOrNull()
                if (number == null || number <= 0 || isDuplicate(item)) {
                    item.status = QueueStatus.FAILED
                    item.message = "رقم الفصل غير صالح أو مكرر"
                    continue
                }
                item.status = QueueStatus.UPLOADING
                item.progress = 0f
                item.message = null
                val result = withContext(Dispatchers.IO) {
                    CommunityManhwaApi.uploadChapter(context, manhwa.id, item.picked, item.info!!, number, item.title) { item.progress = it }
                }
                result.fold(
                    onSuccess = { item.status = QueueStatus.DONE },
                    onFailure = { item.status = QueueStatus.FAILED; item.message = it.message ?: "تعذّر الرفع" },
                )
                reload()
            }
            queue.removeAll { it.status == QueueStatus.DONE }
            uploading = false
        }
    }

    MxPage("رفع الفصول", onBack) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { MxSteps(1, "الخطوة 2 من 3: فصول ${manhwa.titleAr}") }
                item {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MxSurface2).clickable(enabled = !uploading) { picker.launch(arrayOf("*/*")) }.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MslSvgIcon(MslSvgIcons.Add, null, tint = MxAccent)
                        Text("اختر ملفات cbz", color = MxAccent, fontWeight = FontWeight.Bold)
                        Text("ملف cbz لكل فصل · حتى 50 ميجابايت · صور فقط داخل الملف", color = MxMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
                items(queue.toList(), key = { System.identityHashCode(it) }) { item ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MxSurface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.picked.name, color = MxText, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            when (item.status) {
                                QueueStatus.CHECKING -> Text("جارٍ الفحص…", color = MxMuted, fontSize = 12.sp)
                                QueueStatus.READY -> Text("✓ ${item.info?.pageCount ?: 0} صفحة · ${mxSizeLabel(item.picked.sizeBytes.coerceAtLeast(0))}", color = MslDesignTokens.success, fontSize = 12.sp)
                                QueueStatus.UPLOADING -> Text("جارٍ الرفع ${(item.progress * 100).toInt()}%", color = MxMuted, fontSize = 12.sp)
                                QueueStatus.DONE -> Text("تم", color = MslDesignTokens.success, fontSize = 12.sp)
                                QueueStatus.INVALID, QueueStatus.FAILED -> Text("✕ ${item.message.orEmpty()}", color = MslDesignTokens.danger, fontSize = 12.sp, maxLines = 2)
                            }
                            if (item.status != QueueStatus.UPLOADING) {
                                IconButton(onClick = { queue.remove(item) }, modifier = Modifier.size(32.dp)) { MslSvgIcon(MslSvgIcons.Close, "إزالة", tint = MxMuted, modifier = Modifier.size(16.dp)) }
                            }
                        }
                        if (item.status == QueueStatus.UPLOADING) LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth(), color = MslDesignTokens.accent)
                        if (item.status == QueueStatus.READY || item.status == QueueStatus.FAILED) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MxField("رقم الفصل", item.number, { item.number = it.filter { c -> c.isDigit() || c == '.' }.take(7) }, Modifier.weight(1f), number = true)
                                MxField("العنوان (اختياري)", item.title, { item.title = it.take(160) }, Modifier.weight(2f))
                            }
                            if (isDuplicate(item)) Text("هذا الرقم مستخدم في فصل آخر", color = MslDesignTokens.danger, fontSize = 12.sp)
                        }
                    }
                }
                if (queue.any { it.status == QueueStatus.READY || it.status == QueueStatus.FAILED }) {
                    item { MxButton(if (uploading) "جارٍ الرفع…" else "ارفع الفصول المختارة", { uploadAll() }, Modifier.fillMaxWidth(), enabled = !uploading) }
                }
                item { Text("فصول العمل (${chapters.size})", color = MxText, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
                if (chapters.isEmpty()) item { Text("لا توجد فصول مرفوعة بعد.", color = MxMuted, fontSize = 13.sp) }
                items(chapters, key = { it.id }) { chapter ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MxSurface).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(chapter.displayTitle, color = MxText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${chapter.pageCount} صفحة · ${mxSizeLabel(chapter.sizeBytes)}", color = MxMuted, fontSize = 11.sp)
                            chapter.rejectionReason?.let { Text("مرفوض: $it", color = MslDesignTokens.danger, fontSize = 11.sp) }
                        }
                        MxStatusBadge(chapter.reviewStatus)
                        IconButton(onClick = { deleting = chapter }, modifier = Modifier.size(36.dp)) { MslSvgIcon(MaterialSymbols.Rounded.Delete, "حذف", tint = MslDesignTokens.danger, modifier = Modifier.size(20.dp)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MxButton("رجوع", onBack, Modifier.weight(1f), primary = false)
                MxButton(
                    if (submitting) "جارٍ الإرسال…" else if (manhwa.reviewStatus == "approved") "أرسل الفصول الجديدة" else "أرسل للمراجعة",
                    {
                        submitting = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { CommunityManhwaApi.submit(context, manhwa.id) }
                            submitting = false
                            result.fold(
                                onSuccess = { Toast.makeText(context, "تم الإرسال للمراجعة. سنخبرك عند الموافقة.", Toast.LENGTH_LONG).show(); onSubmitted() },
                                onFailure = { Toast.makeText(context, it.message ?: "تعذّر الإرسال", Toast.LENGTH_LONG).show() },
                            )
                        }
                    },
                    Modifier.weight(1f), enabled = chapters.isNotEmpty() && !uploading && !submitting,
                )
            }
        }
    }

    deleting?.let { chapter ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("حذف ${chapter.displayTitle}؟") },
            text = { Text("سيُحذف الفصل وملفه نهائياً.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { CommunityManhwaApi.deleteChapter(context, chapter) }
                        if (!ok) Toast.makeText(context, "تعذّر حذف الفصل", Toast.LENGTH_SHORT).show()
                        reload()
                    }
                }) { Text("حذف", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("إلغاء") } },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// 7) Moderator review
// ---------------------------------------------------------------------------------------------

@Composable
internal fun MxAdmin(onBack: () -> Unit, onOpenWork: (String) -> Unit, onOpenChapter: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var reload by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var works by remember { mutableStateOf(emptyList<CommunityManhwaApi.Manhwa>()) }
    var chapters by remember { mutableStateOf(emptyList<CommunityManhwaApi.QueueChapter>()) }
    var reports by remember { mutableStateOf(emptyList<CommunityManhwaApi.QueueReport>()) }

    LaunchedEffect(reload) {
        loading = true
        works = withContext(Dispatchers.IO) { CommunityManhwaApi.pendingWorks(context) }
        chapters = withContext(Dispatchers.IO) { CommunityManhwaApi.pendingChapters(context) }
        reports = withContext(Dispatchers.IO) { CommunityManhwaApi.openReports(context) }
        loading = false
    }

    fun act(kind: String, id: String, approve: Boolean, reason: String?) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { CommunityManhwaApi.review(context, kind, id, approve, reason) }
            result.fold(
                onSuccess = { Toast.makeText(context, if (approve) "تم" else "تم الرفض وإبلاغ الناشر", Toast.LENGTH_SHORT).show(); reload++ },
                onFailure = { Toast.makeText(context, it.message ?: "تعذّر التنفيذ", Toast.LENGTH_LONG).show() },
            )
        }
    }

    MxPage("المراجعة", onBack) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MxChip("أعمال جديدة (${works.size})", tab == 0) { tab = 0 }
            MxChip("فصول جديدة (${chapters.size})", tab == 1) { tab = 1 }
            MxChip("بلاغات (${reports.size})", tab == 2) { tab = 2 }
        }
        if (loading && works.isEmpty() && chapters.isEmpty() && reports.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = MxAccent) }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (tab) {
                    0 -> {
                        if (works.isEmpty()) item { MxEmpty("لا توجد أعمال بانتظار المراجعة", "ستظهر هنا الأعمال الجديدة فور إرسالها.") }
                        items(works, key = { it.id }) { work ->
                            var reason by remember(work.id) { mutableStateOf("") }
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MxSurface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    MxCover(work.coverPath, work.titleAr, Modifier.width(64.dp).aspectRatio(3f / 4f))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(work.titleAr, color = MxText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        if (work.titleEn.isNotBlank()) Text(work.titleEn, color = MxMuted, fontSize = 12.sp)
                                        Text("الناشر: ${work.publisherName.ifBlank { "—" }} · ${work.chapterCount} فصل · ${work.totalPages} صفحة", color = MxMuted, fontSize = 12.sp)
                                        Text(work.genres.joinToString("، ", transform = CommunityManhwaApi::genreLabel), color = MxAccent, fontSize = 11.sp)
                                    }
                                }
                                MxButton("معاينة الصفحات والبيانات", { onOpenWork(work.id) }, Modifier.fillMaxWidth(), primary = false, compact = true)
                                MxField("سبب الرفض (يظهر للناشر)", reason, { reason = it.take(500) }, minLines = 2, maxLines = 3)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MxButton("قبول ونشر", { act("manhwa", work.id, true, null) }, Modifier.weight(1f))
                                    MxButton("رفض", { act("manhwa", work.id, false, reason) }, Modifier.weight(1f), danger = true, enabled = reason.isNotBlank())
                                }
                            }
                        }
                    }
                    1 -> {
                        if (chapters.isEmpty()) item { MxEmpty("لا توجد فصول جديدة", "فصول الأعمال المنشورة تظهر هنا قبل نشرها.") }
                        items(chapters, key = { it.chapter.id }) { entry ->
                            var reason by remember(entry.chapter.id) { mutableStateOf("") }
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MxSurface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(entry.manhwaTitle, color = MxText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("${entry.chapter.displayTitle} · ${entry.chapter.pageCount} صفحة · ${mxSizeLabel(entry.chapter.sizeBytes)} · ${entry.publisherName.ifBlank { "—" }}", color = MxMuted, fontSize = 12.sp)
                                MxButton("معاينة الفصل", { onOpenChapter(entry.chapter.manhwaId, entry.chapter.id) }, Modifier.fillMaxWidth(), primary = false, compact = true)
                                MxField("سبب الرفض (يظهر للناشر)", reason, { reason = it.take(500) }, minLines = 2, maxLines = 3)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MxButton("قبول ونشر", { act("chapter", entry.chapter.id, true, null) }, Modifier.weight(1f))
                                    MxButton("رفض", { act("chapter", entry.chapter.id, false, reason) }, Modifier.weight(1f), danger = true, enabled = reason.isNotBlank())
                                }
                            }
                        }
                    }
                    else -> {
                        if (reports.isEmpty()) item { MxEmpty("لا توجد بلاغات مفتوحة", "ستظهر هنا بلاغات القراء على الأعمال.") }
                        items(reports, key = { it.id }) { report ->
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MxSurface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(report.manhwaTitle, color = MxText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("السبب: " + (CommunityManhwaApi.reportReasons.firstOrNull { it.first == report.reason }?.second ?: report.reason), color = MslDesignTokens.warning, fontSize = 12.sp)
                                if (report.description.isNotBlank()) Text(report.description, color = MslDesignTokens.textSecondary, fontSize = 13.sp)
                                MxButton("فتح العمل", { onOpenWork(report.manhwaId) }, Modifier.fillMaxWidth(), primary = false, compact = true)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MxButton("تم الحل", { act("report", report.id, true, null) }, Modifier.weight(1f), compact = true)
                                    MxButton("تجاهل", { act("report", report.id, false, null) }, Modifier.weight(1f), primary = false, compact = true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
