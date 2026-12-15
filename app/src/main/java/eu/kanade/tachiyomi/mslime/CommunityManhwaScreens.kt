@file:Suppress("ktlint:standard:no-wildcard-imports")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package eu.kanade.tachiyomi.mslime

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import eu.kanade.tachiyomi.R
import eu.kanade.presentation.util.Screen
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Delete

// ---------------------------------------------------------------------------------------------
// Shared building blocks for the Community Manhwa section (lime + graphite identity from MslDesignTokens).
// ---------------------------------------------------------------------------------------------

internal val MxOnAccent = Color(0xFF17200A)
internal val MxBg: Color @Composable get() = MslDesignTokens.background
internal val MxSurface: Color @Composable get() = MslDesignTokens.surface
internal val MxSurface2: Color @Composable get() = MslDesignTokens.surfaceHighest
internal val MxLine: Color @Composable get() = MslDesignTokens.border
internal val MxMuted: Color @Composable get() = MslDesignTokens.textMuted
internal val MxText: Color @Composable get() = MslDesignTokens.textPrimary
internal val MxAccent: Color @Composable get() = MslDesignTokens.accentBright

@Composable
internal fun MxPage(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MxBg)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { MslSvgIcon(MslSvgIcons.Back, "رجوع", tint = MxText) }
            }
            Text(
                title, color = MxText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
        HorizontalDivider(color = MxLine)
        content()
    }
}

@Composable
internal fun MxButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    danger: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    val height = if (compact) 36.dp else 46.dp
    val size = if (compact) 12.sp else 14.sp
    when {
        danger -> Button(
            onClick, modifier.height(height), enabled = enabled, shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.danger, contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) { Text(text, fontWeight = FontWeight.Bold, fontSize = size) }
        primary -> Button(
            onClick, modifier.height(height), enabled = enabled, shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MslDesignTokens.accent, contentColor = MxOnAccent,
                disabledContainerColor = MxSurface2, disabledContentColor = MxMuted,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) { Text(text, fontWeight = FontWeight.Bold, fontSize = size) }
        else -> OutlinedButton(
            onClick, modifier.height(height), enabled = enabled, shape = shape,
            border = BorderStroke(1.dp, MxLine),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MxText),
            contentPadding = PaddingValues(horizontal = 14.dp),
        ) { Text(text, fontWeight = FontWeight.Medium, fontSize = size) }
    }
}

@Composable
internal fun MxChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MslDesignTokens.accent else MxSurface,
        border = if (selected) null else BorderStroke(1.dp, MxLine),
    ) {
        Text(
            text, color = if (selected) MxOnAccent else MslDesignTokens.textSecondary,
            fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), maxLines = 1,
        )
    }
}

@Composable
internal fun MxStatusBadge(status: String) {
    val (label, color) = when (status) {
        "approved" -> "منشور" to MslDesignTokens.success
        "pending" -> "قيد المراجعة" to MslDesignTokens.warning
        "rejected" -> "مرفوض" to MslDesignTokens.danger
        else -> "مسودة" to MxMuted
    }
    Text(
        label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
internal fun MxCover(path: String?, title: String, modifier: Modifier = Modifier, localUri: Uri? = null) {
    val model: Any? = localUri ?: CommunityManhwaApi.coverUrl(path)
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MxSurface2), contentAlignment = Alignment.Center) {
        if (model == null) {
            MxCoverFallback()
        } else {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = title.takeIf(String::isNotBlank),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                loading = { MxCoverFallback() },
                error = { MxCoverFallback() },
                success = { SubcomposeAsyncImageContent() },
            )
        }
    }
}

@Composable
private fun MxCoverFallback() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        MslSvgIcon(MslSvgIcons.Collections, null, tint = MxAccent, modifier = Modifier.size(28.dp))
    }
}

@Composable
internal fun MxField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    minLines: Int = 1,
    maxLines: Int = 1,
    number: Boolean = false,
    ltr: Boolean = false,
    supporting: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label, fontSize = 12.sp) },
        minLines = minLines,
        maxLines = maxLines,
        singleLine = maxLines == 1,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
        textStyle = LocalTextStyle.current.copy(
            color = MxText, fontSize = 14.sp,
            textDirection = if (ltr) TextDirection.Ltr else TextDirection.Content,
            textAlign = if (ltr) TextAlign.Left else TextAlign.Start,
        ),
        supportingText = supporting?.let { { Text(it, fontSize = 11.sp, color = MxMuted) } },
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MxLine, focusedBorderColor = MxAccent,
            unfocusedContainerColor = MxSurface, focusedContainerColor = MxSurface,
            unfocusedLabelColor = MxMuted, focusedLabelColor = MxAccent, cursorColor = MxAccent,
        ),
    )
}

@Composable
internal fun MxEmpty(title: String, hint: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MslSvgIcon(MslSvgIcons.Collections, null, tint = MxAccent, modifier = Modifier.size(40.dp))
        Text(title, color = MxText, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center)
        Text(hint, color = MxMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

internal fun mxSizeLabel(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

internal fun mxCount(value: Long): String = when {
    value >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}

// ---------------------------------------------------------------------------------------------
// Section root: simple back stack, same pattern as the community novels screen.
// ---------------------------------------------------------------------------------------------

internal enum class MxScreen { HOME, DETAILS, READER, MINE, FORM, UPLOAD, ADMIN }

class CommunityManhwaOpenScreen(private val manhwaId: String) : Screen() {
    @Composable
    override fun Content() { CommunityManhwaScreen(initialId = manhwaId) }
}

@Composable
fun CommunityManhwaScreen(initialId: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf(MxScreen.HOME) }
    val screen = stack.last()
    var current by remember { mutableStateOf<CommunityManhwaApi.Manhwa?>(null) }
    var chapters by remember { mutableStateOf(emptyList<CommunityManhwaApi.Chapter>()) }
    var reading by remember { mutableStateOf<CommunityManhwaApi.Chapter?>(null) }
    var editing by remember { mutableStateOf<CommunityManhwaApi.Manhwa?>(null) }
    var isModerator by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { isModerator = withContext(Dispatchers.IO) { CommunityManhwaApi.isModerator(context) } }

    fun go(to: MxScreen) { stack.add(to) }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (stack.last() == MxScreen.HOME || stack.last() == MxScreen.MINE) refreshKey++
    }

    /** Loads a work and its chapters, then shows details (or jumps straight into a chapter for moderators). */
    fun open(id: String, readChapterId: String? = null) {
        if (opening) return
        scope.launch {
            opening = true
            val manhwa = withContext(Dispatchers.IO) { CommunityManhwaApi.details(context, id) }
            if (manhwa == null) {
                Toast.makeText(context, "تعذّر فتح العمل. ربما لم يعد متاحاً.", Toast.LENGTH_SHORT).show()
            } else {
                val list = withContext(Dispatchers.IO) { CommunityManhwaApi.chapters(context, id) }
                current = manhwa
                chapters = list
                val target = readChapterId?.let { cid -> list.firstOrNull { it.id == cid } }
                if (stack.last() != MxScreen.DETAILS) go(MxScreen.DETAILS)
                if (target != null) {
                    reading = target
                    go(MxScreen.READER)
                }
            }
            opening = false
        }
    }

    LaunchedEffect(initialId) {
        if (!initialId.isNullOrBlank()) open(initialId)
    }

    BackHandler(enabled = stack.size > 1) { back() }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(Modifier.fillMaxSize()) {
            when (screen) {
                MxScreen.HOME -> MxHome(
                    isModerator = isModerator, refreshKey = refreshKey,
                    onOpen = { open(it) }, onMine = { go(MxScreen.MINE) }, onAdmin = { go(MxScreen.ADMIN) },
                    onPublish = { editing = null; go(MxScreen.FORM) },
                )
                MxScreen.DETAILS -> current?.let { manhwa ->
                    MxDetails(
                        manhwa = manhwa, chapters = chapters, isModerator = isModerator,
                        isOwner = manhwa.publisherId == MslSupabase.uid(context),
                        onBack = { back() },
                        onRead = { chapter -> reading = chapter; go(MxScreen.READER) },
                        onEdit = { editing = manhwa; go(MxScreen.FORM) },
                        onUpload = { editing = manhwa; go(MxScreen.UPLOAD) },
                        onDeleted = { back() },
                    )
                } ?: run { LaunchedEffect(Unit) { back() } }
                MxScreen.READER -> {
                    val manhwa = current
                    val chapter = reading
                    if (manhwa != null && chapter != null) {
                        MxReader(manhwa, chapters, chapter, onChapter = { reading = it }, onBack = { back() })
                    } else {
                        LaunchedEffect(Unit) { back() }
                    }
                }
                MxScreen.MINE -> MxMine(
                    refreshKey = refreshKey, onBack = { back() },
                    onOpen = { open(it) },
                    onNew = { editing = null; go(MxScreen.FORM) },
                    onEdit = { editing = it; go(MxScreen.FORM) },
                    onUpload = { editing = it; go(MxScreen.UPLOAD) },
                )
                MxScreen.FORM -> MxForm(
                    existing = editing, onBack = { back() },
                    onSaved = { saved, next ->
                        editing = saved
                        refreshKey++
                        if (next) { stack[stack.lastIndex] = MxScreen.UPLOAD } else back()
                    },
                )
                MxScreen.UPLOAD -> editing?.let { manhwa ->
                    MxUpload(manhwa = manhwa, onBack = { back() }, onSubmitted = { refreshKey++; back() })
                } ?: run { LaunchedEffect(Unit) { back() } }
                MxScreen.ADMIN -> MxAdmin(
                    onBack = { back() },
                    onOpenWork = { open(it) },
                    onOpenChapter = { manhwaId, chapterId -> open(manhwaId, chapterId) },
                )
            }
            if (opening) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MxAccent)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 1) Browse
// ---------------------------------------------------------------------------------------------

@Composable
private fun MxHome(
    isModerator: Boolean,
    refreshKey: Int,
    onOpen: (String) -> Unit,
    onMine: () -> Unit,
    onAdmin: () -> Unit,
    onPublish: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(0) }
    var items by remember { mutableStateOf(emptyList<CommunityManhwaApi.Manhwa>()) }
    var loading by remember { mutableStateOf(true) }
    var pullKey by remember { mutableStateOf(0) }

    LaunchedEffect(query, genre, tab, refreshKey, pullKey) {
        loading = true
        if (query.isNotEmpty()) delay(350)
        items = withContext(Dispatchers.IO) {
            CommunityManhwaApi.list(
                context, scope = if (tab == 2) "favorites" else "public", query = query, genre = genre,
                sort = if (tab == 1) "popular" else "latest",
            )
        }
        loading = false
    }

    Box(Modifier.fillMaxSize()) {
        MxPage(
            title = "مانهوا المجتمع", onBack = null,
            actions = {
                IconButton(onClick = onMine, modifier = Modifier.size(44.dp)) { MslSvgIcon(MslSvgIcons.Library, "أعمالي", tint = MxAccent) }
                if (isModerator) {
                    IconButton(onClick = onAdmin, modifier = Modifier.size(44.dp)) { MslSvgIcon(MslSvgIcons.Achievements, "مراجعة الإدارة", tint = MxAccent) }
                }
            },
        ) {
            MslPullRefresh(Modifier.fillMaxSize(), onRefresh = { pullKey++ }) {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = query, onValueChange = { query = it.take(80) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
                    placeholder = { Text("ابحث بالاسم العربي أو الإنجليزي", color = MxMuted, fontSize = 13.sp) },
                    leadingIcon = { MslSvgIcon(MslSvgIcons.Search, null, tint = MxMuted) },
                    textStyle = LocalTextStyle.current.copy(color = MxText, fontSize = 14.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = MxLine, focusedBorderColor = MxAccent,
                        unfocusedContainerColor = MxSurface, focusedContainerColor = MxSurface, cursorColor = MxAccent,
                    ),
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { MxChip("الكل", genre == null) { genre = null } }
                    items(CommunityManhwaApi.genres) { (id, label) -> MxChip(label, genre == id) { genre = if (genre == id) null else id } }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    listOf("الأحدث", "الأكثر قراءة", "المفضلة").forEachIndexed { index, label ->
                        Column(Modifier.clickable { tab = index }.padding(vertical = 8.dp)) {
                            Text(label, color = if (tab == index) MxText else MxMuted, fontWeight = if (tab == index) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp)
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.height(2.dp).width(28.dp).background(if (tab == index) MslDesignTokens.accent else Color.Transparent))
                        }
                    }
                }
                HorizontalDivider(color = MxLine)
                when {
                    loading && items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = MxAccent) }
                    items.isEmpty() -> MxEmpty(
                        title = if (tab == 2) "لا توجد مفضلة بعد" else "لا توجد أعمال مطابقة",
                        hint = if (tab == 2) "اضغط على القلب في صفحة أي عمل لتحفظه هنا." else "جرّب تصنيفاً آخر، أو كن أول من ينشر عملاً في هذا القسم.",
                    )
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) { items(items, key = { it.id }) { MxCard(it) { onOpen(it.id) } } }
                }
            }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onPublish,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = MslDesignTokens.accent, contentColor = MxOnAccent,
            icon = { MslSvgIcon(MslSvgIcons.Add, null, tint = MxOnAccent) },
            text = { Text("انشر مانهوا", fontWeight = FontWeight.Bold) },
        )
    }
}

@Composable
private fun MxCard(item: CommunityManhwaApi.Manhwa, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
            MxCover(item.coverPath, item.titleAr, Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))),
            )
            val latest = item.latestChapter
            Text(
                if (latest != null) "فصل ${if (latest % 1.0 == 0.0) latest.toLong().toString() else latest.toString()}" else "${item.chapterCount} فصل",
                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
            if (item.ageRating == "mature") {
                Text(
                    "+18", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                        .background(MslDesignTokens.danger).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Text(item.titleAr, color = MxText, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (item.titleEn.isNotBlank()) {
            Text(
                item.titleEn, color = MxMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Right),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 2) Details
// ---------------------------------------------------------------------------------------------

@Composable
private fun MxDetails(
    manhwa: CommunityManhwaApi.Manhwa,
    chapters: List<CommunityManhwaApi.Chapter>,
    isModerator: Boolean,
    isOwner: Boolean,
    onBack: () -> Unit,
    onRead: (CommunityManhwaApi.Chapter) -> Unit,
    onEdit: () -> Unit,
    onUpload: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var favorite by remember(manhwa.id) { mutableStateOf(manhwa.isFavorite) }
    var favoriteCount by remember(manhwa.id) { mutableStateOf(manhwa.favoriteCount) }
    var expanded by remember { mutableStateOf(false) }
    var newestFirst by remember { mutableStateOf(true) }
    var showReport by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var commentsChapter by remember { mutableStateOf<CommunityManhwaApi.Chapter?>(null) }
    var downloadedChapters by remember(manhwa.id) { mutableStateOf<Set<String>>(emptySet()) }
    var downloadProgress by remember(manhwa.id) { mutableStateOf<Map<String, Float>>(emptyMap()) }
    LaunchedEffect(chapters) {
        downloadedChapters = withContext(Dispatchers.IO) {
            chapters.filter { CommunityManhwaApi.isChapterDownloaded(context, it) }.map { it.id }.toSet()
        }
    }
    val readable = remember(chapters) { chapters.sortedBy { it.number } }
    val resume = readable.firstOrNull { it.id == manhwa.progressChapterId }
    val start = resume ?: readable.firstOrNull { it.reviewStatus == "approved" } ?: readable.firstOrNull()
    val shown = if (newestFirst) readable.reversed() else readable
    val approved = manhwa.reviewStatus == "approved"

    MxPage(
        title = manhwa.titleAr, onBack = onBack,
        actions = {
            if (isOwner) {
                IconButton(onClick = onEdit, modifier = Modifier.size(44.dp)) { MslSvgIcon(MslSvgIcons.Edit, "تعديل", tint = MxAccent) }
                IconButton(onClick = { confirmDelete = true }, modifier = Modifier.size(44.dp)) {
                    MslSvgIcon(MaterialSymbols.Rounded.Delete, "حذف", tint = MslDesignTokens.danger)
                }
            }
        },
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(MxSurface2, MxBg))).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom,
                ) {
                    MxCover(manhwa.coverPath, manhwa.titleAr, Modifier.width(112.dp).aspectRatio(3f / 4f))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(manhwa.titleAr, color = MxText, fontSize = 19.sp, fontWeight = FontWeight.Black)
                        if (manhwa.titleEn.isNotBlank()) {
                            Text(
                                manhwa.titleEn, color = MslDesignTokens.textSecondary, fontSize = 13.sp,
                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Right),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        manhwa.altTitles.takeIf { it.isNotEmpty() }?.let { Text("يُعرف أيضاً: ${it.joinToString("، ")}", color = MxMuted, fontSize = 11.sp, maxLines = 2) }
                        if (!approved) MxStatusBadge(manhwa.reviewStatus)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MxStat(manhwa.chapterCount.toString(), "فصل")
                    MxStat(mxCount(manhwa.viewCount), "قراءة")
                    MxStat(mxCount(favoriteCount.toLong()), "مفضلة")
                    MxStat(CommunityManhwaApi.statusLabel(manhwa.completionStatus), "الحالة")
                }
            }
            if (!approved && (isOwner || isModerator)) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) {
                        manhwa.rejectionReason?.let {
                            Text("سبب الرفض: $it", color = MslDesignTokens.danger, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MslDesignTokens.danger.copy(alpha = 0.12f)).padding(10.dp))
                        } ?: Text(
                            if (manhwa.reviewStatus == "pending") "العمل قيد المراجعة ولن يظهر للقراء حتى تتم الموافقة عليه." else "العمل مسودة ولا يراه غيرك. أضف الفصول ثم أرسله للمراجعة.",
                            color = MslDesignTokens.textSecondary, fontSize = 12.sp,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MxSurface2).padding(10.dp),
                        )
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionPrimary(
                            text = when {
                                start == null -> "لا توجد فصول بعد"
                                resume != null -> "تابع القراءة · فصل ${resume.numberLabel}"
                                else -> "ابدأ القراءة"
                            },
                            icon = R.drawable.ic_act_play,
                            enabled = start != null,
                            height = 62.dp,
                            accent = MxAccent,
                            modifier = Modifier.weight(2f),
                            onClick = { start?.let(onRead) },
                        )
                        ActionTile(
                            label = if (favorite) "في المفضلة" else "أضف للمفضلة",
                            icon = R.drawable.ic_act_bookmark,
                            active = favorite,
                            activeColor = Color(0xFFFBBF24),
                            height = 62.dp,
                            surface = MxSurface2,
                            line = MxLine,
                            idle = MxMuted,
                            textColor = MxText,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val target = !favorite
                                favorite = target
                                favoriteCount = (favoriteCount + if (target) 1 else -1).coerceAtLeast(0)
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { CommunityManhwaApi.setFavorite(context, manhwa.id, target) }
                                    if (!ok) {
                                        favorite = !target
                                        favoriteCount = (favoriteCount + if (target) -1 else 1).coerceAtLeast(0)
                                        Toast.makeText(context, "تعذّر تحديث المفضلة", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                        )
                    }
                    if (isOwner) {
                        OwnerToolsCard(surface = MxSurface2, line = MxLine, muted = MxMuted) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ActionTile("تعديل البيانات", R.drawable.ic_act_edit, onEdit, Modifier.weight(1f), height = 58.dp, surface = MxSurface, line = MxLine, idle = MxMuted, textColor = MxText)
                                ActionTile("إدارة الفصول", R.drawable.ic_act_add, onUpload, Modifier.weight(1f), height = 58.dp, surface = MxSurface, line = MxLine, idle = MxMuted, textColor = MxText)
                            }
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (listOf(CommunityManhwaApi.typeLabel(manhwa.workType), CommunityManhwaApi.ageLabel(manhwa.ageRating)) + manhwa.genres.map(CommunityManhwaApi::genreLabel))
                            .take(5).forEach { Text(it, color = MxAccent, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(MxSurface2).padding(horizontal = 9.dp, vertical = 3.dp)) }
                    }
                    if (manhwa.description.isNotBlank()) {
                        Text(
                            manhwa.description, color = MslDesignTokens.textSecondary, fontSize = 13.sp, lineHeight = 21.sp,
                            maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { expanded = !expanded },
                        )
                    }
                    val credits = listOfNotNull(
                        manhwa.publisherName.takeIf(String::isNotBlank)?.let { "نشره: $it" },
                        manhwa.authorName.takeIf(String::isNotBlank)?.let { "المؤلف: $it" },
                        manhwa.artistName.takeIf(String::isNotBlank)?.let { "الرسام: $it" },
                        manhwa.releaseYear?.let { "السنة: $it" },
                    )
                    if (credits.isNotEmpty()) Text(credits.joinToString("  ·  "), color = MxMuted, fontSize = 12.sp)
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("الفصول (${readable.size})", color = MxText, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    MxChip(if (newestFirst) "الأحدث أولاً" else "الأقدم أولاً", true) { newestFirst = !newestFirst }
                }
            }
            if (shown.isEmpty()) {
                item { MxEmpty("لا توجد فصول منشورة بعد", "سيظهر هنا كل فصل بعد موافقة الإدارة عليه.") }
            }
            items(shown, key = { it.id }) { chapter ->
                Row(
                    Modifier.fillMaxWidth().clickable { onRead(chapter) }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(chapter.displayTitle, color = MxText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${chapter.pageCount} صفحة · ${mxSizeLabel(chapter.sizeBytes)}", color = MxMuted, fontSize = 11.sp)
                        chapter.rejectionReason?.let { Text("مرفوض: $it", color = MslDesignTokens.danger, fontSize = 11.sp) }
                    }
                    if (chapter.reviewStatus != "approved") MxStatusBadge(chapter.reviewStatus)
                    if (chapter.id == manhwa.progressChapterId) MslSvgIcon(MslSvgIcons.Visibility, "آخر قراءة", tint = MxAccent, modifier = Modifier.size(18.dp))
                    IconButton(onClick = { commentsChapter = chapter }, modifier = Modifier.size(40.dp)) {
                        MslSvgIcon(MslSvgIcons.Chapters, "تعليقات ${chapter.displayTitle}", tint = MxAccent, modifier = Modifier.size(19.dp))
                    }
                    val progress = downloadProgress[chapter.id]
                    IconButton(
                        onClick = {
                            if (chapter.id !in downloadedChapters && chapter.id !in downloadProgress) {
                                downloadProgress = downloadProgress + (chapter.id to 0f)
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        CommunityManhwaApi.downloadChapterForOffline(
                                            context,
                                            chapter,
                                            onProgress = { value ->
                                            scope.launch { downloadProgress = downloadProgress + (chapter.id to value) }
                                            },
                                            manhwa = manhwa,
                                        )
                                    }
                                    downloadProgress = downloadProgress - chapter.id
                                    result.fold(
                                        onSuccess = { downloadedChapters = downloadedChapters + chapter.id; Toast.makeText(context, "تم تحميل ${chapter.displayTitle}", Toast.LENGTH_SHORT).show() },
                                        onFailure = { Toast.makeText(context, it.message ?: "تعذّر تحميل الفصل", Toast.LENGTH_LONG).show() },
                                    )
                                }
                            }
                        },
                        enabled = chapter.reviewStatus == "approved" || isOwner,
                        modifier = Modifier.size(40.dp),
                    ) {
                        if (progress != null) CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MxAccent)
                        else MslSvgIcon(if (chapter.id in downloadedChapters) MslSvgIcons.Downloaded else MslSvgIcons.Download, if (chapter.id in downloadedChapters) "تم التنزيل" else "تنزيل ${chapter.displayTitle}", tint = MxAccent, modifier = Modifier.size(20.dp))
                    }
                }
                HorizontalDivider(color = MxLine, modifier = Modifier.padding(horizontal = 16.dp))
            }
            if (!isOwner && approved) {
                item {
                    TextButton(onClick = { showReport = true }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                        MslSvgIcon(MslSvgIcons.Flag, null, tint = MxMuted, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إبلاغ عن العمل", color = MxMuted, fontSize = 13.sp)
                    }
                }
            }
        }
    }

    commentsChapter?.let { chapter ->
        MslCommentsDialog(
            title = "${manhwa.titleAr} · ${chapter.displayTitle}",
            discussionKey = "community-manhwa:${manhwa.id}:${chapter.id}",
            onDismiss = { commentsChapter = null },
        )
    }

    if (showReport) {
        var reason by remember { mutableStateOf("copyright") }
        var description by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showReport = false },
            title = { Text("إبلاغ عن العمل") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CommunityManhwaApi.reportReasons.forEach { (id, label) ->
                        Row(Modifier.fillMaxWidth().clickable { reason = id }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = reason == id, onClick = { reason = id })
                            Text(label, fontSize = 14.sp)
                        }
                    }
                    MxField("تفاصيل إضافية (اختياري)", description, { description = it.take(1000) }, minLines = 2, maxLines = 4)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showReport = false
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { CommunityManhwaApi.report(context, manhwa.id, null, reason, description) }
                        Toast.makeText(context, result.fold({ "تم إرسال البلاغ، شكراً لك" }, { it.message ?: "تعذّر إرسال البلاغ" }), Toast.LENGTH_LONG).show()
                    }
                }) { Text("إرسال") }
            },
            dismissButton = { TextButton(onClick = { showReport = false }) { Text("إلغاء") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("حذف العمل؟") },
            text = { Text("سيُحذف العمل وكل فصوله وملفاته نهائياً ولا يمكن التراجع.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { CommunityManhwaApi.deleteManhwa(context, manhwa, chapters) }
                        if (ok) onDeleted() else Toast.makeText(context, "تعذّر حذف العمل", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("حذف", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun MxStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = MxText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(label, color = MxMuted, fontSize = 11.sp)
    }
}
