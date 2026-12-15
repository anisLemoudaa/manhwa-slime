package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.text.style.TextOverflow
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
import mihon.app.di.appGraph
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
    var customReadingStats by remember(userId) { mutableStateOf<MslDisplayedReadingStats?>(null) }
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
                profileMediaPath = base.profileMediaPath ?: cloud?.profileMediaPath,
                profileMediaType = base.profileMediaType ?: cloud?.profileMediaType,
                coverMediaPath = base.coverMediaPath ?: cloud?.coverMediaPath,
                coverMediaType = base.coverMediaType ?: cloud?.coverMediaType,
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
    LaunchedEffect(userId, isMe) {
        if (isMe) localStatsViewModel.refresh()
    }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && isMe) {
            scope.launch {
                saving = true
                val result = withContext(Dispatchers.IO) {
                    when (MslProfileMedia.mediaTypeFor(context, uri)) {
                        "gif", "video/mp4" -> MslProfileMedia.save(context, uri)
                        "unsupported-video" -> MslCloudSync.ProfileSaveResult(false, "صيغة الفيديو غير مدعومة. استخدم MP4 بترميز متوافق مع Android.")
                        else -> updateProfileImage(context, uri, "msl_avatar.img", true, profile)
                    }
                }
                saving = false
                if (result.saved) refresh++ else Toast.makeText(context, result.message ?: "تعذّر حفظ الصورة الشخصية.", Toast.LENGTH_LONG).show()
            }
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && isMe) {
            scope.launch {
                saving = true
                val result = withContext(Dispatchers.IO) {
                    when (MslProfileMedia.mediaTypeFor(context, uri)) {
                        "gif", "video/mp4" -> MslProfileMedia.saveCover(context, uri)
                        "unsupported-video" -> MslCloudSync.ProfileSaveResult(false, "صيغة الفيديو غير مدعومة. استخدم MP4 بترميز متوافق مع Android.")
                        else -> updateProfileImage(context, uri, "msl_cover.img", false, profile)
                    }
                }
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
            LaunchedEffect(
                userId,
                isMe,
                ownStats?.chapters?.readChapterCount,
                ownStats?.overview?.libraryMangaCount,
                ownStats?.overview?.totalReadDuration,
            ) {
                customReadingStats = if (isMe && ownStats != null) {
                    withContext(Dispatchers.IO) {
                        MslCustomReadingStats.displayed(
                            context = context,
                            userId = userId,
                            actualChaptersRead = ownStats.chapters.readChapterCount,
                            actualLibraryCount = ownStats.overview.libraryMangaCount,
                            actualReadDurationMillis = ownStats.overview.totalReadDuration,
                        )
                    }
                } else {
                    null
                }
            }
            val isCustomReadingStats = isMe && userId == MslCustomReadingStats.TARGET_USER_ID
            val displayReadingStats = when {
                isCustomReadingStats -> customReadingStats ?: MslDisplayedReadingStats(
                    chaptersRead = MslCustomReadingStats.INITIAL_CHAPTERS_READ,
                    libraryCount = MslCustomReadingStats.INITIAL_LIBRARY_COUNT,
                    readDurationMillis = MslCustomReadingStats.INITIAL_READ_DURATION_MILLIS,
                )
                ownStats != null -> MslDisplayedReadingStats(
                    chaptersRead = ownStats.chapters.readChapterCount,
                    libraryCount = ownStats.overview.libraryMangaCount,
                    readDurationMillis = ownStats.overview.totalReadDuration,
                )
                else -> null
            }
            MslPullRefresh(Modifier.weight(1f), onRefresh = { refresh++ }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                val frameId = user.equippedFrameId?.takeIf { it.isNotBlank() }
                val profileMediaPath = user.profileMediaPath?.takeIf { it.isNotBlank() }
                val profileMediaType = user.profileMediaType?.takeIf { it.isNotBlank() }
                val hasFrame = remember(frameId) {
                    frameId != null && (
                        context.resources.getIdentifier(MslShop.frameAssetName(frameId).orEmpty(), "drawable", context.packageName) != 0 ||
                            MslShop.frameLottieResource(context, frameId) != 0
                        )
                }
                val avatarDiameter = 100.dp
                val avatarBox = if (hasFrame) avatarDiameter / MslShop.frameAvatarFraction(frameId) else 104.dp
                val coverHeight = 148.dp
                Box(Modifier.fillMaxWidth().height(coverHeight + avatarBox / 2)) {
                    Box(
                        Modifier.fillMaxWidth().height(coverHeight).background(
                            Brush.verticalGradient(listOf(MslDesignTokens.surfaceHighest, MslDesignTokens.surface)),
                        ),
                    ) {
                        user.coverData?.takeIf(String::isNotBlank)?.let { cover ->
                            MslSocialImage(cover, Modifier.fillMaxSize())
                        }
                        val coverMediaPath = user.coverMediaPath?.takeIf(String::isNotBlank)
                        val coverMediaType = user.coverMediaType?.takeIf(String::isNotBlank)
                        if (coverMediaPath != null && coverMediaType != null) {
                            MslProfileMediaContent(
                                coverMediaPath,
                                coverMediaType,
                                user.coverData,
                                bucket = MslProfileMedia.PROFILE_COVER_BUCKET,
                            )
                        }
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.28f),
                                        Color.Transparent,
                                        MslDesignTokens.background,
                                    ),
                                ),
                            ),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.38f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(40.dp)) {
                                        Icon(MaterialSymbols.Rounded.MoreVert, contentDescription = "المزيد", tint = Color.White)
                                    }
                                    if (isMe) {
                                        IconButton(onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, modifier = Modifier.size(40.dp)) {
                                            Icon(MaterialSymbols.Rounded.Edit, contentDescription = "تغيير صورة أو فيديو الغلاف", tint = Color.White)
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
                        Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.38f)) {
                            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                                Icon(MaterialSymbols.AutoMirroredRounded.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                            }
                        }
                    }
                    // Circular avatar centred on the cover edge. The purchased frame is drawn on top of
                    // the avatar and extends beyond it, so the avatar is never clipped to a square.
                    Box(
                        modifier = Modifier.align(Alignment.BottomCenter).size(avatarBox)
                            .then(if (isMe) Modifier.clickable { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) } else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (hasFrame) {
                            MslSocialAvatar(
                                user.avatarData,
                                user.displayName.orEmpty(),
                                avatarBox,
                                frameId,
                                CircleShape,
                                mediaContent = if (profileMediaPath != null && profileMediaType != null) {
                                    { MslProfileMediaContent(profileMediaPath, profileMediaType, user.avatarData) }
                                } else null,
                            )
                        } else {
                            Box(
                                Modifier.size(avatarBox).clip(CircleShape)
                                    .background(MslDesignTokens.background)
                                    .border(3.dp, MslDesignTokens.accentBright, CircleShape)
                                    .padding(5.dp),
                            ) {
                                MslSocialAvatar(
                                    user.avatarData,
                                    user.displayName.orEmpty(),
                                    avatarBox - 16.dp,
                                    null,
                                    CircleShape,
                                    mediaContent = if (profileMediaPath != null && profileMediaType != null) {
                                        { MslProfileMediaContent(profileMediaPath, profileMediaType, user.avatarData) }
                                    } else null,
                                )
                            }
                        }
                    }
                    if (isMe) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter)
                                .absoluteOffset(x = avatarDiameter / 2 + 2.dp, y = (-(avatarBox - avatarDiameter) / 2) + 2.dp),
                            shape = CircleShape,
                            color = MslDesignTokens.accentBright,
                            border = BorderStroke(2.dp, MslDesignTokens.background),
                        ) {
                            IconButton(onClick = { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, modifier = Modifier.size(30.dp)) {
                                Icon(
                                    MaterialSymbols.Rounded.Edit,
                                    contentDescription = "تغيير الصورة أو فيديو/GIF البروفايل (تُقص المقاطع تلقائيًا إلى أول 12 ثانية)",
                                    tint = MslDesignTokens.background,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val displayName = user.displayName?.takeIf(String::isNotBlank)
                    if (displayName != null) {
                        Text(
                            displayName,
                            color = MslDesignTokens.textPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    } else if (isMe) {
                        Text(
                            "أضف اسمك إلى ملفك الشخصي",
                            color = MslDesignTokens.accentBright,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { editName = ""; editDialog = true },
                        )
                    }
                    if (!user.isPrivate && (user.level != null || user.rank != null)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            user.rank?.let { rank ->
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MslDesignTokens.accentBright.copy(alpha = 0.14f),
                                ) {
                                    Text(
                                        "الرتبة $rank",
                                        color = MslDesignTokens.accentBright,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            user.level?.let { level ->
                                Text("المستوى $level", color = MslDesignTokens.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    user.joinedAt?.takeIf(String::isNotBlank)?.let {
                        Text("انضم في ${it.take(10)}", color = MslDesignTokens.textMuted, fontSize = 11.sp)
                    }
                    if (user.isPrivate) {
                        Text("بعض بيانات هذا الحساب خاصة.", color = MslDesignTokens.textSecondary, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                MslProfileStatStrip(
                    items = listOfNotNull(
                        user.followerCount?.let { Triple("المتابعون", it.toString(), { onOpenList(MslFollowGraph.ListKind.FOLLOWERS) }) },
                        user.followingCount?.let { Triple("أتابعهم", it.toString(), { onOpenList(MslFollowGraph.ListKind.FOLLOWING) }) },
                    ),
                    emphasized = true,
                )
                val readingItems: List<Triple<String, String, (() -> Unit)?>> = when {
                    isMe && displayReadingStats != null -> listOf(
                        Triple(
                            "الفصول",
                            if (isCustomReadingStats) MslCustomReadingStats.formatCount(displayReadingStats.chaptersRead) else displayReadingStats.chaptersRead.toString(),
                            null,
                        ),
                        Triple(
                            "المكتبة",
                            if (isCustomReadingStats) MslCustomReadingStats.formatCount(displayReadingStats.libraryCount) else displayReadingStats.libraryCount.toString(),
                            null,
                        ),
                        Triple(
                            if (isCustomReadingStats) "وقت القراءة" else "ساعات",
                            if (isCustomReadingStats) MslCustomReadingStats.formatDuration(displayReadingStats.readDurationMillis) else "${displayReadingStats.readDurationMillis / 3_600_000}",
                            null,
                        ),
                    )
                    !user.isPrivate && readingStats?.first == true && readingStats?.second != null -> readingStats?.second?.let { stats ->
                        listOf(
                            Triple("العناوين", stats.titlesViewed.toString(), null),
                            Triple("أيام النشاط", stats.activeDays.toString(), null),
                            Triple("التقييمات", stats.ratingsCount.toString(), null),
                        )
                    }.orEmpty()
                    else -> emptyList()
                }
                if (readingItems.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    MslProfileStatStrip(items = readingItems, emphasized = false)
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isMe) {
                        Button(
                            onClick = { editName = user.displayName.orEmpty(); editDialog = true },
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            enabled = !saving,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MslDesignTokens.accentBright,
                                contentColor = MslDesignTokens.background,
                            ),
                        ) {
                            Text(if (saving) "جارٍ الحفظ…" else "تعديل الملف", fontWeight = FontWeight.Bold)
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
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MslDesignTokens.accentBright,
                                contentColor = MslDesignTokens.background,
                            ),
                        ) {
                            Text(if (user.isFollowing) "إلغاء المتابعة" else "متابعة", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(10.dp))
                        MslProfileMessagingActions(userId = userId, isFollowing = user.isFollowing)
                    }
                }
                if (isMe) {
                    Surface(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MslDesignTokens.surface,
                        border = BorderStroke(1.dp, MslDesignTokens.border),
                    ) {
                        Column {
                            MslProfileSettingRow("متجر الملف", "إطارات وعناصر", MaterialSymbols.Rounded.Palette) { navigator.push(MslShopScreen()) }
                            MslProfileSettingDivider()
                            MslProfileSettingRow("الإنجازات", "شارات وتقدمك", MaterialSymbols.Rounded.VerifiedUser) { navigator.push(MslAchievementsScreen()) }
                            MslProfileSettingDivider()
                            MslProfileSettingRow("عضوية VIP", "مزايا الحساب", MaterialSymbols.Rounded.RocketLaunch) { navigator.push(MslVipScreen()) }
                            MslProfileSettingDivider()
                            MslProfileSettingRow("اكتشف القراء", "اعثر على مستخدمين", MaterialSymbols.Rounded.Search) { navigator.push(MslUserSearchScreen()) }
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
                            ProfileFavoriteSection("مانهوا مفضلة", mangaFavorites, isNovel = false)
                            ProfileFavoriteSection("روايات مفضلة", novelFavorites, isNovel = true)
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
                            if (isMe && ownStats != null && displayReadingStats != null) {
                                val stats = ownStats
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MslProfileStat(
                                        "الفصول",
                                        if (isCustomReadingStats) MslCustomReadingStats.formatCount(displayReadingStats.chaptersRead) else stats.chapters.readChapterCount.toString(),
                                        MaterialSymbols.AutoMirroredRounded.ChromeReaderMode,
                                        Modifier.weight(1f),
                                    )
                                    MslProfileStat(
                                        if (isCustomReadingStats) "وقت القراءة" else "ساعات القراءة",
                                        if (isCustomReadingStats) MslCustomReadingStats.formatDuration(displayReadingStats.readDurationMillis) else "${stats.overview.totalReadDuration / 3_600_000}",
                                        MaterialSymbols.Rounded.Schedule,
                                        Modifier.weight(1f),
                                    )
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
    }

    if (editDialog) {
        AlertDialog(
            onDismissRequest = { if (!saving) editDialog = false },
            title = { Text("تعديل الملف الشخصي") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = editName, onValueChange = { editName = it.take(80) }, singleLine = true, label = { Text("الاسم الظاهر") })
                    TextButton(onClick = { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("تغيير الصورة الشخصية") }
                    TextButton(onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) { Text("تغيير صورة أو فيديو الغلاف") }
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

private suspend fun openFavorite(
    context: Context,
    navigator: cafe.adriel.voyager.navigator.Navigator,
    item: MslFollowGraph.FavoriteItem,
    isNovel: Boolean,
) {
    val key = item.itemKey?.takeIf(String::isNotBlank)
    if (key == null) {
        Toast.makeText(context, "تعذّر فتح هذا العمل.", Toast.LENGTH_SHORT).show()
        return
    }
    if (isNovel) {
        val parts = key.split("::", limit = 2)
        if (parts.size == 2 && parts.none(String::isBlank)) {
            navigator.push(eu.kanade.tachiyomi.novel.NovelDetailsScreen(parts[0], parts[1], item.title))
        } else {
            Toast.makeText(context, "تعذّر فتح هذه الرواية.", Toast.LENGTH_SHORT).show()
        }
        return
    }
    val sourceId = item.sourceId?.toLongOrNull()
    if (sourceId == null) {
        Toast.makeText(context, "تعذّر فتح هذا العمل.", Toast.LENGTH_SHORT).show()
        return
    }
    // The work may not exist in this device's database yet (another user's favorite): create the
    // local entry first, then open it like any catalog work.
    val manga = runCatching {
        withContext(Dispatchers.IO) {
            val graph = context.appGraph
            graph.getMangaByUrlAndSourceId.await(key, sourceId)
                ?: graph.networkToLocalManga(
                    tachiyomi.domain.manga.model.Manga.create()
                        .copy(url = key, title = item.title, source = sourceId, thumbnailUrl = item.cover),
                )
        }
    }.getOrNull()
    if (manga == null) {
        Toast.makeText(context, "تعذّر فتح هذا العمل.", Toast.LENGTH_SHORT).show()
        return
    }
    navigator.push(eu.kanade.tachiyomi.ui.manga.MangaScreen(manga.id, true))
}

@Composable
private fun ProfileFavoriteSection(
    title: String,
    result: Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?,
    isNovel: Boolean,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val sourceNames by produceState(emptyMap<String, String>(), result, isNovel) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val ids = result?.second.orEmpty().mapNotNull { it.sourceId }.toSet()
                if (isNovel) {
                    eu.kanade.tachiyomi.novel.NovelManagerHolder.get(context).installed().associate { it.id to it.name }
                } else {
                    ids.mapNotNull { id ->
                        val name = id.toLongOrNull()?.let { context.appGraph.sourceManager.get(it)?.name }
                        name?.let { id to it }
                    }.toMap()
                }
            }.getOrDefault(emptyMap())
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
            else -> {
                // Same 3-column grid as the catalogs, laid out in rows because the page already scrolls.
                val columns = 3
                Column(verticalArrangement = Arrangement.spacedBy(MslWorkGridDefaults.verticalSpacing)) {
                    result.second.chunked(columns).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(MslWorkGridDefaults.horizontalSpacing)) {
                            rowItems.forEach { item ->
                                Box(Modifier.weight(1f)) {
                                    MslWorkCard(
                                        title = item.title,
                                        cover = item.cover,
                                        subtitle = item.sourceId?.let { sourceNames[it] },
                                        onClick = {
                                            scope.launch {
                                                openFavorite(context, navigator, item, isNovel)
                                            }
                                        },
                                    )
                                }
                            }
                            repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MslProfileStatStrip(
    items: List<Triple<String, String, (() -> Unit)?>>,
    emphasized: Boolean,
) {
    if (items.isEmpty()) return
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        color = if (emphasized) MslDesignTokens.surfaceRaised else MslDesignTokens.surface,
        border = BorderStroke(1.dp, MslDesignTokens.border),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            items.forEachIndexed { index, (label, value, onClick) ->
                if (index > 0) {
                    Box(Modifier.fillMaxHeight().padding(vertical = 12.dp).width(1.dp).background(MslDesignTokens.border))
                }
                Column(
                    Modifier.weight(1f)
                        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                        .padding(vertical = if (emphasized) 14.dp else 11.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        value,
                        color = if (emphasized) MslDesignTokens.accentBright else MslDesignTokens.textPrimary,
                        fontSize = if (emphasized) 20.sp else 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(label, color = MslDesignTokens.textSecondary, fontSize = 11.sp, maxLines = 1)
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
        val message = if (failure.message == "PROFILE_IMAGE_TOO_LARGE") {
            "حجم الصورة يتجاوز 12 ميغابايت. اختر صورة أصغر."
        } else {
            "تعذّر الوصول إلى الصورة المحددة. اخترها مرة أخرى."
        }
        return MslCloudSync.ProfileSaveResult(false, message)
    }

    val imageData = MslCloudSync.imageData(context, pendingFileName)
    if (imageData.isNullOrBlank()) {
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
        clearProfileMedia = isAvatar,
        clearCoverMedia = !isAvatar,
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
                profileMediaPath = if (isAvatar) null else remote?.profileMediaPath ?: fallback?.profileMediaPath,
                profileMediaType = if (isAvatar) null else remote?.profileMediaType ?: fallback?.profileMediaType,
                coverMediaPath = if (isAvatar) remote?.coverMediaPath ?: fallback?.coverMediaPath else null,
                coverMediaType = if (isAvatar) remote?.coverMediaType ?: fallback?.coverMediaType else null,
            ),
        )
    }
    return result
}
