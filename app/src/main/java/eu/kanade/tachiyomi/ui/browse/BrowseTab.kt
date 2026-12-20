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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.snapshotFlow
import eu.kanade.tachiyomi.mslime.MslCatalogSearchBar
import eu.kanade.tachiyomi.mslime.MslMangaCategories
import eu.kanade.tachiyomi.mslime.MslWorkCard
import eu.kanade.tachiyomi.mslime.MslWorkGrid
import eu.kanade.tachiyomi.mslime.MslWorkGridSkeleton
import eu.kanade.tachiyomi.mslime.mslFetchProgressively
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Refresh
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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

/** Keeps the catalog alive while a work's details screen is open on top of it. */
private object MangaCatalogMemory {
    var entries: List<MangaCatalogItem> = emptyList()
    var nextPages: Map<Long, Int> = emptyMap()
    var sources: List<CatalogueSource> = emptyList()
    var loaded = false
    var category: String? = null
    var needsReload = false
    var scrollIndex = 0
    var scrollOffset = 0
}

private val mangaCatalogDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(8)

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
        var sources by remember { mutableStateOf(MangaCatalogMemory.sources) }
        var entries by remember { mutableStateOf(MangaCatalogMemory.entries) }
        var nextPages by remember { mutableStateOf(MangaCatalogMemory.nextPages) }
        var loading by remember { mutableStateOf(!MangaCatalogMemory.loaded) }
        var loadingMore by remember { mutableStateOf(false) }
        var errorMessage by remember { mutableStateOf<String?>(null) }
        var failedSources by remember { mutableStateOf(0) }
        var catalogJob by remember { mutableStateOf<Job?>(null) }
        var selectedCategory by remember { mutableStateOf(MslMangaCategories.all.firstOrNull { it.key == MangaCatalogMemory.category }) }

        suspend fun fetchPage(source: CatalogueSource, pageNumber: Int): MangaCatalogPageResult =
            try {
                val category = selectedCategory
                val page = withContext(mangaCatalogDispatcher) {
                    if (category != null) {
                        // Only sources that really expose this genre take part; the others are skipped, not guessed.
                        val filters = source.getFilterList()
                        if (MslMangaCategories.applyTo(filters, category)) source.getSearchManga(pageNumber, "", filters) else null
                    } else if (source.supportsLatest) {
                        source.getLatestUpdates(pageNumber)
                    } else {
                        source.getPopularManga(pageNumber)
                    }
                }
                if (page == null) {
                    MangaCatalogPageResult(source.id, source.name, emptyList(), null)
                } else {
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
                }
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

                val pagePointers = mutableMapOf<Long, Int>()
                val sourceErrors = mutableListOf<String>()
                var failed = 0
                // Show each source's works as soon as it answers instead of waiting for the slowest one.
                mslFetchProgressively(
                    items = sourceSnapshot,
                    fetch = { source -> fetchPage(source, 1) },
                    onResult = { result ->
                        result.error?.let {
                            failed++
                            sourceErrors += it
                        }
                        result.nextPage?.let { pagePointers[result.sourceId] = it }
                        nextPages = pagePointers.toMap()
                        failedSources = failed
                        if (result.items.isNotEmpty()) {
                            entries = entries + result.items
                            loading = false
                        }
                    },
                    onFinished = {
                        if (entries.isEmpty()) {
                            errorMessage = sourceErrors.firstOrNull()
                                ?: if (selectedCategory != null) {
                                    "لا يوفّر أي مصدر مفعّل هذا التصنيف حالياً. جرّب تصنيفاً آخر."
                                } else {
                                    "لم تُرجع المصادر أعمالاً في هذه الصفحة. اسحب للتحديث أو جرّب لاحقاً."
                                }
                        }
                        loading = false
                    },
                )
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
            if (sourceManagementVisible) {
                MangaCatalogMemory.needsReload = true
            } else if (!MangaCatalogMemory.loaded || MangaCatalogMemory.needsReload) {
                MangaCatalogMemory.needsReload = false
                reloadCatalog()
            }
        }
        SideEffect {
            MangaCatalogMemory.entries = entries
            MangaCatalogMemory.nextPages = nextPages
            MangaCatalogMemory.sources = sources
            MangaCatalogMemory.category = selectedCategory?.key
            if (!loading) MangaCatalogMemory.loaded = true
        }

        LaunchedEffect(Unit) {
            (context as? MainActivity)?.ready = true
        }

        BackHandler(enabled = sourceManagementVisible) { sourceManagementVisible = false }
        if (sourceManagementVisible) {
            SourceManagementContent(onBack = { sourceManagementVisible = false })
            return
        }

        val gridState = rememberLazyGridState(MangaCatalogMemory.scrollIndex, MangaCatalogMemory.scrollOffset)
        DisposableEffect(gridState) {
            onDispose {
                MangaCatalogMemory.scrollIndex = gridState.firstVisibleItemIndex
                MangaCatalogMemory.scrollOffset = gridState.firstVisibleItemScrollOffset
            }
        }
        LaunchedEffect(gridState, loading, nextPages.isNotEmpty()) {
            if (loading || nextPages.isEmpty()) return@LaunchedEffect
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { lastVisible ->
                if (lastVisible >= entries.lastIndex - 6) loadMore()
            }
        }

        Column(Modifier.fillMaxSize().background(MslDesignTokens.screenBackground)) {
            MslCatalogSearchBar(
                query = "",
                placeholder = "ابحث عن مانهوا أو مانغا…",
                onClick = { navigator.push(GlobalSearchScreen()) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                trailing = {
                    IconButton(onClick = { reloadCatalog() }, enabled = !loading, modifier = Modifier.size(40.dp)) {
                        Icon(
                            MaterialSymbols.Rounded.Refresh,
                            contentDescription = "تحديث",
                            tint = MslDesignTokens.textSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                },
            )

            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    MangaCategoryChip("الكل", selectedCategory == null) {
                        if (selectedCategory != null) {
                            selectedCategory = null
                            reloadCatalog()
                        }
                    }
                }
                items(MslMangaCategories.all) { category ->
                    MangaCategoryChip(category.label, selectedCategory == category) {
                        selectedCategory = category
                        reloadCatalog()
                    }
                }
            }
            if (selectedCategory != null) {
                Text(
                    "تظهر أعمال هذا التصنيف من المصادر التي توفّره فقط.",
                    color = MslDesignTokens.textMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )
            }

            when {
                loading && entries.isEmpty() -> MslWorkGridSkeleton(gridState, Modifier.fillMaxSize().weight(1f))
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
                    Button(
                        onClick = { reloadCatalog() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MslDesignTokens.accentBright,
                            contentColor = MslDesignTokens.background,
                        ),
                    ) { Text("إعادة المحاولة") }
                    TextButton(onClick = { sourceManagementVisible = true }) { Text("إدارة المصادر") }
                }
                else -> MslWorkGrid(Modifier.fillMaxWidth().weight(1f), gridState) {
                    items(entries) { entry ->
                        MslWorkCard(
                            title = entry.manga.title,
                            cover = entry.manga,
                            subtitle = entry.sourceName,
                            onClick = { navigator.push(MangaScreen(entry.manga.id, true)) },
                        )
                    }
                    if (loadingMore) {
                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    color = MslDesignTokens.accentBright,
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MangaCategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MslDesignTokens.accentBright else MslDesignTokens.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) MslDesignTokens.accentBright else MslDesignTokens.border),
    ) {
        Text(
            label,
            color = if (selected) MslDesignTokens.background else MslDesignTokens.textSecondary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
