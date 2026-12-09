package eu.kanade.tachiyomi.novel

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NovelBundledPluginRefreshTest {

    @Test
    fun refreshesChangedBundledPluginCode() {
        assertTrue(
            shouldRefreshBundledPlugin(
                installedUrl = "builtin://cenele",
                bundledUrl = "builtin://cenele",
                installedCode = "old plugin source",
                bundledCode = "updated plugin source",
            ),
        )
    }

    @Test
    fun leavesAnExternalPluginWithTheSameIdUntouched() {
        assertFalse(
            shouldRefreshBundledPlugin(
                installedUrl = "https://example.test/user-plugin.js",
                bundledUrl = "builtin://cenele",
                installedCode = "user-owned plugin source",
                bundledCode = "updated plugin source",
            ),
        )
    }

    @Test
    fun doesNotRewriteUnchangedBundledPluginCode() {
        assertFalse(
            shouldRefreshBundledPlugin(
                installedUrl = "builtin://cenele",
                bundledUrl = "builtin://cenele",
                installedCode = "same plugin source",
                bundledCode = "same plugin source",
            ),
        )
    }

    @Test
    fun ceneleCanRefreshAsAReenabledBundledSource() {
        assertTrue(
            shouldRefreshBundledPlugin(
                installedUrl = "builtin://cenele",
                bundledUrl = "builtin://cenele",
                installedCode = "retired bundled code",
                bundledCode = "reenabled bundled code",
            ),
        )
    }
}
