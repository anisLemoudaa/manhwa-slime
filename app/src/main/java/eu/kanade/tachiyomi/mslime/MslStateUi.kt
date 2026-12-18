package eu.kanade.tachiyomi.mslime

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tachiyomi.presentation.core.components.SlimeIllustration
import tachiyomi.presentation.core.components.SlimeMood

// ----------------------------------------------------------------------------------------------
// (9) اتجاه النص: عناوين عربية/إنجليزية مختلطة بلا انقلاب علامات الترقيم أو الأرقام
// ----------------------------------------------------------------------------------------------

/** يعزل النص عن محيطه (FSI…PDI) فتبقى علامات الترقيم والأرقام في مكانها الصحيح داخل جملة معاكسة الاتجاه. */
fun String.bidiIsolated(): String = if (isEmpty()) this else "\u2068$this\u2069"

/** اتجاه الفقرة يتبع اتجاه الواجهة دائمًا، فتصطف كل العناوين (عربية وإنجليزية) على جهة واحدة. */
@Composable
fun mslParagraphDirection(): TextDirection =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr

@Composable
fun MslTitleText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    Text(
        text = text.bidiIsolated(),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        minLines = minLines,
        maxLines = maxLines,
        overflow = overflow,
        textAlign = TextAlign.Start,
        style = LocalTextStyle.current.copy(textDirection = mslParagraphDirection()),
    )
}

// ----------------------------------------------------------------------------------------------
// (8) تأثير الضغط على البطاقات
// ----------------------------------------------------------------------------------------------

fun Modifier.mslPressScale(source: MutableInteractionSource, pressedScale: Float = 0.96f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "mslPress",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** نقر مع تصغير لطيف عند اللمس (بدل الموجة الافتراضية) للبطاقات والأغلفة. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.mslPressable(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    this
        .mslPressScale(source)
        .combinedClickable(interactionSource = source, indication = null, onClick = onClick, onLongClick = onLongClick)
}

// ----------------------------------------------------------------------------------------------
// (7) حالات فارغة وخطأ موحّدة: شخصية السلايم + عنوان قصير + جملة + زر إجراء
// ----------------------------------------------------------------------------------------------

@Composable
fun MslStateView(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    mood: SlimeMood = SlimeMood.Neutral,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    compact: Boolean = false,
    titleColor: Color = MslDesignTokens.textPrimary,
    messageColor: Color = MslDesignTokens.textSecondary,
) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp, vertical = if (compact) 20.dp else 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(if (compact) 96.dp else 132.dp)
                    .background(
                        Brush.radialGradient(listOf(MslDesignTokens.accent.copy(alpha = 0.16f), Color.Transparent)),
                        CircleShape,
                    ),
            )
            SlimeIllustration(Modifier.size(if (compact) 64.dp else 88.dp), mood = mood)
        }
        Spacer(Modifier.height(14.dp))
        if (title != null) {
            Text(title, color = titleColor, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
        }
        Text(
            message,
            color = messageColor,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 300.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            ActionPrimary(
                text = actionLabel,
                onClick = onAction,
                height = 46.dp,
                accent = MslDesignTokens.accent,
                modifier = Modifier.widthIn(min = 160.dp),
            )
        }
        if (secondaryLabel != null && onSecondary != null) {
            TextButton(onClick = onSecondary) { Text(secondaryLabel, color = messageColor) }
        }
    }
}

/** شاشة تحميل كاملة بشخصية السلايم بدل الدوّار العام. مرّر [progress] لإظهار شريط تقدّم. */
@Composable
fun MslSlimeLoader(
    modifier: Modifier = Modifier.fillMaxSize(),
    message: String? = null,
    progress: Float? = null,
    messageColor: Color = MslDesignTokens.textMuted,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        SlimeIllustration(Modifier.size(64.dp), mood = SlimeMood.Happy)
        if (message != null) {
            Spacer(Modifier.height(12.dp))
            Text(message, color = messageColor, fontSize = 13.sp)
        }
        if (progress != null) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.width(160.dp).clip(CircleShape),
                color = MslDesignTokens.accent,
                trackColor = MslDesignTokens.border,
            )
        }
    }
}
