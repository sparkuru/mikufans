package im.majo.mikufans.feats.hook

import com.bilibili.pegasus.api.model.BasicIndexItem
import com.bilibili.pegasus.api.modelv2.AdItem
import com.bilibili.pegasus.promo.index.IndexFeedFragmentV2
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRecommendAdClassicInternational3204Test {
    private val target = requireNotNull(HomeRecommendAdClassicInternational3204.resolve(javaClass.classLoader!!))
    private val ads = HomeRecommendAdOptions(true, false, false, false)
    private val pictures = HomeRecommendAdOptions(false, true, false, false)
    private val games = HomeRecommendAdOptions(false, false, true, false)

    @Test
    fun resolvesOnlyBothExactPrivateFeedListBoundaries() {
        assertEquals(listOf("lC", "DB"), target.methods.map { it.name })
        target.methods.forEach {
            assertSame(IndexFeedFragmentV2::class.java, it.declaringClass)
            assertTrue(Modifier.isPrivate(it.modifiers))
            assertEquals(listOf(List::class.java), it.parameterTypes.toList())
            assertEquals(Void.TYPE, it.returnType)
        }
        assertNull(HomeRecommendAdClassicInternational3204.resolve(object : ClassLoader(null) {}))
        assertNull(resolve(WrongName::class.java, BasicIndexItem::class.java, AdItem::class.java))
        assertNull(resolve(WrongParameter::class.java, BasicIndexItem::class.java, AdItem::class.java))
        assertNull(resolve(WrongReturn::class.java, BasicIndexItem::class.java, AdItem::class.java))
        assertNull(resolve(IndexFeedFragmentV2::class.java, BasicIndexItem::class.java, Any::class.java))
        assertNull(resolve(IndexFeedFragmentV2::class.java, WrongItem::class.java, WrongAd::class.java))
    }

    @Test
    fun filtersExplicitAdSignalsAndKeepsUnknownOrOrdinaryItems() {
        val normal = item()
        val metadataOnly = item().apply { adInfo = Any() }
        val regularBanner = item().apply { cardType = "banner_v8" }
        val adObject = AdItem()
        val flaggedAd = item().apply { isAd = true }
        val adCard = object : BasicIndexItem() { override fun isAdCard(): Boolean = true }
        val cm = item().apply { cardType = "cm_v2" }
        val adRoute = item().apply { cardGoto = "ad_web" }
        val throwing = object : BasicIndexItem() { override fun isAdCard(): Boolean = error("fixture failure") }
        val unknown = Any()
        val original = mutableListOf(normal, adObject, metadataOnly, flaggedAd, unknown, adCard, cm, adRoute, regularBanner, throwing, null)

        val result = requireNotNull(target.filter(original, ads))
        assertEquals(listOf(normal, metadataOnly, unknown, regularBanner, throwing, null), result.filteredItems)
        assertEquals(5, result.removed)
        assertEquals(mapOf("ad" to 5), result.reasons)
        assertEquals(11, original.size)
        assertSame(adObject, original[1])
        assertNull(target.filter(requireNotNull(result.filteredItems), ads))
    }

    @Test
    fun isolatesSwitchesAndKeepsGameTextAndQueryOnNormalVideos() {
        val ordinary = item().apply {
            title = "游戏广告为什么这么多"
            setUri("bilibili://video/123?source=game_center&label=promotion")
        }
        val vertical = item().apply {
            cardGoto = "vertical_av"
            setUri("bilibili://story/123?source=game_center")
        }
        val ad = AdItem()
        val picture = item().apply { cardGoto = "picture" }
        val opus = item().apply { setUri("bilibili://opus/123") }
        val game = item().apply { cardGoto = "game_center" }
        val exactRoute = item().apply { cardGoto = "web"; setUri("bilibili://game") }
        val query = item().apply { cardGoto = "web"; setUri("bilibili://game?tab=promotion") }
        val original = listOf(ordinary, vertical, ad, picture, opus, game, exactRoute, query)

        assertEquals(original.filter { it !== ad }, target.filter(original, ads)?.filteredItems)
        assertEquals(original.filter { it !== picture && it !== opus }, target.filter(original, pictures)?.filteredItems)
        assertEquals(original.filter { it !== game && it !== exactRoute }, target.filter(original, games)?.filteredItems)
        assertNull(target.filter(listOf(ordinary, vertical, query), games))
        assertNull(target.filter(original, HomeRecommendAdOptions(false, false, false, false)))
        assertNull(target.filter(original, HomeRecommendAdOptions(false, false, false, true)))
        assertEquals("vertical_av", vertical.cardGoto)
        assertEquals("bilibili://story/123?source=game_center", vertical.getUri())
    }

    @Test
    fun refreshAndLoadMoreReceiveCopiesWithoutChangingResponseList() {
        val first = item()
        val ad = AdItem()
        val last = item()
        val original = mutableListOf(first, ad, last)
        val expected = listOf(first, ad, last)
        val fragment = IndexFeedFragmentV2()

        target.methods.forEach { method ->
            val filtered = requireNotNull(target.filter(original, ads)?.filteredItems)
            assertEquals(listOf(first, last), filtered)
            method.isAccessible = true
            method.invoke(fragment, filtered)
            assertEquals(expected, original)
        }
    }

    private fun item(): BasicIndexItem = BasicIndexItem().apply {
        cardType = "small_cover_v5"
        cardGoto = "av"
        setUri("bilibili://video/123")
    }

    private fun resolve(fragment: Class<*>, item: Class<*>, ad: Class<*>): HomeRecommendAdClassicInternational3204? =
        HomeRecommendAdClassicInternational3204.resolveTypes(fragment, item, ad)

    class WrongName {
        private fun lC(items: List<BasicIndexItem>) = Unit
        private fun other(items: List<BasicIndexItem>) = Unit
    }
    class WrongParameter {
        private fun lC(items: List<BasicIndexItem>) = Unit
        private fun DB(items: ArrayList<BasicIndexItem>) = Unit
    }
    class WrongReturn {
        private fun lC(items: List<BasicIndexItem>) = 1
        private fun DB(items: List<BasicIndexItem>) = Unit
    }
    open class WrongItem
    class WrongAd : WrongItem()
}
