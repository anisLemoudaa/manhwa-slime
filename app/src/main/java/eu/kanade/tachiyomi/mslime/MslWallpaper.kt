package eu.kanade.tachiyomi.mslime

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R

/** true عندما تُرسم خلفية مصوّرة خلف الشاشات؛ تقرؤه [MslDesignTokens.screenBackground]. */
val LocalMslWallpaperEnabled = staticCompositionLocalOf { false }

enum class MslWallpaperSection { Home, Library, Novels, Browse, Profile }

/** One persisted wallpaper choice shared by the app's content sections. */
object MslWallpaper {
    data class Option(
        val id: Int,
        @DrawableRes val resourceId: Int,
        val label: String,
    )

    private data class Wall(val option: Option, val scrim: Float)

    /** All nine bundled backgrounds, also used to render the previews in Appearance settings. */
    val options: List<Option> = listOf(
        Option(1, R.drawable.msl_bg_1, "الخلفية 1"),
        Option(2, R.drawable.msl_bg_2, "الخلفية 2"),
        Option(3, R.drawable.msl_bg_3, "الخلفية 3"),
        Option(4, R.drawable.msl_bg_4, "الخلفية 4"),
        Option(5, R.drawable.msl_bg_5, "الخلفية 5"),
        Option(6, R.drawable.msl_bg_6, "الخلفية 6"),
        Option(7, R.drawable.msl_bg_7, "الخلفية 7"),
        Option(8, R.drawable.msl_bg_8, "الخلفية 8"),
        Option(9, R.drawable.msl_bg_9, "الخلفية 9"),
    )

    // Opacity is tuned per image; a little additional tint keeps white text readable.
    private val walls: Map<Int, Wall> = mapOf(
        1 to Wall(options[0], 0.52f),
        2 to Wall(options[1], 0.78f),
        3 to Wall(options[2], 0.46f),
        4 to Wall(options[3], 0.53f),
        5 to Wall(options[4], 0.68f),
        6 to Wall(options[5], 0.72f),
        7 to Wall(options[6], 0.74f),
        8 to Wall(options[7], 0.50f),
        9 to Wall(options[8], 0.48f),
    )

    private fun wallFor(id: Int): Wall = walls[id] ?: walls.getValue(1)

    /** القسم الحالي للتبويبات؛ تُستخدم القيمة لاستثناء الملف الشخصي من الخلفيات. */
    var currentSection by mutableStateOf(MslWallpaperSection.Home)

    @Composable
    internal fun Host(
        section: MslWallpaperSection,
        selectedWallpaperId: Int,
        modifier: Modifier = Modifier,
    ) {
        // Profile intentionally remains a clean, solid black screen.
        if (section == MslWallpaperSection.Profile) return

        val wall = wallFor(selectedWallpaperId)
        Box(modifier.fillMaxSize().background(MslDesignTokens.background)) {
            Crossfade(targetState = wall, animationSpec = tween(320), label = "mslWallpaper") { current ->
                Box(Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(current.option.resourceId),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().blur(7.dp),
                        contentScale = ContentScale.Crop,
                    )
                    val base = MslDesignTokens.background
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        base.copy(alpha = (current.scrim - 0.06f).coerceAtLeast(0.24f)),
                                        base.copy(alpha = (current.scrim + 0.04f).coerceAtMost(0.92f)),
                                        base.copy(alpha = (current.scrim + 0.30f).coerceAtMost(0.97f)),
                                    ),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

/** الشاشات التي تبقى بخلفية صلبة (المحادثة والقارئ). */
internal fun mslWallpaperAllowedFor(screen: Any?): Boolean {
    val screenName = screen?.let { it::class.simpleName }
    val isProfileScreen = screenName == "MslSocialProfileScreen"
    val isChatScreen = screenName == "MslChatScreen"
    return !isProfileScreen && !isChatScreen && !CommunityReaderChromeState.readerVisible
}

/**
 * يجعل لون `background` في الثيم شفافًا أثناء عرض الخلفية المصوّرة، فتظهر الصورة خلف كل `Scaffold`
 * يستخدم اللون الافتراضي. الغلاف ثابت دائمًا (لا يتغير هيكل التركيب) كي لا تُفقد حالة الشاشات.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MslWallpaperTheme(wallpaperVisible: Boolean, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    MaterialExpressiveTheme(
        colorScheme = if (wallpaperVisible) base.copy(background = Color.Transparent) else base,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}
