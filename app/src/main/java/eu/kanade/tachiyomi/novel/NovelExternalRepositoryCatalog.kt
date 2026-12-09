package eu.kanade.tachiyomi.novel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * A repository that uses a different extension/runtime format from the LNReader JavaScript
 * plugins supported by [NovelSourceManager]. These are kept visible to users, but are never
 * passed to the LNReader JSON parser or installer.
 */
internal data class ExternalNovelRepository(
    val id: String,
    val name: String,
    val url: String,
    val formatLabel: String,
    val compatibilityNote: String,
    val aliases: Set<String> = emptySet(),
    val indexUrl: String? = null,
)

internal object NovelExternalRepositoryCatalog {
    val entries: List<ExternalNovelRepository> = listOf(
        ExternalNovelRepository(
            id = "shosetsu",
            name = "Shosetsu Extensions",
            url = "https://gitlab.com/shosetsuorg/extensions/-/raw/dev/",
            formatLabel = "Shosetsu · LuaScript",
            compatibilityNote = "مدعوم الآن عبر محرك Lua متوافق مع واجهة Shosetsu الأساسية؛ قد لا تعمل الإضافات التي تعتمد واجهات متقدمة غير مدمجة بعد.",
            indexUrl = "https://gitlab.com/shosetsuorg/extensions/-/raw/dev/index.json",
        ),
        ExternalNovelRepository(
            id = "novelsourcery",
            name = "NovelSourcery",
            url = "https://raw.githubusercontent.com/NovelSourcery/extensions/repo/index.pb",
            formatLabel = "Tsundoku · Protobuf / compiled extensions",
            compatibilityNote = "يحتوي على فهرس إضافات مترجمة بصيغة Tsundoku، وليس فهرس plugins.min.json الخاص بـ LNReader.",
        ),
        ExternalNovelRepository(
            id = "ireader",
            name = "IReader Extensions",
            // IReader documents this canonical URL. The user's original URL included
            // `refs/heads/` in the branch position, so it is kept as an input alias below.
            url = "https://raw.githubusercontent.com/IReaderorg/IReader-extensions/repov2/index.min.json",
            formatLabel = "IReader · APK native + JavaScript bundle",
            compatibilityNote = "يدعم الفهرس الأصلي APK ومحرك IReader JavaScript. إضافات APK تنفذ داخل عملية التطبيق؛ ثبّت إضافات المستودع الرسمي أو مصادر موثوقة فقط.",
            indexUrl = "https://raw.githubusercontent.com/IReaderorg/IReader-extensions/repov2/index.min.json",
            aliases = setOf(
                "https://raw.githubusercontent.com/IReaderorg/IReader-extensions/refs/heads/repov2/index.min.json",
            ),
        ),
    )

    fun findByUrl(value: String): ExternalNovelRepository? {
        val candidate = value.trim().removeSuffix("/")
        return entries.firstOrNull { repository ->
            val canonical = repository.url.trim().removeSuffix("/")
            candidate.equals(canonical, ignoreCase = true) ||
                repository.aliases.any { candidate.equals(it.trim().removeSuffix("/"), ignoreCase = true) } ||
                repository.indexUrl?.trim()?.removeSuffix("/")?.equals(candidate, ignoreCase = true) == true
        }
    }
}

/** External repositories whose loaders are intentionally kept separate from LNReader JavaScript. */
@Composable
internal fun NovelExternalRepositoriesSection(onShosetsuRepositoryLoaded: (List<NovelRepositoryEntry>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { NovelManagerHolder.get(context) }
    var activating by remember { mutableStateOf(false) }
    var loadingShosetsu by remember { mutableStateOf(false) }
    var activationMessage by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            "مستودعات روايات خارجية",
            color = NovelColors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "يدعم التطبيق LNReader وShosetsu Lua وIReader JavaScript وإضافات IReader الأصلية بصيغة APK.",
            color = NovelColors.textMuted,
            style = MaterialTheme.typography.labelSmall,
        )

        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 190.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(NovelExternalRepositoryCatalog.entries, key = { it.id }) { repository ->
                Surface(
                    color = NovelColors.surfaceRaised,
                    shape = NovelColors.compactCardShape,
                    border = BorderStroke(1.dp, NovelColors.divider),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                repository.name,
                                color = NovelColors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                repository.formatLabel,
                                color = NovelColors.star,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                repository.url,
                                color = NovelColors.textMuted,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                repository.compatibilityNote,
                                color = NovelColors.textMuted,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (repository.indexUrl != null) {
                                Text(
                                    "الفهرس: ${repository.indexUrl}",
                                    color = NovelColors.textMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (repository.id == "shosetsu") {
                            Button(
                                enabled = !loadingShosetsu,
                                onClick = {
                                    scope.launch {
                                        loadingShosetsu = true
                                        activationMessage = null
                                        try {
                                            val result = runCatching {
                                                manager.loadRepository(repository.url)
                                            }
                                            result.onSuccess(onShosetsuRepositoryLoaded)
                                            activationMessage = result.fold(
                                                onSuccess = { "تم تحميل ${it.size} إضافة Lua. يمكنك تثبيت أي إضافة من القائمة أدناه." },
                                                onFailure = { "تعذّر تحميل فهرس Shosetsu: ${it.message ?: "خطأ غير معروف"}" },
                                            )
                                        } finally {
                                            loadingShosetsu = false
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NovelColors.accent,
                                    contentColor = androidx.compose.ui.graphics.Color.White,
                                ),
                            ) {
                                if (loadingShosetsu) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = androidx.compose.ui.graphics.Color.White,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text("تحميل الإضافات")
                                }
                            }
                        } else if (repository.id == "novelsourcery") {
                            Button(
                                enabled = !activating,
                                onClick = {
                                    scope.launch {
                                        activating = true
                                        activationMessage = null
                                        try {
                                            val result = runCatching { manager.activateNovelSourceryRepository() }
                                                .fold(
                                                    onSuccess = { it },
                                                    onFailure = { Result.failure(it) },
                                                )
                                            activationMessage = result.fold(
                                                onSuccess = {
                                                    "فهرس NovelSourcery مضاف إلى مدير الامتدادات. ثبّت إضافاته من صفحة الامتدادات بعد مراجعة التوقيع والثقة."
                                                },
                                                onFailure = { "تعذّر تفعيل الفهرس: ${it.message ?: "خطأ غير معروف"}" },
                                            )
                                        } finally {
                                            activating = false
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NovelColors.accent,
                                    contentColor = androidx.compose.ui.graphics.Color.White,
                                ),
                            ) {
                                if (activating) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = androidx.compose.ui.graphics.Color.White,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text("تفعيل الفهرس")
                                }
                            }
                        } else if (repository.id == "ireader") {
                            Button(
                                enabled = !loadingShosetsu,
                                onClick = {
                                    scope.launch {
                                        loadingShosetsu = true
                                        activationMessage = null
                                        try {
                                            val result = runCatching {
                                                manager.loadRepository(repository.url)
                                            }
                                            result.onSuccess(onShosetsuRepositoryLoaded)
                                            activationMessage = result.fold(
                                                onSuccess = { "تم تحميل ${it.size} مصدرًا من فهارس IReader الأصلية وJavaScript." },
                                                onFailure = { "تعذّر تحميل فهرس IReader: ${it.message ?: "خطأ غير معروف"}" },
                                            )
                                        } finally {
                                            loadingShosetsu = false
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = NovelColors.accent,
                                    contentColor = androidx.compose.ui.graphics.Color.White,
                                ),
                            ) {
                                if (loadingShosetsu) CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = androidx.compose.ui.graphics.Color.White,
                                    strokeWidth = 2.dp,
                                ) else Text("تحميل الإضافات")
                            }
                        } else {
                            TextButton(
                                onClick = {
                                    copyExternalRepositoryUrl(context, repository.name, repository.indexUrl ?: repository.url)
                                },
                            ) {
                                Text("نسخ")
                            }
                        }
                    }
                }
            }
        }
        activationMessage?.let { message ->
            Text(
                message,
                color = if (message.startsWith("فهرس NovelSourcery") || message.startsWith("تم تحميل")) NovelColors.success else NovelColors.danger,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun copyExternalRepositoryUrl(context: Context, label: String, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, url))
    Toast.makeText(context, "تم نسخ رابط $label", Toast.LENGTH_SHORT).show()
}
