package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import eu.kanade.presentation.more.stats.RankSection
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.home.HomeDashboardTab
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.stats.StatsViewModel
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val UNIFIED_COMMENTS_PAGE_SIZE = 20

private val MslProfileCoverShape = GenericShape { size, _ ->
    val width = size.width
    val height = size.height
    moveTo(0f, 0f)
    lineTo(width, 0f)
    lineTo(width, height * 0.84f)
    cubicTo(width * 0.78f, height * 0.98f, width * 0.60f, height * 0.83f, width * 0.43f, height * 0.91f)
    cubicTo(width * 0.27f, height * 0.99f, width * 0.15f, height * 0.84f, 0f, height * 0.94f)
    close()
}

@Composable
fun MslSelfProfileTabContent() {
    val context = LocalContext.current
    val tabNavigator = LocalTabNavigator.current
    val navigator = LocalNavigator.currentOrThrow
    val userId = MslSupabase.uid(context)
    if (userId.isBlank() || MslAuth.email(context).isBlank()) {
        MslLoginRequiredProfile {
            MslAuth.startGoogle(context, true)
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
    val isMe = userId == MslSupabase.uid(context) && MslAuth.email(context).isNotBlank()
    val socialRevision by MslFollowGraph.revision.collectAsState()

    LaunchedEffect(userId, refresh, socialRevision) {
        loading = true
        val user = withContext(Dispatchers.IO) {
            val social = MslFollowGraph.profile(context, userId)
            val cloud = if (isMe) MslCloudSync.profile(context) else null
            val base = social ?: if (isMe && cloud != null) {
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
                Box(Modifier.fillMaxWidth().height(230.dp)) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(180.dp).clip(MslProfileCoverShape)
                            .background(Brush.horizontalGradient(listOf(Color(0xFF1454A6), Color(0xFF2B7BEA), Color(0xFF4B9AFF)))),
                    ) {
                        user.coverData?.takeIf(String::isNotBlank)?.let { cover ->
                            MslSocialImage(cover, Modifier.fillMaxSize().clip(MslProfileCoverShape))
                        }
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x330B2E54)))))
                    }
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Text("⋮", color = Color.White, fontSize = 25.sp)
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                if (isMe) {
                                    DropdownMenuItem(text = { Text("تغيير صورة الغلاف") }, onClick = { menuExpanded = false; coverPicker.launch("image/*") })
                                    DropdownMenuItem(text = { Text("الإنجازات والألقاب") }, onClick = { menuExpanded = false; navigator.push(MslAchievementsScreen()) })
                                    DropdownMenuItem(text = { Text("المحفظة") }, onClick = { menuExpanded = false; navigator.push(MslWalletScreen()) })
                                    DropdownMenuItem(text = { Text("المتجر") }, onClick = { menuExpanded = false; navigator.push(MslShopScreen()) })
                                    DropdownMenuItem(text = { Text("عضوية VIP") }, onClick = { menuExpanded = false; navigator.push(MslVipScreen()) })
                                    if (adminRole != null && adminRole != "user") {
                                        DropdownMenuItem(text = { Text("لوحة الإدارة") }, onClick = { menuExpanded = false; navigator.push(MslAdminScreen()) })
                                    }
                                    DropdownMenuItem(text = { Text("البحث عن المستخدمين") }, onClick = { menuExpanded = false; navigator.push(MslUserSearchScreen()) })
                                    DropdownMenuItem(text = { Text("إعدادات الخصوصية") }, onClick = { menuExpanded = false; navigator.push(MslPrivacySettingsScreen()) })
                                    DropdownMenuItem(text = { Text("مركز المساعدة") }, onClick = { menuExpanded = false; navigator.push(MslHelpScreen()) })
                                    onOpenHistory?.let { openHistory ->
                                        DropdownMenuItem(text = { Text("سجل القراءة") }, onClick = { menuExpanded = false; openHistory() })
                                    }
                                    onOpenMore?.let { openMore ->
                                        DropdownMenuItem(text = { Text("الإعدادات والمزيد") }, onClick = { menuExpanded = false; openMore() })
                                    }
                                    DropdownMenuItem(text = { Text("إدارة الحساب") }, onClick = { menuExpanded = false; accountDialog = true })
                                    DropdownMenuItem(text = { Text("إعدادات القارئ") }, onClick = { menuExpanded = false; readerSettingsDialog = true })
                                } else {
                                    DropdownMenuItem(text = { Text("نسخ معرّف الحساب") }, onClick = {
                                        clipboard.setText(AnnotatedString(userId))
                                        menuExpanded = false
                                        Toast.makeText(context, "تم نسخ معرّف الحساب", Toast.LENGTH_SHORT).show()
                                    })
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.92f),
                        ) {
                            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                                Text("→", color = MslDesignTokens.textPrimary, fontSize = 22.sp)
                            }
                        }
                    }
                    Box(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp).size(108.dp)
                            .clip(RoundedCornerShape(54.dp)).background(MslDesignTokens.surface)
                            .clickable(enabled = isMe) { avatarPicker.launch("image/*") },
                        contentAlignment = Alignment.Center,
                    ) {
                        MslSocialAvatar(user.avatarData, user.displayName.orEmpty(), 96.dp, user.equippedFrameId)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                    user.displayName?.takeIf(String::isNotBlank)?.let {
                            Text(it, color = MslDesignTokens.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    }
                    val rankLine = listOfNotNull(user.level?.let { "المستوى $it" }, user.rank?.let { "الرتبة $it" }).joinToString("  •  ")
                    if (!user.isPrivate && rankLine.isNotBlank()) Text(rankLine, color = MslDesignTokens.accentBright, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    user.joinedAt?.takeIf(String::isNotBlank)?.let { Text("تاريخ الانضمام ${it.take(10)}", color = MslDesignTokens.textMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp)) }
                    if (user.isPrivate) Text("بعض بيانات هذا الحساب خاصة.", color = MslDesignTokens.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    Spacer(Modifier.width(112.dp))
                }
                when {
                    isMe && ownStats != null -> Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MslProfileStat("ساعات القراءة", "${ownStats.overview.totalReadDuration / 3_600_000}", Modifier.weight(1f))
                        MslProfileStat("الفصول المقروءة", ownStats.chapters.readChapterCount.toString(), Modifier.weight(1f))
                    }
                    !user.isPrivate && readingStats?.first == true && readingStats?.second != null -> readingStats?.second?.let { stats ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MslProfileStat("العناوين", stats.titlesViewed.toString(), Modifier.weight(1f))
                            MslProfileStat("أيام النشاط", stats.activeDays.toString(), Modifier.weight(1f))
                            MslProfileStat("التقييمات", stats.ratingsCount.toString(), Modifier.weight(1f))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    user.followerCount?.let { value -> MslSocialCount(value, "المتابعون", Modifier.weight(1f)) { onOpenList(MslFollowGraph.ListKind.FOLLOWERS) } }
                    user.followingCount?.let { value -> MslSocialCount(value, "المتابَعون", Modifier.weight(1f)) { onOpenList(MslFollowGraph.ListKind.FOLLOWING) } }
                    if (isMe) {
                        Button(onClick = { editName = user.displayName.orEmpty(); editDialog = true }, modifier = Modifier.weight(1.25f), enabled = !saving) {
                            Text(if (saving) "جارٍ الحفظ…" else "تعديل الملف")
                        }
                    } else {
                        Button(
                            onClick = {
                                if (MslAuth.email(context).isBlank()) {
                                    MslAuth.startGoogle(context, true)
                                } else {
                                    scope.launch {
                                        val error = withContext(Dispatchers.IO) {
                                            if (user.isFollowing) MslFollowGraph.unfollow(context, userId) else MslFollowGraph.follow(context, userId)
                                        }
                                        if (error == null) refresh++ else Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1.25f),
                        ) { Text(if (user.isFollowing) "إلغاء المتابعة" else "متابعة") }
                    }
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
                                    MslProfileStat("الفصول", stats.chapters.readChapterCount.toString(), Modifier.weight(1f))
                                    MslProfileStat("ساعات القراءة", "${stats.overview.totalReadDuration / 3_600_000}", Modifier.weight(1f))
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
                                            MslProfileStat("العناوين", stats.titlesViewed.toString(), Modifier.weight(1f))
                                            MslProfileStat("أيام النشاط", stats.activeDays.toString(), Modifier.weight(1f))
                                            MslProfileStat("التقييمات", stats.ratingsCount.toString(), Modifier.weight(1f))
                                        }
                                    }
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
private fun MslProfileStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MslDesignTokens.compactCardShape, color = MslDesignTokens.surface, border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = MslDesignTokens.accentBright, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(label, color = MslDesignTokens.textSecondary, fontSize = 11.sp, textAlign = TextAlign.Center)
        }
    }
}

private fun updateProfileName(context: Context, name: String, fallback: MslFollowGraph.Profile?): MslCloudSync.ProfileSaveResult {
    val remote = MslCloudSync.profile(context)
    val avatar = remote?.avatar ?: fallback?.avatarData ?: MslCloudSync.imageData(context, "msl_avatar.img")
    val cover = remote?.cover ?: fallback?.coverData ?: MslCloudSync.imageData(context, "msl_cover.img")
    val level = remote?.level ?: fallback?.level ?: 1
    return MslCloudSync.saveProfileDetailed(
        context,
        name,
        avatar,
        cover,
        level,
    )
}

private fun updateProfileImage(
    context: Context,
    uri: Uri,
    fileName: String,
    isAvatar: Boolean,
    fallback: MslFollowGraph.Profile?,
): MslCloudSync.ProfileSaveResult {
    val remote = MslCloudSync.profile(context)
    val copied = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            File(context.filesDir, fileName).outputStream().use { output -> input.copyTo(output) }
        } ?: return MslCloudSync.ProfileSaveResult(false, "تعذّرت قراءة الصورة المحددة من الجهاز.")
    }.isSuccess
    if (!copied) return MslCloudSync.ProfileSaveResult(false, "تعذّر الوصول إلى الصورة المحددة. اخترها مرة أخرى.")
    val imageData = MslCloudSync.imageData(context, fileName)
        ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر قراءة الصورة أو ضغطها. جرّب صورة بصيغة JPG أو PNG.")
    val name = remote?.name?.takeIf(String::isNotBlank)
        ?: fallback?.displayName?.takeIf(String::isNotBlank)
        ?: context.getSharedPreferences("msl_profile", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
        ?: context.getSharedPreferences("msl_auth", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
        ?: return MslCloudSync.ProfileSaveResult(false, "أضف الاسم الظاهر أولًا، ثم أعد اختيار الصورة.")
    val avatar = if (isAvatar) imageData else remote?.avatar ?: fallback?.avatarData ?: MslCloudSync.imageData(context, "msl_avatar.img")
    val cover = if (isAvatar) remote?.cover ?: fallback?.coverData ?: MslCloudSync.imageData(context, "msl_cover.img") else imageData
    val level = remote?.level ?: fallback?.level ?: 1
    val result = MslCloudSync.saveProfileDetailed(
        context,
        name,
        avatar,
        cover,
        level,
    )
    if (result.saved) {
        MslCloudSync.applyProfile(
            context,
            MslCloudSync.Profile(
                name = name,
                avatar = avatar,
                cover = cover,
                level = level.coerceAtLeast(1),
                rank = remote?.rank ?: fallback?.rank ?: "F",
                rankXp = remote?.rankXp ?: 0,
            ),
        )
    }
    return result
}
