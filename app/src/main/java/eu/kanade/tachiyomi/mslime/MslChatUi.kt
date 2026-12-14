package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.launch
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.PeopleAlt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dayFormat = DateTimeFormatter.ofPattern("d/M")
private const val ONLINE_WINDOW_MS = 100_000L

internal fun chatClock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(clockFormat)

internal fun chatListTime(ms: Long): String {
    if (ms <= 0L) return ""
    val date = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    return when (date.toLocalDate()) {
        today -> date.format(clockFormat)
        today.minusDays(1) -> "أمس"
        else -> date.format(dayFormat)
    }
}

internal fun chatDayLabel(ms: Long): String {
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when (d) {
        today -> "اليوم"
        today.minusDays(1) -> "أمس"
        else -> d.format(DateTimeFormatter.ofPattern("d/M/yyyy"))
    }
}

internal fun isRecentlySeen(lastSeen: Long?): Boolean = lastSeen != null && System.currentTimeMillis() - lastSeen < ONLINE_WINDOW_MS

internal fun chatLastSeen(lastSeen: Long?): String {
    if (lastSeen == null) return ""
    val diff = System.currentTimeMillis() - lastSeen
    return when {
        diff < ONLINE_WINDOW_MS -> "متصل الآن"
        diff < 3_600_000L -> "آخر ظهور منذ ${diff / 60_000L} د"
        diff < 86_400_000L -> "آخر ظهور منذ ${diff / 3_600_000L} س"
        else -> "آخر ظهور ${chatListTime(lastSeen)}"
    }
}

internal fun roleLabel(role: String): String = when (role) {
    "owner" -> "المالك"
    "admin" -> "مسؤول"
    "moderator" -> "مشرف"
    else -> "عضو"
}

internal fun roleRank(role: String): Int = when (role) {
    "owner" -> 4
    "admin" -> 3
    "moderator" -> 2
    else -> 1
}

internal val ChatCategories = listOf("روايات الفانتازيا", "المانهوا الصينية", "الكتّاب والرسامون", "أكشن", "رومانسية", "نقاشات عامة")

/** Full-screen RTL column with the app background and status bar inset. */
@Composable
internal fun ChatScreenFrame(
    transparent: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            Modifier
                .fillMaxSize()
                .then(if (transparent) Modifier else Modifier.background(MslDesignTokens.background))
                .statusBarsPadding(),
        ) { content() }
    }
}

@Composable
internal fun ChatHeaderBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { MslSvgIcon(MslSvgIcons.Back, "رجوع", tint = MslDesignTokens.textPrimary) }
        Text(
            title,
            modifier = Modifier.weight(1f),
            color = MslDesignTokens.textPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
internal fun ChatCountBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(
        modifier = modifier
            .heightIn(min = 18.dp)
            .widthIn(min = 18.dp)
            .clip(CircleShape)
            .background(MslDesignTokens.accent)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        // The number pops whenever it changes, so a new message is noticed without being noisy.
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                (scaleIn(spring(dampingRatio = 0.5f, stiffness = 500f), initialScale = 0.4f) + fadeIn(tween(120))) togetherWith
                    (scaleOut(targetScale = 0.4f) + fadeOut(tween(100)))
            },
            label = "unread-badge",
        ) { value ->
            Text(
                if (value > 99) "99+" else value.toString(),
                color = Color(0xFF10170A),
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun ChatUserAvatar(userId: String?, size: Dp, online: Boolean = false, onClick: (() -> Unit)? = null) {
    val version by MslChatDirectory.version.collectAsState()
    val brief = remember(userId, version) { MslChatDirectory.user(userId) }
    Box(modifier = if (onClick != null) Modifier.size(size).clickable(onClick = onClick) else Modifier.size(size)) {
        MslSocialAvatar(brief?.avatar, brief?.name.orEmpty(), size, brief?.frame)
        if (online) {
            val pulse by rememberInfiniteTransition(label = "online-pulse").animateFloat(
                initialValue = 1f,
                targetValue = 2f,
                animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Restart),
                label = "pulse",
            )
            Box(Modifier.size(size * 0.28f).align(Alignment.BottomEnd)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = pulse
                            scaleY = pulse
                            alpha = (2f - pulse) * 0.45f
                        }
                        .clip(CircleShape)
                        .background(MslDesignTokens.success),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MslDesignTokens.success)
                        .border(2.dp, MslDesignTokens.background, CircleShape),
                )
            }
        }
    }
}

@Composable
internal fun ChatGroupAvatar(conversationId: String, size: Dp) {
    val version by MslChatDirectory.version.collectAsState()
    val avatar = remember(conversationId, version) { MslChatDirectory.groupAvatar(conversationId) }
    val inset = if (avatar?.frameId != null) 4.dp else 0.dp
    Box(
        Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (avatar?.data != null) {
            MslSocialImage(avatar.data, Modifier.fillMaxSize().padding(inset).clip(CircleShape))
        } else {
            Box(
                Modifier.fillMaxSize().padding(inset).clip(CircleShape).background(MslDesignTokens.accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MaterialSymbols.Rounded.PeopleAlt, null, Modifier.size(size * 0.5f), tint = MslDesignTokens.accentBright)
            }
        }
        avatar?.frameId?.let { CommunityAvatarFrameRing(it, Modifier.fillMaxSize()) }
    }
}

internal data class CommunityAvatarFrameChoice(val id: String?, val label: String, val colors: List<Color>)

internal val CommunityAvatarFrameChoices = listOf(
    CommunityAvatarFrameChoice(null, "بدون", listOf(Color.Transparent, Color.Transparent)),
    CommunityAvatarFrameChoice("gold", "ذهبي", listOf(Color(0xFFFFD76A), Color(0xFFFF9F43), Color(0xFFFFE7A1))),
    CommunityAvatarFrameChoice("flame", "ناري", listOf(Color(0xFFFF5C35), Color(0xFFFFC247), Color(0xFFD91E41))),
    CommunityAvatarFrameChoice("ice", "جليدي", listOf(Color(0xFF8DE9FF), Color(0xFF4387FF), Color(0xFFD9FBFF))),
    CommunityAvatarFrameChoice("violet", "بنفسجي", listOf(Color(0xFFD36BFF), Color(0xFF764BFF), Color(0xFFFFA4EA))),
    CommunityAvatarFrameChoice("emerald", "زمردي", listOf(Color(0xFF79F2B1), Color(0xFF14A878), Color(0xFFC4FFE0))),
)

@Composable
internal fun CommunityAvatarFrameRing(frameId: String, modifier: Modifier = Modifier) {
    val choice = remember(frameId) { CommunityAvatarFrameChoices.firstOrNull { it.id == frameId } }
        ?: return
    Box(
        modifier
            .border(3.dp, androidx.compose.ui.graphics.Brush.sweepGradient(choice.colors), CircleShape)
            .padding(3.dp)
            .border(1.dp, choice.colors.first().copy(alpha = 0.95f), CircleShape),
    )
}

@Composable
internal fun CommunityAvatarFramePicker(selected: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CommunityAvatarFrameChoices.forEach { choice ->
            val isSelected = selected == choice.id
            Column(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) MslDesignTokens.accent.copy(alpha = 0.16f) else MslDesignTokens.surface)
                    .then(if (isSelected) Modifier.border(1.dp, MslDesignTokens.accentBright, RoundedCornerShape(12.dp)) else Modifier)
                    .clickable { onSelect(choice.id) }
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(MslDesignTokens.surfaceHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MaterialSymbols.Rounded.PeopleAlt, null, Modifier.size(19.dp), tint = MslDesignTokens.accentBright)
                    }
                    choice.id?.let { CommunityAvatarFrameRing(it, Modifier.fillMaxSize()) }
                }
                Text(choice.label, color = MslDesignTokens.textSecondary, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

/** Authenticated image from the private chat bucket, with an optional local preview while uploading. */
@Composable
internal fun ChatImage(
    path: String?,
    local: Bitmap?,
    width: Int,
    height: Int,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    onClick: (() -> Unit)? = null,
) {
    val context: Context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = local, path, local) {
        if (local != null) {
            value = local
        } else if (path != null) {
            value = withContext(Dispatchers.IO) { MslChatApi.loadImage(context, path) }
        }
    }
    val ratio = if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.6f, 1.8f) else 1f
    val base = modifier.widthIn(max = 260.dp).aspectRatio(ratio).clip(shape)
    Box(
        if (onClick != null) base.clickable(onClick = onClick) else base,
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = bitmap, animationSpec = tween(260), label = "chat-image") { image ->
            if (image != null) {
                Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize().background(MslDesignTokens.surfaceHighest), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MslDesignTokens.accentBright)
                }
            }
        }
    }
}

@Composable
internal fun ChatEmptyState(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(subtitle, color = MslDesignTokens.textMuted, fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
internal fun rememberChatBusy() = remember { mutableStateOf(false) }

/** Messenger-style bouncing dots shown while somebody is typing. */
@Composable
internal fun ChatTypingDots(color: Color, dotSize: Dp = 7.dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "typing")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(dotSize * 0.55f), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { index ->
            val phase by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(index * 150),
                ),
                label = "dot$index",
            )
            Box(
                Modifier
                    .size(dotSize)
                    .graphicsLayer {
                        translationY = -dotSize.toPx() * 0.7f * phase
                        alpha = 0.45f + 0.55f * phase
                    }
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

/** Springy entrance for a message bubble: it grows out of the corner nearest to its sender. */
@Composable
internal fun ChatAppear(enabled: Boolean, fromEnd: Boolean, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) progress.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium))
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val originX = if (fromEnd != rtl) 1f else 0f
    Box(
        Modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            val scale = 0.82f + 0.18f * p
            scaleX = scale
            scaleY = scale
            translationY = (1f - p) * 26.dp.toPx()
            transformOrigin = TransformOrigin(originX, 1f)
        },
    ) { content() }
}

/**
 * Swipe a message to the left to reply to it (like Messenger/WhatsApp): the bubble follows the finger, a reply icon
 * is revealed on the right, a light haptic tick confirms that the threshold was reached, and releasing past it starts the reply.
 */
@Composable
internal fun ChatSwipeToReply(enabled: Boolean, onReply: () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnReply by rememberUpdatedState(onReply)
    val threshold = with(density) { 64.dp.toPx() }
    val maxDrag = threshold * 1.35f
    var dragX by remember { mutableFloatStateOf(0f) }
    var armed by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    fun settle() {
        scope.launch { animate(dragX, 0f, animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)) { value, _ -> dragX = value } }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { armed = false },
                    onDragEnd = {
                        if (dragX <= -threshold) currentOnReply()
                        armed = false
                        settle()
                    },
                    onDragCancel = {
                        armed = false
                        settle()
                    },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        dragX = (dragX + amount).coerceIn(-maxDrag, 0f)
                        if (dragX <= -threshold && !armed) {
                            armed = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        } else if (dragX > -threshold && armed) {
                            armed = false
                        }
                    },
                )
            },
    ) {
        val progress = (-dragX / threshold).coerceIn(0f, 1f)
        if (progress > 0.02f) {
            Box(
                Modifier
                    .align(if (rtl) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 10.dp)
                    .size(30.dp)
                    .graphicsLayer {
                        alpha = progress
                        val pop = if (armed) 1.15f else 0.6f + 0.4f * progress
                        scaleX = pop
                        scaleY = pop
                    }
                    .clip(CircleShape)
                    .background(if (armed) MslDesignTokens.accentBright else MslDesignTokens.surfaceHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_msl_reply),
                    contentDescription = "رد",
                    modifier = Modifier.size(16.dp),
                    tint = if (armed) MslDesignTokens.background else MslDesignTokens.textSecondary,
                )
            }
        }
        Box(Modifier.offset { IntOffset(dragX.toInt(), 0) }) { content() }
    }
}

/** Inbox rows glide in one after another the first time they are shown ([enabled] is false for rows already seen). */
@Composable
internal fun ChatStaggerIn(enabled: Boolean, index: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) {
            delay(minOf(index, 8) * 45L)
            progress.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
        }
    }
    Box(
        modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 22.dp.toPx()
        },
    ) { content() }
}

/** Small springy entrance for things that appear after the fact (a new reaction, a badge). */
@Composable
internal fun ChatPopIn(content: @Composable () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 450f)) }
    Box(
        Modifier.graphicsLayer {
            val scale = 0.5f + 0.5f * progress.value
            scaleX = scale
            scaleY = scale
            alpha = progress.value.coerceIn(0f, 1f)
        },
    ) { content() }
}
