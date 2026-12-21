package tachiyomi.presentation.core.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.R

enum class SlimeMood { Happy, Neutral, Sad }

/**
 * شخصية «السلايم» في حالات الفراغ والخطأ والتحميل، مع حركة تنفّس خفيفة.
 * تُبقى mood وbodyColor للتوافق مع مواضع الاستخدام الحالية؛ الصورة لها مظهر ثابت.
 * (أُزيل مسار اللمعة القديم المرسوم بالكود لأنه كان مرتبطًا بشكل السلايم السابق.)
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun SlimeIllustration(
    modifier: Modifier = Modifier,
    mood: SlimeMood = SlimeMood.Neutral,
    bodyColor: Color = Color(0xFFB9E653),
    animate: Boolean = true,
) {
    val transition = rememberInfiniteTransition(label = "slime")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (animate) 1f else 0f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "slimeBob",
    )

    Box(
        modifier = modifier.graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f)
            translationY = -5.dp.toPx() * t
            scaleY = 1f - 0.05f * t
            scaleX = 1f + 0.035f * t
        },
    ) {
        Image(
            painter = painterResource(R.drawable.msl_slime_original),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.matchParentSize(),
        )
    }
}
