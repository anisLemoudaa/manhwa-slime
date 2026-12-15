package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import eu.kanade.tachiyomi.novel.NovelFavoriteEntry
import eu.kanade.tachiyomi.novel.NovelFavoritesStore
import eu.kanade.tachiyomi.novel.NovelPluginStore
import eu.kanade.tachiyomi.novel.NovelRepositoryEntry
import eu.kanade.tachiyomi.novel.NovelSourceManager
import eu.kanade.tachiyomi.util.system.activeNetworkState
import kotlinx.coroutines.runBlocking
import mihon.app.di.appGraph
import org.json.JSONArray
import org.json.JSONObject
import tachiyomi.domain.manga.model.Manga
import java.io.ByteArrayOutputStream
import java.io.File

/** مزامنة بيانات الحساب التي يجب أن تبقى بعد حذف التطبيق وإعادة تثبيته. */
object MslCloudSync {
    data class ProfileSaveResult(val saved: Boolean, val message: String? = null)

    data class Profile(
        val name: String,
        val avatar: String?,
        val cover: String?,
        val level: Int,
        val rank: String,
        val rankXp: Int,
        val profileMediaPath: String? = null,
        val profileMediaType: String? = null,
        val coverMediaPath: String? = null,
        val coverMediaType: String? = null,
    )

    private fun profilePrefs(ctx: Context) =
        ctx.getSharedPreferences("msl_profile", Context.MODE_PRIVATE)

    /** Keep the display name used by local surfaces (for example, the comment composer) in sync with the cloud profile. */
    fun cacheProfileName(ctx: Context, name: String) {
        val cleaned = name.trim()
        if (cleaned.isNotEmpty()) {
            profilePrefs(ctx).edit().putString("name", cleaned).apply()
        }
    }

    fun profile(ctx: Context): Profile? {
        val token = MslSupabase.token(ctx) ?: return null
        val uid = MslSupabase.uid(ctx)
        if (uid.isEmpty()) return null
        return runCatching {
            val result = MslSupabase.call(
                "GET",
                "/rest/v1/user_profiles?select=display_name,avatar_data,cover_data,level,rank,rank_xp,profile_media_path,profile_media_type,cover_media_path,cover_media_type&user_id=eq.$uid&limit=1",
                null,
                token,
            )
            if (result.first !in 200..299) return null
            val rows = JSONArray(result.second)
            if (rows.length() == 0) return null
            val row = rows.getJSONObject(0)
            Profile(
                name = row.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: "",
                avatar = row.optString("avatar_data").ifEmpty { null },
                cover = row.optString("cover_data").ifEmpty { null },
                level = row.optInt("level", 1).coerceAtLeast(1),
                rank = row.optString("rank", "F"),
                rankXp = row.optInt("rank_xp", 0).coerceAtLeast(0),
                profileMediaPath = row.optString("profile_media_path").takeUnless { it.isBlank() || it == "null" },
                profileMediaType = row.optString("profile_media_type").takeUnless { it.isBlank() || it == "null" },
                coverMediaPath = row.optString("cover_media_path").takeUnless { it.isBlank() || it == "null" },
                coverMediaType = row.optString("cover_media_type").takeUnless { it.isBlank() || it == "null" },
            )
        }.getOrNull()
    }

    fun saveProfile(
        ctx: Context,
        name: String,
        avatar: String?,
        cover: String?,
    ): Boolean = saveProfileDetailed(ctx, name, avatar, cover).saved

    fun saveProfileDetailed(
        ctx: Context,
        name: String,
        avatar: String?,
        cover: String?,
        profileMediaPath: String? = null,
        profileMediaType: String? = null,
        clearProfileMedia: Boolean = false,
        coverMediaPath: String? = null,
        coverMediaType: String? = null,
        clearCoverMedia: Boolean = false,
    ): ProfileSaveResult {
        if (name.isBlank()) return ProfileSaveResult(false, "اكتب اسمًا ظاهرًا صالحًا قبل الحفظ.")
        if (!ctx.activeNetworkState().isOnline) return ProfileSaveResult(false, "لا يوجد اتصال بالإنترنت الآن؛ أعد المحاولة عند عودة الاتصال.")
        val token = runCatching { MslSupabase.token(ctx) }.getOrNull()
            ?: return ProfileSaveResult(false, "تعذّر إنشاء جلسة Supabase. سجّل الدخول ثم أعد المحاولة.")
        val uid = MslSupabase.uid(ctx)
        if (uid.isEmpty()) return ProfileSaveResult(false, "تعذّر تحديد الحساب الحالي. سجّل الدخول ثم أعد المحاولة.")
        // Do not send the level column here: the production migrations deliberately
        // revoke client INSERT/UPDATE access to level and keep progression server-owned.
        // Including it in a PostgREST upsert rejects the whole profile save, including
        // display_name/avatar_data/cover_data.
        // An upsert (POST ... on_conflict=user_id, merge-duplicates) makes PostgREST emit
        // "ON CONFLICT DO UPDATE SET user_id = ..., display_name = ...". The production grants
        // only allow UPDATE on display_name/avatar_data/cover_data/level/updated_at, so touching
        // user_id is rejected with 403 (42501) and the whole save fails. Update the existing row
        // without user_id first, and insert only when the row does not exist yet.
        val editable = JSONObject()
            .put("display_name", name.trim())
            .put("avatar_data", avatar ?: JSONObject.NULL)
            .put("cover_data", cover ?: JSONObject.NULL)
        if (clearProfileMedia) {
            editable.put("profile_media_path", JSONObject.NULL)
            editable.put("profile_media_type", JSONObject.NULL)
        } else if (profileMediaPath != null && profileMediaType != null) {
            editable.put("profile_media_path", profileMediaPath)
            editable.put("profile_media_type", profileMediaType)
        }
        if (clearCoverMedia) {
            editable.put("cover_media_path", JSONObject.NULL)
            editable.put("cover_media_type", JSONObject.NULL)
        } else if (coverMediaPath != null && coverMediaType != null) {
            editable.put("cover_media_path", coverMediaPath)
            editable.put("cover_media_type", coverMediaType)
        }
        return try {
            var result = MslSupabase.call(
                "PATCH",
                "/rest/v1/user_profiles?user_id=eq.$uid",
                editable.toString(),
                token,
                "return=representation",
            )
            val updatedRows = if (result.first in 200..299) {
                runCatching { JSONArray(result.second).length() }.getOrDefault(0)
            } else {
                -1
            }
            if (updatedRows == 0) {
                val insertBody = JSONObject(editable.toString()).put("user_id", uid)
                result = MslSupabase.call(
                    "POST",
                    "/rest/v1/user_profiles",
                    insertBody.toString(),
                    token,
                    "return=minimal",
                )
            }
            if (result.first in 200..299) {
                ProfileSaveResult(true)
            } else {
                val message = when (result.first) {
                    0 -> "تعذّر الوصول إلى الخادم. تحقق من اتصال الإنترنت ثم أعد المحاولة؛ لم يتم تغيير بيانات الملف."
                    401, 403 -> "رفض الخادم تعديل الملف (HTTP ${result.first}). سجّل الدخول من جديد ثم أعد المحاولة."
                    413 -> "حجم الصورة أكبر من المسموح. اختر صورة أخرى أصغر."
                    400, 422 -> "بيانات الملف غير مقبولة من الخادم (HTTP ${result.first})."
                    else -> "لم يُحفظ الملف بسبب استجابة الخادم (HTTP ${result.first})."
                }
                ProfileSaveResult(false, message)
            }
        } catch (failure: Exception) {
            ProfileSaveResult(false, failure.localizedMessage?.take(140)?.let { "تعذّر الاتصال بالخادم: $it" } ?: "تعذّر الاتصال بالخادم. تحقق من الشبكة ثم أعد المحاولة.")
        }
    }

    fun applyProfile(ctx: Context, remote: Profile) {
        profilePrefs(ctx).edit()
            .putString("name", remote.name)
            .putInt("cloud_level", remote.level)
            .putString("cloud_rank", remote.rank)
            .apply()
        if (remote.avatar?.startsWith("data:image/") == true) writeImageData(ctx, remote.avatar, "msl_avatar.img")
        if (remote.cover?.startsWith("data:image/") == true) writeImageData(ctx, remote.cover, "msl_cover.img")
    }

    fun imageData(ctx: Context, fileName: String): String? {
        return runCatching {
            val file = File(ctx.filesDir, fileName)
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1280) sampleSize *= 2
            val bitmap = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            ) ?: return null
            try {
                val prefix = "data:image/jpeg;base64,"
                val maxLength = 60 * 1024
                for (edge in listOf(640, 512, 448, 384, 320, 256)) {
                    val ratio = minOf(1f, edge.toFloat() / maxOf(bitmap.width, bitmap.height))
                    val candidate = if (ratio < 1f) {
                        Bitmap.createScaledBitmap(
                            bitmap,
                            (bitmap.width * ratio).toInt().coerceAtLeast(1),
                            (bitmap.height * ratio).toInt().coerceAtLeast(1),
                            true,
                        )
                    } else {
                        bitmap
                    }
                    try {
                        for (quality in listOf(82, 72, 62, 52, 42)) {
                            val bytes = ByteArrayOutputStream().also { candidate.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
                            val data = prefix + Base64.encodeToString(bytes, Base64.NO_WRAP)
                            if (data.length <= maxLength) return data
                        }
                    } finally {
                        if (candidate !== bitmap) candidate.recycle()
                    }
                }
                null
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    private fun writeImageData(ctx: Context, data: String, fileName: String) {
        runCatching {
            val raw = data.substringAfter("base64,", data)
            File(ctx.filesDir, fileName).writeBytes(Base64.decode(raw, Base64.DEFAULT))
        }
    }

    private fun upsertSourceSetting(
        ctx: Context,
        uid: String,
        token: String,
        type: String,
        key: String,
        payload: JSONObject,
    ) {
        val body = JSONObject()
            .put("user_id", uid)
            .put("setting_type", type)
            .put("setting_key", key)
            .put("payload", payload)
        MslSupabase.call(
            "POST",
            "/rest/v1/user_source_settings?on_conflict=user_id,setting_type,setting_key",
            body.toString(),
            token,
            "resolution=merge-duplicates,return=minimal",
        )
    }

    private fun stringSet(json: JSONObject, key: String): Set<String> {
        val values = json.optJSONArray(key) ?: return emptySet()
        return buildSet { for (i in 0 until values.length()) add(values.optString(i)) }
    }

    private fun localMangaSourcePreferences(ctx: Context): JSONObject {
        val p = ctx.appGraph.sourcePreferences
        return JSONObject()
            .put("enabled_languages", JSONArray(p.enabledLanguages.get().toList()))
            .put("disabled_sources", JSONArray(p.disabledSources.get().toList()))
            .put("pinned_sources", JSONArray(p.pinnedSources.get().toList()))
            .put("extension_repositories", JSONArray(p.extensionRepos.get().toList()))
    }

    private fun applyMangaSourcePreferences(ctx: Context, payload: JSONObject) {
        val p = ctx.appGraph.sourcePreferences
        // Local user choices win. A cloud snapshot may initialize a fresh install, but must
        // never silently disable languages (for example Arabic) explicitly enabled on-device.
        if (!p.enabledLanguages.isSet()) {
            stringSet(payload, "enabled_languages").takeIf { it.isNotEmpty() }?.let { p.enabledLanguages.set(it) }
        }
        if (!p.disabledSources.isSet()) {
            p.disabledSources.set(stringSet(payload, "disabled_sources"))
        }
        if (!p.pinnedSources.isSet()) {
            p.pinnedSources.set(stringSet(payload, "pinned_sources"))
        }
        if (!p.extensionRepos.isSet()) {
            p.extensionRepos.set(stringSet(payload, "extension_repositories"))
        }
    }

    private fun syncSourceSettings(ctx: Context) {
        val token = MslSupabase.token(ctx) ?: return
        val uid = MslSupabase.uid(ctx)
        if (uid.isEmpty()) return
        val remoteResult = MslSupabase.call(
            "GET",
            "/rest/v1/user_source_settings?select=setting_type,setting_key,payload&user_id=eq.$uid&limit=20",
            null,
            token,
        )
        if (remoteResult.first !in 200..299) return
        val rows = JSONArray(remoteResult.second)
        var remoteMangaPrefs: JSONObject? = null
        var remoteNovelSources: JSONObject? = null
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            when (row.optString("setting_type")) {
                "manga_preferences" -> remoteMangaPrefs = row.optJSONObject("payload")
                "novel_sources" -> remoteNovelSources = row.optJSONObject("payload")
            }
        }

        if (remoteMangaPrefs != null) {
            applyMangaSourcePreferences(ctx, remoteMangaPrefs!!)
        }
        // Persist the resolved settings so the cloud snapshot follows the user's local choices.
        upsertSourceSetting(ctx, uid, token, "manga_preferences", "default", localMangaSourcePreferences(ctx))

        val store = NovelPluginStore(ctx)
        if (remoteNovelSources != null) {
            val payload = remoteNovelSources!!
            val repositories = payload.optJSONArray("repositories") ?: JSONArray()
            store.setRepositories(buildList { for (i in 0 until repositories.length()) add(repositories.optString(i)) })
            val installed = payload.optJSONArray("installed") ?: JSONArray()
            val manager = NovelSourceManager(ctx)
            runBlocking {
                for (i in 0 until installed.length()) {
                    val row = installed.optJSONObject(i) ?: continue
                    val url = row.optString("plugin_url")
                    if (url.isBlank()) continue
                    runCatching {
                        manager.installFromUrl(
                            url,
                            NovelRepositoryEntry(
                                id = row.optString("id", "url-${url.hashCode()}"),
                                name = row.optString("name", "مصدر روايات"),
                                site = row.optString("site").ifEmpty { null },
                                lang = row.optString("lang").ifEmpty { null },
                                version = row.optString("version").ifEmpty { null },
                                url = url,
                                iconUrl = row.optString("icon_url").ifEmpty { null },
                            ),
                            row.optString("repository_url").ifEmpty { null },
                        )
                    }
                }
            }
        } else {
            val payload = JSONObject().put("repositories", JSONArray(store.repositories()))
            val installed = JSONArray()
            store.installed().forEach { item ->
                installed.put(
                    JSONObject()
                        .put("plugin_url", item.pluginUrl)
                        .put("repository_url", item.repositoryUrl ?: JSONObject.NULL)
                        .put("id", item.metadata.id)
                        .put("name", item.metadata.name)
                        .put("site", item.metadata.site ?: JSONObject.NULL)
                        .put("lang", item.metadata.lang ?: JSONObject.NULL)
                        .put("version", item.metadata.version ?: JSONObject.NULL)
                        .put("icon_url", item.metadata.iconUrl ?: JSONObject.NULL),
                )
            }
            payload.put("installed", installed)
            upsertSourceSetting(ctx, uid, token, "novel_sources", "default", payload)
        }
    }

    private fun syncMangaFavorites(ctx: Context) {
        val token = MslSupabase.token(ctx) ?: return
        val uid = MslSupabase.uid(ctx)
        if (uid.isEmpty()) return
        val local = runCatching { runBlocking { ctx.appGraph.getFavorites.await() } }.getOrDefault(emptyList())
        val remoteResult = MslSupabase.call(
            "GET",
            "/rest/v1/user_favorites?select=item_key,title,cover,source_id,added_at&user_id=eq.$uid&item_type=eq.manga&limit=5000",
            null,
            token,
        )
        if (remoteResult.first !in 200..299) return
        val rows = JSONArray(remoteResult.second)
        if (local.isEmpty() && rows.length() > 0) {
            val restored = buildList {
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val source = row.optString("source_id").toLongOrNull() ?: continue
                    val url = row.optString("item_key")
                    if (url.isBlank()) continue
                    add(
                        Manga.create().copy(
                            source = source,
                            url = url,
                            title = row.optString("title").takeIf { it.isNotBlank() && it != "null" } ?: "",
                            thumbnailUrl = row.optString("cover").ifEmpty { null },
                            favoriteAt = row.optLong("added_at", System.currentTimeMillis()),
                            initialized = false,
                        ),
                    )
                }
            }
            if (restored.isNotEmpty()) runCatching { runBlocking { ctx.appGraph.networkToLocalManga(restored) } }
            return
        }
        if (local.isEmpty()) return
        val payload = JSONArray()
        local.forEach { item ->
            payload.put(
                JSONObject()
                    .put("user_id", uid)
                    .put("item_type", "manga")
                    .put("item_key", item.url)
                    .put("title", item.title)
                    .put("cover", item.thumbnailUrl ?: JSONObject.NULL)
                    .put("source_id", item.source.toString())
                    .put("added_at", item.favoriteAt ?: System.currentTimeMillis()),
            )
        }
        MslSupabase.call("POST", "/rest/v1/user_favorites", payload.toString(), token, "resolution=merge-duplicates,return=minimal")
    }

    fun syncSourcesNow(ctx: Context) {
        Thread { runCatching { syncSourceSettings(ctx) } }.start()
    }

    fun syncNow(ctx: Context) {
        if (!ctx.activeNetworkState().isOnline) return
        Thread {
            runCatching {
                syncSourceSettings(ctx)
                syncMangaFavorites(ctx)
                syncNovelFavorites(ctx)
            }
        }.start()
    }

    fun syncAfterLogin(ctx: Context) {
        MslRankRewardSyncWorker.enqueue(ctx)
        Thread {
            runCatching {
                MslRank.syncPendingChapterRewards(ctx)
                val remote = profile(ctx)
                if (remote != null) {
                    applyProfile(ctx, remote)
                } else {
                    val p = profilePrefs(ctx)
                    val auth = ctx.getSharedPreferences("msl_auth", Context.MODE_PRIVATE)
                    val cachedName = p.getString("name", null)
                        ?.takeIf { it.isNotBlank() && it != "قارئ السلايم" }
                        ?: auth.getString("name", null)?.takeIf { it.isNotBlank() && it != "قارئ السلايم" }
                    if (cachedName != null) {
                        saveProfile(
                            ctx,
                            cachedName,
                            imageData(ctx, "msl_avatar.img") ?: auth.getString("picture", null),
                            imageData(ctx, "msl_cover.img"),
                        )
                    }
                }
                syncSourceSettings(ctx)
                syncMangaFavorites(ctx)
                syncNovelFavorites(ctx)
            }
        }.start()
    }

    private fun syncNovelFavorites(ctx: Context) {
        val token = MslSupabase.token(ctx) ?: return
        val uid = MslSupabase.uid(ctx)
        if (uid.isEmpty()) return
        val local = NovelFavoritesStore(ctx).all()
        val remoteResult = MslSupabase.call(
            "GET",
            "/rest/v1/user_favorites?select=item_key,title,cover,source_id,added_at&user_id=eq.$uid&item_type=eq.novel&order=added_at.desc",
            null,
            token,
        )
        if (remoteResult.first !in 200..299) return
        val remote = JSONArray(remoteResult.second).let { rows ->
            List(rows.length()) { i ->
                val row = rows.getJSONObject(i)
                val key = row.optString("item_key")
                val split = key.split("::", limit = 2)
                NovelFavoriteEntry(
                    sourceId = row.optString("source_id").ifEmpty { split.getOrNull(0).orEmpty() },
                    novelPath = split.getOrNull(1).orEmpty(),
                    title = row.optString("title"),
                    cover = row.optString("cover").ifEmpty { null },
                    addedAt = row.optLong("added_at", System.currentTimeMillis()),
                )
            }.filter { it.sourceId.isNotEmpty() && it.novelPath.isNotEmpty() }
        }
        if (local.isEmpty() && remote.isNotEmpty()) {
            NovelFavoritesStore(ctx).replace(remote)
            return
        }
        if (local.isEmpty() && remote.isEmpty()) return
        val payload = JSONArray()
        local.forEach { item ->
            payload.put(
                JSONObject()
                    .put("user_id", uid)
                    .put("item_type", "novel")
                    .put("item_key", "${item.sourceId}::${item.novelPath}")
                    .put("title", item.title)
                    .put("cover", item.cover ?: JSONObject.NULL)
                    .put("source_id", item.sourceId)
                    .put("added_at", item.addedAt),
            )
        }
        MslSupabase.call("POST", "/rest/v1/user_favorites", payload.toString(), token, "resolution=merge-duplicates,return=minimal")
    }

    fun syncNovelFavoritesNow(ctx: Context) {
        Thread { runCatching { syncNovelFavorites(ctx) } }.start()
    }
}
