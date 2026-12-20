@file:Suppress("ktlint:standard:no-wildcard-imports")

package eu.kanade.tachiyomi.mslime

import tachiyomi.presentation.core.components.SlimeMood
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.novel.hasAdultContentMarker
import eu.kanade.tachiyomi.ui.home.HomeScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DownloadedCommunityManhwaScreen : Screen() {
    @Composable
    override fun Content() = DownloadedCommunityManhwaContent()
}

@Composable
fun DownloadedCommunityManhwaContent() {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    var works by remember { mutableStateOf<List<CommunityManhwaApi.OfflineWork>?>(null) }

    fun reload() {
        scope.launch {
            val hideAdult = MslAdultContentFilter.isEnabled(context)
            fun visibleWorks() = CommunityManhwaApi.downloadedWorks(context).filterNot { work ->
                hideAdult && (work.manhwa.ageRating == "mature" || hasAdultContentMarker(work.manhwa.titleAr, work.manhwa.description))
            }
            works = withContext(Dispatchers.IO) { visibleWorks() }
            withContext(Dispatchers.IO) {
                CommunityManhwaApi.backfillDownloadedWorks(context)
                CommunityManhwaApi.warmDownloadedWorks(context)
            }
            works = withContext(Dispatchers.IO) { visibleWorks() }
        }
    }

    LaunchedEffect(Unit) {
        reload()
        HomeScreen.downloadedRefreshEvents.collect { reload() }
    }

    MxPage(title = "مانهوا المجتمع المنزلة", onBack = null) {
        when {
            works == null -> MslSlimeLoader()
            works!!.isEmpty() -> MslStateView(
                title = "لا توجد مانهوا مجتمع محفوظة",
                message = "نزّل فصولاً من أي عمل لتقرأها بلا إنترنت، وستظهر هنا.",
                mood = SlimeMood.Neutral,
                modifier = Modifier.fillMaxSize(),
            )
            else -> Column(Modifier.fillMaxSize()) {
                Text(
                    "${works!!.size} عمل · ${works!!.sumOf { it.chapters.size }} فصل محفوظ",
                    color = MxMuted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(works!!, key = { it.manhwa.id }) { work ->
                        Column(
                            // تُفتح صفحة العمل الأصلية نفسها (كأنك دخلت له من مانهوا المجتمع) بكل تفاصيلها.
                            Modifier.fillMaxWidth().mslPressable({ navigator.push(CommunityManhwaOpenScreen(work.manhwa.id)) }),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            val coverModel: Any? = work.localCoverPath?.let(::File)
                                ?: CommunityManhwaApi.coverUrl(work.manhwa.coverPath)
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)).background(MxSurface2),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (coverModel != null) {
                                    AsyncImage(
                                        model = coverModel,
                                        contentDescription = work.manhwa.titleAr,
                                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)),
                                        contentScale = ContentScale.Crop,
                                    )
                                } else {
                                    Text("غلاف غير متوفر", color = MxMuted, fontSize = 10.sp)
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
                                    work.manhwa.titleAr.ifBlank { work.manhwa.titleEn },
                                    color = MxText,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                )
                                Text("${work.chapters.size} فصل محفوظ", color = MxMuted, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
