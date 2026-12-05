package eu.kanade.tachiyomi.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.mslime.CommunityManhwaScreen
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.TravelExplore

data object CommunityManhwaTab : Tab {
    override val options: TabOptions
        @Composable get() = TabOptions(
            index = 11u,
            title = "مانهوا المجتمع",
            icon = rememberVectorPainter(MaterialSymbols.Rounded.TravelExplore),
        )

    @Composable override fun Content() { CommunityManhwaScreen() }
}
