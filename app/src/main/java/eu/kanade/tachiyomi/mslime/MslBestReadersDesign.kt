package eu.kanade.tachiyomi.mslime

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private const val READER_PERIOD_WEEKLY = "weekly"
private const val READER_PERIOD_MONTHLY = "monthly"
private const val READER_PERIOD_ALL_TIME = "all_time"

private val ReaderBg = Color(0xFF0B1013)
private val ReaderSurface = Color(0xCC121A1F)
private val ReaderSurface2 = Color(0xCC182329)
private val ReaderSurface3 = Color(0xFF202D34)
private val ReaderLine = Color(0x17CDE6DA)
private val ReaderText = Color(0xFFF2F6F2)
private val ReaderMuted = Color(0xFF91A19A)
private val ReaderLime = Color(0xFFB9E653)
private val ReaderGold = Color(0xFFF4C86A)
private val ReaderSilver = Color(0xFFC6D1D6)
private val ReaderBronze = Color(0xFFD99A70)

@Composable
internal fun MslBestReadersRedesignedContent(initialPeriod: String) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    var selectedPeriod by remember(initialPeriod) {
        mutableStateOf(
            initialPeriod.takeIf {
                it == READER_PERIOD_WEEKLY || it == READER_PERIOD_MONTHLY || it == READER_PERIOD_ALL_TIME
            } ?: READER_PERIOD_WEEKLY,
        )
    }
    var snapshot by remember { mutableStateOf<MslBestReaders.Snapshot?>(null) }
    var snapshotPeriod by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshVersion by remember { mutableIntStateOf(0) }
    val openUser: (String) -> Unit = { id -> navigator.push(MslSocialProfileScreen(id)) }

    LaunchedEffect(selectedPeriod, refreshVersion, context) {
        loading = snapshotPeriod != selectedPeriod
        val result = withContext(Dispatchers.IO) { MslBestReaders.load(context, selectedPeriod) }
        if (result != null) {
            MslChatDirectory.ensureUsers(
                context,
                result.entries.filter { it.position in 1..10 }.map { it.userId } + MslSupabase.uid(context),
                force = true,
            )
            snapshot = result
            snapshotPeriod = selectedPeriod
        }
        loading = false
    }
    LaunchedEffect(selectedPeriod) {
        while (isActive) {
            delay(60_000L)
            refreshVersion++
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(Modifier.fillMaxSize().background(MslDesignTokens.screenBackground)) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-170).dp)
                    .size(440.dp)
                    .background(
                        Brush.radialGradient(listOf(Color(0x20B9E653), Color.Transparent), radius = 680f),
                        CircleShape,
                    ),
            )
            Column(
                Modifier
                    .fillMaxSize()
                    .widthIn(max = 440.dp)
                    .align(Alignment.TopCenter),
            ) {
                MslReaderTopBar(
                    onBack = { navigator.pop() },
                    onRefresh = { MslCache.invalidateAll(); refreshVersion++ },
                )
                val visibleSnapshot = snapshot.takeIf { snapshotPeriod == selectedPeriod }
                if (visibleSnapshot == null) {
                    MslReaderLoadingOrError(
                        loading = loading,
                        onRetry = { refreshVersion++ },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "heading") { MslReaderHeading() }
                        item(key = "podium") { MslReaderPodiumCard(visibleSnapshot, selectedPeriod, openUser) }
                        item(key = "periods") {
                            MslReaderPeriodTabs(
                                selectedPeriod = selectedPeriod,
                                onSelect = { selectedPeriod = it },
                            )
                        }
                        item(key = "list_header") { MslReaderListHeader() }
                        val visibleEntries = visibleSnapshot.entries
                            .filter { it.position in 4..10 }
                            .sortedBy { it.position }
                        items(visibleEntries, key = { it.position }) { entry ->
                            MslReaderEntryRow(entry, selectedPeriod, openUser)
                        }
                        item(key = "my_rank") { MslMyReaderRank(visibleSnapshot.me) }
                        item(key = "footer") {
                            Text(
                                "يتم تحديث النقاط والترتيب تلقائياً",
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                color = Color(0xFF65766E),
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Home-page version of the best-readers block: the same top-3 podium card as the full screen.
 * Tapping the card opens the full list; tapping a reader opens that reader's profile.
 */
@Composable
internal fun MslBestReadersHomeSection() {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val period = READER_PERIOD_WEEKLY
    var snapshot by remember { mutableStateOf<MslBestReaders.Snapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(context) {
        val result = withContext(Dispatchers.IO) { MslBestReaders.load(context, period) }
        if (result != null) {
            MslChatDirectory.ensureUsers(
                context,
                result.entries.filter { it.position in 1..3 }.map { it.userId },
                force = true,
            )
        }
        snapshot = result
        loading = false
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.Icon(MslHomeIcons.Trophy, contentDescription = null, tint = ReaderLime, modifier = Modifier.size(28.dp))
                        Text("أفضل القرّاء", color = ReaderText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp)
                            .clip(RoundedCornerShape(50)).background(ReaderLime),
                    )
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { navigator.push(MslBestReadersScreen()) },
                    shape = RoundedCornerShape(50),
                    color = Color.Transparent,
                    border = BorderStroke(1.2.dp, ReaderLime.copy(alpha = 0.8f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("عرض الكل", color = ReaderLime, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        androidx.compose.material3.Icon(MslHomeIcons.ChevronLeft, contentDescription = null, tint = ReaderLime, modifier = Modifier.size(18.dp))
                    }
                }
            }
            val data = snapshot
            if (data == null || data.entries.none { it.position in 1..3 }) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(20.dp)).clickable { navigator.push(MslBestReadersScreen()) },
                    shape = RoundedCornerShape(20.dp),
                    color = ReaderSurface,
                    border = BorderStroke(1.dp, ReaderLine),
                ) {
                    Text(
                        if (loading) "جارٍ تحميل الترتيب…" else "افتح قائمة المتصدرين",
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        color = ReaderMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(24.dp)).clickable { navigator.push(MslBestReadersScreen()) },
                ) {
                    MslReaderPodiumCard(data, period) { id -> navigator.push(MslSocialProfileScreen(id)) }
                }
            }
        }
    }
}

@Composable
private fun MslReaderTopBar(onBack: () -> Unit, onRefresh: () -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MslReaderIconAction(
            icon = MslSvgIcons.Back,
            description = "رجوع",
            onClick = onBack,
        )
        Spacer(Modifier.width(10.dp))
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(31.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFD5FA7C), Color(0xFF8EBD35)))),
                contentAlignment = Alignment.Center,
            ) {
                MslSvgIcon(MslSvgIcons.Library, null, Modifier.size(17.dp), tint = Color(0xFF17210E))
            }
            Spacer(Modifier.width(9.dp))
            Text("Manhwa Slime", color = Color(0xFFDFE9E1), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(10.dp))
        Box {
            MslReaderIconAction(
                icon = MslSvgIcons.More,
                description = "المزيد",
                onClick = { menuExpanded = true },
            )
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text("تحديث الترتيب", color = ReaderText) },
                    onClick = {
                        menuExpanded = false
                        onRefresh()
                    },
                )
            }
        }
    }
}

@Composable
private fun MslReaderIconAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.025f))
            .border(1.dp, ReaderLine, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MslSvgIcon(icon, description, Modifier.size(19.dp), tint = Color(0xFFDCE6DF))
    }
}

@Composable
private fun MslReaderHeading() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(Modifier.weight(1f)) {
            Text("أفضل القرّاء", color = ReaderText, fontSize = 27.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp)
            Text("اقرأ أكثر، وتقدّم في قائمة النخبة.", color = ReaderMuted, fontSize = 13.sp)
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0x14B9E653))
                .border(1.dp, Color(0x2CB9E653), CircleShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(6.dp).background(ReaderLime, CircleShape))
            Text("ترتيب مباشر", color = ReaderLime, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun MslReaderPodiumCard(snapshot: MslBestReaders.Snapshot, period: String, onOpenUser: (String) -> Unit) {
    val leaders = snapshot.entries.filter { it.position in 1..3 }.associateBy { it.position }
    var secondsRemaining by remember(period, snapshot.periodKey, snapshot.secondsLeft) {
        mutableLongStateOf(snapshot.secondsLeft.coerceAtLeast(0L))
    }
    LaunchedEffect(period, snapshot.periodKey, snapshot.secondsLeft) {
        val initialSeconds = snapshot.secondsLeft.coerceAtLeast(0L)
        val startedAt = SystemClock.elapsedRealtime()
        secondsRemaining = initialSeconds
        while (isActive && period != READER_PERIOD_ALL_TIME && initialSeconds > 0L) {
            val elapsed = ((SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L) / 1_000L)
            secondsRemaining = (initialSeconds - elapsed).coerceAtLeast(0L)
            if (secondsRemaining == 0L) break
            delay(250L)
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
    ) {
        Box {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-60).dp, y = (-130).dp)
                    .size(230.dp)
                    .background(Brush.radialGradient(listOf(Color(0x17B9E653), Color.Transparent)), CircleShape),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        MslSvgIcon(MslSvgIcons.Star, null, Modifier.size(18.dp), tint = ReaderLime)
                        Text(periodChampionTitle(period), color = Color(0xFFC1D1C4), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        if (period == READER_PERIOD_ALL_TIME) "كل الوقت" else if (secondsRemaining > 0L) "ينتهي خلال ${formatReaderCountdown(secondsRemaining)}" else "انتهت الفترة",
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        color = Color(0xFFAAB8AE),
                        fontSize = 10.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (leaders.isEmpty()) {
                    Text(
                        "لم تُسجّل نقاط في هذه الفترة بعد. أكمل فصولًا مؤهلة لتظهر في الترتيب.",
                        modifier = Modifier.fillMaxWidth().padding(vertical = 38.dp, horizontal = 12.dp),
                        color = Color(0xFFC1D1C4),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(292.dp).padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        listOf(2, 1, 3).forEach { rank ->
                            MslReaderPodiumWinner(rank, leaders[rank], onOpenUser)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.MslReaderPodiumWinner(rank: Int, entry: MslBestReaders.Entry?, onOpenUser: (String) -> Unit) {
    val medal = when (rank) {
        1 -> ReaderGold
        2 -> ReaderSilver
        else -> ReaderBronze
    }
    val avatarSize = if (rank == 1) 80.dp else 60.dp
    val wreathSize = if (rank == 1) 136.dp else 106.dp
    val pedestalHeight = when (rank) {
        1 -> 70.dp
        2 -> 54.dp
        else -> 46.dp
    }
    Column(
        modifier = Modifier.weight(if (rank == 1) 1.16f else 1f).height(286.dp)
            .then(
                entry?.userId?.let { id -> Modifier.clip(RoundedCornerShape(16.dp)).clickable { onOpenUser(id) } }
                    ?: Modifier,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        if (entry == null) {
            Spacer(Modifier.weight(1f))
            MslReaderPedestal(rank, pedestalHeight, medal)
        } else {
            Box(
                modifier = Modifier.size(wreathSize),
                contentAlignment = Alignment.Center,
            ) {
                MslReaderLaurel(Modifier.fillMaxSize(), medal)
                MslSocialAvatar(
                    entry.avatarData,
                    entry.displayName.orEmpty(),
                    avatarSize,
                    frameId = readerFrameId(entry.userId),
                    avatarShape = CircleShape,
                )
                MslReaderCrown(
                    Modifier.align(Alignment.TopCenter).offset(y = (-4).dp),
                    medal,
                    if (rank == 1) 36.dp else 28.dp,
                )
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).offset(y = (-2).dp).size(if (rank == 1) 30.dp else 26.dp),
                    shape = CircleShape,
                    color = medal,
                    border = BorderStroke(2.dp, Color(0xFF0E1515)),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(rank.toString(), color = Color(0xFF30230C), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            Text(
                entry.displayName?.takeIf(String::isNotBlank) ?: "قارئ مجهول",
                modifier = Modifier.fillMaxWidth(),
                color = ReaderText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Row(
                modifier = Modifier.padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                MslSvgIcon(MslSvgIcons.Star, null, Modifier.size(15.dp), tint = ReaderLime)
                Text(
                    formatReaderNumber(entry.points),
                    color = ReaderLime,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(14.dp))
            MslReaderPedestal(rank, pedestalHeight, medal)
        }
    }
}

@Composable
private fun MslReaderCrown(modifier: Modifier = Modifier, color: Color = ReaderGold, size: androidx.compose.ui.unit.Dp = 25.dp) {
    Canvas(modifier.size(size)) {
        val scale = this.size.width / 24f
        val path = Path().apply {
            moveTo(2f * scale, 7f * scale)
            lineTo(6.5f * scale, 11f * scale)
            lineTo(11.5f * scale, 3f * scale)
            lineTo(16.5f * scale, 11f * scale)
            lineTo(22f * scale, 7f * scale)
            lineTo(20f * scale, 18f * scale)
            lineTo(4f * scale, 18f * scale)
            close()
        }
        val brush = Brush.verticalGradient(listOf(color.copy(alpha = 1f), color.copy(alpha = 0.72f)))
        drawPath(path, brush)
        drawRect(brush, topLeft = androidx.compose.ui.geometry.Offset(4f * scale, 19f * scale), size = androidx.compose.ui.geometry.Size(16f * scale, 2.5f * scale))
    }
}

/** إكليل غار مرسوم بالكود حول صورة المتصدر: أوراق على جانبي دائرة مفتوحة من الأعلى. */
@Composable
private fun MslReaderLaurel(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier) {
        val c = center
        val radius = this.size.minDimension * 0.41f
        val leafLength = this.size.minDimension * 0.17f
        val leafWidth = this.size.minDimension * 0.075f
        val brush = Brush.linearGradient(
            listOf(color.copy(alpha = 1f), color.copy(alpha = 0.55f)),
            start = androidx.compose.ui.geometry.Offset(0f, 0f),
            end = androidx.compose.ui.geometry.Offset(this.size.width, this.size.height),
        )
        for (side in intArrayOf(-1, 1)) {
            for (i in 0..8) {
                val t = (0.10f + i * 0.092f) * Math.PI.toFloat()
                val px = c.x + side * radius * kotlin.math.sin(t)
                val py = c.y + radius * kotlin.math.cos(t)
                val tangent = Math.toDegrees(kotlin.math.atan2(-kotlin.math.sin(t), side * kotlin.math.cos(t)).toDouble()).toFloat()
                for (tilt in floatArrayOf(-32f, 32f)) {
                    rotate(tangent + tilt, pivot = androidx.compose.ui.geometry.Offset(px, py)) {
                        drawOval(
                            brush = brush,
                            topLeft = androidx.compose.ui.geometry.Offset(px - leafLength / 2f, py - leafWidth / 2f),
                            size = androidx.compose.ui.geometry.Size(leafLength, leafWidth),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MslReaderPedestal(rank: Int, height: androidx.compose.ui.unit.Dp, color: Color) {
    val shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0.18f), Color(0x33000000)),
                ),
            )
            .border(1.2.dp, color.copy(alpha = 0.8f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(height / 2)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent))),
        )
        Text(
            "%02d".format(Locale.US, rank),
            color = Color.White.copy(alpha = 0.95f),
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun MslReaderPeriodTabs(selectedPeriod: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF11191D))
            .border(1.dp, ReaderLine, RoundedCornerShape(14.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MslReaderPeriodTab("الأسبوع", READER_PERIOD_WEEKLY, selectedPeriod, onSelect)
        MslReaderPeriodTab("الشهر", READER_PERIOD_MONTHLY, selectedPeriod, onSelect)
        MslReaderPeriodTab("كل الوقت", READER_PERIOD_ALL_TIME, selectedPeriod, onSelect)
    }
}

@Composable
private fun RowScope.MslReaderPeriodTab(label: String, period: String, selectedPeriod: String, onSelect: (String) -> Unit) {
    val selected = period == selectedPeriod
    Box(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) ReaderLime else Color.Transparent)
            .clickable { onSelect(period) }
            .padding(horizontal = 5.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) Color(0xFF17200E) else ReaderMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun MslReaderListHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 0.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("قائمة المتصدرين", color = ReaderText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text("أفضل 10 قرّاء", color = ReaderMuted, fontSize = 11.sp)
    }
}

@Composable
private fun MslReaderEntryRow(entry: MslBestReaders.Entry, period: String, onOpenUser: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().then(
            entry.userId?.let { id -> Modifier.clip(RoundedCornerShape(16.dp)).clickable { onOpenUser(id) } } ?: Modifier,
        ),
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, ReaderLine),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(ReaderSurface2, ReaderSurface)))
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Text(
                "%02d".format(Locale.US, entry.position),
                modifier = Modifier.width(22.dp),
                color = Color(0xFF83938B),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            MslSocialAvatar(
                entry.avatarData,
                entry.displayName.orEmpty(),
                45.dp,
                frameId = readerFrameId(entry.userId),
                avatarShape = RoundedCornerShape(14.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    entry.displayName?.takeIf(String::isNotBlank) ?: "قارئ مجهول",
                    color = ReaderText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = buildList {
                    entry.chapterCount?.let { add("قرأ ${formatReaderNumber(it)} فصلًا ${periodActivityLabel(period)}") }
                    entry.level?.let { add("المستوى $it") }
                }.joinToString(" · ")
                if (details.isNotBlank()) {
                    Text(details, modifier = Modifier.padding(top = 4.dp), color = ReaderMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatReaderNumber(entry.points), color = Color(0xFFE5EEE7), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                Text("نقطة", color = ReaderMuted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun MslMyReaderRank(me: MslBestReaders.Me) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
        shape = RoundedCornerShape(17.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, Color(0x65B9E653)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(Color(0xFF29351D), Color(0xFF18221B))))
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                me.position?.let { "%02d".format(Locale.US, it) } ?: "—",
                modifier = Modifier.width(24.dp),
                color = ReaderLime,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            MslSocialAvatar(
                me.avatarData,
                "صورتك",
                45.dp,
                frameId = readerFrameId(MslSupabase.uid(LocalContext.current)),
                avatarShape = RoundedCornerShape(14.dp),
            )
            Column(Modifier.weight(1f)) {
                Text("ترتيبك الحالي", color = ReaderText, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    readerRankHint(me),
                    modifier = Modifier.padding(top = 4.dp),
                    color = ReaderMuted,
                    fontSize = 9.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatReaderNumber(me.points), color = ReaderLime, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                Text("نقطة", color = ReaderMuted, fontSize = 9.sp)
            }
            Text(
                "أنت",
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0x17B9E653))
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                color = ReaderLime,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun readerFrameId(userId: String?): String? {
    val directoryVersion by MslChatDirectory.version.collectAsState()
    val brief = remember(userId, directoryVersion) { MslChatDirectory.user(userId) }
    return bestReaderEquippedFrameId(userId, brief)
}

internal fun bestReaderEquippedFrameId(userId: String?, brief: ChatBrief?): String? {
    if (userId.isNullOrBlank() || brief?.userId != userId) return null
    return brief.frame?.takeIf(String::isNotBlank)
}

@Composable
private fun MslReaderLoadingOrError(loading: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.padding(26.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = ReaderLime, strokeWidth = 2.dp)
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(ReaderSurface)
                    .border(1.dp, ReaderLine, RoundedCornerShape(20.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("تعذر تحميل ترتيب القراء", color = ReaderText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "تحقق من اتصال الإنترنت ثم حاول مجدداً.",
                    color = ReaderMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ReaderLime)
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text("إعادة المحاولة", color = Color(0xFF17200E), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun periodChampionTitle(period: String): String = when (period) {
    READER_PERIOD_WEEKLY -> "نخبة هذا الأسبوع"
    READER_PERIOD_MONTHLY -> "نخبة هذا الشهر"
    else -> "نخبة القرّاء"
}

private fun periodDisplayLabel(period: String, periodKey: String): String {
    if (period == READER_PERIOD_ALL_TIME) return "كل الوقت"
    val date = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }.parse(periodKey)
    }.getOrNull() ?: return if (period == READER_PERIOD_WEEKLY) "هذا الأسبوع" else "هذا الشهر"

    val formatter = when (period) {
        READER_PERIOD_WEEKLY -> SimpleDateFormat("'الأسبوع' w · YYYY", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
                firstDayOfWeek = Calendar.MONDAY
                minimalDaysInFirstWeek = 4
            }
        }
        else -> SimpleDateFormat("MMMM · yyyy", Locale.forLanguageTag("ar")).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }
    return formatter.format(date)
}

private fun formatReaderCountdown(totalSeconds: Long): String {
    val safeSeconds = totalSeconds.coerceAtLeast(0L)
    val days = safeSeconds / 86_400L
    val hours = (safeSeconds % 86_400L) / 3_600L
    val minutes = (safeSeconds % 3_600L) / 60L
    val seconds = safeSeconds % 60L
    return if (days > 0L) {
        String.format(Locale.US, "%dي %02d:%02d:%02d", days, hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }
}

private fun periodActivityLabel(period: String): String = when (period) {
    READER_PERIOD_WEEKLY -> "هذا الأسبوع"
    READER_PERIOD_MONTHLY -> "هذا الشهر"
    else -> "إجمالًا"
}

private fun readerRankHint(me: MslBestReaders.Me): String = when {
    me.position == 1 -> "أنت في الصدارة"
    me.position != null && me.pointsToNext != null && me.nextPosition != null ->
        "تبعد ${formatReaderNumber(me.pointsToNext)} نقطة عن المركز ${me.nextPosition}"
    me.position == null -> "واصل القراءة لتحسين مركزك"
    else -> "واصل القراءة لتحسين مركزك"
}

private fun formatReaderNumber(value: Int): String = String.format(Locale.US, "%,d", value.coerceAtLeast(0))
