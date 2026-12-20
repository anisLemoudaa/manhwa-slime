package eu.kanade.tachiyomi.novel

import eu.kanade.tachiyomi.mslime.MslStateView
import eu.kanade.tachiyomi.mslime.MslTitleText
import eu.kanade.tachiyomi.mslime.mslPressable
import tachiyomi.presentation.core.components.SlimeMood
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.mslime.CommunityNovelApi
import eu.kanade.tachiyomi.mslime.CommunityNovelOpenScreen
import eu.kanade.tachiyomi.mslime.MslAdultContentFilter
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.mslime.MslMetric
import eu.kanade.tachiyomi.mslime.MslMetricRow
import eu.kanade.tachiyomi.mslime.MslPageIntro
import eu.kanade.tachiyomi.mslime.MslSvgIcon
import eu.kanade.tachiyomi.mslime.MslSvgIcons
import eu.kanade.tachiyomi.ui.home.HomeScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DownloadedNovelsScreen : Screen() {
    @Composable
    override fun Content() = DownloadedNovelsContent()
}

@Composable
fun DownloadedNovelsContent(communityOnly: Boolean = false) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val store = remember { NovelOfflineStore(context) }
    var books by remember { mutableStateOf(emptyList<OfflineNovelBook>()) }
    var selected by remember { mutableStateOf<OfflineNovelBook?>(null) }

    fun reload() {
        scope.launch {
            books = withContext(Dispatchers.IO) {
                store.migrateFromHistory(NovelHistoryStore(context).all())
                val hideAdultContent = MslAdultContentFilter.isEnabled(context)
                store.downloadedNovels()
                    .filter { it.isCommunity == communityOnly }
                    .filterNot { book ->
                        hideAdultContent && (
                            book.contentNotice.lowercase() in setOf("mature", "adult", "nsfw", "18+", "18plus") ||
                                hasAdultContentMarker(book.title, book.description)
                            )
                    }
            }
        }
    }

    LaunchedEffect(books) {
        withContext(Dispatchers.IO) {
            books.filter { it.isCommunity }.forEach { CommunityNovelApi.warmDownloaded(context, it.novelPath) }
        }
    }

    LaunchedEffect(communityOnly) {
        reload()
        HomeScreen.downloadedRefreshEvents.collect {
            selected = null
            reload()
        }
    }

    Column(
        Modifier.fillMaxSize().background(MslDesignTokens.screenBackground).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MslPageIntro(
            eyebrow = "مكتبتك دون اتصال",
            title = selected?.title ?: if (communityOnly) "روايات المجتمع المنزلة" else "الروايات المنزلة",
            subtitle = selected?.let { "${it.chapters.size} فصل محفوظ وجاهز للقراءة دون إنترنت." }
                ?: "أعمالك المحفوظة للقراءة دون اتصال بالإنترنت.",
        )
        if (selected == null) {
            MslMetricRow(
                listOf(
                    MslMetric(books.size.toString(), if (communityOnly) "رواية مجتمع" else "رواية محفوظة"),
                    MslMetric(books.sumOf { it.chapters.size }.toString(), "فصل محفوظ"),
                    MslMetric("بلا إنترنت", "جاهزة للقراءة"),
                ),
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        run {
            if (books.isEmpty()) {
                MslStateView(
                    title = if (communityOnly) "لا توجد روايات مجتمع محفوظة" else "لا توجد روايات منزلة",
                    message = "نزّل فصولاً من أي رواية لتقرأها بلا إنترنت، وستظهر هنا.",
                    mood = SlimeMood.Neutral,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(books, key = { "${it.sourceId}:${it.novelPath}" }) { book ->
                        Column(
                            Modifier.fillMaxWidth().mslPressable({
                                // تُفتح صفحة العمل الأصلية نفسها بكل تفاصيلها (كأنك دخلت له من القائمة الرئيسية).
                                if (book.isCommunity) {
                                    navigator.push(CommunityNovelOpenScreen(book.novelPath))
                                } else {
                                    navigator.push(NovelDetailsScreen(book.sourceId, book.novelPath, book.title))
                                }
                            }),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MslDesignTokens.surfaceHighest),
                            ) {
                                if (!book.cover.isNullOrBlank()) {
                                    AsyncImage(
                                        model = book.cover,
                                        contentDescription = book.title,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)),
                                        contentScale = ContentScale.Crop,
                                    )
                                } else {
                                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f), contentAlignment = Alignment.Center) {
                                        Text("غلاف غير متوفر", color = MslDesignTokens.textMuted, fontSize = 10.sp)
                                    }
                                }
                            }
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MslDesignTokens.glassSurface)
                                    .padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                MslTitleText(
                                    book.title,
                                    color = MslDesignTokens.textPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                )
                                Text(
                                    "${book.chapters.size} فصل محفوظ",
                                    color = MslDesignTokens.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
