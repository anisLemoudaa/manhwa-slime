@file:Suppress("ktlint:standard:max-line-length", "ktlint:standard:no-wildcard-imports")

@file:OptIn(ExperimentalMaterial3Api::class)

package eu.kanade.tachiyomi.novel

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.GestureDetector
import android.view.View
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.mslime.MslAds
import eu.kanade.tachiyomi.mslime.MslAdultContentFilter
import eu.kanade.tachiyomi.mslime.MslChapterAccess
import eu.kanade.tachiyomi.mslime.MslAiNovelTranslation
import eu.kanade.tachiyomi.mslime.MslCommentsDialog
import eu.kanade.tachiyomi.mslime.MslChatIcon
import eu.kanade.tachiyomi.mslime.MslFavoriteItem
import eu.kanade.tachiyomi.mslime.MslFavoriteKind
import eu.kanade.tachiyomi.mslime.MslFavorites
import eu.kanade.tachiyomi.mslime.MslRank
import eu.kanade.tachiyomi.mslime.MslReadingTasks
import eu.kanade.tachiyomi.mslime.MslTranslate
import eu.kanade.tachiyomi.mslime.MslWallet
import eu.kanade.tachiyomi.mslime.MslCatalogSearchBar
import eu.kanade.tachiyomi.mslime.MslSvgIcon
import eu.kanade.tachiyomi.mslime.MslWorkCard
import eu.kanade.tachiyomi.mslime.MslWorkGrid
import eu.kanade.tachiyomi.mslime.MslWorkGridSkeleton
import eu.kanade.tachiyomi.mslime.mslFetchProgressively
import eu.kanade.tachiyomi.mslime.MslSvgIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.util.UUID
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Favorite
import mihon.icons.materialsymbols.roundedfilled.Favorite

internal suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

private fun WebView.scrollableRange(): Int =
    (contentHeight * scale - height).toInt().coerceAtLeast(1)

@Composable
private fun NovelToolbar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(color = eu.kanade.tachiyomi.mslime.MslDesignTokens.glassSurface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .heightIn(min = 64.dp)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.widthIn(min = 56.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                navigationIcon()
            }
            Box(
                modifier = Modifier.weight(1f),
            ) {
                title()
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

private data class NovelUiState(
    val sources: List<NovelSourceRuntime> = emptyList(),
    val selectedSource: String? = null,
    val allSources: Boolean = false,
    val categories: List<NovelCategory> = emptyList(),
    val selectedCategory: NovelCategory? = null,
    val novels: List<NovelItem> = emptyList(),
    val latestNovel: NovelItem? = null,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val page: Int = 1,
    val query: String = "",
    val sortMode: String = "new",
    val layoutMode: String = "grid",
    val repoDialog: Boolean = false,
    val repoUrl: String = "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json",
    val repoEntries: List<NovelRepositoryEntry> = emptyList(),
    val savedRepositories: List<String> = emptyList(),
    val catalogLoading: Boolean = false,
    val installingId: String? = null,
    val inputMode: NovelInputMode = NovelInputMode.REPOSITORY,
    val showFavorites: Boolean = false,
    val error: String? = null,
    val info: String? = null,
)

private enum class NovelInputMode { REPOSITORY, DIRECT_URL }

private fun isValidNovelHttpUrl(value: String): Boolean = runCatching {
    val parsed = java.net.URI(value.trim())
    parsed.scheme in setOf("http", "https") && !parsed.host.isNullOrBlank()
}.getOrDefault(false)

class NovelSectionScreen : Screen() {
    @Composable
    override fun Content() {
        NovelSectionContent()
    }
}

@Composable
fun NovelSectionContent() {
    NovelTheme { NovelSectionContentBody() }
}

/** Keeps the novels list, search text and scroll position while a novel's details are open on top. */
private object NovelSectionMemory {
    var state: NovelUiState? = null
    var scrollIndex = 0
    var scrollOffset = 0
}

@Composable
private fun NovelSectionContentBody() {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val manager = remember { NovelManagerHolder.get(context) }
    val uiPrefs = remember { context.getSharedPreferences("msl_novel_ui", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val restoredState = remember { NovelSectionMemory.state?.copy(loadingMore = false, repoDialog = false, installingId = null) }
    var state by remember {
        mutableStateOf(
            restoredState ?: NovelUiState(
                selectedSource = uiPrefs.getString("last_source", null),
                allSources = false,
                sortMode = "new",
                layoutMode = "grid",
            ),
        )
    }
    var pluginsInitialized by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    val favoriteSnapshot by MslFavorites.snapshot.collectAsState()
    val favoriteKeys = remember(favoriteSnapshot.items) {
        favoriteSnapshot.items.filter { it.kind == MslFavoriteKind.NOVEL }.map { it.itemKey }.toSet()
    }

    LaunchedEffect(Unit) {
        if (!favoriteSnapshot.loaded && !favoriteSnapshot.loading) MslFavorites.load(context)
    }

    // One source at a time: results are never merged across sources.
    suspend fun fetchPage(
        source: NovelSourceRuntime,
        query: String,
        sortMode: String,
        category: NovelCategory?,
        page: Int,
    ): List<NovelItem> {
        val raw = withContext(Dispatchers.IO) {
            when {
                query.isNotBlank() -> manager.search(source.id, query, page = page)
                category != null -> manager.popular(source.id, page = page, filters = novelFilterPayload(source, category))
                sortMode == "popular" -> manager.popular(source.id, page = page)
                else -> manager.latest(source.id, page = page)
            }
        }
        return raw.map { it.copy(sourceId = source.id, sourceName = source.name) }
            .filterNot { MslAdultContentFilter.isEnabled(context) && it.isAdultContent() }
            .distinctBy { "${it.sourceId}:${it.path}" }
            .let { items -> if (sortMode == "rating") items.sortedByDescending { it.ratingValue() ?: -1.0 } else items }
    }

    fun reload(sourceId: String? = state.selectedSource) {
        searchJob?.cancel()
        searchJob = scope.launch {
            val querySnapshot = state.query.trim()
            if (querySnapshot.isNotEmpty()) delay(250)
            val sources = runCatching {
                if (!pluginsInitialized) {
                    manager.ensureLoaded()
                    pluginsInitialized = true
                }
                manager.refreshInstalledSources()
            }.getOrDefault(emptyList())

            val sid = listOfNotNull(sourceId, uiPrefs.getString("last_source", null))
                .firstOrNull { id -> sources.any { it.id == id } }
                ?: sources.firstOrNull()?.id
            val source = sources.firstOrNull { it.id == sid }
            val categories = source?.let(::novelCategoriesOf).orEmpty()
            val category = state.selectedCategory?.takeIf { chosen ->
                chosen.sourceId == sid && categories.any { it.filterKey == chosen.filterKey && it.value == chosen.value }
            }
            state = state.copy(
                sources = sources,
                selectedSource = sid,
                allSources = false,
                categories = categories,
                selectedCategory = category,
                novels = emptyList(),
                loading = true,
                loadingMore = false,
                page = 1,
                hasMore = true,
                latestNovel = null,
                error = null,
                info = null,
            )
            if (source == null) {
                state = state.copy(loading = false, hasMore = false)
                return@launch
            }

            uiPrefs.edit().putString("last_source", source.id).apply()
            val sortMode = state.sortMode
            val result = runCatching { fetchPage(source, querySnapshot, sortMode, category, 1) }
            if (state.query.trim() != querySnapshot || state.selectedSource != sid || state.selectedCategory != category) {
                return@launch
            }
            val novels = result.getOrDefault(emptyList())
            state = state.copy(
                novels = novels,
                latestNovel = if (querySnapshot.isBlank()) novels.firstOrNull() else null,
                loading = false,
                hasMore = novels.isNotEmpty(),
                error = if (novels.isEmpty()) result.exceptionOrNull()?.message ?: null else null,
            )
        }
    }

    fun loadMore() {
        val snapshot = state
        if (snapshot.loading || snapshot.loadingMore || !snapshot.hasMore || snapshot.showFavorites) return
        val source = snapshot.sources.firstOrNull { it.id == snapshot.selectedSource } ?: return
        val nextPage = snapshot.page + 1
        state = snapshot.copy(loadingMore = true)
        scope.launch {
            val result = runCatching {
                fetchPage(source, snapshot.query.trim(), snapshot.sortMode, snapshot.selectedCategory, nextPage)
            }
            val additions = result.getOrDefault(emptyList())
            if (state.selectedSource == snapshot.selectedSource && state.query == snapshot.query &&
                state.selectedCategory == snapshot.selectedCategory && state.page == snapshot.page
            ) {
                val merged = (state.novels + additions)
                    .distinctBy { "${it.sourceId}:${it.path}" }
                    .let { items -> if (snapshot.sortMode == "rating") items.sortedByDescending { it.ratingValue() ?: -1.0 } else items }
                state = state.copy(
                    novels = merged,
                    page = nextPage,
                    loadingMore = false,
                    // Sources that ignore the page number would repeat themselves: stop as soon as nothing new arrives.
                    hasMore = merged.size > state.novels.size,
                    error = if (additions.isEmpty()) result.exceptionOrNull()?.message else state.error,
                )
            } else {
                state = state.copy(loadingMore = false)
            }
        }
    }

    androidx.compose.runtime.SideEffect { NovelSectionMemory.state = state }
    LaunchedEffect(Unit) {
        // Coming back from a details screen: keep the restored list instead of searching again.
        if (restoredState == null || restoredState.loading || restoredState.sources.isEmpty()) {
            reload(sourceId = uiPrefs.getString("last_source", null))
        }
    }

    val installEntry: (NovelRepositoryEntry) -> Unit = { entry ->
        state = state.copy(installingId = entry.id, error = null, info = null)
        scope.launch {
            val result = runCatching { manager.install(entry, entry.repositoryUrl ?: state.repoUrl.trim()) }
            if (result.isFailure) {
                state =
                    state.copy(installingId = null, error = result.exceptionOrNull()?.message ?: "تعذّر تثبيت المصدر.")
            } else {
                val installed = result.getOrThrow()
                Toast.makeText(context, "تم تثبيت ${installed.name} بنجاح", Toast.LENGTH_LONG).show()
                state = state.copy(installingId = null, repoDialog = false)
                // Jump straight to the source that was just installed.
                reload(sourceId = installed.id)
            }
        }
    }

    NovelShell(
        state = state,
        favoriteKeys = favoriteKeys,
        onToggleFavorite = { item ->
            val sid = item.sourceId ?: state.selectedSource
            if (sid != null) {
                scope.launch {
                    val error = MslFavorites.toggle(
                        context,
                        MslFavoriteItem(
                            kind = MslFavoriteKind.NOVEL,
                            itemKey = "$sid::${item.path}",
                            title = item.name,
                            cover = item.cover,
                            sourceId = sid,
                        ),
                    )
                    if (error != null) Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                }
            }
        },
        onToggleFavoriteFilter = { state = state.copy(showFavorites = !state.showFavorites) },
        onSearch = { query ->
            // Searching works inside the chosen source only; a typed query replaces the category filter.
            state = state.copy(query = query, selectedCategory = null, info = null, loading = true, error = null)
            reload()
        },
        onSelectSource = { id ->
            state = state.copy(selectedCategory = null, loading = true, error = null)
            reload(sourceId = id)
        },
        onSelectCategory = { category ->
            state = state.copy(selectedCategory = category, query = "", loading = true, error = null)
            reload()
        },
        onSelectSort = { sort ->
            uiPrefs.edit().putString("sort_mode", sort).apply()
            state = state.copy(sortMode = sort, loading = true)
            reload()
        },
        onToggleLayout = {
            val layout = if (state.layoutMode == "grid") "list" else "grid"
            uiPrefs.edit().putString("layout_mode", layout).apply()
            state = state.copy(layoutMode = layout)
        },
        onRetry = { reload() },
        onLoadMore = { loadMore() },
        onAddRepository = {
            state = state.copy(repoDialog = true, error = null, info = null)
            scope.launch {
                state =
                    state.copy(savedRepositories = withContext(Dispatchers.IO) { manager.repositories() })
            }
        },
        onInputModeChange = {
            state = state.copy(inputMode = it, repoEntries = emptyList(), error = null, info = null)
        },
        onRepoUrlChange = { state = state.copy(repoUrl = it, error = null, info = null) },
        onInstall = installEntry,
        onInstallDirect = {
            val url = state.repoUrl.trim()
            if (!isValidNovelHttpUrl(url)) {
                state = state.copy(error = "الرابط غير صالح. أدخل عنوانًا كاملًا يبدأ بـ https:// أو http://")
            } else {
                state = state.copy(installingId = "direct", error = null, info = null)
                scope.launch {
                    val result = runCatching { manager.installFromUrl(url, repositoryUrl = null) }
                    if (result.isFailure) {
                        state =
                            state.copy(
                                installingId = null,
                                error =
                                result.exceptionOrNull()?.message ?: "تعذّر تثبيت الإضافة.",
                            )
                    } else {
                        val installed = result.getOrThrow()
                        Toast.makeText(context, "تم تثبيت ${installed.name} بنجاح", Toast.LENGTH_LONG).show()
                        state = state.copy(installingId = null, repoDialog = false)
                        reload(sourceId = installed.id)
                    }
                }
            }
        },
        onOpen = { item ->
            val sourceId = item.sourceId ?: state.selectedSource
            if (sourceId != null) navigator.push(NovelDetailsScreen(sourceId, item.path, item.name))
        },
        onContinueRead = { item ->
            val sourceId = item.sourceId ?: state.selectedSource
            if (sourceId != null) {
                scope.launch {
                    val history = withContext(Dispatchers.IO) {
                        NovelHistoryStore(context).all().firstOrNull {
                            it.sourceId == sourceId && it.novelPath == item.path
                        }
                    }
                    if (history == null) {
                        navigator.push(NovelDetailsScreen(sourceId, item.path, item.name))
                    } else {
                        val result = runCatching {
                            withContext(Dispatchers.IO) {
                                manager.ensureLoaded()
                                manager.details(sourceId, item.path)
                            }
                        }
                        val details = result.getOrNull()
                        val chapters = details?.chapters.orEmpty()
                        if (details == null || chapters.isEmpty() ||
                            (MslAdultContentFilter.isEnabled(context) && details.isAdultContent())
                        ) {
                            navigator.push(NovelDetailsScreen(sourceId, item.path, item.name))
                        } else {
                            val index = chapters.indexOfFirst { it.path == history.chapterPath }.takeIf { it >= 0 }
                                ?: history.chapterIndex.coerceIn(0, chapters.lastIndex)
                            navigator.push(
                                NovelReaderScreen(
                                    sourceId = sourceId,
                                    novelPath = details.path,
                                    novelName = details.name ?: item.name,
                                    novelCover = details.cover ?: item.cover,
                                    chapters = chapters,
                                    chapterIndex = index,
                                    novelDescription = details.summary,
                                ),
                            )
                        }
                    }
                }
            }
        },
        onCloseRepo = { state = state.copy(repoDialog = false, error = null) },
        onLoadRepo = {
            val url = state.repoUrl.trim()
            if (!isValidNovelHttpUrl(url)) {
                state = state.copy(error = "الرابط غير صالح. الصق رابط ملف مستودع يبدأ بـ https:// أو http://")
            } else {
                state = state.copy(catalogLoading = true, error = null, info = null)
                scope.launch {
                    val result = runCatching { manager.loadRepository(url) }
                    state = state.copy(
                        repoEntries = result.getOrDefault(emptyList()),
                        savedRepositories = withContext(Dispatchers.IO) { manager.repositories() },
                        catalogLoading = false,
                        error = result.exceptionOrNull()?.message,
                        info = result.getOrNull()?.let { "تم العثور على ${it.size} مصدرًا" },
                    )
                }
            }
        },
        onRemoveRepository = { url ->
            scope.launch {
                manager.removeRepository(url)
                state = state.copy(
                    savedRepositories = withContext(Dispatchers.IO) { manager.repositories() },
                    info = "تمت إزالة المستودع من القائمة",
                )
            }
        },
        onShosetsuRepositoryLoaded = { entries ->
            state = state.copy(
                repoEntries = entries,
                catalogLoading = false,
                error = null,
                info = when {
                    entries.any { it.runtimeType == IREADER_APK_RUNTIME_TYPE } && entries.any { it.runtimeType == IREADER_RUNTIME_TYPE } ->
                        "تم العثور على ${entries.count { it.runtimeType == IREADER_APK_RUNTIME_TYPE }} مصدر APK و${entries.count { it.runtimeType == IREADER_RUNTIME_TYPE }} مصدر JavaScript من IReader"
                    entries.any { it.runtimeType == IREADER_APK_RUNTIME_TYPE } ->
                        "تم العثور على ${entries.count { it.runtimeType == IREADER_APK_RUNTIME_TYPE }} مصدرًا من إضافات IReader الأصلية"
                    entries.any { it.runtimeType == IREADER_RUNTIME_TYPE } ->
                        "تم العثور على ${entries.count { it.runtimeType == IREADER_RUNTIME_TYPE }} مصدرًا من IReader JavaScript"
                    entries.any { it.runtimeType == ShosetsuLuaHost.RUNTIME_TYPE } ->
                        "تم العثور على ${entries.count { it.runtimeType == ShosetsuLuaHost.RUNTIME_TYPE }} إضافة Lua من Shosetsu"
                    else -> "تم العثور على ${entries.size} مصدرًا"
                },
            )
        },
    )


}

@Composable
private fun NovelShell(
    state: NovelUiState,
    favoriteKeys: Set<String>,
    onToggleFavorite: (NovelItem) -> Unit,
    onToggleFavoriteFilter: () -> Unit,
    onSearch: (String) -> Unit,
    onSelectSource: (String) -> Unit,
    onSelectCategory: (NovelCategory?) -> Unit,
    onSelectSort: (String) -> Unit,
    onToggleLayout: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onAddRepository: () -> Unit,
    onInputModeChange: (NovelInputMode) -> Unit,
    onRepoUrlChange: (String) -> Unit,
    onInstall: (NovelRepositoryEntry) -> Unit,
    onInstallDirect: () -> Unit,
    onRemoveRepository: (String) -> Unit,
    onOpen: (NovelItem) -> Unit,
    onContinueRead: (NovelItem) -> Unit,
    onCloseRepo: () -> Unit,
    onLoadRepo: () -> Unit,
    onShosetsuRepositoryLoaded: (List<NovelRepositoryEntry>) -> Unit,
) {
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(
        NovelSectionMemory.scrollIndex,
        NovelSectionMemory.scrollOffset,
    )
    androidx.compose.runtime.DisposableEffect(gridState) {
        onDispose {
            NovelSectionMemory.scrollIndex = gridState.firstVisibleItemIndex
            NovelSectionMemory.scrollOffset = gridState.firstVisibleItemScrollOffset
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val visibleNovels = if (state.showFavorites) {
        state.novels.filter { item ->
            val resultSource = item.sourceId ?: state.selectedSource
            resultSource != null && "$resultSource::${item.path}" in favoriteKeys
        }
    } else {
        state.novels
    }
    val feedNovels = visibleNovels
    val displayedNovels = feedNovels

    LaunchedEffect(
        state.layoutMode,
        feedNovels.size,
        state.loading,
        state.loadingMore,
        state.hasMore,
        state.showFavorites,
    ) {
        if (state.showFavorites || state.loading || !state.hasMore) return@LaunchedEffect
        if (state.layoutMode == "grid") {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { lastVisible ->
                if (lastVisible >= feedNovels.lastIndex - 3) onLoadMore()
            }
        } else {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { lastVisible ->
                if (lastVisible >= feedNovels.lastIndex - 3) onLoadMore()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(eu.kanade.tachiyomi.mslime.MslDesignTokens.screenBackground),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NovelSourcePicker(sources = state.sources, selectedId = state.selectedSource, onSelect = onSelectSource)
            MslCatalogSearchBar(
                query = state.query,
                placeholder = state.sources.firstOrNull { it.id == state.selectedSource }?.let { "ابحث في ${it.name}…" }
                    ?: "ابحث عن رواية أو مؤلف…",
                onQueryChange = onSearch,
                modifier = Modifier.weight(1f),
            )
        }

        if (state.categories.isNotEmpty()) {
            androidx.compose.foundation.lazy.LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = state.selectedCategory == null,
                        onClick = { onSelectCategory(null) },
                        label = { Text("الكل") },
                        colors = novelChipColors(),
                    )
                }
                items(state.categories, key = { it.filterKey + "\u0000" + it.value }) { category ->
                    FilterChip(
                        selected = state.selectedCategory == category,
                        onClick = { onSelectCategory(category) },
                        label = { Text(category.label) },
                        colors = novelChipColors(),
                    )
                }
            }
        } else if (state.sources.isNotEmpty() && !state.loading) {
            Text(
                "هذا المصدر لا يوفّر تصنيفات.",
                color = NovelColors.textMuted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.info?.let { Text(it, color = NovelColors.success, style = MaterialTheme.typography.bodySmall) }
            state.error?.let { error ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        error,
                        Modifier.weight(1f),
                        color = NovelColors.danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text("إعادة المحاولة", color = NovelColors.accent)
                    }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading -> MslWorkGridSkeleton(gridState, Modifier.fillMaxSize())
                state.sources.isEmpty() -> EmptyNovelSources(state.error, onAddRepository, onRetry)
                state.showFavorites && visibleNovels.isEmpty() -> EmptyFavorites()
                displayedNovels.isEmpty() -> EmptyNovelResults(state.query, state.error != null, onRetry)
                state.layoutMode == "grid" -> MslWorkGrid(Modifier.fillMaxSize(), gridState) {
                    items(displayedNovels, key = { "${it.sourceId}:${it.path}" }) { item ->
                        val isFav = (item.sourceId ?: state.selectedSource)?.let { sourceId ->
                            "$sourceId::${item.path}" in favoriteKeys
                        } == true
                        MslWorkCard(
                            title = item.name,
                            cover = item.cover,
                            subtitle = item.sourceName,
                            badge = if (isFav) "في مكتبتي" else null,
                            description = "${item.name}. اضغط للفتح واضغط مطولًا ${if (isFav) "لإزالة الرواية من المكتبة" else "لإضافتها إلى المكتبة"}",
                            onLongClick = { onToggleFavorite(item) },
                            onClick = { onOpen(item) },
                        )
                    }
                    if (state.loadingMore) {
                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    Modifier.size(22.dp),
                                    color = NovelColors.accent,
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(displayedNovels, key = { "${it.sourceId}:${it.path}" }) { item ->
                        NovelListRow(
                            item = item,
                            onOpen = onOpen,
                            isFavorite =
                            (item.sourceId ?: state.selectedSource)?.let { sourceId ->
                                "$sourceId::${item.path}" in
                                    favoriteKeys
                            } ==
                                true,
                            onToggleFavorite = onToggleFavorite,
                        )
                    }
                    if (state.loadingMore) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    Modifier.size(22.dp),
                                    color = NovelColors.accent,
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.repoDialog) {
        NovelAddSourceSheet(
            state = state,
            onDismiss = onCloseRepo,
            onModeChange = onInputModeChange,
            onUrlChange = onRepoUrlChange,
            onLoadRepository = onLoadRepo,
            onInstall = onInstall,
            onInstallDirect = onInstallDirect,
            onRemoveRepository = onRemoveRepository,
            installedSources = state.sources,
            onShosetsuRepositoryLoaded = onShosetsuRepositoryLoaded,
        )
    }
}

/** Compact source switcher: shows the current source and expands downward to pick another installed one. */
@Composable
private fun NovelSourcePicker(
    sources: List<NovelSourceRuntime>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = sources.firstOrNull { it.id == selectedId }
    Box {
        Surface(
            modifier = Modifier.clickable(enabled = sources.isNotEmpty()) { open = true },
            shape = RoundedCornerShape(16.dp),
            color = NovelColors.surfaceRaised,
            border = androidx.compose.foundation.BorderStroke(1.dp, NovelColors.border),
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    current?.name ?: "اختر مصدراً",
                    color = NovelColors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 116.dp),
                )
                Text(if (open) "▴" else "▾", color = NovelColors.accentBright, fontSize = 13.sp)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            sources.forEach { source ->
                val selected = source.id == selectedId
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                source.name,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (selected) NovelColors.accentBright else NovelColors.textPrimary,
                            )
                            Text(source.lang, color = NovelColors.textMuted, fontSize = 11.sp)
                        }
                    },
                    trailingIcon = { if (selected) Text("✓", color = NovelColors.accentBright, fontWeight = FontWeight.Bold) },
                    onClick = {
                        open = false
                        if (!selected) onSelect(source.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun novelChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = NovelColors.surfaceRaised,
    labelColor = NovelColors.textSecondary,
    selectedContainerColor = NovelColors.accent.copy(alpha = 0.12f),
    selectedLabelColor = NovelColors.accent,
)

@Composable
private fun NovelHeroBanner(item: NovelItem, onOpen: () -> Unit, onContinue: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        shape = NovelColors.cardShape,
        colors = CardDefaults.cardColors(containerColor = NovelColors.accent),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .combinedClickable(onClick = onOpen, onLongClick = onContinue),
        ) {
            Box(Modifier.fillMaxSize().background(NovelColors.heroGradient))
            item.cover?.takeIf(String::isNotBlank)?.let { cover ->
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.12f)),
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(listOf(Color(0xEE1E3024), Color(0xAA14231F), Color.Transparent)),
                ),
            )
            Column(
                Modifier.align(Alignment.CenterStart).fillMaxWidth(0.74f).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "اختيار اليوم",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    item.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = onContinue,
                    modifier = Modifier.heightIn(min = 42.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NovelColors.accentBright,
                        contentColor = Color(0xFF17200D),
                    ),
                ) { Text("ابدأ القراءة", fontWeight = FontWeight.Bold) }
            }
            item.sourceName?.let { source ->
                Surface(
                    Modifier.align(Alignment.TopEnd).padding(10.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.35f),
                ) {
                    Text(
                        source,
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun NovelAddSourceSheet(
    state: NovelUiState,
    installedSources: List<NovelSourceRuntime>,
    onDismiss: () -> Unit,
    onModeChange: (NovelInputMode) -> Unit,
    onUrlChange: (String) -> Unit,
    onLoadRepository: () -> Unit,
    onInstall: (NovelRepositoryEntry) -> Unit,
    onInstallDirect: () -> Unit,
    onRemoveRepository: (String) -> Unit,
    onShosetsuRepositoryLoaded: (List<NovelRepositoryEntry>) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = NovelColors.surface,
        contentColor = NovelColors.textPrimary,
        shape = MaterialTheme.shapes.extraLarge,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(
                0.92f,
            ).navigationBarsPadding().imePadding().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("مصادر الروايات", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "أضف مستودع LNReader أو ثبّت ملف plugin.js مباشرة.",
                color = NovelColors.textSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.inputMode == NovelInputMode.REPOSITORY,
                    onClick = { onModeChange(NovelInputMode.REPOSITORY) },
                    label = { Text("مستودع") },
                    shape = CircleShape,
                    colors = novelChipColors(),
                )
                FilterChip(
                    selected = state.inputMode == NovelInputMode.DIRECT_URL,
                    onClick = { onModeChange(NovelInputMode.DIRECT_URL) },
                    label = { Text("رابط مباشر") },
                    shape = CircleShape,
                    colors = novelChipColors(),
                )
            }
            OutlinedTextField(
                value = state.repoUrl,
                onValueChange = onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = NovelColors.compactCardShape,
                label = {
                    Text(
                        if (state.inputMode ==
                            NovelInputMode.REPOSITORY
                        ) {
                            "رابط ملف plugins.min.json"
                        } else {
                            "رابط ملف plugin.js"
                        },
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = NovelColors.textPrimary,
                    unfocusedTextColor = NovelColors.textPrimary,
                    focusedBorderColor = NovelColors.accent,
                    unfocusedBorderColor = NovelColors.divider,
                    focusedLabelColor = NovelColors.accent,
                    unfocusedLabelColor = NovelColors.textMuted,
                    cursorColor = NovelColors.accent,
                ),
            )
            if (!state.error.isNullOrBlank()) {
                Text(
                    state.error,
                    color = NovelColors.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            state.info?.let { Text(it, color = NovelColors.success, style = MaterialTheme.typography.bodySmall) }

            if (state.inputMode == NovelInputMode.REPOSITORY) {
                Button(
                    onClick = onLoadRepository,
                    enabled = !state.catalogLoading && isValidNovelHttpUrl(state.repoUrl),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NovelColors.accent,
                        contentColor = Color.White,
                    ),
                ) {
                    if (state.catalogLoading &&
                        state.installingId == null
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text("تحميل المستودع")
                    }
                }
                if (state.savedRepositories.isNotEmpty()) {
                    Text("المستودعات المحفوظة", color = NovelColors.textPrimary, fontWeight = FontWeight.SemiBold)
                    LazyColumn(Modifier.heightIn(max = 120.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.savedRepositories, key = { it }) { repository ->
                            Row(
                                Modifier.fillMaxWidth().background(
                                    NovelColors.surfaceRaised,
                                    NovelColors.compactCardShape,
                                ).padding(start = 12.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    repository,
                                    Modifier.weight(1f).clickable { onUrlChange(repository) }.padding(vertical = 10.dp),
                                    color = NovelColors.textSecondary,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(
                                    onClick = { onRemoveRepository(repository) },
                                    modifier = Modifier.size(48.dp).semantics {
                                        contentDescription =
                                            "إزالة المستودع المحفوظ"
                                    },
                                ) { MslSvgIcon(MslSvgIcons.Close, "إغلاق", tint = NovelColors.danger, modifier = Modifier.size(20.dp)) }
                            }
                        }
                    }
                }
                NovelExternalRepositoriesSection(onShosetsuRepositoryLoaded)
                // Novel repositories are not restricted to the device language or to Arabic/English.
                val supportedEntries = state.repoEntries
                if (state.repoEntries.isNotEmpty()) {
                    Text(
                        "مصادر متاحة في المستودع · ${supportedEntries.size}",
                        color = NovelColors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (supportedEntries.isEmpty()) {
                        Text("لم يعثر المستودع على مصادر.", color = NovelColors.textSecondary)
                    } else {
                        LazyColumn(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 12.dp),
                        ) {
                            items(supportedEntries, key = { "${it.id}:${it.url}" }) { entry ->
                                val installed = installedSources.firstOrNull { it.id == entry.id }
                                val updateAvailable =
                                    installed != null &&
                                        isNovelVersionNewer(entry.version, installed.version)
                                Row(
                                    Modifier.fillMaxWidth().background(
                                        NovelColors.surfaceRaised,
                                        NovelColors.compactCardShape,
                                    ).padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            entry.name,
                                            color = NovelColors.textPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            listOfNotNull(entry.lang?.uppercase(), entry.version).joinToString(" • "),
                                            color = NovelColors.textMuted,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    if (state.installingId == entry.id) {
                                        CircularProgressIndicator(
                                            Modifier.size(20.dp),
                                            color = NovelColors.accent,
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Button(
                                            onClick = { onInstall(entry) },
                                            enabled = installed == null || updateAvailable,
                                            modifier = Modifier.heightIn(min = 44.dp),
                                            shape = CircleShape,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (installed != null &&
                                                    !updateAvailable
                                                ) {
                                                    NovelColors.surfaceHighest
                                                } else {
                                                    NovelColors.accent
                                                },
                                                contentColor = if (installed != null &&
                                                    !updateAvailable
                                                ) {
                                                    NovelColors.textSecondary
                                                } else {
                                                    Color.White
                                                },
                                            ),
                                        ) {
                                            Text(
                                                if (installed ==
                                                    null
                                                ) {
                                                    "تثبيت"
                                                } else if (updateAvailable) {
                                                    "تحديث"
                                                } else {
                                                    "مثبّت"
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Button(
                    onClick = onInstallDirect,
                    enabled = state.installingId != "direct" && isValidNovelHttpUrl(state.repoUrl),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NovelColors.accent,
                        contentColor = Color.White,
                    ),
                ) {
                    if (state.installingId ==
                        "direct"
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text("تنزيل وتثبيت المصدر")
                    }
                }
                Spacer(Modifier.weight(1f))
            }

            Surface(color = NovelColors.surfaceRaised, shape = NovelColors.compactCardShape) {
                Text(
                    "تنبيه: المصدر يشغّل JavaScript تابعًا لجهة خارجية. ثبّت الروابط التي تثق بها فقط.",
                    Modifier.fillMaxWidth().padding(12.dp),
                    color = NovelColors.textSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun EmptyNovelSources(error: String?, onAdd: () -> Unit, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "لا توجد مصادر روايات مثبتة",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = NovelColors.textPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            error ?: "أضف مستودعًا ثم ثبّت المصادر التي تريدها.",
            color = if (error == null) NovelColors.textSecondary else NovelColors.danger,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onAdd,
                colors = ButtonDefaults.buttonColors(containerColor = NovelColors.accent, contentColor = Color.White),
            ) { Text("إضافة مستودع") }
            if (error != null) {
                OutlinedButton(onClick = onRetry) { Text("إعادة المحاولة", color = NovelColors.accent) }
            }
        }
    }
}

@Composable
private fun NovelCover(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = NovelColors.compactCardShape,
) {
    Box(modifier.clip(shape)) {
        Box(Modifier.fillMaxSize().background(NovelColors.coverFallback))
        url?.takeIf(String::isNotBlank)?.let { cover ->
            AsyncImage(
                model = cover,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun NovelFavoriteButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.94f)).semantics {
            contentDescription = if (isFavorite) "إزالة الرواية من المفضلة" else "إضافة الرواية إلى المفضلة"
        },
    ) {
        Icon(
            imageVector = if (isFavorite) MaterialSymbols.RoundedFilled.Favorite else MaterialSymbols.Rounded.Favorite,
            contentDescription = null,
            tint = if (isFavorite) NovelColors.accent else NovelColors.textSecondary,
            modifier = Modifier.size(23.dp),
        )
    }
}

@Composable
private fun NovelCard(
    item: NovelItem,
    onOpen: (NovelItem) -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: (NovelItem) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription =
                "${item.name}. اضغط للفتح واضغط مطولًا ${if (isFavorite) "لإزالة الرواية من المكتبة" else "لإضافتها إلى المكتبة"}"
        },
        shape = NovelColors.cardShape,
        colors = CardDefaults.cardColors(containerColor = NovelColors.surface),
        border = BorderStroke(1.dp, NovelColors.divider),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = { onOpen(item) }, onLongClick = { onToggleFavorite(item) }),
        ) {
            Box(Modifier.fillMaxWidth().height(190.dp)) {
                NovelCover(item.cover, item.name, Modifier.fillMaxSize(), NovelColors.cardShape)
                if (isFavorite) {
                    Surface(
                        Modifier.align(Alignment.TopStart).padding(8.dp),
                        shape = CircleShape,
                        color = NovelColors.accent,
                    ) {
                        Text(
                            "في مكتبتي",
                            Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                NovelFavoriteButton(
                    isFavorite = isFavorite,
                    onClick = { onToggleFavorite(item) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                )
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    item.name,
                    color = NovelColors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp,
                )
                item.ratingValue()?.let { rating ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        MslSvgIcon(MslSvgIcons.Star, null, tint = NovelColors.star, modifier = Modifier.size(13.dp))
                        Text("${"%.1f".format(rating)}", color = NovelColors.textSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun NovelListRow(
    item: NovelItem,
    onOpen: (NovelItem) -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: (NovelItem) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription =
                "${item.name}. اضغط للفتح واضغط مطولًا ${if (isFavorite) "لإزالة الرواية من المكتبة" else "لإضافتها إلى المكتبة"}"
        },
        shape = NovelColors.compactCardShape,
        colors = CardDefaults.cardColors(containerColor = NovelColors.surface),
        border = BorderStroke(1.dp, NovelColors.divider),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().combinedClickable(onClick = {
                onOpen(item)
            }, onLongClick = { onToggleFavorite(item) }).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NovelCover(item.cover, item.name, Modifier.size(width = 58.dp, height = 78.dp), RoundedCornerShape(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.name,
                    color = NovelColors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                item.sourceName?.takeIf(String::isNotBlank)?.let {
                    Text(
                        it,
                        color = NovelColors.textMuted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                item.ratingValue()?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        MslSvgIcon(MslSvgIcons.Star, null, tint = NovelColors.star, modifier = Modifier.size(13.dp))
                        Text("${"%.1f".format(it)}", color = NovelColors.textSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            NovelFavoriteButton(isFavorite = isFavorite, onClick = { onToggleFavorite(item) })
        }
    }
}

@Composable
private fun NovelCoverSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "novelCoverShimmer")
    val shift by transition.animateFloat(
        initialValue = -420f,
        targetValue = 520f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 1250, easing = LinearEasing)),
        label = "novelCoverShimmerShift",
    )
    val brush = Brush.linearGradient(
        colors = listOf(NovelColors.surfaceRaised, NovelColors.border.copy(alpha = 0.75f), NovelColors.surfaceRaised),
        start = Offset(shift, 0f),
        end = Offset(shift + 360f, 360f),
    )
    Box(modifier.background(brush))
}

@Composable
private fun NovelSkeletonResults(layoutMode: String) {
    if (layoutMode == "grid") {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(6) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NovelCoverSkeleton(Modifier.fillMaxWidth().height(214.dp).clip(NovelColors.cardShape))
                    NovelCoverSkeleton(Modifier.fillMaxWidth(0.78f).height(14.dp).clip(NovelColors.pillShape))
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(6) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NovelCoverSkeleton(Modifier.size(width = 56.dp, height = 76.dp).clip(RoundedCornerShape(10.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NovelCoverSkeleton(Modifier.fillMaxWidth(0.78f).height(14.dp).clip(NovelColors.pillShape))
                        NovelCoverSkeleton(Modifier.fillMaxWidth(0.48f).height(12.dp).clip(NovelColors.pillShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyFavorites() {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "لا توجد روايات مفضلة",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = NovelColors.textPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "أضف الروايات التي تريد الرجوع إليها لاحقًا.",
            color = NovelColors.textSecondary,
        )
    }
}

@Composable
private fun EmptyNovelResults(query: String, hasError: Boolean, onRetry: () -> Unit) {
    val message = when {
        hasError -> "تعذر تحميل الروايات من هذا المصدر."
        query.isNotBlank() -> "لم يتم العثور على نتائج لـ «${query.trim()}»."
        else -> "لا توجد روايات متاحة لهذا المصدر حاليًا."
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            message,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = NovelColors.textPrimary,
        )
        if (hasError) {
            Spacer(Modifier.height(10.dp))
            Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = NovelColors.accent)) {
                Text("إعادة المحاولة")
            }
        } else if (query.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("جرّب عنوانًا آخر أو تحقق من المصدر المحدد.", color = NovelColors.textSecondary)
        }
    }
}

private fun novelDiscussionKey(sourceId: String, path: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest("$sourceId\u0000$path".toByteArray(Charsets.UTF_8))
    val hex = buildString(digest.size * 2) {
        val digits = "0123456789abcdef"
        digest.forEach { byte ->
            val value = byte.toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }
    return "novel $hex"
}

class NovelDetailsScreen(
    private val sourceId: String,
    private val path: String,
    private val fallbackName: String,
) : Screen() {
    @Composable
    override fun Content() {
        NovelTheme { DetailsContent() }
    }

    @Composable
    private fun DetailsContent() {
        val context = LocalContext.current
        var showNovelComments by remember { mutableStateOf(false) }
        var showDownloadAllConfirm by remember { mutableStateOf(false) }
        var detailsTab by remember(sourceId, path) { mutableStateOf("chapters") }
        var detailsRevision by remember(sourceId, path) { mutableIntStateOf(0) }
        var bulkProgress by remember { mutableIntStateOf(0) }
        var bulkTotal by remember { mutableIntStateOf(0) }
        var lastRead by remember { mutableStateOf<NovelHistoryEntry?>(null) }
        val historyStore = remember { NovelHistoryStore(context) }
        val navigator = LocalNavigator.currentOrThrow
        val manager = remember { NovelManagerHolder.get(context) }
        val readStore = remember { NovelReadStore(context) }
        val lifecycleOwner = LocalLifecycleOwner.current
        val detailsScope = rememberCoroutineScope()
        var readKeys by remember { mutableStateOf(emptySet<String>()) }
        var downloadedPaths by remember { mutableStateOf(emptySet<String>()) }
        var selectedPaths by remember { mutableStateOf(emptySet<String>()) }
        var chapterAccessRevision by remember(sourceId, path) { mutableIntStateOf(0) }
        var downloadingPaths by remember { mutableStateOf(emptySet<String>()) }
        var bulkDownloading by remember { mutableStateOf(false) }
        var chapterOrder by remember(sourceId, path) { mutableStateOf("source") }
        var chapterReadFilter by remember(sourceId, path) { mutableStateOf("all") }
        var details by remember { mutableStateOf<NovelDetails?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        val favoriteSnapshot by MslFavorites.snapshot.collectAsState()
        val offlineStore = remember { NovelOfflineStore(context) }
        LaunchedEffect(sourceId, path, detailsRevision) {
            error = null
            lastRead = withContext(Dispatchers.IO) {
                historyStore.all().firstOrNull { it.sourceId == sourceId && it.novelPath == path }
            }
            if (!favoriteSnapshot.loaded && !favoriteSnapshot.loading) MslFavorites.load(context)
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    manager.ensureLoaded()
                    manager.details(sourceId, path)
                }
            }
            val live = r.getOrNull()
            // دون اتصال: تفاصيل الرواية المحفوظة وقت التنزيل كما كانت، بلا أي تبديل.
            val fetched = live ?: withContext(Dispatchers.IO) { offlineStore.loadDetails(sourceId, path) }
            if (live != null) {
                withContext(Dispatchers.IO) { if (offlineStore.hasNovel(sourceId, path)) offlineStore.saveDetails(sourceId, live) }
            }
            if (MslAdultContentFilter.isEnabled(context) && fetched?.isAdultContent() == true) {
                details = null
                error = "تم حجب هذا العمل لأنه مصنّف أو موسوم بمحتوى +18."
            } else {
                details = fetched
                error = if (fetched != null) null else r.exceptionOrNull()?.message
            }
        }
        LaunchedEffect(readStore) { readKeys = withContext(Dispatchers.IO) { readStore.all() } }
        LaunchedEffect(details) {
            val current = details ?: return@LaunchedEffect
            withContext(Dispatchers.IO) { MslChapterAccess.refresh(context) }
            chapterAccessRevision++
            downloadedPaths = withContext(Dispatchers.IO) {
                current.chapters.orEmpty().filter {
                    offlineStore.contains(sourceId, current.path, it.path)
                }.map { it.path }.toSet()
            }
        }
        DisposableEffect(lifecycleOwner, readStore) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    detailsScope.launch {
                        readKeys = withContext(Dispatchers.IO) { readStore.all() }
                        lastRead = withContext(Dispatchers.IO) {
                            historyStore.all().firstOrNull { it.sourceId == sourceId && it.novelPath == path }
                        }
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        val isFavorite = favoriteSnapshot.items.any {
            it.kind == MslFavoriteKind.NOVEL && it.itemKey == "$sourceId::$path"
        }
        fun requestDownload(index: Int, chapter: NovelChapter) {
            val current = details ?: return
            if (chapter.path in downloadingPaths || chapter.path in downloadedPaths) return
            downloadingPaths = downloadingPaths + chapter.path
            detailsScope.launch {
                try {
                    val failure = try {
                        saveNovelOfflineChapter(
                            context,
                            manager,
                            offlineStore,
                            sourceId,
                            current,
                            fallbackName,
                            index,
                            chapter,
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        error.message ?: "تعذّر تحميل ${chapter.name}."
                    }
                    if (failure == null) {
                        downloadedPaths = downloadedPaths + chapter.path
                        chapterAccessRevision++
                        Toast.makeText(context, "تم تحميل ${chapter.name}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
                    }
                } finally {
                    downloadingPaths = downloadingPaths - chapter.path
                }
            }
        }
        fun toggleNovelFavorite() {
            detailsScope.launch {
                val current = details
                val failure = MslFavorites.toggle(
                    context,
                    MslFavoriteItem(
                        kind = MslFavoriteKind.NOVEL,
                        itemKey = "$sourceId::$path",
                        title = current?.name ?: fallbackName,
                        cover = current?.cover,
                        sourceId = sourceId,
                    ),
                )
                if (failure != null) Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
            }
        }

        fun openChapter(chapters: List<NovelChapter>, index: Int, sourceIndices: List<Int> = chapters.indices.toList()) {
            val current = details ?: return
            if (chapters.isEmpty()) return
            navigator.push(
                NovelReaderScreen(
                    sourceId = sourceId,
                    novelPath = current.path,
                    novelName = current.name ?: fallbackName,
                    novelCover = current.cover,
                    chapters = chapters,
                    chapterIndex = index.coerceIn(0, chapters.lastIndex),
                    novelDescription = current.summary,
                    sourceChapterIndices = sourceIndices,
                ),
            )
        }

        fun startBulkDownload(selection: List<Pair<Int, NovelChapter>>) {
            val current = details ?: return
            val pending = selection.filterNot { it.second.path in downloadedPaths }
            if (pending.isEmpty() || bulkDownloading) return
            bulkDownloading = true
            bulkProgress = 0
            bulkTotal = pending.size
            detailsScope.launch {
                var succeeded = 0
                var failed = 0
                try {
                    val keys = pending.mapNotNull { (_, chapter) ->
                        MslChapterAccess.novelKey(sourceId, current.path, chapter.path)
                    }.distinct()
                    if (keys.isEmpty() || keys.size > 100) {
                        Toast.makeText(
                            context,
                            "يمكن فتح 100 فصل كحد أقصى في العملية الواحدة.",
                            Toast.LENGTH_LONG,
                        ).show()
                        return@launch
                    }
                    val unlock = withContext(Dispatchers.IO) { MslChapterAccess.unlock(context, keys) }
                    if (unlock == null || !unlock.allowed) {
                        val message = if (unlock?.status == "insufficient") {
                            "الرصيد غير كافٍ. الرصيد: ${unlock.balance ?: 0}، المطلوب: ${unlock.required} عملة."
                        } else {
                            "تعذّر فتح الفصول. تحقق من اتصال الإنترنت ثم أعد المحاولة."
                        }
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    chapterAccessRevision++
                    pending.forEach { (chapterIndex, chapter) ->
                        downloadingPaths = downloadingPaths + chapter.path
                        val failure = try {
                            saveNovelOfflineChapter(
                                context,
                                manager,
                                offlineStore,
                                sourceId,
                                current,
                                fallbackName,
                                chapterIndex,
                                chapter,
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            error.message ?: "تعذّر تحميل ${chapter.name}."
                        } finally {
                            downloadingPaths = downloadingPaths - chapter.path
                        }
                        if (failure == null) {
                            downloadedPaths = downloadedPaths + chapter.path
                            succeeded++
                        } else {
                            failed++
                            Toast.makeText(context, "${chapter.name}: $failure", Toast.LENGTH_LONG).show()
                        }
                        bulkProgress = succeeded + failed
                    }
                } finally {
                    bulkDownloading = false
                    selectedPaths = emptySet()
                }
                Toast.makeText(context, "اكتمل التحميل: $succeeded ناجح، $failed تعذّر", Toast.LENGTH_LONG).show()
            }
        }

        Scaffold(
            topBar = {
                NovelToolbar(
                    title = {
                        Text(details?.name ?: fallbackName)
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { navigator.pop() },
                            modifier = Modifier.size(48.dp).semantics { contentDescription = "العودة إلى الروايات" },
                        ) { MslSvgIcon(MslSvgIcons.Back, "العودة إلى الروايات") }
                    },
                    actions = {
                        IconButton(
                            onClick = { showNovelComments = true },
                            modifier = Modifier.size(48.dp).semantics { contentDescription = "تعليقات الرواية" },
                        ) {
                            Icon(MslChatIcon, contentDescription = null, tint = NovelColors.textSecondary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(
                            onClick = {
                                val current = details
                                val text = listOfNotNull(
                                    current?.name ?: fallbackName,
                                    manager.installed().firstOrNull {
                                        it.id ==
                                            sourceId
                                    }?.name,
                                    current?.path,
                                ).joinToString("\n")
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                                }
                                context.startActivity(android.content.Intent.createChooser(send, "مشاركة الرواية"))
                            },
                            modifier = Modifier.size(48.dp).semantics { contentDescription = "مشاركة الرواية" },
                        ) { MslSvgIcon(MslSvgIcons.ExternalLink, null, tint = NovelColors.textSecondary) }
                        IconButton(
                            modifier = Modifier.size(48.dp).semantics {
                                contentDescription =
                                    if (isFavorite) "إزالة $fallbackName من مكتبتي" else "حفظ $fallbackName في مكتبتي"
                            },
                            onClick = { toggleNovelFavorite() },
                        ) {
                            Icon(
                                imageVector = if (isFavorite) MaterialSymbols.RoundedFilled.Favorite else MaterialSymbols.Rounded.Favorite,
                                contentDescription = null,
                                tint = if (isFavorite) NovelColors.accent else NovelColors.textSecondary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    },
                )
            },
        ) { padding ->
            val d = details
            if (d == null) {
                Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                    if (error == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = NovelColors.accent)
                            Text("جارٍ تحميل تفاصيل الرواية…", color = NovelColors.textSecondary)
                        }
                    } else {
                        Column(
                            Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(error.orEmpty(), color = NovelColors.danger)
                            Button(onClick = { detailsRevision++ }, shape = CircleShape) { Text("إعادة المحاولة") }
                        }
                    }
                }
            } else {
                val chapters = d.chapters.orEmpty()
                val resumeIndex = lastRead?.let { history ->
                    chapters.indexOfFirst { it.path == history.chapterPath }.takeIf { it >= 0 }
                        ?: history.chapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
                } ?: 0
                val sourceName = manager.installed().firstOrNull { it.id == sourceId }?.name
                LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 30.dp)) {
                    item {
                        Box(Modifier.fillMaxWidth().height(270.dp)) {
                            NovelCover(
                                d.cover,
                                d.name ?: fallbackName,
                                Modifier.fillMaxSize(),
                                RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                            )
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))),
                                ),
                            )
                            Column(
                                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                sourceName?.let {
                                    Text(
                                        it,
                                        color = Color.White.copy(alpha = 0.82f),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                Text(
                                    d.name ?: fallbackName,
                                    color = Color.White,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${chapters.size} فصل${d.status?.takeIf(String::isNotBlank)?.let {
                                        " · $it"
                                    }.orEmpty()}",
                                    color = Color.White.copy(alpha = 0.86f),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val meta = listOfNotNull(
                                d.author?.takeIf(String::isNotBlank),
                                d.artist?.takeIf(String::isNotBlank),
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    meta,
                                    color = NovelColors.textSecondary,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            eu.kanade.tachiyomi.mslime.MslSocialStats(
                                eu.kanade.tachiyomi.mslime.MslSocial.titleKey("novel", sourceId, path),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { openChapter(chapters, resumeIndex) },
                                    enabled = chapters.isNotEmpty() && !bulkDownloading,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NovelColors.accent,
                                        contentColor = Color.White,
                                    ),
                                ) {
                                    Text(
                                        if (lastRead != null &&
                                            chapters.isNotEmpty()
                                        ) {
                                            "أكمل من ${chapters.getOrNull(
                                                resumeIndex,
                                            )?.name ?: "الفصل ${resumeIndex + 1}"}"
                                        } else {
                                            "ابدأ القراءة"
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OutlinedButton(
                                    onClick = { showDownloadAllConfirm = true },
                                    enabled = chapters.isNotEmpty() && !bulkDownloading && MslWallet.enabled,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = CircleShape,
                                ) {
                                    Text(if (bulkDownloading) "جارٍ التحميل $bulkProgress/$bulkTotal" else "تحميل الكل")
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("chapters" to "الفصول", "about" to "نبذة").forEach { (tab, label) ->
                                    FilterChip(
                                        selected = detailsTab == tab,
                                        onClick = { detailsTab = tab },
                                        label = { Text(label) },
                                        shape = CircleShape,
                                        colors = novelChipColors(),
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                if (selectedPaths.isNotEmpty()) {
                                    TextButton(
                                        onClick = {
                                            val selected = chapters.mapIndexedNotNull { index, chapter ->
                                                if (chapter.path in selectedPaths) index to chapter else null
                                            }
                                            startBulkDownload(selected)
                                        },
                                        enabled = !bulkDownloading,
                                        modifier = Modifier.heightIn(min = 44.dp),
                                    ) { Text("تحميل المحدد (${selectedPaths.size})", color = NovelColors.accent) }
                                }
                            }
                            if (detailsTab == "about") {
                                if (!d.summary.isNullOrBlank()) {
                                    Text(
                                        d.summary.orEmpty(),
                                        color = NovelColors.textSecondary,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                d.genres?.takeIf(String::isNotBlank)?.let {
                                    Text(
                                        "التصنيفات: $it",
                                        color = NovelColors.textSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                OutlinedButton(onClick = {
                                    showNovelComments = true
                                }, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), shape = CircleShape) {
                                    Text("التعليقات")
                                }
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "الفصول · ${chapters.size}",
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = NovelColors.textPrimary,
                                    )
                                    if (bulkDownloading) {
                                        Text(
                                            "$bulkProgress / $bulkTotal",
                                            color = NovelColors.accent,
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                                Text(
                                    "ترتيب الفصول",
                                    color = NovelColors.textSecondary,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(
                                        "source" to "المصدر",
                                        "asc" to "تصاعدي",
                                        "desc" to "تنازلي",
                                    ).forEach { (value, label) ->
                                        FilterChip(
                                            selected = chapterOrder == value,
                                            onClick = { chapterOrder = value },
                                            label = { Text(label) },
                                            shape = CircleShape,
                                            colors = novelChipColors(),
                                        )
                                    }
                                }
                                Text(
                                    "حالة القراءة",
                                    color = NovelColors.textSecondary,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    listOf(
                                        "all" to "الكل",
                                        "unread" to "غير المقروء",
                                        "read" to "المقروء",
                                    ).forEach { (value, label) ->
                                        FilterChip(
                                            selected = chapterReadFilter == value,
                                            onClick = { chapterReadFilter = value },
                                            label = { Text(label) },
                                            shape = CircleShape,
                                            colors = novelChipColors(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (detailsTab == "chapters") {
                        val orderedChapters = orderNovelChapters(
                            chapters,
                            when (chapterOrder) {
                                "asc" -> false
                                "desc" -> true
                                else -> null
                            },
                        )
                        val visibleChapters = orderedChapters.filter { (_, chapter) ->
                            val isRead = novelReadMarkerKey(sourceId, d.path, chapter.path) in readKeys
                            when (chapterReadFilter) {
                                "read" -> isRead
                                "unread" -> !isRead
                                else -> true
                            }
                        }
                        itemsIndexed(visibleChapters, key = { _, entry -> entry.second.path }) { visibleIndex, entry ->
                            val (index, chapter) = entry
                            val isRead = novelReadMarkerKey(sourceId, d.path, chapter.path) in readKeys
                            val accessKey = MslChapterAccess.novelKey(sourceId, d.path, chapter.path)
                            val chapterUnlocked = remember(chapterAccessRevision, chapter.path) {
                                !MslWallet.enabled ||
                                    accessKey?.let { MslChapterAccess.isUnlocked(context, it) } == true
                            }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .combinedClickable(
                                        onClick = {
                                            if (selectedPaths.isNotEmpty()) {
                                                selectedPaths =
                                                    if (chapter.path in
                                                        selectedPaths
                                                    ) {
                                                        selectedPaths - chapter.path
                                                    } else {
                                                        selectedPaths +
                                                            chapter.path
                                                    }
                                            } else {
                                                openChapter(
                                                    visibleChapters.map {
                                                        it.second
                                                    },
                                                    visibleIndex,
                                                    visibleChapters.map { it.first },
                                                )
                                            }
                                        },
                                        onLongClick = {
                                            selectedPaths =
                                                if (chapter.path in
                                                    selectedPaths
                                                ) {
                                                    selectedPaths - chapter.path
                                                } else {
                                                    selectedPaths +
                                                        chapter.path
                                                }
                                        },
                                    ),
                                shape = NovelColors.compactCardShape,
                                colors = CardDefaults.cardColors(
                                    containerColor = if (chapter.path in
                                        selectedPaths
                                    ) {
                                        NovelColors.accent.copy(alpha = 0.10f)
                                    } else {
                                        NovelColors.surface
                                    },
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (isRead) NovelColors.accent.copy(alpha = 0.24f) else NovelColors.border,
                                ),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            chapter.name,
                                            color = if (isRead) NovelColors.textMuted else NovelColors.textPrimary,
                                            fontWeight = if (isRead) FontWeight.Normal else FontWeight.SemiBold,
                                        )
                                        chapter.releaseTime?.takeIf(String::isNotBlank)?.let {
                                            Text(
                                                it,
                                                color = NovelColors.textMuted,
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                    if (isRead) {
                                        Text(
                                            "مقروء",
                                            color = NovelColors.accent,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    if (!chapterUnlocked) {
                                        IconButton(
                                            onClick = {
                                                val key = accessKey ?: return@IconButton
                                                detailsScope.launch {
                                                    val result =
                                                        withContext(Dispatchers.IO) {
                                                            MslChapterAccess.unlock(context, listOf(key))
                                                        }
                                                    if (result?.allowed == true) {
                                                        chapterAccessRevision++
                                                        Toast.makeText(
                                                            context,
                                                            "تم فتح الفصل مقابل ${result.charged} عملة",
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                    } else if (result?.status == "insufficient") {
                                                        Toast.makeText(
                                                            context,
                                                            "الرصيد غير كافٍ. المطلوب ${result.required} عملة.",
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                    } else {
                                                        Toast.makeText(
                                                            context,
                                                            "تعذّر التحقق من المحفظة. تحقق من الاتصال.",
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                    }
                                                }
                                            },
                                            modifier = Modifier.size(48.dp).semantics {
                                                contentDescription =
                                                    "فتح ${chapter.name}"
                                            },
                                        ) {
                                            Icon(
                                                painterResource(R.drawable.ic_chapter_lock_24dp),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                    Box(
                                        Modifier
                                            .size(48.dp)
                                            .semantics {
                                                contentDescription =
                                                    if (chapter.path in
                                                        downloadedPaths
                                                    ) {
                                                        "${chapter.name} محمّل"
                                                    } else {
                                                        "تحميل ${chapter.name}"
                                                    }
                                            }
                                            .clickable(
                                                enabled =
                                                chapter.path in downloadedPaths || chapter.path in downloadingPaths ||
                                                    MslWallet.enabled,
                                                onClick = { requestDownload(index, chapter) },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        when {
                                            chapter.path in downloadedPaths -> MslSvgIcon(
                                                MslSvgIcons.Downloaded,
                                                "تم التنزيل",
                                                tint = NovelColors.accent,
                                            )
                                            chapter.path in downloadingPaths -> CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                color = NovelColors.accent,
                                                strokeWidth = 2.dp,
                                            )
                                            else -> MslSvgIcon(
                                                MslSvgIcons.Download,
                                                "تنزيل الفصل",
                                                tint = NovelColors.accent,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showNovelComments) {
            MslCommentsDialog(
                title = details?.name ?: fallbackName,
                onDismiss = { showNovelComments = false },
                discussionKey = novelDiscussionKey(sourceId, path),
            )
        }
        if (showDownloadAllConfirm) {
            val chapterCount = details?.chapters.orEmpty().size
            AlertDialog(
                onDismissRequest = { showDownloadAllConfirm = false },
                containerColor = NovelColors.surface,
                title = { Text("تحميل جميع الفصول؟", color = NovelColors.textPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "سيتم التحقق من إمكانية فتح $chapterCount فصلًا وتحميلها للقراءة بلا إنترنت. قد تُستهلك عملات للفصول المقفلة، وبحد أقصى 100 فصل في العملية الواحدة.",
                        color = NovelColors.textSecondary,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDownloadAllConfirm = false
                            startBulkDownload(
                                details?.chapters.orEmpty().mapIndexed { index, chapter ->
                                    index to
                                        chapter
                                },
                            )
                        },
                    ) { Text("متابعة", color = NovelColors.accent) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showDownloadAllConfirm = false
                    }) { Text("إلغاء", color = NovelColors.textSecondary) }
                },
            )
        }
    }
}

private suspend fun saveNovelOfflineChapter(
    context: android.content.Context,
    manager: NovelSourceManager,
    store: NovelOfflineStore,
    sourceId: String,
    details: NovelDetails,
    fallbackName: String,
    index: Int,
    chapter: NovelChapter,
): String? {
    if (!MslWallet.enabled) return "تنزيل الفصول غير متاح حاليًا."
    if (store.contains(sourceId, details.path, chapter.path)) return null
    val key = MslChapterAccess.novelKey(sourceId, details.path, chapter.path)
        ?: return "تعذّر إنشاء هوية ثابتة للفصل."
    val unlock = try {
        withContext(Dispatchers.IO) {
            MslChapterAccess.unlock(context, listOf(key))
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        return failure.message ?: "تعذّر التحقق من صلاحية الفصل."
    }
    if (unlock == null) {
        return "تعذّر التحقق من صلاحية الفصل. تحقق من الاتصال ثم أعد المحاولة."
    }
    if (!unlock.allowed) return "الرصيد غير كافٍ. المطلوب ${unlock.required} عملة."
    val saved = try {
        val content = withContext(Dispatchers.IO) {
            manager.ensureLoaded()
            manager.chapter(sourceId, chapter.path)
        }
        withContext(Dispatchers.IO) {
            store.save(
                sourceId = sourceId,
                novelPath = details.path,
                chapterPath = chapter.path,
                html = content,
                title = details.name ?: fallbackName,
                cover = details.cover,
                description = details.summary,
                chapterTitle = chapter.name,
                chapterNumber = chapter.chapterNumber,
                order = index,
            )
            store.saveDetails(sourceId, details)
        }
        Result.success(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }
    if (saved.isFailure) {
        return saved.exceptionOrNull()?.message ?: "تعذّر تحميل الفصل."
    }
    return null
}

class NovelReaderScreen(
    private val sourceId: String,
    private val novelPath: String,
    private val novelName: String,
    private val novelCover: String?,
    private val chapters: List<NovelChapter>,
    private val chapterIndex: Int,
    private val offlineOnly: Boolean = false,
    private val novelDescription: String? = null,
    private val sourceChapterIndices: List<Int> = chapters.indices.toList(),
) : Screen() {

    @Composable
    override fun Content() {
        NovelTheme { ReaderContent() }
    }

    @Composable
    private fun ReaderContent() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val manager = remember { NovelManagerHolder.get(context) }
        val historyStore = remember { NovelHistoryStore(context) }
        val readStore = remember { NovelReadStore(context) }
        val offlineStore = remember { NovelOfflineStore(context) }
        val scope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }
        val readerPrefs = remember {
            context.getSharedPreferences("manhwa_slime_reader_prefs", android.content.Context.MODE_PRIVATE)
        }
        var fontSize by remember {
            mutableFloatStateOf(readerPrefs.getFloat("font_size", 20f).coerceIn(14f, 32f))
        }
        var lineSpacing by remember {
            mutableFloatStateOf(readerPrefs.getFloat("line_spacing", 2.05f).coerceIn(1.2f, 3f))
        }
        var fontFamily by remember {
            mutableStateOf(readerPrefs.getString("font_family", "default") ?: "default")
        }
        val defaultPageTheme = if (isSystemInDarkTheme()) "night" else "paper"
        var pageTheme by remember {
            mutableStateOf(
                readerPrefs.getString("page_theme", defaultPageTheme) ?: defaultPageTheme,
            )
        }
        var textAlignment by remember {
            mutableStateOf(readerPrefs.getString("text_alignment", "right") ?: "right")
        }
        var readingMargin by remember {
            mutableFloatStateOf(readerPrefs.getFloat("reading_margin", 20f).coerceIn(8f, 40f))
        }
        var showReaderSettings by remember { mutableStateOf(false) }
        var fullscreen by remember { mutableStateOf(false) }
        var chromeVisible by remember { mutableStateOf(true) }
        var retryRevision by remember { mutableIntStateOf(0) }
        var scrollProgress by remember { mutableFloatStateOf(0f) }
        val prefetchedContent = remember { mutableStateMapOf<String, String>() }

        DisposableEffect(Unit) {
            val window = context.findActivity()?.window
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }

        DisposableEffect(fullscreen) {
            val decor = context.findActivity()?.window?.decorView
            decor?.systemUiVisibility = if (fullscreen) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            } else {
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            }
            onDispose {
                decor?.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            }
        }

        var currentIndex by remember {
            mutableIntStateOf(
                chapterIndex.coerceIn(
                    0,
                    (chapters.size - 1).coerceAtLeast(0),
                ),
            )
        }

        val currentScrollKey = remember(sourceId, novelPath, currentIndex) {
            "reader_scroll:$sourceId:$novelPath:${chapters.getOrNull(currentIndex)?.path.orEmpty()}"
        }
        var readingTaskSessionId by remember(currentScrollKey) { mutableStateOf<String?>(null) }

        var html by remember { mutableStateOf<String?>(null) }
        var translatedHtml by remember { mutableStateOf<String?>(null) }
        var translatedChapterPath by remember { mutableStateOf<String?>(null) }
        var showAiTranslation by remember { mutableStateOf(false) }
        var aiTranslationInProgress by remember { mutableStateOf(false) }
        var readerWebView by remember { mutableStateOf<WebView?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var loading by remember { mutableStateOf(true) }
        var locked by remember { mutableStateOf(false) }
        var accessVersion by remember { mutableIntStateOf(0) }
        var offlineSaved by remember { mutableStateOf(false) }
        var offlineSaving by remember { mutableStateOf(false) }

        DisposableEffect(currentScrollKey) {
            val key = currentScrollKey
            onDispose {
                readerWebView?.let { readerPrefs.edit().putInt(key, it.scrollY).apply() }
            }
        }

        LaunchedEffect(currentScrollKey, loading) {
            if (loading) return@LaunchedEffect
            while (true) {
                delay(2_000)
                readerWebView?.let { webView ->
                    readerPrefs.edit().putInt(currentScrollKey, webView.scrollY).apply()
                    val range = webView.scrollableRange()
                    scrollProgress = (webView.scrollY.toFloat() / range).coerceIn(0f, 1f)
                }
            }
        }

        LaunchedEffect(currentIndex, sourceId, novelPath) {
            val nextChapter = chapters.getOrNull(currentIndex + 1) ?: return@LaunchedEffect
            if (offlineOnly || nextChapter.path in prefetchedContent) return@LaunchedEffect
            val cached = withContext(Dispatchers.IO) { offlineStore.read(sourceId, novelPath, nextChapter.path) }
            if (!cached.isNullOrBlank()) {
                prefetchedContent[nextChapter.path] = cached
                return@LaunchedEffect
            }
            val accessKey = MslChapterAccess.novelKey(sourceId, novelPath, nextChapter.path)
            val hasAccess = withContext(Dispatchers.IO) { MslChapterAccess.hasAccess(context, accessKey) }
            if (!hasAccess) return@LaunchedEffect
            val result = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    manager.ensureLoaded()
                    manager.chapter(sourceId, nextChapter.path)
                }
            }
            result.getOrNull()?.let { prefetchedContent[nextChapter.path] = it }
        }

        LaunchedEffect(
            currentIndex,
            sourceId,
            novelPath,
            offlineOnly,
            accessVersion,
            retryRevision,
            chapters.getOrNull(currentIndex)?.path,
        ) {
            val chapter = chapters.getOrNull(currentIndex)

            if (chapter == null) {
                error = context.stringResource(MR.strings.coin_chapter_missing)
                loading = false
                return@LaunchedEffect
            }

            loading = true
            html = null
            translatedHtml = null
            translatedChapterPath = null
            showAiTranslation = false
            error = null
            locked = false
            val cachedContent = runCatchingCancellable {
                withContext(Dispatchers.IO) { offlineStore.read(sourceId, novelPath, chapter.path) }
            }.getOrNull()
            offlineSaved = !cachedContent.isNullOrBlank()

            if (offlineOnly && !offlineSaved) {
                error = "هذا الفصل غير محفوظ على الجهاز أو تعذّرت قراءة ملفه."
                loading = false
                return@LaunchedEffect
            }
            if (!offlineSaved) {
                val accessKey = MslChapterAccess.novelKey(sourceId, novelPath, chapter.path)
                if (!withContext(Dispatchers.IO) { MslChapterAccess.hasAccess(context, accessKey) }) {
                    locked = true
                    loading = false
                    return@LaunchedEffect
                }
            }

            val result = runCatchingCancellable {
                if (offlineSaved) {
                    cachedContent.orEmpty()
                } else {
                    prefetchedContent.remove(chapter.path) ?: withContext(Dispatchers.IO) {
                        manager.ensureLoaded()
                        manager.chapter(sourceId, chapter.path)
                    }
                }
            }

            result.onSuccess { content ->
                html = content

                withContext(Dispatchers.IO) {
                    historyStore.upsert(
                        NovelHistoryEntry(
                            sourceId = sourceId,
                            novelPath = novelPath,
                            novelTitle = novelName,
                            cover = novelCover,
                            chapterPath = chapter.path,
                            chapterName = chapter.name,
                            chapterNumber = chapter.chapterNumber,
                            chapterIndex = sourceChapterIndices.getOrElse(currentIndex) { currentIndex },
                            totalChapters = chapters.size,
                        ),
                    )
                }

                val chapterKey = MslReadingTasks.canonicalNovelChapterKey(sourceId, novelPath, chapter.path)
                readingTaskSessionId = chapterKey?.let { key ->
                    withContext(Dispatchers.IO) { MslReadingTasks.start(context, key) }
                }
            }

            result.onFailure {
                error = it.message ?: context.stringResource(MR.strings.coin_chapter_load_failed)
            }

            loading = false
        }

        val hasPrevious = currentIndex > 0
        val hasNext = currentIndex < chapters.lastIndex
        val currentChapter = chapters.getOrNull(currentIndex)
        val displayedHtml = if (showAiTranslation && translatedChapterPath == currentChapter?.path) {
            translatedHtml ?: html
        } else {
            html
        }
        var currentChapterMarkedRead by remember(currentIndex) { mutableStateOf(false) }
        fun markCurrentChapterRead() {
            if (locked || html == null) return
            if (currentChapterMarkedRead) return
            val chapter = chapters.getOrNull(currentIndex) ?: return
            currentChapterMarkedRead = true
            scope.launch(Dispatchers.IO) {
                val chapterKey = MslReadingTasks.canonicalNovelChapterKey(sourceId, novelPath, chapter.path)
                val sessionId = readingTaskSessionId ?: chapterKey?.let { key ->
                    MslReadingTasks.start(context, key)
                }
                val accepted = sessionId?.let { MslReadingTasks.complete(context, it) } == true
                if (accepted && chapterKey != null) {
                    MslRank.awardCompletedChapter(context, chapterKey)
                }
                readStore.markRead(sourceId, novelPath, chapter.path)
            }
        }

        Scaffold(
            topBar = {
                if (!fullscreen && chromeVisible) {
                    NovelToolbar(
                        title = {
                            Column {
                                Text(
                                    text = novelName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                Text(
                                    text = chapters
                                        .getOrNull(currentIndex)
                                        ?.name
                                        ?: "الفصل ${currentIndex + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { navigator.pop() },
                            ) {
                                MslSvgIcon(MslSvgIcons.Back, "رجوع")
                            }
                        },
                        actions = {
                            TextButton(
                                enabled =
                                MslWallet.enabled && html != null && !loading && !offlineSaving && !offlineSaved,
                                onClick = {
                                    val chapter = chapters.getOrNull(currentIndex) ?: return@TextButton
                                    val content = html ?: return@TextButton
                                    scope.launch {
                                        offlineSaving = true
                                        try {
                                            val key = MslChapterAccess.novelKey(sourceId, novelPath, chapter.path)
                                            val hasAccess = withContext(Dispatchers.IO) {
                                                MslChapterAccess.hasAccess(context, key)
                                            }
                                            if (!hasAccess) {
                                                snackbarHostState.showSnackbar(
                                                    "الفصل مقفل أو تعذّر التحقق من صلاحية القراءة.",
                                                )
                                                return@launch
                                            }
                                            val saved = runCatching {
                                                withContext(Dispatchers.IO) {
                                                    offlineStore.save(
                                                        sourceId = sourceId,
                                                        novelPath = novelPath,
                                                        chapterPath = chapter.path,
                                                        html = content,
                                                        title = novelName,
                                                        cover = novelCover,
                                                        description = novelDescription,
                                                        chapterTitle = chapter.name,
                                                        chapterNumber = chapter.chapterNumber,
                                                        order = currentIndex,
                                                    )
                                                }
                                            }
                                            if (saved.isFailure) {
                                                snackbarHostState.showSnackbar(
                                                    context.stringResource(MR.strings.coin_download_save_failed),
                                                )
                                                return@launch
                                            }
                                            offlineSaved = true
                                            snackbarHostState.showSnackbar(
                                                context.stringResource(MR.strings.coin_download_saved_message),
                                            )
                                        } finally {
                                            offlineSaving = false
                                        }
                                    }
                                },
                            ) {
                                Text(
                                    when {
                                        offlineSaved -> stringResource(MR.strings.coin_download_saved_label)
                                        offlineSaving -> stringResource(MR.strings.coin_download_saving)
                                        else -> stringResource(MR.strings.coin_download_button)
                                    },
                                )
                            }
                            TextButton(onClick = { showReaderSettings = true }) {
                                Text("Aa", fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = {
                                context.findActivity()?.let { MslTranslate.runForView(it, readerWebView) }
                            }) {
                                Text("ع", fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                enabled = html != null && !loading && !locked && !offlineOnly && !aiTranslationInProgress,
                                onClick = {
                                    val chapter = currentChapter ?: return@TextButton
                                    if (showAiTranslation && translatedChapterPath == chapter.path) {
                                        showAiTranslation = false
                                        return@TextButton
                                    }
                                    if (translatedHtml != null && translatedChapterPath == chapter.path) {
                                        showAiTranslation = true
                                        return@TextButton
                                    }
                                    val originalHtml = html ?: return@TextButton
                                    val chapterIndexAtRequest = currentIndex
                                    aiTranslationInProgress = true
                                    scope.launch {
                                        try {
                                            val sourceLanguage = withContext(Dispatchers.IO) {
                                                manager.installed().firstOrNull { it.id == sourceId }?.lang.orEmpty()
                                            }
                                            val result = MslAiNovelTranslation.translateHtml(
                                                context = context,
                                                sourceId = sourceId,
                                                novelPath = novelPath,
                                                chapterPath = chapter.path,
                                                sourceLanguage = sourceLanguage,
                                                html = originalHtml,
                                            )
                                            if (currentIndex == chapterIndexAtRequest &&
                                                chapters.getOrNull(currentIndex)?.path == chapter.path
                                            ) {
                                                translatedHtml = result
                                                translatedChapterPath = chapter.path
                                                showAiTranslation = true
                                            }
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            snackbarHostState.showSnackbar(
                                                failure.message ?: "تعذرت ترجمة الفصل. حاول مرة أخرى.",
                                            )
                                        } finally {
                                            aiTranslationInProgress = false
                                        }
                                    }
                                },
                            ) {
                                Text(if (aiTranslationInProgress) "جارٍ…" else if (showAiTranslation) "الأصل" else "AI")
                            }
                            TextButton(onClick = { fullscreen = !fullscreen }) {
                                MslSvgIcon(MslSvgIcons.Fullscreen, "ملء الشاشة", tint = NovelColors.textPrimary)
                            }
                        },
                    )
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!fullscreen && chromeVisible) {
                    Surface(
                        tonalElevation = 4.dp,
                    ) {
                        Column {
                            LinearProgressIndicator(
                                progress = scrollProgress,
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                                color = NovelColors.accent,
                                trackColor = NovelColors.divider,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    modifier = Modifier.weight(1f),
                                    enabled = hasPrevious && !loading,
                                    onClick = {
                                        if (hasPrevious) {
                                            currentIndex--
                                        }
                                    },
                                ) {
                                    Text(stringResource(MR.strings.coin_reader_previous))
                                }

                                Text(
                                    text = "${currentIndex + 1}/${chapters.size}",
                                    fontWeight = FontWeight.Bold,
                                )
                                TextButton(enabled = html != null && !locked, onClick = { markCurrentChapterRead() }) {
                                    Text(
                                        if (currentChapterMarkedRead) "مقروء" else "تمت القراءة",
                                        color = if (currentChapterMarkedRead) NovelColors.accentBright else NovelColors.textMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }

                                Button(
                                    modifier = Modifier.weight(1f),
                                    enabled = hasNext && !loading && html != null,
                                    onClick = {
                                        if (hasNext) {
                                            markCurrentChapterRead()
                                            if (!offlineSaved) {
                                                val chapter = chapters.getOrNull(currentIndex)
                                                if (chapter != null) {
                                                    MslAds.recordOnlineChapterCompleted(
                                                        context,
                                                        "novel:$sourceId:$novelPath:${chapter.path}",
                                                    )
                                                    context.findActivity()?.let { activity ->
                                                        MslAds.showPendingInterstitialAtChapterBreak(activity)
                                                    }
                                                }
                                            }
                                            currentIndex++
                                        }
                                    },
                                ) {
                                    Text(stringResource(MR.strings.coin_reader_next))
                                }
                            }
                        }
                    }
                }
            },
        ) { padding ->

            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .wrapContentSize(Alignment.Center),
                    ) {
                        CircularProgressIndicator()
                    }
                }

                locked -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(24.dp)
                            .wrapContentSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("هذا الفصل مقفل", style = MaterialTheme.typography.titleLarge)
                        Text("فتح الفصل يكلف عملة واحدة. لا يُحمّل النص قبل نجاح العملية.")
                        Button(
                            onClick = {
                                val chapter = chapters.getOrNull(currentIndex) ?: return@Button
                                val key = MslChapterAccess.novelKey(sourceId, novelPath, chapter.path)
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        MslChapterAccess.unlock(context, listOfNotNull(key))
                                    }
                                    if (result?.allowed == true) {
                                        accessVersion++
                                    } else if (result?.status == "insufficient") {
                                        snackbarHostState.showSnackbar(
                                            "الرصيد غير كافٍ. الرصيد: ${result.balance ?: 0}، المطلوب: ${result.required} عملة.",
                                        )
                                    } else {
                                        snackbarHostState.showSnackbar(
                                            "تعذّر التحقق من المحفظة. تحقق من الاتصال ثم أعد المحاولة.",
                                        )
                                    }
                                }
                            },
                        ) {
                            Text("فتح مقابل عملة واحدة")
                        }
                    }
                }

                error != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .wrapContentSize(Alignment.Center),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(text = error ?: "حدث خطأ", color = NovelColors.danger)
                            Button(onClick = { retryRevision++ }, shape = CircleShape) { Text("إعادة المحاولة") }
                        }
                    }
                }

                html != null -> {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                readerWebView = this
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String?) {
                                        view.post {
                                            val savedScroll = readerPrefs.getInt(currentScrollKey, 0)
                                            view.scrollTo(0, savedScroll)
                                            val range = view.scrollableRange()
                                            scrollProgress = (savedScroll.toFloat() / range).coerceIn(0f, 1f)
                                        }
                                    }
                                }
                                settings.javaScriptEnabled = false
                                settings.domStorageEnabled = false
                                settings.setSupportZoom(false)
                                settings.builtInZoomControls = false
                                settings.cacheMode =
                                    WebSettings.LOAD_DEFAULT
                                val detector = GestureDetector(
                                    ctx,
                                    object : GestureDetector.SimpleOnGestureListener() {
                                        override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                                            chromeVisible = !chromeVisible
                                            return true
                                        }

                                        override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                                            fullscreen = !fullscreen
                                            return true
                                        }
                                    },
                                )
                                setOnTouchListener { _, event ->
                                    detector.onTouchEvent(event)
                                    false
                                }
                            }
                        },
                        update = { webView ->
                            webView.webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    view.post {
                                        val savedScroll = readerPrefs.getInt(currentScrollKey, 0)
                                        view.scrollTo(0, savedScroll)
                                        val range = view.scrollableRange()
                                        scrollProgress = (savedScroll.toFloat() / range).coerceIn(0f, 1f)
                                        if (!view.canScrollVertically(1) && !loading) markCurrentChapterRead()
                                    }
                                }
                            }
                            val (bg, fg, accent, quoteBg) = when (pageTheme) {
                                "white" -> listOf("#FFFFFF", "#1D1B2E", "#5B3DF5", "#F2F0FF")
                                "gray" -> listOf("#E7E7E7", "#242424", "#5B3DF5", "#DADADA")
                                "night" -> listOf("#17161C", "#EAE7F2", "#B5A5FF", "#24212C")
                                else -> listOf("#FBF8F3", "#2A2738", "#5B3DF5", "#F0EDE6")
                            }
                            val cssFont = when (fontFamily) {
                                "naskh" -> "MslNaskh"
                                "kufi" -> "MslKufi"
                                else -> "MslDefault"
                            }
                            webView.setOnScrollChangeListener { view, _, scrollY, _, _ ->
                                val range = webView.scrollableRange()
                                scrollProgress = (scrollY.toFloat() / range).coerceIn(0f, 1f)
                                if (scrollY > 0 && !view.canScrollVertically(1) && !loading) markCurrentChapterRead()
                            }

                            val style = """
                        <meta name="viewport" content="width=device-width, initial-scale=1">
                        <style>
                        @font-face { font-family: 'MslDefault'; src: url('fonts/IBMPlexSansArabic-Regular.ttf'); }
                        @font-face { font-family: 'MslNaskh'; src: url('fonts/Amiri-Regular.ttf'); }
                        @font-face { font-family: 'MslKufi'; src: url('fonts/NotoKufiArabic.ttf'); }
                        * { box-sizing: border-box; }
                        html { background: $bg; }
                        body {
                            font-family: "$cssFont", sans-serif !important;
                            font-size: ${fontSize}px !important;
                            line-height: $lineSpacing !important;
                            padding: 26px ${readingMargin.toInt()}px 40px !important;
                            margin: 0;
                            background: $bg;
                            color: $fg;
                            overflow-wrap: anywhere;
                            direction: rtl;
                            text-align: $textAlignment !important;
                        }
                        body * { font-family: "$cssFont", sans-serif !important; }
                                h1, h2, h3 {
                                    line-height: 1.65;
                                    color: $accent;
                                    margin: 1.5em 0 .7em;
                                }
                                p { margin: 0 0 1.35em; }
                                img, video { max-width: 100%; height: auto; border-radius: 12px; }
                                a { color: $accent; }
                                blockquote {
                                    margin: 1.2em 0;
                                    padding: 8px 16px;
                                    border-inline-start: 3px solid $accent;
                                    background: $quoteBg;
                                    border-radius: 8px;
                                }
                                pre, code {
                                    white-space: pre-wrap;
                                    overflow-wrap: anywhere;
                                }
                                table { max-width: 100%; display: block; overflow-x: auto; }
                                </style>
                            """.trimIndent()

                            val sourceHtml = displayedHtml.orEmpty()
                            val finalHtml = when {
                                sourceHtml.contains("</head>", ignoreCase = true) ->
                                    sourceHtml.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$style</head>")
                                sourceHtml.contains("<body", ignoreCase = true) -> {
                                    val openingBody = Regex("<body[^>]*>", RegexOption.IGNORE_CASE).find(sourceHtml)
                                    if (openingBody == null) {
                                        "<html><head>$style</head><body>$sourceHtml</body></html>"
                                    } else {
                                        sourceHtml.replaceRange(openingBody.range, openingBody.value + style)
                                    }
                                }
                                sourceHtml.contains("<html", ignoreCase = true) ->
                                    sourceHtml.replaceFirst(
                                        Regex("<html[^>]*>", RegexOption.IGNORE_CASE),
                                        "<html><head>$style</head>",
                                    )
                                else -> "<!doctype html><html><head>$style</head><body>$sourceHtml</body></html>"
                            }
                            val renderKey = "$currentIndex|${if (showAiTranslation) "ai" else "original"}|$fontSize|$lineSpacing|$fontFamily|$textAlignment|$readingMargin|$pageTheme"
                            if (webView.tag != renderKey) {
                                webView.tag = renderKey
                                webView.loadDataWithBaseURL(
                                    "file:///android_asset/",
                                    finalHtml,
                                    "text/html",
                                    "UTF-8",
                                    null,
                                )
                            }
                        },
                    )
                }

                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .wrapContentSize(Alignment.Center),
                    ) {
                        Text("لا يوجد محتوى")
                    }
                }
            }

            if (showReaderSettings) {
                ModalBottomSheet(
                    onDismissRequest = { showReaderSettings = false },
                    containerColor = NovelColors.surface,
                    contentColor = NovelColors.textPrimary,
                    shape = MaterialTheme.shapes.extraLarge,
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.9f)
                            .navigationBarsPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            "إعدادات القراءة",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text("حجم الخط · ${fontSize.toInt()}", color = NovelColors.textSecondary)
                        Slider(
                            value = fontSize,
                            onValueChange = {
                                fontSize = it
                                readerPrefs.edit().putFloat("font_size", it).apply()
                            },
                            valueRange = 14f..32f,
                            steps = 17,
                        )
                        Text("لون الصفحة", color = NovelColors.textPrimary, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "white" to "أبيض",
                                "paper" to "ورقي",
                                "gray" to "رمادي",
                                "night" to "ليلي",
                            ).forEach { (value, label) ->
                                FilterChip(
                                    selected = pageTheme == value,
                                    onClick = {
                                        pageTheme = value
                                        readerPrefs.edit().putString("page_theme", value).apply()
                                    },
                                    label = { Text(label) },
                                    shape = CircleShape,
                                    colors = novelChipColors(),
                                )
                            }
                        }
                        Text("نوع الخط", color = NovelColors.textPrimary, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "default" to "افتراضي",
                                "naskh" to "نسخ",
                                "kufi" to "كوفي",
                            ).forEach { (value, label) ->
                                FilterChip(
                                    selected = fontFamily == value,
                                    onClick = {
                                        fontFamily = value
                                        readerPrefs.edit().putString("font_family", value).apply()
                                    },
                                    label = { Text(label) },
                                    shape = CircleShape,
                                    colors = novelChipColors(),
                                )
                            }
                        }
                        Text("تباعد الأسطر", color = NovelColors.textPrimary, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1.55f to "ضيق", 1.95f to "متوسط", 2.4f to "واسع").forEach { (value, label) ->
                                FilterChip(
                                    selected = kotlin.math.abs(lineSpacing - value) < 0.12f,
                                    onClick = {
                                        lineSpacing = value
                                        readerPrefs.edit().putFloat("line_spacing", value).apply()
                                    },
                                    label = { Text(label) },
                                    shape = CircleShape,
                                    colors = novelChipColors(),
                                )
                            }
                        }
                        Text("محاذاة النص", color = NovelColors.textPrimary, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("right" to "يمين", "center" to "وسط", "left" to "يسار").forEach { (value, label) ->
                                FilterChip(
                                    selected = textAlignment == value,
                                    onClick = {
                                        textAlignment = value
                                        readerPrefs.edit().putString("text_alignment", value).apply()
                                    },
                                    label = { Text(label) },
                                    shape = CircleShape,
                                    colors = novelChipColors(),
                                )
                            }
                        }
                        Text("هامش القراءة · ${readingMargin.toInt()} px", color = NovelColors.textSecondary)
                        Slider(
                            value = readingMargin,
                            onValueChange = {
                                readingMargin = it
                                readerPrefs.edit().putFloat("reading_margin", it).apply()
                            },
                            valueRange = 8f..40f,
                            steps = 7,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(
                                onClick = {
                                    fontSize = 20f
                                    lineSpacing = 1.95f
                                    fontFamily = "default"
                                    pageTheme = "paper"
                                    textAlignment = "right"
                                    readingMargin = 20f
                                    readerPrefs.edit()
                                        .putFloat("font_size", fontSize)
                                        .putFloat("line_spacing", lineSpacing)
                                        .putString("font_family", fontFamily)
                                        .putString("page_theme", pageTheme)
                                        .putString("text_alignment", textAlignment)
                                        .putFloat("reading_margin", readingMargin)
                                        .apply()
                                },
                            ) { Text("إعادة الضبط", color = NovelColors.textSecondary) }
                            TextButton(onClick = {
                                showReaderSettings = false
                            }) { Text("تم", color = NovelColors.accent) }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
