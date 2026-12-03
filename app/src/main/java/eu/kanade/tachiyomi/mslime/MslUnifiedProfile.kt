package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import eu.kanade.presentation.history.HistoryUiModel
import eu.kanade.presentation.more.stats.RankSection
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.tachiyomi.novel.NovelHistoryEntry
import eu.kanade.tachiyomi.novel.NovelHistoryStore
import eu.kanade.tachiyomi.ui.history.HistoryViewModel
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.home.HomeDashboardTab
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.stats.StatsViewModel
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.automirroredrounded.ChromeReaderMode
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.NewReleases
import mihon.icons.materialsymbols.rounded.Palette
import mihon.icons.materialsymbols.rounded.RocketLaunch
import mihon.icons.materialsymbols.rounded.Schedule
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.rounded.VerifiedUser
import tachiyomi.domain.manga.model.MangaCover
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val UNIFIED_COMMENTS_PAGE_SIZE = 20

private val MslProfileCoverShape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)

@Composable
fun MslSelfProfileTabContent() {
    val context = LocalContext.current
    val tabNavigator = LocalTabNavigator.current
    val navigator = LocalNavigator.currentOrThrow
    val userId = MslSupabase.uid(context)
    if (userId.isBlank()) {
        MslLoginRequiredProfile {
            MslAuth.startGoogle(context, false)
        }
    } else {
        MslUnifiedProfileContent(
            userId = userId,
            onOpenList = { kind -> navigator.push(MslSocialListScreen(userId, kind)) },
            onBack = { tabNavigator.current = HomeDashboardTab },
            onOpenHistory = { tabNavigator.current = HistoryTab },
            onOpenMore = { tabNavigator.current = MoreTab },
        )
    }
}

@Composable
private fun MslLoginRequiredProfile(onLogin: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(MslDesignTokens.background).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("حسابي", color = MslDesignTokens.textPrimary, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(
            "سجّل الدخول بحساب Google للمتابعة إلى ملفك الشخصي وإحصاءاتك ومكتبتك الخاصة.",
            color = MslDesignTokens.textSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onLogin) { Text("تسجيل الدخول للمتابعة") }
    }
}

@Composable
internal fun MslUnifiedProfileContent(
    userId: String,
    onOpenList: (MslFollowGraph.ListKind) -> Unit,
    onBack: () -> Unit,
    onOpenHistory: (() -> Unit)? = null,
    onOpenMore: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val localStatsViewModel = metroViewModel<StatsViewModel>()
    val localStats by localStatsViewModel.state.collectAsState()
    val historyViewModel = metroViewModel<HistoryViewModel>()
    val historyState by historyViewModel.state.collectAsState()
    var novelHistory by remember(userId) { mutableStateOf<List<NovelHistoryEntry>>(emptyList()) }
    var profile by remember(userId) { mutableStateOf<MslFollowGraph.Profile?>(null) }
    var mangaFavorites by remember(userId) { mutableStateOf<Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?>(null) }
    var novelFavorites by remember(userId) { mutableStateOf<Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?>(null) }
    var readingStats by remember(userId) { mutableStateOf<Pair<Boolean, MslFollowGraph.ReadingStats?>?>(null) }
    var publicComments by remember(userId) { mutableStateOf<Pair<Boolean, List<MslFollowGraph.PublicComment>>?>(null) }
    var loading by remember(userId) { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var selectedTab by remember(userId) { mutableIntStateOf(0) }
    var revealedSpoilers by remember(userId) { mutableStateOf(emptySet<String>()) }
    var commentsLoadingMore by remember { mutableStateOf(false) }
    var commentsLoadFailed by remember { mutableStateOf(false) }
    var hasMoreComments by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var editDialog by remember { mutableStateOf(false) }
    var accountDialog by remember { mutableStateOf(false) }
    var readerSettingsDialog by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var adminRole by remember(userId) { mutableStateOf<String?>(null) }
    val currentUserId = MslSupabase.uid(context)
    val isMe = currentUserId.isNotBlank() && userId == currentUserId
    val socialRevision by MslFollowGraph.revision.collectAsState()

    LaunchedEffect(userId, refresh, socialRevision) {
        loading = true
        val user = withContext(Dispatchers.IO) {
            val social = MslFollowGraph.profile(context, userId)
            val cloud = if (isMe) MslCloudSync.profile(context) else null
            val base = social ?: if (isMe) {
                MslFollowGraph.Profile(
                    userId = userId,
                    displayName = null,
                    avatarData = null,
                    coverData = null,
                    level = null,
                    rank = null,
                    followerCount = null,
                    followingCount = null,
                    isFollowing = false,
                    isPrivate = false,
                    joinedAt = null,
                    equippedFrameId = null,
                )
            } else {
                null
            }
            base?.copy(
                displayName = base.displayName?.takeIf { it.isNotBlank() && it != "قارئ السلايم" }
                    ?: cloud?.name?.takeIf { it.isNotBlank() && it != "قارئ السلايم" },
                avatarData = base.avatarData ?: cloud?.avatar,
                coverData = base.coverData ?: cloud?.cover,
                level = base.level ?: cloud?.level,
                rank = base.rank ?: cloud?.rank,
            )
        }
        profile = user
        if (user != null) {
            val content = withContext(Dispatchers.IO) {
                listOf(
                    MslFollowGraph.favorites(context, userId, "manga"),
                    MslFollowGraph.favorites(context, userId, "novel"),
                    MslFollowGraph.readingStats(context, userId),
                    MslFollowGraph.comments(context, userId, limit = UNIFIED_COMMENTS_PAGE_SIZE),
                )
            }
            @Suppress("UNCHECKED_CAST")
            mangaFavorites = content[0] as Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?
            @Suppress("UNCHECKED_CAST")
            novelFavorites = content[1] as Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?
            @Suppress("UNCHECKED_CAST")
            readingStats = content[2] as Pair<Boolean, MslFollowGraph.ReadingStats?>?
            @Suppress("UNCHECKED_CAST")
            val firstPage = content[3] as Pair<Boolean, List<MslFollowGraph.PublicComment>>?
            publicComments = firstPage
            hasMoreComments = firstPage?.second?.size == UNIFIED_COMMENTS_PAGE_SIZE
            commentsLoadFailed = firstPage == null
        }
        loading = false
    }
    LaunchedEffect(userId) {
        novelHistory = withContext(Dispatchers.IO) { NovelHistoryStore(context).all() }
    }
    LaunchedEffect(isMe) {
        if (isMe) adminRole = withContext(Dispatchers.IO) { MslAdmin.role(context) }
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && isMe) {
            scope.launch {
                saving = true
                val result = withContext(Dispatchers.IO) { updateProfileImage(context, uri, "msl_avatar.img", true, profile) }
                saving = false
                if (result.saved) refresh++ else Toast.makeText(context, result.message ?: "تعذّر حفظ الصورة الشخصية.", Toast.LENGTH_LONG).show()
            }
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && isMe) {
            scope.launch {
                saving = true
                val result = withContext(Dispatchers.IO) { updateProfileImage(context, uri, "msl_cover.img", false, profile) }
                saving = false
                if (result.saved) refresh++ else Toast.makeText(context, result.message ?: "تعذّر حفظ الغلاف.", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun loadMoreComments() {
        val current = publicComments ?: return
        if (commentsLoadingMore || !hasMoreComments) return
        commentsLoadingMore = true
        commentsLoadFailed = false
        scope.launch {
            val next = withContext(Dispatchers.IO) {
                MslFollowGraph.comments(context, userId, offset = current.second.size, limit = UNIFIED_COMMENTS_PAGE_SIZE)
            }
            if (next == null) {
                commentsLoadFailed = true
            } else {
                val ids = current.second.mapTo(mutableSetOf()) { it.id }
                publicComments = next.first to (current.second + next.second.filter { ids.add(it.id) })
                hasMoreComments = next.second.size == UNIFIED_COMMENTS_PAGE_SIZE
            }
            commentsLoadingMore = false
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = Modifier.fillMaxSize().background(MslDesignTokens.background),
        ) {
            if (loading && profile == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = MslDesignTokens.accentBright) }
                return@CompositionLocalProvider
            }
            val user = profile
            if (user == null) {
                Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("تعذّر تحميل الملف الشخصي. تحقق من اتصالك ثم أعد المحاولة.", color = MslDesignTokens.textSecondary, textAlign = TextAlign.Center)
                    Button(onClick = { refresh++ }, modifier = Modifier.padding(top = 12.dp)) { Text("إعادة المحاولة") }
                }
                return@CompositionLocalProvider
            }

            val ownStats = localStats as? StatsScreenState.Success
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "مساحتك الشخصية",
                        color = MslDesignTokens.accentBright,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                    )
                    Text(
                        "الملف الشخصي",
                        color = MslDesignTokens.textPrimary,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "إنجازاتك، قراءاتك، ومكانتك في مجتمع القرّاء.",
                        color = MslDesignTokens.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                Box(Modifier.fillMaxWidth().height(226.dp)) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(170.dp).clip(MslProfileCoverShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF14242D), Color(0xFF2D4A42), Color(0xFF52652D)),
                                ),
                            ),
                    ) {
                            Box(
                                Modifier.size(220.dp).offset(x = (-54).dp, y = (-96).dp)
                                    .background(MslDesignTokens.accent.copy(alpha = 0.13f), CircleShape),
                            )
                            Box(
                                Modifier.align(Alignment.Center).offset(x = (-22).dp, y = (-12).dp)
                                    .width(330.dp).height(112.dp).rotate(-22f)
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                            )
                            Box(
                                Modifier.align(Alignment.Center).offset(x = 12.dp, y = 2.dp)
                                    .width(282.dp).height(88.dp).rotate(24f)
                                    .border(1.dp, MslDesignTokens.accent.copy(alpha = 0.20f), CircleShape),
                            )
                        user.coverData?.takeIf(String::isNotBlank)?.let { cover ->
                            MslSocialImage(cover, Modifier.fillMaxSize().clip(MslProfileCoverShape))
                        }
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    listOf(Color(0x220A1116), Color(0x5510191E), MslDesignTokens.background.copy(alpha = 0.88f)),
                                ),
                            ),
                        )
                        Column(
                            Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 22.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "MANHWA SLIME",
                                color = Color.White.copy(alpha = 0.82f),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp,
                            )
                            Text(
                                "READ. EXPLORE. REPEAT.",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.8.sp,
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xB819252D),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(42.dp)) {
                                        Icon(MaterialSymbols.Rounded.MoreVert, contentDescription = "المزيد", tint = Color.White)
                                    }
                                    if (isMe) {
                                        IconButton(onClick = { coverPicker.launch("image/*") }, modifier = Modifier.size(42.dp)) {
                                            Icon(MaterialSymbols.Rounded.Edit, contentDescription = "تغيير الغلاف", tint = Color.White)
                                        }
                                    }
                                }
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                if (isMe) {
                                    DropdownMenuItem(
                                        text = { Text("إدارة الحساب") },
                                        onClick = { menuExpanded = false; accountDialog = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("إعدادات القارئ") },
                                        onClick = { menuExpanded = false; readerSettingsDialog = true },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("سجل القراءة") },
                                    onClick = { menuExpanded = false; onOpenHistory?.invoke() },
                                )
                                DropdownMenuItem(
                                    text = { Text("إعدادات التطبيق") },
                                    onClick = { menuExpanded = false; onOpenMore?.invoke() },
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xB819252D),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                        ) {
                            IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                                Icon(MaterialSymbols.AutoMirroredRounded.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                            }
                        }
                    }
                    Box(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 2.dp)
                            .size(108.dp).clip(RoundedCornerShape(30.dp))
                            .background(MslDesignTokens.surface)
                            .border(2.dp, MslDesignTokens.accentBright, RoundedCornerShape(30.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        MslSocialAvatar(
                            user.avatarData,
                            user.displayName.orEmpty(),
                            96.dp,
                            user.equippedFrameId,
                            avatarShape = RoundedCornerShape(24.dp),
                        )
                        if (isMe) {
                            Surface(
                                modifier = Modifier.align(Alignment.BottomStart).offset(x = 5.dp, y = 4.dp),
                                shape = CircleShape,
                                color = MslDesignTokens.accentBright,
                                border = BorderStroke(2.dp, MslDesignTokens.surface),
                            ) {
                                IconButton(onClick = { avatarPicker.launch("image/*") }, modifier = Modifier.size(32.dp)) {
                                    Icon(MaterialSymbols.Rounded.Edit, contentDescription = "تغيير الصورة الشخصية", tint = MslDesignTokens.background)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                    val displayName = user.displayName?.takeIf(String::isNotBlank)
                    if (displayName != null) {
                        Text(displayName, color = MslDesignTokens.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    } else if (isMe) {
                        Text(
                            "أضف اسمك إلى ملفك الشخصي",
                            color = MslDesignTokens.accentBright,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { editName = ""; editDialog = true },
                        )
                    }
                    val rankLine = listOfNotNull(user.level?.let { "المستوى $it" }, user.rank?.let { "الرتبة $it" }).joinToString("  •  ")
                    if (!user.isPrivate && rankLine.isNotBlank()) Text(rankLine, color = MslDesignTokens.accentBright, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    user.joinedAt?.takeIf(String::isNotBlank)?.let { Text("تاريخ الانضمام ${it.take(10)}", color = MslDesignTokens.textMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp)) }
                    if (user.isPrivate) Text("بعض بيانات هذا الحساب خاصة.", color = MslDesignTokens.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    Spacer(Modifier.width(112.dp))
                }
                when {
                    isMe && ownStats != null -> Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        MslProfileStat("الفصول", ownStats.chapters.readChapterCount.toString(), MaterialSymbols.AutoMirroredRounded.ChromeReaderMode, Modifier.weight(1f))
                        MslProfileStat("المكتبة", ownStats.overview.libraryMangaCount.toString(), MaterialSymbols.Rounded.CollectionsBookmark, Modifier.weight(1f))
                        MslProfileStat("ساعات", "${ownStats.overview.totalReadDuration / 3_600_000}", MaterialSymbols.Rounded.Schedule, Modifier.weight(1f))
                        MslProfileStat("المستوى", (user.level ?: 1).toString(), MaterialSymbols.Rounded.RocketLaunch, Modifier.weight(1f))
                    }
                    !user.isPrivate && readingStats?.first == true && readingStats?.second != null -> readingStats?.second?.let { stats ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MslProfileStat("العناوين", stats.titlesViewed.toString(), MaterialSymbols.AutoMirroredRounded.ChromeReaderMode, Modifier.weight(1f))
                            MslProfileStat("أيام النشاط", stats.activeDays.toString(), MaterialSymbols.Rounded.Schedule, Modifier.weight(1f))
                            MslProfileStat("التقييمات", stats.ratingsCount.toString(), MaterialSymbols.Rounded.NewReleases, Modifier.weight(1f))
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        user.followerCount?.let { value ->
                            MslSocialCount(value, "المتابعون", Modifier.weight(1f)) {
                                onOpenList(MslFollowGraph.ListKind.FOLLOWERS)
                            }
                        }
                        user.followingCount?.let { value ->
                            MslSocialCount(value, "أتابعهم", Modifier.weight(1f)) {
                                onOpenList(MslFollowGraph.ListKind.FOLLOWING)
                            }
                        }
                    }
                    if (isMe) {
                        Button(
                            onClick = { editName = user.displayName.orEmpty(); editDialog = true },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            enabled = !saving,
                        ) {
                            Text(if (saving) "جارٍ الحفظ…" else "تعديل الملف")
                        }
                    } else {
                        Button(
                            onClick = {
                                if (MslSupabase.uid(context).isBlank()) {
                                    MslAuth.startGoogle(context, false)
                                } else {
                                    scope.launch {
                                        val error = withContext(Dispatchers.IO) {
                                            if (user.isFollowing) MslFollowGraph.unfollow(context, userId) else MslFollowGraph.follow(context, userId)
                                        }
                                        if (error == null) refresh++ else Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text(if (user.isFollowing) "إلغاء المتابعة" else "متابعة")
                        }
                    }
                }
                if (isMe) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            MslProfileShortcut(
                                title = "متجر الملف",
                                subtitle = "إطارات وعناصر",
                                icon = MaterialSymbols.Rounded.Palette,
                                modifier = Modifier.weight(1f),
                            ) { navigator.push(MslShopScreen()) }
                            MslProfileShortcut(
                                title = "الإنجازات",
                                subtitle = "شارات وتقدمك",
                                icon = MaterialSymbols.Rounded.VerifiedUser,
                                modifier = Modifier.weight(1f),
                            ) { navigator.push(MslAchievementsScreen()) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            MslProfileShortcut(
                                title = "عضوية VIP",
                                subtitle = "مزايا الحساب",
                                icon = MaterialSymbols.Rounded.RocketLaunch,
                                modifier = Modifier.weight(1f),
                            ) { navigator.push(MslVipScreen()) }
                            MslProfileShortcut(
                                title = "اكتشف القراء",
                                subtitle = "اعثر على مستخدمين",
                                icon = MaterialSymbols.Rounded.Search,
                                modifier = Modifier.weight(1f),
                            ) { navigator.push(MslUserSearchScreen()) }
                        }
                    }
                }

                if (isMe) {
                    MslProfileRecentReadingSection(
                        history = historyState.list.orEmpty(),
                        novels = novelHistory,
                        onOpenHistory = onOpenHistory,
                    )
                }

                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MslDesignTokens.surface,
                    border = BorderStroke(1.dp, MslDesignTokens.border),
                ) {
                    TabRow(selectedTabIndex = selectedTab, containerColor = MslDesignTokens.surface, contentColor = MslDesignTokens.accentBright) {
                        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("المكتبة") })
                        Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("التعليقات") })
                        Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("الإحصاءات") })
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (selectedTab) {
                        0 -> {
                            ProfileFavoriteSection("مانهوا مفضلة", mangaFavorites)
                            ProfileFavoriteSection("روايات مفضلة", novelFavorites)
                        }
                        1 -> {
                            Text("تعليقات عامة", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            when {
                                publicComments == null && !commentsLoadFailed -> CircularProgressIndicator(color = MslDesignTokens.accentBright)
                                commentsLoadFailed && publicComments == null -> {
                                    Text("تعذّر تحميل التعليقات. تحقق من الاتصال.", color = MslDesignTokens.textSecondary)
                                    Button(onClick = { refresh++ }) { Text("إعادة المحاولة") }
                                }
                                publicComments?.second.isNullOrEmpty() -> Text("لا توجد تعليقات عامة لعرضها.", color = MslDesignTokens.textSecondary)
                                else -> publicComments?.second.orEmpty().forEach { comment ->
                                    Surface(shape = MslDesignTokens.compactCardShape, color = MslDesignTokens.surface, border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                comment.titleKey.takeIf(String::isNotBlank)?.let { title ->
                                                    Text(title, modifier = Modifier.weight(1f), color = MslDesignTokens.accentBright, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                }
                                                Text(comment.createdAt.take(10), color = MslDesignTokens.textMuted, fontSize = 10.sp)
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            if (comment.isSpoiler && comment.id !in revealedSpoilers) {
                                                Text("محتوى حارق — اضغط للعرض", color = MslDesignTokens.warning, modifier = Modifier.clickable { revealedSpoilers = revealedSpoilers + comment.id })
                                            } else if (comment.body.isNotBlank()) {
                                                Text(comment.body, color = MslDesignTokens.textPrimary)
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text("إعجاب ${comment.likes} • عدم إعجاب ${comment.dislikes}", color = MslDesignTokens.textMuted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            if (hasMoreComments || commentsLoadFailed) {
                                Button(onClick = { loadMoreComments() }, enabled = !commentsLoadingMore) {
                                    if (commentsLoadingMore) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("تحميل المزيد")
                                }
                            }
                        }
                        else -> {
                            if (isMe && ownStats != null) {
                                val stats = ownStats
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MslProfileStat("الفصول", stats.chapters.readChapterCount.toString(), MaterialSymbols.AutoMirroredRounded.ChromeReaderMode, Modifier.weight(1f))
                                    MslProfileStat("ساعات القراءة", "${stats.overview.totalReadDuration / 3_600_000}", MaterialSymbols.Rounded.Schedule, Modifier.weight(1f))
                                }
                                Surface(shape = MslDesignTokens.cardShape, color = MslDesignTokens.surface) {
                                    Column(Modifier.fillMaxWidth().padding(16.dp)) { RankSection(stats.chapters) }
                                }
                            } else {
                                when {
                                    readingStats == null -> CircularProgressIndicator(color = MslDesignTokens.accentBright)
                                    readingStats?.first == false -> Text("إحصاءات القراءة خاصة.", color = MslDesignTokens.textSecondary)
                                    readingStats?.second == null -> Text("لا تتوفر إحصاءات عامة.", color = MslDesignTokens.textSecondary)
                                    else -> readingStats?.second?.let { stats ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            MslProfileStat("العناوين", stats.titlesViewed.toString(), MaterialSymbols.AutoMirroredRounded.ChromeReaderMode, Modifier.weight(1f))
                                            MslProfileStat("أيام النشاط", stats.activeDays.toString(), MaterialSymbols.Rounded.Schedule, Modifier.weight(1f))
                                            MslProfileStat("التقييمات", stats.ratingsCount.toString(), MaterialSymbols.Rounded.NewReleases, Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (isMe) {
                    Column(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("الحساب والإعدادات", color = MslDesignTokens.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("إدارة تجربتك داخل التطبيق", color = MslDesignTokens.textMuted, fontSize = 11.sp)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MslDesignTokens.cardShape,
                            color = MslDesignTokens.surface,
                            border = BorderStroke(1.dp, MslDesignTokens.border),
                        ) {
                            Column {
                                MslProfileSettingRow("الحساب", "بيانات الحساب والمزامنة", MaterialSymbols.Rounded.VerifiedUser) { accountDialog = true }
                                MslProfileSettingDivider()
                                MslProfileSettingRow("إعدادات القارئ", "طريقة العرض وتجربة القراءة", MaterialSymbols.Rounded.Palette) { readerSettingsDialog = true }
                                MslProfileSettingDivider()
                                MslProfileSettingRow("سجل القراءة", "المانهوا والروايات التي قرأتها", MaterialSymbols.Rounded.Schedule) { onOpenHistory?.invoke() }
                                MslProfileSettingDivider()
                                MslProfileSettingRow("إعدادات التطبيق", "التفضيلات والخيارات العامة", MaterialSymbols.Rounded.MoreVert) { onOpenMore?.invoke() }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editDialog) {
        AlertDialog(
            onDismissRequest = { if (!saving) editDialog = false },
            title = { Text("تعديل الملف الشخصي") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = editName, onValueChange = { editName = it.take(80) }, singleLine = true, label = { Text("الاسم الظاهر") })
                    TextButton(onClick = { avatarPicker.launch("image/*") }) { Text("تغيير الصورة الشخصية") }
                    TextButton(onClick = { coverPicker.launch("image/*") }) { Text("تغيير الغلاف") }
                }
            },
            confirmButton = {
                TextButton(enabled = !saving && editName.isNotBlank(), onClick = {
                    scope.launch {
                        saving = true
                        val result = withContext(Dispatchers.IO) { updateProfileName(context, editName.trim(), profile) }
                        saving = false
                        if (result.saved) { editDialog = false; refresh++ } else Toast.makeText(context, result.message ?: "تعذّر حفظ الملف.", Toast.LENGTH_LONG).show()
                    }
                }) { Text(if (saving) "جارٍ الحفظ…" else "حفظ") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { editDialog = false }) { Text("إلغاء") } },
        )
    }
    if (accountDialog) {
        AlertDialog(
            onDismissRequest = { accountDialog = false },
            title = { Text("إدارة الحساب") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { MslAccountCard() } },
            confirmButton = { TextButton(onClick = { accountDialog = false }) { Text("إغلاق") } },
        )
    }
    if (readerSettingsDialog) {
        AlertDialog(
            onDismissRequest = { readerSettingsDialog = false },
            title = { Text("إعدادات القارئ") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { MslReaderSettingsCard() } },
            confirmButton = { TextButton(onClick = { readerSettingsDialog = false }) { Text("إغلاق") } },
        )
    }
}

@Composable
private fun ProfileFavoriteSection(
    title: String,
    result: Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        when {
            result == null -> Text("تعذّر تحميل القائمة.", color = MslDesignTokens.textSecondary)
            !result.first -> Surface(Modifier.fillMaxWidth(), shape = MslDesignTokens.compactCardShape, color = MslDesignTokens.surface) {
                Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("محتوى خاص", color = MslDesignTokens.accentBright, fontWeight = FontWeight.Bold)
                    Text("هذه القائمة خاصة.", color = MslDesignTokens.textSecondary, textAlign = TextAlign.Center)
                }
            }
            result.second.isEmpty() -> Text("لا توجد عناصر محفوظة.", color = MslDesignTokens.textSecondary)
            else -> result.second.forEach { item ->
                Surface(shape = MslDesignTokens.compactCardShape, color = MslDesignTokens.surface, border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border)) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        item.cover?.takeIf(String::isNotBlank)?.let { MslSocialImage(it, Modifier.width(54.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp))) }
                        item.title.takeIf(String::isNotBlank)?.let { title ->
                            Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MslProfileStat(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier,
        shape = MslDesignTokens.compactCardShape,
        color = MslDesignTokens.surfaceRaised,
        border = BorderStroke(1.dp, MslDesignTokens.border),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(17.dp))
            Text(value, color = MslDesignTokens.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, color = MslDesignTokens.textSecondary, fontSize = 9.sp, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

private data class MslProfileRecentRead(
    val title: String,
    val subtitle: String,
    val readAt: Long,
    val mangaCover: MangaCover? = null,
    val novelCover: String? = null,
)

@Composable
private fun MslProfileRecentReadingSection(
    history: List<HistoryUiModel>,
    novels: List<NovelHistoryEntry>,
    onOpenHistory: (() -> Unit)?,
) {
    val recentItems = remember(history, novels) {
        val mangaItems = history.mapNotNull { model ->
            val item = (model as? HistoryUiModel.Item)?.item ?: return@mapNotNull null
            MslProfileRecentRead(
                title = item.title,
                subtitle = if (item.chapterNumber >= 0) "فصل ${item.chapterNumber}" else "آخر قراءة",
                readAt = item.readAt?.time ?: 0L,
                mangaCover = item.coverData,
            )
        }
        val novelItems = novels.map { entry ->
            MslProfileRecentRead(
                title = entry.novelTitle,
                subtitle = "رواية • ${entry.chapterName}",
                readAt = entry.readAt,
                novelCover = entry.cover,
            )
        }
        (mangaItems + novelItems)
            .filter { it.readAt > 0L && it.title.isNotBlank() }
            .sortedByDescending { it.readAt }
            .take(3)
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("متابعة القراءة", color = MslDesignTokens.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("آخر ما قرأت", color = MslDesignTokens.textMuted, fontSize = 11.sp)
            }
            TextButton(onClick = { onOpenHistory?.invoke() }, enabled = onOpenHistory != null) {
                Text("عرض السجل", color = MslDesignTokens.accentBright, fontSize = 11.sp)
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MslDesignTokens.cardShape,
            color = MslDesignTokens.surface,
            border = BorderStroke(1.dp, MslDesignTokens.border),
        ) {
            if (recentItems.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text("لا يوجد سجل قراءة بعد", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold)
                    Text("ستظهر هنا آخر المانهوا والروايات التي تتابعها.", color = MslDesignTokens.textMuted, fontSize = 11.sp, textAlign = TextAlign.Center)
                }
            } else {
                Column {
                    recentItems.forEachIndexed { index, item ->
                        if (index > 0) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(MslDesignTokens.border))
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = onOpenHistory != null) { onOpenHistory?.invoke() }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                        ) {
                            when {
                                item.mangaCover != null -> eu.kanade.presentation.manga.components.MangaCover.Book(
                                    modifier = Modifier.size(width = 48.dp, height = 66.dp),
                                    data = item.mangaCover,
                                    onClick = { onOpenHistory?.invoke() },
                                )
                                !item.novelCover.isNullOrBlank() -> MslSocialImage(
                                    item.novelCover,
                                    Modifier.size(width = 48.dp, height = 66.dp).clip(RoundedCornerShape(8.dp)),
                                )
                                else -> Box(
                                    Modifier.size(width = 48.dp, height = 66.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MslDesignTokens.surfaceHighest),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("قراءة", color = MslDesignTokens.accentBright, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(item.title, color = MslDesignTokens.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                                Text(item.subtitle, color = MslDesignTokens.accentBright, fontSize = 11.sp, maxLines = 1)
                                Text(
                                    SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()).format(Date(item.readAt)),
                                    color = MslDesignTokens.textMuted,
                                    fontSize = 10.sp,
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
private fun MslProfileShortcut(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(17.dp),
        color = MslDesignTokens.surfaceRaised,
        border = BorderStroke(1.dp, MslDesignTokens.border),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MslDesignTokens.accentBright.copy(alpha = 0.12f),
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                Text(subtitle, color = MslDesignTokens.textMuted, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MslProfileSettingRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = RoundedCornerShape(11.dp),
            color = MslDesignTokens.accentBright.copy(alpha = 0.12f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(19.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            Text(subtitle, color = MslDesignTokens.textMuted, fontSize = 10.sp)
        }
        Icon(MaterialSymbols.AutoMirroredRounded.ArrowBack, contentDescription = null, tint = MslDesignTokens.textMuted, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun MslProfileSettingDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 13.dp).height(1.dp).background(MslDesignTokens.border.copy(alpha = 0.75f)))
}

private fun updateProfileName(context: Context, name: String, fallback: MslFollowGraph.Profile?): MslCloudSync.ProfileSaveResult {
    val cleanedName = name.trim()
    if (cleanedName.isBlank()) return MslCloudSync.ProfileSaveResult(false, "اكتب اسمًا ظاهرًا صالحًا قبل الحفظ.")
    val remote = MslCloudSync.profile(context)
    val avatar = remote?.avatar ?: fallback?.avatarData ?: MslCloudSync.imageData(context, "msl_avatar.img")
    val cover = remote?.cover ?: fallback?.coverData ?: MslCloudSync.imageData(context, "msl_cover.img")
    val result = MslCloudSync.saveProfileDetailed(
        context,
        cleanedName,
        avatar,
        cover,
    )
    if (result.saved) {
        // The comments composer and other local UI read this cached name instead of querying Supabase.
        MslCloudSync.cacheProfileName(context, cleanedName)
    }
    return result
}

private const val MAX_PROFILE_IMAGE_BYTES = 12L * 1024L * 1024L

private fun updateProfileImage(
    context: Context,
    uri: Uri,
    fileName: String,
    isAvatar: Boolean,
    fallback: MslFollowGraph.Profile?,
): MslCloudSync.ProfileSaveResult {
    val pendingFileName = "$fileName.pending"
    val pendingFile = File(context.filesDir, pendingFileName)
    pendingFile.delete()

    // Stage the chosen image separately. Do not replace the currently displayed local image
    // until Supabase confirms that the new profile payload has been saved.
    try {
        val input = context.contentResolver.openInputStream(uri)
            ?: return MslCloudSync.ProfileSaveResult(false, "تعذّرت قراءة الصورة المحددة من الجهاز.")
        input.use { source ->
            pendingFile.outputStream().use { target ->
                val buffer = ByteArray(16 * 1024)
                var totalBytes = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    totalBytes += count
                    if (totalBytes > MAX_PROFILE_IMAGE_BYTES) {
                        throw IllegalArgumentException("PROFILE_IMAGE_TOO_LARGE")
                    }
                    target.write(buffer, 0, count)
                }
            }
        }
    } catch (failure: Exception) {
        pendingFile.delete()
        val message = if (failure.message == "PROFILE_IMAGE_TOO_LARGE") {
            "حجم الصورة يتجاوز 12 ميغابايت. اختر صورة أصغر."
        } else {
            "تعذّر الوصول إلى الصورة المحددة. اخترها مرة أخرى."
        }
        return MslCloudSync.ProfileSaveResult(false, message)
    }

    val imageData = MslCloudSync.imageData(context, pendingFileName)
    if (imageData.isNullOrBlank()) {
        pendingFile.delete()
        return MslCloudSync.ProfileSaveResult(false, "تعذّر قراءة الصورة أو ضغطها. جرّب صورة بصيغة JPG أو PNG.")
    }

    val remote = MslCloudSync.profile(context)
    val name = remote?.name?.takeIf(String::isNotBlank)
        ?: fallback?.displayName?.takeIf(String::isNotBlank)
        ?: context.getSharedPreferences("msl_profile", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
        ?: context.getSharedPreferences("msl_auth", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
        ?: "قارئ السلايم"

    val avatar = if (isAvatar) imageData else remote?.avatar ?: fallback?.avatarData ?: MslCloudSync.imageData(context, "msl_avatar.img")
    val cover = if (isAvatar) remote?.cover ?: fallback?.coverData ?: MslCloudSync.imageData(context, "msl_cover.img") else imageData
    val level = remote?.level ?: fallback?.level ?: 1
    val rank = remote?.rank ?: fallback?.rank ?: "F"
    val rankXp = remote?.rankXp ?: 0
    val result = MslCloudSync.saveProfileDetailed(
        context,
        name,
        avatar,
        cover,
    )
    if (result.saved) {
        MslCloudSync.applyProfile(
            context,
            MslCloudSync.Profile(
                name = name,
                avatar = avatar,
                cover = cover,
                level = level.coerceAtLeast(1),
                rank = rank,
                rankXp = rankXp,
            ),
        )
    }
    pendingFile.delete()
    return result
}
