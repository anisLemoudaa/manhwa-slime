package eu.kanade.tachiyomi.mslime

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A complete colour scheme for a conversation. Every theme is dark so text stays readable over wallpapers;
 * `null` (no theme) means "use the app's own look".
 */
@Immutable
internal data class ChatTheme(
    val id: String,
    val label: String,
    val background: Color,
    val mine: Color,
    val onMine: Color,
    val mineMuted: Color,
    val other: Color,
    val onOther: Color,
    val chrome: Color,
    val input: Color,
    val accent: Color,
    val tick: Color,
)

@Immutable
internal data class ChatWallpaper(
    val id: String,
    val label: String,
    @DrawableRes val res: Int,
    val pairedTheme: String,
)

internal val LocalChatTheme = compositionLocalOf<ChatTheme?> { null }

/** Four themes, each tuned to one wallpaper (silver, gold, night blue, ember). */
internal object ChatThemes {
    val shadows = ChatTheme(
        id = "shadows", label = "ظلال",
        background = Color(0xFF0B0C0E),
        mine = Color(0xFFCBD2D9), onMine = Color(0xFF14181C), mineMuted = Color(0xFF4A535C),
        other = Color(0xFF1B1F24), onOther = Color(0xFFE6EAEE),
        chrome = Color(0xFF101317), input = Color(0xFF1C2127),
        accent = Color(0xFFAEB8C2), tick = Color(0xFF2F7DB8),
    )
    val dragon = ChatTheme(
        id = "dragon", label = "تنين",
        background = Color(0xFF0D0B08),
        mine = Color(0xFFE2B861), onMine = Color(0xFF241A06), mineMuted = Color(0xFF6A5420),
        other = Color(0xFF1D1914), onOther = Color(0xFFF1E9DA),
        chrome = Color(0xFF14110C), input = Color(0xFF211C15),
        accent = Color(0xFFE2B861), tick = Color(0xFF8A5A00),
    )
    val night = ChatTheme(
        id = "night", label = "ليل",
        background = Color(0xFF070B16),
        mine = Color(0xFF6FA8FF), onMine = Color(0xFF06142F), mineMuted = Color(0xFF2B4D86),
        other = Color(0xFF16213A), onOther = Color(0xFFE5EDFF),
        chrome = Color(0xFF0C1426), input = Color(0xFF18233D),
        accent = Color(0xFF8DB9FF), tick = Color(0xFF0B3F95),
    )
    val smoke = ChatTheme(
        id = "smoke", label = "دخان",
        background = Color(0xFF0B0A0A),
        mine = Color(0xFFFF7A59), onMine = Color(0xFF2A0D05), mineMuted = Color(0xFF7A3520),
        other = Color(0xFF1E1B1B), onOther = Color(0xFFF1ECEA),
        chrome = Color(0xFF131010), input = Color(0xFF221E1E),
        accent = Color(0xFFFF9A7A), tick = Color(0xFF7A1F00),
    )
    val all = listOf(shadows, dragon, night, smoke)
    fun byId(id: String?): ChatTheme? = all.firstOrNull { it.id == id }
}

/** The four wallpapers are pre-darkened and softly blurred in the asset itself, so text stays crisp on any phone. */
internal object ChatWallpapers {
    val all = listOf(
        ChatWallpaper("shadows", "ظلال", R.drawable.chat_wp_shadows, "shadows"),
        ChatWallpaper("dragon", "التنين", R.drawable.chat_wp_dragon, "dragon"),
        ChatWallpaper("night", "ليل الحقول", R.drawable.chat_wp_night, "night"),
        ChatWallpaper("smoke", "الدخان", R.drawable.chat_wp_smoke, "smoke"),
    )
    fun byId(id: String?): ChatWallpaper? = all.firstOrNull { it.id == id }
}

/** Device-local choice shared by every conversation. */
internal object MslChatAppearance {
    data class State(val wallpaperId: String? = null, val themeId: String? = null) {
        val wallpaper: ChatWallpaper? get() = ChatWallpapers.byId(wallpaperId)
        val theme: ChatTheme? get() = ChatThemes.byId(themeId)
    }

    private const val PREFS = "msl_chat_appearance"
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var loaded = false

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _state.value = State(prefs.getString("wallpaper", null), prefs.getString("theme", null))
    }

    private fun save(context: Context, value: State) {
        _state.value = value
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("wallpaper", value.wallpaperId)
            .putString("theme", value.themeId)
            .apply()
    }

    /** Picking a wallpaper also applies the theme designed for it; the theme can still be changed afterwards. */
    fun selectWallpaper(context: Context, id: String?) {
        val wallpaper = ChatWallpapers.byId(id)
        save(context, State(wallpaper?.id, wallpaper?.pairedTheme ?: _state.value.themeId))
    }

    fun selectTheme(context: Context, id: String?) {
        save(context, _state.value.copy(themeId = ChatThemes.byId(id)?.id))
    }
}

/** Wallpaper (cross-faded when changed) under a soft scrim, over the theme's base colour. */
@Composable
internal fun ChatBackdrop(wallpaper: ChatWallpaper?, theme: ChatTheme?, modifier: Modifier = Modifier) {
    Box(modifier.background(theme?.background ?: MslDesignTokens.background)) {
        Crossfade(targetState = wallpaper, animationSpec = tween(450), label = "chat-wallpaper") { current ->
            if (current != null) {
                Image(
                    painter = painterResource(current.res),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        if (wallpaper != null) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.42f),
                            Color.Black.copy(alpha = 0.10f),
                            Color.Black.copy(alpha = 0.16f),
                            Color.Black.copy(alpha = 0.52f),
                        ),
                    ),
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatAppearanceSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by MslChatAppearance.state.collectAsState()

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MslDesignTokens.surface) {
        Column(
            Modifier.fillMaxWidth().padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "تخصيص المحادثة",
                color = MslDesignTokens.textPrimary,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            SectionLabel("الخلفية")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    WallpaperCard(label = "بدون", wallpaper = null, selected = state.wallpaperId == null) {
                        MslChatAppearance.selectWallpaper(context, null)
                    }
                }
                items(ChatWallpapers.all, key = { it.id }) { wallpaper ->
                    WallpaperCard(label = wallpaper.label, wallpaper = wallpaper, selected = state.wallpaperId == wallpaper.id) {
                        MslChatAppearance.selectWallpaper(context, wallpaper.id)
                    }
                }
            }

            SectionLabel("ثيم الألوان")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    ThemeCard(theme = null, selected = state.themeId == null) { MslChatAppearance.selectTheme(context, null) }
                }
                items(ChatThemes.all, key = { it.id }) { theme ->
                    ThemeCard(theme = theme, selected = state.themeId == theme.id) { MslChatAppearance.selectTheme(context, theme.id) }
                }
            }

            Text(
                "يُطبَّق على كل محادثاتك ويُحفظ على هذا الجهاز فقط، ولا يراه الطرف الآخر.",
                color = MslDesignTokens.textMuted,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = MslDesignTokens.textMuted,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

@Composable
private fun WallpaperCard(label: String, wallpaper: ChatWallpaper?, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(width = 88.dp, height = 150.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MslDesignTokens.surfaceHighest)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MslDesignTokens.accentBright else MslDesignTokens.border,
                    shape = RoundedCornerShape(18.dp),
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (wallpaper != null) {
                Image(painterResource(wallpaper.res), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text("بدون\nخلفية", color = MslDesignTokens.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            if (selected) CheckBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Text(
            label,
            color = if (selected) MslDesignTokens.accentBright else MslDesignTokens.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ThemeCard(theme: ChatTheme?, selected: Boolean, onClick: () -> Unit) {
    val label = theme?.label ?: "الافتراضي"
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(width = 108.dp, height = 78.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(theme?.background ?: MslDesignTokens.background)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MslDesignTokens.accentBright else MslDesignTokens.border,
                    shape = RoundedCornerShape(18.dp),
                )
                .clickable(onClick = onClick)
                .padding(10.dp),
        ) {
            // Miniature conversation: their bubble on one side, yours on the other.
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .width(54.dp).height(18.dp)
                        .background(theme?.other ?: MslDesignTokens.surfaceRaised, RoundedCornerShape(9.dp)),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Box(
                        Modifier
                            .width(46.dp).height(18.dp)
                            .background(theme?.mine ?: MslDesignTokens.accent, RoundedCornerShape(9.dp)),
                    )
                }
            }
            if (selected) CheckBadge(Modifier.align(Alignment.TopEnd))
        }
        Text(
            label,
            color = if (selected) MslDesignTokens.accentBright else MslDesignTokens.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CheckBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.size(20.dp).clip(CircleShape).background(MslDesignTokens.accentBright),
        contentAlignment = Alignment.Center,
    ) {
        Text("✓", color = Color(0xFF10170A), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}
