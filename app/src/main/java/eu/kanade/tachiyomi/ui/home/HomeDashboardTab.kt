package eu.kanade.tachiyomi.ui.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import coil3.compose.AsyncImage
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.history.HistoryUiModel
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.mslime.MslPageIntro
import eu.kanade.tachiyomi.mslime.MslSupabase
import eu.kanade.tachiyomi.mslime.MslWallet
import eu.kanade.tachiyomi.mslime.MslVipScreen
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.history.HistoryViewModel
import eu.kanade.tachiyomi.ui.library.LibraryTab
import eu.kanade.tachiyomi.ui.library.LibraryViewModel
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import eu.kanade.tachiyomi.ui.updates.UpdatesViewModel
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward
import mihon.icons.materialsymbols.automirroredrounded.ChromeReaderMode
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.LocalLibrary
import mihon.icons.materialsymbols.rounded.NewReleases
import mihon.icons.materialsymbols.rounded.Search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.category.model.Category

/** Home dashboard built only from items already present in the user's library and reading history. */
data object HomeDashboardTab : Tab {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 0u,
            title = "الرئيسية",
            icon = rememberVectorPainter(MaterialSymbols.Rounded.LocalLibrary),
        )

    @Composable
    override fun Content() {
        HomeDashboardContent()
    }
}

@Composable
private fun HomeDashboardContent() {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val tabNavigator = LocalTabNavigator.current
    val libraryViewModel = metroViewModel<LibraryViewModel>()
    val updatesViewModel = metroViewModel<UpdatesViewModel>()
    val historyViewModel = metroViewModel<HistoryViewModel>()
    val libraryState by libraryViewModel.state.collectAsStateWithLifecycle()
    val updatesState by updatesViewModel.state.collectAsStateWithLifecycle()
    val historyState by historyViewModel.state.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }

    val recentHistory = remember(historyState.list) {
        historyState.list.orEmpty()
            .mapNotNull { (it as? HistoryUiModel.Item)?.item }
            .take(8)
    }
    val latestHistory = recentHistory.firstOrNull()
    val firstLibraryItem = libraryState.libraryData.favorites.firstOrNull()
    val updates = remember(updatesState.items) {
        updatesState.items.distinctBy { it.update.mangaId }.take(10)
    }
    var toolsExpanded by remember { mutableStateOf(false) }

    val heroTitle = latestHistory?.title ?: firstLibraryItem?.libraryManga?.manga?.title
    val heroCover = latestHistory?.coverData ?: firstLibraryItem?.libraryManga?.manga?.thumbnailUrl
    val heroSubtitle = latestHistory?.let {
        if (it.chapterNumber >= 0) "تابع من الفصل ${it.chapterNumber}" else "تابع قراءتك الأخيرة"
    } ?: if (firstLibraryItem != null) "من مكتبتك" else "اكتشف عناوين جديدة من مصادرك"
    val heroAction: () -> Unit = {
        when {
            latestHistory != null -> context.startActivity(ReaderActivity.newIntent(context, latestHistory.mangaId, latestHistory.chapterId))
            firstLibraryItem != null -> navigator.push(MangaScreen(firstLibraryItem.libraryManga.manga.id))
            else -> tabNavigator.current = BrowseTab
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
    ) {
        MslPageIntro(
            eyebrow = "مرحباً بعودتك",
            title = "ماذا ستقرأ اليوم؟",
            subtitle = "عالمك من المانهوا والروايات في مكان واحد.",
        )
        HomeHeroCard(
            title = heroTitle ?: "اكتشف عناوين جديدة",
            subtitle = heroSubtitle,
            cover = heroCover,
            actionLabel = if (latestHistory != null) "تابع القراءة" else "ابدأ الاستكشاف",
            onClick = heroAction,
        )

        eu.kanade.tachiyomi.mslime.MslBestReadersHomeSection()

        Spacer(Modifier.height(8.dp))
        DashboardSectionHeader(
            title = "أحدث التحديثات",
            actionLabel = "عرض الكل",
            onAction = { tabNavigator.current = UpdatesTab },
        )
        if (updates.isEmpty()) {
            EmptyDashboardCard(
                message = if (updatesState.isLoading) "جارٍ تحميل تحديثات مكتبتك..." else "لا توجد تحديثات جديدة في مكتبتك حاليًا.",
                actionLabel = if (updatesState.isLoading) null else "فتح التحديثات",
                onAction = { tabNavigator.current = UpdatesTab },
            )
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(updates.take(5), key = { it.update.chapterId }) { update ->
                    val manga = libraryState.libraryData.favoritesById[update.update.mangaId]?.libraryManga?.manga
                    DashboardTitleCard(
                        title = update.update.mangaTitle,
                        subtitle = update.update.chapterName,
                        cover = manga?.thumbnailUrl,
                        onClick = { navigator.push(MangaScreen(update.update.mangaId)) },
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).clickable { toolsExpanded = !toolsExpanded },
            shape = MslDesignTokens.compactCardShape,
            color = MslDesignTokens.surface,
            border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (toolsExpanded) "إخفاء الأدوات" else "أدوات القراءة والمكتبة", modifier = Modifier.weight(1f), color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                Text(if (toolsExpanded) "−" else "+", color = MslDesignTokens.accentBright, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (toolsExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    placeholder = { Text("ابحث عن مانهوا أو رواية...") },
                    leadingIcon = { Icon(MaterialSymbols.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        IconButton(onClick = { navigator.push(GlobalSearchScreen(searchQuery)) }) {
                            Icon(MaterialSymbols.AutoMirroredRounded.ArrowForward, contentDescription = "تنفيذ البحث")
                        }
                    },
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DashboardShortcut("المكتبة", MaterialSymbols.Rounded.CollectionsBookmark, Modifier.weight(1f)) { tabNavigator.current = LibraryTab }
                    DashboardShortcut("اكتشف", MaterialSymbols.Rounded.Explore, Modifier.weight(1f)) { tabNavigator.current = BrowseTab }
                    DashboardShortcut("الروايات", MaterialSymbols.AutoMirroredRounded.ChromeReaderMode, Modifier.weight(1f)) { tabNavigator.current = NovelTab }
                    DashboardShortcut("التحديثات", MaterialSymbols.Rounded.NewReleases, Modifier.weight(1f)) { tabNavigator.current = UpdatesTab }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clickable { navigator.push(MslVipScreen()) },
                    shape = MslDesignTokens.cardShape,
                    color = MslDesignTokens.surfaceRaised,
                    tonalElevation = 2.dp,
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = RoundedCornerShape(50), color = MslDesignTokens.accent.copy(alpha = 0.2f)) {
                            Text("VIP", modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp), color = MslDesignTokens.accentBright, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("اشتراك VIP", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                            Text("افتح جميع الفصول واستفد من مزايا العضوية", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Text("اشترك", color = MslDesignTokens.accentBright, fontWeight = FontWeight.Bold)
                    }
                }
                DashboardSectionHeader("تصنيفات مكتبتك", "عرض الكل") { navigator.push(CategoryScreen()) }
                val categories = libraryState.displayedCategories
                if (categories.isEmpty()) {
                    EmptyDashboardCard("ستظهر هنا مجموعاتك بعد إضافة عناوين إلى المكتبة.", "إدارة التصنيفات") { navigator.push(CategoryScreen()) }
                } else {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(categories, key = { it.id }) { category ->
                            val categoryItems = libraryState.getItemsForCategory(category)
                            val cover = categoryItems.firstOrNull()?.libraryManga?.manga?.thumbnailUrl
                            CategoryTile(category, categoryItems.size, cover) {
                                val index = categories.indexOf(category)
                                if (index >= 0) libraryViewModel.updateActiveCategoryIndex(index)
                                tabNavigator.current = LibraryTab
                            }
                        }
                    }
                }
                if (recentHistory.size > 1) {
                    DashboardSectionHeader("تابع القراءة", "سجل القراءة") { tabNavigator.current = HistoryTab }
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recentHistory.drop(1), key = { it.chapterId }) { history ->
                            DashboardTitleCard(history.title, if (history.chapterNumber >= 0) "الفصل ${history.chapterNumber}" else "آخر قراءة", history.coverData) {
                                context.startActivity(ReaderActivity.newIntent(context, history.mangaId, history.chapterId))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun HomeHeroCard(
    title: String,
    subtitle: String,
    cover: Any?,
    actionLabel: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .height(178.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(23.dp),
        color = MslDesignTokens.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.accent.copy(alpha = 0.22f)),
        shadowElevation = 3.dp,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1E3024), Color(0xFF14231F), Color(0xFF16222B)),
                    ),
                ),
        ) {
            Box(
                Modifier
                    .size(220.dp)
                    .align(Alignment.TopEnd)
                    .background(
                        Brush.radialGradient(
                            listOf(MslDesignTokens.accent.copy(alpha = 0.18f), Color.Transparent),
                        ),
                    ),
            )
            Column(
                Modifier
                    .fillMaxWidth(0.65f)
                    .align(Alignment.CenterStart)
                    .padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MslDesignTokens.accent.copy(alpha = 0.12f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.accent.copy(alpha = 0.22f)),
                ) {
                    Text(
                        if (cover == null) "اكتشاف اليوم" else "اختيار اليوم",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        color = MslDesignTokens.accentBright,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    title,
                    color = Color.White,
                    fontSize = 17.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    color = Color(0xFFBDC9C2),
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = MslDesignTokens.accent,
                ) {
                    Text(
                        actionLabel,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                        color = Color(0xFF17200D),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            if (cover != null) {
                MangaCover.Book(
                    data = cover,
                    modifier = Modifier
                        .width(112.dp)
                        .height(160.dp)
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp),
                    contentDescription = title,
                    shape = RoundedCornerShape(12.dp),
                )
            } else {
                Box(
                    Modifier
                        .width(112.dp)
                        .height(160.dp)
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MslDesignTokens.accent.copy(alpha = 0.1f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MaterialSymbols.Rounded.Explore, contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(44.dp))
                }
            }
        }
    }
}

@Composable
private fun DashboardShortcut(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.height(82.dp).clickable(onClick = onClick),
        shape = MslDesignTokens.compactCardShape,
        color = MslDesignTokens.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(23.dp))
            Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun DashboardSectionHeader(
    title: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        TextButton(onClick = onAction) {
            Text(actionLabel, color = MslDesignTokens.accentBright)
        }
    }
}

@Composable
private fun DashboardTitleCard(
    title: String,
    subtitle: String,
    cover: Any?,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.width(78.dp).clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MangaCover.Book(
            data = cover,
            modifier = Modifier.width(78.dp),
            contentDescription = title,
            shape = RoundedCornerShape(8.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CategoryTile(
    category: Category,
    count: Int,
    cover: Any?,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.width(148.dp).height(132.dp).clickable(onClick = onClick),
        shape = MslDesignTokens.compactCardShape,
        colors = CardDefaults.cardColors(containerColor = MslDesignTokens.surfaceRaised),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, MslDesignTokens.background.copy(alpha = 0.96f))),
                ),
            )
            Column(
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    category.name.ifBlank {
                        "المكتبة"
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("$count عنوان", style = MaterialTheme.typography.labelSmall, color = MslDesignTokens.textSecondary)
            }
        }
    }
}

@Composable
private fun EmptyDashboardCard(
    message: String,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MslDesignTokens.compactCardShape,
        colors = CardDefaults.cardColors(containerColor = MslDesignTokens.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                message,
                modifier = Modifier.weight(1f),
                color = MslDesignTokens.textSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (actionLabel != null) {
                TextButton(onClick = onAction) { Text(actionLabel, color = MslDesignTokens.accentBright) }
            }
        }
    }
}
