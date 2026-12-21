package eu.kanade.tachiyomi.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabNavigator
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.mslime.MslSvgIcon
import eu.kanade.tachiyomi.mslime.MslSvgIcons
import eu.kanade.tachiyomi.mslime.MslWallpaperPickerDialog
import eu.kanade.tachiyomi.mslime.MslWallpaperSection
import eu.kanade.tachiyomi.mslime.MslWallpaper
import eu.kanade.tachiyomi.mslime.MslHomeIcons
import androidx.compose.foundation.layout.height
import eu.kanade.tachiyomi.mslime.MslBestReadersScreen
import eu.kanade.tachiyomi.mslime.MslAchievementsScreen
import eu.kanade.tachiyomi.mslime.MslFavoriteKind
import eu.kanade.tachiyomi.mslime.MslFavorites
import eu.kanade.tachiyomi.mslime.MslChatListScreen
import eu.kanade.tachiyomi.mslime.MslChatRealtime
import eu.kanade.tachiyomi.mslime.MslNotificationsScreen
import eu.kanade.tachiyomi.mslime.MslShopScreen
import eu.kanade.tachiyomi.mslime.MslWalletScreen
import eu.kanade.tachiyomi.mslime.CommunityReaderChromeState
import eu.kanade.tachiyomi.mslime.MslAdmin
import eu.kanade.tachiyomi.mslime.MslAdminScreen
import eu.kanade.tachiyomi.ui.home.DownloadedNovelsTab
import eu.kanade.tachiyomi.ui.home.DownloadedMangaTab
import eu.kanade.tachiyomi.ui.home.DownloadedCommunityNovelsTab
import eu.kanade.tachiyomi.ui.home.DownloadedCommunityManhwaTab
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.download.DownloadQueueScreen
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.library.LibraryTab
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.home.NovelTab
import eu.kanade.tachiyomi.ui.profile.ProfileTab
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ChromeReaderMode
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.AttachMoney
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.LocalLibrary
import mihon.icons.materialsymbols.rounded.Person
import mihon.icons.materialsymbols.rounded.Settings
import mihon.icons.materialsymbols.rounded.VerifiedUser
import soup.compose.material.motion.animation.materialFadeThroughIn
import soup.compose.material.motion.animation.materialFadeThroughOut
import mihon.app.di.appGraph

object HomeScreen : Screen() {
    private val librarySearchEvent = Channel<String>()
    private val openTabEvent = Channel<Tab>()
    internal val downloadedRefreshEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private const val TAB_FADE_DURATION = 200
    private const val TAB_NAVIGATOR_KEY = "HomeTabs"

    private object HomeTabMemory {
        var last: cafe.adriel.voyager.navigator.tab.Tab? = null
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var networkState by remember(context) { mutableStateOf(context.activeNetworkState()) }
        val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
        var sourceManagementVisible by rememberSaveable { mutableStateOf(false) }
        var adminRole by remember(context) { mutableStateOf<String?>(null) }

        LaunchedEffect(context) {
            adminRole = withContext(Dispatchers.IO) { MslAdmin.role(context) }
        }
        val showAdmin = adminRole != null && adminRole != "user"

        LaunchedEffect(context) {
            context.networkStateFlow().collect { networkState = it }
        }

        // Realtime messaging socket: connects with the app (foreground only); the badge follows the server count.
        val chatUnread by MslChatRealtime.unread.collectAsState()
        LaunchedEffect(context) { MslChatRealtime.start(context) }

        // A pushed screen (work details, reader...) removes this screen from composition; without this the
        // tab navigator restarts on the home tab when the user comes back.
        TabNavigator(tab = HomeTabMemory.last ?: HomeDashboardTab, key = TAB_NAVIGATOR_KEY) { tabNavigator ->
            androidx.compose.runtime.SideEffect { HomeTabMemory.last = tabNavigator.current }
            androidx.compose.runtime.SideEffect {
                MslWallpaper.currentSection = when (tabNavigator.current) {
                    LibraryTab -> MslWallpaperSection.Library
                    NovelTab -> MslWallpaperSection.Novels
                    BrowseTab -> MslWallpaperSection.Browse
                    ProfileTab -> MslWallpaperSection.Profile
                    else -> MslWallpaperSection.Home
                }
            }
            CompositionLocalProvider(LocalNavigator provides navigator) {
                val favorites by MslFavorites.snapshot.collectAsState()
                LaunchedEffect(Unit) {
                    MslFavorites.load(context)
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = true,
                    scrimColor = Color.Black.copy(alpha = 0.66f),
                    drawerContent = {
                        ModalDrawerSheet(
                            modifier = Modifier.widthIn(max = 292.dp),
                            drawerContainerColor = MslDesignTokens.surface,
                            drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                DrawerContent(
                                    current = tabNavigator.current,
                                    sourceManagementSelected = sourceManagementVisible,
                                    showAdmin = showAdmin,
                                    openAdmin = {
                                        scope.launch {
                                            drawerState.close()
                                            navigator.push(MslAdminScreen())
                                        }
                                    },
                                    favoriteCounts = MslFavoriteKind.entries.associateWith { kind ->
                                        favorites.items.count { it.kind == kind }
                                    },
                                    close = { scope.launch { drawerState.close() } },
                                    navigate = { destination ->
                                        sourceManagementVisible = false
                                        tabNavigator.current = destination
                                        if (destination == DownloadedNovelsTab || destination == DownloadedMangaTab ||
                                            destination == DownloadedCommunityNovelsTab || destination == DownloadedCommunityManhwaTab
                                        ) downloadedRefreshEvents.tryEmit(Unit)
                                        scope.launch { drawerState.close() }
                                    },
                                    openShop = {
                                        scope.launch {
                                            drawerState.close()
                                            navigator.push(MslShopScreen())
                                        }
                                    },
                                    openWallet = {
                                        scope.launch {
                                            drawerState.close()
                                            navigator.push(MslWalletScreen())
                                        }
                                    },
                                    openBestReaders = {
                                        scope.launch {
                                            drawerState.close()
                                            navigator.push(MslBestReadersScreen())
                                        }
                                    },
                                    openAchievements = {
                                        scope.launch {
                                            drawerState.close()
                                            navigator.push(MslAchievementsScreen())
                                        }
                                    },
                                    openMessages = {
                                        scope.launch {
                                            drawerState.close()
                                            navigator.push(MslChatListScreen())
                                        }
                                    },
                                    unreadMessages = chatUnread.total,
                                    openSourceManagement = {
                                        sourceManagementVisible = true
                                        scope.launch { drawerState.close() }
                                    },
                                )
                            }
                        }
                    },
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Scaffold(
                            contentWindowInsets = WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                            containerColor = MslDesignTokens.screenBackground,
                            topBar = {
                                if (!sourceManagementVisible && !CommunityReaderChromeState.readerVisible && tabNavigator.current == HomeDashboardTab) {
                                    RootTopBar(
                                        onOpenMenu = { scope.launch { drawerState.open() } },
                                        onOpenNotifications = { navigator.push(MslNotificationsScreen()) },
                                        onOpenMessages = { navigator.push(MslChatListScreen()) },
                                        unreadMessages = chatUnread.total,
                                        showAdmin = showAdmin,
                                        onOpenAdmin = { navigator.push(MslAdminScreen()) },
                                    )
                                }
                            },
                            bottomBar = {
                                val current = tabNavigator.current
                                if (!CommunityReaderChromeState.readerVisible &&
                                    current != ProfileTab &&
                                    isPrimaryDestination(current)
                                ) {
                                    MainBottomNavigationBar(current) {
                                        sourceManagementVisible = false
                                        tabNavigator.current = it
                                    }
                                }
                            },
                        ) { contentPadding ->
                            Column(Modifier.fillMaxSize().padding(contentPadding)) {
                                if (!networkState.isOnline) {
                                    OfflineStatusBanner {
                                        networkState = context.activeNetworkState()
                                        if (networkState.isOnline) {
                                            scope.launch {
                                                MslFavorites.load(context)
                                                downloadedRefreshEvents.tryEmit(Unit)
                                            }
                                        }
                                    }
                                }
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                        if (sourceManagementVisible) {
                                            SourceManagementContent(onBack = { sourceManagementVisible = false })
                                        } else {
                                            HomeTabContent()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }

                BackHandler(enabled = sourceManagementVisible) { sourceManagementVisible = false }
                BackHandler(enabled = drawerState.isOpen) { scope.launch { drawerState.close() } }
                BackHandler(enabled = !drawerState.isOpen && tabNavigator.current != HomeDashboardTab) {
                    tabNavigator.current = HomeDashboardTab
                }

                val goToLibraryTab = { tabNavigator.current = LibraryTab }
                LaunchedEffect(Unit) {
                    launch {
                        librarySearchEvent.receiveAsFlow().collect { query ->
                            sourceManagementVisible = false
                            goToLibraryTab()
                            LibraryTab.search(query)
                        }
                    }
                    launch {
                        openTabEvent.receiveAsFlow().collect { target ->
                            sourceManagementVisible = false
                            tabNavigator.current = when (target) {
                                Tab.Home -> HomeDashboardTab
                                is Tab.Library -> LibraryTab
                                Tab.Novel -> NovelTab
                                Tab.Account -> ProfileTab
                                Tab.Updates -> UpdatesTab
                                Tab.History -> HistoryTab
                                is Tab.Browse -> {
                                    if (target.toExtensions) BrowseTab.showExtension()
                                    BrowseTab
                                }
                                is Tab.More -> MoreTab
                            }
                            if (target is Tab.Library && target.mangaIdToOpen != null) {
                                navigator.push(MangaScreen(target.mangaIdToOpen))
                            }
                            if (target is Tab.More && target.toDownloads) navigator.push(DownloadQueueScreen)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun RootTopBar(
        onOpenMenu: () -> Unit,
        onOpenNotifications: () -> Unit,
        onOpenMessages: () -> Unit,
        unreadMessages: Int,
        showAdmin: Boolean,
        onOpenAdmin: () -> Unit,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val wideScreen = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 400
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Manhwa", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Black, fontSize = 17.sp, maxLines = 1, softWrap = false)
                    Text(" Slime", color = MslDesignTokens.accentBright, fontWeight = FontWeight.Black, fontSize = 17.sp, maxLines = 1, softWrap = false)
                }
                androidx.compose.foundation.Image(
                    painter = painterResource(R.drawable.ic_msl_fg),
                    contentDescription = "شعار Manhwa Slime",
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)),
                )
                if (showAdmin) {
                    Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(MslDesignTokens.accent.copy(alpha = 0.45f)))
                    Surface(
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onOpenAdmin),
                        shape = RoundedCornerShape(50),
                        color = MslDesignTokens.accent.copy(alpha = 0.10f),
                        border = androidx.compose.foundation.BorderStroke(1.2.dp, MslDesignTokens.accent.copy(alpha = 0.85f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            MslSvgIcon(MslSvgIcons.Star, "لوحة الإدارة", Modifier.size(15.dp), tint = MslDesignTokens.accent)
                            if (wideScreen) {
                                Text(
                                    "لوحة الإدارة",
                                    color = MslDesignTokens.accentBright,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
            Box(Modifier.size(44.dp)) {
                IconButton(onClick = onOpenMessages, modifier = Modifier.size(44.dp).semantics { contentDescription = "المراسلة" }) {
                    Icon(painterResource(R.drawable.ic_msl_chat), contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(28.dp))
                }
                if (unreadMessages > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 3.dp, end = 1.dp)
                            .defaultMinSize(minWidth = 17.dp, minHeight = 17.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MslDesignTokens.danger)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (unreadMessages > 99) "99+" else unreadMessages.toString(),
                            color = androidx.compose.ui.graphics.Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
            IconButton(onClick = onOpenNotifications, modifier = Modifier.size(44.dp).semantics { contentDescription = "الإشعارات" }) {
                Icon(painterResource(R.drawable.ic_notification_bell), contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(26.dp))
            }
            IconButton(onClick = onOpenMenu, modifier = Modifier.size(44.dp).semantics { contentDescription = "القائمة الجانبية" }) {
                androidx.compose.foundation.Image(painter = painterResource(R.drawable.ic_msl_menu), contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
    }

    @Composable
    private fun DrawerContent(
        current: cafe.adriel.voyager.navigator.tab.Tab,
        sourceManagementSelected: Boolean,
        showAdmin: Boolean,
        openAdmin: () -> Unit,
        favoriteCounts: Map<MslFavoriteKind, Int>,
        close: () -> Unit,
        navigate: (cafe.adriel.voyager.navigator.tab.Tab) -> Unit,
        openShop: () -> Unit,
        openWallet: () -> Unit,
        openBestReaders: () -> Unit,
        openAchievements: () -> Unit,
        openMessages: () -> Unit,
        unreadMessages: Int,
        openSourceManagement: () -> Unit,
    ) {
        var downloadsExpanded by rememberSaveable { mutableStateOf(true) }
        var wallpaperPickerOpen by remember { mutableStateOf(false) }
        if (wallpaperPickerOpen) MslWallpaperPickerDialog(onDismiss = { wallpaperPickerOpen = false })
        val inDownloads = current == DownloadedMangaTab || current == DownloadedNovelsTab ||
            current == DownloadedCommunityNovelsTab || current == DownloadedCommunityManhwaTab
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("المزيد", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 23.sp)
                IconButton(onClick = close, modifier = Modifier.size(48.dp).semantics { contentDescription = "إغلاق القائمة" }) {
                    MslSvgIcon(MslSvgIcons.Close, "إغلاق القائمة", tint = MslDesignTokens.textPrimary, modifier = Modifier.size(22.dp))
                }
            }

            if (showAdmin) {
                DrawerItem("لوحة الإدارة", MaterialSymbols.Rounded.VerifiedUser, false, onClick = openAdmin)
            }
            DrawerItem("الشاشة الرئيسية", MaterialSymbols.Rounded.LocalLibrary, current == HomeDashboardTab) { navigate(HomeDashboardTab) }
            DrawerItem("المراسلة", ImageVector.vectorResource(R.drawable.ic_msl_chat), false, count = unreadMessages, onClick = openMessages)
            DrawerItem("المكتبة", MaterialSymbols.Rounded.CollectionsBookmark, current == LibraryTab) { navigate(LibraryTab) }
            DrawerItem("المانهوا والمانغا", MaterialSymbols.Rounded.Explore, current == BrowseTab) { navigate(BrowseTab) }
            DrawerItem("الروايات", MaterialSymbols.AutoMirroredRounded.ChromeReaderMode, current == NovelTab) { navigate(NovelTab) }
            DrawerItem("التنزيلات", MaterialSymbols.Rounded.Download, inDownloads) { downloadsExpanded = !downloadsExpanded }
            if (downloadsExpanded) {
                DrawerSubItem("المانهوا المنزلة", current == DownloadedMangaTab) { navigate(DownloadedMangaTab) }
                DrawerSubItem("الروايات المنزلة", current == DownloadedNovelsTab) { navigate(DownloadedNovelsTab) }
                DrawerSubItem("روايات المجتمع المنزلة", current == DownloadedCommunityNovelsTab) { navigate(DownloadedCommunityNovelsTab) }
                DrawerSubItem("مانهوا المجتمع المنزلة", current == DownloadedCommunityManhwaTab) { navigate(DownloadedCommunityManhwaTab) }
            }
            DrawerItem("روايات المجتمع", MaterialSymbols.Rounded.CollectionsBookmark, current == CommunityNovelTab) { navigate(CommunityNovelTab) }
            DrawerItem("مانهوا المجتمع", MaterialSymbols.Rounded.Explore, current == CommunityManhwaTab) { navigate(CommunityManhwaTab) }
            DrawerItem("إدارة المصادر", MaterialSymbols.Rounded.Settings, sourceManagementSelected, onClick = openSourceManagement)
            HorizontalDivider(color = MslDesignTokens.border, modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp))
            Text("المزيد", modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 6.dp), color = MslDesignTokens.textMuted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            DrawerItem("أفضل القراء", MaterialSymbols.Rounded.Person, false, onClick = openBestReaders)
            DrawerItem("المتجر", MaterialSymbols.Rounded.AttachMoney, false, onClick = openShop)
            DrawerItem("العملات", MaterialSymbols.Rounded.AttachMoney, false, onClick = openWallet)
            DrawerItem("الإنجازات", MaterialSymbols.Rounded.CollectionsBookmark, false, onClick = openAchievements)
            DrawerItem("الإعدادات", MaterialSymbols.Rounded.Settings, current == MoreTab) { navigate(MoreTab) }
            DrawerItem("تغيير الخلفية", MslSvgIcons.Collections, false) { wallpaperPickerOpen = true }
            HorizontalDivider(color = MslDesignTokens.border, modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp))
            Text("المفضلة", modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 6.dp), color = MslDesignTokens.textMuted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            DrawerItem(
                MslFavoriteKind.MANGA.label,
                MaterialSymbols.Rounded.CollectionsBookmark,
                current == FavoriteMangaTab,
                favoriteCounts[MslFavoriteKind.MANGA] ?: 0,
                showCount = true,
            ) { navigate(FavoriteMangaTab) }
            DrawerItem(
                MslFavoriteKind.NOVEL.label,
                MaterialSymbols.AutoMirroredRounded.ChromeReaderMode,
                current == FavoriteNovelTab,
                favoriteCounts[MslFavoriteKind.NOVEL] ?: 0,
                showCount = true,
            ) { navigate(FavoriteNovelTab) }
            DrawerItem(
                MslFavoriteKind.COMMUNITY.label,
                MaterialSymbols.Rounded.CollectionsBookmark,
                current == FavoriteCommunityTab,
                favoriteCounts[MslFavoriteKind.COMMUNITY] ?: 0,
                showCount = true,
            ) { navigate(FavoriteCommunityTab) }
            DrawerItem(
                MslFavoriteKind.COMMUNITY_MANHWA.label,
                MaterialSymbols.Rounded.Explore,
                current == FavoriteCommunityManhwaTab,
                favoriteCounts[MslFavoriteKind.COMMUNITY_MANHWA] ?: 0,
                showCount = true,
            ) { navigate(FavoriteCommunityManhwaTab) }

            HorizontalDivider(color = MslDesignTokens.border, modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp))
            DrawerItem("الملف الشخصي", MaterialSymbols.Rounded.Person, current == ProfileTab) { navigate(ProfileTab) }
        }
    }

    @Composable
    private fun DrawerSubItem(
        title: String,
        selected: Boolean,
        onClick: () -> Unit,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 28.dp)
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(if (selected) MslDesignTokens.accent.copy(alpha = 0.82f) else Color.Transparent)
                .clickable(onClick = onClick)
                .semantics {
                    this.selected = selected
                    role = Role.Button
                    contentDescription = title
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Icon(
                MaterialSymbols.Rounded.Download,
                contentDescription = null,
                modifier = Modifier.size(19.dp),
                tint = if (selected) Color.White else MslDesignTokens.accentBright,
            )
            Text(
                title,
                modifier = Modifier.weight(1f),
                color = if (selected) Color.White else MslDesignTokens.textSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp,
            )
        }
    }

    @Composable
    private fun DrawerItem(
        title: String,
        icon: ImageVector,
        selected: Boolean,
        count: Int = 0,
        showCount: Boolean = false,
        onClick: () -> Unit,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) MslDesignTokens.accent else Color.Transparent)
                .clickable(onClick = onClick)
                .semantics {
                    this.selected = selected
                    role = Role.Button
                    contentDescription = if (showCount || count > 0) "$title، $count" else title
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = if (selected) Color.White else MslDesignTokens.accentBright)
            Text(title, modifier = Modifier.weight(1f), color = if (selected) Color.White else MslDesignTokens.textSecondary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
            if (showCount || count > 0) Badge(containerColor = MslDesignTokens.surfaceHighest, contentColor = MslDesignTokens.accentBright) { Text(count.toString()) }
        }
    }

    private data class BottomDestination(
        val title: String,
        val icon: ImageVector,
        val tab: cafe.adriel.voyager.navigator.tab.Tab,
        val selectedIcon: ImageVector = icon,
    )

    private fun isPrimaryDestination(tab: cafe.adriel.voyager.navigator.tab.Tab): Boolean =
        tab == HomeDashboardTab || tab == LibraryTab || tab == NovelTab || tab == BrowseTab || tab == ProfileTab

    @Composable
    private fun MainBottomNavigationBar(
        current: cafe.adriel.voyager.navigator.tab.Tab,
        onSelect: (cafe.adriel.voyager.navigator.tab.Tab) -> Unit,
    ) {
        val destinations = listOf(
            BottomDestination("الرئيسية", MslHomeIcons.HomeOutline, HomeDashboardTab, MslHomeIcons.Home),
            BottomDestination("المكتبة", MaterialSymbols.Rounded.CollectionsBookmark, LibraryTab),
            BottomDestination("الروايات", MslHomeIcons.MenuBook, NovelTab),
            BottomDestination("المانهوا", MaterialSymbols.Rounded.Explore, BrowseTab),
            BottomDestination("حسابي", MaterialSymbols.Rounded.Person, ProfileTab),
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
            color = MslDesignTokens.glassSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border.copy(alpha = 0.7f)),
            shadowElevation = 10.dp,
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    destinations.forEach { destination ->
                        val selected = current == destination.tab
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelect(destination.tab) }
                                .semantics {
                                    this.selected = selected
                                    role = Role.Button
                                    contentDescription = destination.title
                                }
                                .padding(top = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = if (selected) destination.selectedIcon else destination.icon,
                                contentDescription = null,
                                modifier = Modifier.size(26.dp),
                                tint = if (selected) MslDesignTokens.accent else MslDesignTokens.textMuted,
                            )
                            Text(
                                text = destination.title,
                                color = if (selected) MslDesignTokens.accent else MslDesignTokens.textSecondary,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Box(
                                Modifier
                                    .padding(top = 2.dp)
                                    .width(44.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) MslDesignTokens.accent else Color.Transparent),
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun HomeTabContent() {
        val tabNavigator = LocalTabNavigator.current
        AnimatedContent(
            targetState = tabNavigator.current,
            transitionSpec = {
                materialFadeThroughIn(initialScale = 1f, durationMillis = TAB_FADE_DURATION) togetherWith
                    materialFadeThroughOut(durationMillis = TAB_FADE_DURATION)
            },
            label = "tabContent",
        ) { tab ->
            tabNavigator.saveableState(key = "home-tab-${tab.key}", tab) { tab.Content() }
        }
    }

    suspend fun search(query: String) {
        librarySearchEvent.send(query)
    }

    suspend fun openTab(tab: Tab) {
        openTabEvent.send(tab)
    }

    /** The bottom bar was removed; kept as a no-op for existing callers in selection screens. */
    suspend fun showBottomNav(show: Boolean) = Unit

    sealed interface Tab {
        data object Home : Tab
        data class Library(val mangaIdToOpen: Long? = null) : Tab
        data object Novel : Tab
        data object Account : Tab
        data object Updates : Tab
        data object History : Tab
        data class Browse(val toExtensions: Boolean = false) : Tab
        data class More(val toDownloads: Boolean) : Tab
    }
}

@Composable
private fun OfflineStatusBanner(onCheckConnection: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        color = MslDesignTokens.warning.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "لا يوجد اتصال بالإنترنت. تعرض البيانات المحفوظة على جهازك وقد لا تكون محدّثة.",
                    modifier = Modifier.weight(1f),
                    color = MslDesignTokens.textPrimary,
                    fontSize = 12.sp,
                )
                Text(
                    "تحقق مجددًا",
                    modifier = Modifier.clickable(onClick = onCheckConnection).padding(8.dp),
                    color = MslDesignTokens.accentBright,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
