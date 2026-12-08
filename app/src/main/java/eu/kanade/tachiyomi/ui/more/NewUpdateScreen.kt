package eu.kanade.tachiyomi.ui.more

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.more.NewUpdateScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.openInBrowser

/** Official page where the latest build is published. */
private const val OFFICIAL_DOWNLOAD_PAGE = "https://manhwa-slime.pages.dev/"

class NewUpdateScreen(
    private val versionName: String,
    private val changelogInfo: String,
    private val releaseLink: String,
    private val downloadLink: String,
    private val mandatory: Boolean = false,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current

        // A mandatory update cannot be left with the back button.
        BackHandler(enabled = mandatory) {}

        NewUpdateScreen(
            versionName = versionName,
            changelogInfo = changelogInfo,
            mandatory = mandatory,
            onUpdate = { context.openInBrowser(OFFICIAL_DOWNLOAD_PAGE) },
            onLater = navigator::pop,
        )
    }
}
