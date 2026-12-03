package eu.kanade.tachiyomi.ui.home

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import eu.kanade.tachiyomi.mslime.MslDesignTokens
import eu.kanade.tachiyomi.mslime.MslPageIntro
import eu.kanade.tachiyomi.novel.NovelManagerHolder
import eu.kanade.tachiyomi.novel.NovelRepositoryEntry
import eu.kanade.tachiyomi.novel.NovelSourceRuntime
import eu.kanade.tachiyomi.novel.NovelSourcesCatalogDialog
import eu.kanade.tachiyomi.novel.NovelTheme
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsViewModel
import eu.kanade.tachiyomi.ui.browse.extension.extensionsTab
import eu.kanade.tachiyomi.ui.browse.source.sourcesTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import tachiyomi.i18n.MR

/** A single entry point for managing both manga and novel source ecosystems. */
@Composable
fun SourceManagementContent(onBack: () -> Unit) {
    var selectedKind by rememberSaveable { mutableStateOf(SourceKind.MANGA) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MslDesignTokens.background),
    ) {
        Surface(color = MslDesignTokens.background, tonalElevation = 0.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        MaterialSymbols.AutoMirroredRounded.ArrowBack,
                        contentDescription = "العودة إلى الرئيسية",
                        tint = MslDesignTokens.textPrimary,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    "مصادر المحتوى",
                    color = MslDesignTokens.textSecondary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
            }
        }

        MslPageIntro(
            eyebrow = "إدارة المحتوى",
            title = "إدارة المصادر",
            subtitle = "تحكم في مصادر المانهوا والروايات بشكل مستقل.",
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MslDesignTokens.surfaceRaised)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SourceKind.entries.forEach { kind ->
                val selected = selectedKind == kind
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) MslDesignTokens.accent else Color.Transparent)
                        .clickable { selectedKind = kind }
                        .semantics {
                            this.selected = selected
                            role = Role.Tab
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = kind.label,
                        color = if (selected) Color(0xFF10170A) else MslDesignTokens.textSecondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (selectedKind) {
                SourceKind.MANGA -> MangaSourcesManagementContent()
                SourceKind.NOVEL -> NovelSourcesManagementContent()
            }
        }
    }
}

private enum class SourceKind(val label: String) {
    MANGA("مصادر المانهوا"),
    NOVEL("مصادر الروايات"),
}

/** Reuses the app's existing manga source list and extension installer, without the migration tab. */
@Composable
private fun MangaSourcesManagementContent() {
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
            )
        }
    }
}

/** A compact manager over the existing LNReader-compatible novel source store. */
@Composable
private fun NovelSourcesManagementContent() {
    NovelTheme {
        NovelSourcesManagementBody()
    }
}

@Composable
private fun NovelSourcesManagementBody() {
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
    var addDialogOpen by remember { mutableStateOf(false) }
    var inputMode by rememberSaveable { mutableStateOf(NovelSourceInputMode.REPOSITORY) }
    var inputUrl by rememberSaveable {
        mutableStateOf("https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json")
    }
    var pendingRemoval by remember { mutableStateOf<NovelSourceRuntime?>(null) }

    fun refreshInstalled() {
        installedSources = manager.installed()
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

    LaunchedEffect(manager) {
        loading = true
        runCatching { withContext(Dispatchers.IO) { manager.ensureLoaded() } }
            .onFailure { error = it.message ?: "تعذر تهيئة مصادر الروايات." }
        refreshInstalled()
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NovelColorsForManager.background)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("المصادر المثبتة", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                Text(
                    "${installedSources.size} مصدرًا متاحًا للروايات",
                    color = NovelColorsForManager.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(
                onClick = {
                    scope.launch {
                        loading = true
                        runCatching { withContext(Dispatchers.IO) { manager.ensureLoaded() } }
                        refreshInstalled()
                        loading = false
                    }
                },
                enabled = !loading,
            ) { Text("تحديث القائمة") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { loadCatalog() },
                enabled = !catalogLoading,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = NovelColorsForManager.accent),
            ) {
                if (catalogLoading) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text("اكتشاف مصادر")
                }
            }
            OutlinedButton(
                onClick = { error = null; addDialogOpen = true },
                modifier = Modifier.heightIn(min = 48.dp),
                shape = CircleShape,
            ) { Text("إضافة رابط") }
        }

        error?.let { message ->
            Surface(
                color = NovelColorsForManager.error.copy(alpha = 0.08f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    message,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    color = NovelColorsForManager.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        when {
            loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NovelColorsForManager.accent)
            }
            installedSources.isEmpty() -> Column(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("لا توجد مصادر روايات مثبتة حاليًا.", color = NovelColorsForManager.textSecondary)
                TextButton(onClick = { loadCatalog() }) { Text("اكتشاف المصادر") }
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(installedSources, key = { it.id }) { source ->
                    NovelInstalledSourceCard(
                        source = source,
                        onRemove = { pendingRemoval = source },
                    )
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
                if (source?.installed?.pluginUrl?.startsWith("builtin://") == true) {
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
                    error?.let { Text(it, color = NovelColorsForManager.error, style = MaterialTheme.typography.bodySmall) }
                    if (installingId != null) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = NovelColorsForManager.accent)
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
        val isBuiltIn = source.installed.pluginUrl.startsWith("builtin://")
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
                ) { Text("إزالة", color = NovelColorsForManager.error) }
            },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun NovelInstalledSourceCard(
    source: NovelSourceRuntime,
    onRemove: () -> Unit,
) {
    val builtIn = source.installed.pluginUrl.startsWith("builtin://")
    Card(
        colors = CardDefaults.cardColors(containerColor = NovelColorsForManager.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!source.iconUrl.isNullOrBlank()) {
                AsyncImage(
                    model = source.iconUrl,
                    contentDescription = "أيقونة ${source.name}",
                    modifier = Modifier.size(44.dp).clip(CircleShape),
                )
            } else {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    color = NovelColorsForManager.accent.copy(alpha = 0.10f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(source.name.take(1), color = NovelColorsForManager.accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(source.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(source.lang, source.site.takeIf { it.isNotBlank() }, source.installed.metadata.version)
                        .joinToString(" • "),
                    color = NovelColorsForManager.textSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (builtIn) {
                Text("مدمج", color = NovelColorsForManager.success, style = MaterialTheme.typography.labelMedium)
            } else {
                TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("إزالة", color = NovelColorsForManager.error)
                }
            }
        }
    }
}

private enum class NovelSourceInputMode { REPOSITORY, DIRECT_URL }

private fun isValidSourceUrl(value: String): Boolean = runCatching {
    val uri = java.net.URI(value.trim())
    uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()
}.getOrDefault(false)

/** Keeps the manager palette aligned with the existing novel section theme. */
private object NovelColorsForManager {
    // Match the dark graphite + lime palette used by the rest of the app and NovelTheme.
    val background = Color(0xFF0A0F12)
    val surface = Color(0xFF172229)
    val textSecondary = Color(0xFFBEC9C0)
    val accent = Color(0xFFB9E653)
    val success = Color(0xFF52AD78)
    val error = Color(0xFFE16B72)
}

/** Provides RTL for the existing browse components when hosted inside the shared source screen. */
@Composable
private fun CompositionLocalProviderRtl(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl,
        content = content,
    )
}
