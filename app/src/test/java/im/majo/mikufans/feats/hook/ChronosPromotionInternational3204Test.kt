package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.danmaku.biliplayerv2.service.interact.biz.chronos.chronosrpc.remote.RemoteServiceHandler
import tv.danmaku.biliplayerv2.service.interact.biz.model.AdDanmakuBean

class ChronosPromotionInternational3204Test {
    private val host = "com.bilibili.app.in"
    private val filter = requireNotNull(
        ChronosPromotionFloatFilter.resolve(RemoteServiceHandler::class.java, AdDanmakuBean::class.java),
    )

    @Test
    fun hostRequiresExactPackageProcessAndVersion() {
        assertTrue(isChronosPromotionInternational3204(host, host, "3.20.4", 8_230_800L))
        assertFalse(isChronosPromotionInternational3204("tv.danmaku.bili", host, "3.20.4", 8_230_800L))
        assertFalse(isChronosPromotionInternational3204(host, "$host:download", "3.20.4", 8_230_800L))
        assertFalse(isChronosPromotionInternational3204(host, host, null, 8_230_800L))
        assertFalse(isChronosPromotionInternational3204(host, host, "3.20.5", 8_230_800L))
        assertFalse(isChronosPromotionInternational3204(host, host, "3.20.4", 8_230_801L))
    }

    @Test
    fun resolvesOnlyTheDeclaredPublicInstanceVoidGWithExactArguments() {
        assertNotNull(findChronosPromotionFloatMethod(RemoteServiceHandler::class.java))
        assertNull(findChronosPromotionFloatMethod(WrongName::class.java))
        assertNull(findChronosPromotionFloatMethod(WrongParameters::class.java))
        assertNull(findChronosPromotionFloatMethod(WrongReturn::class.java))
        assertNull(findChronosPromotionFloatMethod(PrivateMethod::class.java))
        assertNull(findChronosPromotionFloatMethod(StaticMethod::class.java))
        assertNull(findChronosPromotionFloatMethod(InheritedMethod::class.java))
        assertNull(ChronosPromotionFloatFilter.resolve(WrongName::class.java, AdDanmakuBean::class.java))
        assertNull(ChronosPromotionFloatFilter.resolve(RemoteServiceHandler::class.java, Lookalike::class.java))
    }

    @Test
    fun requiresAllThreeDeclaredInstanceBooleanPredicates() {
        assertEquals(3, requireNotNull(findChronosPromotionFloatPredicates(AdDanmakuBean::class.java)).size)
        assertNull(findChronosPromotionFloatPredicates(MissingPredicate::class.java))
        assertNull(findChronosPromotionFloatPredicates(BoxedPredicate::class.java))
        assertNull(findChronosPromotionFloatPredicates(StaticPredicate::class.java))
    }

    @Test
    fun removesOnlyConfirmedFloatBeansAndPreservesMixedOrderAndArguments() {
        val normal = AdDanmakuBean()
        val ordinary = Any()
        val lookalike = Lookalike()
        val original = listOf(
            AdDanmakuBean(floatView = true), normal, ordinary,
            AdDanmakuBean(activities = true), null, lookalike, AdDanmakuBean(permanent = true),
        )
        val args = mutableListOf<Any?>(original, 17L, 42L)

        assertEquals(3, filter.filterArguments(args))
        val kept = args[0] as List<*>
        assertEquals(listOf(normal, ordinary, null, lookalike), kept)
        assertEquals(7, original.size)
        assertEquals(17L, args[1])
        assertEquals(42L, args[2])

        val handler = RemoteServiceHandler()
        filter.method.invoke(handler, *args.toTypedArray())
        assertEquals(1, handler.calls)
        assertSame(kept, handler.received)
        assertEquals(17L, handler.workId)
        assertEquals(42L, handler.videoId)
    }

    @Test
    fun passesEmptyFilteredListToOriginalMethod() {
        val args = mutableListOf<Any?>(listOf(AdDanmakuBean(floatView = true)), 3L, 4L)
        assertEquals(1, filter.filterArguments(args))
        assertTrue((args[0] as List<*>).isEmpty())

        val handler = RemoteServiceHandler()
        filter.method.invoke(handler, *args.toTypedArray())
        assertEquals(1, handler.calls)
        assertTrue(requireNotNull(handler.received).isEmpty())
        assertEquals(3L, handler.workId)
        assertEquals(4L, handler.videoId)
    }

    @Test
    fun leavesUnknownNormalEmptyAndInvalidListsUntouched() {
        val normal = AdDanmakuBean()
        val original = listOf(normal, Lookalike(), null, 101)
        val args = mutableListOf<Any?>(original, 1L, 2L)
        assertEquals(0, filter.filterArguments(args))
        assertSame(original, args[0])

        val empty = emptyList<Any?>()
        val emptyArgs = mutableListOf<Any?>(empty, 1L, 2L)
        assertEquals(0, filter.filterArguments(emptyArgs))
        assertSame(empty, emptyArgs[0])
        assertEquals(0, filter.filterArguments(mutableListOf(null, 1L, 2L)))
        assertEquals(0, filter.filterArguments(mutableListOf("not a list", 1L, 2L)))
        assertEquals(0, filter.filterArguments(mutableListOf()))
    }

    @Test
    fun filteringIsIdempotentAndDoesNotMutateTheOriginalList() {
        val normal = AdDanmakuBean()
        val original = mutableListOf(AdDanmakuBean(permanent = true), normal)
        val args = mutableListOf<Any?>(original, 1L, 2L)
        assertEquals(1, filter.filterArguments(args))
        val kept = args[0]
        assertEquals(0, filter.filterArguments(args))
        assertSame(kept, args[0])
        assertEquals(2, original.size)
        assertSame(normal, (kept as List<*>).single())
    }

    @Test
    fun predicateFailureLeavesTheEntireInputUntouched() {
        val original = listOf(AdDanmakuBean(floatView = true), AdDanmakuBean(fail = true))
        val args = mutableListOf<Any?>(original, 9L, 10L)
        assertEquals(0, filter.filterArguments(args))
        assertSame(original, args[0])
        assertEquals(9L, args[1])
        assertEquals(10L, args[2])
    }

    private class Lookalike {
        fun isFloatView() = true
        fun isFloatViewActivities() = true
        fun isFloatViewPermanent() = true
    }

    @Suppress("UNUSED_PARAMETER")
    private class WrongName {
        fun adDanmakuExposureRequest(items: List<*>, workId: Long, videoId: Long) = Unit
    }

    @Suppress("UNUSED_PARAMETER")
    private class WrongParameters {
        fun g(items: Collection<*>, workId: Long, videoId: Long) = Unit
    }

    @Suppress("UNUSED_PARAMETER")
    private class WrongReturn {
        fun g(items: List<*>, workId: Long, videoId: Long) = 1
    }

    @Suppress("UNUSED_PARAMETER")
    private class PrivateMethod {
        private fun g(items: List<*>, workId: Long, videoId: Long) = Unit
    }

    @Suppress("UNUSED_PARAMETER")
    private class StaticMethod {
        companion object {
            @JvmStatic
            fun g(items: List<*>, workId: Long, videoId: Long) = Unit
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private open class BaseMethod {
        fun g(items: List<*>, workId: Long, videoId: Long) = Unit
    }

    private class InheritedMethod : BaseMethod()

    private class MissingPredicate {
        fun isFloatView() = false
        fun isFloatViewActivities() = false
    }

    private class BoxedPredicate {
        fun isFloatView(): Boolean? = false
        fun isFloatViewActivities() = false
        fun isFloatViewPermanent() = false
    }

    private class StaticPredicate {
        fun isFloatViewActivities() = false
        fun isFloatViewPermanent() = false

        companion object {
            @JvmStatic
            fun isFloatView() = false
        }
    }
}
