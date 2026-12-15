package eu.kanade.tachiyomi.mslime

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * سحب للأسفل لتحديث الشاشة يدويًا. هذا هو الوقت الوحيد الذي تُهمَل فيه نسخة الكاش وتُجلب البيانات من جديد؛
 * تبديل الصفحات وحده لا يعيد التحميل.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MslPullRefresh(
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            MslCache.invalidateAll()
            onRefresh()
            scope.launch {
                delay(800)
                refreshing = false
            }
        },
        modifier = modifier,
        content = content,
    )
}
