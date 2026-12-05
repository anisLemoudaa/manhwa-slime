package eu.kanade.tachiyomi.mslime

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun MslReaderSettingsCard() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(MslHook.enabled(ctx)) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MslDesignTokens.cardShape,
        colors = CardDefaults.cardColors(containerColor = MslDesignTokens.surface),
        border = BorderStroke(1.dp, MslDesignTokens.border),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("تخصيص التجربة", color = MslDesignTokens.accentBright, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = "زر الترجمة «ع» في القارئ", fontWeight = FontWeight.Bold, color = MslDesignTokens.textPrimary)
                    Text(text = "اسحبه لأي مكان، أو أخفِه من هنا", style = MaterialTheme.typography.bodySmall, color = MslDesignTokens.textSecondary)
                    Text(
                        text = "ترجمة آلية عبر ML Kit؛ قد يلزم تنزيل النموذج عند أول استخدام.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MslDesignTokens.textMuted,
                    )
                }
                Switch(checked = on, onCheckedChange = {
                    on = it
                    MslHook.setEnabled(ctx, it)
                })
            }
            TextButton(
                onClick = {
                    MslHook.resetPosition(ctx)
                    Toast.makeText(ctx, "أُعيد الزر لمكانه الأصلي", Toast.LENGTH_SHORT).show()
                },
            ) { Text("إعادة الزر لمكانه الأصلي", color = MslDesignTokens.accentBright) }
        }
    }
}
