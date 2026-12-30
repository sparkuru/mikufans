package im.majo.mikufans.feats.hook

import im.majo.mikufans.feats.from
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** International home feed: refresh calls lC and load-more calls DB with BasicIndexItem lists. */
internal class HomeRecommendAdClassicInternational3204 private constructor(
    val methods: List<Method>,
    private val itemType: Class<*>,
    private val adType: Class<*>,
    private val cardType: Field,
    private val cardGoto: Field,
    private val goTo: Field,
    private val isAd: Field,
    private val isAdCard: Method,
    private val getUri: Method,
) {
    fun filter(items: List<*>, options: HomeRecommendAdOptions): HomeRecommendAdResult? = runCatching {
        if (!options.shouldFilter || items.isEmpty()) return null
        val filtered = ArrayList<Any?>(items.size)
        val reasons = linkedMapOf<String, Int>()
        items.forEach { item ->
            val reason = if (item != null && itemType.isInstance(item)) {
                runCatching { removeReason(item, options) }.getOrNull()
            } else {
                null
            }
            if (reason == null) {
                filtered.add(item)
            } else {
                reasons[reason] = (reasons[reason] ?: 0) + 1
            }
        }
        val removed = items.size - filtered.size
        if (removed == 0) null else HomeRecommendAdResult(removed, 0, reasons, filtered)
    }.getOrNull()

    private fun removeReason(item: Any, options: HomeRecommendAdOptions): String? {
        val type = cardType.get(item) as? String
        val cardRoute = cardGoto.get(item) as? String
        if (options.removeAds &&
            (adType.isInstance(item) || isAd.getBoolean(item) || isAdCard.invoke(item) == true ||
                type?.startsWith("cm_v2") == true || cardRoute?.startsWith("ad_") == true)
        ) return "ad"

        if (options.removePictures &&
            (cardRoute == "picture" || goTo.get(item) == "picture" ||
                (getUri.invoke(item) as? String)?.startsWith("bilibili://opus/") == true)
        ) return "picture"

        if (options.removeGamePromos &&
            (HomeRecommendAdGamePromo3204.hasMarker(null, type, cardRoute) ||
                (HomeRecommendAdGamePromo3204.permitsRoute(cardRoute) &&
                    HomeRecommendAdGamePromo3204.isGameRoute(getUri.invoke(item) as? String)))
        ) return "game_promo"
        return null
    }

    companion object {
        fun resolve(loader: ClassLoader): HomeRecommendAdClassicInternational3204? = runCatching {
            resolveTypes(
                "com.bilibili.pegasus.promo.index.IndexFeedFragmentV2".from(loader) ?: return null,
                "com.bilibili.pegasus.api.model.BasicIndexItem".from(loader) ?: return null,
                "com.bilibili.pegasus.api.modelv2.AdItem".from(loader) ?: return null,
            )
        }.getOrNull()

        internal fun resolveTypes(
            fragment: Class<*>,
            item: Class<*>,
            ad: Class<*>,
        ): HomeRecommendAdClassicInternational3204? = runCatching {
            if (!item.isAssignableFrom(ad)) return null
            val refresh = fragment.getDeclaredMethod("lC", List::class.java).listBoundary() ?: return null
            val loadMore = fragment.getDeclaredMethod("DB", List::class.java).listBoundary() ?: return null
            val type = item.getDeclaredField("cardType").publicInstance(String::class.java) ?: return null
            val cardRoute = item.getDeclaredField("cardGoto").publicInstance(String::class.java) ?: return null
            val goTo = item.getDeclaredField("goTo").publicInstance(String::class.java) ?: return null
            val isAd = item.getDeclaredField("isAd").publicInstance(Boolean::class.javaPrimitiveType!!) ?: return null
            val adCard = item.getDeclaredMethod("isAdCard").publicInstance(Boolean::class.javaPrimitiveType!!) ?: return null
            val uri = item.getDeclaredMethod("getUri").publicInstance(String::class.java) ?: return null
            HomeRecommendAdClassicInternational3204(
                listOf(refresh, loadMore), item, ad, type, cardRoute, goTo, isAd, adCard, uri,
            )
        }.getOrNull()

        private fun Method.listBoundary(): Method? = takeIf {
            returnType == Void.TYPE && Modifier.isPrivate(modifiers) &&
                !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers)
        }

        private fun Method.publicInstance(type: Class<*>): Method? = takeIf {
            returnType == type && Modifier.isPublic(modifiers) && !Modifier.isStatic(modifiers)
        }

        private fun Field.publicInstance(expected: Class<*>): Field? = takeIf {
            type == expected && Modifier.isPublic(modifiers) && !Modifier.isStatic(modifiers)
        }
    }
}
