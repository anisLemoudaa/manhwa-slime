package eu.kanade.presentation.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import eu.kanade.presentation.manga.components.MarkdownRender
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor

/**
 * One clear screen for a new release: what is available, why it matters, what changed and a single "update"
 * action that sends the user to the official website. Mandatory updates cannot be dismissed.
 */
@Composable
fun NewUpdateScreen(
    versionName: String,
    changelogInfo: String,
    mandatory: Boolean = false,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MslDesignTokens.screenBackground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clip(CircleShape)
                        .background(MslDesignTokens.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        painter = painterResource(R.drawable.msl_slime_logo_user),
                        contentDescription = null,
                        tint = androidx.compose.ui.graphics.Color.Unspecified,
                        modifier = Modifier.size(58.dp),
                    )
                }

                Text(
                    text = if (mandatory) "يلزم تحديث التطبيق" else "تحديث جديد متاح",
                    color = MslDesignTokens.textPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 22.dp),
                )

                if (versionName.isNotBlank()) {
                    Text(
                        text = "الإصدار $versionName",
                        color = MslDesignTokens.background,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .background(MslDesignTokens.accentBright, RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    )
                }

                Text(
                    text = if (mandatory) {
                        "إصدار تطبيقك الحالي قديم ولم يعد مدعوماً. حدّث التطبيق من الموقع الرسمي لتتابع الاستخدام."
                    } else {
                        "يتوفر إصدار أحدث بمزايا وإصلاحات جديدة. يمكنك تحميله من الموقع الرسمي."
                    },
                    color = MslDesignTokens.textSecondary,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 14.dp),
                )

                if (changelogInfo.isNotBlank()) {
                    Surface(
                        modifier = Modifier.padding(top = 22.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MslDesignTokens.surface,
                        border = BorderStroke(1.dp, MslDesignTokens.border),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "ما الجديد",
                                color = MslDesignTokens.accentBright,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Box(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                                MarkdownRender(
                                    content = changelogInfo,
                                    flavour = remember { GFMFlavourDescriptor() },
                                )
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onUpdate,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MslDesignTokens.accentBright,
                    contentColor = MslDesignTokens.background,
                ),
            ) {
                Text("تحديث", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            }
            Text(
                text = "سيفتح الموقع الرسمي لتنزيل آخر إصدار",
                color = MslDesignTokens.textMuted,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (!mandatory) {
                TextButton(onClick = onLater, modifier = Modifier.padding(top = 4.dp)) {
                    Text("ليس الآن", color = MslDesignTokens.textSecondary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun NewUpdateScreenPreview() {
    TachiyomiPreviewTheme {
        NewUpdateScreen(
            versionName = "v1.2.0",
            changelogInfo = "- تحسينات في المراسلة\n- إصلاح التعليقات",
            mandatory = true,
            onUpdate = {},
            onLater = {},
        )
    }
}
