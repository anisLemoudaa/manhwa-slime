package eu.kanade.tachiyomi.mslime

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// ════════════════════════════════════════════════════════════════════════════
//  طبقة البيانات
// ════════════════════════════════════════════════════════════════════════════

object MslAdmin {
    data class Report(
        val id: String,
        val commentId: String,
        val reason: String,
        val description: String,
        val status: String,
        val createdAt: String,
        val commentBody: String? = null,
        val commentHidden: Boolean = false,
    )

    data class AuditEntry(
        val action: String,
        val targetType: String,
        val targetId: String,
        val reason: String?,
        val createdAt: String,
    )

    data class CommunityNovelSubmission(
        val kind: String,
        val id: String,
        val title: String,
        val authorName: String,
        val details: String,
        val preview: String,
        val canApprove: Boolean,
    )

    data class QueueItem(
        val kind: String,
        val id: String,
        val title: String,
        val subtitle: String,
    )

    data class PublicUser(val id: String, val name: String, val email: String?)

    /** نتيجة إجراء إداري: نجاح أو فشل مع رسالة جاهزة للعرض. */
    class ActionResult(val ok: Boolean, val message: String)

    data class Caps(
        val role: String? = null,
        val canViewReports: Boolean = false,
        val canModerate: Boolean = false,
        val canResolve: Boolean = false,
        val canViewAudit: Boolean = false,
        val canManageReaderPrizes: Boolean = false,
        val canMute: Boolean = false,
        val canBan: Boolean = false,
        val canNotify: Boolean = false,
        val canSearch: Boolean = false,
        val canReviewManhwa: Boolean = false,
        val canManageCommunityNovels: Boolean = false,
        val canGrantCoins: Boolean = false,
    )

    // ── أدوات داخلية ────────────────────────────────────────────────────────

    private fun scalar(raw: String): String = raw.trim().removeSurrounding("\"")

    private fun serverMessage(body: String): String =
        runCatching { JSONObject(body).optString("message") }.getOrDefault("").lowercase()

    private fun friendlyError(body: String): String {
        val message = serverMessage(body)
        return when {
            "not authorized" in message || "permission denied" in message -> "لا تملك صلاحية تنفيذ هذا الإجراء."
            "owner cannot be moderated" in message -> "لا يمكن تطبيق إجراء إشرافي على المالك."
            "mute duration" in message -> "مدة الكتم يجب أن تكون بين ساعة وأسبوع."
            "ban duration" in message -> "مدة الحظر يجب أن تكون بين ساعة و30 يومًا."
            "reason required" in message || "reason of 3" in message || "note required" in message ->
                "السبب مطلوب (3 أحرف على الأقل)."
            "exceeds balance limit" in message -> "المبلغ كبير؛ رصيد المستخدم لا يمكن أن يتجاوز 2,147,483,647 عملة."
            "amount must" in message -> "المبلغ غير صالح؛ أدخل رقمًا موجبًا."
            "user not found" in message -> "المستخدم غير موجود."
            "jwt" in message || "expired" in message -> "انتهت الجلسة، أعد تسجيل الدخول."
            else -> "تعذّر تنفيذ الإجراء، حاول مرة أخرى."
        }
    }

    private fun rpc(context: Context, name: String, body: JSONObject) = runCatching {
        val token = MslSupabase.token(context) ?: error("no session")
        MslSupabase.call("POST", "/rest/v1/rpc/$name", body.toString(), token)
    }.getOrNull()

    private fun rpcRows(context: Context, name: String, body: JSONObject): JSONArray? {
        val response = rpc(context, name, body) ?: return null
        if (response.first !in 200..299) return null
        return runCatching { JSONArray(response.second) }.getOrNull()
    }

    private fun getRows(context: Context, path: String): JSONArray? = runCatching {
        val token = MslSupabase.token(context) ?: return null
        val response = MslSupabase.call("GET", path, null, token)
        if (response.first !in 200..299) return null
        JSONArray(response.second)
    }.getOrNull()

    private fun act(
        context: Context,
        name: String,
        body: JSONObject,
        successMessage: String,
        expectTrue: Boolean,
    ): ActionResult {
        val response = rpc(context, name, body) ?: return ActionResult(false, "تعذّر الاتصال بالخادم.")
        if (response.first !in 200..299) return ActionResult(false, friendlyError(response.second))
        if (expectTrue && !scalar(response.second).toBoolean()) {
            return ActionResult(false, "لم يتم التنفيذ؛ ربما تغيّرت حالة العنصر. حدّث القائمة.")
        }
        return ActionResult(true, successMessage)
    }

    // ── الدور والصلاحيات ───────────────────────────────────────────────────

    /** (هل وصل الطلب للخادم، الدور). الدور null يعني لا دور إداري. */
    private fun fetchRole(context: Context): Pair<Boolean, String?> {
        val response = rpc(context, "get_my_admin_role", JSONObject()) ?: return false to null
        if (response.first !in 200..299) return false to null
        val role = scalar(response.second).takeIf { it.isNotBlank() && it != "null" }
        return true to role
    }

    fun role(context: Context): String? = fetchRole(context).second

    fun hasPermission(context: Context, permission: String): Boolean {
        val response = rpc(context, "has_admin_permission", JSONObject().put("p_permission", permission))
            ?: return false
        return response.first in 200..299 && scalar(response.second).toBoolean()
    }

    /** يحمّل الدور وكل الصلاحيات بالتوازي بدل 11 طلبًا متتاليًا. null = فشل الاتصال. */
    suspend fun loadCaps(context: Context): Caps? = coroutineScope {
        val (reachable, role) = withContext(Dispatchers.IO) { fetchRole(context) }
        if (!reachable) return@coroutineScope null
        if (role == null || role == "user") return@coroutineScope Caps(role = role)
        val names = listOf(
            "view_reports", "moderate_comments", "resolve_reports", "view_audit_logs",
            "manage_reader_prizes", "mute_users", "ban_users", "send_notifications",
            "view_users", "manage_community_novels", "grant_coins",
        )
        val granted = names
            .map { name -> async(Dispatchers.IO) { name to hasPermission(context, name) } }
            .awaitAll()
            .filter { it.second }
            .map { it.first }
            .toSet()
        Caps(
            role = role,
            canViewReports = "view_reports" in granted,
            canModerate = "moderate_comments" in granted,
            canResolve = "resolve_reports" in granted,
            canViewAudit = "view_audit_logs" in granted,
            canManageReaderPrizes = "manage_reader_prizes" in granted,
            canMute = "mute_users" in granted,
            canBan = "ban_users" in granted,
            canNotify = "send_notifications" in granted,
            canSearch = "view_users" in granted || "mute_users" in granted || "ban_users" in granted || "grant_coins" in granted,
            // ملاحظة: مراجعة المانهوا المجتمعية مرتبطة هنا بصلاحية resolve_reports كما كانت سابقًا.
            canReviewManhwa = "resolve_reports" in granted,
            canManageCommunityNovels = "manage_community_novels" in granted,
            canGrantCoins = "grant_coins" in granted,
        )
    }

    // ── البلاغات ───────────────────────────────────────────────────────────

    private fun commentBodies(context: Context, ids: List<String>): Map<String, Pair<String, Boolean>> {
        val safeIds = ids.filter { id -> id.isNotBlank() && id.all { it.isLetterOrDigit() || it == '-' } }.distinct()
        if (safeIds.isEmpty()) return emptyMap()
        val rows = getRows(context, "/rest/v1/comments?select=id,body,hidden&id=in.(${safeIds.joinToString(",")})")
            ?: return emptyMap()
        val map = HashMap<String, Pair<String, Boolean>>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            map[row.optString("id")] = row.optString("body") to row.optBoolean("hidden", false)
        }
        return map
    }

    fun reports(context: Context): List<Report>? {
        val rows = getRows(
            context,
            "/rest/v1/reports?select=id,comment_id,reason,description,status,created_at" +
                "&status=in.(open,reviewing)&order=created_at.desc&limit=50",
        ) ?: return null
        val base = List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Report(
                id = row.optString("id"),
                commentId = row.optString("comment_id"),
                reason = row.optString("reason", "other"),
                description = row.optString("description").takeUnless { it == "null" }.orEmpty(),
                status = row.optString("status", "open"),
                createdAt = row.optString("created_at"),
            )
        }
        val bodies = commentBodies(context, base.map { it.commentId })
        return base.map { report ->
            val found = bodies[report.commentId]
            report.copy(commentBody = found?.first, commentHidden = found?.second ?: false)
        }
    }

    fun moderateComment(context: Context, commentId: String, action: String, reason: String): ActionResult =
        act(
            context, "moderate_comment",
            JSONObject().put("p_comment_id", commentId).put("p_action", action).put("p_reason", reason),
            "تم تنفيذ الإجراء على التعليق وتسجيل السبب.", expectTrue = true,
        )

    fun resolveReport(context: Context, reportId: String, status: String, note: String): ActionResult =
        act(
            context, "resolve_comment_report",
            JSONObject().put("p_report_id", reportId).put("p_status", status).put("p_note", note),
            "تم إغلاق البلاغ.", expectTrue = true,
        )

    // ── سجل التدقيق ─────────────────────────────────────────────────────────

    const val AUDIT_PAGE = 50

    fun auditEntries(context: Context, offset: Int = 0): List<AuditEntry>? {
        val rows = rpcRows(
            context, "get_admin_audit_logs",
            JSONObject().put("p_limit", AUDIT_PAGE).put("p_offset", offset),
        ) ?: return null
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            AuditEntry(
                action = row.optString("action"),
                targetType = row.optString("target_type"),
                targetId = row.optString("target_id"),
                reason = row.optString("reason").takeUnless { it.isBlank() || it == "null" },
                createdAt = row.optString("created_at"),
            )
        }
    }

    // ── روايات المجتمع ──────────────────────────────────────────────────────

    fun communityNovelQueue(context: Context, kind: String): List<CommunityNovelSubmission>? {
        if (kind != "novel" && kind != "chapter") return null
        val rows = rpcRows(context, "community_novel_admin_queue", JSONObject().put("p_kind", kind)) ?: return null
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val safe: (String) -> String = { key -> row.optString(key).takeUnless { it == "null" }.orEmpty() }
            if (kind == "novel") {
                val description = safe("description")
                val firstTitle = safe("first_chapter_title")
                val firstPreview = safe("first_chapter_preview")
                CommunityNovelSubmission(
                    kind = kind,
                    id = safe("id"),
                    title = safe("title"),
                    authorName = safe("author_name").ifBlank { "قارئ" },
                    details = listOf(
                        safe("primary_category"),
                        safe("language"),
                        "${row.optInt("chapter_count")} فصل",
                        safe("content_notice"),
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    preview = buildString {
                        if (description.isNotBlank()) append("الوصف: ").append(description)
                        if (firstTitle.isNotBlank() || firstPreview.isNotBlank()) {
                            if (isNotEmpty()) append("\n\n")
                            append("بداية الفصل ").append(firstTitle).append(": ").append(firstPreview)
                        }
                    },
                    canApprove = true,
                )
            } else {
                CommunityNovelSubmission(
                    kind = kind,
                    id = safe("id"),
                    title = safe("title"),
                    authorName = safe("author_name").ifBlank { "قارئ" },
                    details = "${safe("novel_title")} · الفصل ${row.optInt("chapter_number")}",
                    preview = safe("content_preview"),
                    canApprove = safe("novel_status") == "published",
                )
            }
        }
    }

    fun reviewCommunityNovelSubmission(
        context: Context,
        kind: String,
        id: String,
        approve: Boolean,
        reason: String?,
    ): ActionResult = act(
        context, "review_community_novel_submission",
        JSONObject()
            .put("p_kind", kind)
            .put("p_id", id)
            .put("p_approve", approve)
            .put("p_reason", reason ?: JSONObject.NULL),
        if (approve) "تمت الموافقة والنشر، وأُبلغ المؤلف." else "تم الرفض وأُرسل السبب للمؤلف.",
        expectTrue = true,
    )

    // ── المانهوا المجتمعية ──────────────────────────────────────────────────

    fun manhwaWorks(context: Context): List<QueueItem>? = runCatching {
        CommunityManhwaApi.pendingWorks(context).map { work ->
            QueueItem("manhwa", work.id, work.titleAr.ifBlank { work.titleEn }, "")
        }
    }.getOrNull()

    fun manhwaChapters(context: Context): List<QueueItem>? = runCatching {
        CommunityManhwaApi.pendingChapters(context).map { item ->
            QueueItem("chapter", item.chapter.id, "${item.manhwaTitle} · ${item.chapter.displayTitle}", "الناشر: ${item.publisherName}")
        }
    }.getOrNull()

    fun manhwaReports(context: Context): List<QueueItem>? = runCatching {
        CommunityManhwaApi.openReports(context).map { report ->
            QueueItem(
                "report", report.id, "بلاغ على: ${report.manhwaTitle}",
                listOf(reasonLabel(report.reason.toString()), report.description.toString().takeUnless { it == "null" }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" — "),
            )
        }
    }.getOrNull()

    fun manhwaReview(context: Context, kind: String, id: String, approve: Boolean, reason: String?): ActionResult {
        val result = runCatching { CommunityManhwaApi.review(context, kind, id, approve, reason) }.getOrNull()
        val ok = result != null && result.isSuccess
        return when {
            !ok -> ActionResult(false, "تعذّرت المراجعة؛ تحقق من الاتصال والصلاحية.")
            kind == "report" -> ActionResult(true, if (approve) "تم إغلاق البلاغ." else "تم استبعاد البلاغ.")
            else -> ActionResult(true, if (approve) "تمت الموافقة على العنصر." else "تم رفض العنصر.")
        }
    }

    // ── المستخدمون والإشعارات والجوائز ───────────────────────────────────────

    fun searchUsers(context: Context, query: String): List<PublicUser>? {
        val rows = rpcRows(
            context, "search_public_users",
            JSONObject().put("p_query", query.trim()).put("p_limit", 10).put("p_offset", 0),
        ) ?: return null
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            PublicUser(row.optString("user_id"), row.optString("display_name"), row.optString("email").takeUnless(String::isBlank))
        }
    }

    fun moderateUser(context: Context, id: String, action: String, reason: String, hours: Int?): ActionResult {
        val body = JSONObject().put("p_target_user_id", id).put("p_action", action).put("p_reason", reason)
            .put("p_duration_hours", hours ?: JSONObject.NULL)
        val message = when (action) {
            "mute" -> "تم كتم المستخدم وتسجيل السبب."
            "ban" -> "تم حظر المستخدم وتسجيل السبب."
            else -> "تم رفع الحظر."
        }
        return act(context, "moderate_user", body, message, expectTrue = false)
    }

    fun grantCoins(context: Context, userId: String, amount: Long, reason: String): ActionResult =
        act(
            context, "admin_grant_coins",
            JSONObject().put("p_user_id", userId).put("p_amount", amount).put("p_reason", reason),
            "تم إرسال ${"%,d".format(amount)} عملة للمستخدم وسُجّل في التدقيق.", expectTrue = false,
        )

    fun sendNotification(context: Context, title: String, body: String, recipient: String?): ActionResult =
        act(
            context, "send_in_app_notification",
            JSONObject().put("p_title", title).put("p_body", body).put("p_type", "announcement")
                .put("p_recipient_id", recipient?.takeIf(String::isNotBlank) ?: JSONObject.NULL),
            "أُرسل الإشعار وسُجّل في التدقيق.", expectTrue = false,
        )

    fun updateReaderPrize(
        context: Context,
        periodType: String,
        rule: MslBestReaders.PrizeRule,
        vipDays: Int,
        reason: String,
    ): ActionResult = act(
        context, "update_reader_competition_prize",
        JSONObject()
            .put("p_period_type", periodType)
            .put("p_rank_from", rule.rankFrom)
            .put("p_rank_to", rule.rankTo)
            .put("p_coin_reward", 0)
            .put("p_vip_days", vipDays)
            .put("p_reason", reason),
        "تم تحديث الجائزة وتسجيل السبب.", expectTrue = false,
    )

    // ── تسميات عربية ────────────────────────────────────────────────────────

    fun reasonLabel(reason: String?): String = when (reason) {
        "abuse" -> "إساءة"
        "inappropriate" -> "محتوى غير لائق"
        "bullying" -> "تنمّر"
        "spam" -> "إعلان مزعج"
        "malicious_link" -> "رابط ضار"
        "spoiler" -> "حرق أحداث"
        "other", null, "" -> "أخرى"
        else -> reason
    }

    fun roleLabel(role: String?): String = when (role) {
        "owner" -> "المالك"
        "admin" -> "مشرف عام"
        "moderator" -> "مشرف"
        "support" -> "دعم"
        else -> role ?: "—"
    }

    fun auditActionLabel(action: String): String = when (action) {
        "comment_hide" -> "إخفاء تعليق"
        "comment_delete" -> "حذف تعليق"
        "comment_restore" -> "استعادة تعليق"
        "report_resolved" -> "إغلاق بلاغ (تمت المعالجة)"
        "report_dismissed" -> "تجاهل بلاغ"
        "report_reviewing" -> "بلاغ قيد المراجعة"
        "user_mute" -> "كتم مستخدم"
        "user_ban" -> "حظر مستخدم"
        "user_unban" -> "رفع حظر"
        "send_notification" -> "إرسال إشعار"
        "grant_coins" -> "إرسال عملات"
        "set_role" -> "تعيين دور"
        "revoke_role" -> "سحب دور"
        "set_permission" -> "تعديل صلاحية"
        else -> action
    }

    fun targetLabel(type: String): String = when (type) {
        "comment" -> "تعليق"
        "report" -> "بلاغ"
        "user" -> "مستخدم"
        "notification" -> "إشعار"
        "role" -> "دور"
        else -> type
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  حالات الواجهة (تبقى محفوظة عند التنقل بين التبويبات)
// ════════════════════════════════════════════════════════════════════════════

@Stable
private class Section<T> {
    var items by mutableStateOf<List<T>>(emptyList())
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var loaded by mutableStateOf(false)

    val count: Int get() = if (loaded) items.size else 0

    /** تحميل هادئ: القائمة الحالية تبقى ظاهرة أثناء التحديث. */
    suspend fun load(fetch: () -> List<T>?) {
        if (loading) return
        loading = true
        try {
            val result = withContext(Dispatchers.IO) { runCatching(fetch).getOrNull() }
            if (result != null) {
                items = result
                failed = false
            } else {
                failed = true
            }
            loaded = true
        } finally {
            loading = false
        }
    }

    fun remove(predicate: (T) -> Boolean) {
        items = items.filterNot(predicate)
    }

    fun update(transform: (T) -> T) {
        items = items.map(transform)
    }
}

@Stable
private class ManhwaQueues {
    val works = Section<MslAdmin.QueueItem>()
    val chapters = Section<MslAdmin.QueueItem>()
    val reports = Section<MslAdmin.QueueItem>()
}

@Stable
private class NovelQueues {
    val novels = Section<MslAdmin.CommunityNovelSubmission>()
    val chapters = Section<MslAdmin.CommunityNovelSubmission>()
}

@Stable
private class UsersState {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<MslAdmin.PublicUser>?>(null)
    var searching by mutableStateOf(false)
}

@Stable
private class NotifyState {
    var title by mutableStateOf("")
    var body by mutableStateOf("")
    var toAll by mutableStateOf(true)
    var target by mutableStateOf<MslAdmin.PublicUser?>(null)
    var sending by mutableStateOf(false)
}

private enum class AdminTab(val label: String) {
    Reports("البلاغات"),
    Manhwa("المانهوا"),
    Novels("الروايات"),
    Users("المستخدمون"),
    Notify("الإشعارات"),
    Prizes("الجوائز"),
    Audit("السجل"),
}

private fun availableTabs(caps: MslAdmin.Caps): List<AdminTab> = buildList {
    if (caps.canViewReports) add(AdminTab.Reports)
    if (caps.canReviewManhwa) add(AdminTab.Manhwa)
    if (caps.canManageCommunityNovels) add(AdminTab.Novels)
    if (caps.canSearch) add(AdminTab.Users)
    if (caps.canNotify) add(AdminTab.Notify)
    if (caps.canManageReaderPrizes) add(AdminTab.Prizes)
    if (caps.canViewAudit) add(AdminTab.Audit)
}

private val CommentReasons = listOf("محتوى مسيء", "إعلان مزعج", "رابط ضار", "حرق أحداث", "تنمّر")
private val UserReasons = listOf("مخالفة إرشادات المجتمع", "إساءة لمستخدمين", "نشر روابط ضارة", "إزعاج متكرر", "هدية", "تعويض", "مسابقة")
private val RejectReasons = listOf("محتوى غير مناسب", "جودة منخفضة", "محتوى منسوخ", "معلومات ناقصة")
private val PrizeReasons = listOf("تحديث سياسة الجوائز", "تصحيح قيمة", "تعديل موسمي")
private val MuteHours = listOf(1, 6, 24, 72, 168)
private val BanHours = listOf(24, 72, 168, 720, 0)

private fun hoursLabel(hours: Int): String = when (hours) {
    0 -> "دائم"
    1 -> "ساعة"
    24 -> "يوم"
    72 -> "3 أيام"
    168 -> "أسبوع"
    720 -> "30 يومًا"
    else -> "$hours ساعات"
}

private fun plural(n: Long, one: String, two: String, few: String, many: String): String = when {
    n == 1L -> one
    n == 2L -> two
    n in 3..10 -> "$n $few"
    else -> "$n $many"
}

private fun relativeTime(iso: String): String {
    val instant = runCatching { java.time.OffsetDateTime.parse(iso).toInstant() }.getOrNull()
        ?: return iso.take(16).replace('T', ' ')
    val seconds = java.time.Duration.between(instant, java.time.Instant.now()).seconds
    return when {
        seconds < 60 -> "الآن"
        seconds < 3600 -> "منذ " + plural(seconds / 60, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
        seconds < 86400 -> "منذ " + plural(seconds / 3600, "ساعة", "ساعتين", "ساعات", "ساعة")
        seconds < 86400 * 30 -> "منذ " + plural(seconds / 86400, "يوم", "يومين", "أيام", "يومًا")
        else -> iso.take(10)
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  الشاشة الرئيسية
// ════════════════════════════════════════════════════════════════════════════

class MslAdminScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }

        var caps by remember { mutableStateOf<MslAdmin.Caps?>(null) }
        var connectionFailed by remember { mutableStateOf(false) }
        var attempt by remember { mutableStateOf(0) }

        val reports = remember { Section<MslAdmin.Report>() }
        val manhwa = remember { ManhwaQueues() }
        val novels = remember { NovelQueues() }
        val users = remember { UsersState() }
        val notify = remember { NotifyState() }
        val dailyPrizes = remember { Section<MslBestReaders.PrizeRule>() }
        val monthlyPrizes = remember { Section<MslBestReaders.PrizeRule>() }
        val audit = remember { Section<MslAdmin.AuditEntry>() }

        var tabKey by rememberSaveable { mutableStateOf("") }

        LaunchedEffect(attempt) {
            connectionFailed = false
            val result = MslAdmin.loadCaps(context)
            if (result == null) connectionFailed = true else caps = result
        }

        // تحميل مسبق هادئ لأعداد الطوابير لعرضها كشارات على التبويبات.
        LaunchedEffect(caps) {
            val c = caps ?: return@LaunchedEffect
            if (c.canViewReports) launch { reports.load { MslAdmin.reports(context) } }
            if (c.canReviewManhwa) {
                launch { manhwa.works.load { MslAdmin.manhwaWorks(context) } }
                launch { manhwa.chapters.load { MslAdmin.manhwaChapters(context) } }
                launch { manhwa.reports.load { MslAdmin.manhwaReports(context) } }
            }
            if (c.canManageCommunityNovels) {
                launch { novels.novels.load { MslAdmin.communityNovelQueue(context, "novel") } }
                launch { novels.chapters.load { MslAdmin.communityNovelQueue(context, "chapter") } }
            }
        }

        val toast: (String) -> Unit = { message ->
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(message)
            }
        }

        val currentCaps = caps
        val tabs = remember(currentCaps) { currentCaps?.let { availableTabs(it) }.orEmpty() }
        val currentTab = tabs.firstOrNull { it.name == tabKey } ?: tabs.firstOrNull()

        Scaffold(
            containerColor = MslDesignTokens.screenBackground,
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                AdminHeader(role = currentCaps?.role, onBack = { navigator.pop() })
                when {
                    currentCaps == null && connectionFailed ->
                        ErrorState("تعذّر الاتصال بالخادم. تحقق من الإنترنت ثم حاول مجددًا.") { attempt++ }
                    currentCaps == null -> CenterLoading()
                    currentCaps.role == null || currentCaps.role == "user" ->
                        InfoState("لا تملك صلاحية الوصول إلى لوحة الإدارة.")
                    tabs.isEmpty() || currentTab == null ->
                        InfoState("لا توجد أقسام مفعّلة لدورك حاليًا.")
                    else -> {
                        AdminTabs(
                            tabs = tabs,
                            selected = currentTab,
                            badge = { tab ->
                                when (tab) {
                                    AdminTab.Reports -> reports.count
                                    AdminTab.Manhwa -> manhwa.works.count + manhwa.chapters.count + manhwa.reports.count
                                    AdminTab.Novels -> novels.novels.count + novels.chapters.count
                                    else -> 0
                                }
                            },
                            onSelect = { tabKey = it.name },
                        )
                        Box(Modifier.weight(1f)) {
                            when (currentTab) {
                                AdminTab.Reports -> ReportsTab(currentCaps, reports, context, scope, toast)
                                AdminTab.Manhwa -> ManhwaTab(manhwa, context, scope, toast)
                                AdminTab.Novels -> NovelsTab(novels, context, scope, toast)
                                AdminTab.Users -> UsersTab(currentCaps, users, context, scope, toast) { user ->
                                    notify.target = user
                                    notify.toAll = false
                                    tabKey = AdminTab.Notify.name
                                }
                                AdminTab.Notify -> NotifyTab(notify, context, scope, toast)
                                AdminTab.Prizes -> PrizesTab(dailyPrizes, monthlyPrizes, context, scope, toast)
                                AdminTab.Audit -> AuditTab(audit, context, scope, toast)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  الهيكل والمكوّنات المشتركة
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun AdminHeader(role: String?, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            MslSvgIcon(MslSvgIcons.Back, "رجوع", tint = MslDesignTokens.textPrimary)
        }
        Text(
            "لوحة الإدارة",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MslDesignTokens.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (role != null && role != "user") Tag(MslAdmin.roleLabel(role), MslDesignTokens.accentBright)
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
private fun TabIcon(tab: AdminTab, tint: Color) {
    val icon = when (tab) {
        AdminTab.Reports -> MslSvgIcons.Flag
        AdminTab.Manhwa -> MslSvgIcons.Collections
        AdminTab.Novels -> MslSvgIcons.Library
        AdminTab.Users -> MslSvgIcons.Search
        AdminTab.Notify -> MslSvgIcons.Notifications
        AdminTab.Prizes -> MslSvgIcons.Star
        AdminTab.Audit -> MslSvgIcons.Chapters
    }
    MslSvgIcon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
}

@Composable
private fun AdminTabs(
    tabs: List<AdminTab>,
    selected: AdminTab,
    badge: (AdminTab) -> Int,
    onSelect: (AdminTab) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tabs.forEach { tab ->
            val isSelected = tab == selected
            val count = badge(tab)
            val tint = if (isSelected) MslDesignTokens.accentBright else MslDesignTokens.textSecondary
            Row(
                Modifier
                    .clip(MslDesignTokens.pillShape)
                    .background(if (isSelected) MslDesignTokens.accent.copy(alpha = 0.22f) else MslDesignTokens.surface)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TabIcon(tab, tint)
                Text(
                    tab.label,
                    color = if (isSelected) MslDesignTokens.textPrimary else MslDesignTokens.textSecondary,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.labelLarge,
                )
                if (count > 0) {
                    Box(
                        Modifier.clip(MslDesignTokens.pillShape).background(MslDesignTokens.accent)
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                    ) {
                        Text(
                            if (count > 99) "99+" else "$count",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MslDesignTokens.compactCardShape,
        color = MslDesignTokens.surface,
        border = BorderStroke(1.dp, MslDesignTokens.border.copy(alpha = 0.6f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Box(
        Modifier.clip(MslDesignTokens.pillShape).background(color.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(text, color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val accent = if (danger) MslDesignTokens.danger else MslDesignTokens.accent
    Box(
        Modifier
            .clip(MslDesignTokens.pillShape)
            .background(if (selected) accent.copy(alpha = 0.25f) else MslDesignTokens.background)
            .border(1.dp, if (selected) accent else MslDesignTokens.border.copy(alpha = 0.7f), MslDesignTokens.pillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) MslDesignTokens.textPrimary else MslDesignTokens.textSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun SegmentedControl(options: List<Pair<String, Int>>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(MslDesignTokens.pillShape).background(MslDesignTokens.surface).padding(4.dp),
    ) {
        options.forEachIndexed { index, (label, count) ->
            val isSelected = index == selected
            Box(
                Modifier.weight(1f).clip(MslDesignTokens.pillShape)
                    .background(if (isSelected) MslDesignTokens.accent.copy(alpha = 0.28f) else Color.Transparent)
                    .clickable { onSelect(index) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (count > 0) "$label · $count" else label,
                    color = if (isSelected) MslDesignTokens.textPrimary else MslDesignTokens.textSecondary,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun CenterLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun InfoState(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ErrorState(text: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onRetry) { Text("إعادة المحاولة") }
    }
}

@Composable
private fun ExpandableText(text: String, modifier: Modifier = Modifier, collapsedLines: Int = 4) {
    var expanded by remember(text) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MslDesignTokens.background)
            .clickable(enabled = overflow || expanded) { expanded = !expanded }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text,
            color = MslDesignTokens.textPrimary,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
        )
        if (overflow || expanded) {
            Text(
                if (expanded) "عرض أقل" else "عرض المزيد",
                color = MslDesignTokens.accentBright,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** قائمة قسم موحّدة: شريط تقدم رفيع بدل استبدال الشاشة بالكامل، وحالات فارغة/خطأ. */
@Composable
private fun <T> SectionList(
    section: Section<T>,
    countLabel: (Int) -> String,
    emptyText: String,
    onRefresh: () -> Unit,
    key: (T) -> String,
    note: String? = null,
    footer: (@Composable () -> Unit)? = null,
    itemContent: @Composable (T) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (section.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = MslDesignTokens.accent, trackColor = Color.Transparent)
        } else {
            Spacer(Modifier.height(4.dp))
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "section-header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (section.loaded && !section.failed) countLabel(section.items.size) else "",
                        color = MslDesignTokens.textSecondary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRefresh, enabled = !section.loading) {
                        Text("تحديث", color = MslDesignTokens.accentBright)
                    }
                }
            }
            if (note != null) {
                item(key = "section-note") {
                    Text(note, color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
            when {
                section.failed && section.items.isEmpty() ->
                    item(key = "section-error") { ErrorState("تعذّر تحميل البيانات.", onRefresh) }
                section.loaded && section.items.isEmpty() ->
                    item(key = "section-empty") { InfoState(emptyText) }
                else -> items(section.items, key = key) { itemContent(it) }
            }
            if (footer != null) item(key = "section-footer") { footer() }
        }
    }
}

/** حوار موحّد لإدخال السبب مع أسباب جاهزة بنقرة واحدة. */
@Composable
private fun ReasonDialog(
    title: String,
    confirmLabel: String,
    quickReasons: List<String>,
    message: String? = null,
    minLength: Int = 3,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    extra: @Composable ColumnScope.() -> Unit = {},
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MslDesignTokens.surfaceRaised,
        title = { Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (message != null) {
                    Text(message, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                }
                extra()
                Text("السبب", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.labelMedium)
                ChipRow {
                    quickReasons.forEach { quick -> ChoiceChip(quick, reason == quick) { reason = quick } }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(500) },
                    placeholder = { Text("أو اكتب سببًا مخصصًا") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = confirmEnabled && reason.trim().length >= minLength,
                onClick = { onConfirm(reason.trim()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (destructive) MslDesignTokens.danger else MslDesignTokens.accent,
                    contentColor = Color.White,
                ),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء", color = MslDesignTokens.textSecondary) } },
    )
}

@Composable
private fun ConfirmDialog(title: String, message: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MslDesignTokens.surfaceRaised,
        title = { Text(title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold) },
        text = { Text(message, color = MslDesignTokens.textSecondary) },
        confirmButton = { Button(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء", color = MslDesignTokens.textSecondary) } },
    )
}

// ════════════════════════════════════════════════════════════════════════════
//  البلاغات
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun ReportsTab(
    caps: MslAdmin.Caps,
    section: Section<MslAdmin.Report>,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
) {
    var hideTarget by remember { mutableStateOf<MslAdmin.Report?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }

    SectionList(
        section = section,
        countLabel = { n -> plural(n.toLong(), "بلاغ مفتوح واحد", "بلاغان مفتوحان", "بلاغات مفتوحة", "بلاغًا مفتوحًا") },
        emptyText = "لا توجد بلاغات مفتوحة. عمل ممتاز! 🎉",
        onRefresh = { scope.launch { section.load { MslAdmin.reports(context) } } },
        key = { it.id },
    ) { report ->
        AdminCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(MslAdmin.reasonLabel(report.reason), MslDesignTokens.warning)
                if (report.status == "reviewing") Tag("قيد المراجعة", MslDesignTokens.cyan)
                if (report.commentHidden) Tag("مخفي", MslDesignTokens.textMuted)
                Spacer(Modifier.weight(1f))
                Text(relativeTime(report.createdAt), color = MslDesignTokens.textMuted, style = MaterialTheme.typography.labelSmall)
            }
            if (report.commentBody != null) {
                ExpandableText(report.commentBody)
            } else {
                Text("تعذّر عرض نص التعليق (قد يكون محذوفًا).", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
            }
            if (report.description.isNotBlank()) {
                Text("ملاحظة المُبلِّغ: ${report.description}", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
            val canHide = caps.canModerate && !report.commentHidden
            if (canHide || caps.canResolve) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canHide) {
                        Button(
                            enabled = busyId == null,
                            onClick = { hideTarget = report },
                            colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.danger, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) { Text(if (busyId == report.id) "جارٍ التنفيذ…" else "إخفاء التعليق") }
                    }
                    if (caps.canResolve) {
                        OutlinedButton(
                            enabled = busyId == null,
                            onClick = {
                                busyId = report.id
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        MslAdmin.resolveReport(context, report.id, "dismissed", "لا مخالفة بعد المراجعة")
                                    }
                                    busyId = null
                                    toast(result.message)
                                    if (result.ok) section.remove { it.id == report.id }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("تجاهل البلاغ") }
                    }
                }
            } else {
                Text("للعرض فقط — دورك لا يتيح اتخاذ إجراء.", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    hideTarget?.let { report ->
        ReasonDialog(
            title = "إخفاء التعليق",
            confirmLabel = "إخفاء",
            quickReasons = CommentReasons,
            message = if (caps.canResolve) "سيُغلق البلاغ تلقائيًا بعد الإخفاء." else null,
            destructive = true,
            onDismiss = { hideTarget = null },
        ) { reason ->
            hideTarget = null
            busyId = report.id
            scope.launch {
                val hide = withContext(Dispatchers.IO) { MslAdmin.moderateComment(context, report.commentId, "hide", reason) }
                if (!hide.ok) {
                    busyId = null
                    toast(hide.message)
                    return@launch
                }
                val resolved = if (caps.canResolve) {
                    withContext(Dispatchers.IO) { MslAdmin.resolveReport(context, report.id, "resolved", reason) }
                } else {
                    null
                }
                busyId = null
                if (resolved != null && resolved.ok) {
                    section.remove { it.id == report.id }
                    toast("تم إخفاء التعليق وإغلاق البلاغ.")
                } else {
                    section.update { if (it.id == report.id) it.copy(commentHidden = true) else it }
                    toast(if (resolved == null) "تم إخفاء التعليق." else "أُخفي التعليق لكن تعذّر إغلاق البلاغ.")
                }
            }
        }
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  المانهوا المجتمعية
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun ManhwaTab(
    queues: ManhwaQueues,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
) {
    var segment by rememberSaveable { mutableStateOf(0) }
    var rejectTarget by remember { mutableStateOf<MslAdmin.QueueItem?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }

    val section = when (segment) {
        0 -> queues.works
        1 -> queues.chapters
        else -> queues.reports
    }
    val loader: () -> List<MslAdmin.QueueItem>? = when (segment) {
        0 -> { { MslAdmin.manhwaWorks(context) } }
        1 -> { { MslAdmin.manhwaChapters(context) } }
        else -> { { MslAdmin.manhwaReports(context) } }
    }

    fun review(item: MslAdmin.QueueItem, approve: Boolean, reason: String?) {
        busyId = item.id
        scope.launch {
            val result = withContext(Dispatchers.IO) { MslAdmin.manhwaReview(context, item.kind, item.id, approve, reason) }
            busyId = null
            toast(result.message)
            if (result.ok) section.remove { it.id == item.id }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SegmentedControl(
            options = listOf(
                "الأعمال" to queues.works.count,
                "الفصول" to queues.chapters.count,
                "البلاغات" to queues.reports.count,
            ),
            selected = segment,
            onSelect = { segment = it },
        )
        Box(Modifier.weight(1f)) {
            SectionList(
                section = section,
                countLabel = { n -> "$n بانتظار المراجعة" },
                emptyText = "لا يوجد شيء بانتظار المراجعة هنا.",
                onRefresh = { scope.launch { section.load(loader) } },
                key = { it.id },
            ) { item ->
                AdminCard {
                    Text(item.title, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold)
                    if (item.subtitle.isNotBlank()) {
                        Text(item.subtitle, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = busyId == null,
                            onClick = { review(item, true, null) },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (item.kind == "report") "إغلاق البلاغ" else "موافقة") }
                        OutlinedButton(
                            enabled = busyId == null,
                            onClick = { if (item.kind == "report") review(item, false, null) else rejectTarget = item },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (item.kind == "report") "استبعاد" else "رفض") }
                    }
                }
            }
        }
    }

    rejectTarget?.let { item ->
        ReasonDialog(
            title = "رفض: ${item.title}",
            confirmLabel = "رفض",
            quickReasons = RejectReasons,
            destructive = true,
            onDismiss = { rejectTarget = null },
        ) { reason ->
            rejectTarget = null
            review(item, false, reason)
        }
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  روايات المجتمع
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun NovelsTab(
    queues: NovelQueues,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
) {
    var segment by rememberSaveable { mutableStateOf(0) }
    var rejectTarget by remember { mutableStateOf<MslAdmin.CommunityNovelSubmission?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }

    val section = if (segment == 0) queues.novels else queues.chapters
    val kind = if (segment == 0) "novel" else "chapter"

    fun review(item: MslAdmin.CommunityNovelSubmission, approve: Boolean, reason: String?) {
        busyId = item.id
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                MslAdmin.reviewCommunityNovelSubmission(context, item.kind, item.id, approve, reason)
            }
            busyId = null
            toast(result.message)
            if (result.ok) {
                section.remove { it.id == item.id }
                // اعتماد رواية يجعل فصولها قابلة للقبول، فنحدّث طابور الفصول.
                if (approve && item.kind == "novel") queues.chapters.load { MslAdmin.communityNovelQueue(context, "chapter") }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SegmentedControl(
            options = listOf("الروايات" to queues.novels.count, "الفصول" to queues.chapters.count),
            selected = segment,
            onSelect = { segment = it },
        )
        Box(Modifier.weight(1f)) {
            SectionList(
                section = section,
                countLabel = { n -> "$n بانتظار المراجعة" },
                emptyText = if (segment == 0) "لا توجد روايات بانتظار المراجعة." else "لا توجد فصول بانتظار المراجعة.",
                onRefresh = { scope.launch { section.load { MslAdmin.communityNovelQueue(context, kind) } } },
                key = { it.id },
                note = "قبول الرواية ينشرها، ولا يمكن نشر فصل قبل اعتماد روايته.",
            ) { item ->
                AdminCard {
                    Text(item.title.ifBlank { "بدون عنوان" }, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold)
                    Text(
                        "المؤلف: ${item.authorName}" + if (item.details.isNotBlank()) " · ${item.details}" else "",
                        color = MslDesignTokens.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (item.preview.isNotBlank()) ExpandableText(item.preview, collapsedLines = 5)
                    if (!item.canApprove) {
                        Text("اعتمد الرواية أولًا قبل قبول هذا الفصل.", color = MslDesignTokens.warning, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = busyId == null && item.canApprove,
                            onClick = { review(item, true, null) },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (busyId == item.id) "جارٍ الحفظ…" else "قبول ونشر") }
                        OutlinedButton(
                            enabled = busyId == null,
                            onClick = { rejectTarget = item },
                            modifier = Modifier.weight(1f),
                        ) { Text("رفض") }
                    }
                }
            }
        }
    }

    rejectTarget?.let { item ->
        ReasonDialog(
            title = "رفض: ${item.title.ifBlank { "العنصر" }}",
            confirmLabel = "رفض وإبلاغ المؤلف",
            quickReasons = RejectReasons,
            message = "سيصل السبب إلى المؤلف في إشعار خاص.",
            destructive = true,
            onDismiss = { rejectTarget = null },
        ) { reason ->
            rejectTarget = null
            review(item, false, reason)
        }
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  المستخدمون
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun UserSearchField(query: String, searching: Boolean, onQuery: (String) -> Unit, onSearch: () -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = { onQuery(it.take(100)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text("ابحث بالاسم (حرفان على الأقل)") },
        leadingIcon = { MslSvgIcon(MslSvgIcons.Search, null, tint = MslDesignTokens.textMuted, modifier = Modifier.size(20.dp)) },
        trailingIcon = {
            if (searching) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(enabled = query.trim().length >= 2, onClick = onSearch) { Text("بحث") }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (query.trim().length >= 2) onSearch() }),
    )
}

@Composable
private fun UserRow(user: MslAdmin.PublicUser, enabled: Boolean, trailing: String, onClick: () -> Unit) {
    AdminCard(Modifier.clickable(enabled = enabled, onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(user.name.ifBlank { "قارئ" }, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold)
                Text("#${user.id.take(8)}", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.labelSmall)
            }
            if (enabled) Text(trailing, color = MslDesignTokens.accentBright, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun UsersTab(
    caps: MslAdmin.Caps,
    state: UsersState,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
    onNotify: (MslAdmin.PublicUser) -> Unit,
) {
    var selected by remember { mutableStateOf<MslAdmin.PublicUser?>(null) }
    val canAct = caps.canMute || caps.canBan || caps.canNotify || caps.canGrantCoins

    fun search() {
        if (state.searching) return
        scope.launch {
            state.searching = true
            state.results = withContext(Dispatchers.IO) { MslAdmin.searchUsers(context, state.query) }
            state.searching = false
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "search") { UserSearchField(state.query, state.searching, { state.query = it }, ::search) }
        val results = state.results
        when {
            results == null && !state.searching ->
                item(key = "hint") {
                    Text("اكتب اسم المستخدم ثم اختره لكتمه أو حظره أو مراسلته.", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
                }
            results != null && results.isEmpty() -> item(key = "empty") { InfoState("لا توجد نتائج مطابقة.") }
            results != null -> items(results, key = { it.id }) { user ->
                UserRow(user, enabled = canAct, trailing = "إجراء") { selected = user }
            }
        }
    }

    selected?.let { user ->
        UserActionDialog(
            user = user,
            caps = caps,
            onDismiss = { selected = null },
            onNotify = if (caps.canNotify) ({ selected = null; onNotify(user) }) else null,
        ) { action, hours, amount, reason ->
            selected = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    if (action == "coins") {
                        MslAdmin.grantCoins(context, user.id, amount, reason)
                    } else {
                        MslAdmin.moderateUser(context, user.id, action, reason, hours)
                    }
                }
                toast(result.message)
            }
        }
    }
}

@Composable
private fun UserActionDialog(
    user: MslAdmin.PublicUser,
    caps: MslAdmin.Caps,
    onDismiss: () -> Unit,
    onNotify: (() -> Unit)?,
    onSubmit: (action: String, hours: Int?, amount: Long, reason: String) -> Unit,
) {
    val actions = buildList {
        if (caps.canMute) add("mute" to "كتم")
        if (caps.canBan) {
            add("ban" to "حظر")
            add("unban" to "رفع الحظر")
        }
        if (caps.canGrantCoins) add("coins" to "إرسال عملات")
    }
    var action by remember { mutableStateOf(actions.firstOrNull()?.first.orEmpty()) }
    var hours by remember { mutableStateOf(24) }
    var amountText by remember { mutableStateOf("") }
    val amount = amountText.toLongOrNull()
    val durations = if (action == "mute") MuteHours else BanHours

    ReasonDialog(
        title = user.name.ifBlank { "قارئ" },
        confirmLabel = when (action) {
            "mute" -> "كتم المستخدم"
            "ban" -> "حظر المستخدم"
            "unban" -> "رفع الحظر"
            "coins" -> if (amount != null && amount > 0) "إرسال ${"%,d".format(amount)} عملة" else "إرسال العملات"
            else -> "تنفيذ"
        },
        quickReasons = UserReasons,
        message = "#${user.id.take(8)}",
        destructive = action == "ban" || action == "mute",
        confirmEnabled = action.isNotBlank() && (action != "coins" || (amount != null && amount > 0)),
        extra = {
            if (actions.isNotEmpty()) {
                Text("الإجراء", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.labelMedium)
                ChipRow {
                    actions.forEach { (key, label) ->
                        ChoiceChip(label, action == key, danger = key == "ban") {
                            action = key
                            val allowed = if (key == "mute") MuteHours else BanHours
                            if (hours !in allowed) hours = 24
                        }
                    }
                }
                if (action == "coins") {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it.filter(Char::isDigit).take(18) },
                        label = { Text("عدد العملات") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    )
                } else if (action != "unban") {
                    Text("المدة", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.labelMedium)
                    ChipRow {
                        durations.forEach { h -> ChoiceChip(hoursLabel(h), hours == h) { hours = h } }
                    }
                }
            }
            if (onNotify != null) {
                TextButton(onClick = onNotify) { Text("إرسال إشعار لهذا المستخدم", color = MslDesignTokens.accentBright) }
            }
        },
        onDismiss = onDismiss,
    ) { reason ->
        onSubmit(action, if (action == "unban" || action == "coins" || hours == 0) null else hours, amount ?: 0L, reason)
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  الإشعارات
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun NotifyTab(
    state: NotifyState,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
) {
    var confirmAll by remember { mutableStateOf(false) }
    var pickerQuery by remember { mutableStateOf("") }
    var pickerResults by remember { mutableStateOf<List<MslAdmin.PublicUser>?>(null) }
    var pickerSearching by remember { mutableStateOf(false) }

    fun send() {
        if (state.sending) return
        val recipient = if (state.toAll) null else state.target?.id
        scope.launch {
            state.sending = true
            val result = withContext(Dispatchers.IO) {
                MslAdmin.sendNotification(context, state.title.trim(), state.body.trim(), recipient)
            }
            state.sending = false
            toast(result.message)
            if (result.ok) {
                state.title = ""
                state.body = ""
                state.target = null
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("المستلمون", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.labelMedium)
        ChipRow {
            ChoiceChip("جميع المستخدمين", state.toAll) { state.toAll = true }
            ChoiceChip("مستخدم محدد", !state.toAll) { state.toAll = false }
        }
        if (!state.toAll) {
            val target = state.target
            if (target != null) {
                AdminCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(target.name.ifBlank { "قارئ" }, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold)
                            Text("#${target.id.take(8)}", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = { state.target = null }) { Text("تغيير", color = MslDesignTokens.accentBright) }
                    }
                }
            } else {
                fun searchPicker() {
                    if (pickerSearching) return
                    scope.launch {
                        pickerSearching = true
                        pickerResults = withContext(Dispatchers.IO) { MslAdmin.searchUsers(context, pickerQuery) }
                        pickerSearching = false
                    }
                }
                UserSearchField(pickerQuery, pickerSearching, { pickerQuery = it }, ::searchPicker)
                val results = pickerResults
                if (results != null && results.isEmpty()) {
                    Text("لا توجد نتائج مطابقة.", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
                }
                results?.forEach { user -> UserRow(user, enabled = true, trailing = "اختيار") { state.target = user } }
            }
        }
        OutlinedTextField(
            value = state.title,
            onValueChange = { state.title = it.take(120) },
            label = { Text("العنوان") },
            supportingText = { Text("${state.title.length}/120") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.body,
            onValueChange = { state.body = it.take(2000) },
            label = { Text("نص الإشعار") },
            supportingText = { Text("${state.body.length}/2000") },
            minLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !state.sending && state.title.isNotBlank() && state.body.isNotBlank() && (state.toAll || state.target != null),
            onClick = { if (state.toAll) confirmAll = true else send() },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (state.sending) "جارٍ الإرسال…" else "إرسال الإشعار") }
    }

    if (confirmAll) {
        ConfirmDialog(
            title = "إرسال لجميع المستخدمين؟",
            message = "سيصل هذا الإشعار إلى كل مستخدمي التطبيق ولا يمكن التراجع عنه.",
            confirmLabel = "إرسال",
            onDismiss = { confirmAll = false },
        ) {
            confirmAll = false
            send()
        }
    }
}

// ════════════════════════════════════════════════════════════════════════════
//  الجوائز
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun PrizesTab(
    daily: Section<MslBestReaders.PrizeRule>,
    monthly: Section<MslBestReaders.PrizeRule>,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
) {
    var segment by rememberSaveable { mutableStateOf(0) }
    var editing by remember { mutableStateOf<MslBestReaders.PrizeRule?>(null) }
    val period = if (segment == 0) "daily" else "monthly"
    val section = if (segment == 0) daily else monthly

    LaunchedEffect(segment) {
        if (!section.loaded) section.load { MslBestReaders.load(context, period)?.prizes }
    }

    Column(Modifier.fillMaxSize()) {
        SegmentedControl(listOf("المسابقة اليومية" to 0, "الموسم الشهري" to 0), segment) { segment = it }
        Box(Modifier.weight(1f)) {
            SectionList(
                section = section,
                countLabel = { n -> "$n فئة جوائز" },
                emptyText = "لا توجد جوائز مضبوطة.",
                onRefresh = { scope.launch { section.load { MslBestReaders.load(context, period)?.prizes } } },
                key = { "${it.rankFrom}-${it.rankTo}" },
                note = "كل تعديل يتطلب سببًا ويُسجَّل في سجل التدقيق. مكافآت العملات متوقفة؛ العملات عبر الإعلانات فقط.",
            ) { rule ->
                AdminCard(Modifier.clickable { editing = rule }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (rule.rankFrom == rule.rankTo) "المركز ${rule.rankFrom}" else "المراكز ${rule.rankFrom}–${rule.rankTo}",
                            color = MslDesignTokens.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Tag(if (rule.vipDays > 0) "VIP ${rule.vipDays} يوم" else "بدون VIP", MslDesignTokens.accentBright)
                        Spacer(Modifier.width(8.dp))
                        MslSvgIcon(MslSvgIcons.Edit, "تعديل", tint = MslDesignTokens.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    editing?.let { rule ->
        PrizeEditDialog(rule = rule, onDismiss = { editing = null }) { days, reason ->
            editing = null
            scope.launch {
                val result = withContext(Dispatchers.IO) { MslAdmin.updateReaderPrize(context, period, rule, days, reason) }
                toast(result.message)
                if (result.ok) section.load { MslBestReaders.load(context, period)?.prizes }
            }
        }
    }
}

@Composable
private fun PrizeEditDialog(
    rule: MslBestReaders.PrizeRule,
    onDismiss: () -> Unit,
    onSave: (days: Int, reason: String) -> Unit,
) {
    var daysText by remember(rule) { mutableStateOf(rule.vipDays.toString()) }
    val days = daysText.toIntOrNull()
    ReasonDialog(
        title = if (rule.rankFrom == rule.rankTo) "المركز ${rule.rankFrom}" else "المراكز ${rule.rankFrom}–${rule.rankTo}",
        confirmLabel = "حفظ الجائزة",
        quickReasons = PrizeReasons,
        minLength = 4,
        confirmEnabled = days != null && days in 0..365,
        extra = {
            Text("أيام VIP (0–365)", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.labelMedium)
            ChipRow {
                listOf(0, 1, 3, 7, 14, 30).forEach { d ->
                    ChoiceChip(if (d == 0) "بدون" else "$d", daysText == d.toString()) { daysText = d.toString() }
                }
            }
            OutlinedTextField(
                value = daysText,
                onValueChange = { daysText = it.filter(Char::isDigit).take(3) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            )
        },
        onDismiss = onDismiss,
    ) { reason -> onSave(days ?: 0, reason) }
}

// ════════════════════════════════════════════════════════════════════════════
//  سجل التدقيق
// ════════════════════════════════════════════════════════════════════════════

@Composable
private fun AuditTab(
    section: Section<MslAdmin.AuditEntry>,
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    toast: (String) -> Unit,
) {
    var exhausted by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!section.loaded) {
            section.load { MslAdmin.auditEntries(context) }
            exhausted = section.items.size < MslAdmin.AUDIT_PAGE
        }
    }

    val hasMore = !exhausted && section.items.isNotEmpty() && section.items.size % MslAdmin.AUDIT_PAGE == 0

    SectionList(
        section = section,
        countLabel = { n -> "آخر $n إجراء" },
        emptyText = "لا توجد إجراءات مسجّلة بعد.",
        onRefresh = {
            scope.launch {
                section.load { MslAdmin.auditEntries(context) }
                exhausted = section.items.size < MslAdmin.AUDIT_PAGE
            }
        },
        key = { "${it.createdAt}|${it.action}|${it.targetId}" },
        footer = if (hasMore) {
            {
                OutlinedButton(
                    enabled = !loadingMore,
                    onClick = {
                        loadingMore = true
                        scope.launch {
                            val page = withContext(Dispatchers.IO) { MslAdmin.auditEntries(context, section.items.size) }
                            loadingMore = false
                            if (page == null) {
                                toast("تعذّر تحميل المزيد.")
                            } else {
                                section.items = section.items + page
                                if (page.size < MslAdmin.AUDIT_PAGE) exhausted = true
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (loadingMore) "جارٍ التحميل…" else "تحميل المزيد") }
            }
        } else {
            null
        },
    ) { entry ->
        AdminCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    MslAdmin.auditActionLabel(entry.action),
                    color = MslDesignTokens.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(relativeTime(entry.createdAt), color = MslDesignTokens.textMuted, style = MaterialTheme.typography.labelSmall)
            }
            Text(
                "${MslAdmin.targetLabel(entry.targetType)} #${entry.targetId.take(8)}",
                color = MslDesignTokens.textSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            entry.reason?.let {
                Text("السبب: $it", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
