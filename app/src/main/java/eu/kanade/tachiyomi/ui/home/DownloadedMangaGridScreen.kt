package eu.kanade.tachiyomi.ui.home

import eu.kanade.tachiyomi.mslime.MslSlimeLoader
import eu.kanade.tachiyomi.mslime.MslStateView
import eu.kanade.tachiyomi.mslime.mslPressable
import tachiyomi.presentation.core.components.SlimeMood
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository

data class DownloadedMangaItem(
    val manga: Manga,
    val chapterCount: Int,
    val cover: Any?,
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class DownloadedMangaGridViewModel(
    private val mangaRepository: MangaRepository,
    private val downloadCache: DownloadCache,
    private val coverCache: CoverCache,
) : ViewModel() {
    private val _items = MutableStateFlow<List<DownloadedMangaItem>?>(null)
    val items: StateFlow<List<DownloadedMangaItem>?> = _items

    init {
        viewModelScope.launch {
            downloadCache.changes.collectLatest { refresh() }
        }
    }

    private suspend fun refresh() {
        _items.value = withContext(Dispatchers.IO) {
            mangaRepository.getAllManga().mapNotNull { manga ->
                val count = downloadCache.getDownloadCount(manga)
                if (count <= 0) return@mapNotNull null
                val customCover = coverCache.getCustomCoverFile(manga.id).takeIf { it.isFile }
                val cachedCover = coverCache.getCoverFile(manga.thumbnailUrl)?.takeIf { it.isFile }
                DownloadedMangaItem(
                    manga = manga,
                    chapterCount = count,
                    cover = customCover ?: cachedCover ?: manga.thumbnailUrl,
                )
            }.sortedBy { it.manga.title.lowercase() }
        }
    }
}

class DownloadedMangaGridScreen : Screen() {
    @Composable
    override fun Content() = DownloadedMangaGridContent()
}

/** محتوى شاشة المانهوا المنزلة. يُستدعى من التبويب مباشرة (كان التبويب ينشئ كائن Screen دون عرضه فتظهر شاشة سوداء). */
@Composable
fun DownloadedMangaGridContent() {
    run {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<DownloadedMangaGridViewModel>()
        val items = viewModel.items.collectAsStateWithLifecycle().value

        Column(
            Modifier.fillMaxSize().background(MslDesignTokens.screenBackground).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("المانهوا المنزلة", color = MslDesignTokens.textPrimary, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                items?.let { "${it.size} عمل · ${it.sumOf(DownloadedMangaItem::chapterCount)} فصل محفوظ" }
                    ?: "جارٍ فحص التنزيلات المحفوظة على هذا الجهاز…",
                color = MslDesignTokens.textSecondary,
                fontSize = 13.sp,
            )
            when {
                items == null -> MslSlimeLoader()
                items.isEmpty() -> MslStateView(
                    title = "لا توجد مانهوا منزلة",
                    message = "نزّل فصولاً من أي عمل لتقرأها بلا إنترنت، وستظهر هنا.",
                    mood = SlimeMood.Neutral,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(items, key = { it.manga.id }) { item ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MslDesignTokens.glassSurface)
                                .mslPressable({ navigator.push(MangaScreen(item.manga.id)) }).padding(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            MangaCover.Book(
                                data = item.cover,
                                modifier = Modifier.fillMaxWidth(),
                                contentDescription = item.manga.title,
                                shape = RoundedCornerShape(14.dp),
                            )
                            Column(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MslDesignTokens.glassSurface)
                                    .padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    item.manga.title,
                                    color = MslDesignTokens.textPrimary,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${item.chapterCount} فصل محفوظ",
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
