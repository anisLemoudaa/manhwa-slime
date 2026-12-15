package eu.kanade.tachiyomi.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.mslime.DownloadedCommunityManhwaContent
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Download

data object DownloadedCommunityManhwaTab : Tab {
    override val options: TabOptions
        @Composable get() = TabOptions(
            index = 17u,
            title = "مانهوا المجتمع المنزلة",
            icon = rememberVectorPainter(MaterialSymbols.Rounded.Download),
        )

    @Composable
    override fun Content() {
        DownloadedCommunityManhwaContent()
    }
}
