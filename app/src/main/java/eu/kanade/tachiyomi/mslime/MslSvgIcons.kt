package eu.kanade.tachiyomi.mslime

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward
import mihon.icons.materialsymbols.automirroredrounded.ChromeReaderMode
import mihon.icons.materialsymbols.automirroredrounded.OpenInNew
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.AttachMoney
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.ExpandMore
import mihon.icons.materialsymbols.rounded.Favorite
import mihon.icons.materialsymbols.rounded.Flag
import mihon.icons.materialsymbols.rounded.Fullscreen
import mihon.icons.materialsymbols.rounded.LocalLibrary
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.Notifications
import mihon.icons.materialsymbols.rounded.Schedule
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.rounded.Settings
import mihon.icons.materialsymbols.rounded.ShoppingCart
import mihon.icons.materialsymbols.rounded.Star
import mihon.icons.materialsymbols.rounded.StarOutline
import mihon.icons.materialsymbols.rounded.TravelExplore
import mihon.icons.materialsymbols.rounded.VerifiedUser
import mihon.icons.materialsymbols.rounded.Visibility
import mihon.icons.materialsymbols.rounded.Warning
import mihon.icons.materialsymbols.roundedfilled.CheckCircle

/** Semantic icon aliases backed by the app's rounded SVG source pack. */
object MslSvgIcons {
    val Back = MaterialSymbols.AutoMirroredRounded.ArrowBack
    val Forward = MaterialSymbols.AutoMirroredRounded.ArrowForward
    val ExternalLink = MaterialSymbols.AutoMirroredRounded.OpenInNew
    val Search = MaterialSymbols.Rounded.Search
    val Add = MaterialSymbols.Rounded.Add
    val Close = MaterialSymbols.Rounded.Close
    val More = MaterialSymbols.Rounded.MoreVert
    val Edit = MaterialSymbols.Rounded.Edit
    val Notifications = MaterialSymbols.Rounded.Notifications
    val Fullscreen = MaterialSymbols.Rounded.Fullscreen
    val Flag = MaterialSymbols.Rounded.Flag
    val Favorite = MaterialSymbols.Rounded.Favorite
    val Star = MaterialSymbols.Rounded.Star
    val StarOutline = MaterialSymbols.Rounded.StarOutline
    val Visibility = MaterialSymbols.Rounded.Visibility
    val ExpandMore = MaterialSymbols.Rounded.ExpandMore
    val Library = MaterialSymbols.Rounded.LocalLibrary
    val Chapters = MaterialSymbols.AutoMirroredRounded.ChromeReaderMode
    val Collections = MaterialSymbols.Rounded.CollectionsBookmark
    val Coin = MaterialSymbols.Rounded.AttachMoney
    val ShoppingCart = MaterialSymbols.Rounded.ShoppingCart
    val Download = MaterialSymbols.Rounded.Download
    val Downloaded = MaterialSymbols.RoundedFilled.CheckCircle
    val Schedule = MaterialSymbols.Rounded.Schedule
    val Warning = MaterialSymbols.Rounded.Warning
    val Achievements = MaterialSymbols.Rounded.VerifiedUser
    val Explore = MaterialSymbols.Rounded.TravelExplore
    val Settings = MaterialSymbols.Rounded.Settings
}

/** Draws an SVG-derived Material Symbol with consistent sizing and tint behavior. */
@Composable
fun MslSvgIcon(
    icon: ImageVector,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint,
    )
}
