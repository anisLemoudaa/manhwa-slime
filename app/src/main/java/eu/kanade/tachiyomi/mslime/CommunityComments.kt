package eu.kanade.tachiyomi.mslime

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val commentTimeFormat = DateTimeFormatter.ofPattern("d/M HH:mm")

private fun commentTime(iso: String): String {
    val ms = chatTime(iso) ?: return ""
    val diff = System.currentTimeMillis() - ms
    return when {
        diff < 60_000L -> "الآن"
        diff < 3_600_000L -> "منذ ${diff / 60_000L} د"
        diff < 86_400_000L -> "منذ ${diff / 3_600_000L} س"
        else -> Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(commentTimeFormat)
    }
}

/**
 * Comments for a community novel (chapterId == null) or one of its chapters.
 * Shows who wrote each comment, marks the novel's author, lets people delete their own comments,
 * and reports real errors instead of showing "no comments" when loading failed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommunityCommentsSheet(
    novelId: String,
    chapterId: String?,
    title: String,
    canPost: Boolean,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var comments by remember { mutableStateOf<List<CommunityNovelApi.Comment>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<CommunityNovelApi.Comment?>(null) }
    val signedIn = MslSupabase.uid(context).isNotBlank()

    LaunchedEffect(novelId, chapterId, reload) {
        val result = withContext(Dispatchers.IO) { CommunityNovelApi.commentsOrNull(context, novelId, chapterId) }
        failed = result == null
        if (result != null) comments = result
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MslDesignTokens.surface) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 12.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.weight(1f), maxLines = 1)
                comments?.let {
                    Text("${it.size}", color = MslDesignTokens.accentBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            val list = comments
            when {
                list == null && !failed -> Box(Modifier.fillMaxWidth().heightIn(min = 90.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MslDesignTokens.accentBright)
                }

                list == null -> Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تعذّر تحميل التعليقات. تحقق من الاتصال.", color = MslDesignTokens.danger, fontSize = 13.sp)
                    OutlinedButton(onClick = { failed = false; reload++ }) { Text("إعادة المحاولة") }
                }

                list.isEmpty() -> Text(
                    "لا توجد تعليقات بعد. كن أول من يعلّق!",
                    color = MslDesignTokens.textMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 18.dp),
                )

                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(list, key = { it.id }) { comment ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(MslDesignTokens.accent.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    comment.authorName.firstOrNull()?.toString().orEmpty(),
                                    color = MslDesignTokens.accentBright,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(comment.authorName, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                    if (comment.isAuthor) {
                                        Text(
                                            "المؤلف",
                                            color = MslDesignTokens.background,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.background(MslDesignTokens.accentBright, RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(commentTime(comment.createdAt), color = MslDesignTokens.textMuted, fontSize = 10.sp)
                                }
                                Text(comment.content, color = MslDesignTokens.textSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                                if (comment.isMine) {
                                    Text(
                                        "حذف",
                                        color = MslDesignTokens.danger,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable { deleteTarget = comment }.padding(vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = MslDesignTokens.border.copy(alpha = 0.5f))
                    }
                }
            }

            when {
                !signedIn -> Text("سجّل الدخول لنشر التعليقات.", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                !canPost -> Text("افتح الفصل أولاً لتتمكن من قراءة التعليقات والمشاركة فيها.", color = MslDesignTokens.textMuted, fontSize = 12.sp)
                else -> {
                    Box(
                        Modifier.fillMaxWidth().background(MslDesignTokens.surfaceHighest, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        if (draft.isEmpty()) Text("اكتب تعليقك…", color = MslDesignTokens.textMuted, fontSize = 14.sp)
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.take(1000) },
                            enabled = !sending,
                            minLines = 2,
                            maxLines = 5,
                            textStyle = TextStyle(color = MslDesignTokens.textPrimary, fontSize = 14.sp, lineHeight = 21.sp),
                            cursorBrush = SolidColor(MslDesignTokens.accentBright),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${draft.length}/1000", color = MslDesignTokens.textMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Button(
                            enabled = !sending && draft.isNotBlank(),
                            onClick = {
                                sending = true
                                val text = draft
                                scope.launch {
                                    val error = withContext(Dispatchers.IO) { CommunityNovelApi.addCommentResult(context, novelId, chapterId, text) }
                                    sending = false
                                    if (error == null) {
                                        draft = ""
                                        reload++
                                        onChanged()
                                    } else {
                                        Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
                        ) { Text(if (sending) "جارٍ النشر…" else "نشر التعليق", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("حذف التعليق") },
            text = { Text("هل تريد حذف تعليقك نهائياً؟") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { CommunityNovelApi.deleteComment(context, target.id) }
                        if (ok) {
                            reload++
                            onChanged()
                        } else {
                            Toast.makeText(context, "تعذّر حذف التعليق.", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("حذف", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") } },
        )
    }
}
