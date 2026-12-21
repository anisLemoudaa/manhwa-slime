package eu.kanade.tachiyomi.mslime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.R

/** شعار Google الرسمي متعدد الألوان (الحرف G). */
@Composable
fun GoogleGLogo(modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Image(
        painter = painterResource(R.drawable.ic_google_g),
        contentDescription = "Google",
        modifier = modifier.size(size),
    )
}

/** زر «المتابعة باستخدام Google» وفق إرشادات العلامة: خلفية بيضاء، حدّ رمادي، نص داكن، شعار G. */
@Composable
fun GoogleSignInButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    text: String = "المتابعة باستخدام Google",
) {
    Surface(
        modifier = modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(26.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFF747775)),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clickable(enabled = !loading, onClick = onClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFF4285F4),
                )
            } else {
                GoogleGLogo(size = 22.dp)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (loading) "جارٍ تسجيل الدخول…" else text,
                color = Color(0xFF1F1F1F),
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
            )
        }
    }
}

@Composable
private fun LoginBenefit(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(MslDesignTokens.accent.copy(alpha = .18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("✓", color = MslDesignTokens.accentBright, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Text(text, color = MslDesignTokens.textSecondary, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

/** شاشة تسجيل الدخول بكامل الشاشة: شعار التطبيق، فوائد الحساب، زر Google، ومتابعة كضيف. */
@Composable
fun MslLoginContent(onGoogle: () -> Unit, onGuest: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MslDesignTokens.screenBackground)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(380.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(MslDesignTokens.accent.copy(alpha = .22f), Color.Transparent),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = MslDesignTokens.surfaceRaised,
                border = BorderStroke(1.dp, MslDesignTokens.accent.copy(alpha = .35f)),
                shadowElevation = 6.dp,
            ) {
                Image(
                    painter = painterResource(R.drawable.msl_slime_logo_user),
                    contentDescription = null,
                    modifier = Modifier.padding(26.dp).size(60.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                "Manhwa Slime",
                color = MslDesignTokens.textPrimary,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "سجّل دخولك لحفظ مفضلتك وتقدّمك في حسابك",
                color = MslDesignTokens.textSecondary,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MslDesignTokens.cardShape,
                color = MslDesignTokens.surfaceRaised,
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    LoginBenefit("المفضلة والتقدّم محفوظان سحابيًا")
                    LoginBenefit("عملاتك ومستواك تبقى بعد إعادة التثبيت")
                    LoginBenefit("تعليقاتك ودردشتك بهويتك الخاصة")
                }
            }
            Spacer(Modifier.height(28.dp))
            GoogleSignInButton(onClick = onGoogle, loading = MslAuth.signingIn)
            MslAuth.lastError?.let { message ->
                Spacer(Modifier.height(12.dp))
                Text(message, color = MslDesignTokens.danger, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onGuest, enabled = !MslAuth.signingIn, modifier = Modifier.fillMaxWidth()) {
                Text("متابعة كضيف", color = MslDesignTokens.textSecondary, fontSize = 15.sp)
            }
        }
    }
}
