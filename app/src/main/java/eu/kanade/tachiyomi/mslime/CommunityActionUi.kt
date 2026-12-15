package eu.kanade.tachiyomi.mslime

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ActionOnAccent = Color(0xFF10150A)

/** زر الإجراء الرئيسي (القراءة / النشر): ممتلئ بلون العلامة مع أيقونة، ارتفاع مريح للمس. */
@Composable
internal fun ActionPrimary(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    height: Dp = 54.dp,
    accent: Color = PdfAccent,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = accent,
            contentColor = ActionOnAccent,
            disabledContainerColor = accent.copy(alpha = .22f),
            disabledContentColor = Color.White.copy(alpha = .5f),
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** بطاقة إجراء ثانوية: أيقونة فوق نص، متساوية العرض داخل صف، وتتلوّن عند التفعيل (إعجاب، مفضلة). */
@Composable
internal fun ActionTile(
    label: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeColor: Color = Color(0xFFFF6B81),
    enabled: Boolean = true,
    height: Dp = 66.dp,
    surface: Color = PdfSurface,
    line: Color = PdfLine,
    idle: Color = PdfMuted,
    textColor: Color = MslDesignTokens.textPrimary,
) {
    val shape = RoundedCornerShape(14.dp)
    val fade = if (enabled) 1f else .45f
    Column(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(if (active) activeColor.copy(alpha = .14f) else surface)
            .border(1.dp, if (active) activeColor.copy(alpha = .55f) else line, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = (if (active) activeColor else idle).copy(alpha = fade),
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            color = textColor.copy(alpha = fade),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** بطاقة «أدوات المؤلف»: تجمع إجراءات الإدارة في مكان واحد منظّم بدل أزرار صغيرة متناثرة. */
@Composable
internal fun OwnerToolsCard(
    modifier: Modifier = Modifier,
    title: String = "أدوات المؤلف",
    surface: Color = PdfSurface,
    line: Color = PdfLine,
    muted: Color = PdfMuted,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surface.copy(alpha = .55f))
            .border(1.dp, line, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        content()
    }
}
