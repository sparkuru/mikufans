package im.majo.mikufans.feats.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRecommendAdInternational3204Test {
    private val filter = HomeRecommendAdFilter()
    private val target = requireNotNull(resolve(Response::class.java))
    private val ads = HomeRecommendAdOptions(true, false, false, false)
    private val pictures = HomeRecommendAdOptions(false, true, false, false)
    private val games = HomeRecommendAdOptions(false, false, true, false)
    private val verticalOnly = HomeRecommendAdOptions(false, false, false, true)

    @Test
    fun checksHostProcessAndBothVersionValues() {
        val packageName = HomeRecommendAdInternational3204.PACKAGE
        assertTrue(HomeRecommendAdInternational3204.isTarget(packageName, packageName, "3.20.4", 8_230_800L))
        assertFalse(HomeRecommendAdInternational3204.isTarget("other", "other", "3.20.4", 8_230_800L))
        assertFalse(HomeRecommendAdInternational3204.isTarget(packageName, "$packageName:web", "3.20.4", 8_230_800L))
        assertFalse(HomeRecommendAdInternational3204.isTarget(packageName, packageName, "3.20.5", 8_230_800L))
        assertFalse(HomeRecommendAdInternational3204.isTarget(packageName, packageName, "3.20.4", 8_230_801L))
        assertFalse(HomeRecommendAdInternational3204.isTarget(packageName, packageName, null, 8_230_800L))
    }

    @Test
    fun resolvesOnlyTheDeclaredInstanceGetterAndExpectedCardSignatures() {
        val namedTarget = requireNotNull(HomeRecommendAdInternational3204.resolve(javaClass.classLoader!!))
        assertEquals("com.bilibili.pegasus.data.base.h", namedTarget.getItems.declaringClass.name)
        assertEquals("com.bilibili.pegasus.PegasusHolderData", namedTarget.holderType.name)
        assertEquals("e", target.getItems.name)
        assertSame(Response::class.java, target.getItems.declaringClass)
        assertNull(HomeRecommendAdInternational3204.resolve(object : ClassLoader(null) {}))
        assertNull(resolve(WrongName::class.java))
        assertNull(resolve(WrongReturn::class.java))
        assertNull(resolve(WrongParameters::class.java))
        assertNull(resolve(StaticGetter::class.java))
        assertNull(resolve(InheritedGetter::class.java))
        assertNull(HomeRecommendAdInternational3204.resolveTypes(
            Response::class.java, Holder::class.java, Unrelated::class.java,
            Biz::class.java, Style::class.java, AdInfo::class.java,
        ))
        assertNull(HomeRecommendAdInternational3204.resolveTypes(
            Response::class.java, Holder::class.java, CardBase::class.java,
            String::class.java, Style::class.java, AdInfo::class.java,
        ))
        assertNull(HomeRecommendAdInternational3204.resolveTypes(
            Response::class.java, Holder::class.java, CardBase::class.java,
            Biz::class.java, Style::class.java, String::class.java,
        ))
    }

    @Test
    fun filtersMixedAdsInOrderWithoutChangingTheResponseOrItsItems() {
        val first = Card()
        val ad = Card(biz = Biz.AD)
        val unknown = Any()
        val last = Card()
        val original = mutableListOf<Any?>(first, ad, unknown, null, last)
        val response = Response(original)

        val result = requireNotNull(filter.filterInternational(response.e(), target, ads))
        val filtered = requireNotNull(result.filteredItems)
        assertEquals(1, result.removed)
        assertEquals(mapOf("ad" to 1), result.reasons)
        assertEquals(listOf(first, unknown, null, last), filtered)
        assertSame(original, response.e())
        assertEquals(listOf(first, ad, unknown, null, last), original)
        assertSame(first, filtered[0])
        assertNull(filter.filterInternational(filtered, target, ads))
    }

    @Test
    fun switchesAreIndependentAndVerticalOnlyLeavesCardsAndListsAlone() {
        val ad = Card(biz = Biz.AD)
        val picture = Card(cardGoto = "picture")
        val game = Card(cardGoto = "game_center")
        val vertical = Card(cardGoto = "vertical_av", uri = "bilibili://story/123")
        val items = listOf(ad, picture, game, vertical)

        assertNull(filter.filterInternational(items, target, HomeRecommendAdOptions(false, false, false, false)))
        assertNull(filter.filterInternational(items, target, verticalOnly))
        assertEquals("vertical_av", vertical.getCardGoto())
        assertEquals("bilibili://story/123", vertical.getUri())
        assertEquals(listOf(picture, game, vertical), filter.filterInternational(items, target, ads)?.filteredItems)
        assertEquals(listOf(ad, game, vertical), filter.filterInternational(items, target, pictures)?.filteredItems)
        assertEquals(listOf(ad, picture, vertical), filter.filterInternational(items, target, games)?.filteredItems)
        assertEquals(listOf(picture, game, vertical), filter.filterInternational(
            items, target, ads.copy(openVerticalAvInDetail = true),
        )?.filteredItems)
        assertEquals("vertical_av", vertical.getCardGoto())
        assertEquals("bilibili://story/123", vertical.getUri())
    }

    @Test
    fun gamePromoFilterKeepsOrdinaryVideosAndIgnoresFreeTextAndUriSubstrings() {
        val ordinary = Card(title = "游戏广告为什么这么多")
        val vertical = Card(
            cardGoto = "vertical_av", uri = "bilibili://story/123?from=game_center", title = "游戏广告为什么这么多",
        )
        val query = Card(uri = "bilibili://video/123?next=game_center&label=promotion")
        val webPath = Card(cardGoto = "web", uri = "https://example.com/game/promotion")
        val gameQuery = Card(cardGoto = "web", uri = "bilibili://game?tab=promotion")
        val nearMatch = Card(holder = "game_center_extra", cardGoto = "game_center_more")
        val videoWithGameRoute = Card(uri = "bilibili://game")
        val cards = listOf(ordinary, vertical, query, webPath, gameQuery, nearMatch, videoWithGameRoute)

        assertNull(filter.filterInternational(cards, target, games))
        cards.forEach { assertEquals(0, it.titleReads) }
        assertEquals("bilibili://story/123?from=game_center", vertical.getUri())
    }

    @Test
    fun gamePromoFilterAcceptsExactStructuredMarkersAndGameRoutes() {
        val ordinary = Card(title = "游戏广告为什么这么多")
        val byGoto = Card(cardGoto = "game_center")
        val byType = Card(cardType = "game_promo")
        val byHolder = Card(holder = "game_promotion")
        val miniGame = Card(cardGoto = "mini_game")
        val h5Game = Card(cardGoto = "h5_game")
        val exactRoute = Card(cardGoto = "web", uri = "bilibili://game")
        val exactRouteSlash = Card(cardGoto = "web", uri = "bilibili://game/")
        val items = listOf(ordinary, byGoto, byType, byHolder, miniGame, h5Game, exactRoute, exactRouteSlash)

        val result = requireNotNull(filter.filterInternational(items, target, games))
        assertEquals(listOf(ordinary), result.filteredItems)
        assertEquals(7, result.removed)
        assertEquals(mapOf("game_promo" to 7), result.reasons)
        assertEquals(8, items.size)
        items.forEach { assertEquals(0, it.titleReads) }
    }

    @Test
    fun legacyGamePromoMatchingStillUsesItsExistingTextAndSubstringRules() {
        val text = Card(title = "游戏广告为什么这么多")
        val query = Card(uri = "bilibili://video/123?source=promotion")
        val result = requireNotNull(filter.filter(listOf(text, query), target.symbols, games))
        assertEquals(emptyList<Any>(), result.filteredItems)
        assertEquals(1, text.titleReads)
    }

    @Test
    fun explicitAdSignalsAreRemovedButUnknownOrSmallAdInfoCardsAreKept() {
        val banner = Card(holder = "banner_v8")
        val cm = Card(cardType = "cm_v2")
        val route = Card(cardGoto = "ad_web")
        val wide = Card(info = AdInfo(), style = Style(false))
        val small = Card(info = AdInfo(), style = Style(true))
        val unknownSize = Card(info = AdInfo(), style = null)
        val throwing = ThrowingHolder()
        val items = listOf(banner, cm, route, wide, small, unknownSize, throwing)
        val result = requireNotNull(filter.filterInternational(items, target, ads))
        assertEquals(listOf(small, unknownSize, throwing), result.filteredItems)
        assertEquals(4, result.removed)
        assertEquals(mapOf("banner_v8" to 1, "ad" to 2, "ad_card" to 1), result.reasons)
        val missingStyleMethod = target.copy(symbols = target.symbols.copy(isSmallCard = null))
        assertNull(filter.filterInternational(listOf(wide), missingStyleMethod, ads))
    }

    @Test
    fun emptyAndFailingListsPassThrough() {
        assertNull(filter.filterInternational(emptyList<Any>(), target, ads))
        val failing = object : AbstractList<Any>() {
            override val size: Int get() = error("fixture failure")
            override fun get(index: Int): Any = error("fixture failure")
        }
        assertNull(filter.filterInternational(failing, target, ads))
    }

    @Test
    fun legacyFilterRetainsItsVerticalRewriteAndUnknownStyleBehavior() {
        val vertical = LegacyCard()
        val symbols = target.symbols.copy(
            getGoTo = LegacyCard::class.java.getMethod("getGoTo"),
            unknownStyleIsWide = true,
        )
        val rewritten = requireNotNull(filter.filter(listOf(vertical), symbols, verticalOnly))
        assertEquals(1, rewritten.rewrittenVerticalAv)
        assertNull(rewritten.filteredItems)
        assertEquals("av", vertical.getCardGoto())
        assertEquals("av", vertical.getGoTo())
        assertEquals("bilibili://video/123", vertical.getUri())
        val unknownSize = Card(info = AdInfo(), style = null)
        assertEquals(emptyList<Any>(), filter.filter(listOf(unknownSize), symbols, ads)?.filteredItems)
    }

    private fun resolve(response: Class<*>): HomeRecommendAdInternational3204.Target? =
        HomeRecommendAdInternational3204.resolveTypes(
            response, Holder::class.java, CardBase::class.java, Biz::class.java, Style::class.java, AdInfo::class.java,
        )

    enum class Biz { NORMAL, AD }
    class AdInfo
    class Style(private val small: Boolean) {
        fun isSmallCard(): Boolean = small
    }

    interface Holder {
        fun getHolderType(): String?
        fun getBizType(): Biz
        fun getHolderStyle(): Style?
    }

    interface CardBase : Holder {
        fun getAdInfo(): AdInfo?
        fun getCardType(): String?
        fun getCardGoto(): String?
        fun getUri(): String?
    }

    interface Unrelated

    class Card(
        private val holder: String = "normal",
        private val biz: Biz = Biz.NORMAL,
        cardType: String = "normal",
        cardGoto: String = "av",
        uri: String = "bilibili://video/123",
        private val info: AdInfo? = null,
        private val style: Style? = Style(false),
        title: String? = null,
    ) : CardBase {
        private val cardTypeValue = cardType
        private val cardGotoValue = cardGoto
        private val uriValue = uri
        private val titleValue = title
        var titleReads = 0
            private set
        fun getTitle(): String? {
            titleReads += 1
            return titleValue
        }
        override fun getHolderType(): String = holder
        override fun getBizType(): Biz = biz
        override fun getHolderStyle(): Style? = style
        override fun getAdInfo(): AdInfo? = info
        override fun getCardType(): String = cardTypeValue
        override fun getCardGoto(): String = cardGotoValue
        override fun getUri(): String = uriValue
    }

    class ThrowingHolder : Holder {
        override fun getHolderType(): String = error("fixture failure")
        override fun getBizType(): Biz = error("fixture failure")
        override fun getHolderStyle(): Style? = error("fixture failure")
    }

    class LegacyCard : CardBase {
        @JvmField var cardGoto = "vertical_av"
        @JvmField var goTo = "vertical_av"
        @JvmField var uri = "bilibili://story/123"
        override fun getHolderType(): String = "normal"
        override fun getBizType(): Biz = Biz.NORMAL
        override fun getHolderStyle(): Style? = null
        override fun getAdInfo(): AdInfo? = null
        override fun getCardType(): String = "normal"
        override fun getCardGoto(): String = cardGoto
        fun getGoTo(): String = goTo
        override fun getUri(): String = uri
    }

    class Response(private val items: List<Any?>) {
        fun e(): List<Any?> = items
    }
    class WrongName { fun getItems(): List<Any?> = emptyList() }
    class WrongReturn { fun e(): Collection<Any?> = emptyList() }
    class WrongParameters { fun e(unused: Int): List<Any?> = emptyList() }
    class StaticGetter { companion object { @JvmStatic fun e(): List<Any?> = emptyList() } }
    open class ParentGetter { fun e(): List<Any?> = emptyList() }
    class InheritedGetter : ParentGetter()
}
