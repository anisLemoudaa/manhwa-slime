package eu.kanade.tachiyomi.mslime

import android.content.Context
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection as UiLayoutDirection
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.AttachMoney
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.Favorite
import mihon.icons.materialsymbols.rounded.Person
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

private const val NOTIFICATION_LOCAL_READ_PREFS = "msl_notification_read_state"
private const val NOTIFICATION_LIMIT = 50

class MslNotificationsScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MslNotificationsContent(
            onBack = { navigator.pop() },
            onOpenUser = { userId -> navigator.push(MslSocialProfileScreen(userId)) },
        )
    }
}

data class MslNotificationItem(
    val id: String,
    val source: Source,
    val type: String,
    val title: String,
    val body: String,
    val createdAt: String,
    val isRead: Boolean,
    val actorId: String? = null,
    val isPersonal: Boolean = false,
) {
    enum class Source { SYSTEM, COMMUNITY }
}

private data class NotificationLoadResult(
    val items: List<MslNotificationItem>,
    val error: String? = null,
)

private object MslNotificationRepository {
    private fun readPrefs(context: Context, userId: String) =
        context.getSharedPreferences("${NOTIFICATION_LOCAL_READ_PREFS}_$userId", Context.MODE_PRIVATE)

    private fun isLocallyRead(context: Context, userId: String, key: String): Boolean =
        key in readPrefs(context, userId).getStringSet("read_ids", emptySet()).orEmpty()

    private fun setLocallyRead(context: Context, userId: String, keys: Set<String>) {
        val prefs = readPrefs(context, userId)
        val updated = prefs.getStringSet("read_ids", emptySet()).orEmpty().toMutableSet().apply { addAll(keys) }
        prefs.edit().putStringSet("read_ids", updated).apply()
    }

    fun load(context: Context): NotificationLoadResult {
        val userId = MslSupabase.uid(context)
        val token = MslSupabase.token(context)
        if (userId.isBlank() || token.isNullOrBlank()) return NotificationLoadResult(emptyList(), "سجّل الدخول لعرض إشعارات حسابك.")

        var successfulRequests = 0
        var lastError: String? = null
        val allItems = mutableListOf<MslNotificationItem>()
        val columns = "select=id,title,body,notification_type,created_at,read_at"
        val systemPaths = listOf(
            "/rest/v1/notifications?$columns&recipient_id=eq.$userId&order=created_at.desc&limit=$NOTIFICATION_LIMIT",
            "/rest/v1/notifications?$columns&recipient_id=is.null&order=created_at.desc&limit=$NOTIFICATION_LIMIT",
        )
        systemPaths.forEachIndexed { pathIndex, path ->
            runCatching { MslSupabase.call("GET", path, null, token) }
                .onSuccess { (status, body) ->
                    if (status in 200..299) {
                        successfulRequests++
                        val rows = JSONArray(body)
                        for (index in 0 until rows.length()) {
                            val row = rows.optJSONObject(index) ?: continue
                            val id = row.optString("id").takeIf(String::isNotBlank) ?: continue
                            val key = "system:$id"
                            allItems += MslNotificationItem(
                                id = id,
                                source = MslNotificationItem.Source.SYSTEM,
                                type = row.optString("notification_type"),
                                title = row.optString("title").takeIf(String::isNotBlank) ?: continue,
                                body = row.optString("body").takeIf(String::isNotBlank).orEmpty(),
                                createdAt = row.optString("created_at"),
                                isRead = !row.isNull("read_at") || isLocallyRead(context, userId, key),
                                isPersonal = pathIndex == 0,
                            )
                        }
                    } else {
                        lastError = if (status == 0) "لا يوجد اتصال بالخادم. تحقق من الإنترنت ثم أعد المحاولة." else "تعذّر تحميل الإشعارات العامة (HTTP $status)."
                    }
                }
                .onFailure { lastError = "تعذّر الاتصال بخدمة الإشعارات." }
        }

        val communityPath = "/rest/v1/community_notifications?select=id,actor_id,notification_type,entity_id,payload,is_read,created_at&recipient_id=eq.$userId&order=created_at.desc&limit=$NOTIFICATION_LIMIT"
        runCatching { MslSupabase.call("GET", communityPath, null, token) }
            .onSuccess { (status, body) ->
                if (status in 200..299) {
                    successfulRequests++
                    val rows = JSONArray(body)
                    for (index in 0 until rows.length()) {
                        val row = rows.optJSONObject(index) ?: continue
                        val id = row.optString("id").takeIf(String::isNotBlank) ?: continue
                        val type = row.optString("notification_type")
                        val payload = row.optJSONObject("payload") ?: JSONObject()
                        val key = "community:$id"
                        allItems += MslNotificationItem(
                            id = id,
                            source = MslNotificationItem.Source.COMMUNITY,
                            type = type,
                            title = payload.optString("title").takeIf(String::isNotBlank) ?: communityTitle(type),
                            body = payload.optString("body").takeIf(String::isNotBlank).orEmpty(),
                            createdAt = row.optString("created_at"),
                            isRead = row.optBoolean("is_read") || isLocallyRead(context, userId, key),
                            actorId = row.optString("actor_id").takeIf {
                                it.isNotBlank() && !it.equals("null", ignoreCase = true)
                            },
                        )
                    }
                } else {
                    lastError = if (status == 0) "لا يوجد اتصال بخدمة الإشعارات. تحقق من الإنترنت ثم أعد المحاولة." else "تعذّر تحميل إشعارات المجتمع (HTTP $status)."
                }
            }
            .onFailure { lastError = "تعذّر الاتصال بخدمة إشعارات المجتمع." }

        val items = allItems.distinctBy { "${it.source}:${it.id}" }
            .sortedByDescending { runCatching { Instant.parse(it.createdAt).toEpochMilli() }.getOrDefault(0L) }
        return if (successfulRequests == 0) {
            NotificationLoadResult(items, lastError ?: "تعذّر تحميل الإشعارات. تحقق من الاتصال ثم أعد المحاولة.")
        } else {
            NotificationLoadResult(items, null)
        }
    }

    fun markRead(context: Context, item: MslNotificationItem) {
        val userId = MslSupabase.uid(context)
        val token = MslSupabase.token(context) ?: return
        setLocallyRead(context, userId, setOf("${item.source.name.lowercase()}:${item.id}"))
        when {
            item.source == MslNotificationItem.Source.COMMUNITY -> runCatching {
                MslSupabase.call(
                    "PATCH",
                    "/rest/v1/community_notifications?id=eq.${item.id}&recipient_id=eq.$userId",
                    JSONObject().put("is_read", true).toString(),
                    token,
                    prefer = "return=minimal",
                )
            }
            item.source == MslNotificationItem.Source.SYSTEM && item.isPersonal -> runCatching {
                MslSupabase.call(
                    "PATCH",
                    "/rest/v1/notifications?id=eq.${item.id}&recipient_id=eq.$userId",
                    JSONObject().put("read_at", Instant.now().toString()).toString(),
                    token,
                    prefer = "return=minimal",
                )
            }
        }
    }

    fun markAllRead(context: Context, items: List<MslNotificationItem>) {
        val userId = MslSupabase.uid(context)
        val token = MslSupabase.token(context) ?: return
        setLocallyRead(context, userId, items.mapTo(mutableSetOf()) { "${it.source.name.lowercase()}:${it.id}" })
        runCatching {
            MslSupabase.call(
                "PATCH",
                "/rest/v1/community_notifications?recipient_id=eq.$userId&is_read=eq.false",
                JSONObject().put("is_read", true).toString(),
                token,
                prefer = "return=minimal",
            )
        }
        runCatching {
            MslSupabase.call(
                "PATCH",
                "/rest/v1/notifications?recipient_id=eq.$userId&read_at=is.null",
                JSONObject().put("read_at", Instant.now().toString()).toString(),
                token,
                prefer = "return=minimal",
            )
        }
    }
}

internal fun notificationUserTarget(item: MslNotificationItem): String? =
    item.actorId?.takeIf {
        item.source == MslNotificationItem.Source.COMMUNITY &&
            item.type.equals("follow", ignoreCase = true) &&
            it.isNotBlank() &&
            !it.equals("null", ignoreCase = true)
    }

@Composable
private fun MslNotificationsContent(
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<MslNotificationItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val isSignedIn = MslSupabase.uid(context).isNotBlank() && MslAuth.email(context).isNotBlank()

    LaunchedEffect(refreshKey, isSignedIn) {
        loading = true
        val result = withContext(Dispatchers.IO) { MslNotificationRepository.load(context) }
        items = result.items
        error = result.error
        loading = false
    }

    CompositionLocalProvider(LocalLayoutDirection provides UiLayoutDirection.Rtl) {
        Column(Modifier.fillMaxSize().background(MslDesignTokens.background).statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { MslSvgIcon(MslSvgIcons.Back, "رجوع") }
                Text("الإشعارات", modifier = Modifier.weight(1f), color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                TextButton(
                    enabled = items.any { !it.isRead } && !loading,
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { MslNotificationRepository.markAllRead(context, items) }
                            items = items.map { it.copy(isRead = true) }
                        }
                    },
                ) { Text("تحديد الكل كمقروء") }
            }

            MslPageIntro(
                eyebrow = "ابقَ على اطلاع",
                title = "الإشعارات",
                subtitle = "آخر التنبيهات والتحديثات الخاصة بك.",
            )

            val filterLabels = listOf("الكل", "فصول", "متابعون", "مكافآت")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filterLabels.indices.toList()) { index ->
                    FilterChip(
                        selected = filter == index,
                        onClick = { filter = index },
                        label = { Text(filterLabels[index]) },
                        shape = CircleShape,
                    )
                }
            }

            val filtered = remember(items, filter) {
                when (filter) {
                    1 -> items.filter { it.type.equals("chapter", true) || it.type.equals("update", true) || it.title.contains("فصل") }
                    2 -> items.filter { it.type.equals("follow", true) || it.title.contains("متابع") }
                    3 -> items.filter { it.type.contains("reward", true) || it.title.contains("مكاف") || it.body.contains("مكاف") || it.title.contains("VIP", true) }
                    else -> items
                }
            }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MslDesignTokens.accentBright)
                }
                !isSignedIn -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("سجّل الدخول لعرض إشعارات حسابك.", color = MslDesignTokens.textSecondary, textAlign = TextAlign.Center)
                    Button(onClick = { MslAuth.startGoogle(context, false) }, modifier = Modifier.padding(top = 14.dp)) { Text("تسجيل الدخول") }
                }
                error != null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(error.orEmpty(), color = MslDesignTokens.textSecondary, textAlign = TextAlign.Center)
                    Button(onClick = { refreshKey++ }, modifier = Modifier.padding(top = 14.dp)) { Text("إعادة المحاولة") }
                }
                filtered.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        when {
                            items.isEmpty() -> "لا توجد إشعارات لعرضها الآن."
                            filter == 1 -> "لا توجد إشعارات فصول لعرضها الآن."
                            filter == 2 -> "لا توجد إشعارات متابعة لعرضها الآن."
                            filter == 3 -> "لا توجد إشعارات مكافآت لعرضها الآن."
                            else -> "لا توجد إشعارات لعرضها الآن."
                        },
                        color = MslDesignTokens.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 14.dp, top = 6.dp, end = 14.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered, key = { "${it.source.name}:${it.id}" }) { item ->
                        MslNotificationCard(item) {
                            val userTarget = notificationUserTarget(item)
                            if (!item.isRead) {
                                scope.launch {
                                    withContext(Dispatchers.IO) { MslNotificationRepository.markRead(context, item) }
                                    items = items.map { if (it.id == item.id && it.source == item.source) it.copy(isRead = true) else it }
                                    userTarget?.let(onOpenUser)
                                }
                            } else {
                                userTarget?.let(onOpenUser)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MslNotificationCard(item: MslNotificationItem, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MslDesignTokens.compactCardShape,
        color = if (item.isRead) MslDesignTokens.surface else MslDesignTokens.surfaceRaised,
        border = BorderStroke(1.dp, if (item.isRead) MslDesignTokens.border else MslDesignTokens.accent.copy(alpha = 0.24f)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = if (item.type.equals("system", true) && item.title.contains("VIP", true)) RoundedCornerShape(12.dp) else CircleShape,
                color = if (item.type.equals("system", true) && item.title.contains("VIP", true)) Color(0xFF3A2B13) else MslDesignTokens.accent.copy(alpha = 0.12f),
                border = if (item.type.equals("system", true) && item.title.contains("VIP", true)) BorderStroke(1.dp, Color(0xFFD9B65D)) else null,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (item.type.equals("system", true) && item.title.contains("VIP", true)) {
                        Text("VIP", color = Color(0xFFFFD978), fontWeight = FontWeight.Black, fontSize = 10.sp)
                    } else {
                        val icon = when {
                            item.type.equals("chapter", true) || item.type.equals("update", true) -> MaterialSymbols.Rounded.CollectionsBookmark
                            item.type.equals("follow", true) -> MaterialSymbols.Rounded.Person
                            item.type.equals("like", true) || item.type.equals("comment", true) || item.type.equals("reply", true) -> MaterialSymbols.Rounded.Favorite
                            item.type.contains("reward", true) || item.title.contains("مكاف", true) -> MaterialSymbols.Rounded.AttachMoney
                            else -> null
                        }
                        if (icon != null) {
                            Icon(icon, contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(21.dp))
                        } else {
                            Icon(painterResource(eu.kanade.tachiyomi.R.drawable.ic_notification_bell), contentDescription = null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, modifier = Modifier.weight(1f), color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!item.isRead) Surface(shape = CircleShape, color = MslDesignTokens.accent) { Spacer(Modifier.size(8.dp)) }
                }
                Text(item.body, color = MslDesignTokens.textSecondary, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(formatNotificationTime(item.createdAt), color = MslDesignTokens.textMuted, fontSize = 11.sp)
            }
        }
    }
}

private fun communityTitle(type: String): String = when (type) {
    "chapter" -> "فصل جديد"
    "comment" -> "تعليق جديد"
    "reply" -> "رد جديد"
    "like" -> "إعجاب جديد"
    "follow" -> "متابعة جديدة"
    "moderation" -> "إشعار من الإدارة"
    else -> "إشعار مجتمع"
}

private fun formatNotificationTime(createdAt: String): String = runCatching {
    val elapsedSeconds = ((System.currentTimeMillis() - Instant.parse(createdAt).toEpochMilli()) / 1000L).coerceAtLeast(0L)
    when {
        elapsedSeconds < 60 -> "الآن"
        elapsedSeconds < 3600 -> "منذ ${elapsedSeconds / 60} دقيقة"
        elapsedSeconds < 86400 -> "منذ ${elapsedSeconds / 3600} ساعة"
        elapsedSeconds < 604800 -> "منذ ${elapsedSeconds / 86400} يوم"
        else -> createdAt.take(10)
    }
}.getOrDefault("")
