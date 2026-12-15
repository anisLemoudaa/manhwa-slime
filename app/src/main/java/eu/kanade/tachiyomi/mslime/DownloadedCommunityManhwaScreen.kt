@file:Suppress("ktlint:standard:no-wildcard-imports")

package eu.kanade.tachiyomi.mslime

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
    val scope = rememberCoroutineScope()
    var works by remember { mutableStateOf<List<CommunityManhwaApi.OfflineWork>?>(null) }
    var selected by remember { mutableStateOf<CommunityManhwaApi.OfflineWork?>(null) }
    var reading by remember { mutableStateOf<CommunityManhwaApi.Chapter?>(null) }

    fun reload() {
        scope.launch {
            val hideAdult = MslAdultContentFilter.isEnabled(context)
            fun visibleWorks() = CommunityManhwaApi.downloadedWorks(context).filterNot { work ->
                hideAdult && (work.manhwa.ageRating == "mature" || hasAdultContentMarker(work.manhwa.titleAr, work.manhwa.description))
            }
            works = withContext(Dispatchers.IO) { visibleWorks() }
            withContext(Dispatchers.IO) { CommunityManhwaApi.backfillDownloadedWorks(context) }
            works = withContext(Dispatchers.IO) { visibleWorks() }
        }
    }

    LaunchedEffect(Unit) {
        reload()
        HomeScreen.downloadedRefreshEvents.collect {
            selected = null
            reading = null
            reload()
        }
    }

    val activeWork = selected
    val activeChapter = reading
    if (activeWork != null && activeChapter != null) {
        MxReader(
            manhwa = activeWork.manhwa,
            chapters = activeWork.chapters,
            chapter = activeChapter,
            onChapter = { reading = it },
            onBack = { reading = null },
            offlineOnly = true,
        )
        return
    }

    MxPage(
        title = activeWork?.manhwa?.titleAr ?: "مانهوا المجتمع المنزلة",
        onBack = if (activeWork != null) ({ selected = null }) else null,
    ) {
        if (activeWork != null) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${activeWork.chapters.size} فصل محفوظ", color = MxMuted, fontSize = 13.sp)
                    Text("القراءة دون إنترنت", color = MxAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(activeWork.chapters, key = { it.id }) { chapter ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp))
                                .background(MxSurface).clickable { reading = chapter }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(chapter.displayTitle, color = MxText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${chapter.pageCount} صفحة محفوظة", color = MxMuted, fontSize = 11.sp)
                            }
                            Text("قراءة", color = MxAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            when {
                works == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MxAccent)
                }
                works!!.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("لا توجد فصول مانهوا مجتمع محفوظة بعد", color = MxMuted)
                }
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
                                Modifier.fillMaxWidth().clickable { selected = work },
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                val coverModel: Any? = work.localCoverPath?.let(::File)
                                    ?: CommunityManhwaApi.coverUrl(work.manhwa.coverPath)
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp))
                                        .background(MxSurface2),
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
                                Text(
                                    work.manhwa.titleAr.ifBlank { work.manhwa.titleEn },
                                    color = MxText,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
