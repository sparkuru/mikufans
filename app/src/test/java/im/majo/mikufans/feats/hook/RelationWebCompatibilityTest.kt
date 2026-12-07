package im.majo.mikufans.feats.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelationWebCompatibilityTest {
    @Test
    fun `only the confirmed host version and main process are supported`() {
        assertTrue(isSupportedRelationHost(RELATION_HOST_PACKAGE, RELATION_HOST_PACKAGE, "3.20.4", 8_230_800L))
        assertFalse(isSupportedRelationHost("com.example", RELATION_HOST_PACKAGE, "3.20.4", 8_230_800L))
        assertFalse(isSupportedRelationHost(RELATION_HOST_PACKAGE, "$RELATION_HOST_PACKAGE:web", "3.20.4", 8_230_800L))
        assertFalse(isSupportedRelationHost(RELATION_HOST_PACKAGE, "", "3.20.4", 8_230_800L))
        assertFalse(isSupportedRelationHost(RELATION_HOST_PACKAGE, RELATION_HOST_PACKAGE, "3.20.3", 8_230_800L))
        assertFalse(isSupportedRelationHost(RELATION_HOST_PACKAGE, RELATION_HOST_PACKAGE, "3.20.4", 8_230_801L))
        assertFalse(isSupportedRelationHost(RELATION_HOST_PACKAGE, RELATION_HOST_PACKAGE, null, 8_230_800L))
    }

    @Test
    fun `only the confirmed relation page and original component match`() {
        val urls = listOf(
            "https://space.bilibili.com/h5/follow?mid=fixture&type=fans&newfans=0",
            "https://SPACE.BILIBILI.COM:443/h5/follow?type=follow#section",
        )
        urls.forEach { assertTrue(isRelationWebIntent(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY, it)) }
        assertFalse(isRelationWebIntent("com.example", RELATION_WEB_ACTIVITY, urls[0]))
        assertFalse(isRelationWebIntent(RELATION_HOST_PACKAGE, RELATION_MAIN_WEB_ACTIVITY, urls[0]))
        assertFalse(isRelationWebIntent(null, RELATION_WEB_ACTIVITY, urls[0]))
        assertFalse(isRelationWebIntent(RELATION_HOST_PACKAGE, null, urls[0]))
        assertFalse(isRelationWebIntent(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY, null))

        listOf(
            "http://space.bilibili.com/h5/follow",
            "https://www.bilibili.com/h5/follow",
            "https://space.bilibili.com.example/h5/follow",
            "https://user@space.bilibili.com/h5/follow",
            "https://space.bilibili.com:8443/h5/follow",
            "https://space.bilibili.com/h5/follow/extra",
            "https://space.bilibili.com/h5/%66ollow",
            "https://space.bilibili.com/other?next=/h5/follow",
            "not a URL",
        ).forEach { assertFalse(isRelationWebIntent(RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY, it)) }
    }

    @Test
    fun `layout correction only targets the main process relation activity`() {
        val url = "https://space.bilibili.com/h5/follow?type=fans"
        assertTrue(isRelationMainActivity(RELATION_MAIN_WEB_ACTIVITY, RELATION_HOST_PACKAGE, RELATION_MAIN_WEB_ACTIVITY, url))
        assertFalse(isRelationMainActivity(RELATION_WEB_ACTIVITY, RELATION_HOST_PACKAGE, RELATION_MAIN_WEB_ACTIVITY, url))
        assertFalse(isRelationMainActivity(RELATION_MAIN_WEB_ACTIVITY, "com.example", RELATION_MAIN_WEB_ACTIVITY, url))
        assertFalse(isRelationMainActivity(RELATION_MAIN_WEB_ACTIVITY, RELATION_HOST_PACKAGE, RELATION_WEB_ACTIVITY, url))
        assertFalse(isRelationMainActivity(RELATION_MAIN_WEB_ACTIVITY, RELATION_HOST_PACKAGE, RELATION_MAIN_WEB_ACTIVITY, null))
        assertFalse(isRelationPageUrl("https://space.bilibili.com/other"))
    }
}
