package eu.kanade.tachiyomi.mslime

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.R
import kotlin.random.Random

/** true عندما تُرسم خلفية مصوّرة خلف الشاشات؛ تقرؤه [MslDesignTokens.screenBackground]. */
val LocalMslWallpaperEnabled = staticCompositionLocalOf { false }

enum class MslWallpaperSection(val label: String) {
    Home("الرئيسية"),
    Library("المكتبة"),
    Novels("الروايات"),
    Browse("المانهوا"),
    Profile("حسابي"),
}

/**
 * الخلفيات المصوّرة: لكل قسم صورتان أو أكثر تُختار منها واحدة عند كل تشغيل للتطبيق،
 * ويمكن للمستخدم تثبيت خلفية معيّنة لكل قسم (أو لكل الأقسام) من نافذة «تغيير الخلفية».
 * قسم «حسابي» يبقى بخلفية سوداء صلبة.
 */
object MslWallpaper {
    private class Wall(val res: Int, val scrim: Float)

    // قوة التعتيم مضبوطة حسب سطوع كل صورة حتى يبقى النص الفاتح مقروءًا.
    private val walls: Map<Int, Wall> = mapOf(
        1 to Wall(R.drawable.msl_bg_1, 0.62f), // فضاء وأرض
        2 to Wall(R.drawable.msl_bg_2, 0.86f), // تاج على الدرج الأبيض
        3 to Wall(R.drawable.msl_bg_3, 0.56f), // مانغا سوداء
        4 to Wall(R.drawable.msl_bg_4, 0.63f), // سماء ليلية وثلج
        5 to Wall(R.drawable.msl_bg_5, 0.78f), // ملصق Manhwa Slime
        6 to Wall(R.drawable.msl_bg_6, 0.82f), // شرّ: دخان أبيض وأحمر
        7 to Wall(R.drawable.msl_bg_7, 0.84f), // خير: دخان أبيض وأزرق
        8 to Wall(R.drawable.msl_bg_8, 0.60f), // حبر وأغصان سوداء
        9 to Wall(R.drawable.msl_bg_9, 0.58f), // ضربات فرشاة رمادية
    )

    val wallIds: List<Int> = walls.keys.sorted()

    private val sectionWalls: Map<MslWallpaperSection, List<Int>> = mapOf(
        MslWallpaperSection.Home to listOf(4, 1),
        MslWallpaperSection.Library to listOf(5, 7),
        MslWallpaperSection.Novels to listOf(8, 9),
        MslWallpaperSection.Browse to listOf(2, 6),
        MslWallpaperSection.Profile to listOf(3),
    )

    private val launchSeed = Random.nextInt(1000)
    private const val PREFS = "msl_wallpaper"
    private var loaded = false

    /** اختيار المستخدم لكل قسم: 0 = تلقائي. */
    private val choices = mutableStateMapOf<MslWallpaperSection, Int>()

    /** القسم الحالي للتبويبات؛ الشاشات المفتوحة من فوقها ترث خلفيته. */
    var currentSection by mutableStateOf(MslWallpaperSection.Home)

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        MslWallpaperSection.values().forEach { choices[it] = prefs.getInt(it.name, 0) }
    }

    fun choiceFor(section: MslWallpaperSection): Int = choices[section] ?: 0

    fun setChoice(context: Context, sections: List<MslWallpaperSection>, id: Int) {
        val editor = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        sections.forEach {
            choices[it] = id
            editor.putInt(it.name, id)
        }
        editor.apply()
    }

    private fun wallFor(section: MslWallpaperSection): Wall {
        val chosen = choices[section] ?: 0
        walls[chosen]?.let { return it }
        val ids = sectionWalls.getValue(section)
        return walls.getValue(ids[launchSeed % ids.size])
    }

    internal fun resFor(id: Int): Int = walls.getValue(id).res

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
                                        base.copy(alpha = (current.scrim - 0.10f).coerceAtLeast(0.3f)),
                                        base.copy(alpha = current.scrim),
                                        base.copy(alpha = (current.scrim + 0.22f).coerceAtMost(0.96f)),
                                    ),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

/** نافذة اختيار الخلفية: تطبَّق على القسم الحالي أو على كل الأقسام. */
@Composable
fun MslWallpaperPickerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val section = MslWallpaper.currentSection
    val profile = section == MslWallpaperSection.Profile
    var allSections by remember { mutableStateOf(profile) }
    val targetSections = if (allSections) {
        MslWallpaperSection.values().filter { it != MslWallpaperSection.Profile }
    } else {
        listOf(section)
    }
    val current = MslWallpaper.choiceFor(if (profile) MslWallpaperSection.Home else section)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MslDesignTokens.surfaceRaised,
        title = { Text("تغيير الخلفية", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (profile) {
                    Text(
                        "قسم «حسابي» يبقى بخلفية سوداء. الاختيار هنا يُطبَّق على بقية الأقسام.",
                        color = MslDesignTokens.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WallpaperScopeChip("قسم ${section.label}", !allSections && !profile) { if (!profile) allSections = false }
                    WallpaperScopeChip("كل الأقسام", allSections) { allSections = true }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WallpaperTile(selected = current == 0, onClick = { MslWallpaper.setChoice(context, targetSections, 0) }) {
                        Text("تلقائي", color = MslDesignTokens.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    MslWallpaper.wallIds.forEach { id ->
                        WallpaperTile(selected = current == id, onClick = { MslWallpaper.setChoice(context, targetSections, id) }) {
                            Image(
                                painter = painterResource(MslWallpaper.resFor(id)),
                                contentDescription = "خلفية $id",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("تم", color = MslDesignTokens.accentBright) } },
    )
}

@Composable
private fun WallpaperScopeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MslDesignTokens.accent.copy(alpha = 0.22f) else MslDesignTokens.background)
            .border(1.dp, if (selected) MslDesignTokens.accent else MslDesignTokens.border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) MslDesignTokens.textPrimary else MslDesignTokens.textSecondary,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun WallpaperTile(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .width(68.dp)
            .height(112.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MslDesignTokens.background)
            .border(
                if (selected) 2.5.dp else 1.dp,
                if (selected) MslDesignTokens.accent else MslDesignTokens.border,
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** الشاشات التي تبقى بخلفية صلبة (قراءة وما شابهها). */
internal fun mslWallpaperAllowedFor(screen: Any?): Boolean {
    val name = screen?.let { it::class.simpleName }.orEmpty()
    return name != "MslChatScreen" &&
        !name.contains("Profile") &&
        name != "MslSocialListScreen" &&
        !CommunityReaderChromeState.readerVisible &&
        MslWallpaper.currentSection != MslWallpaperSection.Profile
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
        colorScheme = if (wallpaperVisible) base.copy(background = Color.Transparent) else base.copy(background = Color.Black),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}
