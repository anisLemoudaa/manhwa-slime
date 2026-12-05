package eu.kanade.tachiyomi.mslime

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Server-timed chapter sessions used only to record eligible reading activity for Best Readers. */
object MslReadingTasks {

    /** Stable across devices: never use local database row IDs in the account-wide reader ranking. */
    fun canonicalChapterKey(sourceId: Long, mangaUrl: String, chapterUrl: String): String? {
        val normalizedMangaUrl = mangaUrl.trim().takeIf { it.isNotEmpty() } ?: return null
        val normalizedChapterUrl = chapterUrl.trim().takeIf { it.isNotEmpty() } ?: return null
        val identity = "$sourceId\u0000$normalizedMangaUrl\u0000$normalizedChapterUrl"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "manga:$digest"
    }

    fun start(context: Context, chapterKey: String): String? {
        if (!isCanonicalChapterKey(chapterKey)) return null
        return runCatching {
            val token = authenticatedToken(context) ?: return@runCatching null
            val sessionId = UUID.randomUUID().toString()
            val response = MslSupabase.call(
                "POST",
                "/rest/v1/rpc/begin_reading_task_session",
                JSONObject().put("p_session_id", sessionId).put("p_chapter_key", chapterKey).toString(),
                token,
            )
            if (response.first !in 200..299) return@runCatching null
            JSONObject(response.second).optString("session_id").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun complete(context: Context, sessionId: String): Boolean = runCatching {
        val token = authenticatedToken(context) ?: return@runCatching false
        val response = MslSupabase.call(
            "POST",
            "/rest/v1/rpc/complete_reading_task_session",
            JSONObject().put("p_session_id", sessionId).toString(),
            token,
        )
        val accepted = response.first in 200..299 && JSONObject(response.second).optBoolean("accepted")
        accepted
    }.getOrDefault(false)

    private fun authenticatedToken(context: Context): String? =
        MslSupabase.token(context)?.takeIf { MslSupabase.uid(context).isNotBlank() }

    private fun isCanonicalChapterKey(key: String): Boolean =
        Regex("^manga:(?:[0-9]+:[0-9]+|[0-9a-f]{64})$").matches(key)
}
