package eu.kanade.tachiyomi.mslime

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** وضع AMOLED (أسود حقيقي) من إعدادات المظهر؛ يضبطه الثيم ويقرؤه كل ما يعتمد على [MslDesignTokens]. */
val LocalMslAmoled = staticCompositionLocalOf { false }

/** Shared Manhwa Slime brand tokens: graphite surfaces, lime identity, and restrained blue/red details. */
object MslDesignTokens {
    private val isDark: Boolean
        @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f
    private val amoled: Boolean
        @Composable get() = isDark && LocalMslAmoled.current

    /** يجعل السطح شبه شفاف عندما تكون هناك خلفية مصوّرة ظاهرة خلف الشاشة. */
    @Composable
    private fun glass(color: Color, alpha: Float): Color =
        if (LocalMslWallpaperEnabled.current) color.copy(alpha = alpha) else color

    val background: Color
        @Composable get() = if (amoled) Color(0xFF000000) else if (isDark) Color(0xFF0A0F12) else Color(0xFFF3F6F0)
    val backgroundRaised: Color
        @Composable get() = glass(if (amoled) Color(0xFF070A0C) else if (isDark) Color(0xFF11191E) else Color(0xFFFFFFFF), 0.72f)
    val surface: Color
        @Composable get() = glass(if (amoled) Color(0xFF0A0E10) else if (isDark) Color(0xFF11191E) else Color(0xFFFFFFFF), 0.74f)
    val surfaceRaised: Color
        @Composable get() = if (amoled) Color(0xFF10161A) else if (isDark) Color(0xFF172229) else Color(0xFFFAFCF8)
    val surfaceHighest: Color
        @Composable get() = glass(if (amoled) Color(0xFF182026) else if (isDark) Color(0xFF202E36) else Color(0xFFEDF2E9), 0.84f)
    val border: Color
        @Composable get() = if (amoled) Color(0xFF1E282D) else if (isDark) Color(0xFF29363B) else Color(0xFFD8E2D4)

    val accent = Color(0xFFB9E653)
    val accentBright: Color
        @Composable get() = if (isDark) Color(0xFFD1F47A) else Color(0xFF55751C)
    val accentBlue = Color(0xFF56AFCF)
    val cyan = Color(0xFF67C8D5)
    val rose = Color(0xFFE9828E)
    val gold = Color(0xFFD7AE4A)
    val success = Color(0xFF52AD78)
    val warning = Color(0xFFB87512)
    val danger = Color(0xFFCA4651)

    val textPrimary: Color
        @Composable get() = if (isDark) Color(0xFFF1F5EF) else Color(0xFF202A22)
    val textSecondary: Color
        @Composable get() = if (isDark) Color(0xFFBDC9C2) else Color(0xFF526052)
    val textMuted: Color
        @Composable get() = if (isDark) Color(0xFF91A099) else Color(0xFF748174)

    val accentGradient: Brush
        @Composable get() = Brush.horizontalGradient(listOf(Color(0xFF9FCB3E), Color(0xFFD0F47A)))
    val heroGradient: Brush
        @Composable get() = Brush.verticalGradient(
            listOf(Color.Transparent, background.copy(alpha = 0.16f), background),
        )
    val cardGradient: Brush
        @Composable get() = Brush.linearGradient(listOf(surfaceRaised, surface))

    /** شفاف عند تفعيل الخلفية المصوّرة ليظهر الجذر خلف الشاشة، وإلا اللون الصلب المعتاد. */
    val screenBackground: Color
        @Composable get() = if (LocalMslWallpaperEnabled.current) Color.Transparent else background

    /** سطح زجاجي شبه شفاف للبطاقات فوق الخلفية المصوّرة. */
    val glassSurface: Color
        @Composable get() = surface

    val silver = Color(0xFFC6D1D6)
    val bronze = Color(0xFFD99A70)

    /** إطار ليموني متوهج للبطاقات المميزة. */
    val neonBorder: Brush
        get() = Brush.linearGradient(listOf(Color(0xFFD6F77E), Color(0xFF7FBF2E), Color(0xFFB9E653)))

    val cardShape = RoundedCornerShape(20.dp)
    val compactCardShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(50)
}
