package eu.kanade.tachiyomi.mslime

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val DAILY_PERIOD = "daily"
private const val MONTHLY_PERIOD = "monthly"

object MslBestReaders {
    data class Entry(
        val position: Int,
        val displayName: String?,
        val avatarData: String?,
        val level: Int?,
        val chapterCount: Int?,
        val points: Int,
    )

    data class Me(
        val position: Int?,
        val points: Int,
        val chapterCount: Int,
        val pointsToNext: Int?,
        val nextPosition: Int?,
    )

    data class PrizeRule(
        val rankFrom: Int,
        val rankTo: Int,
        val coinReward: Int,
        val vipDays: Int,
        val label: String,
    )

    data class Award(
        val periodType: String,
        val periodKey: String,
        val position: Int,
        val points: Int,
        val chapterCount: Int,
        val coins: Int,
        val vipDays: Int,
        val label: String,
    )

    data class Snapshot(
        val periodType: String,
        val periodKey: String,
        val secondsLeft: Long,
        val entries: List<Entry>,
        val me: Me,
        val prizes: List<PrizeRule>,
        val awards: List<Award>,
    )

    fun load(context: Context, periodType: String): Snapshot? = runCatching {
        if (periodType !in setOf(DAILY_PERIOD, MONTHLY_PERIOD)) return null
        val token = MslSupabase.token(context)?.takeIf { MslSupabase.uid(context).isNotBlank() } ?: return null
        val response = MslSupabase.call(
            "POST",
            "/rest/v1/rpc/get_reader_competition",
            JSONObject().put("p_period_type", periodType).toString(),
            token,
        )
        if (response.first !in 200..299) return null
        val root = JSONObject(response.second)
        val board = root.optJSONArray("leaderboard") ?: JSONArray()
        val entries = List(board.length()) { index ->
            val row = board.getJSONObject(index)
            Entry(
                position = row.optInt("position", index + 1).coerceAtLeast(1),
                displayName = row.nullableString("display_name"),
                avatarData = row.nullableString("avatar_data"),
                level = row.nullableInt("level"),
                chapterCount = row.nullableInt("chapter_count"),
                points = row.optInt("points", 0).coerceAtLeast(0),
            )
        }
        val meJson = root.optJSONObject("me") ?: JSONObject()
        val mePosition = meJson.nullableInt("position")
        val me = Me(
            position = mePosition,
            points = meJson.optInt("points", 0).coerceAtLeast(0),
            chapterCount = meJson.optInt("chapter_count", 0).coerceAtLeast(0),
            pointsToNext = meJson.nullableInt("points_to_next"),
            nextPosition = meJson.nullableInt("next_position"),
        )
        Snapshot(
            periodType = root.optString("period_type", periodType),
            periodKey = root.optString("period_key"),
            secondsLeft = root.optLong("seconds_left", 0L).coerceAtLeast(0L),
            entries = entries,
            me = me,
            prizes = root.optJSONArray("prizes").toPrizeRules(),
            awards = root.optJSONArray("my_awards").toAwards(),
        )
    }.getOrNull()

    private fun JSONObject.nullableString(key: String): String? =
        optString(key).takeUnless { it.isBlank() || it == "null" }

    private fun JSONObject.nullableInt(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key, -1).takeIf { it >= 0 }

    private fun JSONArray?.toPrizeRules(): List<PrizeRule> {
        val rows = this ?: return emptyList()
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            PrizeRule(
                rankFrom = row.optInt("rank_from", 1),
                rankTo = row.optInt("rank_to", 1),
                coinReward = row.optInt("coin_reward", 0),
                vipDays = row.optInt("vip_days", 0),
                label = row.optString("label").takeUnless { it.isBlank() || it == "null" }.orEmpty(),
            )
        }
    }

    private fun JSONArray?.toAwards(): List<Award> {
        val rows = this ?: return emptyList()
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            Award(
                periodType = row.optString("period_type"),
                periodKey = row.optString("period_key"),
                position = row.optInt("position", 0),
                points = row.optInt("points", 0),
                chapterCount = row.optInt("chapter_count", 0),
                coins = row.optInt("coins_awarded", 0),
                vipDays = row.optInt("vip_days_awarded", 0),
                label = row.optString("reward_label").takeUnless { it.isBlank() || it == "null" }.orEmpty(),
            )
        }
    }
}

data class MslBestReadersScreen(val initialPeriod: String = MONTHLY_PERIOD) : Screen() {
    @Composable
    override fun Content() {
        MslBestReadersContent(initialPeriod)
    }
}

@Composable
private fun MslBestReadersContent(initialPeriod: String) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    var selectedPeriod by remember {
        mutableStateOf(if (initialPeriod == DAILY_PERIOD) DAILY_PERIOD else MONTHLY_PERIOD)
    }
    var snapshot by remember { mutableStateOf<MslBestReaders.Snapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedPeriod, refreshVersion, context) {
        loading = true
        snapshot = withContext(Dispatchers.IO) { MslBestReaders.load(context, selectedPeriod) }
        loading = false
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = Modifier.fillMaxSize().background(MslDesignTokens.background),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { navigator.pop() }, modifier = Modifier.size(48.dp)) {
                    Text("→", color = MslDesignTokens.textPrimary, fontSize = 25.sp)
                }
                Text(
                    "أفضل القراء",
                    modifier = Modifier.weight(1f),
                    color = MslDesignTokens.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.size(48.dp))
            }

            if (loading && snapshot == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MslDesignTokens.accent)
                }
            } else if (snapshot == null) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "سجّل الدخول واتصل بالإنترنت لعرض ترتيب القراء ومشاركة نقاطك.",
                        color = MslDesignTokens.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { refreshVersion++ }) { Text("إعادة المحاولة") }
                }
            } else {
                val current = snapshot!!
                var remaining by remember(current) { mutableStateOf(current.secondsLeft) }
                LaunchedEffect(current) {
                    val startedAt = SystemClock.elapsedRealtime()
                    while (isActive) {
                        remaining = (current.secondsLeft - (SystemClock.elapsedRealtime() - startedAt) / 1000L)
                            .coerceAtLeast(0L)
                        delay(1000L)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("حسب وقت الخادم", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
                    Text(current.periodKey, color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedPeriod == DAILY_PERIOD,
                        onClick = { selectedPeriod = DAILY_PERIOD },
                        label = { Text("المسابقة اليومية") },
                    )
                    FilterChip(
                        selected = selectedPeriod == MONTHLY_PERIOD,
                        onClick = { selectedPeriod = MONTHLY_PERIOD },
                        label = { Text("الموسم الشهري") },
                    )
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = MslDesignTokens.cardShape,
                    color = MslDesignTokens.surface,
                    border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (selectedPeriod == DAILY_PERIOD) "ينتهي الترتيب اليومي بعد" else "ينتهي الموسم بعد",
                            color = MslDesignTokens.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            formatCountdown(remaining),
                            color = MslDesignTokens.accent,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val firstThree = current.entries.filter { it.position in 1..3 }.sortedBy { it.position }
                    if (firstThree.isNotEmpty()) {
                        item(key = "podium") { MslReaderPodium(firstThree) }
                    } else {
                        item(key = "empty") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MslDesignTokens.cardShape,
                                color = MslDesignTokens.surface,
                            ) {
                                Text(
                                    "لم تُسجّل نقاط في هذه الفترة بعد. أكمل فصولًا مؤهلة لتظهر في الترتيب.",
                                    modifier = Modifier.padding(18.dp),
                                    color = MslDesignTokens.textSecondary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    items(current.entries.filter { it.position > 3 }, key = { it.position }) { entry ->
                        MslReaderEntryRow(entry)
                    }
                    item(key = "prizes") {
                        MslPrizeRulesCard(selectedPeriod, current.prizes)
                    }
                    item(key = "awards") {
                        MslReaderAwardHistory(current.awards)
                    }
                }

                MslMyReaderRank(current.me)
            }
        }
    }
}

@Composable
private fun MslReaderPodium(entries: List<MslBestReaders.Entry>) {
    val byPosition = entries.associateBy { it.position }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 184.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(2, 1, 3).forEach { position ->
            val entry = byPosition[position]
            if (entry == null) {
                Spacer(Modifier.weight(1f).height(if (position == 1) 174.dp else 146.dp))
            } else {
                val medalColor = when (position) {
                    1 -> Color(0xFF1F63C8)
                    2 -> Color(0xFFBFD8FA)
                    else -> Color(0xFFFBD3D3)
                }
                val medalTextColor = if (position == 1) Color.White else MslDesignTokens.textPrimary
                Column(
                    modifier = Modifier.weight(1f).height(if (position == 1) 174.dp else 146.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    MslSocialAvatar(entry.avatarData, entry.displayName.orEmpty(), if (position == 1) 64.dp else 50.dp)
                    entry.displayName?.takeIf(String::isNotBlank)?.let { name ->
                        Text(
                            name,
                            modifier = Modifier.padding(top = 4.dp),
                            maxLines = 1,
                            color = MslDesignTokens.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Text("${entry.points} نقطة", color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.labelSmall)
                    Surface(shape = RoundedCornerShape(10.dp), color = medalColor) {
                        Text(
                            position.toString(),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                            color = medalTextColor,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MslReaderEntryRow(entry: MslBestReaders.Entry) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MslDesignTokens.compactCardShape,
        color = MslDesignTokens.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MslDesignTokens.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                entry.position.toString(),
                modifier = Modifier.size(26.dp),
                color = MslDesignTokens.accentBright,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            MslSocialAvatar(entry.avatarData, entry.displayName.orEmpty(), 40.dp)
            Column(modifier = Modifier.weight(1f)) {
                entry.displayName?.takeIf(String::isNotBlank)?.let { name ->
                    Text(name, color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                val details = listOfNotNull(
                    entry.level?.let { "المستوى $it" },
                    entry.chapterCount?.let { "$it فصلًا" },
                ).joinToString(" · ")
                if (details.isNotBlank()) {
                    Text(details, color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
            Text(entry.points.toString(), color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun MslMyReaderRank(me: MslBestReaders.Me) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MslDesignTokens.compactCardShape,
        color = MslDesignTokens.accent,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    me.position?.let { "ترتيبك: $it" } ?: "لم تدخل الترتيب بعد",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
                Text("${me.points} نقطة", color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
            val distance = when {
                me.position == 1 -> "أنت في الصدارة"
                me.position != null && me.pointsToNext != null && me.nextPosition != null ->
                    "تبعد ${me.pointsToNext} نقطة عن المركز ${me.nextPosition}"
                me.position == null -> "أكمل فصلًا مؤهلًا لتظهر هنا"
                else -> "واصل القراءة لتحسين ترتيبك"
            }
            Text(
                distance,
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun MslPrizeRulesCard(periodType: String, prizes: List<MslBestReaders.PrizeRule>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MslDesignTokens.cardShape,
        colors = CardDefaults.cardColors(containerColor = MslDesignTokens.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("جوائز ${if (periodType == DAILY_PERIOD) "المسابقة اليومية" else "الموسم الشهري"}", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
            prizes.forEach { prize ->
                if (prize.label.isNotBlank()) {
                    Text(prize.label, color = MslDesignTokens.textSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                if (periodType == DAILY_PERIOD) "بعد المركز 50: رسالة تشجيعية دون مكافأة ترتيب."
                else "بعد المركز 50: رسالة تشجيعية دون جائزة ترتيب.",
                color = MslDesignTokens.textMuted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun MslReaderAwardHistory(awards: List<MslBestReaders.Award>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MslDesignTokens.cardShape,
        colors = CardDefaults.cardColors(containerColor = MslDesignTokens.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("سجل جوائزك", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold)
            if (awards.isEmpty()) {
                Text("لا توجد جوائز مسجلة حتى الآن.", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                awards.take(6).forEach { award ->
                    val periodLabel = if (award.periodType == DAILY_PERIOD) "يومي" else "شهري"
                    Text(
                        "$periodLabel · ${award.periodKey} · المركز ${award.position}: ${award.label}",
                        color = MslDesignTokens.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
fun MslBestReadersPreview() {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    var snapshot by remember { mutableStateOf<MslBestReaders.Snapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(context) {
        snapshot = withContext(Dispatchers.IO) { MslBestReaders.load(context, MONTHLY_PERIOD) }
        loading = false
    }
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("أفضل القراء", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(
                "عرض الكل",
                modifier = Modifier.clickable { navigator.push(MslBestReadersScreen()) }.padding(6.dp),
                color = MslDesignTokens.accentBright,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        val leaders = snapshot?.entries?.take(3).orEmpty()
        if (leaders.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clickable {
                    navigator.push(MslBestReadersScreen())
                },
                shape = MslDesignTokens.cardShape,
                color = MslDesignTokens.surface,
            ) {
                Text(
                    if (loading) "جارٍ تحميل الترتيب..." else "افتح ترتيب القراء والجوائز",
                    modifier = Modifier.padding(16.dp),
                    color = MslDesignTokens.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
            ) {
                val byPosition = leaders.associateBy { it.position }
                listOf(2, 1, 3).forEach { position ->
                    val entry = byPosition[position]
                    if (entry == null) {
                        Spacer(Modifier.weight(1f).height(110.dp))
                    } else {
                        Column(
                            modifier = Modifier.weight(1f).height(if (position == 1) 126.dp else 112.dp)
                                .clickable { navigator.push(MslBestReadersScreen()) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = when (position) {
                                    1 -> MslDesignTokens.accent
                                    2 -> Color(0xFFE6EEF9)
                                    else -> Color(0xFFF7E6E6)
                                },
                            ) {
                                Text(
                                    position.toString(),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                                    color = if (position == 1) Color.White else MslDesignTokens.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            MslSocialAvatar(entry.avatarData, entry.displayName.orEmpty(), if (position == 1) 48.dp else 42.dp)
                            entry.displayName?.takeIf(String::isNotBlank)?.let { name ->
                                Text(name, modifier = Modifier.padding(top = 4.dp), color = MslDesignTokens.textPrimary, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                            Text("${entry.points} نقطة", color = MslDesignTokens.textMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private fun formatCountdown(seconds: Long): String {
    val days = seconds / 86_400
    val hours = (seconds % 86_400) / 3_600
    val minutes = (seconds % 3_600) / 60
    val remainingSeconds = seconds % 60
    val time = "%02d:%02d:%02d".format(hours, minutes, remainingSeconds)
    return if (days > 0) "$days يوم · $time" else time
}
