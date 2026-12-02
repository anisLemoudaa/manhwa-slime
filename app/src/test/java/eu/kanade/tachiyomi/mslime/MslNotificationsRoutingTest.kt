package eu.kanade.tachiyomi.mslime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MslNotificationsRoutingTest {
    private fun item(
        source: MslNotificationItem.Source,
        type: String,
        actorId: String? = null,
    ) = MslNotificationItem(
        id = "notification-1",
        source = source,
        type = type,
        title = "عنوان الإشعار",
        body = "محتوى الإشعار",
        createdAt = "2026-12-02T10:00:00Z",
        isRead = false,
        actorId = actorId,
    )

    @Test
    fun followCommunityNotificationOpensItsActorProfile() {
        assertEquals(
            "user-123",
            notificationUserTarget(
                item(MslNotificationItem.Source.COMMUNITY, "follow", "user-123"),
            ),
        )
    }

    @Test
    fun followWithoutActorDoesNotCreateAnInvalidRoute() {
        assertNull(notificationUserTarget(item(MslNotificationItem.Source.COMMUNITY, "follow")))
        assertNull(notificationUserTarget(item(MslNotificationItem.Source.COMMUNITY, "follow", " ")))
        assertNull(notificationUserTarget(item(MslNotificationItem.Source.COMMUNITY, "follow", "null")))
    }

    @Test
    fun nonFollowNotificationsDoNotOpenAnUnrelatedProfile() {
        assertNull(
            notificationUserTarget(
                item(MslNotificationItem.Source.COMMUNITY, "comment", "user-123"),
            ),
        )
        assertNull(
            notificationUserTarget(
                item(MslNotificationItem.Source.SYSTEM, "follow", "user-123"),
            ),
        )
    }
}
