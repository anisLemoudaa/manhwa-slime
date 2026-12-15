@file:Suppress("ktlint:standard:no-wildcard-imports")
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package eu.kanade.tachiyomi.mslime

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ReaderBg = Color(0xFF0B0F12)
private val ReaderChrome = Color(0xE6141A1F)

/** Vertical (webtoon-style) reader for one CBZ chapter. Downloads the file with the user's session; storage policy decides access. */
@Composable
internal fun MxReader(
    manhwa: CommunityManhwaApi.Manhwa,
    chapters: List<CommunityManhwaApi.Chapter>,
    chapter: CommunityManhwaApi.Chapter,
    onChapter: (CommunityManhwaApi.Chapter) -> Unit,
    onBack: () -> Unit,
    offlineOnly: Boolean = false,
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        CommunityReaderChromeState.updateReaderVisible(true)
        onDispose { CommunityReaderChromeState.updateReaderVisible(false) }
    }

    var retry by remember { mutableStateOf(0) }
    var progress by remember(chapter.id, retry) { mutableStateOf(0f) }
    var book by remember(chapter.id, retry) { mutableStateOf<CbzBook?>(null) }
    var error by remember(chapter.id, retry) { mutableStateOf<String?>(null) }
    var page by remember(chapter.id) { mutableStateOf(0) }
    var chromeVisible by remember { mutableStateOf(true) }
    val isOwner = manhwa.publisherId == MslSupabase.uid(context)

    LaunchedEffect(chapter.id, retry) {
        val result = withContext(Dispatchers.IO) { CommunityManhwaApi.downloadChapter(context, chapter) { progress = it } }
        result.fold(
            onSuccess = { file ->
                val opened = withContext(Dispatchers.IO) { CbzBook.open(file) }
                if (opened == null) {
                    error = "ملف الفصل تالف أو غير صالح"
                } else {
                    book = opened
                    if (!offlineOnly && !isOwner) withContext(Dispatchers.IO) { CommunityManhwaApi.incrementView(context, manhwa.id) }
                }
            },
            onFailure = { error = it.message ?: "تعذّر تحميل الفصل" },
        )
    }

    val openedBook = book
    DisposableEffect(openedBook) { onDispose { openedBook?.close() } }

    // Save reading position shortly after the reader settles, and once more when leaving.
    LaunchedEffect(chapter.id, page, openedBook) {
        if (openedBook == null || offlineOnly) return@LaunchedEffect
        delay(1200)
        withContext(Dispatchers.IO) { CommunityManhwaApi.saveProgress(context, manhwa.id, chapter.id, page) }
    }
    val latestPage by rememberUpdatedState(page)
    DisposableEffect(chapter.id, openedBook) {
        onDispose {
            if (openedBook != null && !offlineOnly) {
                val pageToSave = latestPage
                CoroutineScope(Dispatchers.IO).launch { CommunityManhwaApi.saveProgress(context, manhwa.id, chapter.id, pageToSave) }
            }
        }
    }

    val ordered = remember(chapters) { chapters.sortedBy { it.number } }
    val index = ordered.indexOfFirst { it.id == chapter.id }
    val previous = ordered.getOrNull(index - 1)
    val next = ordered.getOrNull(index + 1)

    Box(Modifier.fillMaxSize().background(ReaderBg)) {
        when {
            error != null -> Column(
                Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MslSvgIcon(MslSvgIcons.Warning, null, tint = MslDesignTokens.warning, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(10.dp))
                Text(error.orEmpty(), color = Color.White, textAlign = TextAlign.Center, fontSize = 14.sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MxButton("إعادة المحاولة", { retry++ }, compact = true)
                    MxButton("رجوع", onBack, primary = false, compact = true)
                }
            }
            openedBook == null -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(progress = { progress }, color = MslDesignTokens.accent)
                Spacer(Modifier.height(12.dp))
                Text("جارٍ تحميل الفصل… ${(progress * 100).toInt()}%", color = Color.White, fontSize = 13.sp)
            }
            else -> MxPages(
                book = openedBook,
                startPage = if (chapter.id == manhwa.progressChapterId) manhwa.progressPage else 0,
                onPage = { page = it },
                onTap = { chromeVisible = !chromeVisible },
                footer = {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("انتهى ${chapter.displayTitle}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (next != null) MxButton("الفصل التالي: ${next.numberLabel}", { onChapter(next) }) else Text("وصلت إلى آخر فصل متاح", color = MxMuted, fontSize = 13.sp)
                        MxButton("العودة للتفاصيل", onBack, primary = false)
                    }
                },
            )
        }

        if (chromeVisible) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().background(ReaderChrome).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) { MslSvgIcon(MslSvgIcons.Back, "رجوع", tint = Color.White) }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(manhwa.titleAr, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(chapter.displayTitle, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1)
                }
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(ReaderChrome).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MxButton("السابق", { previous?.let(onChapter) }, Modifier.weight(1f), primary = false, enabled = previous != null, compact = true)
                MxButton("التالي", { next?.let(onChapter) }, Modifier.weight(1f), enabled = next != null, compact = true)
            }
        }
        if (openedBook != null) {
            Text(
                "${(page + 1).coerceAtMost(openedBook.pageCount)} / ${openedBook.pageCount}",
                color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(if (chromeVisible) Alignment.BottomCenter else Alignment.BottomEnd)
                    .padding(bottom = if (chromeVisible) 76.dp else 16.dp, start = 16.dp, end = 16.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun MxPages(book: CbzBook, startPage: Int, onPage: (Int) -> Unit, onTap: () -> Unit, footer: @Composable () -> Unit) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startPage.coerceIn(0, (book.pageCount - 1).coerceAtLeast(0)))
    val density = LocalDensity.current
    val screenWidthPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    var ratios by remember(book) { mutableStateOf(emptyList<Float>()) }

    LaunchedEffect(book) { ratios = withContext(Dispatchers.IO) { List(book.pageCount) { book.aspectRatio(it) } } }
    LaunchedEffect(listState) { snapshotFlow { listState.firstVisibleItemIndex }.collect { onPage(it) } }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) },
    ) {
        items(book.pageCount, key = { it }) { pageIndex ->
            val bitmap by produceState<Bitmap?>(null, book, pageIndex) {
                value = withContext(Dispatchers.IO) { book.decode(pageIndex, screenWidthPx) }
            }
            val loaded = bitmap
            val ratio = (ratios.getOrNull(pageIndex) ?: loaded?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: 0.7f).coerceAtLeast(0.05f)
            Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Color(0xFF11161A)), contentAlignment = Alignment.Center) {
                if (loaded != null) {
                    Image(bitmap = loaded.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillWidth)
                } else {
                    CircularProgressIndicator(color = MslDesignTokens.accent, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                }
            }
        }
        item { footer() }
    }
}
