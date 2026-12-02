package im.majo.mikufans.feats.hook

import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaidEmoticonCompatibilityTest {
    @Test
    fun `only the confirmed host version is supported`() {
        assertTrue(isSupportedPaidEmoticonVersion("3.20.4", 8_230_800L))
        assertFalse(isSupportedPaidEmoticonVersion("3.20.3", 8_230_800L))
        assertFalse(isSupportedPaidEmoticonVersion("3.20.4", 8_230_801L))
        assertFalse(isSupportedPaidEmoticonVersion(null, 8_230_800L))
    }

    @Test
    fun `only the intended secure panel request matches`() {
        assertTrue(isPaidEmoticonPanelRequest("https://api.bilibili.com/x/emote/user/panel?business=reply", "GET"))
        assertTrue(isPaidEmoticonPanelRequest("https://API.BILIBILI.COM:443/x/emote/user/panel", "get"))
        listOf(
            "http://api.bilibili.com/x/emote/user/panel",
            "https://api.bilibili.com:8443/x/emote/user/panel",
            "https://api.bilibili.com.evil.example/x/emote/user/panel",
            "https://other.example/x/emote/user/panel",
            "https://user@api.bilibili.com/x/emote/user/panel",
            "https://api.bilibili.com/x/emote/user/panel/extra",
            "https://api.bilibili.com/x/emote/user/%70anel",
            "https://api.bilibili.com/x/emote/user/panel#fragment",
            "not a valid URL",
        ).forEach { assertFalse(isPaidEmoticonPanelRequest(it, "GET")) }
        assertFalse(isPaidEmoticonPanelRequest("https://api.bilibili.com/x/emote/user/panel", "POST"))
        assertFalse(isPaidEmoticonPanelRequest(null, "GET"))
    }

    @Test
    fun `rewrites only client identity for a signed-in request`() {
        val parameters = hashMapOf(
            "mobi_app" to "international",
            "appkey" to "old-app-key",
            "access_key" to "test-access-token",
            "build" to "original-build",
            "channel" to "original-channel",
        )
        assertTrue(applyPaidEmoticonIdentity(parameters, "compatible-app-key"))
        assertEquals("android", parameters["mobi_app"])
        assertEquals("compatible-app-key", parameters["appkey"])
        assertEquals("test-access-token", parameters["access_key"])
        assertEquals("original-build", parameters["build"])
        assertEquals("original-channel", parameters["channel"])
    }

    @Test
    fun `missing identity or unsupported map preserves original parameters`() {
        val original = hashMapOf("mobi_app" to "international", "appkey" to "old-app-key")
        assertFalse(applyPaidEmoticonIdentity(original, "compatible-app-key"))
        assertEquals(hashMapOf("mobi_app" to "international", "appkey" to "old-app-key"), original)

        original["access_key"] = "test-access-token"
        val before = HashMap(original)
        assertFalse(applyPaidEmoticonIdentity(original, null))
        assertFalse(applyPaidEmoticonIdentity(original, " "))
        assertEquals(before, original)

        val unsupported = linkedMapOf("mobi_app" to "international", "appkey" to "old-app-key", "access_key" to "test")
        assertFalse(applyPaidEmoticonIdentity(unsupported, "compatible-app-key"))
        assertEquals("international", unsupported["mobi_app"])
    }

    @Test
    fun `blank existing identity or access key leaves parameters unchanged`() {
        listOf("mobi_app", "appkey", "access_key").forEach { blankKey ->
            val values = hashMapOf(
                "mobi_app" to "international",
                "appkey" to "old-app-key",
                "access_key" to "test-access-token",
            )
            values[blankKey] = " "
            val original = HashMap(values)
            assertFalse(applyPaidEmoticonIdentity(values, "compatible-app-key"))
            assertEquals(original, values)
        }
    }

    @Test
    fun `nested unrelated requests mask and restore the target scope`() {
        val scope = PaidEmoticonRequestScope()
        assertFalse(scope.isActive())
        scope.withValue(true) {
            assertTrue(scope.isActive())
            scope.withValue(false) {
                assertFalse(scope.isActive())
                scope.withValue(true) { assertTrue(scope.isActive()) }
                assertFalse(scope.isActive())
            }
            assertTrue(scope.isActive())
        }
        assertFalse(scope.isActive())
    }

    @Test
    fun `scope is restored after failure and isolated between threads`() {
        val scope = PaidEmoticonRequestScope()
        val otherThread = AtomicReference<Boolean>()
        scope.withValue(true) {
            val worker = Thread { otherThread.set(scope.isActive()) }
            worker.start()
            worker.join(2000)
            assertFalse(worker.isAlive)
            assertEquals(false, otherThread.get())
            runCatching { scope.withValue(false) { error("test failure") } }
            assertTrue(scope.isActive())
        }
        assertFalse(scope.isActive())
    }
}
