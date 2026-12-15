package eu.kanade.tachiyomi.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.util.Tab
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Download

data object DownloadedMangaTab : Tab {
    override val options: TabOptions
        @Composable get() = TabOptions(
            index = 15u,
            title = "المانهوا المنزلة",
            icon = rememberVectorPainter(MaterialSymbols.Rounded.Download),
        )

    @Composable
    override fun Content() {
        DownloadedMangaGridContent()
    }
}
