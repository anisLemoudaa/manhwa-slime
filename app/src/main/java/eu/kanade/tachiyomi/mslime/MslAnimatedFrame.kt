package eu.kanade.tachiyomi.mslime

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition

@Composable
fun MslAnimatedFrame(
    rawResourceId: Int,
    modifier: Modifier = Modifier,
) {
    if (rawResourceId == 0) return
    val composition = rememberLottieComposition(LottieCompositionSpec.RawRes(rawResourceId))
    LottieAnimation(
        composition = composition.value,
        iterations = LottieConstants.IterateForever,
        modifier = modifier,
        contentScale = ContentScale.Fit,
    )
}
