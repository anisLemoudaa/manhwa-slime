package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/** Private profile GIF/MP4 storage. Static avatars continue to use user_profiles.avatar_data. */
object MslProfileMedia {
    const val PROFILE_MEDIA_BUCKET = "profile-media"
    const val PROFILE_COVER_BUCKET = "profile-cover-media"
    private const val MAX_GIF_BYTES = 8 * 1024 * 1024
    private const val MAX_VIDEO_BYTES = 15 * 1024 * 1024
    const val MAX_VIDEO_DURATION_MS = 12_000L
    private const val VIDEO_TRACK_LIMIT_US = MAX_VIDEO_DURATION_MS * 1_000L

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

    fun save(context: Context, uri: Uri): MslCloudSync.ProfileSaveResult = saveMedia(context, uri, isCover = false)

    fun saveCover(context: Context, uri: Uri): MslCloudSync.ProfileSaveResult = saveMedia(context, uri, isCover = true)

    private fun saveMedia(context: Context, uri: Uri, isCover: Boolean): MslCloudSync.ProfileSaveResult {
        val type = mediaTypeFor(context, uri)
            ?: return MslCloudSync.ProfileSaveResult(false, "اختر ملف GIF أو فيديو MP4 أو صورة ثابتة.")
        if (type == "unsupported-video") {
            return MslCloudSync.ProfileSaveResult(false, "صيغة الفيديو غير مدعومة. استخدم MP4 بترميز متوافق مع Android.")
        }
        var trimmedVideo: File? = null
        val bytes = try {
            if (type == "video/mp4") {
                val duration = videoDurationMs(context, uri)
                    ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر التحقق من مدة الفيديو.")
                if (duration <= 0L) return MslCloudSync.ProfileSaveResult(false, "الفيديو فارغ أو غير قابل للقراءة.")
                if (duration > MAX_VIDEO_DURATION_MS) {
                    trimmedVideo = trimVideoToFirstTwelveSeconds(context, uri)
                        ?: return MslCloudSync.ProfileSaveResult(false, "تعذّر قص الفيديو تلقائيًا. جرّب ملف MP4 آخر.")
                    trimmedVideo!!.inputStream().use { readLimited(it, MAX_VIDEO_BYTES) }
                } else {
                    context.contentResolver.openInputStream(uri)?.use { readLimited(it, MAX_VIDEO_BYTES) }
                        ?: return MslCloudSync.ProfileSaveResult(false, "تعذّرت قراءة ملف الفيديو المحدد من الجهاز.")
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { readLimited(it, MAX_GIF_BYTES) }
                    ?: return MslCloudSync.ProfileSaveResult(false, "تعذّرت قراءة الملف المحدد من الجهاز.")
            }
        } catch (failure: Exception) {
            val message = when {
                failure.message == "PROFILE_MEDIA_TOO_LARGE" && type == "gif" -> "حجم ملف GIF يتجاوز 8 ميغابايت."
                failure.message == "PROFILE_MEDIA_TOO_LARGE" -> "حجم الفيديو بعد القص يتجاوز 15 ميغابايت. اختر فيديو أقصر أو أقل دقة."
                else -> "تعذّرت قراءة الملف المحدد. اختره مرة أخرى."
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
                    if (trimmedVideo != null) retriever.setDataSource(trimmedVideo!!.absolutePath) else retriever.setDataSource(context, uri)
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
        val path = "$uid/${UUID.randomUUID()}.${if (type == "gif") "gif" else "mp4"}"
        val bucket = if (isCover) PROFILE_COVER_BUCKET else PROFILE_MEDIA_BUCKET
        val uploadStatus = upload(context, token, bucket, path, type, bytes)
        if (uploadStatus !in 200..299) {
            val message = when (uploadStatus) {
                0 -> "تعذّر رفع الوسائط. تحقق من الاتصال ثم أعد المحاولة."
                401, 403 -> "رفض الخادم رفع الوسائط. سجّل الدخول مرة أخرى."
                413 -> "حجم الفيديو بعد القص أكبر من المسموح به في التخزين."
                else -> "تعذّر رفع الوسائط (رمز $uploadStatus)."
            }
            return MslCloudSync.ProfileSaveResult(false, message)
        }

        val remote = MslCloudSync.profile(context)
        val name = remote?.name?.takeIf(String::isNotBlank)
            ?: context.getSharedPreferences("msl_profile", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
            ?: context.getSharedPreferences("msl_auth", Context.MODE_PRIVATE).getString("name", null)?.takeIf(String::isNotBlank)
            ?: "قارئ السلايم"
        val avatar = if (isCover) remote?.avatar ?: MslCloudSync.imageData(context, "msl_avatar.img") else posterData
        val cover = if (isCover) posterData else remote?.cover ?: MslCloudSync.imageData(context, "msl_cover.img")
        val result = MslCloudSync.saveProfileDetailed(
            context,
            name,
            avatar,
            cover,
            profileMediaPath = if (isCover) null else path,
            profileMediaType = if (isCover) null else type,
            coverMediaPath = if (isCover) path else null,
            coverMediaType = if (isCover) type else null,
        )
        if (result.saved) {
            MslCloudSync.applyProfile(
                context,
                MslCloudSync.Profile(
                    name = name,
                    avatar = avatar,
                    cover = cover,
                    level = remote?.level ?: 1,
                    rank = remote?.rank ?: "F",
                    rankXp = remote?.rankXp ?: 0,
                    profileMediaPath = if (isCover) remote?.profileMediaPath else path,
                    profileMediaType = if (isCover) remote?.profileMediaType else type,
                    coverMediaPath = if (isCover) path else remote?.coverMediaPath,
                    coverMediaType = if (isCover) type else remote?.coverMediaType,
                ),
            )
        }
        return result
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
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
        return output.toByteArray()
    }

    private fun videoDurationMs(context: Context, uri: Uri): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    /** Remuxes, without re-encoding, only the samples within the first twelve seconds. */
    private fun trimVideoToFirstTwelveSeconds(context: Context, uri: Uri): File? {
        val output = File(context.cacheDir, "profile_video_${UUID.randomUUID()}.mp4")
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor = MediaExtractor().apply { setDataSource(context, uri, null) }
            val trackMap = IntArray(extractor.trackCount) { -1 }
            var largestSample = 1024 * 1024
            var videoTrackCount = 0
            for (track in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(track)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    if (muxer == null) muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    trackMap[track] = muxer!!.addTrack(format)
                    extractor.selectTrack(track)
                    if (mime.startsWith("video/")) videoTrackCount++
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        largestSample = maxOf(largestSample, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                }
            }
            if (videoTrackCount == 0 || muxer == null) return null
            val rotationRetriever = MediaMetadataRetriever()
            val rotation = try {
                rotationRetriever.setDataSource(context, uri)
                rotationRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            } finally {
                rotationRetriever.release()
            }
            if (rotation in setOf(90, 180, 270)) muxer!!.setOrientationHint(rotation)
            muxer!!.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocateDirect(largestSample.coerceIn(1024 * 1024, 32 * 1024 * 1024))
            val info = MediaCodec.BufferInfo()
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            var copiedVideoSamples = 0
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val timeUs = extractor.sampleTime
                if (timeUs < 0L || timeUs >= VIDEO_TRACK_LIMIT_US) break
                val sourceTrack = extractor.sampleTrackIndex
                val outputTrack = trackMap.getOrElse(sourceTrack) { -1 }
                if (outputTrack >= 0) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = timeUs
                    info.flags = extractor.sampleFlags
                    muxer!!.writeSampleData(outputTrack, buffer, info)
                    if (extractor.getTrackFormat(sourceTrack).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                        copiedVideoSamples++
                    }
                }
                extractor.advance()
            }
            muxer!!.stop()
            muxerStarted = false
            output.takeIf { copiedVideoSamples > 0 && it.isFile && it.length() > 0L }
        } catch (_: Exception) {
            null
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
        }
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

    private fun upload(context: Context, token: String, bucket: String, path: String, type: String, bytes: ByteArray): Int {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL("${MslSupabase.BASE}/storage/v1/object/$bucket/$path").openConnection() as HttpURLConnection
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
internal fun MslProfileMediaContent(
    path: String,
    type: String,
    posterData: String? = null,
    bucket: String = MslProfileMedia.PROFILE_MEDIA_BUCKET,
) {
    val context = LocalContext.current
    // Token refresh performs a synchronous HTTP request; doing this during composition
    // on the main thread fails with NetworkOnMainThreadException and leaves only the poster.
    val token by produceState<String?>(initialValue = null, path, bucket) {
        value = withContext(Dispatchers.IO) { MslSupabase.token(context) }
        if (value == null) {
            android.util.Log.w("MslProfileMedia", "No valid Supabase session token for animated profile media")
        }
    }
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
                        .data("${MslSupabase.BASE}/storage/v1/object/authenticated/$bucket/$path")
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
                    onError = { state ->
                        android.util.Log.e("MslProfileMedia", "GIF request/decode failed for $bucket/$path", state.result.throwable)
                    },
                )
            }
            type == "video/mp4" -> ProfileVideoView(path, token, bucket)
        }
    }
}

@Composable
private fun ProfileVideoView(path: String, token: String?, bucket: String) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerState = remember(path, bucket) { mutableStateOf<MediaPlayer?>(null) }
    val surfaceState = remember(path, bucket) { mutableStateOf<Surface?>(null) }
    val preparedState = remember(path, bucket) { mutableStateOf(false) }
    var localVideo by remember(path, bucket) { mutableStateOf(profileVideoCacheFile(context, path, bucket)?.takeIf { it.isFile && it.length() > 0L }) }

    LaunchedEffect(path, token, bucket) {
        if (localVideo == null && token != null) {
            localVideo = withContext(Dispatchers.IO) { cacheProfileVideo(context, path, token, bucket) }
        }
    }

    fun attachPlayer(texture: SurfaceTexture) {
        val surface = Surface(texture)
        surfaceState.value = surface
        val existingPlayer = playerState.value
        if (existingPlayer != null) {
            runCatching { existingPlayer.setSurface(surface) }
            if (preparedState.value && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                runCatching { existingPlayer.start() }
            }
            return
        }
        val player = MediaPlayer()
        playerState.value = player
        try {
            player.setSurface(surface)
            player.isLooping = true
            player.setVolume(0f, 0f)
            player.setOnPreparedListener { preparedPlayer ->
                preparedState.value = true
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) preparedPlayer.start()
            }
            player.setOnErrorListener { _, what, extra ->
                android.util.Log.e("MslProfileMedia", "Video playback failed for $bucket/$path (what=$what, extra=$extra)")
                preparedState.value = false
                true
            }
            player.setDataSource(localVideo!!.absolutePath)
            player.prepareAsync()
        } catch (failure: Exception) {
            android.util.Log.e("MslProfileMedia", "Unable to initialize video player for $bucket/$path", failure)
            playerState.value = null
            player.release()
        }
    }

    // Keep the player attached across Compose recompositions; only screen lifecycle and the
    // media identity should control pause, resume, and release.
    DisposableEffect(lifecycleOwner, path, bucket) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> playerState.value?.pause()
                Lifecycle.Event.ON_RESUME -> if (preparedState.value) playerState.value?.start()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerState.value?.release()
            playerState.value = null
            surfaceState.value?.release()
            surfaceState.value = null
            preparedState.value = false
        }
    }

    val videoFile = localVideo ?: return
    androidx.compose.runtime.key(videoFile.absolutePath) {
        AndroidView(
            factory = { viewContext ->
                TextureView(viewContext).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                            attachPlayer(surface)
                        }

                        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                            playerState.value?.pause()
                            playerState.value?.setSurface(null)
                            surfaceState.value?.release()
                            surfaceState.value = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                    }
                    if (isAvailable) surfaceTexture?.let(::attachPlayer)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun profileVideoCacheFile(context: Context, path: String, bucket: String): File? = runCatching {
    val digest = MessageDigest.getInstance("SHA-256").digest("$bucket/$path".toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }
    File(File(context.cacheDir, "profile_media").apply { mkdirs() }, "$digest.mp4")
}.getOrNull()

private fun cacheProfileVideo(context: Context, path: String, token: String, bucket: String): File? {
    val target = profileVideoCacheFile(context, path, bucket) ?: return null
    if (target.isFile && target.length() > 0L) return target
    var connection: HttpURLConnection? = null
    return try {
        val temp = File(target.parentFile, "${target.name}.part")
        connection = URL("${MslSupabase.BASE}/storage/v1/object/authenticated/$bucket/$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 60_000
        connection.setRequestProperty("apikey", MslSupabase.KEY)
        connection.setRequestProperty("Authorization", "Bearer $token")
        val responseCode = connection.responseCode
        if (responseCode !in 200..299) {
            android.util.Log.e("MslProfileMedia", "Video download failed for $bucket/$path (HTTP $responseCode)")
            return null
        }
        connection.inputStream.use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > 15L * 1024L * 1024L) return null
                    output.write(buffer, 0, count)
                }
            }
        }
        if (temp.isFile && temp.length() > 0L && temp.renameTo(target)) target else target.takeIf { it.isFile && it.length() > 0L }
    } catch (_: Exception) {
        null
    } finally {
        connection?.disconnect()
    }
}
