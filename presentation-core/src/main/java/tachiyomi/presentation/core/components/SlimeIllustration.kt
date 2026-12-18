package tachiyomi.presentation.core.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

enum class SlimeMood { Happy, Neutral, Sad }

/**
 * شخصية «السلايم» هوية التطبيق في الحالات الفارغة والخطأ والتحميل.
 * مرسومة بالكامل برمجيًا (بلا صور)، وتتنفّس بحركة خفيفة.
 */
@Composable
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
    Canvas(
        modifier = modifier.graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f)
            translationY = -5.dp.toPx() * t
            scaleY = 1f - 0.05f * t
            scaleX = 1f + 0.035f * t
        },
    ) {
        val s = size.minDimension / 100f
        val ox = (size.width - 100f * s) / 2f
        val oy = (size.height - 100f * s) / 2f
        fun p(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)

        // ظل الأرض
        drawOval(Color.Black.copy(alpha = 0.22f), topLeft = p(20f, 86f), size = Size(60f * s, 9f * s))

        // الجسم
        val body = Path().apply {
            moveTo(p(8f, 84f).x, p(8f, 84f).y)
            cubicTo(p(3f, 84f).x, p(3f, 84f).y, p(3f, 71f).x, p(3f, 71f).y, p(12f, 66f).x, p(12f, 66f).y)
            cubicTo(p(10f, 40f).x, p(10f, 40f).y, p(28f, 12f).x, p(28f, 12f).y, p(50f, 12f).x, p(50f, 12f).y)
            cubicTo(p(72f, 12f).x, p(72f, 12f).y, p(90f, 40f).x, p(90f, 40f).y, p(88f, 66f).x, p(88f, 66f).y)
            cubicTo(p(97f, 71f).x, p(97f, 71f).y, p(97f, 84f).x, p(97f, 84f).y, p(92f, 84f).x, p(92f, 84f).y)
            close()
        }
        drawPath(
            body,
            Brush.verticalGradient(
                colors = listOf(lerp(bodyColor, Color.White, 0.28f), bodyColor),
                startY = p(0f, 12f).y,
                endY = p(0f, 84f).y,
            ),
        )
        // لمعة
        drawOval(Color.White.copy(alpha = 0.38f), topLeft = p(24f, 28f), size = Size(15f * s, 10f * s))

        // العينان
        val ink = Color(0xFF17200A)
        drawCircle(ink, radius = 5.5f * s, center = p(37f, 55f))
        drawCircle(ink, radius = 5.5f * s, center = p(63f, 55f))
        drawCircle(Color.White, radius = 1.8f * s, center = p(38.6f, 53.3f))
        drawCircle(Color.White, radius = 1.8f * s, center = p(64.6f, 53.3f))

        // الفم بحسب المزاج
        val stroke = Stroke(width = 2.6f * s, cap = StrokeCap.Round)
        when (mood) {
            SlimeMood.Happy -> drawArc(ink, 20f, 140f, false, p(42f, 58f), Size(16f * s, 12f * s), style = stroke)
            SlimeMood.Neutral -> drawLine(ink, p(44f, 68f), p(56f, 68f), strokeWidth = 2.6f * s, cap = StrokeCap.Round)
            SlimeMood.Sad -> drawArc(ink, 200f, 140f, false, p(42f, 66f), Size(16f * s, 12f * s), style = stroke)
        }
    }
}
