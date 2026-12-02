package im.majo.mikufans.feats.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class OriginalCopyGuardTest {
    @Test
    fun `nested guards retain permission until the outer call ends`() {
        assertFalse(OriginalCopyGuard.isAllowed())
        OriginalCopyGuard.allow {
            assertTrue(OriginalCopyGuard.isAllowed())
            OriginalCopyGuard.allow { assertTrue(OriginalCopyGuard.isAllowed()) }
            assertTrue(OriginalCopyGuard.isAllowed())
        }
        assertFalse(OriginalCopyGuard.isAllowed())
    }

    @Test
    fun `permission is cleared after failure and is local to the calling thread`() {
        val otherThreadAllowed = AtomicBoolean(true)
        runCatching {
            OriginalCopyGuard.allow {
                val thread = Thread { otherThreadAllowed.set(OriginalCopyGuard.isAllowed()) }
                thread.start()
                thread.join()
                throw IllegalStateException("expected")
            }
        }
        assertFalse(otherThreadAllowed.get())
        assertFalse(OriginalCopyGuard.isAllowed())
    }

    @Test
    fun `dynamic link scope is nested and distinct from ordinary original copies`() {
        assertFalse(OriginalCopyGuard.isDynamicLink())
        OriginalCopyGuard.allow {
            assertTrue(OriginalCopyGuard.isAllowed())
            assertFalse(OriginalCopyGuard.isDynamicLink())
            OriginalCopyGuard.preserveDynamicLink {
                assertTrue(OriginalCopyGuard.isAllowed())
                assertTrue(OriginalCopyGuard.isDynamicLink())
                OriginalCopyGuard.preserveDynamicLink {
                    assertTrue(OriginalCopyGuard.isAllowed())
                    assertTrue(OriginalCopyGuard.isDynamicLink())
                }
                assertTrue(OriginalCopyGuard.isDynamicLink())
            }
            assertTrue(OriginalCopyGuard.isAllowed())
            assertFalse(OriginalCopyGuard.isDynamicLink())
        }
        assertFalse(OriginalCopyGuard.isAllowed())
        assertFalse(OriginalCopyGuard.isDynamicLink())
    }

    @Test
    fun `dynamic link scope is thread local and cleared after failure`() {
        val allowedOnOtherThread = AtomicBoolean(true)
        val dynamicOnOtherThread = AtomicBoolean(true)
        runCatching {
            OriginalCopyGuard.preserveDynamicLink {
                val thread = Thread {
                    allowedOnOtherThread.set(OriginalCopyGuard.isAllowed())
                    dynamicOnOtherThread.set(OriginalCopyGuard.isDynamicLink())
                }
                thread.start()
                thread.join()
                throw IllegalStateException("expected")
            }
        }
        assertFalse(allowedOnOtherThread.get())
        assertFalse(dynamicOnOtherThread.get())
        assertFalse(OriginalCopyGuard.isAllowed())
        assertFalse(OriginalCopyGuard.isDynamicLink())
    }
}
