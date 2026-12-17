package eu.kanade.tachiyomi.mslime

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object MslAdmin {
    data class Report(
        val id: String,
        val commentId: String,
        val reason: String,
        val description: String,
        val status: String,
        val createdAt: String,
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

    data class Snapshot(
        val role: String?,
        val canViewReports: Boolean,
        val canModerate: Boolean,
        val canResolve: Boolean,
        val reports: List<Report>?,
        val canViewAudit: Boolean,
        val auditEntries: List<AuditEntry>?,
        val canManageReaderPrizes: Boolean,
        val canMute: Boolean,
        val canBan: Boolean,
        val canNotify: Boolean,
        val canSearch: Boolean,
        val canReview: Boolean,
        val canManageCommunityNovels: Boolean,
        val dailyPrizeRules: List<MslBestReaders.PrizeRule>,
        val monthlyPrizeRules: List<MslBestReaders.PrizeRule>,
    )

    fun role(context: android.content.Context): String? = runCatching {
        val token = MslSupabase.token(context) ?: return null
        val response = MslSupabase.call("POST", "/rest/v1/rpc/get_my_admin_role", "{}", token)
        if (response.first !in 200..299) return null
        response.second.trim().removeSurrounding("\"").takeIf(String::isNotBlank)
    }.getOrNull()

    fun hasPermission(context: android.content.Context, permission: String): Boolean = runCatching {
        val token = MslSupabase.token(context) ?: return false
        val response = MslSupabase.call(
            "POST",
            "/rest/v1/rpc/has_admin_permission",
            JSONObject().put("p_permission", permission).toString(),
            token,
        )
        response.first in 200..299 && response.second.trim().removeSurrounding("\"").toBoolean()
    }.getOrDefault(false)

    fun reports(context: android.content.Context): List<Report>? = runCatching {
        val token = MslSupabase.token(context) ?: return null
        val path = "/rest/v1/reports?select=id,comment_id,reason,description,status,created_at" +
            "&status=in.(open,reviewing)&order=created_at.desc&limit=50"
        val response = MslSupabase.call(
            "GET",
            path,
            null,
            token,
        )
        if (response.first !in 200..299) return null
        val rows = JSONArray(response.second)
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Report(
                id = row.optString("id"),
                commentId = row.optString("comment_id"),
                reason = row.optString("reason", "other"),
                description = row.optString("description"),
                status = row.optString("status", "open"),
                createdAt = row.optString("created_at"),
            )
        }
    }.getOrNull()

    fun auditEntries(context: android.content.Context): List<AuditEntry>? = runCatching {
        val token = MslSupabase.token(context) ?: return null
        val response = MslSupabase.call(
            "POST",
            "/rest/v1/rpc/get_admin_audit_logs",
            JSONObject().put("p_limit", 50).put("p_offset", 0).toString(),
            token,
        )
        if (response.first !in 200..299) return null
        val rows = JSONArray(response.second)
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            AuditEntry(
                action = row.optString("action"),
                targetType = row.optString("target_type"),
                targetId = row.optString("target_id"),
                reason = row.optString("reason").takeUnless { it.isBlank() || it == "null" },
                createdAt = row.optString("created_at"),
            )
        }
    }.getOrNull()

    fun communityNovelQueue(context: android.content.Context, kind: String): List<CommunityNovelSubmission>? = runCatching {
        if (kind !in setOf("novel", "chapter") || !hasPermission(context, "manage_community_novels")) return null
        val token = MslSupabase.token(context) ?: return null
        val response = MslSupabase.call(
            "POST",
            "/rest/v1/rpc/community_novel_admin_queue",
            JSONObject().put("p_kind", kind).toString(),
            token,
        )
        if (response.first !in 200..299) return null
        val rows = JSONArray(response.second)
        List(rows.length()) { i ->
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
                    details = "${safe("primary_category")} · ${safe("language")} · ${row.optInt("chapter_count")} فصل · ${safe("content_notice")}",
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
                    details = "${safe("novel_title")} · الفصل ${row.optInt("chapter_number")} · حالة الرواية: ${safe("novel_status")}",
                    preview = safe("content_preview"),
                    canApprove = safe("novel_status") == "published",
                )
            }
        }
    }.getOrNull()

    fun reviewCommunityNovelSubmission(
        context: android.content.Context,
        kind: String,
        id: String,
        approve: Boolean,
        reason: String?,
    ): Boolean = runCatching {
        if (!hasPermission(context, "manage_community_novels")) return false
        val token = MslSupabase.token(context) ?: return false
        val response = MslSupabase.call(
            "POST",
            "/rest/v1/rpc/review_community_novel_submission",
            JSONObject()
                .put("p_kind", kind)
                .put("p_id", id)
                .put("p_approve", approve)
                .put("p_reason", reason ?: JSONObject.NULL)
                .toString(),
            token,
        )
        response.first in 200..299 && response.second.trim().removeSurrounding("\"").toBoolean()
    }.getOrDefault(false)

    fun moderateComment(
        context: android.content.Context,
        commentId: String,
        action: String,
        reason: String,
    ): Boolean = runCatching {
        val token = MslSupabase.token(context) ?: return false
        val body = JSONObject()
            .put("p_comment_id", commentId)
            .put("p_action", action)
            .put("p_reason", reason)
            .toString()
        val response = MslSupabase.call("POST", "/rest/v1/rpc/moderate_comment", body, token)
        response.first in 200..299 && response.second.trim().removeSurrounding("\"").toBoolean()
    }.getOrDefault(false)

    fun resolveReport(
        context: android.content.Context,
        reportId: String,
        status: String,
        note: String,
    ): Boolean = runCatching {
        val token = MslSupabase.token(context) ?: return false
        val response = MslSupabase.call(
            "POST",
            "/rest/v1/rpc/resolve_comment_report",
            JSONObject().put("p_report_id", reportId).put("p_status", status).put("p_note", note).toString(),
            token,
        )
        response.first in 200..299 && response.second.trim().removeSurrounding("\"").toBoolean()
    }.getOrDefault(false)

    data class PublicUser(val id: String, val name: String, val email: String?)

    fun searchUsers(context: android.content.Context, query: String): List<PublicUser>? = runCatching {
        val token = MslSupabase.token(context) ?: return null
        val response = MslSupabase.call("POST", "/rest/v1/rpc/search_public_users",
            JSONObject().put("p_query", query.trim()).put("p_limit", 10).put("p_offset", 0).toString(), token)
        if (response.first !in 200..299) return null
        val rows = JSONArray(response.second)
        List(rows.length()) { i -> rows.getJSONObject(i).let { PublicUser(it.optString("user_id"), it.optString("display_name"), it.optString("email").takeUnless(String::isBlank)) } }
    }.getOrNull()

    fun moderateUser(context: android.content.Context, id: String, action: String, reason: String, hours: Int?): Boolean {
        val permission = if (action == "mute") "mute_users" else "ban_users"
        if (!hasPermission(context, permission)) return false
        return runCatching {
            val token = MslSupabase.token(context) ?: return false
            val body = JSONObject().put("p_target_user_id", id).put("p_action", action).put("p_reason", reason)
            if (hours != null) body.put("p_duration_hours", hours) else body.put("p_duration_hours", JSONObject.NULL)
            MslSupabase.call("POST", "/rest/v1/rpc/moderate_user", body.toString(), token).first in 200..299
        }.getOrDefault(false)
    }

    fun sendNotification(context: android.content.Context, title: String, body: String, recipient: String?): Boolean {
        if (!hasPermission(context, "send_notifications")) return false
        return runCatching {
            val token = MslSupabase.token(context) ?: return false
            val json = JSONObject().put("p_title", title).put("p_body", body).put("p_type", "announcement")
            json.put("p_recipient_id", recipient?.takeIf(String::isNotBlank)?.let { it } ?: JSONObject.NULL)
            MslSupabase.call("POST", "/rest/v1/rpc/send_in_app_notification", json.toString(), token).first in 200..299
        }.getOrDefault(false)
    }
    fun updateReaderPrize(
        context: android.content.Context,
        periodType: String,
        rule: MslBestReaders.PrizeRule,
        vipDays: Int,
        reason: String,
    ): Boolean = runCatching {
        val token = MslSupabase.token(context) ?: return false
        val body = JSONObject()
            .put("p_period_type", periodType)
            .put("p_rank_from", rule.rankFrom)
            .put("p_rank_to", rule.rankTo)
            .put("p_coin_reward", 0)
            .put("p_vip_days", vipDays)
            .put("p_reason", reason)
            .toString()
        val response = MslSupabase.call("POST", "/rest/v1/rpc/update_reader_competition_prize", body, token)
        response.first in 200..299
    }.getOrDefault(false)
}

class MslAdminScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = rememberCoroutineScope()
        var role by remember { mutableStateOf<String?>(null) }
        var canViewReports by remember { mutableStateOf(false) }
        var canModerate by remember { mutableStateOf(false) }
        var canResolve by remember { mutableStateOf(false) }
        var reports by remember { mutableStateOf<List<MslAdmin.Report>?>(null) }
        var canViewAudit by remember { mutableStateOf(false) }
        var auditEntries by remember { mutableStateOf<List<MslAdmin.AuditEntry>?>(null) }
        var canManageReaderPrizes by remember { mutableStateOf(false) }
        var canMute by remember { mutableStateOf(false) }
        var canBan by remember { mutableStateOf(false) }
        var canNotify by remember { mutableStateOf(false) }
        var canSearch by remember { mutableStateOf(false) }
        var canReview by remember { mutableStateOf(false) }
        var canManageCommunityNovels by remember { mutableStateOf(false) }
        var dailyPrizeRules by remember { mutableStateOf<List<MslBestReaders.PrizeRule>>(emptyList()) }
        var monthlyPrizeRules by remember { mutableStateOf<List<MslBestReaders.PrizeRule>>(emptyList()) }
        var loading by remember { mutableStateOf(true) }
        var busyId by remember { mutableStateOf<String?>(null) }
        var savingPrizeId by remember { mutableStateOf<String?>(null) }
        var error by remember { mutableStateOf(false) }
        var notice by remember { mutableStateOf("") }
        var refresh by remember { mutableStateOf(0) }

        LaunchedEffect(refresh) {
            loading = true
            error = false
            val result = withContext(Dispatchers.IO) {
                val currentRole = MslAdmin.role(context)
                val viewReports = MslAdmin.hasPermission(context, "view_reports")
                val moderate = MslAdmin.hasPermission(context, "moderate_comments")
                val resolve = MslAdmin.hasPermission(context, "resolve_reports")
                val list = if (viewReports) MslAdmin.reports(context) else emptyList()
                val viewAudit = MslAdmin.hasPermission(context, "view_audit_logs")
                val audit = if (viewAudit) MslAdmin.auditEntries(context) else emptyList()
                val managePrizes = MslAdmin.hasPermission(context, "manage_reader_prizes")
                val mute = MslAdmin.hasPermission(context, "mute_users")
                val ban = MslAdmin.hasPermission(context, "ban_users")
                val notify = MslAdmin.hasPermission(context, "send_notifications")
                val review = MslAdmin.hasPermission(context, "resolve_reports")
                val manageCommunityNovels = MslAdmin.hasPermission(context, "manage_community_novels")
                val search = MslAdmin.hasPermission(context, "view_users") || mute || ban
                val dailyPrizes = if (managePrizes) MslBestReaders.load(context, "daily")?.prizes.orEmpty() else emptyList()
                val monthlyPrizes = if (managePrizes) MslBestReaders.load(context, "monthly")?.prizes.orEmpty() else emptyList()
                MslAdmin.Snapshot(currentRole, viewReports, moderate, resolve, list, viewAudit, audit, managePrizes, mute, ban, notify, search, review, manageCommunityNovels, dailyPrizes, monthlyPrizes)
            }
            role = result.role
            canViewReports = result.canViewReports
            canModerate = result.canModerate
            canResolve = result.canResolve
            reports = result.reports
            canViewAudit = result.canViewAudit
            auditEntries = result.auditEntries
            canManageReaderPrizes = result.canManageReaderPrizes
            canMute = result.canMute
            canBan = result.canBan
            canNotify = result.canNotify
            canSearch = result.canSearch
            canReview = result.canReview
            canManageCommunityNovels = result.canManageCommunityNovels
            dailyPrizeRules = result.dailyPrizeRules
            monthlyPrizeRules = result.monthlyPrizeRules
            error = canViewReports && reports == null
            loading = false
        }

        Column(
            modifier = Modifier.fillMaxSize().background(MslDesignTokens.background).padding(horizontal = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { navigator.pop() }) {
                    MslSvgIcon(MslSvgIcons.Back, "رجوع", tint = MslDesignTokens.textPrimary)
                }
                Column {
                    Text(
                        "لوحة الإدارة",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MslDesignTokens.textPrimary,
                    )
                    Text(
                        "الدور: ${role ?: "جارٍ التحقق"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MslDesignTokens.textSecondary,
                    )
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { refresh++ }, enabled = !loading) { Text("تحديث") }
            }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                role == null || role == "user" -> Text(
                    "لا تملك صلاحية الوصول إلى لوحة الإدارة.",
                    color = MslDesignTokens.textSecondary,
                )
                !canViewReports && !canViewAudit && !canManageReaderPrizes &&
                    !canMute && !canBan && !canNotify && !canSearch && !canReview && !canManageCommunityNovels -> Text(
                    "لا توجد أقسام مفعلة لهذا الدور حالياً.",
                    color = MslDesignTokens.textSecondary,
                )
                error -> Column {
                    Text(
                        "تعذّر تحميل البلاغات. تحقق من الاتصال والصلاحية.",
                        color = MslDesignTokens.textSecondary,
                    )
                    Button(onClick = { refresh++ }) { Text("إعادة المحاولة") }
                }
                else -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item {
                        MslAdminOperations(context, scope, canViewReports, canViewAudit, canManageReaderPrizes, canMute, canBan, canNotify, canSearch, canReview, canManageCommunityNovels) { message -> notice = message; refresh++ }
                    }
                    if (canManageReaderPrizes) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("جوائز مسابقة أفضل القراء", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("كل تعديل يحتاج سببًا ويسجل في سجل التدقيق؛ وتسري التعديلات على الدورات التي لم تُقفل بعد.", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        item { Text("المسابقة اليومية", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold) }
                        if (dailyPrizeRules.isEmpty()) {
                            item { Text("تعذّر تحميل الجوائز اليومية. استخدم زر تحديث.", color = MslDesignTokens.textSecondary) }
                        } else {
                            items(dailyPrizeRules, key = { "daily-${it.rankFrom}" }) { rule ->
                                MslAdminPrizeRuleCard(
                                    periodType = "daily",
                                    rule = rule,
                                    saving = savingPrizeId == "daily-${rule.rankFrom}",
                                    saveEnabled = savingPrizeId == null,
                                ) { vipDays, reason ->
                                    val key = "daily-${rule.rankFrom}"
                                    savingPrizeId = key
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            MslAdmin.updateReaderPrize(context, "daily", rule, vipDays, reason)
                                        }
                                        savingPrizeId = null
                                        notice = if (ok) "تم تحديث الجائزة اليومية وتسجيل السبب." else "تعذّر حفظ الجائزة؛ تحقق من الصلاحية والقيم."
                                        if (ok) refresh++
                                    }
                                }
                            }
                        }
                        item { Text("الموسم الشهري", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold) }
                        if (monthlyPrizeRules.isEmpty()) {
                            item { Text("تعذّر تحميل الجوائز الشهرية. استخدم زر تحديث.", color = MslDesignTokens.textSecondary) }
                        } else {
                            items(monthlyPrizeRules, key = { "monthly-${it.rankFrom}" }) { rule ->
                                MslAdminPrizeRuleCard(
                                    periodType = "monthly",
                                    rule = rule,
                                    saving = savingPrizeId == "monthly-${rule.rankFrom}",
                                    saveEnabled = savingPrizeId == null,
                                ) { vipDays, reason ->
                                    val key = "monthly-${rule.rankFrom}"
                                    savingPrizeId = key
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            MslAdmin.updateReaderPrize(context, "monthly", rule, vipDays, reason)
                                        }
                                        savingPrizeId = null
                                        notice = if (ok) "تم تحديث الجائزة الشهرية وتسجيل السبب." else "تعذّر حفظ الجائزة؛ تحقق من الصلاحية والقيم."
                                        if (ok) refresh++
                                    }
                                }
                            }
                        }
                    }
                    if (canViewReports) {
                        item {
                            Text(
                                "البلاغات المفتوحة",
                                color = MslDesignTokens.textPrimary,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        if (reports.isNullOrEmpty()) {
                            item { Text("لا توجد بلاغات مفتوحة حالياً.", color = MslDesignTokens.textSecondary) }
                        }
                        items(reports.orEmpty(), key = { it.id }) { report ->
                        var reason by remember(report.id) { mutableStateOf("") }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MslDesignTokens.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "السبب: ${report.reason}",
                                    color = MslDesignTokens.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (report.description.isNotBlank()) {
                                    Text(report.description, color = MslDesignTokens.textSecondary)
                                }
                                Text(
                                    "الحالة: ${report.status}",
                                    color = MslDesignTokens.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (canModerate) {
                                    val hideLabel = if (busyId == report.id) {
                                        "جارٍ التنفيذ…"
                                    } else {
                                        "إخفاء التعليق"
                                    }
                                    OutlinedTextField(
                                        value = reason,
                                        onValueChange = { reason = it.take(500) },
                                        label = { Text("سبب الإجراء مطلوب") },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = false,
                                        minLines = 2,
                                    )
                                    Button(
                                        enabled = busyId == null && reason.trim().length >= 3,
                                        onClick = {
                                            busyId = report.id
                                            scope.launch {
                                                val ok = withContext(Dispatchers.IO) {
                                                    MslAdmin.moderateComment(
                                                        context,
                                                        report.commentId,
                                                        "hide",
                                                        reason.trim(),
                                                    )
                                                }
                                                busyId = null
                                                notice = if (ok) {
                                                    "تم إخفاء التعليق مع تسجيل السبب."
                                                } else {
                                                    "تعذّر الإخفاء؛ تحقق من الصلاحية."
                                                }
                                                if (ok) refresh++
                                            }
                                        },
                                    ) {
                                        Text(hideLabel)
                                    }
                                }
                                if (canResolve) {
                                    OutlinedButton(
                                        enabled = busyId == null,
                                        onClick = {
                                            busyId = report.id
                                            scope.launch {
                                                val ok = withContext(Dispatchers.IO) {
                                                    MslAdmin.resolveReport(
                                                        context,
                                                        report.id,
                                                        "dismissed",
                                                        "تمت مراجعة البلاغ.",
                                                    )
                                                }
                                                busyId = null
                                                notice = if (ok) {
                                                    "تم إغلاق البلاغ."
                                                } else {
                                                    "تعذّر تحديث البلاغ؛ تحقق من صلاحيتك."
                                                }
                                                if (ok) refresh++
                                            }
                                        },
                                    ) { Text("تجاهل البلاغ") }
                                }
                            }
                        }
                        }
                    }
                    if (canViewAudit) {
                        item {
                            Text(
                                "سجل التدقيق",
                                color = MslDesignTokens.textPrimary,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        if (auditEntries == null) {
                            item { Text("تعذّر تحميل سجل التدقيق.", color = MaterialTheme.colorScheme.error) }
                        } else if (auditEntries.isNullOrEmpty()) {
                            item { Text("لا توجد إجراءات مسجلة بعد.", color = MslDesignTokens.textSecondary) }
                        } else {
                            items(auditEntries.orEmpty()) { entry ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MslDesignTokens.surface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("${entry.action} • ${entry.targetType}", color = MslDesignTokens.textPrimary)
                                        Text("المعرف: ${entry.targetId}", color = MslDesignTokens.textSecondary)
                                        entry.reason?.let { Text("السبب: $it", color = MslDesignTokens.textSecondary) }
                                        Text(entry.createdAt, color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    if (notice.isNotBlank()) item { Text(notice, color = MslDesignTokens.textSecondary) }
                }
            }
            if (notice.isNotBlank() && (loading || reports.isNullOrEmpty() || !canViewReports)) {
                Spacer(Modifier.height(8.dp))
                Text(notice, color = MslDesignTokens.textSecondary)
            }
        }
    }
}

@Composable
private fun MslAdminPrizeRuleCard(
    periodType: String,
    rule: MslBestReaders.PrizeRule,
    saving: Boolean,
    saveEnabled: Boolean,
    onSave: (vipDays: Int, reason: String) -> Unit,
) {
    var vipDaysText by remember(rule) { mutableStateOf(rule.vipDays.toString()) }
    var reason by remember(rule) { mutableStateOf("") }
    val vipDays = vipDaysText.toIntOrNull()
    val periodLabel = if (periodType == "daily") "يومي" else "شهري"
    val rankLabel = if (rule.rankFrom == rule.rankTo) {
        "المركز ${rule.rankFrom}"
    } else {
        "المراكز ${rule.rankFrom}–${rule.rankTo}"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MslDesignTokens.surface,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "$periodLabel · $rankLabel",
                color = MslDesignTokens.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(rule.label, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
            Text(
                "مكافآت العملات في المسابقة متوقفة؛ الحصول على العملات متاح عبر الإعلانات فقط.",
                color = MslDesignTokens.textSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = vipDaysText,
                onValueChange = { vipDaysText = it.filter(Char::isDigit).take(3) },
                label = { Text("أيام VIP") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it.take(500) },
                label = { Text("سبب التغيير (4 أحرف على الأقل)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
            Button(
                enabled = saveEnabled && !saving && vipDays != null && vipDays in 0..365 && reason.trim().length >= 4,
                onClick = { onSave(vipDays!!, reason.trim()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (saving) "جارٍ الحفظ…" else "حفظ الجائزة")
            }
        }
    }
}


@Composable
private fun MslAdminOperations(
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    canViewReports: Boolean,
    canViewAudit: Boolean,
    canManageReaderPrizes: Boolean,
    canMute: Boolean,
    canBan: Boolean,
    canNotify: Boolean,
    canSearch: Boolean,
    canReview: Boolean,
    canManageCommunityNovels: Boolean,
    onDone: (String) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<MslAdmin.PublicUser>?>(null) }
    var selected by remember { mutableStateOf<MslAdmin.PublicUser?>(null) }
    var reason by remember { mutableStateOf("") }
    var duration by remember { mutableStateOf("24") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var recipient by remember { mutableStateOf("") }
    var queueWorks by remember { mutableStateOf<List<CommunityManhwaApi.Manhwa>?>(null) }
    var queueChapters by remember { mutableStateOf<List<CommunityManhwaApi.QueueChapter>?>(null) }
    var queueReports by remember { mutableStateOf<List<CommunityManhwaApi.QueueReport>?>(null) }
    var queueReason by remember { mutableStateOf("") }
    var novelQueue by remember { mutableStateOf<List<MslAdmin.CommunityNovelSubmission>?>(null) }
    var novelChapterQueue by remember { mutableStateOf<List<MslAdmin.CommunityNovelSubmission>?>(null) }
    var novelReviewReason by remember { mutableStateOf("") }
    var busyNovelReviewId by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = RoundedCornerShape(18.dp), color = MslDesignTokens.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ملخص الإدارة", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("الإجراءات المقيّدة تُراجع صلاحياتها على الخادم؛ لا تُدار الأدوار من التطبيق.", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                Text("الأقسام المتاحة لهذا الدور: ${listOfNotNull(if (canSearch) "المستخدمون" else null, if (canNotify) "الإشعارات" else null, if (canReview) "مراجعة المانهوا" else null, if (canManageCommunityNovels) "مراجعة روايات المجتمع" else null, if (canViewReports) "البلاغات" else null, if (canViewAudit) "التدقيق" else null, if (canManageReaderPrizes) "الجوائز" else null).joinToString(" · ").ifBlank { "—" }}", color = MslDesignTokens.textPrimary)
            }
        }
        if (canSearch) Surface(shape = RoundedCornerShape(18.dp), color = MslDesignTokens.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("إدارة المستخدمين", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                OutlinedTextField(search, { search = it.take(100) }, label = { Text("اسم عام (حرفان على الأقل)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedButton(enabled = search.trim().length >= 2, onClick = { scope.launch { users = withContext(Dispatchers.IO) { MslAdmin.searchUsers(context, search) } } }) { Text("بحث آمن") }
                users?.forEach { user ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(user.name.ifBlank { "قارئ" }, color = MslDesignTokens.textPrimary); Text(user.id, color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall) }
                        OutlinedButton(onClick = { selected = user }) { Text(if (selected?.id == user.id) "محدد" else "اختيار") }
                    }
                }
                if (selected != null) {
                    Text("المستخدم المحدد: ${selected!!.name}", color = MslDesignTokens.textPrimary)
                    OutlinedTextField(reason, { reason = it.take(500) }, label = { Text("سبب الإجراء (3 أحرف على الأقل)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(3) }, label = { Text("المدة بالساعات (كتم 1–168، حظر حتى 720؛ اتركه فارغاً لحظر دائم)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canMute) Button(enabled = reason.trim().length >= 3 && duration.toIntOrNull()?.let { it in 1..168 } == true, onClick = { val target=selected!!.id; scope.launch { val ok=withContext(Dispatchers.IO) { MslAdmin.moderateUser(context,target,"mute",reason.trim(),duration.toIntOrNull()) }; onDone(if(ok) "تم كتم المستخدم وتسجيل السبب." else "تعذر الكتم: راجع الصلاحية والمدة.") } }) { Text("كتم") }
                        if (canBan) Button(enabled = reason.trim().length >= 3 && (duration.isBlank() || duration.toIntOrNull()?.let { it in 1..720 } == true), onClick = { val target=selected!!.id; scope.launch { val ok=withContext(Dispatchers.IO) { MslAdmin.moderateUser(context,target,"ban",reason.trim(),duration.toIntOrNull()) }; onDone(if(ok) "تم حظر المستخدم وتسجيل السبب." else "تعذر الحظر: راجع الصلاحية والمدة.") } }) { Text("حظر") }
                        if (canBan) OutlinedButton(enabled = reason.trim().length >= 3, onClick = { val target=selected!!.id; scope.launch { val ok=withContext(Dispatchers.IO) { MslAdmin.moderateUser(context,target,"unban",reason.trim(),null) }; onDone(if(ok) "تم رفع الحظر." else "تعذر رفع الحظر.") } }) { Text("رفع الحظر") }
                    }
                }
            }
        }
        if (canNotify) Surface(shape = RoundedCornerShape(18.dp), color = MslDesignTokens.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("الإشعارات", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                OutlinedTextField(title, { title = it.take(120) }, label = { Text("العنوان (حتى 120 حرفاً)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(body, { body = it.take(2000) }, label = { Text("النص (حتى 2000 حرفاً)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                OutlinedTextField(recipient, { recipient = it.take(36) }, label = { Text("معرّف المستلم UUID؛ اتركه فارغاً للإرسال العام") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(enabled = title.isNotBlank() && body.isNotBlank() && (recipient.isBlank() || runCatching { java.util.UUID.fromString(recipient); true }.getOrDefault(false)), onClick = { scope.launch { val ok=withContext(Dispatchers.IO) { MslAdmin.sendNotification(context,title.trim(),body.trim(),recipient.trim().ifBlank { null }) }; onDone(if(ok) "أُرسل الإشعار وسُجل في التدقيق." else "تعذر الإرسال: راجع الصلاحية والحقول.") } }) { Text("إرسال") }
            }
        }
        if (canReview) Surface(shape = RoundedCornerShape(18.dp), color = MslDesignTokens.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("طوابير المانهوا المجتمعية", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { scope.launch { val result=withContext(Dispatchers.IO) { Triple(runCatching { CommunityManhwaApi.pendingWorks(context) }.getOrNull(), runCatching { CommunityManhwaApi.pendingChapters(context) }.getOrNull(), runCatching { CommunityManhwaApi.openReports(context) }.getOrNull()) }; queueWorks=result.first; queueChapters=result.second; queueReports=result.third } }) { Text("تحميل الطوابير") }
                OutlinedTextField(queueReason, { queueReason = it.take(500) }, label = { Text("سبب الرفض، مطلوب عند الرفض") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                queueWorks?.forEach { work -> ReviewQueueRow(work.titleAr.ifBlank { work.titleEn }, "manhwa", work.id, queueReason, context, scope, onDone) }
                queueChapters?.forEach { chapter -> ReviewQueueRow("${chapter.manhwaTitle} · ${chapter.chapter.displayTitle} (${chapter.publisherName})", "chapter", chapter.chapter.id, queueReason, context, scope, onDone) }
                queueReports?.forEach { report ->
                    ReviewQueueRow("بلاغ مجتمع · ${report.manhwaTitle}: ${report.reason} ${report.description}", "report", report.id, queueReason, context, scope, onDone)
                }
                if (queueWorks == null && queueChapters == null && queueReports == null) Text("حمّل الطوابير لعرض الأعمال والفصول والبلاغات المفتوحة.", color = MslDesignTokens.textSecondary)
            }
        }
        if (canManageCommunityNovels) Surface(shape = RoundedCornerShape(18.dp), color = MslDesignTokens.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("مراجعة روايات المجتمع", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
                Text("تظهر هنا الروايات والفصول التي أرسلها أصحابها. قبول الرواية ينشرها؛ أما الفصل فلا يمكن نشره قبل اعتماد روايته.", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            MslAdmin.communityNovelQueue(context, "novel") to MslAdmin.communityNovelQueue(context, "chapter")
                        }
                        novelQueue = result.first
                        novelChapterQueue = result.second
                    }
                }) { Text("تحميل طوابير الروايات والفصول") }
                OutlinedTextField(novelReviewReason, { novelReviewReason = it.take(500) }, label = { Text("سبب الرفض (3 أحرف على الأقل)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                if (novelQueue == null && novelChapterQueue == null) {
                    Text("حمّل الطوابير لعرض الأعمال قيد المراجعة.", color = MslDesignTokens.textSecondary)
                } else {
                    if (novelQueue.isNullOrEmpty() && novelChapterQueue.isNullOrEmpty()) {
                        Text("لا توجد روايات أو فصول بانتظار المراجعة حالياً.", color = MslDesignTokens.textSecondary)
                    }
                    novelQueue.orEmpty().forEach { submission ->
                        CommunityNovelReviewRow(submission, novelReviewReason, busyNovelReviewId == submission.id, context, scope,
                            onBusyChange = { busyNovelReviewId = if (it) submission.id else null },
                            onResult = { ok, message ->
                                if (ok) novelQueue = novelQueue.orEmpty().filterNot { it.id == submission.id }
                                onDone(message)
                            },
                        )
                    }
                    novelChapterQueue.orEmpty().forEach { submission ->
                        CommunityNovelReviewRow(submission, novelReviewReason, busyNovelReviewId == submission.id, context, scope,
                            onBusyChange = { busyNovelReviewId = if (it) submission.id else null },
                            onResult = { ok, message ->
                                if (ok) novelChapterQueue = novelChapterQueue.orEmpty().filterNot { it.id == submission.id }
                                onDone(message)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommunityNovelReviewRow(
    submission: MslAdmin.CommunityNovelSubmission,
    reason: String,
    busy: Boolean,
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    onBusyChange: (Boolean) -> Unit,
    onResult: (Boolean, String) -> Unit,
) {
    Surface(shape = RoundedCornerShape(12.dp), color = MslDesignTokens.background, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (submission.kind == "novel") "رواية: ${submission.title}" else "فصل: ${submission.title}", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold)
            Text("المؤلف: ${submission.authorName} · ${submission.details}", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
            if (submission.preview.isNotBlank()) Text(submission.preview, color = MslDesignTokens.textPrimary, style = MaterialTheme.typography.bodySmall)
            if (submission.kind == "chapter" && !submission.canApprove) {
                Text("اعتمد الرواية أولاً قبل قبول هذا الفصل.", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && submission.canApprove, onClick = {
                    onBusyChange(true)
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            MslAdmin.reviewCommunityNovelSubmission(context, submission.kind, submission.id, true, null)
                        }
                        onBusyChange(false)
                        onResult(ok, if (ok) "تمت الموافقة ونشر العنصر، وأُبلغ المؤلف." else "تعذرت الموافقة؛ قد تكون الحالة تغيرت أو الصلاحية غير متاحة.")
                    }
                }) { Text(if (busy) "جارٍ الحفظ…" else if (submission.kind == "novel") "قبول ونشر الرواية" else "قبول ونشر الفصل") }
                OutlinedButton(enabled = !busy && reason.trim().length >= 3, onClick = {
                    onBusyChange(true)
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            MslAdmin.reviewCommunityNovelSubmission(context, submission.kind, submission.id, false, reason.trim())
                        }
                        onBusyChange(false)
                        onResult(ok, if (ok) "تم رفض العنصر وإرسال سبب المراجعة للمؤلف." else "تعذر الرفض؛ تحقق من الحالة والصلاحية.")
                    }
                }) { Text("رفض") }
            }
        }
    }
}

@Composable
private fun ReviewQueueRow(title: String, kind: String, id: String, reason: String, context: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, onDone: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = MslDesignTokens.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { val result=withContext(Dispatchers.IO) { CommunityManhwaApi.review(context,kind,id,true,null) }; onDone(if(result.isSuccess) if(kind == "report") "تم إغلاق البلاغ." else "تمت الموافقة على العنصر." else "تعذرت المراجعة.") } }) {
                Text(if (kind == "report") "إغلاق البلاغ" else "موافقة")
            }
            OutlinedButton(
                enabled = kind == "report" || reason.trim().length >= 3,
                onClick = { scope.launch { val result=withContext(Dispatchers.IO) { CommunityManhwaApi.review(context,kind,id,false,reason.trim().takeIf { kind != "report" }) }; onDone(if(result.isSuccess) if(kind == "report") "تم استبعاد البلاغ." else "تم رفض العنصر." else "تعذر الرفض.") } },
            ) {
                Text(if (kind == "report") "استبعاد البلاغ" else "رفض")
            }
        }
    }
}
