package eu.kanade.tachiyomi.mslime

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Done
import mihon.icons.materialsymbols.rounded.DoneAll
import mihon.icons.materialsymbols.rounded.Image
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.PushPin
import mihon.icons.materialsymbols.rounded.Schedule
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class MslChatScreen(private val conversationId: String) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MslThemed { MslChatContent(conversationId, navigator) }
    }
}

private val ChatReactionEmojis = listOf("😂", "❤️", "😎", "😭", "🔥", "😒", "😡")

private const val EDIT_WINDOW_MS = 24L * 60 * 60 * 1000

private data class PendingPayload(val text: String?, val image: Uri?, val replyId: String?)

private val ReportReasons = listOf("spam" to "رسائل مزعجة", "harassment" to "إساءة أو تحرش", "inappropriate" to "محتوى غير لائق", "other" to "سبب آخر")

/** Applies the user's wallpaper/theme (dark scheme + backdrop) around the conversation. */
@Composable
private fun MslChatContent(conversationId: String, navigator: Navigator) {
    val context = LocalContext.current
    remember { MslChatAppearance.ensureLoaded(context) }
    val appearance by MslChatAppearance.state.collectAsState()
    val theme = appearance.theme
    val wallpaper = appearance.wallpaper
    val base = MaterialTheme.colorScheme
    // Wallpapers and themes are dark: switch the whole chat to the dark palette so every token stays legible.
    val scheme = if (theme != null || wallpaper != null) {
        base.copy(
            background = Color(0xFF0A0F12),
            surface = Color(0xFF11191E),
            onBackground = Color(0xFFF1F5EF),
            onSurface = Color(0xFFF1F5EF),
            surfaceVariant = Color(0xFF202E36),
            onSurfaceVariant = Color(0xFFBDC9C2),
        )
    } else {
        base
    }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalChatTheme provides theme) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                ChatBackdrop(wallpaper = wallpaper, theme = theme, modifier = Modifier.fillMaxSize())
                MslChatContentInner(conversationId, navigator)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MslChatContentInner(conversationId: String, navigator: Navigator) {
    val context = LocalContext.current
    val chatTheme = LocalChatTheme.current
    val chatAppearance by MslChatAppearance.state.collectAsState()
    val hasWallpaper = chatAppearance.wallpaperId != null
    var showAppearance by remember { mutableStateOf(false) }
    var awayCount by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val myId = remember { MslSupabase.uid(context) }

    val cachedMessages = remember(conversationId) { MslChatCache.messages(conversationId) }
    var detail by remember { mutableStateOf(MslChatCache.detail(conversationId)) }
    var members by remember { mutableStateOf(MslChatCache.members(conversationId).orEmpty()) }
    val messages = remember { mutableStateListOf<ChatMessage>().apply { cachedMessages?.let { addAll(it) } } }
    val openedAt = remember { System.currentTimeMillis() }
    val sendScale = remember { Animatable(1f) }
    val composerFocus = remember { FocusRequester() }
    val pending = remember { HashMap<String, PendingPayload>() }
    var loading by remember { mutableStateOf(cachedMessages == null) }
    var loadingMore by remember { mutableStateOf(false) }
    var endReached by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
    var editing by remember { mutableStateOf<ChatMessage?>(null) }
    var actionTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var viewerTarget by remember { mutableStateOf<ChatAttachment?>(null) }
    var reportTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var showCoinTransfer by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val connected by MslChatRealtime.connected.collectAsState()
    val presence by MslChatRealtime.presence.collectAsState()
    val directoryVersion by MslChatDirectory.version.collectAsState()

    fun toast(text: String?) {
        if (!text.isNullOrBlank()) Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    fun upsert(message: ChatMessage) {
        val byId = messages.indexOfFirst { it.id == message.id }
        val byClient = if (message.clientId != null) messages.indexOfFirst { it.clientId == message.clientId } else -1
        val index = if (byId >= 0) byId else byClient
        if (index >= 0) {
            messages[index] = message
        } else {
            val merged = (messages + message).sortedByDescending { it.createdAt }
            messages.clear()
            messages.addAll(merged)
        }
    }

    fun react(target: ChatMessage, emoji: String) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.react(context, target.id, emoji) } }
            result.onSuccess { reactions ->
                val i = messages.indexOfFirst { it.id == target.id }
                if (i >= 0) messages[i] = messages[i].copy(reactions = reactions)
            }.onFailure { toast(it.message) }
        }
    }

    suspend fun refreshMeta() {
        val result = withContext(Dispatchers.IO) {
            runCatching { MslChatApi.detail(context, conversationId) to MslChatApi.members(context, conversationId) }
        }
        result.onSuccess { (d, m) ->
            detail = d
            members = m
            MslChatCache.putDetail(conversationId, d)
            MslChatCache.putMembers(conversationId, m)
            MslChatDirectory.ensureUsers(context, m.map { it.userId } + d.otherUserId)
            if (d.isGroup) MslChatDirectory.ensureGroupAvatars(context, listOf(conversationId))
        }.onFailure {
            loadError = it.message
        }
    }

    suspend fun refreshMessages(reset: Boolean) {
        val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.messages(context, conversationId, null, 40) } }
        result.onSuccess { list ->
            if (reset) {
                val local = messages.filter { it.sendState != 0 }
                messages.clear()
                messages.addAll(list)
                messages.addAll(local)
                endReached = list.size < 40
            } else {
                list.forEach(::upsert)
            }
            MslChatCache.putMessages(conversationId, messages.toList())
            MslChatDirectory.ensureUsers(context, list.map { it.senderId })
            loadError = null
        }.onFailure { loadError = it.message }
        withContext(Dispatchers.IO) { runCatching { MslChatApi.markRead(context, conversationId) } }
        MslChatRealtime.refreshUnread()
    }

    suspend fun loadMore() {
        val oldest = messages.lastOrNull { it.sendState == 0 } ?: return
        loadingMore = true
        val before = Instant.ofEpochMilli(oldest.createdAt + 1).toString()
        val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.messages(context, conversationId, before, 40) } }
        result.onSuccess { list ->
            list.forEach(::upsert)
            if (list.size < 40) endReached = true
            MslChatDirectory.ensureUsers(context, list.map { it.senderId })
        }
        loadingMore = false
    }

    fun doSend(clientId: String, payload: PendingPayload) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val uploaded = payload.image?.let { MslChatApi.uploadImage(context, conversationId, it) }
                    MslChatApi.send(context, conversationId, payload.text, payload.replyId, clientId, listOfNotNull(uploaded))
                }
            }
            result.onSuccess {
                pending.remove(clientId)
                upsert(it)
                if (detail?.requestStatus != null) refreshMeta()
            }.onFailure { failure ->
                val index = messages.indexOfFirst { it.clientId == clientId }
                if (index >= 0) messages[index] = messages[index].copy(sendState = 2)
                toast(failure.message)
            }
        }
    }

    fun sendNow(text: String?, image: Uri?) {
        val clientId = UUID.randomUUID().toString()
        val reply = replyTo
        val payload = PendingPayload(text?.takeIf { it.isNotBlank() }, image, reply?.id)
        pending[clientId] = payload
        messages.add(
            0,
            ChatMessage(
                id = "local-$clientId",
                conversationId = conversationId,
                senderId = myId,
                kind = "user",
                body = payload.text,
                createdAt = System.currentTimeMillis(),
                editedAt = null,
                deleted = false,
                clientId = clientId,
                reply = reply?.let { ChatReply(it.id, it.senderId, it.body, it.deleted, it.attachments.isNotEmpty()) },
                attachments = if (image != null) listOf(ChatAttachment("pending", 1, 1)) else emptyList(),
                sendState = 1,
            ),
        )
        replyTo = null
        doSend(clientId, payload)
        scope.launch { listState.animateScrollToItem(0) }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) sendNow(input.takeIf { it.isNotBlank() }, uri).also { input = "" }
    }

    DisposableEffect(conversationId) {
        MslChatRealtime.start(context)
        MslChatRealtime.openChat(conversationId)
        onDispose {
            MslChatCache.putMessages(conversationId, messages.toList())
            MslChatRealtime.setTyping(conversationId, false)
            MslChatRealtime.closeChat(conversationId)
            MslChatRealtime.refreshUnread()
        }
    }

    LaunchedEffect(conversationId) {
        // Cached screens paint instantly; everything below refreshes silently, and both calls run in parallel.
        coroutineScope {
            val meta = async { refreshMeta() }
            val latest = async { refreshMessages(reset = cachedMessages == null) }
            meta.await()
            latest.await()
        }
        loading = false
    }

    LaunchedEffect(conversationId) {
        MslChatRealtime.events.collect { event ->
            when (event) {
                is ChatEvent.Connected -> {
                    refreshMeta()
                    refreshMessages(reset = false)
                }

                is ChatEvent.Broadcast -> {
                    val data = event.data
                    if (data.optString("conversation_id") != conversationId) return@collect
                    when (event.name) {
                        "message_new", "message_updated" -> {
                            val raw = data.optJSONObject("message") ?: return@collect
                            val message = MslChatApi.parseMessage(raw)
                            upsert(message)
                            MslChatDirectory.ensureUsers(context, listOf(message.senderId))
                            if (event.name == "message_new" && message.senderId != myId) {
                                withContext(Dispatchers.IO) { runCatching { MslChatApi.markRead(context, conversationId) } }
                                if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0) else awayCount++
                            }
                        }

                        "receipt" -> {
                            val user = data.optString("user_id")
                            val delivered = chatTime(data.optString("delivered_at"))
                            val read = chatTime(data.optString("read_at"))
                            members = members.map {
                                if (it.userId != user) it else it.copy(
                                    deliveredAt = maxOf(it.deliveredAt, delivered ?: 0L),
                                    readAt = maxOf(it.readAt, read ?: 0L),
                                )
                            }
                        }

                        "reaction_updated" -> {
                            val id = data.optString("message_id")
                            val reactions = MslChatApi.parseReactions(data.optJSONObject("reactions"))
                            val i = messages.indexOfFirst { it.id == id }
                            if (i >= 0) messages[i] = messages[i].copy(reactions = reactions)
                        }

                        "conversation_updated", "request_updated" -> refreshMeta()
                        "conversation_removed" -> navigator.pop()
                    }
                }
            }
        }
    }

    LaunchedEffect(replyTo) {
        if (replyTo != null) runCatching { composerFocus.requestFocus() }
    }

    LaunchedEffect(input, editing) {
        if (input.isNotBlank() && editing == null) {
            MslChatRealtime.setTyping(conversationId, true)
            delay(3_000)
        }
        MslChatRealtime.setTyping(conversationId, false)
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (messages.isNotEmpty() && last >= messages.size - 3 && !endReached && !loadingMore && !loading) loadMore()
        }
    }

    // ───────────── derived state ─────────────
    val d = detail
    val room = presence[conversationId].orEmpty()
    val other = d?.otherUserId
    val typingIds = room.filter { it.key != myId && it.value }.keys.toList()
    val typingNames = typingIds.map { MslChatDirectory.name(it) }
    val otherBrief = remember(other, directoryVersion) { MslChatDirectory.user(other) }
    val title = if (d?.isGroup == true) d.title.orEmpty() else otherBrief?.name ?: d?.title ?: "…"
    val subtitle = when {
        d == null -> ""
        typingNames.isNotEmpty() -> if (d.isGroup) {
            if (typingNames.size == 1) "${typingNames.first()} يكتب الآن…" else "عدة أعضاء يكتبون الآن…"
        } else {
            "يكتب الآن…"
        }

        d.isGroup -> "${d.memberCount} عضو" + (room.size.takeIf { it > 0 }?.let { " • $it متصل" } ?: "")
        other != null && room.containsKey(other) -> "متصل الآن"
        else -> chatLastSeen(otherBrief?.lastSeen)
    }
    val subtitleLive = subtitle == "متصل الآن" || subtitle.endsWith("يكتب الآن…") || subtitle.endsWith("يكتبون الآن…")

    fun statusOf(message: ChatMessage): Int {
        if (message.sendState == 2) return -1
        if (message.sendState == 1) return 0
        val others = members.filter { it.userId != myId }
        if (others.isEmpty()) return 1
        val delivered = others.minOf { maxOf(it.deliveredAt, it.readAt) }
        val read = others.minOf { it.readAt }
        return when {
            read >= message.createdAt -> 3
            delivered >= message.createdAt -> 2
            else -> 1
        }
    }

    fun openHeader() {
        val current = detail ?: return
        if (current.isGroup) navigator.push(MslGroupInfoScreen(conversationId)) else current.otherUserId?.let { navigator.push(MslSocialProfileScreen(it)) }
    }

    ChatScreenFrame(transparent = true) {
        // Header
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (hasWallpaper) Modifier.background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))) else Modifier,
                )
                .padding(horizontal = 4.dp, vertical = 3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = navigator::pop) { MslSvgIcon(MslSvgIcons.Back, "رجوع", tint = MslDesignTokens.textPrimary) }
                Row(
                    Modifier.weight(1f).clickable(onClick = ::openHeader),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (d?.isGroup == true) ChatGroupAvatar(conversationId, 42.dp) else ChatUserAvatar(other, 42.dp, online = other != null && room.containsKey(other))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (typingNames.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ChatTypingDots(MslDesignTokens.success, dotSize = 4.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(subtitle, color = MslDesignTokens.success, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else if (subtitle.isNotBlank()) {
                            Text(subtitle, color = if (subtitleLive) MslDesignTokens.success else MslDesignTokens.textMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(MaterialSymbols.Rounded.MoreVert, "المزيد", tint = MslDesignTokens.textSecondary) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("الخلفية والثيم") },
                            onClick = { menuOpen = false; showAppearance = true },
                        )
                        DropdownMenuItem(
                            text = { Text(if (d?.isGroup == true) "معلومات المجتمع" else "الملف الشخصي") },
                            onClick = { menuOpen = false; openHeader() },
                        )
                        DropdownMenuItem(
                            text = { Text(if (d?.muted == true) "إلغاء الكتم" else "كتم الإشعارات") },
                            onClick = {
                                menuOpen = false
                                scope.launch {
                                    withContext(Dispatchers.IO) { runCatching { MslChatApi.setMuted(context, conversationId, d?.muted != true) } }
                                    refreshMeta()
                                }
                            },
                        )
                        if (d?.isGroup == true) {
                            DropdownMenuItem(text = { Text("مغادرة المجتمع", color = MslDesignTokens.danger) }, onClick = { menuOpen = false; confirmLeave = true })
                        } else {
                            DropdownMenuItem(text = { Text("حظر المستخدم", color = MslDesignTokens.danger) }, onClick = { menuOpen = false; confirmBlock = true })
                            DropdownMenuItem(
                                text = { Text("حذف المحادثة") },
                                onClick = {
                                    menuOpen = false
                                    scope.launch {
                                        withContext(Dispatchers.IO) { runCatching { MslChatApi.hide(context, conversationId) } }
                                        navigator.pop()
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (MslWallet.enabled && d?.isGroup != true) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 56.dp, end = 8.dp, bottom = 1.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { showCoinTransfer = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) {
                        Text("إرسال عملات", color = MslDesignTokens.accentBright, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }

        if (!connected) {
            Row(
                Modifier.fillMaxWidth().background(MslDesignTokens.warning.copy(alpha = 0.14f)).padding(horizontal = 16.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 2.dp, color = MslDesignTokens.warning)
                Spacer(Modifier.width(8.dp))
                Text("لا يوجد اتصال لحظي… تتم إعادة المحاولة", color = MslDesignTokens.warning, fontSize = 12.sp)
            }
        }

        d?.pinned?.let { pinned ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .background((chatTheme?.chrome ?: MslDesignTokens.surface).copy(alpha = if (hasWallpaper) 0.92f else 1f))
                    .clickable {
                        val index = messages.indexOfFirst { it.id == pinned.id }
                        if (index >= 0) scope.launch { listState.animateScrollToItem(index) } else toast("الرسالة المثبتة أقدم من الرسائل المحمّلة.")
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MaterialSymbols.Rounded.PushPin, null, Modifier.size(16.dp), tint = MslDesignTokens.accentBright)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("رسالة مثبتة", color = MslDesignTokens.accentBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(
                        pinned.body ?: if (pinned.attachments.isNotEmpty()) "📷 صورة" else "",
                        color = MslDesignTokens.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = MslDesignTokens.accentBright)
                loadError != null && messages.isEmpty() -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(loadError.orEmpty(), color = MslDesignTokens.danger, fontSize = 13.sp)
                    OutlinedButton(onClick = { scope.launch { loading = true; refreshMeta(); refreshMessages(true); loading = false } }) { Text("إعادة المحاولة") }
                }

                messages.isEmpty() -> ChatEmptyState("ابدأ المحادثة", "أرسل أول رسالة الآن.")
                else -> LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (typingIds.isNotEmpty()) {
                        item(key = "typing-indicator") {
                            ChatAppear(enabled = true, fromEnd = false) {
                                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Bottom) {
                                    ChatUserAvatar(typingIds.first(), 28.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp),
                                        color = chatTheme?.other ?: MslDesignTokens.surfaceRaised,
                                    ) {
                                        ChatTypingDots(MslDesignTokens.textMuted, modifier = Modifier.padding(horizontal = 15.dp, vertical = 14.dp))
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(messages, key = { _, m -> m.clientId ?: m.id }) { index, message ->
                        val older = messages.getOrNull(index + 1)
                        val newDay = older == null || dayKey(older.createdAt) != dayKey(message.createdAt)
                        Column(Modifier.animateItem()) {
                            if (newDay) ChatDaySeparator(chatDayLabel(message.createdAt))
                            if (message.isSystem) {
                                ChatSystemLine(message.body.orEmpty())
                            } else {
                                val mine = message.senderId == myId
                                ChatSwipeToReply(
                                    enabled = !message.deleted && message.sendState == 0 && d?.canSend != false,
                                    onReply = { editing = null; replyTo = message },
                                ) {
                                ChatAppear(enabled = message.sendState != 0 || message.createdAt >= openedAt - 1500, fromEnd = mine) {
                                    ChatBubble(
                                        message = message,
                                        mine = mine,
                                        showSender = !mine && d?.isGroup == true,
                                        myId = myId,
                                        onReact = { emoji -> react(message, emoji) },
                                        status = if (mine) statusOf(message) else 1,
                                        onLongPress = { if (!message.deleted && message.sendState == 0) actionTarget = message },
                                        onImage = { viewerTarget = it },
                                        onRetry = {
                                            val clientId = message.clientId
                                            val payload = clientId?.let { pending[it] }
                                            if (clientId != null && payload != null) {
                                                val i = messages.indexOfFirst { it.clientId == clientId }
                                                if (i >= 0) messages[i] = messages[i].copy(sendState = 1)
                                                doSend(clientId, payload)
                                            }
                                        },
                                        onReplyClick = { replyId ->
                                            val i = messages.indexOfFirst { it.id == replyId }
                                            if (i >= 0) scope.launch { listState.animateScrollToItem(i) }
                                        },
                                    )
                                }
                                }
                            }
                        }
                    }
                    if (loadingMore) {
                        item(key = "loading-more") {
                            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MslDesignTokens.accentBright)
                            }
                        }
                    }
                }
            }
            val showJump by remember { derivedStateOf { listState.firstVisibleItemIndex > 3 } }
            LaunchedEffect(showJump) { if (!showJump) awayCount = 0 }
            if (showJump) {
                Box(Modifier.align(Alignment.BottomEnd).padding(14.dp)) {
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background((chatTheme?.chrome ?: MslDesignTokens.surfaceRaised).copy(alpha = 0.96f))
                            .border(1.dp, MslDesignTokens.border, CircleShape)
                            .clickable { scope.launch { listState.animateScrollToItem(0) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("⌄", color = chatTheme?.accent ?: MslDesignTokens.accentBright, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    if (awayCount > 0) ChatCountBadge(awayCount, Modifier.align(Alignment.TopEnd))
                }
            }
        }

        // Composer
        Column(
            Modifier
                .fillMaxWidth()
                .background((chatTheme?.chrome ?: MslDesignTokens.surface).copy(alpha = if (hasWallpaper) 0.94f else 1f))
                .animateContentSize()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            val isRecipientOfRequest = d != null && d.requestStatus == "pending" && d.requesterId != myId
            val requesterDeclined = d != null && d.requestStatus == "declined" && d.requesterId == myId
            val staff = d?.isStaff == true
            val blockedByRule = d != null && d.isGroup && ((d.onlyAdminsSend && !staff) || !d.canSend)
            val mutedByStaff = d != null && !d.canSend
            val canAttach = d != null && !(d.isGroup && !d.membersCanSendImages && !staff) &&
                !(d.requestStatus == "pending" && d.requesterId == myId)

            when {
                d == null -> Unit
                isRecipientOfRequest -> Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "هذا المستخدم ليس في قائمة أصدقائك. اقبل الطلب إن رغبت بالمراسلة، أو ارفضه، أو احظره.",
                        color = MslDesignTokens.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val failure = withContext(Dispatchers.IO) { runCatching { MslChatApi.respondRequest(context, conversationId, true) }.exceptionOrNull()?.message }
                                    toast(failure)
                                    MslChatRealtime.refreshUnread()
                                    refreshMeta()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
                        ) { Text("قبول", fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { runCatching { MslChatApi.respondRequest(context, conversationId, false) } }
                                    MslChatRealtime.refreshUnread()
                                    navigator.pop()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("رفض", color = MslDesignTokens.textSecondary) }
                        OutlinedButton(onClick = { confirmBlock = true }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                            Text("حظر", color = MslDesignTokens.danger)
                        }
                    }
                }

                requesterDeclined -> ChatComposerNotice("تم رفض طلب المراسلة. يمكنك المحاولة مجدداً بعد أسبوع.")
                blockedByRule && mutedByStaff -> ChatComposerNotice("منعك مشرف المجتمع من الكتابة.")
                blockedByRule -> ChatComposerNotice("الكتابة في هذا المجتمع مقتصرة على المشرفين.")
                else -> {
                    if (d.requestStatus == "pending" && d.requesterId == myId) {
                        Text(
                            "طلب مراسلة بانتظار القبول (${d.requestSentCount}/3 رسائل) — لا تُرسل الصور قبل القبول.",
                            color = MslDesignTokens.warning,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                    val reply = replyTo
                    val edit = editing
                    if (reply != null || edit != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(3.dp).height(32.dp).background(MslDesignTokens.accentBright, RoundedCornerShape(2.dp)))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (edit != null) "تعديل الرسالة" else "رد على ${MslChatDirectory.name(reply?.senderId)}",
                                    color = MslDesignTokens.accentBright,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    (edit ?: reply)?.body ?: "📷 صورة",
                                    color = MslDesignTokens.textMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { replyTo = null; if (editing != null) { editing = null; input = "" } }) {
                                Icon(MaterialSymbols.Rounded.Close, "إلغاء", tint = MslDesignTokens.textMuted)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        if (canAttach && editing == null) {
                            IconButton(onClick = { imagePicker.launch("image/*") }) {
                                Icon(MaterialSymbols.Rounded.Image, "إرسال صورة", tint = MslDesignTokens.accentBright)
                            }
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .background(chatTheme?.input ?: MslDesignTokens.surfaceHighest, RoundedCornerShape(22.dp))
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                        ) {
                            if (input.isEmpty()) Text("اكتب رسالة…", color = MslDesignTokens.textMuted, fontSize = 15.sp)
                            BasicTextField(
                                value = input,
                                onValueChange = { input = it.take(4000) },
                                maxLines = 5,
                                textStyle = TextStyle(color = MslDesignTokens.textPrimary, fontSize = 15.sp, lineHeight = 22.sp),
                                cursorBrush = SolidColor(MslDesignTokens.accentBright),
                                modifier = Modifier.fillMaxWidth().focusRequester(composerFocus),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        val canSubmit = input.isNotBlank() && !busy
                        val sendBackground by animateColorAsState(
                            if (canSubmit) (chatTheme?.mine ?: MslDesignTokens.accent) else (chatTheme?.input ?: MslDesignTokens.surfaceHighest),
                            animationSpec = androidx.compose.animation.core.tween(220),
                            label = "send-bg",
                        )
                        val sendIconTint = chatTheme?.onMine ?: Color(0xFF10170A)
                        IconButton(
                            onClick = {
                                scope.launch {
                                    sendScale.animateTo(0.78f, tween(70))
                                    sendScale.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
                                }
                                val text = input.trim()
                                val target = editing
                                if (target != null) {
                                    busy = true
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.edit(context, target.id, text) } }
                                        result.onSuccess { upsert(it); editing = null; input = "" }.onFailure { toast(it.message) }
                                        busy = false
                                    }
                                } else {
                                    input = ""
                                    sendNow(text, null)
                                }
                            },
                            enabled = canSubmit,
                            modifier = Modifier
                                .size(44.dp)
                                .graphicsLayer { scaleX = sendScale.value; scaleY = sendScale.value }
                                .clip(CircleShape)
                                .background(sendBackground),
                        ) {
                            if (editing != null) {
                                Icon(MaterialSymbols.Rounded.Done, "حفظ", tint = sendIconTint)
                            } else {
                                Icon(
                                    painterResource(R.drawable.ic_msl_send),
                                    "إرسال",
                                    modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = 180f },
                                    tint = if (canSubmit) sendIconTint else MslDesignTokens.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ───────────── dialogs ─────────────
    if (showAppearance) ChatAppearanceSheet(onDismiss = { showAppearance = false })
    actionTarget?.let { target ->
        val mine = target.senderId == myId
        val senderRole = members.firstOrNull { it.userId == target.senderId }?.role ?: "member"
        val myRole = d?.myRole ?: "member"
        val canDelete = mine || (d?.isGroup == true && d.isStaff && roleRank(myRole) > roleRank(senderRole))
        val canPin = d != null && (!d.isGroup || d.isStaff) && target.kind == "user"
        val canEdit = mine && target.body != null && System.currentTimeMillis() - target.createdAt < EDIT_WINDOW_MS
        val isPinned = d?.pinned?.id == target.id
        val myReaction = target.reactions.entries.firstOrNull { myId in it.value }?.key
        fun action(label: String, danger: Boolean = false, onClick: () -> Unit) = Triple(label, danger, onClick)
        val actions = buildList<Triple<String, Boolean, () -> Unit>> {
            add(action("رد") { actionTarget = null; replyTo = target; editing = null })
            if (target.body != null) add(
                action("نسخ النص") {
                    clipboard.setText(AnnotatedString(target.body))
                    actionTarget = null
                },
            )
            if (canEdit) add(action("تعديل") { actionTarget = null; replyTo = null; editing = target; input = target.body.orEmpty() })
            if (canPin) add(
                action(if (isPinned) "إلغاء التثبيت" else "تثبيت الرسالة") {
                    actionTarget = null
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) {
                            runCatching { MslChatApi.pin(context, conversationId, if (isPinned) null else target.id) }.exceptionOrNull()?.message
                        }
                        toast(failure)
                        refreshMeta()
                    }
                },
            )
            if (canDelete) add(
                action("حذف الرسالة", danger = true) {
                    actionTarget = null
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) { runCatching { MslChatApi.delete(context, target.id) }.exceptionOrNull()?.message }
                        toast(failure)
                    }
                },
            )
            if (!mine) add(action("إبلاغ عن الرسالة", danger = true) { actionTarget = null; reportTarget = target })
        }
        Dialog(onDismissRequest = { actionTarget = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChatReactionBar(selected = myReaction) { emoji ->
                    actionTarget = null
                    react(target, emoji)
                }
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MslDesignTokens.surfaceRaised,
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, MslDesignTokens.border),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        val preview = target.body ?: if (target.attachments.isNotEmpty()) "📷 صورة" else ""
                        if (preview.isNotBlank()) {
                            Text(
                                preview,
                                color = MslDesignTokens.textMuted,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                            )
                            HorizontalDivider(color = MslDesignTokens.border.copy(alpha = 0.6f))
                        }
                        actions.forEachIndexed { index, (label, danger, run) ->
                            if (index > 0) HorizontalDivider(color = MslDesignTokens.border.copy(alpha = 0.4f), modifier = Modifier.padding(horizontal = 16.dp))
                            ChatActionRow(label, danger = danger, onClick = run)
                        }
                    }
                }
            }
        }
    }

    reportTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text("سبب البلاغ") },
            text = {
                Column {
                    ReportReasons.forEach { (code, label) ->
                        TextButton(
                            onClick = {
                                reportTarget = null
                                scope.launch {
                                    val failure = withContext(Dispatchers.IO) {
                                        runCatching { MslChatApi.reportMessage(context, target.id, code) }.exceptionOrNull()?.message
                                    }
                                    toast(failure ?: "تم إرسال البلاغ إلى فريق الإشراف.")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(label, color = MslDesignTokens.textPrimary) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { reportTarget = null }) { Text("إلغاء") } },
        )
    }

    if (confirmBlock) {
        AlertDialog(
            onDismissRequest = { confirmBlock = false },
            title = { Text("حظر ${title}؟") },
            text = { Text("لن يتمكن من مراسلتك أو متابعتك، وسيتم إلغاء المتابعة بينكما.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmBlock = false
                    val target = other ?: return@TextButton
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) { runCatching { MslChatApi.block(context, target) }.exceptionOrNull()?.message }
                        toast(failure ?: "تم حظر المستخدم.")
                        if (failure == null) navigator.pop()
                    }
                }) { Text("حظر", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text("إلغاء") } },
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("مغادرة المجتمع") },
            text = { Text("هل تريد مغادرة «$title»؟") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) { runCatching { MslChatApi.leave(context, conversationId) }.exceptionOrNull()?.message }
                        toast(failure)
                        if (failure == null) navigator.pop()
                    }
                }) { Text("مغادرة", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("إلغاء") } },
        )
    }

    viewerTarget?.let { attachment ->
        Dialog(onDismissRequest = { viewerTarget = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { viewerTarget = null }, contentAlignment = Alignment.Center) {
                ChatFullImage(attachment.path)
            }
        }
    }

    if (showCoinTransfer) {
        CoinTransferDialog(
            currentRecipientId = if (d?.isGroup == true) null else other,
            currentRecipientName = title,
            conversationId = conversationId,
            onDismiss = { showCoinTransfer = false },
            onSuccess = { result -> toast("تم إرسال ${result.amount} عملة إلى ${MslChatDirectory.name(result.recipientId)}.") },
        )
    }
}

@Composable
private fun CoinTransferDialog(
    currentRecipientId: String?,
    currentRecipientName: String,
    conversationId: String,
    onDismiss: () -> Unit,
    onSuccess: (MslWallet.TransferResult) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var friends by remember { mutableStateOf<List<ChatFriend>?>(null) }
    var friendError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<MslWallet.TransferStatus?>(null) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var selectedRecipient by remember(currentRecipientId) { mutableStateOf(currentRecipientId) }
    var search by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val results = withContext(Dispatchers.IO) {
            runCatching { MslWallet.transferStatus(context) } to runCatching { MslChatApi.friends(context) }
        }
        status = results.first.getOrNull()
        statusError = results.first.exceptionOrNull()?.message
        friends = results.second.getOrDefault(emptyList())
        MslChatDirectory.putFriends(friends.orEmpty())
        friendError = results.second.exceptionOrNull()?.message
        loading = false
    }

    LaunchedEffect(friends, currentRecipientId) {
        if (selectedRecipient == null) selectedRecipient = currentRecipientId ?: friends?.firstOrNull()?.userId
    }

    val recipients = buildList {
        currentRecipientId?.let { id ->
            add(ChatFriend(id, currentRecipientName.ifBlank { "المستخدم في هذه المحادثة" }, 1, "F", null))
        }
        friends.orEmpty().filterNot { it.userId == currentRecipientId }.forEach(::add)
    }
    val visibleRecipients = recipients.filter {
        search.isBlank() || it.name.contains(search.trim(), ignoreCase = true) || it.userId.contains(search.trim(), ignoreCase = true)
    }
    val maxAmount = status?.let { minOf(it.transferable, it.perTransferMax, it.dailyLeft) } ?: 0
    val amount = amountText.toIntOrNull()
    val canSend = !loading && !sending && status?.eligible == true && selectedRecipient != null && amount != null && amount in 1..maxAmount

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text("إرسال عملات") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (loading) {
                    Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MslDesignTokens.accentBright)
                    }
                } else if (status == null) {
                    Text(statusError ?: "تعذّر تحميل حالة المحفظة.", color = MslDesignTokens.danger, fontSize = 13.sp)
                }
                status?.let { wallet ->
                    Text("الرصيد: ${wallet.balance} عملة • القابل للإرسال: ${wallet.transferable}", color = MslDesignTokens.textSecondary, fontSize = 13.sp)
                    Text("حد العملية: ${wallet.perTransferMax} • المتبقي اليوم: ${wallet.dailyLeft}", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                    if (!wallet.eligible) {
                        Text("يتاح الإرسال بعد مرور ${wallet.minAccountDays} أيام على إنشاء الحساب.", color = MslDesignTokens.warning, fontSize = 13.sp)
                    }
                }
                Text("اختر المستلم", fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary, fontSize = 14.sp)
                if (friends.isNullOrEmpty() && currentRecipientId == null && !loading) {
                    Text(
                        friendError ?: "لا توجد أصدقاء متاحون للإرسال إليهم.",
                        color = MslDesignTokens.textMuted,
                        fontSize = 13.sp,
                    )
                } else {
                    if (recipients.size > 5) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("ابحث عن صديق") },
                        )
                    }
                    if (visibleRecipients.isEmpty()) {
                        Text("لا يوجد مستلم مطابق للبحث.", color = MslDesignTokens.textMuted, fontSize = 13.sp)
                    }
                    visibleRecipients.forEach { recipient ->
                        Row(
                            Modifier.fillMaxWidth().clickable { selectedRecipient = recipient.userId }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedRecipient == recipient.userId,
                                onClick = { selectedRecipient = recipient.userId },
                            )
                            Column {
                                Text(recipient.name, color = MslDesignTokens.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (recipient.userId == currentRecipientId) {
                                    Text("طرف هذه المحادثة", color = MslDesignTokens.textMuted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    if (friendError != null && currentRecipientId != null) {
                        Text("تعذّر تحميل قائمة الأصدقاء. يمكنك اختيار طرف هذه المحادثة فقط.", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter(Char::isDigit).take(4); error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("المبلغ بالعملات") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (amount != null && amount > maxAmount) {
                    Text("المتاح حاليًا لا يتجاوز $maxAmount عملة.", color = MslDesignTokens.warning, fontSize = 12.sp)
                }
                Text("يتطلب الإرسال صداقة متبادلة أو قبول طلب المحادثة. عملات البداية غير قابلة للإرسال.", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                error?.let { Text(it, color = MslDesignTokens.danger, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSend,
                onClick = {
                    val recipientId = selectedRecipient ?: return@TextButton
                    val sendAmount = amount ?: return@TextButton
                    sending = true
                    error = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val requestId = MslWallet.transferRequestId(context, recipientId, sendAmount)
                                MslWallet.sendCoins(
                                    context = context,
                                    recipientId = recipientId,
                                    amount = sendAmount,
                                    requestId = requestId,
                                    conversationId = conversationId.takeIf { recipientId == currentRecipientId },
                                )
                            }
                        }
                        result.onSuccess {
                            onSuccess(it)
                            onDismiss()
                        }.onFailure { error = it.message ?: "تعذّر إرسال العملات." }
                        sending = false
                    }
                },
            ) {
                if (sending) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("تأكيد الإرسال")
            }
        },
        dismissButton = { TextButton(enabled = !sending, onClick = onDismiss) { Text("إلغاء") } },
    )
}

private fun dayKey(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

@Composable
private fun ChatFullImage(path: String) {
    val context = LocalContext.current
    var bitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) { bitmap = withContext(Dispatchers.IO) { MslChatApi.loadImage(context, path) } }
    val image = bitmap
    if (image == null) {
        CircularProgressIndicator(color = Color.White)
    } else {
        Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

@Composable
private fun ChatDaySeparator(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(
            label,
            color = MslDesignTokens.textMuted,
            fontSize = 11.sp,
            modifier = Modifier
                .background(if (LocalChatTheme.current != null) Color.Black.copy(alpha = 0.42f) else MslDesignTokens.surface, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ChatSystemLine(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = MslDesignTokens.textMuted,
            fontSize = 11.sp,
            modifier = Modifier
                .background(if (LocalChatTheme.current != null) Color.Black.copy(alpha = 0.42f) else MslDesignTokens.surfaceHighest.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ChatComposerNotice(text: String) {
    Text(text, color = MslDesignTokens.textMuted, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(16.dp))
}

@Composable
internal fun ChatActionRow(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        color = if (danger) MslDesignTokens.danger else MslDesignTokens.textPrimary,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubble(
    message: ChatMessage,
    mine: Boolean,
    showSender: Boolean,
    myId: String,
    onReact: (String) -> Unit,
    status: Int,
    onLongPress: () -> Unit,
    onImage: (ChatAttachment) -> Unit,
    onRetry: () -> Unit,
    onReplyClick: (String) -> Unit,
) {
    // A message that is only a picture is shown on its own: no bubble, no frame, no padding around it.
    val theme = LocalChatTheme.current
    val imageOnly = !message.deleted && message.attachments.isNotEmpty() && message.body.isNullOrBlank() && message.reply == null
    val hasImages = !message.deleted && message.attachments.isNotEmpty()
    val targetBubbleColor = when {
        message.deleted -> if (theme != null) Color.Black.copy(alpha = 0.35f) else MslDesignTokens.surface
        imageOnly -> Color.Transparent
        mine -> theme?.mine ?: MslDesignTokens.accent
        else -> theme?.other ?: MslDesignTokens.surfaceRaised
    }
    val bubbleColor by animateColorAsState(targetBubbleColor, animationSpec = androidx.compose.animation.core.tween(350), label = "bubble-color")
    val accentColor = theme?.accent ?: MslDesignTokens.accentBright
    val textColor = when {
        imageOnly -> MslDesignTokens.textPrimary
        mine -> theme?.onMine ?: Color(0xFF10170A)
        else -> theme?.onOther ?: MslDesignTokens.textPrimary
    }
    val mutedColor = when {
        imageOnly -> MslDesignTokens.textMuted
        mine -> theme?.mineMuted ?: Color(0xFF3B4A22)
        else -> if (theme != null) theme.onOther.copy(alpha = 0.6f) else MslDesignTokens.textMuted
    }
    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (mine) 18.dp else 4.dp,
        bottomEnd = if (mine) 4.dp else 18.dp,
    )
    val sidePad = Modifier.padding(horizontal = 11.dp)

    @Composable
    fun Footer(onImageCorner: Boolean) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = if (onImageCorner) {
                Modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp)
            } else {
                Modifier
            },
        ) {
            val footerMuted = if (onImageCorner) Color.White.copy(alpha = 0.9f) else mutedColor
            if (message.editedAt != null && !message.deleted) Text("معدّلة", color = footerMuted, fontSize = 10.sp)
            Text(chatClock(message.createdAt), color = footerMuted, fontSize = 10.sp)
            if (mine && !message.deleted) {
                // The tick morphs (spring + fade) as the message goes sent → delivered → read.
                AnimatedContent(
                    targetState = status,
                    transitionSpec = {
                        (scaleIn(spring(dampingRatio = 0.55f, stiffness = 500f), initialScale = 0.4f) + fadeIn(tween(120))) togetherWith
                            (scaleOut(targetScale = 0.6f) + fadeOut(tween(90)))
                    },
                    label = "message-status",
                ) { current ->
                    when (current) {
                        -1 -> Text("فشل • اضغط للإعادة", color = MslDesignTokens.danger, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        0 -> Icon(MaterialSymbols.Rounded.Schedule, "جارٍ الإرسال", Modifier.size(13.dp), tint = footerMuted)
                        1 -> Icon(MaterialSymbols.Rounded.Done, "أُرسلت", Modifier.size(14.dp), tint = footerMuted)
                        2 -> Icon(MaterialSymbols.Rounded.DoneAll, "وصلت", Modifier.size(15.dp), tint = footerMuted)
                        else -> Icon(
                            MaterialSymbols.Rounded.DoneAll,
                            "تمت قراءتها",
                            Modifier.size(15.dp),
                            tint = if (onImageCorner) Color(0xFF6CB4FF) else (theme?.tick ?: Color(0xFF1E6FD0)),
                        )
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (showSender) {
            ChatUserAvatar(message.senderId, 28.dp)
            Spacer(Modifier.width(6.dp))
        }
        Surface(
            shape = shape,
            color = bubbleColor,
            modifier = Modifier
                .widthIn(max = 290.dp)
                .combinedClickable(
                    onClick = { if (message.sendState == 2) onRetry() },
                    onLongClick = onLongPress,
                ),
        ) {
            Column {
                if (showSender && !imageOnly) {
                    Text(
                        MslChatDirectory.name(message.senderId),
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = sidePad.padding(top = 7.dp),
                    )
                }
                val reply = message.reply
                if (reply != null && !message.deleted) {
                    Row(
                        sidePad
                            .padding(top = 7.dp, bottom = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = if (mine) 0.10f else 0.18f))
                            .clickable { onReplyClick(reply.id) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Box(Modifier.width(3.dp).height(30.dp).background(if (mine) mutedColor else accentColor, RoundedCornerShape(2.dp)))
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Text(MslChatDirectory.name(reply.senderId), color = if (mine) textColor else accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(
                                when {
                                    reply.deleted -> "رسالة محذوفة"
                                    reply.body != null -> reply.body
                                    reply.hasImage -> "📷 صورة"
                                    else -> ""
                                },
                                color = textColor.copy(alpha = 0.8f),
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (message.deleted) {
                    Text(
                        "🚫 تم حذف هذه الرسالة",
                        color = MslDesignTokens.textMuted,
                        fontSize = 13.sp,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        modifier = sidePad.padding(vertical = 8.dp),
                    )
                } else {
                    message.attachments.forEachIndexed { index, attachment ->
                        val isPending = attachment.path == "pending"
                        // Alone: fully rounded picture. With a caption/reply: the picture runs edge to edge inside the bubble.
                        val imageShape = when {
                            imageOnly -> RoundedCornerShape(18.dp)
                            else -> RoundedCornerShape(0.dp)
                        }
                        Box(Modifier.padding(top = if (index == 0 && (reply != null || showSender)) 4.dp else 0.dp)) {
                            ChatImage(
                                path = if (isPending) null else attachment.path,
                                local = null,
                                width = attachment.width,
                                height = attachment.height,
                                shape = imageShape,
                                onClick = if (isPending) null else ({ onImage(attachment) }),
                            )
                            if (imageOnly && index == message.attachments.lastIndex) {
                                Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { Footer(onImageCorner = true) }
                            }
                        }
                    }
                    if (!message.body.isNullOrBlank()) {
                        Text(
                            message.body,
                            color = textColor,
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                            modifier = sidePad.padding(top = if (hasImages) 6.dp else if (reply == null && !showSender) 7.dp else 0.dp),
                        )
                    }
                }
                if (!imageOnly) {
                    Box(sidePad.padding(top = 2.dp, bottom = 6.dp).align(Alignment.End)) {
                        Footer(onImageCorner = false)
                    }
                }
            }
        }
    }
    if (message.reactions.isNotEmpty() && !message.deleted) {
        ChatReactionRow(
            reactions = message.reactions,
            myId = myId,
            alignEnd = mine,
            startInset = if (showSender) 34.dp else 0.dp,
            onReact = onReact,
        )
    }
    }
}

/** Reaction summary shown under a bubble: tidy pills (emoji + count), sorted by popularity, wrapping when needed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatReactionRow(
    reactions: Map<String, List<String>>,
    myId: String,
    alignEnd: Boolean,
    startInset: androidx.compose.ui.unit.Dp,
    onReact: (String) -> Unit,
) {
    val ordered = reactions.entries.sortedWith(
        compareByDescending<Map.Entry<String, List<String>>> { it.value.size }
            .thenBy { ChatReactionEmojis.indexOf(it.key) },
    )
    val reactionTheme = LocalChatTheme.current
    val accent = reactionTheme?.accent ?: MslDesignTokens.accentBright
    Row(
        Modifier.fillMaxWidth().padding(top = 3.dp, start = startInset, bottom = 2.dp, end = 2.dp),
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp, if (alignEnd) Alignment.End else Alignment.Start),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.widthIn(max = 290.dp),
        ) {
            ordered.forEach { (emoji, users) ->
                val own = myId in users
                key(emoji) {
                ChatPopIn {
                Row(
                    Modifier
                        .heightIn(min = 28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (own) accent.copy(alpha = 0.22f) else (reactionTheme?.other ?: MslDesignTokens.surfaceRaised))
                        .border(1.dp, if (own) accent else MslDesignTokens.border, RoundedCornerShape(50))
                        .clickable { onReact(emoji) }
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(emoji, fontSize = 15.sp)
                    Text(
                        users.size.toString(),
                        color = if (own) accent else MslDesignTokens.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                }
                }
            }
        }
    }
}

/** Floating reaction picker: seven evenly spaced, finger-sized targets that pop in one after another. */
@Composable
private fun ChatReactionBar(selected: String?, onPick: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(36.dp),
        color = MslDesignTokens.surfaceRaised,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, MslDesignTokens.border),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatReactionEmojis.forEachIndexed { index, emoji ->
                val appear = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    delay(index * 28L)
                    appear.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f))
                }
                val chosen = emoji == selected
                Box(
                    Modifier
                        .weight(1f)
                        .aspectRatio(1f)
                        .padding(2.dp)
                        .graphicsLayer {
                            val scale = appear.value * (if (chosen) 1.08f else 1f)
                            scaleX = scale
                            scaleY = scale
                            alpha = appear.value.coerceIn(0f, 1f)
                        }
                        .clip(CircleShape)
                        .background(if (chosen) MslDesignTokens.accent.copy(alpha = 0.25f) else Color.Transparent)
                        .then(if (chosen) Modifier.border(1.5.dp, MslDesignTokens.accentBright, CircleShape) else Modifier)
                        .clickable { onPick(emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emoji, fontSize = 26.sp)
                }
            }
        }
    }
}
