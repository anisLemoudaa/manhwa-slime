package eu.kanade.tachiyomi.mslime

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import eu.kanade.tachiyomi.R
import kotlin.random.Random

/** true عندما تُرسم خلفية مصوّرة خلف الشاشات؛ تقرؤه [MslDesignTokens.screenBackground]. */
val LocalMslWallpaperEnabled = staticCompositionLocalOf { false }

enum class MslWallpaperSection { Home, Library, Novels, Browse, Profile }

/**
 * الخلفيات المصوّرة: لكل قسم صورتان أو أكثر، وتُختار واحدة منها عند كل تشغيل للتطبيق.
 * عدّل [sectionWalls] فقط لتغيير التوزيع.
 */
object MslWallpaper {
    private class Wall(val res: Int, val scrim: Float)

    // قوة التعتيم مضبوطة حسب سطوع كل صورة حتى يبقى النص الفاتح مقروءًا.
    private val walls: Map<Int, Wall> = mapOf(
        1 to Wall(R.drawable.msl_bg_1, 0.52f), // فضاء وأرض
        2 to Wall(R.drawable.msl_bg_2, 0.78f), // تاج على الدرج الأبيض
        3 to Wall(R.drawable.msl_bg_3, 0.46f), // مانغا سوداء
        4 to Wall(R.drawable.msl_bg_4, 0.53f), // سماء ليلية وثلج
        5 to Wall(R.drawable.msl_bg_5, 0.68f), // ملصق Manhwa Slime
        6 to Wall(R.drawable.msl_bg_6, 0.72f), // شرّ: دخان أبيض وأحمر
        7 to Wall(R.drawable.msl_bg_7, 0.74f), // خير: دخان أبيض وأزرق
        8 to Wall(R.drawable.msl_bg_8, 0.50f), // حبر وأغصان سوداء
        9 to Wall(R.drawable.msl_bg_9, 0.48f), // ضربات فرشاة رمادية
    )

    private val sectionWalls: Map<MslWallpaperSection, List<Int>> = mapOf(
        MslWallpaperSection.Home to listOf(4, 1),
        MslWallpaperSection.Library to listOf(5, 7),
        MslWallpaperSection.Novels to listOf(8, 9),
        MslWallpaperSection.Browse to listOf(2, 6),
        MslWallpaperSection.Profile to listOf(3),
    )

    private val launchSeed = Random.nextInt(1000)

    private fun wallFor(section: MslWallpaperSection): Wall {
        val ids = sectionWalls.getValue(section)
        return walls.getValue(ids[launchSeed % ids.size])
    }

    /** القسم الحالي للتبويبات؛ الشاشات المفتوحة من فوقها ترث خلفيته. */
    var currentSection by mutableStateOf(MslWallpaperSection.Home)

    @Composable
    internal fun Host(section: MslWallpaperSection, modifier: Modifier = Modifier) {
        val wall = wallFor(section)
        Box(modifier.fillMaxSize().background(MslDesignTokens.background)) {
            Crossfade(targetState = wall, animationSpec = tween(320), label = "mslWallpaper") { current ->
                Box(Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(current.res),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    val base = MslDesignTokens.background
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        base.copy(alpha = (current.scrim - 0.12f).coerceAtLeast(0.2f)),
                                        base.copy(alpha = current.scrim),
                                        base.copy(alpha = (current.scrim + 0.28f).coerceAtMost(0.95f)),
                                    ),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

/** الشاشات التي تبقى بخلفية صلبة (قراءة وما شابهها). */
internal fun mslWallpaperAllowedFor(screen: Any?): Boolean =
    screen?.let { it::class.simpleName } != "MslChatScreen" && !CommunityReaderChromeState.readerVisible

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
