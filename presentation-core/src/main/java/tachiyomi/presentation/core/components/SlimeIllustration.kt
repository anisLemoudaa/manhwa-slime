package tachiyomi.presentation.core.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import tachiyomi.presentation.core.R

/**
 * Displays the official Manhwa Slime mascot supplied by the app owner.
 * The legacy mood/colour/animation parameters remain for source compatibility only;
 * all states intentionally use the exact same approved illustration.
 */
enum class SlimeMood { Happy, Neutral, Sad }

@Composable
@Suppress("UNUSED_PARAMETER")
fun SlimeIllustration(
    modifier: Modifier = Modifier,
    mood: SlimeMood = SlimeMood.Neutral,
    bodyColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(0xFFB9E653),
    animate: Boolean = false,
) {
    Image(
        painter = painterResource(R.drawable.msl_slime_original),
        contentDescription = "Manhwa Slime",
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}
