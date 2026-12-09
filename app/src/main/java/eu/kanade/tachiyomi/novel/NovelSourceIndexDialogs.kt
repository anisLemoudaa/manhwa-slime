@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package eu.kanade.tachiyomi.novel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.mslime.MslDesignTokens

internal data class NovelSourceIndexChoice(
    val id: String,
    val name: String,
    val description: String,
    val format: String,
)

internal val novelSourceIndexChoices = listOf(
    NovelSourceIndexChoice("lnreader", "LNReader", "فهرس JavaScript القياسي لمصادر الروايات.", "plugins.min.json"),
    NovelSourceIndexChoice("shosetsu", "Shosetsu", "إضافات Lua المتوافقة مع محرك Shosetsu.", "LuaScript"),
    NovelSourceIndexChoice("novelsourcery", "NovelSourcery", "امتدادات أصلية موقعة بصيغة APK عبر Tsundoku.", "Native APK / Protobuf"),
    NovelSourceIndexChoice("ireader", "IReader", "مصادر IReader الأصلية وJavaScript في فهرس واحد.", "APK + JavaScript"),
    NovelSourceIndexChoice("custom", "رابط مخصص", "أدخل رابط مستودع أو ملف مصدر يدويًا.", "يدوي"),
)

@Composable
internal fun NovelSourceIndexDialog(
    loading: Boolean,
    error: String?,
    onSelect: (NovelSourceIndexChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text("اختر فهرس مصادر الروايات", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "اختر فهرسًا جاهزًا لعرض مصادره وتثبيتها. يمكنك إضافة رابط يدوي من الخيار الأخير.",
                    color = MslDesignTokens.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (error != null) Text(error, color = MslDesignTokens.danger, style = MaterialTheme.typography.bodySmall)
                novelSourceIndexChoices.forEach { choice ->
                    Surface(
                        onClick = { if (!loading) onSelect(choice) },
                        enabled = !loading,
                        color = MslDesignTokens.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MslDesignTokens.border),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(choice.name, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                                Text(choice.description, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                                Text(choice.format, color = MslDesignTokens.accentBright, style = MaterialTheme.typography.labelSmall)
                            }
                            Text("›", color = MslDesignTokens.accentBright, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
                if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = MslDesignTokens.accentBright)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !loading) { Text("إلغاء") }
        },
    )
}

@Composable
internal fun NovelSourceryExtensionsDialog(
    extensions: List<Extension.Available>,
    installingPackage: String?,
    error: String?,
    onInstall: (Extension.Available) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (installingPackage == null) onDismiss() },
        title = { Text("امتدادات NovelSourcery", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "هذه امتدادات أصلية موقعة. اختر المصدر المطلوب ثم ثبّته من الفهرس الرسمي.",
                    color = MslDesignTokens.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                error?.let { Text(it, color = MslDesignTokens.danger, style = MaterialTheme.typography.bodySmall) }
                if (extensions.isEmpty()) {
                    Text("لم يتم العثور على امتدادات روايات في الفهرس.", color = MslDesignTokens.textMuted)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().fillMaxHeight(0.62f),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(extensions, key = { it.pkgName }) { extension ->
                            Surface(
                                color = MslDesignTokens.surface,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MslDesignTokens.border),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(extension.name, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${extension.lang.uppercase()} • v${extension.versionName} • ${extension.sources.size} مصدر",
                                            color = MslDesignTokens.textMuted,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    if (installingPackage == extension.pkgName) {
                                        CircularProgressIndicator(Modifier.size(22.dp), color = MslDesignTokens.accentBright, strokeWidth = 2.dp)
                                    } else {
                                        Button(
                                            onClick = { onInstall(extension) },
                                            modifier = Modifier.heightIn(min = 42.dp),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
                                        ) { Text("تثبيت") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss, enabled = installingPackage == null) { Text("إغلاق") } },
    )
}
