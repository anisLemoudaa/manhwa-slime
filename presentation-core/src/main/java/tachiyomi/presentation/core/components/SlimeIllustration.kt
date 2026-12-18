package tachiyomi.presentation.core.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.R

enum class SlimeMood { Happy, Neutral, Sad }

/**
 * شخصية «السلايم» الأصلية في حالات الفراغ والخطأ والتحميل، مع حركة تنفّس ولمعة
 * قصيرة تنزلق على الحافة الداخلية لمحيط الجسم.
 * تُبقى mood وbodyColor للتوافق مع مواضع الاستخدام الحالية؛ الصورة الأصلية لها مظهر ثابت.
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
    val outlineProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (animate) 1f else 0f,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "slimeOutlineGlint",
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

        if (animate) {
            Canvas(Modifier.matchParentSize()) {
                val sourceWidth = 910f
                val sourceHeight = 694f
                val aspectRatio = sourceWidth / sourceHeight
                val fittedWidth = minOf(size.width, size.height * aspectRatio)
                val fittedHeight = fittedWidth / aspectRatio
                val left = (size.width - fittedWidth) / 2f
                val top = (size.height - fittedHeight) / 2f
                val scaleX = fittedWidth / sourceWidth
                val scaleY = fittedHeight / sourceHeight

                // إزاحة المسار قليلًا إلى الداخل كي يبقى الخط فوق جسم السلايم لا خارجه.
                fun point(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(
                    x = left + (455f + (x - 455f) * 0.96f) * scaleX,
                    y = top + (347f + (y - 347f) * 0.96f) * scaleY,
                )

                val outline = Path().apply {
                    moveTo(point(462f, 7f).x, point(462f, 7f).y)
                    cubicTo(
                        point(490f, 7f).x, point(490f, 7f).y,
                        point(511f, 34f).x, point(511f, 34f).y,
                        point(530f, 72f).x, point(530f, 72f).y,
                    )
                    cubicTo(
                        point(550f, 111f).x, point(550f, 111f).y,
                        point(566f, 143f).x, point(566f, 143f).y,
                        point(601f, 166f).x, point(601f, 166f).y,
                    )
                    cubicTo(
                        point(638f, 190f).x, point(638f, 190f).y,
                        point(687f, 204f).x, point(687f, 204f).y,
                        point(727f, 236f).x, point(727f, 236f).y,
                    )
                    cubicTo(
                        point(772f, 273f).x, point(772f, 273f).y,
                        point(795f, 322f).x, point(795f, 322f).y,
                        point(805f, 375f).x, point(805f, 375f).y,
                    )
                    cubicTo(
                        point(814f, 425f).x, point(814f, 425f).y,
                        point(806f, 478f).x, point(806f, 478f).y,
                        point(784f, 520f).x, point(784f, 520f).y,
                    )
                    cubicTo(
                        point(757f, 568f).x, point(757f, 568f).y,
                        point(705f, 591f).x, point(705f, 591f).y,
                        point(644f, 606f).x, point(644f, 606f).y,
                    )
                    cubicTo(
                        point(579f, 622f).x, point(579f, 622f).y,
                        point(500f, 627f).x, point(500f, 627f).y,
                        point(421f, 625f).x, point(421f, 625f).y,
                    )
                    cubicTo(
                        point(337f, 623f).x, point(337f, 623f).y,
                        point(255f, 614f).x, point(255f, 614f).y,
                        point(195f, 590f).x, point(195f, 590f).y,
                    )
                    cubicTo(
                        point(145f, 570f).x, point(145f, 570f).y,
                        point(116f, 538f).x, point(116f, 538f).y,
                        point(104f, 492f).x, point(104f, 492f).y,
                    )
                    cubicTo(
                        point(91f, 443f).x, point(91f, 443f).y,
                        point(98f, 387f).x, point(98f, 387f).y,
                        point(117f, 344f).x, point(117f, 344f).y,
                    )
                    cubicTo(
                        point(137f, 299f).x, point(137f, 299f).y,
                        point(175f, 269f).x, point(175f, 269f).y,
                        point(220f, 241f).x, point(220f, 241f).y,
                    )
                    cubicTo(
                        point(271f, 211f).x, point(271f, 211f).y,
                        point(333f, 194f).x, point(333f, 194f).y,
                        point(383f, 177f).x, point(383f, 177f).y,
                    )
                    cubicTo(
                        point(431f, 161f).x, point(431f, 161f).y,
                        point(455f, 133f).x, point(455f, 133f).y,
                        point(466f, 96f).x, point(466f, 96f).y,
                    )
                    cubicTo(
                        point(474f, 65f).x, point(474f, 65f).y,
                        point(469f, 31f).x, point(469f, 31f).y,
                        point(462f, 7f).x, point(462f, 7f).y,
                    )
                    close()
                }

                val outlineLength = PathMeasure().run {
                    setPath(outline, forceClosed = false)
                    length
                }
                if (outlineLength > 0f) {
                    val glintLength = outlineLength * 0.055f
                    val dash = PathEffect.dashPathEffect(
                        intervals = floatArrayOf(glintLength, outlineLength - glintLength),
                        phase = -outlineProgress * outlineLength,
                    )
                    drawPath(
                        path = outline,
                        color = Color(0xFFF2FCFF).copy(alpha = 0.92f),
                        style = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash),
                    )
                }
            }
        }
    }
}
