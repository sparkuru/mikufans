package im.majo.mikufans.feats.hook

import android.view.ViewGroup
import com.bilibili.ship.theseus.ugc.ad.DetailAdService as UgcDetailAdService
import com.mall.videodetail.vd.ugc.ad.DetailAdService as MallDetailAdService
import java.lang.reflect.Method
import nb.c
import nb.d
import nb.e
import nb.i
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDetailBannerAdUnderPlayer3204Test {
    private val loader = javaClass.classLoader!!
    private val target = requireNotNull(VideoDetailBannerAdUnderPlayer3204.resolve(loader))
    private val params = arrayOf(
        ViewGroup::class.java, List::class.java, c::class.java, d::class.java, List::class.java, List::class.java,
    )

    @Test
    fun resolvesOnlyTheExactOrdinaryBannerMethod() {
        val owner = e::class.java
        fun matches(method: Method, declaredOwner: Class<*>) =
            VideoDetailBannerAdUnderPlayer3204.isBannerMethod(method, declaredOwner, c::class.java, d::class.java, i::class.java)

        assertEquals(owner.getDeclaredMethod("a", *params), target.method)
        assertTrue(matches(target.method, owner))
        assertFalse(matches(target.method, WrongReturn::class.java))
        assertFalse(matches(owner.getDeclaredMethod("b", *params), owner))
        val otherParams = arrayOf(ViewGroup::class.java, Any::class.java, c::class.java, d::class.java)
        assertFalse(matches(owner.getDeclaredMethod("c", *otherParams), owner))
        assertFalse(matches(owner.getDeclaredMethod("d", *otherParams), owner))
        assertFalse(matches(WrongReturn::class.java.getDeclaredMethod("a", *params), WrongReturn::class.java))
        val wrongBridgeParams = params.clone().apply { this[2] = Any::class.java }
        assertFalse(matches(WrongBridge::class.java.getDeclaredMethod("a", *wrongBridgeParams), WrongBridge::class.java))
        val static = VideoDetailBannerAdStaticFixture::class.java.getDeclaredMethod("a", *params)
        assertFalse(matches(static, VideoDetailBannerAdStaticFixture::class.java))
    }

    @Test
    fun suppressesOnlyTheExactUgcBridgeAndPreservesMall() {
        assertTrue(target.shouldSuppress(UgcDetailAdService()))
        assertFalse(target.shouldSuppress(MallDetailAdService()))
        assertFalse(target.shouldSuppress(OtherBridge()))
        assertFalse(target.shouldSuppress(DerivedUgcBridge()))
        assertFalse(target.shouldSuppress(Any()))
        assertFalse(target.shouldSuppress(null))
    }

    @Test
    fun rejectsSameNamedClassFromAnotherClassLoader() {
        val ugcClass = UgcDetailAdService::class.java
        val classFile = ugcClass.name.replace('.', '/') + ".class"
        val bytes = requireNotNull(loader.getResourceAsStream(classFile)).use { it.readBytes() }
        val differentLoader = object : ClassLoader(loader) {
            fun defineCopy(): Class<*> = defineClass(ugcClass.name, bytes, 0, bytes.size)
        }
        val copy = differentLoader.defineCopy().getDeclaredConstructor().newInstance()
        assertEquals(ugcClass.name, copy.javaClass.name)
        assertNotSame(ugcClass, copy.javaClass)
        assertFalse(target.shouldSuppress(copy))
    }

    @Test
    fun missingBridgeOrUgcClassLeavesTheHookUnavailable() {
        for (missing in listOf("nb.e", "nb.c", "nb.d", "nb.i", UgcDetailAdService::class.java.name)) {
            val withoutTarget = object : ClassLoader(loader) {
                override fun loadClass(name: String): Class<*> {
                    if (name == missing) throw ClassNotFoundException(name)
                    return super.loadClass(name)
                }
            }
            assertNull(VideoDetailBannerAdUnderPlayer3204.resolve(withoutTarget))
        }
    }

    private class OtherBridge : c
    private class DerivedUgcBridge : UgcDetailAdService()

    @Suppress("UNUSED_PARAMETER")
    private class WrongReturn {
        fun a(parent: ViewGroup?, old: List<*>?, bridge: c?, config: d?, new: List<*>?, state: List<*>?): String? = null
    }

    @Suppress("UNUSED_PARAMETER")
    private class WrongBridge {
        fun a(parent: ViewGroup?, old: List<*>?, bridge: Any?, config: d?, new: List<*>?, state: List<*>?): i? = null
    }
}
