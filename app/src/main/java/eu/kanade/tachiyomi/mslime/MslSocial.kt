package eu.kanade.tachiyomi.mslime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Person
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

private const val PUBLIC_COMMENTS_PAGE_SIZE = 20

object MslFollowGraph {
    data class Profile(
        val userId: String,
        val displayName: String?,
        val avatarData: String?,
        val coverData: String?,
        val level: Int?,
        val rank: String?,
        val followerCount: Int?,
        val followingCount: Int?,
        val isFollowing: Boolean,
        val isPrivate: Boolean,
        val joinedAt: String?,
        val equippedFrameId: String?,
        val profileMediaPath: String? = null,
        val profileMediaType: String? = null,
        val coverMediaPath: String? = null,
        val coverMediaType: String? = null,
    )

    data class User(
        val userId: String,
        val displayName: String?,
        val avatarData: String?,
        val level: Int?,
        val rank: String?,
    )

    data class FavoriteItem(
        val title: String,
        val cover: String?,
        val sourceId: String? = null,
        val itemKey: String? = null,
    )

    data class ReadingStats(val titlesViewed: Int, val activeDays: Int, val ratingsCount: Int)

    data class PublicComment(
        val id: String,
        val body: String,
        val titleKey: String,
        val createdAt: String,
        val isSpoiler: Boolean,
        val likes: Int,
        val dislikes: Int,
    )

    enum class ListKind(val label: String, val rpc: String) {
        FOLLOWERS("المتابعون", "list_followers"),
        FOLLOWING("أتابعهم", "list_following"),
    }

    private val revisionCounter = AtomicInteger()
    val revision = kotlinx.coroutines.flow.MutableStateFlow(0)

    private fun token(ctx: android.content.Context): String? = MslSupabase.token(ctx)

    fun profile(ctx: android.content.Context, userId: String): Profile? {
        return runCatching {
            val accessToken = token(ctx) ?: return null
            val result = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/get_public_profile_v2",
                JSONObject().put("p_user_id", userId).toString(),
                accessToken,
            )
            if (result.first !in 200..299) return null
            val row = JSONArray(result.second).optJSONObject(0) ?: return null
            val mediaResult = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/get_public_profile_media",
                JSONObject().put("p_user_id", userId).toString(),
                accessToken,
            )
            val media = if (mediaResult.first in 200..299) JSONArray(mediaResult.second).optJSONObject(0) else null
            val coverMediaResult = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/get_public_profile_cover_media",
                JSONObject().put("p_user_id", userId).toString(),
                accessToken,
            )
            val coverMedia = if (coverMediaResult.first in 200..299) JSONArray(coverMediaResult.second).optJSONObject(0) else null
            Profile(
                userId = row.optString("user_id", userId),
                displayName = row.optString("display_name").takeIf { it.isNotBlank() && it != "null" },
                avatarData = row.optString("avatar_data").takeIf { it.isNotBlank() && it != "null" },
                coverData = row.optString("cover_data").takeIf { it.isNotBlank() && it != "null" },
                level = if (row.isNull("level")) null else row.optInt("level").takeIf { it > 0 },
                rank = row.optString("rank").takeIf { it.isNotBlank() && it != "null" },
                followerCount = if (row.isNull(
                        "follower_count",
                    )
                ) {
                    null
                } else {
                    row.optInt("follower_count").coerceAtLeast(0)
                },
                followingCount = if (row.isNull(
                        "following_count",
                    )
                ) {
                    null
                } else {
                    row.optInt("following_count").coerceAtLeast(0)
                },
                isFollowing = row.optBoolean("is_following", false),
                isPrivate = row.optBoolean("is_private", false),
                joinedAt = row.optString("joined_at").takeUnless { it.isBlank() || it == "null" },
                equippedFrameId = row.optString("equipped_frame_id").takeUnless { it.isBlank() || it == "null" },
                profileMediaPath = media?.optString("media_path")?.takeUnless { it.isBlank() || it == "null" },
                profileMediaType = media?.optString("media_type")?.takeUnless { it.isBlank() || it == "null" },
                coverMediaPath = coverMedia?.optString("media_path")?.takeUnless { it.isBlank() || it == "null" },
                coverMediaType = coverMedia?.optString("media_type")?.takeUnless { it.isBlank() || it == "null" },
            )
        }.getOrNull()
    }

    fun list(
        ctx: android.content.Context,
        userId: String,
        kind: ListKind,
        offset: Int,
        limit: Int = 50,
    ): List<User>? {
        return runCatching {
            val accessToken = token(ctx) ?: return null
            val result = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/${kind.rpc}",
                JSONObject()
                    .put("p_user_id", userId)
                    .put("p_limit", limit.coerceIn(1, 100))
                    .put("p_offset", offset.coerceAtLeast(0))
                    .toString(),
                accessToken,
            )
            if (result.first !in 200..299) return null
            val rows = JSONArray(result.second)
            List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                User(
                    userId = row.getString("user_id"),
                    displayName = row.optString("display_name").takeIf { it.isNotBlank() && it != "null" },
                    avatarData = row.optString("avatar_data").takeIf { it.isNotBlank() && it != "null" },
                    level = if (row.isNull("level")) null else row.optInt("level").takeIf { it > 0 },
                    rank = row.optString("rank").takeIf { it.isNotBlank() && it != "null" },
                )
            }
        }.getOrNull()
    }

    fun favorites(ctx: android.content.Context, userId: String, itemType: String): Pair<Boolean, List<FavoriteItem>>? {
        return runCatching {
            val accessToken = token(ctx) ?: return null
            val result = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/get_public_favorites",
                JSONObject().put("p_user_id", userId).put("p_item_type", itemType)
                    .put("p_limit", 20).put("p_offset", 0).toString(),
                accessToken,
            )
            if (result.first !in 200..299) {
                // RLS permits a user to read only their own rows; never use this path for another profile.
                val ownId = MslSupabase.uid(ctx)
                if (userId != ownId || itemType !in setOf("manga", "novel")) return null
                val ownRows = MslSupabase.call(
                    "GET",
                    "/rest/v1/user_favorites?select=title,cover,source_id,item_key&user_id=eq.$ownId&item_type=eq.$itemType&order=added_at.desc&limit=20",
                    null,
                    accessToken,
                )
                if (ownRows.first !in 200..299) return null
                val ownItems = JSONArray(ownRows.second)
                val items = List(ownItems.length()) { i ->
                    val row = ownItems.getJSONObject(i)
                    FavoriteItem(
                        row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: "",
                        row.optString("cover").takeUnless { it.isBlank() || it == "null" },
                        row.optString("source_id").takeUnless { it.isBlank() || it == "null" },
                        row.optString("item_key").takeUnless { it.isBlank() || it == "null" },
                    )
                }
                return true to items
            }
            val json = JSONObject(result.second)
            val rows = json.optJSONArray("items") ?: JSONArray()
            val items = List(rows.length()) { i ->
                val row = rows.getJSONObject(i)
                FavoriteItem(
                    row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: "",
                    row.optString("cover").takeUnless { it.isBlank() || it == "null" },
                    row.optString("source_id").takeUnless { it.isBlank() || it == "null" },
                        row.optString("item_key").takeUnless { it.isBlank() || it == "null" },
                )
            }
            json.optBoolean("allowed") to items
        }.getOrNull()
    }

    fun readingStats(ctx: android.content.Context, userId: String): Pair<Boolean, ReadingStats?>? {
        return runCatching {
            val accessToken = token(ctx) ?: return null
            val result = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/get_public_reading_stats",
                JSONObject().put("p_user_id", userId).toString(),
                accessToken,
            )
            if (result.first !in 200..299) return null
            val json = JSONObject(result.second)
            if (!json.optBoolean("allowed")) {
                false to null
            } else {
                true to ReadingStats(
                    json.optInt("titles_viewed"),
                    json.optInt("active_days"),
                    json.optInt("ratings_count"),
                )
            }
        }.getOrNull()
    }

    fun comments(
        ctx: android.content.Context,
        userId: String,
        offset: Int = 0,
        limit: Int = 20,
    ): Pair<Boolean, List<PublicComment>>? {
        return runCatching {
            val accessToken = token(ctx) ?: return null
            val result = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/get_public_user_comments",
                JSONObject()
                    .put("p_user_id", userId)
                    .put("p_limit", limit.coerceIn(1, 50))
                    .put("p_offset", offset.coerceAtLeast(0))
                    .toString(),
                accessToken,
            )
            if (result.first !in 200..299) return null
            val rows = JSONArray(result.second)
            true to List(rows.length()) { i ->
                val row = rows.getJSONObject(i)
                PublicComment(
                    id = row.optString("id"),
                    body = row.optString("body"),
                    titleKey = row.optString("title_key"),
                    createdAt = row.optString("created_at"),
                    isSpoiler = row.optBoolean("is_spoiler"),
                    likes = row.optInt("likes").coerceAtLeast(0),
                    dislikes = row.optInt("dislikes").coerceAtLeast(0),
                )
            }
        }.getOrNull()
    }

    fun follow(ctx: android.content.Context, userId: String): String? = changeFollow(ctx, userId, "follow_user")

    fun unfollow(ctx: android.content.Context, userId: String): String? = changeFollow(ctx, userId, "unfollow_user")

    private fun changeFollow(ctx: android.content.Context, userId: String, rpc: String): String? {
        if (MslAuth.email(ctx).isBlank()) return "سجّل الدخول بحساب Google أولاً"
        return try {
            val accessToken = token(ctx) ?: return "تعذّر إنشاء جلسة الحساب"
            val result = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/$rpc",
                JSONObject().put("p_followed_id", userId).toString(),
                accessToken,
            )
            if (result.first in 200..299) {
                revision.value = revisionCounter.incrementAndGet()
                null
            } else {
                if (result.first == 0) {
                    "لا يوجد اتصال بالخادم. لم تتغير حالة المتابعة؛ أعد المحاولة عند عودة الاتصال."
                } else if (result.second.contains("Google sign-in required", ignoreCase = true)) {
                    "سجّل الدخول بحساب Google لتتمكن من المتابعة"
                } else {
                    "تعذّرت العملية (HTTP ${result.first})"
                }
            }
        } catch (_: Exception) {
            "تعذّر الاتصال بالإنترنت"
        }
    }
}

class MslSocialProfileScreen(
    private val userId: String,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MslThemed {
            // Same profile layout as the user's own profile; the unified content never touches
            // LocalTabNavigator, so it is safe on a regular Voyager Navigator.
            MslUnifiedProfileContent(
                userId = userId,
                onOpenList = { kind -> navigator.push(MslSocialListScreen(userId, kind)) },
                onBack = navigator::pop,
            )
        }
    }
}

class MslSocialListScreen(
    private val userId: String,
    private val kind: MslFollowGraph.ListKind,
) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MslThemed {
            MslSocialListContent(
                userId = userId,
                kind = kind,
                onOpenUser = { navigator.push(MslSocialProfileScreen(it)) },
                onBack = navigator::pop,
            )
        }
    }
}

@Composable
private fun MslSocialProfileContent(
    userId: String,
    onOpenList: (MslFollowGraph.ListKind) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var profile by remember(userId) { mutableStateOf<MslFollowGraph.Profile?>(null) }
    var loading by remember(userId) { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableIntStateOf(0) }
    var profileTab by remember(userId) { mutableIntStateOf(0) }
    var commentsLoadingMore by remember { mutableStateOf(false) }
    var commentsLoadFailed by remember { mutableStateOf(false) }
    var hasMoreComments by remember { mutableStateOf(false) }
    var revealedSpoilers by remember(userId) { mutableStateOf(emptySet<String>()) }
    var mangaFavorites by remember(userId) { mutableStateOf<Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?>(null) }
    var novelFavorites by remember(userId) { mutableStateOf<Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?>(null) }
    var readingStats by remember(userId) { mutableStateOf<Pair<Boolean, MslFollowGraph.ReadingStats?>?>(null) }
    var publicComments by remember(userId) { mutableStateOf<Pair<Boolean, List<MslFollowGraph.PublicComment>>?>(null) }
    val socialRevision by MslFollowGraph.revision.collectAsState()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(userId, refresh, socialRevision, resumed) {
        loading = true
        profile = withContext(Dispatchers.IO) { MslFollowGraph.profile(context, userId) }
        loading = false
    }

    LaunchedEffect(userId, profile, refresh, resumed) {
        if (profile == null) return@LaunchedEffect
        val content = withContext(Dispatchers.IO) {
            listOf(
                MslFollowGraph.favorites(context, userId, "manga"),
                MslFollowGraph.favorites(context, userId, "novel"),
                MslFollowGraph.readingStats(context, userId),
                MslFollowGraph.comments(context, userId),
            )
        }
        @Suppress("UNCHECKED_CAST")
        mangaFavorites = content[0] as Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?
        @Suppress("UNCHECKED_CAST")
        novelFavorites = content[1] as Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?
        @Suppress("UNCHECKED_CAST")
        readingStats = content[2] as Pair<Boolean, MslFollowGraph.ReadingStats?>?
        @Suppress("UNCHECKED_CAST")
        val firstCommentsPage = content[3] as Pair<Boolean, List<MslFollowGraph.PublicComment>>?
        publicComments = firstCommentsPage
        hasMoreComments = firstCommentsPage?.second?.size == PUBLIC_COMMENTS_PAGE_SIZE
        commentsLoadFailed = firstCommentsPage == null
    }

    fun loadMoreComments() {
        val current = publicComments ?: return
        if (commentsLoadingMore || !hasMoreComments) return
        commentsLoadingMore = true
        commentsLoadFailed = false
        scope.launch {
            val nextPage = withContext(Dispatchers.IO) {
                MslFollowGraph.comments(
                    context,
                    userId,
                    offset = current.second.size,
                    limit = PUBLIC_COMMENTS_PAGE_SIZE,
                )
            }
            if (nextPage == null) {
                commentsLoadFailed = true
            } else {
                val existingIds = current.second.mapTo(mutableSetOf()) { it.id }
                val newItems = nextPage.second.filter { existingIds.add(it.id) }
                publicComments = nextPage.first to (current.second + newItems)
                hasMoreComments = nextPage.second.size == PUBLIC_COMMENTS_PAGE_SIZE
            }
            commentsLoadingMore = false
        }
    }

    val isMe = userId == MslSupabase.uid(context)
    val signedIn = MslAuth.email(context).isNotBlank()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MslDesignTokens.background)
            .padding(horizontal = 18.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { MslSvgIcon(MslSvgIcons.Back, "رجوع") }
            Text("الملف الشخصي", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
        }
        if (loading && profile == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return
        }
        val user = profile
        if (user == null) {
            Text("تعذّر تحميل الملف الشخصي. تحقق من اتصالك ثم أعد المحاولة.", color = MslDesignTokens.textSecondary)
            Button(onClick = { refresh++ }) { Text("إعادة المحاولة") }
            return
        }
        MslSocialAvatar(
            user.avatarData,
            user.displayName.orEmpty(),
            100.dp,
            user.equippedFrameId,
            mediaContent = if (user.profileMediaPath != null && user.profileMediaType != null) {
                { MslProfileMediaContent(user.profileMediaPath, user.profileMediaType, user.avatarData) }
            } else null,
        )
        Spacer(Modifier.height(12.dp))
        user.displayName?.takeIf(String::isNotBlank)?.let {
            Text(it, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
        }
        if (user.isPrivate) {
            Text("هذه البيانات خاصة من إعدادات صاحب الحساب.", color = MslDesignTokens.textSecondary)
        } else {
            val rankSummary = listOfNotNull(
                user.level?.let { "المستوى $it" },
                user.rank?.let { "الرتبة $it" },
            ).joinToString(" • ")
            if (rankSummary.isNotBlank()) Text(rankSummary, color = MslDesignTokens.textSecondary)
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            user.followerCount?.let { count ->
                MslSocialCount(
                    count = count,
                    label = "المتابعون",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenList(MslFollowGraph.ListKind.FOLLOWERS) },
                )
            }
            user.followingCount?.let { count ->
                MslSocialCount(
                    count = count,
                    label = "أتابعهم",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenList(MslFollowGraph.ListKind.FOLLOWING) },
                )
            }
        }
        if (!isMe) {
            Spacer(Modifier.height(16.dp))
            Button(
                enabled = !busy,
                onClick = {
                    if (!signedIn) {
                        message = "سجّل الدخول بحساب Google لتتمكن من المتابعة"
                        MslAuth.startGoogle(context, false)
                    } else {
                        busy = true
                        scope.launch {
                            val error = withContext(Dispatchers.IO) {
                                if (user.isFollowing) {
                                    MslFollowGraph.unfollow(
                                        context,
                                        userId,
                                    )
                                } else {
                                    MslFollowGraph.follow(context, userId)
                                }
                            }
                            busy = false
                            message = error ?: ""
                            if (error == null) refresh++
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        when {
                            !signedIn -> "تسجيل الدخول للمتابعة"
                            user.isFollowing -> "إلغاء المتابعة"
                            else -> "متابعة"
                        },
                    )
                }
            }
            if (message.isNotBlank()) {
                Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
            }
        }
        user.coverData?.let { cover ->
            Spacer(Modifier.height(20.dp))
            MslSocialImage(cover, Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp)))
        }
        Spacer(Modifier.height(16.dp))
        if (user.joinedAt != null) {
            Text("تاريخ الانضمام: ${user.joinedAt.take(10)}", color = MslDesignTokens.textSecondary)
        }
        if (isMe) {
            Text(
                "هذا ملفك الشخصي العام. البريد الإلكتروني وسجل المشاهدة لا يظهران للعامة.",
                color = MslDesignTokens.textSecondary,
            )
        }
        TabRow(
            selectedTabIndex = profileTab,
            containerColor = MslDesignTokens.background,
            contentColor = MslDesignTokens.accentBright,
        ) {
            Tab(selected = profileTab == 0, onClick = { profileTab = 0 }, text = { Text("المكتبة") })
            Tab(selected = profileTab == 1, onClick = { profileTab = 1 }, text = { Text("التعليقات") })
            Tab(selected = profileTab == 2, onClick = { profileTab = 2 }, text = { Text("الإحصاءات") })
        }
        Spacer(Modifier.height(12.dp))
        when (profileTab) {
            0 -> {
                ProfileContentSection("مانهوا مفضلة", mangaFavorites)
                ProfileContentSection("روايات مفضلة", novelFavorites)
            }
            1 -> {
                Text("تعليقات عامة", fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
                when {
                    publicComments == null && !commentsLoadFailed -> CircularProgressIndicator()
                    commentsLoadFailed && publicComments == null -> {
                        Text("تعذّر تحميل التعليقات. تحقق من الاتصال.", color = MslDesignTokens.textSecondary)
                        Button(onClick = { refresh++ }) { Text("إعادة المحاولة") }
                    }
                    publicComments?.first == false -> Text("التعليقات خاصة.", color = MslDesignTokens.textSecondary)
                    publicComments?.second.isNullOrEmpty() -> Text("لا توجد تعليقات عامة لعرضها.", color = MslDesignTokens.textSecondary)
                    else -> publicComments?.second.orEmpty().forEach { comment ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            shape = MslDesignTokens.compactCardShape,
                            color = MslDesignTokens.surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    comment.titleKey.takeIf(String::isNotBlank)?.let { title ->
                                        Text(
                                            title,
                                            modifier = Modifier.weight(1f),
                                            color = MslDesignTokens.accentBright,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Text(comment.createdAt.take(10), color = MslDesignTokens.textMuted, fontSize = 10.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                                val spoilerRevealed = comment.id in revealedSpoilers
                                if (comment.isSpoiler && !spoilerRevealed) {
                                    Text(
                                        "محتوى حارق — اضغط للعرض",
                                        color = MslDesignTokens.warning,
                                        modifier = Modifier.clickable { revealedSpoilers = revealedSpoilers + comment.id },
                                    )
                                } else {
                                    Text(comment.body, color = MslDesignTokens.textPrimary)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "إعجاب ${comment.likes} • عدم إعجاب ${comment.dislikes}",
                                    color = MslDesignTokens.textMuted,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
                if (publicComments != null && (hasMoreComments || commentsLoadFailed)) {
                    Button(onClick = { loadMoreComments() }, enabled = !commentsLoadingMore) {
                        if (commentsLoadingMore) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text(if (commentsLoadFailed) "إعادة المحاولة" else "عرض المزيد")
                    }
                }
            }
            else -> {
                Text("إحصائيات القراءة", fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
                when {
                    readingStats == null -> CircularProgressIndicator()
                    readingStats?.first == false || readingStats?.second == null -> Text("الإحصائيات خاصة.", color = MslDesignTokens.textSecondary)
                    else -> readingStats?.second?.let { stats ->
                        Text(
                            "${stats.titlesViewed} عنواناً • ${stats.activeDays} أيام نشاط • ${stats.ratingsCount} تقييماً",
                            color = MslDesignTokens.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileContentSection(
    title: String,
    content: Pair<Boolean, List<MslFollowGraph.FavoriteItem>>?,
) {
    content?.let { (allowed, items) ->
        Text(title, fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
        when {
            !allowed -> Text("هذه القائمة خاصة.", color = MslDesignTokens.textSecondary)
            items.isEmpty() -> Text("لا توجد عناصر مفضلة للعرض.", color = MslDesignTokens.textSecondary)
            else -> items.forEach { item ->
                Text(item.title, color = MslDesignTokens.textSecondary, modifier = Modifier.padding(vertical = 3.dp))
            }
        }
    }
}

@Composable
private fun MslSocialListContent(
    userId: String,
    kind: MslFollowGraph.ListKind,
    onOpenUser: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var users by remember(userId, kind) { mutableStateOf<List<MslFollowGraph.User>?>(null) }
    var loading by remember(userId, kind) { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var offset by remember(userId, kind) { mutableIntStateOf(0) }
    var hasMore by remember(userId, kind) { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(userId, kind, refresh) {
        loading = users == null
        loadingMore = users != null
        val page = withContext(Dispatchers.IO) { MslFollowGraph.list(context, userId, kind, offset) }
        if (page != null) {
            users = if (offset == 0) page else users.orEmpty() + page
            hasMore = page.size == 50
            offset += page.size
        }
        loading = false
        loadingMore = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MslDesignTokens.background)
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { MslSvgIcon(MslSvgIcons.Back, "رجوع") }
            Text(kind.label, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            users == null -> Column {
                Text("تعذّر تحميل القائمة. تحقق من اتصالك.", color = MslDesignTokens.textSecondary)
                Button(onClick = { refresh++ }) { Text("إعادة المحاولة") }
            }
            users.isNullOrEmpty() -> Text("لا توجد حسابات في هذه القائمة بعد.", color = MslDesignTokens.textSecondary)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(users.orEmpty(), key = { it.userId }) { user ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenUser(user.userId) },
                        shape = RoundedCornerShape(16.dp),
                        color = MslDesignTokens.surface,
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MslSocialAvatar(user.avatarData, user.displayName.orEmpty(), 48.dp)
                            Column {
                                user.displayName?.takeIf(String::isNotBlank)?.let { name ->
                                    Text(name, fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
                                }
                                val rankSummary = listOfNotNull(
                                    user.level?.let { "المستوى $it" },
                                    user.rank,
                                ).joinToString(" • ")
                                if (rankSummary.isNotBlank()) {
                                    Text(rankSummary, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                if (hasMore) {
                    item {
                        Button(
                            enabled = !loadingMore,
                            onClick = { refresh++ },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (loadingMore) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text("تحميل المزيد")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
    internal fun MslSocialCount(
    count: Int,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MslDesignTokens.surface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(count.toString(), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MslDesignTokens.accentBright)
            Text(label, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
internal fun MslSocialAvatar(
    data: String?,
    name: String,
    size: androidx.compose.ui.unit.Dp,
    frameId: String? = null,
    avatarShape: Shape = CircleShape,
    mediaContent: (@Composable BoxScope.() -> Unit)? = null,
) {
    val context = LocalContext.current
    val frameResource = remember(frameId) {
        MslShop.frameAssetName(frameId)?.let {
            context.resources.getIdentifier(it, "drawable", context.packageName)
        } ?: 0
    }
    val lottieResource = remember(frameId) { MslShop.frameLottieResource(context, frameId) }
    val opening = if (frameResource != 0 || lottieResource != 0) MslShop.frameOpening(frameId) else MslShop.frameOpening(null)
    val avatarFraction = opening.diameter
    val color = MslDesignTokens.accentBright.copy(alpha = 0.12f)
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .offset(x = size * opening.offsetX, y = size * opening.offsetY)
                .fillMaxSize(avatarFraction)
                .clip(avatarShape)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            if (mediaContent != null) {
                Box(Modifier.fillMaxSize()) { mediaContent() }
            } else {
                var bitmap by remember(data) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(data) {
                    bitmap = withContext(Dispatchers.IO) { decodeSocialImage(data) }
                }
                val image = bitmap
                if (image != null) {
                    Image(
                        image.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Person,
                        contentDescription = null,
                        modifier = Modifier.size(size * 0.48f),
                        tint = MslDesignTokens.accentBright,
                    )
                }
            }
        }
        when {
            lottieResource != 0 -> MslAnimatedFrame(lottieResource, Modifier.fillMaxSize())
            frameResource != 0 -> Image(
                painter = painterResource(frameResource),
                contentDescription = "إطار الصورة الشخصية",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
internal fun MslSocialImage(data: String, modifier: Modifier = Modifier) {
    var bitmap by remember(data) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(data) { bitmap = withContext(Dispatchers.IO) { decodeSocialImage(data) } }
    bitmap?.let {
        Image(it.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    }
        ?: Box(modifier.background(MslDesignTokens.surface))
}

private fun decodeSocialImage(data: String?): Bitmap? {
    if (data.isNullOrBlank()) return null
    return runCatching {
        if (data.startsWith("data:image/")) {
            val bytes = Base64.decode(data.substringAfter("base64,"), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } else if (data.startsWith("https://lh3.googleusercontent.com/")) {
            MslImages.load(data)
        } else {
            null
        }
    }.getOrNull()
}
