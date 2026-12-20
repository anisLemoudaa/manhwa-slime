package eu.kanade.tachiyomi.novel

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.mslime.LocalMslWallpaperEnabled
import eu.kanade.tachiyomi.mslime.MslDesignTokens

/** Design tokens for the redesigned novels area. Keep feature styling scoped to this theme. */
internal object NovelColors {
    val background = Color(0xFF0A0F12)
    val backgroundRaised = Color(0xFF11191E)
    val surface = Color(0xFF11191E)
    val surfaceRaised = Color(0xFF172229)
    val surfaceHighest = Color(0xFF202E36)
    val textPrimary = Color(0xFFF1F5EF)
    val textSecondary = Color(0xFFBEC9C0)
    val textMuted = Color(0xFF8E9D98)
    val accent = Color(0xFFB9E653)
    val accentBright = Color(0xFFD1F47A)
    val divider = Color(0xFF29363B)
    val border = divider
    val star = Color(0xFFF0A81C)
    val success = Color(0xFF52AD78)
    val error = Color(0xFFE16B72)
    val danger = error
    val coverFallback = Brush.linearGradient(
        colors = listOf(Color(0xFF202E36), Color(0xFF172229), Color(0xFF24333D)),
    )
    val heroGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF243B25), Color(0xFFB9E653), Color(0xFFB7D978)),
    )
    val skeleton = Color(0xFF26343D)
    val cardShape = RoundedCornerShape(20.dp)
    val compactCardShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(50)
}

/** Shared spacing, corner and minimum touch-target values for novels UI. */
internal object NovelDimensions {
    val touchTarget = 44.dp
    val screenHorizontal = 20.dp
    val spacingXSmall = 4.dp
    val spacingSmall = 8.dp
    val spacingMedium = 12.dp
    val spacingLarge = 16.dp
    val spacingXLarge = 24.dp
    val coverCornerRadius = 16.dp
    val cardCornerRadius = 18.dp
    val bottomSheetTopRadius = 28.dp
}

internal val NovelFontFamily = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

private val novelTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = NovelFontFamily),
        displayMedium = base.displayMedium.copy(fontFamily = NovelFontFamily),
        displaySmall = base.displaySmall.copy(fontFamily = NovelFontFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = NovelFontFamily),
        headlineMedium = base.headlineMedium.copy(fontFamily = NovelFontFamily),
        headlineSmall = base.headlineSmall.copy(fontFamily = NovelFontFamily),
        titleLarge = base.titleLarge.copy(fontFamily = NovelFontFamily),
        titleMedium = base.titleMedium.copy(fontFamily = NovelFontFamily),
        titleSmall = base.titleSmall.copy(fontFamily = NovelFontFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = NovelFontFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = NovelFontFamily),
        bodySmall = base.bodySmall.copy(fontFamily = NovelFontFamily),
        labelLarge = base.labelLarge.copy(fontFamily = NovelFontFamily),
        labelMedium = base.labelMedium.copy(fontFamily = NovelFontFamily),
        labelSmall = base.labelSmall.copy(fontFamily = NovelFontFamily),
    )
}

private val novelColorScheme = darkColorScheme(
    primary = NovelColors.accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF35451F),
    onPrimaryContainer = NovelColors.textPrimary,
    secondary = NovelColors.textSecondary,
    onSecondary = Color.White,
    tertiary = NovelColors.star,
    onTertiary = NovelColors.textPrimary,
    background = NovelColors.background,
    onBackground = NovelColors.textPrimary,
    surface = NovelColors.surface,
    onSurface = NovelColors.textPrimary,
    surfaceVariant = NovelColors.surfaceRaised,
    onSurfaceVariant = NovelColors.textSecondary,
    outline = NovelColors.divider,
    outlineVariant = NovelColors.divider,
    error = NovelColors.error,
    onError = Color.White,
)

private val novelShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(NovelDimensions.coverCornerRadius),
    large = RoundedCornerShape(NovelDimensions.cardCornerRadius),
    extraLarge = RoundedCornerShape(
        topStart = NovelDimensions.bottomSheetTopRadius,
        topEnd = NovelDimensions.bottomSheetTopRadius,
    ),
)

/** Applies the novel-specific Material 3 palette, typography and RTL direction. */
@Composable
internal fun NovelTheme(content: @Composable () -> Unit) {
    val colorScheme = if (LocalMslWallpaperEnabled.current) {
        novelColorScheme.copy(
            background = Color.Transparent,
            surface = MslDesignTokens.glassSurface,
        )
    } else {
        novelColorScheme
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = novelTypography,
            shapes = novelShapes,
            content = content,
        )
    }
}
