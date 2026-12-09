package eu.kanade.tachiyomi.mslime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MslBestReadersFramesTest {
    private fun brief(userId: String, frame: String?) = ChatBrief(
        userId = userId,
        name = "قارئ تجريبي",
        avatar = null,
        level = 1,
        rank = "F",
        frame = frame,
        lastSeen = null,
    )

    @Test
    fun returnsEquippedStoreFrameForMatchingLeaderboardUser() {
        assertEquals("frame_galaxy", bestReaderEquippedFrameId("reader-1", brief("reader-1", "frame_galaxy")))
    }

    @Test
    fun returnsNullWhenReaderHasNoEquippedFrame() {
        assertNull(bestReaderEquippedFrameId("reader-1", brief("reader-1", null)))
    }

    @Test
    fun returnsNullWhenUserBriefIsUnavailable() {
        assertNull(bestReaderEquippedFrameId("reader-1", null))
    }

    @Test
    fun doesNotApplyAnotherUsersCachedFrame() {
        assertNull(bestReaderEquippedFrameId("reader-1", brief("reader-2", "frame_fire")))
    }

    @Test
    fun ignoresBlankUserIdsAndBlankFrameIds() {
        assertNull(bestReaderEquippedFrameId("  ", brief("reader-1", "frame_fire")))
        assertNull(bestReaderEquippedFrameId("reader-1", brief("reader-1", "  ")))
    }
}
