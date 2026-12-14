package eu.kanade.tachiyomi.mslime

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.MoreVert

// ───────────────────────── group info ─────────────────────────
class MslGroupInfoScreen(private val conversationId: String) : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MslThemed { MslGroupInfoContent(conversationId, navigator) }
    }
}

@Composable
private fun MslGroupInfoContent(conversationId: String, navigator: Navigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val myId = remember { MslSupabase.uid(context) }
    var detail by remember { mutableStateOf<ChatDetail?>(null) }
    var members by remember { mutableStateOf<List<ChatMember>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var showEdit by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var memberMenu by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var transferTarget by remember { mutableStateOf<String?>(null) }
    val version by MslChatDirectory.version.collectAsState()

    fun toast(text: String?) {
        if (!text.isNullOrBlank()) Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    LaunchedEffect(reload) {
        val result = withContext(Dispatchers.IO) {
            runCatching { MslChatApi.detail(context, conversationId) to MslChatApi.members(context, conversationId) }
        }
        result.onSuccess { (d, m) ->
            detail = d
            members = m
            error = null
            MslChatDirectory.ensureUsers(context, m.map { it.userId })
            MslChatDirectory.ensureGroupAvatars(context, listOf(conversationId))
        }.onFailure { error = it.message }
    }
    LaunchedEffect(Unit) {
        MslChatRealtime.events.collect { e ->
            if (e is ChatEvent.Broadcast && e.data.optString("conversation_id") == conversationId) {
                if (e.name == "conversation_removed") navigator.pop() else if (e.name == "conversation_updated") reload++
            }
        }
    }

    ChatScreenFrame {
        ChatHeaderBar("معلومات المجتمع", onBack = navigator::pop)
        val d = detail
        if (d == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (error != null) Text(error.orEmpty(), color = MslDesignTokens.danger) else CircularProgressIndicator(color = MslDesignTokens.accentBright)
            }
            return@ChatScreenFrame
        }
        val isOwner = d.myRole == "owner"
        val isAdmin = isOwner || d.myRole == "admin"
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChatGroupAvatar(conversationId, 96.dp)
                    Text(d.title.orEmpty(), color = MslDesignTokens.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    if (!d.description.isNullOrBlank()) {
                        Text(d.description, color = MslDesignTokens.textSecondary, fontSize = 13.sp, lineHeight = 20.sp)
                    }
                    Text(
                        "${d.memberCount} عضو • " + (if (d.visibility == "public") "مجتمع عام" else "مجتمع خاص") + (d.category?.let { " • $it" } ?: ""),
                        color = MslDesignTokens.accentBright,
                        fontSize = 12.sp,
                    )
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("كتم الإشعارات", color = MslDesignTokens.textPrimary, modifier = Modifier.weight(1f))
                        Switch(checked = d.muted, onCheckedChange = { value ->
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { MslChatApi.setMuted(context, conversationId, value) } }
                                reload++
                            }
                        })
                    }
                    if (isAdmin || d.membersCanInvite) {
                        Button(
                            onClick = { showAdd = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
                        ) { Text("دعوة الأصدقاء", fontWeight = FontWeight.Bold) }
                    }
                    if (isAdmin) {
                        OutlinedButton(onClick = { showEdit = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                            Text("تعديل المجتمع وصلاحياته", color = MslDesignTokens.textPrimary)
                        }
                    }
                    Text("الأعضاء", color = MslDesignTokens.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                }
            }
            items(members, key = { it.userId }) { member ->
                val brief = remember(member.userId, version) { MslChatDirectory.user(member.userId) }
                val isMe = member.userId == myId
                val canManage = !isMe && roleRank(d.myRole) > roleRank(member.role) && d.isStaff
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !isMe) { navigator.push(MslSocialProfileScreen(member.userId)) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChatUserAvatar(member.userId, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text((brief?.name ?: "مستخدم") + if (isMe) " (أنت)" else "", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val label = roleLabel(member.role) + if (!member.canSend) " • ممنوع من الكتابة" else ""
                        Text(label, color = if (member.role == "member") MslDesignTokens.textMuted else MslDesignTokens.accentBright, fontSize = 11.sp)
                    }
                    if (!isMe) {
                        Box {
                            IconButton(onClick = { memberMenu = member.userId }) { Icon(MaterialSymbols.Rounded.MoreVert, "خيارات", tint = MslDesignTokens.textMuted) }
                            DropdownMenu(expanded = memberMenu == member.userId, onDismissRequest = { memberMenu = null }) {
                                fun act(block: () -> Unit) {
                                    memberMenu = null
                                    scope.launch {
                                        val failure = withContext(Dispatchers.IO) { runCatching { block() }.exceptionOrNull()?.message }
                                        toast(failure)
                                        reload++
                                    }
                                }
                                if (isOwner && member.role != "owner") {
                                    DropdownMenuItem(text = { Text("نقل الملكية إليه") }, onClick = { memberMenu = null; transferTarget = member.userId })
                                }
                                if (canManage && isAdmin) {
                                    if (member.role != "admin" && isOwner) DropdownMenuItem(text = { Text("جعله مسؤولاً") }, onClick = { act { MslChatApi.setRole(context, conversationId, member.userId, "admin") } })
                                    if (member.role != "moderator") DropdownMenuItem(text = { Text("جعله مشرفاً") }, onClick = { act { MslChatApi.setRole(context, conversationId, member.userId, "moderator") } })
                                    if (member.role != "member") DropdownMenuItem(text = { Text("إعادته عضواً عادياً") }, onClick = { act { MslChatApi.setRole(context, conversationId, member.userId, "member") } })
                                }
                                if (canManage) {
                                    DropdownMenuItem(
                                        text = { Text(if (member.canSend) "منعه من الكتابة" else "السماح له بالكتابة") },
                                        onClick = { act { MslChatApi.setCanSend(context, conversationId, member.userId, !member.canSend) } },
                                    )
                                    DropdownMenuItem(text = { Text("إزالة من المجتمع", color = MslDesignTokens.danger) }, onClick = { act { MslChatApi.removeMember(context, conversationId, member.userId, false) } })
                                    DropdownMenuItem(text = { Text("حظر من المجتمع", color = MslDesignTokens.danger) }, onClick = { act { MslChatApi.removeMember(context, conversationId, member.userId, true) } })
                                }
                                DropdownMenuItem(
                                    text = { Text("إبلاغ عن العضو", color = MslDesignTokens.danger) },
                                    onClick = { act { MslChatApi.reportMember(context, conversationId, member.userId, "harassment") }; Toast.makeText(context, "تم إرسال البلاغ.", Toast.LENGTH_SHORT).show() },
                                )
                            }
                        }
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { confirm = "leave" }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Text("مغادرة المجتمع", color = MslDesignTokens.danger)
                    }
                    if (isOwner) {
                        OutlinedButton(onClick = { confirm = "delete" }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, MslDesignTokens.danger)) {
                            Text("حذف المجتمع نهائياً", color = MslDesignTokens.danger)
                        }
                    }
                }
            }
        }

        if (showEdit) GroupEditDialog(
            d,
            onDismiss = { showEdit = false },
            onSaved = {
                showEdit = false
                MslChatDirectory.invalidateGroupAvatar(conversationId)
                reload++
            },
        )
        if (showAdd) {
            FriendPickerDialog(
                title = "دعوة الأصدقاء",
                exclude = members.map { it.userId }.toSet(),
                onDismiss = { showAdd = false },
                onConfirm = { ids ->
                    showAdd = false
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.addMembers(context, conversationId, ids) } }
                        result.onSuccess { toast(if (it > 0) "تمت إضافة $it عضو." else "لم تتم إضافة أحد.") }.onFailure { toast(it.message) }
                        reload++
                    }
                },
            )
        }
        transferTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { transferTarget = null },
                title = { Text("نقل الملكية") },
                text = { Text("سيصبح ${MslChatDirectory.name(target)} مالك المجتمع وتتحول أنت إلى مسؤول.") },
                confirmButton = {
                    TextButton(onClick = {
                        transferTarget = null
                        scope.launch {
                            val failure = withContext(Dispatchers.IO) { runCatching { MslChatApi.transferOwnership(context, conversationId, target) }.exceptionOrNull()?.message }
                            toast(failure)
                            reload++
                        }
                    }) { Text("نقل", color = MslDesignTokens.danger) }
                },
                dismissButton = { TextButton(onClick = { transferTarget = null }) { Text("إلغاء") } },
            )
        }
        confirm?.let { action ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text(if (action == "delete") "حذف المجتمع" else "مغادرة المجتمع") },
                text = { Text(if (action == "delete") "سيُحذف المجتمع وكل رسائله لجميع الأعضاء ولا يمكن التراجع." else "هل تريد مغادرة هذا المجتمع؟") },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = null
                        scope.launch {
                            val failure = withContext(Dispatchers.IO) {
                                runCatching { if (action == "delete") MslChatApi.deleteGroup(context, conversationId) else MslChatApi.leave(context, conversationId) }.exceptionOrNull()?.message
                            }
                            toast(failure)
                            if (failure == null) {
                                MslChatRealtime.refreshUnread()
                                navigator.pop()
                            }
                        }
                    }) { Text(if (action == "delete") "حذف" else "مغادرة", color = MslDesignTokens.danger) }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("إلغاء") } },
            )
        }
    }
}

@Composable
private fun GroupEditDialog(detail: ChatDetail, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(detail.title.orEmpty()) }
    var description by remember { mutableStateOf(detail.description.orEmpty()) }
    var isPublic by remember { mutableStateOf(detail.visibility == "public") }
    var category by remember { mutableStateOf(detail.category.orEmpty()) }
    var onlyAdmins by remember { mutableStateOf(detail.onlyAdminsSend) }
    var membersInvite by remember { mutableStateOf(detail.membersCanInvite) }
    var membersImages by remember { mutableStateOf(detail.membersCanSendImages) }
    var avatar by remember { mutableStateOf<String?>(null) }
    var avatarFrameId by remember(detail.id) { mutableStateOf(MslChatDirectory.groupAvatar(detail.id)?.frameId) }
    var clearAvatar by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.avatarDataUrl(context, uri) } }
                result.onSuccess { avatar = it; clearAvatar = false }.onFailure { error = it.message }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("تعديل المجتمع") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picker.launch("image/*") }) { Text(if (avatar != null) "تم اختيار صورة" else "تغيير الصورة") }
                    TextButton(onClick = { avatar = null; clearAvatar = true }) { Text("إزالة", color = MslDesignTokens.danger) }
                }
                Text("إطار صورة المجتمع", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                CommunityAvatarFramePicker(avatarFrameId) { avatarFrameId = it }
                OutlinedTextField(title, { title = it.take(60) }, label = { Text("اسم المجتمع") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it.take(500) }, label = { Text("الوصف") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
                Text("التصنيف", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                CategoryChips(category) { category = it }
                SwitchRow("مجتمع عام (يظهر في الاكتشاف)", isPublic) { isPublic = it }
                SwitchRow("الكتابة للمشرفين فقط", onlyAdmins) { onlyAdmins = it }
                SwitchRow("يمكن للأعضاء دعوة أصدقائهم", membersInvite) { membersInvite = it }
                SwitchRow("يمكن للأعضاء إرسال الصور", membersImages) { membersImages = it }
                if (error != null) Text(error.orEmpty(), color = MslDesignTokens.danger, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && title.trim().length >= 2,
                onClick = {
                    busy = true
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) {
                            runCatching {
                                MslChatApi.updateGroup(
                                    context, detail.id,
                                    title = title.trim(),
                                    description = description,
                                    avatar = avatar,
                                    clearAvatar = clearAvatar,
                                    visibility = if (isPublic) "public" else "private",
                                    category = category,
                                    onlyAdminsSend = onlyAdmins,
                                    membersCanInvite = membersInvite,
                                    membersCanSendImages = membersImages,
                                )
                                MslChatApi.setGroupAvatarFrame(context, detail.id, avatarFrameId)
                            }.exceptionOrNull()?.message
                        }
                        busy = false
                        if (failure == null) {
                            if (avatar != null || clearAvatar) MslChatDirectory.clear()
                            onSaved()
                        } else {
                            error = failure
                        }
                    }
                },
            ) { Text("حفظ", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("إلغاء") } },
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.sp, color = MslDesignTokens.textPrimary)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CategoryChips(selected: String, onSelect: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(ChatCategories) { c ->
            val on = selected == c
            Surface(
                modifier = Modifier.clickable { onSelect(if (on) "" else c) },
                shape = RoundedCornerShape(50),
                color = if (on) MslDesignTokens.accentBright else MslDesignTokens.surfaceHighest,
            ) {
                Text(
                    c,
                    color = if (on) MslDesignTokens.background else MslDesignTokens.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

// ───────────────────────── friend picker ─────────────────────────
@Composable
private fun FriendPickerDialog(title: String, exclude: Set<String>, onDismiss: () -> Unit, onConfirm: (List<String>) -> Unit) {
    val context = LocalContext.current
    var friends by remember { mutableStateOf<List<ChatFriend>?>(null) }
    val selected = remember { mutableStateListOf<String>() }
    LaunchedEffect(Unit) {
        friends = withContext(Dispatchers.IO) { runCatching { MslChatApi.friends(context) }.getOrDefault(emptyList()) }
        friends?.let { MslChatDirectory.putFriends(it) }
        MslChatDirectory.ensureUsers(context, friends.orEmpty().map { it.userId }, force = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            val list = friends?.filter { it.userId !in exclude }
            when {
                list == null -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> Text("لا يوجد أصدقاء متاحون للإضافة. الصداقة تتحقق عندما يتابع كل طرف الآخر.", fontSize = 13.sp)
                else -> Column(Modifier.height(320.dp).verticalScroll(rememberScrollState())) {
                    list.forEach { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable { if (f.userId in selected) selected.remove(f.userId) else selected.add(f.userId) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = f.userId in selected, onCheckedChange = { if (it) selected.add(f.userId) else selected.remove(f.userId) })
                            ChatUserAvatar(f.userId, 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = selected.isNotEmpty(), onClick = { onConfirm(selected.toList()) }) { Text("إضافة (${selected.size})", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

// ───────────────────────── create group ─────────────────────────
class MslCreateGroupScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        MslThemed { MslCreateGroupContent(navigator) }
    }
}

@Composable
private fun MslCreateGroupContent(navigator: Navigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(false) }
    var avatar by remember { mutableStateOf<String?>(null) }
    var avatarFrameId by remember { mutableStateOf<String?>(null) }
    var friends by remember { mutableStateOf<List<ChatFriend>>(emptyList()) }
    val selected = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.avatarDataUrl(context, uri) } }
                result.onSuccess { avatar = it }.onFailure { error = it.message }
            }
        }
    }
    LaunchedEffect(Unit) {
        friends = withContext(Dispatchers.IO) { runCatching { MslChatApi.friends(context) }.getOrDefault(emptyList()) }
        MslChatDirectory.putFriends(friends)
        MslChatDirectory.ensureUsers(context, friends.map { it.userId }, force = true)
    }

    ChatScreenFrame {
        ChatHeaderBar("إنشاء مجتمع", onBack = navigator::pop)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(78.dp).background(MslDesignTokens.accent.copy(alpha = 0.16f), RoundedCornerShape(50)).clickable { picker.launch("image/*") },
                    contentAlignment = Alignment.Center,
                ) {
                    val data = avatar
                    if (data != null) MslSocialImage(data, Modifier.fillMaxSize().background(MslDesignTokens.surface, RoundedCornerShape(50)))
                    else Text("＋ صورة", color = MslDesignTokens.accentBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text("اختر صورة للمجتمع (اختياري)", color = MslDesignTokens.textMuted, fontSize = 12.sp)
            }
            Text("إطار صورة المجتمع", color = MslDesignTokens.textMuted, fontSize = 12.sp)
            CommunityAvatarFramePicker(avatarFrameId) { avatarFrameId = it }
            OutlinedTextField(title, { title = it.take(60) }, label = { Text("اسم المجتمع") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(description, { description = it.take(500) }, label = { Text("وصف المجتمع") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
            Text("التصنيف", color = MslDesignTokens.textMuted, fontSize = 12.sp)
            CategoryChips(category) { category = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("مجتمع عام", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                    Text(if (isPublic) "يظهر في اكتشاف المجتمعات ويمكن لأي مستخدم الانضمام." else "خاص: الانضمام بدعوة منك أو من المشرفين فقط.", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                }
                Switch(checked = isPublic, onCheckedChange = { isPublic = it })
            }
            Text("دعوة الأصدقاء (${selected.size})", color = MslDesignTokens.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (friends.isEmpty()) {
                Text("لا يوجد أصدقاء بعد. يمكنك إنشاء المجتمع ودعوتهم لاحقاً.", color = MslDesignTokens.textMuted, fontSize = 12.sp)
            }
            friends.forEach { f ->
                Row(
                    Modifier.fillMaxWidth().clickable { if (f.userId in selected) selected.remove(f.userId) else selected.add(f.userId) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = f.userId in selected, onCheckedChange = { if (it) selected.add(f.userId) else selected.remove(f.userId) })
                    ChatUserAvatar(f.userId, 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(f.name, color = MslDesignTokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                }
            }
            if (error != null) Text(error.orEmpty(), color = MslDesignTokens.danger, fontSize = 13.sp)
        }
        Button(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val id = MslChatApi.createGroup(context, title.trim(), description, avatar, if (isPublic) "public" else "private", category, selected.toList())
                            if (avatarFrameId != null) MslChatApi.setGroupAvatarFrame(context, id, avatarFrameId)
                            MslChatDirectory.invalidateGroupAvatar(id)
                            id
                        }
                    }
                    busy = false
                    result.onSuccess { id ->
                        MslChatRealtime.refreshUnread()
                        navigator.pop()
                        navigator.push(MslChatScreen(id))
                    }.onFailure { error = it.message }
                }
            },
            enabled = !busy && title.trim().length >= 2,
            modifier = Modifier.fillMaxWidth().padding(16.dp).navigationBarsPadding(),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
        ) { Text(if (busy) "جارٍ الإنشاء…" else "إنشاء المجتمع", fontWeight = FontWeight.ExtraBold) }
    }
}

// ───────────────────────── privacy settings ─────────────────────────
@Composable
internal fun ChatSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf<ChatSettings?>(null) }
    var blocked by remember { mutableStateOf<List<ChatBlocked>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.settings(context) to MslChatApi.blockedUsers(context) } }
        result.onSuccess { (s, b) -> settings = s; blocked = b }.onFailure { error = it.message }
    }
    LaunchedEffect(Unit) { load() }

    fun update(who: String? = null, online: Boolean? = null) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.updateSettings(context, who, online) } }
            result.onSuccess { settings = it }.onFailure { error = it.message }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("خصوصية المراسلة") },
        text = {
            val s = settings
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (s == null) {
                    if (error != null) Text(error.orEmpty(), color = MslDesignTokens.danger) else CircularProgressIndicator()
                } else {
                    Text("من يستطيع مراسلتك؟", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth().clickable { update(who = "everyone") }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = s.whoCanMessage == "everyone", onClick = { update(who = "everyone") })
                        Text("الجميع — رسائل غير الأصدقاء تصلك كطلبات", fontSize = 13.sp)
                    }
                    Row(Modifier.fillMaxWidth().clickable { update(who = "friends") }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = s.whoCanMessage == "friends", onClick = { update(who = "friends") })
                        Text("الأصدقاء فقط", fontSize = 13.sp)
                    }
                    SwitchRow("إظهار حالة «متصل الآن» وآخر ظهور", s.showOnline) { update(online = it) }
                    Text("المستخدمون المحظورون", fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    if (blocked.isEmpty()) Text("لا يوجد محظورون.", fontSize = 12.sp, color = MslDesignTokens.textMuted)
                    blocked.forEach { b ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(b.name, modifier = Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { runCatching { MslChatApi.unblock(context, b.userId) } }
                                    load()
                                }
                            }) { Text("إلغاء الحظر") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("تم", fontWeight = FontWeight.Bold) } },
    )
}

// ───────────────────────── profile integration ─────────────────────────
/** Friend badge, message button and block toggle shown under the follow button on another user's profile. */
@Composable
internal fun MslProfileMessagingActions(userId: String, isFollowing: Boolean) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    var friendship by remember { mutableStateOf<ChatFriendship?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    val signedIn = MslSupabase.uid(context).isNotBlank() && MslAuth.email(context).isNotBlank()
    if (!signedIn) return

    LaunchedEffect(userId, isFollowing, reload) {
        friendship = withContext(Dispatchers.IO) { runCatching { MslChatApi.friendship(context, userId) }.getOrNull() }
    }
    val f = friendship ?: return

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (f.isFriend) {
            Text(
                "أصدقاء ✓",
                color = MslDesignTokens.background,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                modifier = Modifier.background(MslDesignTokens.success, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 5.dp),
            )
        } else if (f.followsMe && !f.iFollow) {
            Text("يتابعك — تابعه ليصبحا صديقين", color = MslDesignTokens.accentBright, fontSize = 12.sp)
        }
        if (f.blockedByMe) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { MslChatApi.unblock(context, userId) } }
                        reload++
                    }
                },
                shape = RoundedCornerShape(14.dp),
            ) { Text("إلغاء الحظر", color = MslDesignTokens.textPrimary) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = f.canMessage && !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.startDirect(context, userId) } }
                            busy = false
                            result.onSuccess { navigator.push(MslChatScreen(it)) }
                                .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
                ) { Text(if (f.canMessage) "مراسلة" else "المراسلة للأصدقاء فقط", fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = { confirmBlock = true }, shape = RoundedCornerShape(14.dp)) {
                    Text("حظر", color = MslDesignTokens.danger)
                }
            }
        }
    }

    if (confirmBlock) {
        AlertDialog(
            onDismissRequest = { confirmBlock = false },
            title = { Text("حظر هذا المستخدم؟") },
            text = { Text("لن يتمكن من مراسلتك أو متابعتك، وسيتم إلغاء المتابعة بينكما.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmBlock = false
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) { runCatching { MslChatApi.block(context, userId) }.exceptionOrNull()?.message }
                        if (failure != null) Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
                        reload++
                    }
                }) { Text("حظر", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text("إلغاء") } },
        )
    }
}
