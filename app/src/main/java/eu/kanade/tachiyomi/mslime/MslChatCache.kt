package eu.kanade.tachiyomi.mslime

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory snapshot of what the user last saw, so re-opening a conversation (or the inbox) paints instantly
 * and refreshes silently in the background. The realtime socket keeps it current even while a screen is closed.
 */
object MslChatCache {
    private const val MAX_MESSAGES = 150

    private val messages = ConcurrentHashMap<String, List<ChatMessage>>()
    private val details = ConcurrentHashMap<String, ChatDetail>()
    private val members = ConcurrentHashMap<String, List<ChatMember>>()

    @Volatile var chats: List<ChatConversation>? = null
    @Volatile var requests: List<ChatConversation>? = null
    @Volatile var friends: List<ChatFriend>? = null

    fun messages(id: String): List<ChatMessage>? = messages[id]
    fun detail(id: String): ChatDetail? = details[id]
    fun members(id: String): List<ChatMember>? = members[id]

    fun putMessages(id: String, list: List<ChatMessage>) {
        messages[id] = list.filter { it.sendState == 0 }.sortedByDescending { it.createdAt }.take(MAX_MESSAGES)
    }

    fun putDetail(id: String, detail: ChatDetail) {
        details[id] = detail
    }

    fun putMembers(id: String, list: List<ChatMember>) {
        members[id] = list
    }

    /** Applies a server push to whatever is cached; conversations that were never opened are ignored. */
    fun applyEvent(name: String, data: JSONObject) {
        val conversationId = data.optString("conversation_id")
        if (conversationId.isBlank()) return
        when (name) {
            "message_new", "message_updated" -> {
                val raw = data.optJSONObject("message") ?: return
                val message = runCatching { MslChatApi.parseMessage(raw) }.getOrNull() ?: return
                val current = messages[conversationId] ?: return
                val without = current.filter { it.id != message.id && (message.clientId == null || it.clientId != message.clientId) }
                messages[conversationId] = (without + message).sortedByDescending { it.createdAt }.take(MAX_MESSAGES)
            }

            "reaction_updated" -> {
                val id = data.optString("message_id")
                val reactions = MslChatApi.parseReactions(data.optJSONObject("reactions"))
                val current = messages[conversationId] ?: return
                messages[conversationId] = current.map { if (it.id == id) it.copy(reactions = reactions) else it }
            }

            "receipt" -> {
                val user = data.optString("user_id")
                val delivered = chatTime(data.optString("delivered_at")) ?: 0L
                val read = chatTime(data.optString("read_at")) ?: 0L
                val current = members[conversationId] ?: return
                members[conversationId] = current.map {
                    if (it.userId != user) it else it.copy(deliveredAt = maxOf(it.deliveredAt, delivered), readAt = maxOf(it.readAt, read))
                }
            }

            "conversation_updated", "request_updated" -> details.remove(conversationId)

            "conversation_removed" -> {
                messages.remove(conversationId)
                details.remove(conversationId)
                members.remove(conversationId)
            }
        }
    }

    fun clear() {
        messages.clear()
        details.clear()
        members.clear()
        chats = null
        requests = null
        friends = null
    }
}
