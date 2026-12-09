package eu.kanade.tachiyomi.mslime

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.PeopleAlt
import mihon.icons.materialsymbols.rounded.PushPin
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.rounded.Settings

class MslChatListScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MslThemed { MslChatListContent(navigator) }
    }
}

private val RefreshEvents = setOf(
    "message_new", "message_updated", "conversation_added", "conversation_updated", "conversation_removed", "request_updated",
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MslChatListContent(navigator: Navigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val signedIn = MslSupabase.uid(context).isNotBlank() && MslAuth.email(context).isNotBlank()
    val myId = MslSupabase.uid(context)
    val connected by MslChatRealtime.connected.collectAsState()
    val unread by MslChatRealtime.unread.collectAsState()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(MslChatCache.chats == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var chats by remember { mutableStateOf(MslChatCache.chats.orEmpty()) }
    var requests by remember { mutableStateOf(MslChatCache.requests.orEmpty()) }
    var friends by remember { mutableStateOf(MslChatCache.friends.orEmpty()) }
    var discover by remember { mutableStateOf<List<ChatDiscoverItem>>(emptyList()) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val seenIds = remember { HashSet<String>() }
    var leaveTarget by remember { mutableStateOf<ChatConversation?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    LaunchedEffect(signedIn) {
        if (signedIn) MslChatRealtime.start(context)
    }
    LaunchedEffect(Unit) {
        MslChatRealtime.events.collect { event ->
            when (event) {
                is ChatEvent.Connected -> reload++
                is ChatEvent.Broadcast -> if (event.name in RefreshEvents) reload++
            }
        }
    }

    LaunchedEffect(reload, tab, search, category, signedIn) {
        if (!signedIn) {
            loading = false
            return@LaunchedEffect
        }
        if (search.isNotBlank() || tab == 3) delay(250)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                when (tab) {
                    0 -> chats = MslChatApi.conversations(context, "chats", search)
                    1 -> requests = MslChatApi.conversations(context, "requests")
                    2 -> friends = MslChatApi.friends(context, search).also { MslChatDirectory.putFriends(it) }
                    else -> discover = MslChatApi.discover(context, search, category)
                }
                // Cheap secondary refresh keeps tab badges honest.
                if (tab != 1) requests = MslChatApi.conversations(context, "requests")
                Unit
            }
        }
        error = result.exceptionOrNull()?.message
        loading = false
        if (error == null) {
            if (tab == 0 && search.isBlank()) MslChatCache.chats = chats
            MslChatCache.requests = requests
            if (tab == 2 && search.isBlank()) MslChatCache.friends = friends
        }
        val all = chats + requests
        MslChatDirectory.ensureUsers(context, all.flatMap { listOf(it.otherUserId, it.lastSenderId) } + friends.map { it.userId })
        MslChatDirectory.ensureGroupAvatars(context, all.filter { it.isGroup }.map { it.id } + discover.map { it.id })
    }

    ChatScreenFrame {
        ChatHeaderBar(title = "المراسلة", onBack = navigator::pop) {
            IconButton(onClick = { navigator.push(MslCreateGroupScreen()) }) {
                Icon(MaterialSymbols.Rounded.PeopleAlt, "إنشاء مجتمع", tint = MslDesignTokens.accentBright)
            }
            IconButton(onClick = { showSettings = true }) {
                Icon(MaterialSymbols.Rounded.Settings, "إعدادات المراسلة", tint = MslDesignTokens.textSecondary)
            }
        }

        if (!signedIn) {
            ChatSignInGate()
            return@ChatScreenFrame
        }

        if (!connected) {
            Row(
                Modifier.fillMaxWidth().background(MslDesignTokens.warning.copy(alpha = 0.14f)).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp, color = MslDesignTokens.warning)
                Spacer(Modifier.width(8.dp))
                Text("جارٍ الاتصال بالخادم…", color = MslDesignTokens.warning, fontSize = 12.sp)
            }
        }

        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { ChatTabChip("المحادثات", tab == 0, unread.unread) { tab = 0; search = "" } }
            item { ChatTabChip("الطلبات", tab == 1, unread.requests) { tab = 1; search = "" } }
            item { ChatTabChip("الأصدقاء", tab == 2, 0) { tab = 2; search = "" } }
            item { ChatTabChip("المجتمعات", tab == 3, 0) { tab = 3; search = "" } }
        }

        if (tab != 1) {
            ChatSearchField(
                value = search,
                onChange = { search = it.take(60) },
                hint = when (tab) {
                    0 -> "ابحث في المحادثات"
                    2 -> "ابحث عن صديق"
                    else -> "ابحث عن مجتمع"
                },
            )
        }

        if (tab == 3) {
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { ChatTabChip("الكل", category.isBlank(), 0) { category = "" } }
                items(ChatCategories) { c -> ChatTabChip(c, category == c, 0) { category = c } }
            }
        }

        if (error != null) {
            Text(error.orEmpty(), color = MslDesignTokens.danger, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && chats.isEmpty() && requests.isEmpty() && friends.isEmpty() && discover.isEmpty() ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center), color = MslDesignTokens.accentBright)

                tab == 0 -> if (chats.isEmpty() && error == null) {
                    ChatEmptyState(
                        if (search.isBlank()) "لا توجد محادثات بعد" else "لا نتائج",
                        if (search.isBlank()) "تابع قارئاً ليردّ المتابعة فيصبحا صديقين، ثم ابدأ المحادثة من قائمة الأصدقاء." else "جرّب اسماً آخر.",
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(chats, key = { it.id }) { item ->
                            ChatStaggerIn(enabled = seenIds.add(item.id), index = chats.indexOf(item), modifier = Modifier.animateItem()) {
                            Column {
                            Box {
                                ChatConversationRow(
                                    item = item,
                                    myId = myId,
                                    onClick = { navigator.push(MslChatScreen(item.id)) },
                                    onLongClick = { menuFor = item.id },
                                )
                                DropdownMenu(expanded = menuFor == item.id, onDismissRequest = { menuFor = null }) {
                                    DropdownMenuItem(
                                        text = { Text(if (item.pinnedAt != null) "إلغاء التثبيت" else "تثبيت في الأعلى") },
                                        onClick = {
                                            menuFor = null
                                            scope.launch {
                                                val failure = withContext(Dispatchers.IO) {
                                                    runCatching { MslChatApi.setPinned(context, item.id, item.pinnedAt == null) }.exceptionOrNull()?.message
                                                }
                                                if (failure != null) Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
                                                reload++
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (item.muted) "إلغاء الكتم" else "كتم الإشعارات") },
                                        onClick = {
                                            menuFor = null
                                            scope.launch {
                                                withContext(Dispatchers.IO) { runCatching { MslChatApi.setMuted(context, item.id, !item.muted) } }
                                                reload++
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (item.isGroup) "مغادرة المجتمع" else "حذف المحادثة") },
                                        onClick = {
                                            menuFor = null
                                            if (item.isGroup) {
                                                leaveTarget = item
                                            } else {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) { runCatching { MslChatApi.hide(context, item.id) } }
                                                    MslChatRealtime.refreshUnread()
                                                    reload++
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                            HorizontalDivider(color = MslDesignTokens.border.copy(alpha = 0.5f), modifier = Modifier.padding(start = 82.dp))
                            }
                            }
                        }
                    }
                }

                tab == 1 -> if (requests.isEmpty()) {
                    ChatEmptyState("لا توجد طلبات مراسلة", "رسائل غير الأصدقاء تصل إلى هنا لتقرر قبولها أو رفضها.")
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(requests, key = { it.id }) { item ->
                            ChatRequestRow(
                                item = item,
                                onOpen = { navigator.push(MslChatScreen(item.id)) },
                                onAnswer = { accept ->
                                    scope.launch {
                                        val failure = withContext(Dispatchers.IO) {
                                            runCatching { MslChatApi.respondRequest(context, item.id, accept) }.exceptionOrNull()?.message
                                        }
                                        if (failure != null) Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
                                        MslChatRealtime.refreshUnread()
                                        reload++
                                        if (accept && failure == null) navigator.push(MslChatScreen(item.id))
                                    }
                                },
                            )
                            HorizontalDivider(color = MslDesignTokens.border.copy(alpha = 0.5f), modifier = Modifier.padding(start = 82.dp))
                        }
                    }
                }

                tab == 2 -> if (friends.isEmpty() && error == null) {
                    ChatEmptyState(
                        "لا يوجد أصدقاء بعد",
                        "تصبح صديقاً لمن تتابعه ويتابعك. ابحث عن قراء وتابعهم، وسيظهرون هنا عند ردّ المتابعة.",
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(friends, key = { it.userId }) { friend ->
                            ChatFriendRow(
                                friend = friend,
                                onProfile = { navigator.push(MslSocialProfileScreen(friend.userId)) },
                                onMessage = {
                                    scope.launch {
                                        val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.startDirect(context, friend.userId) } }
                                        result.onSuccess { navigator.push(MslChatScreen(it)) }
                                            .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
                                    }
                                },
                            )
                            HorizontalDivider(color = MslDesignTokens.border.copy(alpha = 0.5f), modifier = Modifier.padding(start = 82.dp))
                        }
                    }
                }

                else -> if (discover.isEmpty() && error == null) {
                    ChatEmptyState("لا توجد مجتمعات عامة", "أنشئ أول مجتمع حول اهتمامك وادعُ أصدقاءك إليه.")
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(discover, key = { it.id }) { group ->
                            ChatDiscoverRow(
                                group = group,
                                onAction = {
                                    scope.launch {
                                        val failure = withContext(Dispatchers.IO) {
                                            runCatching { if (!group.isMember) MslChatApi.joinGroup(context, group.id) }.exceptionOrNull()?.message
                                        }
                                        if (failure != null) {
                                            Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
                                        } else {
                                            reload++
                                            navigator.push(MslChatScreen(group.id))
                                        }
                                    }
                                },
                            )
                            HorizontalDivider(color = MslDesignTokens.border.copy(alpha = 0.5f), modifier = Modifier.padding(start = 82.dp))
                        }
                    }
                }
            }
        }
    }

    leaveTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { leaveTarget = null },
            title = { Text("مغادرة المجتمع") },
            text = { Text("هل تريد مغادرة «${target.title}»؟") },
            confirmButton = {
                TextButton(onClick = {
                    leaveTarget = null
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) { runCatching { MslChatApi.leave(context, target.id) }.exceptionOrNull()?.message }
                        if (failure != null) Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
                        MslChatRealtime.refreshUnread()
                        reload++
                    }
                }) { Text("مغادرة", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { leaveTarget = null }) { Text("إلغاء") } },
        )
    }
    if (showSettings) ChatSettingsDialog(onDismiss = { showSettings = false })
}

@Composable
private fun ChatSignInGate() {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("سجّل الدخول لاستخدام المراسلة", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(
            "المراسلة والمجتمعات متاحة للحسابات المرتبطة بـ Google حمايةً للمستخدمين من الحسابات المجهولة.",
            color = MslDesignTokens.textMuted,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        )
        Button(
            onClick = { MslAuth.startGoogle(context, MslSupabase.uid(context).isNotBlank()) },
            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
            shape = RoundedCornerShape(14.dp),
        ) { Text("المتابعة بحساب Google", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun ChatTabChip(label: String, selected: Boolean, badge: Int, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) MslDesignTokens.accentBright else MslDesignTokens.surface,
        border = BorderStroke(1.dp, if (selected) MslDesignTokens.accentBright else MslDesignTokens.border),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                color = if (selected) MslDesignTokens.background else MslDesignTokens.textSecondary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
            if (badge > 0) {
                Spacer(Modifier.width(6.dp))
                ChatCountBadge(badge)
            }
        }
    }
}

@Composable
internal fun ChatSearchField(value: String, onChange: (String) -> Unit, hint: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .background(MslDesignTokens.surface, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(MaterialSymbols.Rounded.Search, null, Modifier.size(20.dp), tint = MslDesignTokens.textMuted)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = MslDesignTokens.textMuted, fontSize = 14.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = MslDesignTokens.textPrimary, fontSize = 14.sp),
                cursorBrush = SolidColor(MslDesignTokens.accentBright),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatConversationRow(item: ChatConversation, myId: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val online = isRecentlySeen(item.otherLastSeen)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (item.pinnedAt != null) MslDesignTokens.surface.copy(alpha = 0.55f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.isGroup) ChatGroupAvatar(item.id, 54.dp) else ChatUserAvatar(item.otherUserId, 54.dp, online = online)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = MslDesignTokens.textPrimary,
                    fontWeight = if (item.unread > 0) FontWeight.ExtraBold else FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.muted) Text("  🔕", fontSize = 11.sp)
                if (item.pinnedAt != null) {
                    Spacer(Modifier.width(6.dp))
                    Icon(MaterialSymbols.Rounded.PushPin, "مثبتة", Modifier.size(14.dp), tint = MslDesignTokens.accentBright)
                }
            }
            val prefix = if (item.lastSenderId == myId && item.lastPreview != null) "أنت: " else ""
            Text(
                prefix + item.lastPreview.orEmpty(),
                color = if (item.unread > 0) MslDesignTokens.textPrimary else MslDesignTokens.textMuted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.requestStatus == "pending" && item.requesterId == myId) {
                Text("بانتظار قبول طلب المراسلة", color = MslDesignTokens.warning, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(chatListTime(item.lastAt), color = if (item.unread > 0) MslDesignTokens.accentBright else MslDesignTokens.textMuted, fontSize = 11.sp)
            if (item.unread > 0 && !item.muted) {
                ChatCountBadge(item.unread)
            } else if (item.unread > 0) {
                Box(Modifier.size(9.dp).background(MslDesignTokens.textMuted, RoundedCornerShape(50)))
            } else {
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun ChatRequestRow(item: ChatConversation, onOpen: () -> Unit, onAnswer: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChatUserAvatar(item.otherUserId, 50.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.lastPreview.orEmpty(), color = MslDesignTokens.textMuted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(chatListTime(item.lastAt), color = MslDesignTokens.textMuted, fontSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { onAnswer(true) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
            ) { Text("قبول", fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = { onAnswer(false) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) { Text("رفض", color = MslDesignTokens.textSecondary) }
        }
    }
}

@Composable
private fun ChatFriendRow(friend: ChatFriend, onProfile: () -> Unit, onMessage: () -> Unit) {
    val online = isRecentlySeen(friend.lastSeen)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        ChatUserAvatar(friend.userId, 50.dp, online = online, onClick = onProfile)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).clickable(onClick = onProfile), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(friend.name, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val status = chatLastSeen(friend.lastSeen).ifBlank { "المستوى ${friend.level} • ${friend.rank}" }
            Text(status, color = if (online) MslDesignTokens.success else MslDesignTokens.textMuted, fontSize = 12.sp)
        }
        Button(
            onClick = onMessage,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
        ) { Text("مراسلة", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
    }
}

@Composable
private fun ChatDiscoverRow(group: ChatDiscoverItem, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        ChatGroupAvatar(group.id, 54.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(group.title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!group.description.isNullOrBlank()) {
                Text(group.description, color = MslDesignTokens.textMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${group.memberCount} عضو" + (group.category?.let { " • $it" } ?: ""),
                color = MslDesignTokens.accentBright,
                fontSize = 11.sp,
            )
        }
        Button(
            onClick = onAction,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
        ) { Text(if (group.isMember) "فتح" else "انضمام", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
    }
}
