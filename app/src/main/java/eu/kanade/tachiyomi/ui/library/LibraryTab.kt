package eu.kanade.tachiyomi.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.library.DeleteLibraryMangaDialog
import eu.kanade.presentation.library.LibrarySettingsDialog
import eu.kanade.presentation.library.components.LibraryContent
import eu.kanade.presentation.library.components.LibraryToolbar
import eu.kanade.presentation.manga.components.LibraryBottomActionMenu
import eu.kanade.presentation.more.onboarding.GETTING_STARTED_URL
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.mslime.CommunityNovelOpenScreen
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.mslime.MslMetric
import eu.kanade.tachiyomi.mslime.MslMetricRow
import eu.kanade.tachiyomi.mslime.MslPageIntro
import eu.kanade.tachiyomi.mslime.MslFavoriteKind
import eu.kanade.tachiyomi.mslime.MslFavorites
import eu.kanade.tachiyomi.mslime.MslAuth
import eu.kanade.tachiyomi.mslime.MslFavoriteSnapshot
import eu.kanade.tachiyomi.mslime.MslFavoriteItem
import eu.kanade.tachiyomi.ui.home.CommunityNovelTab
import eu.kanade.tachiyomi.ui.home.NovelTab
import eu.kanade.tachiyomi.novel.NovelDetailsScreen
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.library.LibraryUpdateWorker
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import mihon.feature.migration.config.MigrationConfigScreen
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.Help
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.source.local.isLocal

data object LibraryTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_library_enter)
            return TabOptions(
                index = 1u,
                title = stringResource(MR.strings.label_library),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        requestOpenSettingsSheet()
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val tabNavigator = LocalTabNavigator.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current

        val viewModel = metroViewModel<LibraryViewModel>()
        val settingsViewModel = metroViewModel<LibrarySettingsViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()
        val favorites by MslFavorites.snapshot.collectAsStateWithLifecycle()
        var unifiedLibraryType by remember { mutableIntStateOf(0) }

        LaunchedEffect(favorites.loaded, favorites.loading) {
            if (!favorites.loaded && !favorites.loading) MslFavorites.load(context)
        }

        val snackbarHostState = remember { SnackbarHostState() }

        val onClickRefresh: (Category?) -> Boolean = { category ->
            val started = LibraryUpdateWorker.startNow(context.workManager, category)
            scope.launch {
                val msgRes = when {
                    !started -> MR.strings.update_already_running
                    category != null -> MR.strings.updating_category
                    else -> MR.strings.updating_library
                }
                snackbarHostState.showSnackbar(context.stringResource(msgRes))
            }
            started
        }

        Scaffold(
            topBar = { scrollBehavior ->
                val title = state.getToolbarTitle(
                    defaultTitle = stringResource(MR.strings.label_library),
                    defaultCategoryTitle = stringResource(MR.strings.label_default),
                    page = state.coercedActiveCategoryIndex,
                )
                LibraryToolbar(
                    hasActiveFilters = state.hasActiveFilters,
                    selectedCount = state.selection.size,
                    title = title,
                    onClickUnselectAll = viewModel::clearSelection,
                    onClickSelectAll = viewModel::selectAll,
                    onClickInvertSelection = viewModel::invertSelection,
                    onClickFilter = viewModel::showSettingsDialog,
                    onClickRefresh = { onClickRefresh(state.activeCategory) },
                    onClickGlobalUpdate = { onClickRefresh(null) },
                    onClickOpenRandomManga = {
                        scope.launch {
                            val randomItem = viewModel.getRandomLibraryItemForCurrentCategory()
                            if (randomItem != null) {
                                navigator.push(MangaScreen(randomItem.libraryManga.manga.id))
                            } else {
                                snackbarHostState.showSnackbar(
                                    context.stringResource(MR.strings.information_no_entries_found),
                                )
                            }
                        }
                    },
                    searchQuery = state.searchQuery,
                    onSearchQueryChange = viewModel::search,
                    // For scroll overlay when no tab
                    scrollBehavior = scrollBehavior.takeIf { !state.showCategoryTabs },
                )
            },
            bottomBar = {
                LibraryBottomActionMenu(
                    visible = state.selectionMode,
                    onChangeCategoryClicked = viewModel::openChangeCategoryDialog,
                    onMarkAsReadClicked = { viewModel.markReadSelection(true) },
                    onMarkAsUnreadClicked = { viewModel.markReadSelection(false) },
                    onDownloadClicked = viewModel::performDownloadAction
                        .takeIf { state.selectedManga.fastAll { !it.isLocal() } },
                    onDeleteClicked = viewModel::openDeleteMangaDialog,
                    onMigrateClicked = {
                        val selection = state.selection
                        viewModel.clearSelection()
                        navigator.push(MigrationConfigScreen(selection))
                    },
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { contentPadding ->
            when {
                state.isLoading -> {
                    LoadingScreen(Modifier.padding(contentPadding))
                }
                else -> {
                    Column(Modifier.fillMaxSize().padding(contentPadding)) {
                        MslPageIntro(
                            eyebrow = "مجموعتك الخاصة",
                            title = "المكتبة",
                            subtitle = "كل أعمالك المحفوظة في مكان واحد.",
                        )
                        MslMetricRow(
                            listOf(
                                MslMetric(state.libraryData.favorites.size.toString(), "مانهوا"),
                                MslMetric(favorites.items.count { it.kind == MslFavoriteKind.NOVEL }.toString(), "رواية"),
                                MslMetric(favorites.items.count { it.kind == MslFavoriteKind.COMMUNITY }.toString(), "روايات المجتمع"),
                            ),
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                        LibraryTypeFilterRow(
                            selected = unifiedLibraryType,
                            enabled = !state.selectionMode,
                            onSelect = { type ->
                                when (type) {
                                    0, 1 -> unifiedLibraryType = type
                                    2 -> tabNavigator.current = NovelTab
                                    3 -> tabNavigator.current = CommunityNovelTab
                                }
                            },
                        )
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (unifiedLibraryType == 1) {
                                if (state.searchQuery.isNullOrEmpty() && !state.hasActiveFilters && state.isLibraryEmpty) {
                                    val handler = LocalUriHandler.current
                                    EmptyScreen(
                                        stringRes = MR.strings.information_empty_library,
                                        modifier = Modifier.fillMaxSize(),
                                        actions = listOf(
                                            EmptyScreenAction(
                                                stringRes = MR.strings.getting_started_guide,
                                                icon = MaterialSymbols.AutoMirroredRounded.Help,
                                                onClick = { handler.openUri(GETTING_STARTED_URL) },
                                            ),
                                        ),
                                    )
                                } else {
                                    LibraryContent(
                                        categories = state.displayedCategories,
                                        searchQuery = state.searchQuery,
                                        selection = state.selection,
                                        contentPadding = PaddingValues(0.dp),
                                        currentPage = state.coercedActiveCategoryIndex,
                                        hasActiveFilters = state.hasActiveFilters,
                                        showPageTabs = state.showCategoryTabs || !state.searchQuery.isNullOrEmpty(),
                                        onChangeCurrentPage = viewModel::updateActiveCategoryIndex,
                                        onClickManga = { navigator.push(MangaScreen(it)) },
                                        onContinueReadingClicked = { it: LibraryManga ->
                                            scope.launchIO {
                                                val chapter = viewModel.getNextUnreadChapter(it.manga)
                                                if (chapter != null) {
                                                    context.startActivity(ReaderActivity.newIntent(context, chapter.mangaId, chapter.id))
                                                } else {
                                                    snackbarHostState.showSnackbar(context.stringResource(MR.strings.no_next_chapter))
                                                }
                                            }
                                            Unit
                                        }.takeIf { state.showMangaContinueButton },
                                        onToggleSelection = viewModel::toggleSelection,
                                        onToggleRangeSelection = { category, manga ->
                                            viewModel.toggleRangeSelection(category, manga)
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onRefresh = { onClickRefresh(state.activeCategory) },
                                        onGlobalSearchClicked = { navigator.push(GlobalSearchScreen(viewModel.state.value.searchQuery ?: "")) },
                                        getItemCountForCategory = { state.getItemCountForCategory(it) },
                                        getDisplayMode = { viewModel.getDisplayMode() },
                                        getColumnsForOrientation = { viewModel.getColumnsForOrientation(it) },
                                        getItemsForCategory = { state.getItemsForCategory(it) },
                                    )
                                }
                            } else {
                                UnifiedLibraryContent(
                                    type = unifiedLibraryType,
                                    mangaItems = state.libraryData.favorites,
                                    favoriteSnapshot = favorites,
                                    searchQuery = state.searchQuery.orEmpty(),
                                    onSearch = viewModel::search,
                                    onRetryFavorites = { scope.launch { MslFavorites.load(context, force = true) } },
                                    onLogin = { MslAuth.startGoogle(context, false) },
                                    onOpenManga = { navigator.push(MangaScreen(it)) },
                                    onOpenNovel = { sourceId, path, title -> navigator.push(NovelDetailsScreen(sourceId, path, title)) },
                                    onOpenCommunityNovel = { navigator.push(CommunityNovelOpenScreen(it)) },
                                )
                            }
                        }
                    }
                }
            }
        }

        val onDismissRequest = viewModel::closeDialog
        when (val dialog = state.dialog) {
            is LibraryViewModel.Dialog.SettingsSheet -> run {
                LibrarySettingsDialog(
                    onDismissRequest = onDismissRequest,
                    viewModel = settingsViewModel,
                    category = state.activeCategory,
                )
            }
            is LibraryViewModel.Dialog.ChangeCategory -> {
                ChangeCategoryDialog(
                    initialSelection = dialog.initialSelection,
                    onDismissRequest = onDismissRequest,
                    onEditCategories = {
                        viewModel.clearSelection()
                        navigator.push(CategoryScreen())
                    },
                    onConfirm = { include, exclude ->
                        viewModel.clearSelection()
                        viewModel.setMangaCategories(dialog.manga, include, exclude)
                    },
                )
            }
            is LibraryViewModel.Dialog.DeleteManga -> {
                DeleteLibraryMangaDialog(
                    containsLocalManga = dialog.manga.any(Manga::isLocal),
                    onDismissRequest = onDismissRequest,
                    onConfirm = { deleteManga, deleteChapter ->
                        viewModel.removeMangas(dialog.manga, deleteManga, deleteChapter)
                        viewModel.clearSelection()
                    },
                )
            }
            null -> {}
        }

        BackHandler(enabled = state.selectionMode || state.searchQuery != null) {
            when {
                state.selectionMode -> viewModel.clearSelection()
                state.searchQuery != null -> viewModel.search(null)
            }
        }

        LaunchedEffect(state.selectionMode, state.dialog) {
            HomeScreen.showBottomNav(!state.selectionMode)
        }

        LaunchedEffect(state.isLoading) {
            if (!state.isLoading) {
                (context as? MainActivity)?.ready = true
            }
        }

        LaunchedEffect(Unit) {
            launch { queryEvent.receiveAsFlow().collect(viewModel::search) }
            launch { requestSettingsSheetEvent.receiveAsFlow().collectLatest { viewModel.showSettingsDialog() } }
        }
    }

    // For invoking search from other screen
    private val queryEvent = Channel<String>()
    suspend fun search(query: String) = queryEvent.send(query)

    // For opening settings sheet in LibraryController
    private val requestSettingsSheetEvent = Channel<Unit>()
    private suspend fun requestOpenSettingsSheet() = requestSettingsSheetEvent.send(Unit)
}

private data class UnifiedLibraryEntry(
    val key: String,
    val kind: MslFavoriteKind,
    val title: String,
    val cover: String?,
    val mangaId: Long? = null,
    val sourceId: String? = null,
    val novelPath: String? = null,
)

@Composable
private fun LibraryTypeFilterRow(
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    val filters = listOf("الكل", "مانهوا", "الروايات", "روايات المجتمع")
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        items(filters.size) { index ->
            FilterChip(
                selected = selected == index,
                enabled = enabled,
                onClick = { onSelect(index) },
                label = { Text(filters[index], maxLines = 1) },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MslDesignTokens.surface,
                    labelColor = MslDesignTokens.textSecondary,
                    selectedContainerColor = MslDesignTokens.accent.copy(alpha = 0.12f),
                    selectedLabelColor = MslDesignTokens.accentBright,
                ),
            )
        }
    }
}

@Composable
private fun UnifiedLibraryContent(
    type: Int,
    mangaItems: List<LibraryItem>,
    favoriteSnapshot: MslFavoriteSnapshot,
    searchQuery: String,
    onSearch: (String?) -> Unit,
    onRetryFavorites: () -> Unit,
    onLogin: () -> Unit,
    onOpenManga: (Long) -> Unit,
    onOpenNovel: (String, String, String) -> Unit,
    onOpenCommunityNovel: (String) -> Unit,
) {
    val localEntries = remember(mangaItems) {
        mangaItems.mapNotNull { item ->
            val manga = item.libraryManga.manga
            manga.title.takeIf(String::isNotBlank)?.let { title ->
                UnifiedLibraryEntry(
                    key = "manga:${manga.id}",
                    kind = MslFavoriteKind.MANGA,
                    title = title,
                    cover = manga.thumbnailUrl,
                    mangaId = manga.id,
                )
            }
        }
    }
    val remoteEntries = remember(favoriteSnapshot.items) {
        favoriteSnapshot.items.mapNotNull { item: MslFavoriteItem ->
            if (item.title.isBlank()) return@mapNotNull null
            when (item.kind) {
                MslFavoriteKind.MANGA -> null
                MslFavoriteKind.NOVEL -> {
                    val parts = item.itemKey.split("::", limit = 2)
                    if (parts.size != 2 || parts.any(String::isBlank)) return@mapNotNull null
                    UnifiedLibraryEntry(
                        key = "novel:${item.itemKey}",
                        kind = item.kind,
                        title = item.title,
                        cover = item.cover,
                        sourceId = parts[0],
                        novelPath = parts[1],
                    )
                }
                MslFavoriteKind.COMMUNITY -> item.itemKey.takeIf(String::isNotBlank)?.let { id ->
                    UnifiedLibraryEntry("community:$id", item.kind, item.title, item.cover, novelPath = id)
                }
            }
        }
    }
    val allEntries = remember(localEntries, remoteEntries) { (localEntries + remoteEntries).distinctBy { it.key } }
    val entries = remember(type, allEntries, remoteEntries, searchQuery) {
        val typeEntries = when (type) {
            2 -> remoteEntries.filter { it.kind == MslFavoriteKind.NOVEL }
            3 -> remoteEntries.filter { it.kind == MslFavoriteKind.COMMUNITY }
            else -> allEntries
        }
        val query = searchQuery.trim()
        if (query.isBlank()) typeEntries else typeEntries.filter { it.title.contains(query, ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().background(MslDesignTokens.background)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { onSearch(it.ifBlank { null }) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            placeholder = { Text("ابحث في مكتبتك…") },
            leadingIcon = { Icon(MaterialSymbols.Rounded.Search, contentDescription = null, tint = MslDesignTokens.accentBright) },
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                when (type) {
                    2 -> "الروايات المفضلة"
                    3 -> "روايات المجتمع المفضلة"
                    else -> "مكتبتي"
                },
                modifier = Modifier.weight(1f),
                color = MslDesignTokens.textPrimary,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
            Text("${entries.size}", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.labelMedium)
        }

        when {
            favoriteSnapshot.loading && entries.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MslDesignTokens.accentBright)
            }
            favoriteSnapshot.loginRequired && entries.isEmpty() && type != 1 -> Column(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("سجّل الدخول لعرض رواياتك المحفوظة.", color = MslDesignTokens.textSecondary, textAlign = TextAlign.Center)
                Button(onClick = onLogin, modifier = Modifier.padding(top = 12.dp)) { Text("تسجيل الدخول") }
            }
            favoriteSnapshot.error != null && entries.isEmpty() && type != 1 -> Column(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(favoriteSnapshot.error, color = MslDesignTokens.textSecondary, textAlign = TextAlign.Center)
                Button(onClick = onRetryFavorites, modifier = Modifier.padding(top = 12.dp)) { Text("إعادة المحاولة") }
            }
            entries.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (searchQuery.isNotBlank()) "لا توجد عناوين تطابق بحثك." else "لا توجد عناوين محفوظة في هذا القسم بعد.",
                    color = MslDesignTokens.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(entries, key = { it.key }) { entry ->
                    Column(
                        modifier = Modifier.fillMaxWidth().clickable {
                            when (entry.kind) {
                                MslFavoriteKind.MANGA -> entry.mangaId?.let(onOpenManga)
                                MslFavoriteKind.NOVEL -> {
                                    val sourceId = entry.sourceId
                                    val path = entry.novelPath
                                    if (sourceId != null && path != null) onOpenNovel(sourceId, path, entry.title)
                                }
                                MslFavoriteKind.COMMUNITY -> entry.novelPath?.let(onOpenCommunityNovel)
                            }
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().height(148.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MslDesignTokens.surfaceRaised,
                            border = BorderStroke(1.dp, MslDesignTokens.border),
                        ) {
                            if (!entry.cover.isNullOrBlank()) {
                                AsyncImage(
                                    model = entry.cover,
                                    contentDescription = entry.title,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(MaterialSymbols.Rounded.CollectionsBookmark, contentDescription = null, tint = MslDesignTokens.accentBright)
                                }
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            entry.title,
                            color = MslDesignTokens.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
