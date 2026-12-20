package eu.kanade.tachiyomi.ui.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.tachiyomi.mslime.ChatSearchField
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.mslime.MslSvgIcon
import eu.kanade.tachiyomi.mslime.MslSvgIcons
import eu.kanade.tachiyomi.novel.NovelManagerHolder
import eu.kanade.tachiyomi.novel.NovelRepositoryEntry
import eu.kanade.tachiyomi.novel.NovelSourceIndexDialog
import eu.kanade.tachiyomi.novel.NovelSourceRuntime
import eu.kanade.tachiyomi.novel.NovelSourceryExtensionsDialog
import eu.kanade.tachiyomi.novel.NovelSourcesCatalogDialog
import eu.kanade.tachiyomi.novel.NovelTheme
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsViewModel
import eu.kanade.tachiyomi.ui.browse.extension.extensionsTab
import eu.kanade.tachiyomi.ui.browse.source.sourcesTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.i18n.MR

/** A single entry point for managing both manga and novel source ecosystems. */
@Composable
fun SourceManagementContent(onBack: () -> Unit) {
    var selectedKind by rememberSaveable { mutableStateOf(SourceKind.MANGA) }
    val switcher: @Composable () -> Unit = { SourceKindSwitcher(selectedKind) { selectedKind = it } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MslDesignTokens.screenBackground),
    ) {
        when (selectedKind) {
            SourceKind.MANGA -> MangaSourcesManagementContent(onBack = onBack, switcher = switcher)
            SourceKind.NOVEL -> NovelSourcesManagementContent(onBack = onBack, switcher = switcher)
        }
    }
}

private enum class SourceKind(val label: String) {
    MANGA("مصادر المانهوا"),
    NOVEL("مصادر الروايات"),
}

/** Segmented control that switches between the two source ecosystems. */
@Composable
private fun SourceKindSwitcher(selected: SourceKind, onSelect: (SourceKind) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MslDesignTokens.surfaceRaised)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SourceKind.entries.forEach { kind ->
            val isSelected = selected == kind
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) MslDesignTokens.accent else Color.Transparent)
                    .clickable { onSelect(kind) }
                    .semantics {
                        this.selected = isSelected
                        role = Role.Tab
                    }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = kind.label,
                    color = if (isSelected) Color(0xFF10170A) else MslDesignTokens.textSecondary,
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                )
            }
        }
    }
}

/** One compact title bar shared by the novel manager (the manga manager uses TabbedScreen's own bar). */
@Composable
private fun SourceManagementHeader(onBack: () -> Unit, subtitle: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            MslSvgIcon(MslSvgIcons.Back, "العودة", tint = MslDesignTokens.textPrimary)
        }
        Column(Modifier.weight(1f)) {
            Text("إدارة المصادر", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 1)
            if (subtitle != null) Text(subtitle, color = MslDesignTokens.textMuted, fontSize = 12.sp, maxLines = 1)
        }
    }
}

/** Reuses the app's existing manga source list and extension installer, without the migration tab. */
@Composable
private fun MangaSourcesManagementContent(onBack: () -> Unit, switcher: @Composable () -> Unit) {
    val extensionsViewModel = metroViewModel<ExtensionsViewModel>()
    val extensionsSearchQuery by extensionsViewModel.searchQuery.collectAsStateWithLifecycle()
    val tabs = listOf(BrowseTab.sourcesTab(), extensionsTab(extensionsViewModel))
    val pagerState = androidx.compose.foundation.pager.rememberPagerState { tabs.size }

    NovelTheme {
        CompositionLocalProviderRtl {
            TabbedScreen(
                titleRes = MR.strings.label_sources,
                tabs = tabs,
                state = pagerState,
                searchQuery = extensionsSearchQuery,
                onChangeSearchQuery = extensionsViewModel::search,
                navigateUp = onBack,
                titleContent = {
                    Text("إدارة المصادر", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 1)
                },
                header = switcher,
            )
        }
    }
}

/** A compact manager over the existing LNReader-compatible novel source store. */
@Composable
private fun NovelSourcesManagementContent(onBack: () -> Unit, switcher: @Composable () -> Unit) {
    NovelTheme {
        NovelSourcesManagementBody(onBack = onBack, switcher = switcher)
    }
}

@Composable
private fun NovelSourcesManagementBody(onBack: () -> Unit, switcher: @Composable () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { NovelManagerHolder.get(context) }

    var installedSources by remember { mutableStateOf(emptyList<NovelSourceRuntime>()) }
    var catalogEntries by remember { mutableStateOf(emptyList<NovelRepositoryEntry>()) }
    var loading by remember { mutableStateOf(true) }
    var catalogLoading by remember { mutableStateOf(false) }
    var catalogLanguageFilter by rememberSaveable { mutableStateOf("all") }
    var installingId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var catalogOpen by remember { mutableStateOf(false) }
    var indexDialogOpen by remember { mutableStateOf(false) }
    var sourceryDialogOpen by remember { mutableStateOf(false) }
    var sourceryExtensions by remember { mutableStateOf(emptyList<eu.kanade.tachiyomi.extension.model.Extension.Available>()) }
    var sourceryInstallingPackage by remember { mutableStateOf<String?>(null) }
    var addDialogOpen by remember { mutableStateOf(false) }
    var inputMode by rememberSaveable { mutableStateOf(NovelSourceInputMode.REPOSITORY) }
    var inputUrl by rememberSaveable {
        mutableStateOf("https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json")
    }
    var pendingRemoval by remember { mutableStateOf<NovelSourceRuntime?>(null) }

    suspend fun refreshInstalled() {
        installedSources = manager.refreshInstalledSources()
    }

    fun loadCatalog() {
        catalogLoading = true
        error = null
        scope.launch {
            val result = runCatching { manager.loadRepositories() }
            catalogEntries = result.getOrDefault(emptyList())
            error = result.exceptionOrNull()?.message
            catalogLoading = false
            catalogOpen = true
        }
    }

    fun loadIndex(choiceId: String) {
        if (choiceId == "custom") {
            indexDialogOpen = false
            addDialogOpen = true
            return
        }
        indexDialogOpen = false
        catalogLoading = true
        error = null
        scope.launch {
            val result = runCatching {
                when (choiceId) {
                    "lnreader" -> manager.loadRepository(DEFAULT_LNREADER_REPOSITORY_URL)
                    "shosetsu" -> manager.loadRepository("https://gitlab.com/shosetsuorg/extensions/-/raw/dev/")
                    "ireader" -> manager.loadRepository("https://raw.githubusercontent.com/IReaderorg/IReader-extensions/repov2/index.min.json")
                    else -> emptyList()
                }
            }
            result.onSuccess {
                catalogEntries = it
                catalogOpen = true
            }.onFailure { error = it.message ?: "تعذر تحميل الفهرس." }
            catalogLoading = false
        }
    }

    LaunchedEffect(manager) {
        loading = true
        runCatching { withContext(Dispatchers.IO) { manager.ensureLoaded() } }
            .onFailure { error = it.message ?: "تعذر تهيئة مصادر الروايات." }
        refreshInstalled()
        loading = false
    }

    var filter by rememberSaveable { mutableStateOf("") }
    val visibleSources = installedSources.filter { filter.isBlank() || it.name.contains(filter.trim(), ignoreCase = true) }
    val builtInSources = visibleSources.filter { it.isBuiltin }
    val addedSources = visibleSources.filterNot { it.isBuiltin }

    Column(modifier = Modifier.fillMaxSize().background(MslDesignTokens.screenBackground)) {
        SourceManagementHeader(onBack = onBack, subtitle = "${installedSources.size} مصدر روايات مثبت")
        switcher()

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { loadCatalog() },
                enabled = !catalogLoading,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MslDesignTokens.accentBright, contentColor = MslDesignTokens.background),
            ) {
                if (catalogLoading) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = MslDesignTokens.background, strokeWidth = 2.dp)
                } else {
                    Text("اكتشاف مصادر", fontWeight = FontWeight.Bold)
                }
            }
            OutlinedButton(
                onClick = { error = null; indexDialogOpen = true },
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MslDesignTokens.border),
            ) { Text("إضافة رابط", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold) }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        loading = true
                        runCatching { withContext(Dispatchers.IO) { manager.ensureLoaded() } }
                        refreshInstalled()
                        loading = false
                    }
                },
                enabled = !loading,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MslDesignTokens.border),
            ) { Text("تحديث", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.SemiBold) }
        }

        if (installedSources.size > 6) {
            ChatSearchField(value = filter, onChange = { filter = it.take(40) }, hint = "ابحث في المصادر المثبتة")
        }

        error?.let { message ->
            Surface(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = MslDesignTokens.danger.copy(alpha = 0.10f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    message,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    color = MslDesignTokens.danger,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        when {
            loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MslDesignTokens.accentBright)
            }
            installedSources.isEmpty() -> Column(
                Modifier.weight(1f).fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("لا توجد مصادر روايات مثبتة", color = MslDesignTokens.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.size(6.dp))
                Text("اضغط «اكتشاف مصادر» لتثبيت مصادر من المستودع.", color = MslDesignTokens.textMuted, fontSize = 13.sp)
            }
            visibleSources.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.TopCenter) {
                Text("لا نتائج مطابقة.", color = MslDesignTokens.textMuted, fontSize = 13.sp)
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (addedSources.isNotEmpty()) {
                    item(key = "header-added") { SourceSectionLabel("مصادر أضفتها", addedSources.size) }
                    items(addedSources, key = { "a-" + it.id }) { source ->
                        NovelInstalledSourceCard(source = source, onRemove = { pendingRemoval = source })
                    }
                }
                if (builtInSources.isNotEmpty()) {
                    item(key = "header-builtin") { SourceSectionLabel("مصادر مدمجة", builtInSources.size) }
                    items(builtInSources, key = { "b-" + it.id }) { source ->
                        NovelInstalledSourceCard(source = source, onRemove = { pendingRemoval = source })
                    }
                }
            }
        }
    }

    if (catalogOpen) {
        NovelSourcesCatalogDialog(
            entries = catalogEntries,
            installedSources = installedSources,
            installingId = installingId,
            languageFilter = catalogLanguageFilter,
            loading = catalogLoading,
            error = error,
            onLanguageFilter = { catalogLanguageFilter = it },
            onInstall = { entry ->
                installingId = entry.id
                error = null
                scope.launch {
                    val result = runCatching { manager.install(entry, entry.repositoryUrl) }
                    result.onFailure { error = it.message ?: "تعذر تثبيت المصدر." }
                    refreshInstalled()
                    installingId = null
                }
            },
            onRemoveSource = { sourceId ->
                val source = installedSources.firstOrNull { it.id == sourceId }
                if (source?.isBuiltin == true) {
                    error = "هذا مصدر مدمج في التطبيق ولا يمكن إزالته."
                } else {
                    scope.launch {
                        manager.uninstall(sourceId)
                        refreshInstalled()
                    }
                }
            },
            onReload = { loadCatalog() },
            onDismiss = { catalogOpen = false },
        )
    }

    if (indexDialogOpen) {
        NovelSourceIndexDialog(
            loading = catalogLoading,
            error = error,
            onSelect = { choice ->
                if (choice.id == "novelsourcery") {
                    indexDialogOpen = false
                    catalogLoading = true
                    error = null
                    scope.launch {
                        val result = runCatching { manager.activateNovelSourceryRepository().getOrThrow() }
                        result.onSuccess {
                            sourceryExtensions = manager.availableNativeNovelExtensions()
                            sourceryDialogOpen = true
                        }.onFailure { error = it.message ?: "تعذر تفعيل فهرس NovelSourcery." }
                        catalogLoading = false
                    }
                } else {
                    loadIndex(choice.id)
                }
            },
            onDismiss = { indexDialogOpen = false },
        )
    }

    if (sourceryDialogOpen) {
        NovelSourceryExtensionsDialog(
            extensions = sourceryExtensions,
            installingPackage = sourceryInstallingPackage,
            error = error,
            onInstall = { extension ->
                sourceryInstallingPackage = extension.pkgName
                error = null
                scope.launch {
                    val result = runCatching {
                        manager.installNativeNovelExtension(extension).collect { step ->
                            if (step is eu.kanade.tachiyomi.extension.model.InstallStep.Error) error = step.message
                        }
                    }
                    result.onFailure { error = it.message ?: "تعذر تثبيت امتداد NovelSourcery." }
                    refreshInstalled()
                    sourceryInstallingPackage = null
                }
            },
            onDismiss = { sourceryDialogOpen = false },
        )
    }

    if (addDialogOpen) {
        AlertDialog(
            onDismissRequest = { if (installingId == null) addDialogOpen = false },
            title = { Text("إضافة مصدر روايات", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = inputMode == NovelSourceInputMode.REPOSITORY,
                            onClick = { inputMode = NovelSourceInputMode.REPOSITORY },
                            label = { Text("مستودع") },
                        )
                        FilterChip(
                            selected = inputMode == NovelSourceInputMode.DIRECT_URL,
                            onClick = { inputMode = NovelSourceInputMode.DIRECT_URL },
                            label = { Text("رابط مباشر") },
                        )
                    }
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = {
                            Text(
                                if (inputMode == NovelSourceInputMode.REPOSITORY) {
                                    "رابط ملف plugins.min.json"
                                } else {
                                    "رابط ملف plugin.js"
                                },
                            )
                        },
                    )
                    error?.let { Text(it, color = MslDesignTokens.danger, style = MaterialTheme.typography.bodySmall) }
                    if (installingId != null) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = MslDesignTokens.accentBright)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = installingId == null && isValidSourceUrl(inputUrl),
                    onClick = {
                        installingId = "direct"
                        error = null
                        scope.launch {
                            if (inputMode == NovelSourceInputMode.REPOSITORY) {
                                val result = runCatching { manager.loadRepository(inputUrl.trim()) }
                                result.onSuccess { newlyLoaded ->
                                    catalogEntries = (catalogEntries + newlyLoaded).distinctBy { it.id to it.url }
                                    refreshInstalled()
                                    addDialogOpen = false
                                    catalogOpen = true
                                }.onFailure { error = it.message ?: "تعذر تحميل المستودع." }
                            } else {
                                val result = runCatching { manager.installFromUrl(inputUrl.trim()) }
                                result.onSuccess {
                                    refreshInstalled()
                                    addDialogOpen = false
                                }.onFailure { error = it.message ?: "تعذر تثبيت المصدر." }
                            }
                            installingId = null
                        }
                    },
                ) {
                    Text(if (inputMode == NovelSourceInputMode.REPOSITORY) "تحميل المستودع" else "تثبيت المصدر")
                }
            },
            dismissButton = {
                TextButton(onClick = { addDialogOpen = false }, enabled = installingId == null) { Text("إلغاء") }
            },
        )
    }

    pendingRemoval?.let { source ->
        val isBuiltIn = source.isBuiltin
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("إزالة مصدر الروايات؟") },
            text = {
                Text(
                    if (isBuiltIn) "هذا المصدر مدمج في التطبيق ولا يمكن إزالته."
                    else "سيتم إزالة ${source.name} من قائمة المصادر المثبتة.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!isBuiltIn) {
                            scope.launch {
                                manager.uninstall(source.id)
                                refreshInstalled()
                            }
                        }
                        pendingRemoval = null
                    },
                    enabled = !isBuiltIn,
                ) { Text("إزالة", color = MslDesignTokens.danger) }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun SourceSectionLabel(text: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = MslDesignTokens.textMuted, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text("$count", color = MslDesignTokens.accentBright, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun NovelInstalledSourceCard(
    source: NovelSourceRuntime,
    onRemove: () -> Unit,
) {
    val builtIn = source.isBuiltin
    Surface(
        color = MslDesignTokens.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MslDesignTokens.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!source.iconUrl.isNullOrBlank()) {
                AsyncImage(
                    model = source.iconUrl,
                    contentDescription = "أيقونة ${source.name}",
                    modifier = Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)),
                )
            } else {
                Box(
                    modifier = Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(MslDesignTokens.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(source.name.take(1), color = MslDesignTokens.accentBright, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    source.name,
                    color = MslDesignTokens.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    source.lang?.takeIf { it.isNotBlank() }?.let { SourceChip(it.uppercase()) }
                    source.version?.takeIf { it.isNotBlank() }?.let { SourceChip("v$it") }
                    if (source.site.isNotBlank()) {
                        Text(
                            source.site.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                            color = MslDesignTokens.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }
            if (builtIn) {
                Text(
                    "مدمج",
                    color = MslDesignTokens.success,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    modifier = Modifier.background(MslDesignTokens.success.copy(alpha = 0.14f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            } else {
                TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("إزالة", color = MslDesignTokens.danger, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SourceChip(text: String) {
    Text(
        text,
        color = MslDesignTokens.textSecondary,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier.background(MslDesignTokens.surfaceHighest, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

private enum class NovelSourceInputMode { REPOSITORY, DIRECT_URL }

private const val DEFAULT_LNREADER_REPOSITORY_URL =
    "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json"

private fun isValidSourceUrl(value: String): Boolean = runCatching {
    val uri = java.net.URI(value.trim())
    uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()
}.getOrDefault(false)

/** Provides RTL for the existing browse components when hosted inside the shared source screen. */
@Composable
private fun CompositionLocalProviderRtl(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl,
        content = content,
    )
}
