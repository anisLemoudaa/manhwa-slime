package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class MslChatException(message: String) : Exception(message)

data class ChatReply(
    val id: String,
    val senderId: String?,
    val body: String?,
    val deleted: Boolean,
    val hasImage: Boolean,
)

data class ChatAttachment(val path: String, val width: Int, val height: Int)

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val senderId: String?,
    val kind: String,
    val body: String?,
    val createdAt: Long,
    val editedAt: Long?,
    val deleted: Boolean,
    val clientId: String?,
    val reply: ChatReply?,
    val attachments: List<ChatAttachment>,
    /** 0 = stored on server, 1 = sending, 2 = failed. */
    val sendState: Int = 0,
    val localImage: Bitmap? = null,
    /** emoji -> ids of the users who reacted with it. */
    val reactions: Map<String, List<String>> = emptyMap(),
) {
    val isSystem: Boolean get() = kind == "system"
}

data class ChatConversation(
    val id: String,
    val kind: String,
    val title: String,
    val otherUserId: String?,
    val lastPreview: String?,
    val lastAt: Long,
    val lastSenderId: String?,
    val unread: Int,
    val muted: Boolean,
    val myRole: String,
    val memberCount: Int,
    val visibility: String,
    val requestStatus: String?,
    val requesterId: String?,
    val otherLastSeen: Long?,
    val pinnedAt: Long? = null,
) {
    val isGroup: Boolean get() = kind == "group"
}

data class ChatDetail(
    val id: String,
    val kind: String,
    val title: String?,
    val description: String?,
    val category: String?,
    val visibility: String,
    val ownerId: String?,
    val onlyAdminsSend: Boolean,
    val membersCanInvite: Boolean,
    val membersCanSendImages: Boolean,
    val myRole: String,
    val canSend: Boolean,
    val muted: Boolean,
    val memberCount: Int,
    val otherUserId: String?,
    val requestStatus: String?,
    val requesterId: String?,
    val requestSentCount: Int,
    val pinned: ChatMessage?,
) {
    val isGroup: Boolean get() = kind == "group"
    val isStaff: Boolean get() = myRole == "owner" || myRole == "admin" || myRole == "moderator"
}

data class ChatMember(
    val userId: String,
    val role: String,
    val canSend: Boolean,
    val deliveredAt: Long,
    val readAt: Long,
    val joinedAt: Long,
)

data class ChatBrief(
    val userId: String,
    val name: String,
    val avatar: String?,
    val level: Int,
    val rank: String,
    val frame: String?,
    val lastSeen: Long?,
)

data class ChatFriend(val userId: String, val name: String, val level: Int, val rank: String, val lastSeen: Long?)

data class ChatFriendship(
    val iFollow: Boolean,
    val followsMe: Boolean,
    val isFriend: Boolean,
    val blockedByMe: Boolean,
    val canMessage: Boolean,
    val whoCanMessage: String,
)

data class ChatDiscoverItem(
    val id: String,
    val title: String,
    val description: String?,
    val category: String?,
    val memberCount: Int,
    val isMember: Boolean,
)

data class ChatSettings(val whoCanMessage: String, val showOnline: Boolean)

data class ChatBlocked(val userId: String, val name: String)

data class ChatCommunityAvatar(val data: String?, val frameId: String?)

data class ChatUploaded(val path: String, val width: Int, val height: Int, val size: Int, val bitmap: Bitmap)

internal fun chatTime(value: String?): Long? =
    if (value.isNullOrBlank() || value == "null") null else runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()

private fun JSONObject.str(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

object MslChatApi {
    private const val STORAGE_BUCKET = "chat-images"

    // ───────────── transport ─────────────
    private fun friendly(status: Int, body: String): String {
        val raw = runCatching { JSONObject(body).optString("message") }.getOrDefault("").ifBlank { body }
        val lower = raw.lowercase()
        return when {
            status == 0 -> raw.takeIf { it.isNotBlank() && !it.startsWith("{") } ?: "تعذّر الاتصال بالخادم. تحقق من الإنترنت."
            "google sign-in required" in lower -> "سجّل الدخول بحساب Google لاستخدام المراسلة."
            "only accepts messages from friends" in lower -> "هذا المستخدم يستقبل الرسائل من الأصدقاء فقط."
            "previous request was declined" in lower -> "تم رفض طلبك مؤخراً. حاول مرة أخرى لاحقاً."
            "wait for the request" in lower -> "بانتظار قبول طلب المراسلة قبل إرسال المزيد."
            "images are not allowed until" in lower -> "لا يمكن إرسال الصور قبل قبول طلب المراسلة."
            "request declined" in lower -> "تم رفض طلب المراسلة."
            "cannot message this user" in lower || "cannot follow this user" in lower -> "لا يمكنك التواصل مع هذا المستخدم."
            "rate limited" in lower -> "ترسل رسائل بسرعة كبيرة. انتظر قليلاً."
            "muted in this conversation" in lower -> "تم منعك من الكتابة في هذه المحادثة."
            "only admins can send" in lower -> "الإرسال في هذا المجتمع مقتصر على المشرفين."
            "images are disabled" in lower -> "إرسال الصور معطّل في هذا المجتمع."
            "edit window" in lower -> "انتهت مهلة تعديل الرسالة."
            "not allowed" in lower || "only the owner" in lower -> "ليست لديك صلاحية لهذا الإجراء."
            "group is full" in lower -> "المجتمع ممتلئ."
            "banned" in lower -> "أنت محظور من هذا المجتمع."
            "pin limit reached" in lower -> "يمكنك تثبيت 5 محادثات كحد أقصى. ألغِ تثبيت إحداها أولاً."
            "group limit reached" in lower -> "وصلت إلى الحد الأقصى لعدد المجتمعات."
            "too many reports" in lower -> "بلغت الحد اليومي للبلاغات."
            status == 401 || status == 403 -> "انتهت الجلسة. سجّل الدخول مرة أخرى."
            else -> "تعذّر تنفيذ العملية (رمز $status)."
        }
    }

    internal fun rpc(ctx: Context, name: String, args: JSONObject = JSONObject()): String {
        val token = MslSupabase.token(ctx) ?: throw MslChatException("سجّل الدخول لاستخدام المراسلة.")
        val (status, body) = MslSupabase.call("POST", "/rest/v1/rpc/$name", args.toString(), token)
        if (status in 200..299) return body
        throw MslChatException(friendly(status, body))
    }

    private fun rows(text: String): JSONArray = if (text.isBlank() || text == "null") JSONArray() else JSONArray(text)

    // ───────────── parsing ─────────────
    fun parseReactions(o: JSONObject?): Map<String, List<String>> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, List<String>>()
        o.keys().forEach { emoji ->
            val arr = o.optJSONArray(emoji) ?: return@forEach
            val ids = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
            if (ids.isNotEmpty()) out[emoji] = ids
        }
        return out
    }

    fun react(ctx: Context, messageId: String, emoji: String): Map<String, List<String>> =
        parseReactions(JSONObject(rpc(ctx, "react_message", JSONObject().put("p_message_id", messageId).put("p_emoji", emoji))))

    fun parseMessage(o: JSONObject): ChatMessage {
        val atts = o.optJSONArray("attachments") ?: JSONArray()
        val replyObj = o.optJSONObject("reply_to")
        return ChatMessage(
            id = o.getString("id"),
            conversationId = o.getString("conversation_id"),
            senderId = o.str("sender_id"),
            kind = o.optString("kind", "user"),
            body = o.str("body"),
            createdAt = chatTime(o.str("created_at")) ?: System.currentTimeMillis(),
            editedAt = chatTime(o.str("edited_at")),
            deleted = o.optBoolean("deleted", false),
            clientId = o.str("client_id"),
            reply = replyObj?.let {
                ChatReply(
                    id = it.optString("id"),
                    senderId = it.str("sender_id"),
                    body = it.str("body"),
                    deleted = it.optBoolean("deleted", false),
                    hasImage = it.optBoolean("has_image", false),
                )
            },
            attachments = List(atts.length()) { i ->
                val a = atts.getJSONObject(i)
                ChatAttachment(a.optString("path"), a.optInt("width", 0), a.optInt("height", 0))
            },
            reactions = parseReactions(o.optJSONObject("reactions")),
        )
    }

    private fun parseDetail(o: JSONObject) = ChatDetail(
        id = o.getString("id"),
        kind = o.optString("kind"),
        title = o.str("title"),
        description = o.str("description"),
        category = o.str("category"),
        visibility = o.optString("visibility", "private"),
        ownerId = o.str("owner_id"),
        onlyAdminsSend = o.optBoolean("only_admins_send"),
        membersCanInvite = o.optBoolean("members_can_invite", true),
        membersCanSendImages = o.optBoolean("members_can_send_images", true),
        myRole = o.optString("my_role", "member"),
        canSend = o.optBoolean("can_send", true),
        muted = o.optBoolean("muted"),
        memberCount = o.optInt("member_count"),
        otherUserId = o.str("other_user_id"),
        requestStatus = o.str("request_status"),
        requesterId = o.str("requester_id"),
        requestSentCount = o.optInt("request_sent_count"),
        pinned = o.optJSONObject("pinned_message")?.let(::parseMessage),
    )

    // ───────────── conversations ─────────────
    fun conversations(ctx: Context, box: String, search: String? = null): List<ChatConversation> {
        val args = JSONObject().put("p_box", box).put("p_limit", 100)
        if (!search.isNullOrBlank()) args.put("p_search", search.trim())
        val arr = rows(rpc(ctx, "list_my_conversations", args))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChatConversation(
                id = o.getString("conversation_id"),
                kind = o.optString("kind"),
                title = o.str("title") ?: "محادثة",
                otherUserId = o.str("other_user_id"),
                lastPreview = o.str("last_message_preview"),
                lastAt = chatTime(o.str("last_message_at")) ?: 0L,
                lastSenderId = o.str("last_sender_id"),
                unread = o.optInt("unread_count"),
                muted = o.optBoolean("muted"),
                myRole = o.optString("my_role", "member"),
                memberCount = o.optInt("member_count"),
                visibility = o.optString("visibility", "private"),
                requestStatus = o.str("request_status"),
                requesterId = o.str("requester_id"),
                otherLastSeen = chatTime(o.str("other_last_seen")),
                pinnedAt = chatTime(o.str("pinned_at")),
            )
        }
    }

    fun unreadSummary(ctx: Context): Pair<Int, Int> {
        val o = JSONObject(rpc(ctx, "get_unread_summary"))
        return o.optInt("unread") to o.optInt("requests")
    }

    fun detail(ctx: Context, conversationId: String): ChatDetail =
        parseDetail(JSONObject(rpc(ctx, "get_conversation", JSONObject().put("p_conversation_id", conversationId))))

    fun members(ctx: Context, conversationId: String): List<ChatMember> {
        val arr = rows(rpc(ctx, "get_conversation_members", JSONObject().put("p_conversation_id", conversationId)))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChatMember(
                userId = o.getString("user_id"),
                role = o.optString("role", "member"),
                canSend = o.optBoolean("can_send", true),
                deliveredAt = chatTime(o.str("last_delivered_at")) ?: 0L,
                readAt = chatTime(o.str("last_read_at")) ?: 0L,
                joinedAt = chatTime(o.str("joined_at")) ?: 0L,
            )
        }
    }

    fun messages(ctx: Context, conversationId: String, beforeIso: String? = null, limit: Int = 40): List<ChatMessage> {
        val args = JSONObject().put("p_conversation_id", conversationId).put("p_limit", limit)
        if (beforeIso != null) args.put("p_before", beforeIso)
        val arr = rows(rpc(ctx, "list_messages", args))
        return List(arr.length()) { parseMessage(arr.getJSONObject(it)) }
    }

    fun startDirect(ctx: Context, userId: String): String =
        JSONObject(rpc(ctx, "start_direct_conversation", JSONObject().put("p_user_id", userId))).getString("conversation_id")

    fun respondRequest(ctx: Context, conversationId: String, accept: Boolean) {
        rpc(ctx, "respond_message_request", JSONObject().put("p_conversation_id", conversationId).put("p_accept", accept))
    }

    // ───────────── messages ─────────────
    fun send(
        ctx: Context,
        conversationId: String,
        body: String?,
        replyTo: String?,
        clientId: String,
        attachments: List<ChatUploaded> = emptyList(),
    ): ChatMessage {
        val args = JSONObject().put("p_conversation_id", conversationId).put("p_client_id", clientId)
        if (!body.isNullOrBlank()) args.put("p_body", body)
        if (replyTo != null) args.put("p_reply_to", replyTo)
        val atts = JSONArray()
        attachments.forEach {
            atts.put(JSONObject().put("path", it.path).put("width", it.width).put("height", it.height).put("size", it.size).put("mime", "image/jpeg"))
        }
        args.put("p_attachments", atts)
        return parseMessage(JSONObject(rpc(ctx, "send_message", args)))
    }

    fun edit(ctx: Context, messageId: String, body: String): ChatMessage =
        parseMessage(JSONObject(rpc(ctx, "edit_message", JSONObject().put("p_message_id", messageId).put("p_body", body))))

    fun delete(ctx: Context, messageId: String) {
        rpc(ctx, "delete_message", JSONObject().put("p_message_id", messageId))
    }

    fun markRead(ctx: Context, conversationId: String) {
        rpc(ctx, "mark_read", JSONObject().put("p_conversation_id", conversationId))
    }

    fun markDelivered(ctx: Context, conversationId: String? = null) {
        val args = JSONObject()
        if (conversationId != null) args.put("p_conversation_ids", JSONArray().put(conversationId))
        rpc(ctx, "mark_delivered", args)
    }

    fun setMuted(ctx: Context, conversationId: String, muted: Boolean) {
        rpc(ctx, "set_conversation_muted", JSONObject().put("p_conversation_id", conversationId).put("p_muted", muted))
    }

    fun setPinned(ctx: Context, conversationId: String, pinned: Boolean) {
        rpc(ctx, "set_conversation_pinned", JSONObject().put("p_conversation_id", conversationId).put("p_pinned", pinned))
    }

    fun hide(ctx: Context, conversationId: String) {
        rpc(ctx, "hide_conversation", JSONObject().put("p_conversation_id", conversationId))
    }

    fun pin(ctx: Context, conversationId: String, messageId: String?) {
        val args = JSONObject().put("p_conversation_id", conversationId)
        if (messageId != null) args.put("p_message_id", messageId)
        rpc(ctx, "pin_message", args)
    }

    fun touchPresence(ctx: Context) {
        rpc(ctx, "touch_presence")
    }

    // ───────────── people ─────────────
    fun briefs(ctx: Context, ids: List<String>): List<ChatBrief> {
        if (ids.isEmpty()) return emptyList()
        val arr = rows(rpc(ctx, "get_user_briefs", JSONObject().put("p_ids", JSONArray(ids.take(60)))))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChatBrief(
                userId = o.getString("user_id"),
                name = o.str("display_name") ?: "قارئ السلايم",
                avatar = o.str("avatar_data"),
                level = o.optInt("level", 1),
                rank = o.optString("rank", "F"),
                frame = o.str("equipped_frame_id"),
                lastSeen = chatTime(o.str("last_seen_at")),
            )
        }
    }

    fun groupAvatars(ctx: Context, ids: List<String>): Map<String, ChatCommunityAvatar> {
        if (ids.isEmpty()) return emptyMap()
        val arr = rows(rpc(ctx, "get_group_avatar_details", JSONObject().put("p_ids", JSONArray(ids.take(40)))))
        val out = HashMap<String, ChatCommunityAvatar>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val avatar = ChatCommunityAvatar(o.str("avatar_data"), o.str("avatar_frame_id"))
            if (avatar.data != null || avatar.frameId != null) out[o.getString("conversation_id")] = avatar
        }
        return out
    }

    fun friends(ctx: Context, search: String? = null): List<ChatFriend> {
        val args = JSONObject().put("p_limit", 200)
        if (!search.isNullOrBlank()) args.put("p_search", search.trim())
        val arr = rows(rpc(ctx, "list_friends", args))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChatFriend(
                o.getString("user_id"),
                o.str("display_name") ?: "قارئ السلايم",
                o.optInt("level", 1),
                o.optString("rank", "F"),
                chatTime(o.str("last_seen_at")),
            )
        }
    }

    fun friendship(ctx: Context, userId: String): ChatFriendship {
        val o = JSONObject(rpc(ctx, "get_friendship", JSONObject().put("p_user_id", userId)))
        return ChatFriendship(
            iFollow = o.optBoolean("i_follow"),
            followsMe = o.optBoolean("follows_me"),
            isFriend = o.optBoolean("is_friend"),
            blockedByMe = o.optBoolean("blocked_by_me"),
            canMessage = o.optBoolean("can_message"),
            whoCanMessage = o.optString("who_can_message", "everyone"),
        )
    }

    fun block(ctx: Context, userId: String) {
        rpc(ctx, "block_user", JSONObject().put("p_user_id", userId))
        MslFollowGraph.revision.value = MslFollowGraph.revision.value + 1
    }

    fun unblock(ctx: Context, userId: String) {
        rpc(ctx, "unblock_user", JSONObject().put("p_user_id", userId))
    }

    fun blockedUsers(ctx: Context): List<ChatBlocked> {
        val arr = rows(rpc(ctx, "list_blocked_users"))
        return List(arr.length()) { ChatBlocked(arr.getJSONObject(it).getString("user_id"), arr.getJSONObject(it).str("display_name") ?: "مستخدم") }
    }

    fun settings(ctx: Context): ChatSettings {
        val o = JSONObject(rpc(ctx, "get_messaging_settings"))
        return ChatSettings(o.optString("who_can_message", "everyone"), o.optBoolean("show_online", true))
    }

    fun updateSettings(ctx: Context, who: String?, showOnline: Boolean?): ChatSettings {
        val args = JSONObject()
        if (who != null) args.put("p_who_can_message", who)
        if (showOnline != null) args.put("p_show_online", showOnline)
        val o = JSONObject(rpc(ctx, "update_messaging_settings", args))
        return ChatSettings(o.optString("who_can_message", "everyone"), o.optBoolean("show_online", true))
    }

    // ───────────── reports ─────────────
    fun reportMessage(ctx: Context, messageId: String, reason: String, details: String? = null) {
        val args = JSONObject().put("p_message_id", messageId).put("p_reason", reason)
        if (!details.isNullOrBlank()) args.put("p_details", details)
        rpc(ctx, "report_message", args)
    }

    fun reportMember(ctx: Context, conversationId: String, userId: String, reason: String, details: String? = null) {
        val args = JSONObject().put("p_conversation_id", conversationId).put("p_user_id", userId).put("p_reason", reason)
        if (!details.isNullOrBlank()) args.put("p_details", details)
        rpc(ctx, "report_member", args)
    }

    // ───────────── groups ─────────────
    fun createGroup(
        ctx: Context,
        title: String,
        description: String?,
        avatar: String?,
        visibility: String,
        category: String?,
        memberIds: List<String>,
    ): String {
        val args = JSONObject()
            .put("p_title", title)
            .put("p_visibility", visibility)
            .put("p_member_ids", JSONArray(memberIds))
        if (!description.isNullOrBlank()) args.put("p_description", description)
        if (!avatar.isNullOrBlank()) args.put("p_avatar_data", avatar)
        if (!category.isNullOrBlank()) args.put("p_category", category)
        return rpc(ctx, "create_group", args).trim().trim('"')
    }

    fun addMembers(ctx: Context, conversationId: String, ids: List<String>): Int =
        rpc(ctx, "add_group_members", JSONObject().put("p_conversation_id", conversationId).put("p_user_ids", JSONArray(ids))).trim().toIntOrNull() ?: 0

    fun removeMember(ctx: Context, conversationId: String, userId: String, ban: Boolean) {
        rpc(ctx, "remove_group_member", JSONObject().put("p_conversation_id", conversationId).put("p_user_id", userId).put("p_ban", ban))
    }

    fun setRole(ctx: Context, conversationId: String, userId: String, role: String) {
        rpc(ctx, "set_member_role", JSONObject().put("p_conversation_id", conversationId).put("p_user_id", userId).put("p_role", role))
    }

    fun setCanSend(ctx: Context, conversationId: String, userId: String, canSend: Boolean) {
        rpc(ctx, "set_member_can_send", JSONObject().put("p_conversation_id", conversationId).put("p_user_id", userId).put("p_can_send", canSend))
    }

    fun updateGroup(
        ctx: Context,
        conversationId: String,
        title: String? = null,
        description: String? = null,
        avatar: String? = null,
        clearAvatar: Boolean = false,
        visibility: String? = null,
        category: String? = null,
        onlyAdminsSend: Boolean? = null,
        membersCanInvite: Boolean? = null,
        membersCanSendImages: Boolean? = null,
    ) {
        val args = JSONObject().put("p_conversation_id", conversationId).put("p_clear_avatar", clearAvatar)
        if (title != null) args.put("p_title", title)
        if (description != null) args.put("p_description", description)
        if (avatar != null) args.put("p_avatar_data", avatar)
        if (visibility != null) args.put("p_visibility", visibility)
        if (category != null) args.put("p_category", category)
        if (onlyAdminsSend != null) args.put("p_only_admins_send", onlyAdminsSend)
        if (membersCanInvite != null) args.put("p_members_can_invite", membersCanInvite)
        if (membersCanSendImages != null) args.put("p_members_can_send_images", membersCanSendImages)
        rpc(ctx, "update_group", args)
    }

    fun setGroupAvatarFrame(ctx: Context, conversationId: String, frameId: String?) {
        rpc(
            ctx,
            "set_group_avatar_frame",
            JSONObject().put("p_conversation_id", conversationId).put("p_frame_id", frameId ?: JSONObject.NULL),
        )
    }

    fun leave(ctx: Context, conversationId: String) {
        rpc(ctx, "leave_conversation", JSONObject().put("p_conversation_id", conversationId))
    }

    fun deleteGroup(ctx: Context, conversationId: String) {
        rpc(ctx, "delete_group", JSONObject().put("p_conversation_id", conversationId))
    }

    fun transferOwnership(ctx: Context, conversationId: String, userId: String) {
        rpc(ctx, "transfer_group_ownership", JSONObject().put("p_conversation_id", conversationId).put("p_user_id", userId))
    }

    fun discover(ctx: Context, query: String?, category: String?): List<ChatDiscoverItem> {
        val args = JSONObject().put("p_limit", 50)
        if (!query.isNullOrBlank()) args.put("p_query", query.trim())
        if (!category.isNullOrBlank()) args.put("p_category", category)
        val arr = rows(rpc(ctx, "discover_groups", args))
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChatDiscoverItem(
                o.getString("conversation_id"),
                o.str("title") ?: "مجتمع",
                o.str("description"),
                o.str("category"),
                o.optInt("member_count"),
                o.optBoolean("is_member"),
            )
        }
    }

    fun joinGroup(ctx: Context, conversationId: String) {
        rpc(ctx, "join_public_group", JSONObject().put("p_conversation_id", conversationId))
    }

    // ───────────── images ─────────────
    private val imageCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun decodeSampled(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Compress a picked image to a JPEG ≤ 1600px and upload it to the private chat-images bucket. */
    fun uploadImage(ctx: Context, conversationId: String, uri: Uri): ChatUploaded {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw MslChatException("تعذّر قراءة الصورة.")
        var bmp = decodeSampled(raw, 1600) ?: throw MslChatException("صيغة الصورة غير مدعومة.")
        val longest = maxOf(bmp.width, bmp.height)
        if (longest > 1600) {
            val scale = 1600f / longest
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        val bytes = out.toByteArray()
        if (bytes.size > 5_000_000) throw MslChatException("حجم الصورة كبير جداً.")
        val path = "$conversationId/${UUID.randomUUID()}.jpg"
        val token = MslSupabase.token(ctx) ?: throw MslChatException("سجّل الدخول لإرسال الصور.")
        var c: HttpURLConnection? = null
        try {
            c = URL("${MslSupabase.BASE}/storage/v1/object/$STORAGE_BUCKET/$path").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 10_000
            c.readTimeout = 60_000
            c.doOutput = true
            c.setRequestProperty("apikey", MslSupabase.KEY)
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Content-Type", "image/jpeg")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            if (code !in 200..299) {
                val err = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw MslChatException(friendly(code, err).takeIf { code != 400 && code != 413 } ?: "رفض الخادم الصورة.")
            }
        } catch (e: MslChatException) {
            throw e
        } catch (e: Exception) {
            throw MslChatException("تعذّر رفع الصورة. تحقق من الاتصال.")
        } finally {
            c?.disconnect()
        }
        imageCache.put(path, bmp)
        return ChatUploaded(path, bmp.width, bmp.height, bytes.size, bmp)
    }

    /** Authenticated download of a chat image (cached in memory). */
    fun loadImage(ctx: Context, path: String): Bitmap? {
        imageCache.get(path)?.let { return it }
        val token = MslSupabase.token(ctx) ?: return null
        var c: HttpURLConnection? = null
        return try {
            c = URL("${MslSupabase.BASE}/storage/v1/object/authenticated/$STORAGE_BUCKET/$path").openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 30_000
            c.setRequestProperty("apikey", MslSupabase.KEY)
            c.setRequestProperty("Authorization", "Bearer $token")
            if (c.responseCode !in 200..299) return null
            val bytes = c.inputStream.use { it.readBytes() }
            decodeSampled(bytes, 1600)?.also { imageCache.put(path, it) }
        } catch (e: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    /** Square avatar for communities, returned as a data URL like profile avatars. */
    fun avatarDataUrl(ctx: Context, uri: Uri): String {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw MslChatException("تعذّر قراءة الصورة.")
        val src = decodeSampled(raw, 512) ?: throw MslChatException("صيغة الصورة غير مدعومة.")
        val side = minOf(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, 256, 256, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

/** In-memory cache of public user details + community avatars used by every chat screen. */
object MslChatDirectory {
    private val users = ConcurrentHashMap<String, ChatBrief>()
    private val groupAvatars = ConcurrentHashMap<String, ChatCommunityAvatar>()
    val version = MutableStateFlow(0)

    fun user(id: String?): ChatBrief? = if (id == null) null else users[id]
    fun name(id: String?): String = user(id)?.name ?: "مستخدم"
    fun groupAvatar(id: String): ChatCommunityAvatar? = groupAvatars[id]

    fun invalidateGroupAvatar(id: String) {
        groupAvatars.remove(id)
        version.value = version.value + 1
    }

    suspend fun ensureUsers(ctx: Context, ids: Collection<String?>, force: Boolean = false) {
        val missing = ids.filterNotNull().distinct().filter { force || !users.containsKey(it) }
        if (missing.isEmpty()) return
        var changed = false
        for (chunk in missing.chunked(50)) {
            val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.briefs(ctx, chunk) }.getOrNull() } ?: continue
            result.forEach { users[it.userId] = it; changed = true }
        }
        if (changed) version.value = version.value + 1
    }

    suspend fun ensureGroupAvatars(ctx: Context, ids: Collection<String>) {
        val missing = ids.distinct().filter { !groupAvatars.containsKey(it) }
        if (missing.isEmpty()) return
        val result = withContext(Dispatchers.IO) { runCatching { MslChatApi.groupAvatars(ctx, missing.take(40)) }.getOrNull() } ?: return
        if (result.isEmpty()) return
        groupAvatars.putAll(result)
        version.value = version.value + 1
    }

    fun putFriends(list: List<ChatFriend>) {
        list.forEach { f ->
            val old = users[f.userId]
            users[f.userId] = ChatBrief(f.userId, f.name, old?.avatar, f.level, f.rank, old?.frame, f.lastSeen)
        }
    }

    fun clear() {
        users.clear()
        groupAvatars.clear()
        version.value = version.value + 1
    }
}
