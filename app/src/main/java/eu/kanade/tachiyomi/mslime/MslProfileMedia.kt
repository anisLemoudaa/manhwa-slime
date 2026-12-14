package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.ViewGroup
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Private profile GIF/MP4 storage. Static avatars continue to use user_profiles.avatar_data. */
object MslProfileMedia {
    private const val BUCKET = "profile-media"
    private const val MAX_GIF_BYTES = 8 * 1024 * 1024
    private const val MAX_VIDEO_BYTES = 15 * 1024 * 1024
    const val MAX_VIDEO_DURATION_MS = 7_000L

    /** Returns the cloud media type, null for an ordinary still image, or a sentinel for unsupported video. */
    fun mediaTypeFor(context: Context, uri: Uri): String? {
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        val name = uri.lastPathSegment?.lowercase().orEmpty()
        return when {
            mime == "image/gif" || name.endsWith(".gif") -> "gif"
            mime == "video/mp4" || name.endsWith(".mp4") -> "video/mp4"
            mime.startsWith("video/") -> "unsupported-video"
            else -> null
        }
    }

    fun save(context: Context, uri: Uri): MslCloudSync.ProfileSaveResult {
        val type = mediaTypeFor(context, uri)
            ?: return MslCloudSync.ProfileSaveResult(false, "اختر ملف GIF أو فيديو MP4 أو صورة ثابتة.")
        if (type == "unsupported-video") {
            return MslCloudSync.ProfileSaveResult(false, "صيغة الفيديو غير مدعومة. استخدم MP4 بترميز متوافق مع Android.")
        }
        val maxBytes = if (type == "gif") MAX_GIF_BYTES else MAX_VIDEO_BYTES
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) throw IllegalArgumentException("PROFILE_MEDIA_TOO_LARGE")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: return MslCloudSync.ProfileSaveResult(false, "تعذّرت قراءة الملف المحدد من الجهاز.")
        } catch (failure: Exception) {
            val message = if (failure.message == "PROFILE_MEDIA_TOO_LARGE") {
                if (type == "gif") "حجم ملف GIF يتجاوز 8 ميغابايت." else "حجم الفيديو يتجاوز 15 ميغابايت."
            } else {
                "تعذّرت قراءة الملف المحدد. اختره مرة أخرى."
            }
            return MslCloudSync.ProfileSaveResult(false, message)
        }
        if (bytes.isEmpty()) return MslCloudSync.ProfileSaveResult(false, "الملف المحدد فارغ أو غير قابل للقراءة.")

        val poster = try {
            if (type == "gif") {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر فك صورة GIF.")
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر التحقق من مدة الفيديو.")
                    if (duration !in 1..MAX_VIDEO_DURATION_MS) {
                        return MslCloudSync.ProfileSaveResult(false, "يجب ألا تتجاوز مدة فيديو البروفايل 7 ثوانٍ.")
                    }
                    retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر استخراج صورة المعاينة من الفيديو.")
                } finally {
                    retriever.release()
                }
            }
        } catch (failure: Exception) {
            return MslCloudSync.ProfileSaveResult(false, "تعذّر التحقق من الملف أو استخراجه. جرّب ملف GIF أو MP4 آخر.")
        }
        val posterData = try {
            encodePoster(poster)
        } finally {
            poster.recycle()
        } ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر تجهيز صورة المعاينة.")

        val token = MslSupabase.token(context)
            ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر إنشاء جلسة Supabase. سجّل الدخول ثم أعد المحاولة.")
        val uid = MslSupabase.uid(context)
        if (uid.isBlank()) return MslCloudSync.ProfileSaveResult(false, "تعذّر تحديد الحساب الحالي. سجّل الدخول ثم أعد المحاولة.")
        val extension = if (type == "gif") "gif" else "mp4"
        val path = "$uid/${UUID.randomUUID()}.$extension"
        val uploadStatus = upload(context, token, path, type, bytes)
        if (uploadStatus !in 200..299) {
            val message = when (uploadStatus) {
                0 -> "تعذّر رفع الوسائط. تحقق من الاتصال ثم أعد المحاولة."
                401, 403 -> "رفض الخادم رفع الوسائط. سجّل الدخول مرة أخرى."
                413 -> "حجم الملف أكبر من المسموح به في التخزين."
                else -> "تعذّر رفع الوسائط (رمز $uploadStatus)."
            }
            return MslCloudSync.ProfileSaveResult(false, message)
        }

        val remote = MslCloudSync.profile(context)
        val name = remote?.name?.takeIf(String::isNotBlank)
            ?: context.getSharedPreferences("msl_profile", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
            ?: context.getSharedPreferences("msl_auth", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
            ?: "قارئ السلايم"
        val result = MslCloudSync.saveProfileDetailed(
            context,
            name,
            posterData,
            remote?.cover ?: MslCloudSync.imageData(context, "msl_cover.img"),
            profileMediaPath = path,
            profileMediaType = type,
        )
        if (result.saved) {
            MslCloudSync.applyProfile(
                context,
                MslCloudSync.Profile(
                    name = name,
                    avatar = posterData,
                    cover = remote?.cover,
                    level = remote?.level ?: 1,
                    rank = remote?.rank ?: "F",
                    rankXp = remote?.rankXp ?: 0,
                    profileMediaPath = path,
                    profileMediaType = type,
                ),
            )
        }
        return result
    }

    private fun encodePoster(bitmap: Bitmap): String? {
        val prefix = "data:image/jpeg;base64,"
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
                    val output = ByteArrayOutputStream()
                    candidate.compress(Bitmap.CompressFormat.JPEG, quality, output)
                    val encoded = prefix + android.util.Base64.encodeToString(output.toByteArray(), android.util.Base64.NO_WRAP)
                    if (encoded.length <= 60 * 1024) return encoded
                }
            } finally {
                if (candidate !== bitmap) candidate.recycle()
            }
        }
        return null
    }

    private fun upload(context: Context, token: String, path: String, type: String, bytes: ByteArray): Int {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL("${MslSupabase.BASE}/storage/v1/object/$BUCKET/$path").openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("apikey", MslSupabase.KEY)
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", if (type == "gif") "image/gif" else "video/mp4")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            connection.responseCode
        } catch (_: Exception) {
            0
        } finally {
            connection?.disconnect()
        }
    }
}

/** Animated profile media is shown only on profile screens; chat and list avatars keep the static poster. */
@Composable
internal fun MslProfileMediaContent(path: String, type: String, posterData: String? = null) {
    val context = LocalContext.current
    val token = remember(path) { MslSupabase.token(context) }
    Box(Modifier.fillMaxSize()) {
        if (!posterData.isNullOrBlank()) {
            MslSocialImage(posterData, Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(Color.Black))
        }
        when {
            type == "gif" && token != null -> {
            val request = remember(path, token) {
                ImageRequest.Builder(context)
                    .data("${MslSupabase.BASE}/storage/v1/object/authenticated/profile-media/$path")
                    .httpHeaders(
                        NetworkHeaders.Builder()
                            .set("apikey", MslSupabase.KEY)
                            .set("Authorization", "Bearer $token")
                            .build(),
                    )
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = "صورة GIF للملف الشخصي",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            }
            type == "video/mp4" && token != null -> ProfileVideoView(path, token)
        }
    }
}

@Composable
private fun ProfileVideoView(path: String, token: String) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var videoView by remember(path) { mutableStateOf<VideoView?>(null) }
    var prepared by remember(path) { mutableStateOf(false) }
    val uri = remember(path) { Uri.parse("${MslSupabase.BASE}/storage/v1/object/authenticated/profile-media/$path") }
    val headers = remember(token) { mapOf("apikey" to MslSupabase.KEY, "Authorization" to "Bearer $token") }

    DisposableEffect(lifecycleOwner, path, videoView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> videoView?.pause()
                Lifecycle.Event.ON_RESUME -> if (prepared) videoView?.start()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            videoView?.stopPlayback()
        }
    }

    androidx.compose.runtime.key(path) {
        AndroidView(
            factory = { viewContext ->
                VideoView(viewContext).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    tag = path
                    visibility = android.view.View.INVISIBLE
                    videoView = this
                    setOnPreparedListener { player: MediaPlayer ->
                        player.isLooping = true
                        player.setVolume(0f, 0f)
                        prepared = true
                        visibility = android.view.View.VISIBLE
                        start()
                    }
                    setOnErrorListener { _, _, _ ->
                        prepared = false
                        visibility = android.view.View.INVISIBLE
                        true
                    }
                    setVideoURI(uri, headers)
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                if (view.tag != path) {
                    view.tag = path
                    view.visibility = android.view.View.INVISIBLE
                    prepared = false
                    view.setVideoURI(uri, headers)
                }
            },
        )
    }
}
