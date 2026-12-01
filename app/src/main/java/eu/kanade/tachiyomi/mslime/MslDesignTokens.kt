package eu.kanade.tachiyomi.mslime

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * Shared visual tokens for the Manhwa Slime reskin. The light palette is the brand default;
 * dark surfaces follow the active app color scheme while retaining the same blue/red identity.
 */
object MslDesignTokens {
    private val isDark: Boolean
        @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val background: Color
        @Composable get() = if (isDark) Color(0xFF101820) else Color(0xFFF3F5F8)
    val backgroundRaised: Color
        @Composable get() = if (isDark) Color(0xFF17222E) else Color(0xFFFFFFFF)
    val surface: Color
        @Composable get() = if (isDark) Color(0xFF1B2734) else Color(0xFFFFFFFF)
    val surfaceRaised: Color
        @Composable get() = if (isDark) Color(0xFF223141) else Color(0xFFFFFFFF)
    val surfaceHighest: Color
        @Composable get() = if (isDark) Color(0xFF2A3A4B) else Color(0xFFF8FAFC)
    val border: Color
        @Composable get() = if (isDark) Color(0xFF3C4B5A) else Color(0xFFD8E1EC)

    val accent = Color(0xFF2B7BEA)
    val accentBright: Color
        @Composable get() = if (isDark) Color(0xFF8DBBFA) else Color(0xFF2B7BEA)
    val accentBlue = Color(0xFF2B7BEA)
    val cyan = Color(0xFF4D9DF5)
    val rose = Color(0xFFEF777F)
    val gold = Color(0xFFD6A43A)
    val success = Color(0xFF25876C)
    val warning = Color(0xFFB87512)
    val danger = Color(0xFFCA4651)

    val textPrimary: Color
        @Composable get() = if (isDark) Color(0xFFF2F6FA) else Color(0xFF253142)
    val textSecondary: Color
        @Composable get() = if (isDark) Color(0xFFC0CAD4) else Color(0xFF526174)
    val textMuted: Color
        @Composable get() = if (isDark) Color(0xFF96A4B3) else Color(0xFF748397)

    val accentGradient: Brush
        @Composable get() = Brush.horizontalGradient(listOf(Color(0xFF2B7BEA), Color(0xFF8DBBFA)))
    val heroGradient: Brush
        @Composable get() = Brush.verticalGradient(
            listOf(Color.Transparent, background.copy(alpha = 0.12f), background),
        )
    val cardGradient: Brush
        @Composable get() = Brush.linearGradient(listOf(surfaceRaised, surface))

    val cardShape = RoundedCornerShape(20.dp)
    val compactCardShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(50)
}
