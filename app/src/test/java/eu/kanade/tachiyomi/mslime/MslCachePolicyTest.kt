package eu.kanade.tachiyomi.mslime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MslCachePolicyTest {

    @Test
    fun `lists profiles and details are cached`() {
        assertNotNull(MslCache.readPolicy("GET", "/rest/v1/community_novels?select=*&id=eq.1", null))
        assertNotNull(MslCache.readPolicy("GET", "/rest/v1/user_favorites?select=*", null))
        assertNotNull(MslCache.readPolicy("POST", "/rest/v1/rpc/get_reader_competition", "{}"))
        assertNotNull(MslCache.readPolicy("POST", "/rest/v1/rpc/community_manhwa_details", "{\"p_id\":\"x\"}"))
    }

    @Test
    fun `wallet chat notifications and writes are never cached`() {
        assertNull(MslCache.readPolicy("POST", "/rest/v1/rpc/unlock_chapters", "{}"))
        assertNull(MslCache.readPolicy("POST", "/rest/v1/rpc/begin_ad_reward", "{}"))
        assertNull(MslCache.readPolicy("POST", "/rest/v1/rpc/list_messages", "{}"))
        assertNull(MslCache.readPolicy("GET", "/rest/v1/community_notifications?select=*", null))
        assertNull(MslCache.readPolicy("GET", "/rest/v1/coin_transactions?select=*", null))
        assertNull(MslCache.readPolicy("PATCH", "/rest/v1/user_profiles?id=eq.1", "{}"))
        assertNull(MslCache.readPolicy("POST", "/auth/v1/token?grant_type=refresh_token", "{}"))
    }

    @Test
    fun `profile data has a long lifetime`() {
        assertEquals(30 * 60_000L, MslCache.readPolicy("POST", "/rest/v1/rpc/get_public_profile_v2", "{}")!!.ttlMs)
    }
}
