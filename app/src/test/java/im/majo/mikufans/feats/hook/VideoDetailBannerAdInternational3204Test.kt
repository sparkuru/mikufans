package im.majo.mikufans.feats.hook

import com.bilibili.app.gemini.base.ui.RunningUIComponent
import com.bilibili.ship.theseus.united.page.intro.module.relate.DetailRelateService
import com.bilibili.ship.theseus.united.page.intro.module.relate.RelateCardType
import com.bilibili.ship.theseus.united.page.intro.module.relate.t
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDetailBannerAdInternational3204Test {
    private val target = requireNotNull(VideoDetailBannerAdInternational3204.resolve(javaClass.classLoader!!))
    private val cm = requireNotNull(target.cmMethod)
    private val game = requireNotNull(target.gameMethod)

    @Test
    fun supportsOnlyEnabledInternationalMainProcessAtExactVersion() {
        val pkg = VideoDetailBannerAdInternational3204.PACKAGE
        fun supported(enabled: Boolean, name: String, process: String, version: String?, code: Long) =
            VideoDetailBannerAdInternational3204.isSupportedHost(enabled, name, process, version, code)

        assertTrue(supported(true, pkg, pkg, "3.20.4", 8_230_800L))
        assertFalse(supported(false, pkg, pkg, "3.20.4", 8_230_800L))
        assertFalse(supported(true, "com.bilibili.app", pkg, "3.20.4", 8_230_800L))
        assertFalse(supported(true, pkg, "$pkg:web", "3.20.4", 8_230_800L))
        assertFalse(supported(true, pkg, pkg, "3.20.3", 8_230_800L))
        assertFalse(supported(true, pkg, pkg, null, 8_230_800L))
        assertFalse(supported(true, pkg, pkg, "3.20.4", 8_230_801L))
    }

    @Test
    fun resolvesOnlyCmAndGameAndLeavesOtherComponentsAlone() {
        val service = DetailRelateService()
        val other = DetailRelateService::class.java.getDeclaredMethod("I", t::class.java)
        val cmCard = t(RelateCardType.CM)
        val gameCard = t(RelateCardType.GAME)
        val normalCard = t(RelateCardType.AV)

        assertEquals("K", cm.name)
        assertEquals("S", game.name)
        assertTrue(target.shouldSuppress(cm, cmCard))
        assertTrue(target.shouldSuppress(game, gameCard))
        assertFalse(target.shouldSuppress(cm, gameCard))
        assertFalse(target.shouldSuppress(game, cmCard))
        assertFalse(target.shouldSuppress(cm, normalCard))
        assertFalse(target.shouldSuppress(game, t(RelateCardType.LIVE)))
        assertFalse(target.shouldSuppress(other, normalCard))

        other.isAccessible = true
        assertEquals("other", (other.invoke(service, normalCard) as RunningUIComponent).kind)
    }

    @Test
    fun unexpectedNullAndThrowingCardTypesFailOpen() {
        assertFalse(target.shouldSuppress(cm, null))
        assertFalse(target.shouldSuppress(cm, Any()))
        assertFalse(target.shouldSuppress(cm, t(null)))
        assertFalse(target.shouldSuppress(cm, t(RelateCardType.UNKNOWN)))
        assertFalse(target.shouldSuppress(game, t(RelateCardType.GAME, throwOnType = true)))
    }

    @Test
    fun rejectsWrongMethodNameOwnerParametersReturnTypeAndStaticMethods() {
        val service = DetailRelateService::class.java
        val card = t::class.java
        val component = RunningUIComponent::class.java
        fun matches(method: java.lang.reflect.Method, owner: Class<*>, name: String) =
            VideoDetailBannerAdInternational3204.isRelateMethod(method, owner, card, component, name)

        assertTrue(matches(cm, service, "K"))
        assertTrue(matches(game, service, "S"))
        assertFalse(matches(cm, service, "S"))
        assertFalse(matches(cm, WrongSignatures::class.java, "K"))
        assertFalse(matches(WrongSignatures::class.java.getDeclaredMethod("K", String::class.java), WrongSignatures::class.java, "K"))
        assertFalse(matches(WrongSignatures::class.java.getDeclaredMethod("S", card), WrongSignatures::class.java, "S"))
        val static = VideoDetailBannerAdStaticFixture::class.java.getDeclaredMethod("K", card)
        assertTrue(Modifier.isPrivate(static.modifiers))
        assertTrue(Modifier.isStatic(static.modifiers))
        assertFalse(matches(static, VideoDetailBannerAdStaticFixture::class.java, "K"))
    }

    @Test
    fun missingHostClassesLeaveTheHookUnavailable() {
        assertNull(VideoDetailBannerAdInternational3204.resolve(object : ClassLoader(null) {}))
        val withoutCardType = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String): Class<*> {
                if (name.endsWith(".RelateCardType")) throw ClassNotFoundException(name)
                return super.loadClass(name)
            }
        }
        assertNull(VideoDetailBannerAdInternational3204.resolve(withoutCardType))
        assertNotNull(VideoDetailBannerAdInternational3204.resolve(javaClass.classLoader!!))
    }

    @Suppress("unused", "UNUSED_PARAMETER")
    private class WrongSignatures {
        private fun K(card: String): RunningUIComponent? = null
        private fun S(card: t): String? = null
    }
}
