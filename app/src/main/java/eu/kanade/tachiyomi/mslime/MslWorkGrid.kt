package eu.kanade.tachiyomi.mslime

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One shared definition of the works grid so the novels and manhwa catalogs are identical:
 * three columns, fixed 2:3 covers, two-line titles and one reserved subtitle line.
 */
internal object MslWorkGridDefaults {
    val columns: GridCells = GridCells.Fixed(3)
    val contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 24.dp)
    val horizontalSpacing: Dp = 10.dp
    val verticalSpacing: Dp = 16.dp
    val coverShape = RoundedCornerShape(12.dp)
    const val COVER_RATIO = 2f / 3f
}

@Composable
internal fun MslWorkGrid(
    modifier: Modifier = Modifier,
    state: LazyGridState,
    content: LazyGridScope.() -> Unit,
) {
    LazyVerticalGrid(
        columns = MslWorkGridDefaults.columns,
        state = state,
        modifier = modifier,
        contentPadding = MslWorkGridDefaults.contentPadding,
        horizontalArrangement = Arrangement.spacedBy(MslWorkGridDefaults.horizontalSpacing),
        verticalArrangement = Arrangement.spacedBy(MslWorkGridDefaults.verticalSpacing),
        content = content,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MslWorkCard(
    title: String,
    cover: Any?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    description: String = title,
    onLongClick: (() -> Unit)? = null,
    coverContent: (@Composable BoxScope.() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .mslPressable(onClick = onClick, onLongClick = onLongClick)
            .clip(MslWorkGridDefaults.coverShape)
            .semantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(MslWorkGridDefaults.COVER_RATIO)
                .clip(MslWorkGridDefaults.coverShape)
                .background(MslDesignTokens.surfaceRaised)
                .border(1.dp, MslDesignTokens.border.copy(alpha = 0.72f), MslWorkGridDefaults.coverShape),
        ) {
            if (coverContent != null) {
                coverContent()
            } else if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            badge?.let {
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                    shape = CircleShape,
                    color = MslDesignTokens.accent,
                ) {
                    Text(
                        it,
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = MslDesignTokens.background,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
        MslTitleText(
            text = title,
            color = MslDesignTokens.textPrimary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            minLines = 2,
            maxLines = 2,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MslDesignTokens.glassSurface)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        MslTitleText(
            text = subtitle?.takeIf(String::isNotBlank) ?: " ",
            color = MslDesignTokens.textMuted,
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MslDesignTokens.glassSurface)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}

/** Placeholder cells with the same proportions as [MslWorkCard]. */
@Composable
internal fun MslWorkGridSkeleton(state: LazyGridState, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "mslWorkSkeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "mslWorkSkeletonAlpha",
    )
    MslWorkGrid(modifier = modifier, state = state) {
        items(12) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(MslWorkGridDefaults.COVER_RATIO)
                        .clip(MslWorkGridDefaults.coverShape)
                        .alpha(pulse)
                        .background(MslDesignTokens.surfaceHighest),
                )
                Box(
                    Modifier.fillMaxWidth(0.8f).height(12.dp).clip(CircleShape)
                        .alpha(pulse).background(MslDesignTokens.surfaceHighest),
                )
                Box(
                    Modifier.fillMaxWidth(0.45f).height(10.dp).clip(CircleShape)
                        .alpha(pulse).background(MslDesignTokens.surfaceRaised),
                )
            }
        }
    }
}

/**
 * Pill search bar used at the top of both catalogs. Pass [onQueryChange] to make it an editable
 * field (novels); pass [onClick] to make it a button that opens a search screen (manhwa).
 */
@Composable
internal fun MslCatalogSearchBar(
    query: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    onQueryChange: ((String) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(CircleShape)
            .then(if (onQueryChange == null && onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = CircleShape,
        color = MslDesignTokens.surface,
        border = BorderStroke(1.dp, MslDesignTokens.border),
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(MslDesignTokens.accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                MslSvgIcon(MslSvgIcons.Search, null, tint = MslDesignTokens.accentBright, modifier = Modifier.size(21.dp))
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (onQueryChange != null) {
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = MslDesignTokens.textPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(MslDesignTokens.accentBright),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text(placeholder, color = MslDesignTokens.textMuted, fontSize = 15.sp, maxLines = 1)
                            }
                            inner()
                        },
                    )
                } else {
                    Text(placeholder, color = MslDesignTokens.textMuted, fontSize = 15.sp, maxLines = 1)
                }
            }
            trailing?.invoke()
        }
    }
}

/**
 * Runs [fetch] for every item in parallel and hands each result to [onResult] as soon as it
 * arrives, instead of waiting for the slowest source. Sources that have not answered within
 * [timeoutMs] are abandoned. [onFinished] runs once, inside this call, after the last result or
 * the deadline (so UI state is finalized even if a blocking source never returns).
 */
internal suspend fun <S, T> mslFetchProgressively(
    items: List<S>,
    timeoutMs: Long = 12_000L,
    fetch: suspend (S) -> T,
    onResult: suspend (T) -> Unit,
    onFinished: suspend () -> Unit,
) {
    coroutineScope {
        val channel = Channel<T>(Channel.UNLIMITED)
        val jobs = items.map { item ->
            launch(Dispatchers.IO) { channel.send(fetch(item)) }
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        var received = 0
        while (received < items.size) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) break
            val next = withTimeoutOrNull(remaining) { channel.receive() } ?: break
            received++
            onResult(next)
        }
        jobs.forEach { it.cancel() }
        onFinished()
    }
}
