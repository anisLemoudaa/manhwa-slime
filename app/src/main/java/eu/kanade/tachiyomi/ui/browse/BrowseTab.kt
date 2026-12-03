package eu.kanade.tachiyomi.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.mslime.MslPageIntro
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.home.SourceManagementContent
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.isAdultContent
import tachiyomi.source.local.isLocal
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

private data class MangaCatalogItem(
    val manga: Manga,
    val sourceName: String,
)

private data class MangaCatalogPageResult(
    val sourceId: Long,
    val sourceName: String,
    val items: List<MangaCatalogItem>,
    val nextPage: Int?,
    val error: String? = null,
)

private val mangaCatalogDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(4)

data object BrowseTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_browse_enter)
            return TabOptions(
                index = 2u,
                title = stringResource(MR.strings.browse),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        navigator.push(GlobalSearchScreen())
    }

    private val switchToExtensionTabChannel = Channel<Unit>(1, BufferOverflow.DROP_OLDEST)

    /** Opens the existing source-management UI from the drawer shortcut. */
    fun showExtension() {
        switchToExtensionTabChannel.trySend(Unit)
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var sourceManagementVisible by remember { mutableStateOf(false) }
        var sources by remember { mutableStateOf<List<CatalogueSource>>(emptyList()) }
        var entries by remember { mutableStateOf<List<MangaCatalogItem>>(emptyList()) }
        var nextPages by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
        var loading by remember { mutableStateOf(true) }
        var loadingMore by remember { mutableStateOf(false) }
        var errorMessage by remember { mutableStateOf<String?>(null) }
        var failedSources by remember { mutableStateOf(0) }
        var catalogJob by remember { mutableStateOf<Job?>(null) }

        suspend fun fetchPage(source: CatalogueSource, pageNumber: Int): MangaCatalogPageResult =
            try {
                val page = withContext(mangaCatalogDispatcher) {
                    if (source.supportsLatest) source.getLatestUpdates(pageNumber) else source.getPopularManga(pageNumber)
                }
                val hideAdult = context.appGraph.basePreferences.hideAdultContent.get()
                val remoteItems = page.mangas
                    .map { it.toDomainManga(source.id) }
                    .filterNot { hideAdult && it.isAdultContent() }
                val localItems = if (remoteItems.isEmpty()) {
                    emptyList()
                } else {
                    withContext(mangaCatalogDispatcher) { context.appGraph.networkToLocalManga(remoteItems) }
                }
                MangaCatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = localItems.map { MangaCatalogItem(it, source.name) },
                    nextPage = if (page.hasNextPage) pageNumber + 1 else null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                MangaCatalogPageResult(
                    sourceId = source.id,
                    sourceName = source.name,
                    items = emptyList(),
                    nextPage = pageNumber,
                    error = failure.localizedMessage?.take(140) ?: "تعذّر الاتصال بالمصدر.",
                )
            }

        fun reloadCatalog() {
            catalogJob?.cancel()
            catalogJob = scope.launch {
                loading = true
                loadingMore = false
                errorMessage = null
                failedSources = 0
                entries = emptyList()
                nextPages = emptyMap()

                val sourceSnapshot: List<CatalogueSource> = try {
                    withContext(Dispatchers.IO) {
                        val preferences = context.appGraph.sourcePreferences
                        val enabledLanguages = preferences.enabledLanguages.get()
                        val disabledSources = preferences.disabledSources.get()
                        context.appGraph.sourceManager.getAll()
                            .filterIsInstance<CatalogueSource>()
                            .filter { source ->
                                (source.lang in enabledLanguages || source.isLocal()) &&
                                    source.id.toString() !in disabledSources
                            }
                            .sortedBy { it.name.lowercase() }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                sources = sourceSnapshot
                if (sourceSnapshot.isEmpty()) {
                    errorMessage = "لا توجد مصادر مانهوا مفعّلة حالياً. افتح «إدارة المصادر» لتفعيل المصادر وتثبيتها."
                    loading = false
                    return@launch
                }

                val results: List<MangaCatalogPageResult> = supervisorScope {
                    sourceSnapshot.map { source -> async { fetchPage(source, 1) } }.awaitAll()
                }
                entries = results.flatMap { it.items }
                nextPages = results.mapNotNull { result -> result.nextPage?.let { result.sourceId to it } }.toMap()
                failedSources = results.count { it.error != null }
                if (entries.isEmpty()) {
                    errorMessage = results.firstNotNullOfOrNull { it.error }
                        ?: "لم تُرجع المصادر أعمالاً في هذه الصفحة. اسحب للتحديث أو جرّب لاحقاً."
                }
                loading = false
            }
        }

        fun loadMore() {
            if (loading || loadingMore || nextPages.isEmpty()) return
            val pageSnapshot = nextPages
            val sourceSnapshot = sources.filter { it.id in pageSnapshot.keys }
            if (sourceSnapshot.isEmpty()) return
            loadingMore = true
            scope.launch {
                val results: List<MangaCatalogPageResult> = supervisorScope {
                    sourceSnapshot.map { source ->
                        async { fetchPage(source, pageSnapshot.getValue(source.id)) }
                    }.awaitAll()
                }
                entries = entries + results.flatMap { it.items }
                nextPages = nextPages.toMutableMap().apply {
                    results.forEach { result ->
                        if (result.error != null) {
                            // Keep the same page number so a later tap can retry this source.
                            this[result.sourceId] = pageSnapshot[result.sourceId] ?: 2
                        } else if (result.nextPage == null) {
                            remove(result.sourceId)
                        } else {
                            this[result.sourceId] = result.nextPage
                        }
                    }
                }
                failedSources = results.count { it.error != null }
                loadingMore = false
            }
        }

        LaunchedEffect(Unit) {
            switchToExtensionTabChannel.receiveAsFlow().collectLatest {
                sourceManagementVisible = true
            }
        }

        LaunchedEffect(sourceManagementVisible) {
            if (!sourceManagementVisible) reloadCatalog()
        }

        LaunchedEffect(Unit) {
            (context as? MainActivity)?.ready = true
        }

        BackHandler(enabled = sourceManagementVisible) { sourceManagementVisible = false }
        if (sourceManagementVisible) {
            SourceManagementContent(onBack = { sourceManagementVisible = false })
            return
        }

        Column(Modifier.fillMaxSize().background(MslDesignTokens.background)) {
            MslPageIntro(
                eyebrow = "كتالوج الأعمال",
                title = "المانهوا والمانغا",
                subtitle = "أعمال من جميع مصادر المانهوا المفعّلة والمثبتة.",
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (sources.isEmpty()) "كتالوج المصادر" else "${entries.size} عمل من ${sources.size} مصدر",
                    color = MslDesignTokens.textSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { navigator.push(GlobalSearchScreen()) }) { Text("بحث") }
                    TextButton(onClick = { reloadCatalog() }, enabled = !loading) { Text("تحديث") }
                }
            }

            when {
                loading && entries.isEmpty() -> Box(
                    Modifier.fillMaxSize().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MslDesignTokens.accentBright)
                }
                entries.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().weight(1f).padding(26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        errorMessage ?: "لا توجد أعمال لعرضها حالياً.",
                        color = MslDesignTokens.textSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { reloadCatalog() }) { Text("إعادة المحاولة") }
                    TextButton(onClick = { sourceManagementVisible = true }) { Text("إدارة المصادر") }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(entries) { entry ->
                            MangaCatalogCard(entry) {
                                navigator.push(MangaScreen(entry.manga.id, true))
                            }
                        }
                    }
                    if (failedSources > 0) {
                        Text(
                            "تعذّر تحميل بعض المصادر ($failedSources). بقية الأعمال متاحة.",
                            color = MslDesignTokens.textMuted,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                        )
                    }
                    if (loadingMore) {
                        CircularProgressIndicator(
                            color = MslDesignTokens.accentBright,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(8.dp),
                        )
                    } else if (nextPages.isNotEmpty()) {
                        TextButton(onClick = { loadMore() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Text("تحميل المزيد من الأعمال")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MangaCatalogCard(
    entry: MangaCatalogItem,
    onClick: () -> Unit,
) {
    val coverShape = RoundedCornerShape(13.dp)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.fillMaxWidth()) {
            MangaCover.Book(
                data = entry.manga,
                modifier = Modifier.fillMaxWidth(),
                contentDescription = entry.manga.title,
                shape = coverShape,
                onClick = onClick,
            )
            Box(
                Modifier
                    .matchParentSize()
                    .clip(coverShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC05090D)),
                            startY = 110f,
                        ),
                    ),
            )
            Text(
                text = entry.manga.title,
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 7.dp, vertical = 8.dp),
            )
        }
        Text(
            text = entry.sourceName,
            color = MslDesignTokens.textMuted,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
