package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Server push delivered through the user's private inbox channel. */
sealed class ChatEvent {
    /** [name] is one of message_new, message_updated, receipt, conversation_added/updated/removed, request_updated, notification. */
    data class Broadcast(val name: String, val data: JSONObject) : ChatEvent()

    /** Socket (re)connected: screens must resync because events may have been missed while offline. */
    data object Connected : ChatEvent()
}

data class ChatUnread(val unread: Int = 0, val requests: Int = 0) {
    val total: Int get() = unread + requests
}

/**
 * One WebSocket (Supabase Realtime, Phoenix protocol v1) carrying:
 *  - the private `inbox:<uid>` channel that the database pushes every change into (messages, receipts, membership…), and
 *  - a private `chat:<conversation>` Presence channel while a conversation is open (online + typing).
 * The server authorises both topics through RLS on realtime.messages, so nobody can listen to other people's chats.
 */
object MslChatRealtime {
    private const val TAG = "MslChatRealtime"
    private const val WS_URL = "wss://fqzdvcjekjgpdvomobre.supabase.co/realtime/v1/websocket?apikey=${MslSupabase.KEY}&vsn=1.0.0"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
    private val refCounter = AtomicInteger(1)
    private val generation = AtomicInteger(0)
    private val connecting = java.util.concurrent.atomic.AtomicBoolean(false)

    private val _events = MutableSharedFlow<ChatEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<ChatEvent> = _events.asSharedFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _unread = MutableStateFlow(ChatUnread())
    val unread: StateFlow<ChatUnread> = _unread.asStateFlow()

    /** conversationId -> (userId -> isTyping) for everyone currently present in that open chat. */
    private val _presence = MutableStateFlow<Map<String, Map<String, Boolean>>>(emptyMap())
    val presence: StateFlow<Map<String, Map<String, Boolean>>> = _presence.asStateFlow()

    private var appContext: Context? = null
    private var socket: WebSocket? = null
    private var started = false
    private var wanted = false
    private var observing = false
    private var userId = ""
    private var lastToken = ""
    private var backoffMillis = 1_000L
    private var loopJob: Job? = null
    private var unreadJob: Job? = null
    private val joinedTopics = LinkedHashSet<String>()
    private val chatTyping = HashMap<String, Boolean>()
    private val deliveredAt = HashMap<String, Long>()

    private fun inboxTopic() = "realtime:inbox:$userId"
    private fun chatTopic(conversationId: String) = "realtime:chat:$conversationId"
    private fun nextRef() = refCounter.getAndIncrement().toString()

    /** Safe to call repeatedly (e.g. on every app foreground). */
    @Synchronized
    fun start(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        wanted = true
        observeProcess()
        val uid = MslSupabase.uid(ctx)
        if (uid.isBlank() || MslAuth.email(ctx).isBlank()) {
            stop()
            return
        }
        if (started && uid == userId) return
        if (started) stop()
        started = true
        userId = uid
        backoffMillis = 1_000L
        loopJob = scope.launch { maintain() }
        refreshUnread()
    }

    @Synchronized
    fun stop() {
        started = false
        generation.incrementAndGet()
        loopJob?.cancel()
        loopJob = null
        runCatching { socket?.close(1000, "bye") }
        socket = null
        joinedTopics.clear()
        _connected.value = false
        _presence.value = emptyMap()
        chatTyping.clear()
    }

    /** Call after sign-out so the next account never sees cached people or counts. */
    fun reset() {
        wanted = false
        stop()
        _unread.value = ChatUnread()
        MslChatDirectory.clear()
        MslChatCache.clear()
    }

    /** Keep the socket only while the app is visible; FCM (see docs) covers the background. */
    private fun observeProcess() {
        if (observing) return
        observing = true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(
                androidx.lifecycle.LifecycleEventObserver { _, event ->
                    val ctx = appContext
                    when (event) {
                        androidx.lifecycle.Lifecycle.Event.ON_STOP -> stop()
                        androidx.lifecycle.Lifecycle.Event.ON_START -> if (wanted && ctx != null) start(ctx)
                        else -> Unit
                    }
                },
            )
        }
    }

    private suspend fun maintain() {
        var heartbeats = 0
        while (scope.isActive && started) {
            if (socket == null) connect()
            delay(25_000)
            if (!started) break
            val ws = socket
            if (ws != null && _connected.value) {
                ws.send(JSONObject().put("topic", "phoenix").put("event", "heartbeat").put("payload", JSONObject()).put("ref", nextRef()).toString())
                refreshToken(ws)
                heartbeats++
                if (heartbeats % 2 == 0) runCatching { appContext?.let(MslChatApi::touchPresence) }
            }
        }
    }

    private fun refreshToken(ws: WebSocket) {
        val ctx = appContext ?: return
        val token = MslSupabase.token(ctx) ?: return
        if (token == lastToken) return
        lastToken = token
        synchronized(joinedTopics) {
            joinedTopics.forEach { topic ->
                ws.send(
                    JSONObject().put("topic", topic).put("event", "access_token")
                        .put("payload", JSONObject().put("access_token", token)).put("ref", nextRef()).toString(),
                )
            }
        }
    }

    private fun connect() {
        if (socket != null || !connecting.compareAndSet(false, true)) return
        try {
            openSocket()
        } finally {
            connecting.set(false)
        }
    }

    private fun openSocket() {
        val ctx = appContext ?: return
        val token = MslSupabase.token(ctx)
        if (token == null) {
            scheduleReconnect()
            return
        }
        if (!started || socket != null) return
        lastToken = token
        val gen = generation.incrementAndGet()
        val request = Request.Builder().url(WS_URL).build()
        socket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (gen != generation.get()) return
                    backoffMillis = 1_000L
                    join(webSocket, inboxTopic(), presenceKey = "", trackTyping = null)
                    synchronized(chatTyping) {
                        chatTyping.keys.toList().forEach { id -> join(webSocket, chatTopic(id), userId, chatTyping[id] ?: false) }
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (gen != generation.get()) return
                    runCatching { handle(webSocket, JSONObject(text)) }.onFailure { Log.w(TAG, "bad frame", it) }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (gen == generation.get()) dropped()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.w(TAG, "socket failure: ${t.message}")
                    if (gen == generation.get()) dropped()
                }
            },
        )
    }

    private fun dropped() {
        generation.incrementAndGet()
        socket = null
        _connected.value = false
        synchronized(joinedTopics) { joinedTopics.clear() }
        if (started) scheduleReconnect()
    }

    private fun scheduleReconnect() {
        val wait = backoffMillis
        backoffMillis = (backoffMillis * 2).coerceAtMost(30_000L)
        scope.launch {
            delay(wait)
            if (started && socket == null) connect()
        }
    }

    private fun join(ws: WebSocket, topic: String, presenceKey: String, trackTyping: Boolean?) {
        val token = lastToken
        val config = JSONObject()
            .put("broadcast", JSONObject().put("ack", false).put("self", false))
            .put("presence", JSONObject().put("key", presenceKey))
            .put("postgres_changes", org.json.JSONArray())
            .put("private", true)
        ws.send(
            JSONObject().put("topic", topic).put("event", "phx_join")
                .put("payload", JSONObject().put("config", config).put("access_token", token))
                .put("ref", nextRef()).toString(),
        )
        synchronized(joinedTopics) { joinedTopics.add(topic) }
        if (trackTyping != null) track(ws, topic, trackTyping)
    }

    private fun track(ws: WebSocket, topic: String, typing: Boolean) {
        ws.send(
            JSONObject().put("topic", topic).put("event", "presence")
                .put(
                    "payload",
                    JSONObject().put("type", "presence").put("event", "track")
                        .put("payload", JSONObject().put("typing", typing).put("at", System.currentTimeMillis())),
                )
                .put("ref", nextRef()).toString(),
        )
    }

    private fun handle(ws: WebSocket, frame: JSONObject) {
        val topic = frame.optString("topic")
        val payload = frame.optJSONObject("payload") ?: JSONObject()
        when (frame.optString("event")) {
            "phx_reply" -> {
                if (payload.optString("status") == "ok") {
                    if (topic == inboxTopic() && !_connected.value) {
                        _connected.value = true
                        _events.tryEmit(ChatEvent.Connected)
                        refreshUnread()
                        appContext?.let { ctx -> scope.launch { runCatching { MslChatApi.markDelivered(ctx) } } }
                    }
                } else if (payload.optString("status") == "error" && topic.startsWith("realtime:")) {
                    Log.w(TAG, "join rejected for $topic: $payload")
                    if (topic == inboxTopic()) {
                        // Usually an expired token: reconnect with a fresh one.
                        runCatching { ws.close(1000, "rejoin") }
                        dropped()
                    }
                }
            }
            "broadcast" -> {
                if (topic != inboxTopic()) return
                val name = payload.optString("event")
                val data = payload.optJSONObject("payload") ?: JSONObject()
                onServerEvent(name, data)
                _events.tryEmit(ChatEvent.Broadcast(name, data))
            }
            "presence_state" -> applyPresenceState(topic, payload)
            "presence_diff" -> applyPresenceDiff(topic, payload)
            "phx_error", "phx_close" -> if (topic == inboxTopic()) {
                runCatching { ws.close(1000, "rejoin") }
                dropped()
            }
        }
    }

    private fun onServerEvent(name: String, data: JSONObject) {
        MslChatCache.applyEvent(name, data)
        val ctx = appContext ?: return
        when (name) {
            "message_new" -> {
                val msg = data.optJSONObject("message")
                val conv = data.optString("conversation_id")
                if (msg != null && msg.optString("sender_id") != userId && conv.isNotBlank()) {
                    val now = System.currentTimeMillis()
                    val last = synchronized(deliveredAt) { deliveredAt[conv] ?: 0L }
                    if (now - last > 800) {
                        synchronized(deliveredAt) { deliveredAt[conv] = now }
                        scope.launch { runCatching { MslChatApi.markDelivered(ctx, conv) } }
                    }
                }
                refreshUnread()
            }
            "receipt", "request_updated", "conversation_added", "conversation_updated", "conversation_removed", "message_updated" -> refreshUnread()
        }
    }

    /** Debounced refresh of the home-screen badge. */
    fun refreshUnread() {
        val ctx = appContext ?: return
        unreadJob?.cancel()
        unreadJob = scope.launch {
            delay(250)
            runCatching { MslChatApi.unreadSummary(ctx) }.onSuccess { (a, b) -> _unread.value = ChatUnread(a, b) }
        }
    }

    // ───────────── per-conversation presence (online + typing) ─────────────
    fun openChat(conversationId: String) {
        val firstTime = synchronized(chatTyping) { chatTyping.put(conversationId, false) == null }
        val ws = socket
        if (firstTime && ws != null && _connected.value) join(ws, chatTopic(conversationId), userId, false)
    }

    fun closeChat(conversationId: String) {
        synchronized(chatTyping) { chatTyping.remove(conversationId) }
        val topic = chatTopic(conversationId)
        val ws = socket
        if (ws != null && synchronized(joinedTopics) { joinedTopics.remove(topic) }) {
            ws.send(JSONObject().put("topic", topic).put("event", "phx_leave").put("payload", JSONObject()).put("ref", nextRef()).toString())
        }
        _presence.value = _presence.value - conversationId
    }

    fun setTyping(conversationId: String, typing: Boolean) {
        val changed = synchronized(chatTyping) {
            val old = chatTyping[conversationId] ?: return
            chatTyping[conversationId] = typing
            old != typing
        }
        val ws = socket
        if (changed && ws != null && _connected.value) track(ws, chatTopic(conversationId), typing)
    }

    private fun conversationOf(topic: String): String? = topic.removePrefix("realtime:chat:").takeIf { topic.startsWith("realtime:chat:") }

    private fun typingOf(metas: org.json.JSONArray?): Boolean {
        if (metas == null || metas.length() == 0) return false
        return metas.optJSONObject(metas.length() - 1)?.optBoolean("typing", false) ?: false
    }

    private fun applyPresenceState(topic: String, payload: JSONObject) {
        val conv = conversationOf(topic) ?: return
        val map = HashMap<String, Boolean>()
        payload.keys().forEach { key -> map[key] = typingOf(payload.optJSONObject(key)?.optJSONArray("metas")) }
        _presence.value = _presence.value + (conv to map)
    }

    private fun applyPresenceDiff(topic: String, payload: JSONObject) {
        val conv = conversationOf(topic) ?: return
        val map = HashMap(_presence.value[conv] ?: emptyMap())
        payload.optJSONObject("leaves")?.keys()?.forEach { map.remove(it) }
        val joins = payload.optJSONObject("joins")
        joins?.keys()?.forEach { key -> map[key] = typingOf(joins.optJSONObject(key)?.optJSONArray("metas")) }
        _presence.value = _presence.value + (conv to map)
    }
}
