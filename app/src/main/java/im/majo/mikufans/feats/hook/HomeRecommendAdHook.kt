package im.majo.mikufans.feats.hook

import android.net.Uri
import android.os.Build
import im.majo.mikufans.ModuleSettings
import im.majo.mikufans.feats.BaseRoamingHook
import im.majo.mikufans.feats.MethodHookParam
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.allFields
import im.majo.mikufans.feats.from
import im.majo.mikufans.feats.hookAfter
import im.majo.mikufans.feats.hookBefore
import im.majo.mikufans.feats.methodsNamed
import im.majo.mikufans.feats.setIntField
import im.majo.mikufans.feats.setObjectField
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

class HomeRecommendAdHook(env: RoamingEnv) : BaseRoamingHook(env) {
    private var fieldWriteFailedLogged = false
    private val filter = HomeRecommendAdFilter()

    override fun startHook() {
        if (env.processName != env.packageName) return
        ModuleSettings.refreshKnownHomeRecommendItemsCache(prefs)
        val options = currentOptions()
        if (!options.enabled) {
            log("startHook: HomeRecommendAd disabled")
            return disabled()
        }

        if (isInternational3204()) {
            hookInternational3204()
            return
        }

        val holderDataClass = PEGASUS_HOLDER_DATA.from(classLoader)
        val baseDataClass = BASE_PEGASUS_DATA_CLASSES.firstNotNullOfOrNull { it.from(classLoader) }
        val responseClasses = PEGASUS_RESPONSE_CLASSES.mapNotNull { it.from(classLoader) }
        if (responseClasses.isEmpty() || holderDataClass == null) {
            log("startHook: HomeRecommendAd signatures unavailable")
            return
        }

        var count = 0
        responseClasses.forEach { responseClass ->
            val getItems = responseClass.methodsNamed("getItems")
                .firstOrNull {
                    it.parameterCount == 0 &&
                        List::class.java.isAssignableFrom(it.returnType) &&
                        !Modifier.isStatic(it.modifiers) &&
                        !Modifier.isAbstract(it.modifiers)
                }
                ?: return@forEach
            val getHolderType = holderDataClass.methodsNamed("getHolderType")
                .firstOrNull {
                    it.parameterCount == 0 &&
                        it.returnType == String::class.java &&
                        !Modifier.isStatic(it.modifiers)
                }
                ?: return@forEach

            val symbols = HomeRecommendAdSymbols(
                getHolderType = getHolderType,
                getBizType = holderDataClass.methodsNamed("getBizType")
                    .firstOrNull { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) },
                getHolderStyle = holderDataClass.methodsNamed("getHolderStyle")
                    .firstOrNull { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) },
                isSmallCard = HOLDER_STYLE.from(classLoader)
                    ?.methodsNamed("isSmallCard")
                    ?.firstOrNull { it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType },
                getAdInfo = baseDataClass?.methodsNamed("getAdInfo")
                    ?.firstOrNull { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) },
                getCardType = baseDataClass?.methodsNamed("getCardType")
                    ?.firstOrNull { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) },
                getCardGoto = baseDataClass?.methodsNamed("getCardGoto")
                    ?.firstOrNull { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) },
                getGoTo = baseDataClass?.methodsNamed("getGoTo")
                    ?.firstOrNull { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) },
                getUri = baseDataClass?.methodsNamed("getUri")
                    ?.firstOrNull { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) },
                adInfoClass = AD_INFO.from(classLoader),
                itemsField = responseClass.allFields()
                    .filter { List::class.java.isAssignableFrom(it.type) }
                    .singleOrNull(),
            )

            env.hookAfter(getItems) { param ->
                val result = handleReturnList(param, symbols, currentOptions())
                if (result != null) {
                    val parts = buildList {
                        if (result.removed > 0) {
                            add("removed ${result.removed} item(s) reasons=${result.reasonSummary()}")
                        }
                        if (result.rewrittenVerticalAv > 0) {
                            add("rewrote ${result.rewrittenVerticalAv} vertical_av item(s)")
                        }
                    }.joinToString(separator = " ")
                    log("HomeRecommendAd $parts")
                }
            }
            count += 1
        }
        log("startHook: HomeRecommendAd methods=$count responseClasses=${responseClasses.size}")
    }

    @Suppress("DEPRECATION")
    private fun isInternational3204(): Boolean {
        if (env.packageName != HomeRecommendAdInternational3204.PACKAGE || env.processName != env.packageName) {
            return false
        }
        val info = runCatching { env.hostContext.packageManager.getPackageInfo(env.packageName, 0) }.getOrNull()
            ?: return false
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return HomeRecommendAdInternational3204.isTarget(env.packageName, env.processName, info.versionName, code)
    }

    private fun hookInternational3204() {
        val target = HomeRecommendAdInternational3204.resolve(classLoader)
        var count = 0
        if (target != null) {
            runCatching {
                env.hookAfter(target.getItems) { param ->
                    runCatching callback@{
                        val options = currentOptions()
                        if (!options.shouldFilter) return@callback
                        val items = param.result as? List<*> ?: return@callback
                        val result = filter.filterInternational(items, target, options) ?: return@callback
                        result.filteredItems?.let {
                            param.result = it
                            log("HomeRecommendAd removed ${result.removed} item(s) reasons=${result.reasonSummary()}")
                        }
                    }.onFailure { log("HomeRecommendAd recommendation callback failed") }
                }
                count += 1
            }.onFailure { log("HomeRecommendAd response registration failed") }
        }
        val classic = HomeRecommendAdClassicInternational3204.resolve(classLoader)
        classic?.methods?.forEach { method ->
            runCatching {
                env.hookBefore(method) { param ->
                    runCatching callback@{
                        val options = currentOptions()
                        if (!options.shouldFilter) return@callback
                        val items = param.args.getOrNull(0) as? List<*> ?: return@callback
                        val result = classic.filter(items, options) ?: return@callback
                        result.filteredItems?.let {
                            param.args[0] = it
                            log("HomeRecommendAd removed ${result.removed} item(s) reasons=${result.reasonSummary()}")
                        }
                    }.onFailure { log("HomeRecommendAd recommendation callback failed") }
                }
                count += 1
            }.onFailure { log("HomeRecommendAd list registration failed") }
        }
        log("startHook: HomeRecommendAd international methods=$count")
    }

    private fun currentOptions(): HomeRecommendAdOptions =
        HomeRecommendAdOptions(
            removeAds = ModuleSettings.isPurifyHomeRecommendAdEnabled(prefs),
            removePictures = ModuleSettings.isPurifyHomeRecommendPictureEnabled(prefs),
            removeGamePromos = ModuleSettings.isPurifyHomeRecommendGamePromoEnabled(prefs),
            openVerticalAvInDetail = ModuleSettings.isHomeRecommendVerticalAvDetailEnabled(prefs),
        )

    private fun handleReturnList(
        param: MethodHookParam,
        symbols: HomeRecommendAdSymbols,
        options: HomeRecommendAdOptions,
    ): HomeRecommendAdResult? {
        val items = param.result as? List<*> ?: return null
        val result = filter.filter(items, symbols, options) ?: return null
        result.filteredItems?.let {
            param.result = it
            writeBackFilteredItems(param.thisObject, symbols.itemsField, it)
        }
        return result
    }

    private fun writeBackFilteredItems(target: Any?, field: Field?, items: List<Any?>) {
        if (target == null || field == null) return
        runCatching {
            field.set(target, items)
        }.onFailure {
            if (!fieldWriteFailedLogged) {
                fieldWriteFailedLogged = true
                log("HomeRecommendAd could not update PegasusResponse items field")
            }
        }
    }

    private companion object {
        private val PEGASUS_RESPONSE_CLASSES = arrayOf(
            "com.bilibili.pegasus.data.base.PegasusResponse",
            "com.bilibili.pegasus.p5730data.p5731base.PegasusResponse",
            "com.bilibili.pegasus.p5730data.request.PegasusResponseWrapper",
        )
        private const val PEGASUS_HOLDER_DATA = "com.bilibili.pegasus.PegasusHolderData"
        private val BASE_PEGASUS_DATA_CLASSES = arrayOf(
            "com.bilibili.pegasus.data.base.BasePegasusData",
            "com.bilibili.pegasus.p5730data.p5731base.BasePegasusData",
        )
        private const val HOLDER_STYLE = "com.bilibili.pegasus.HolderStyle"
        private const val AD_INFO = "com.bilibili.adcommon.data.IAdInfo"
    }
}


internal data class HomeRecommendAdSymbols(
    val getHolderType: Method,
    val getBizType: Method?,
    val getHolderStyle: Method?,
    val isSmallCard: Method?,
    val getAdInfo: Method?,
    val getCardType: Method?,
    val getCardGoto: Method?,
    val getGoTo: Method?,
    val getUri: Method?,
    val adInfoClass: Class<*>?,
    val itemsField: Field?,
    val unknownStyleIsWide: Boolean = true,
)

internal data class HomeRecommendAdOptions(
    val removeAds: Boolean,
    val removePictures: Boolean,
    val removeGamePromos: Boolean,
    val openVerticalAvInDetail: Boolean,
) {
    val shouldFilter: Boolean = removeAds || removePictures || removeGamePromos
    val enabled: Boolean = removeAds || removePictures || removeGamePromos || openVerticalAvInDetail
}

internal data class HomeRecommendAdResult(
    val removed: Int,
    val rewrittenVerticalAv: Int,
    val reasons: Map<String, Int>,
    val filteredItems: List<Any?>?,
) {
    fun reasonSummary(): String =
        reasons.entries.joinToString(",") { (reason, count) -> "$reason:$count" }
}

internal object HomeRecommendAdGamePromo3204 {
    private val types = setOf("game_center", "mini_game", "h5_game", "game_promo", "game_promotion")

    fun hasMarker(holderType: String?, cardType: String?, cardGoto: String?): Boolean =
        listOfNotNull(holderType, cardType, cardGoto).any { it in types }

    fun permitsRoute(cardGoto: String?): Boolean = cardGoto != "av" && cardGoto != "vertical_av"

    fun isGameRoute(uri: String?): Boolean = uri == "bilibili://game" || uri == "bilibili://game/"
}


internal class HomeRecommendAdFilter {
    private val methodCache = mutableMapOf<Class<*>, MutableMap<String, Method?>>()
    private val serializedStringFieldCache = mutableMapOf<Class<*>, MutableMap<String, Field?>>()

    fun filterInternational(
        items: List<*>,
        target: HomeRecommendAdInternational3204.Target,
        options: HomeRecommendAdOptions,
    ): HomeRecommendAdResult? {
        if (!options.shouldFilter) return null
        return runCatching {
            filter(
                items, target.symbols, options, allowVerticalRewrite = false, holderType = target.holderType,
                structuredGamePromosOnly = true,
            )
        }.getOrNull()
    }

    private fun callNoArg(target: Any?, name: String): Any? {
        if (target == null) return null
        val method = noArgMethod(target.javaClass, name) ?: return null
        return runCatching { method.invoke(target) }.getOrNull()
    }

    private fun noArgMethod(type: Class<*>, name: String): Method? =
        synchronized(methodCache) {
            val methods = methodCache.getOrPut(type) { mutableMapOf() }
            if (methods.containsKey(name)) {
                methods[name]
            } else {
                val method = type.methods
                    .firstOrNull {
                        it.name == name &&
                            it.parameterCount == 0 &&
                            !Modifier.isStatic(it.modifiers)
                    }
                    ?.apply { isAccessible = true }
                methods[name] = method
                method
            }
        }

    fun filter(
        items: List<*>,
        symbols: HomeRecommendAdSymbols,
        options: HomeRecommendAdOptions,
        allowVerticalRewrite: Boolean = true,
        holderType: Class<*>? = null,
        structuredGamePromosOnly: Boolean = false,
    ): HomeRecommendAdResult? {
        if (!options.enabled || items.isEmpty()) return null

        val shouldFilter = options.shouldFilter
        val filtered = if (shouldFilter) ArrayList<Any?>(items.size) else null
        val reasons = linkedMapOf<String, Int>()
        var removed = 0
        var rewrittenVerticalAv = 0
        items.forEach { item ->
            if (item != null && holderType != null && !holderType.isInstance(item)) {
                filtered?.add(item)
                return@forEach
            }
            if (shouldFilter) {
                val reason = removeReason(item, symbols, options, structuredGamePromosOnly)
                if (reason != null) {
                    removed += 1
                    reasons[reason] = (reasons[reason] ?: 0) + 1
                    return@forEach
                }
            }
            if (allowVerticalRewrite && options.openVerticalAvInDetail && rewriteVerticalAvToDetail(item, symbols)) {
                rewrittenVerticalAv += 1
            }
            filtered?.add(item)
        }
        if (removed == 0 && rewrittenVerticalAv == 0) return null

        return HomeRecommendAdResult(removed, rewrittenVerticalAv, reasons, filtered.takeIf { removed > 0 })
    }

    private fun removeReason(
        item: Any?,
        symbols: HomeRecommendAdSymbols,
        options: HomeRecommendAdOptions,
        structuredGamePromosOnly: Boolean,
    ): String? {
        if (item == null) return null
        val holderType = holderTypeOf(item, symbols.getHolderType)
        if (options.removeAds) {
            if (holderType == BANNER_V8) return "banner_v8"
            if (isHomeRecommendAd(item, holderType, symbols)) return "ad"
            if (hasAdInfo(item, symbols) && isWideCard(item, symbols)) return "ad_card"
        }
        if (options.removePictures && isPictureCard(item, symbols)) return "picture"
        if (options.removeGamePromos) {
            val isPromo = if (structuredGamePromosOnly) isStructuredGamePromoCard(item, holderType, symbols)
            else isGamePromoCard(item, holderType, symbols)
            if (isPromo) return "game_promo"
        }
        return null
    }

    private fun holderTypeOf(item: Any, getHolderType: Method): String? =
        runCatching { getHolderType.invoke(item) as? String }.getOrNull()

    private fun isHomeRecommendAd(item: Any, holderType: String?, symbols: HomeRecommendAdSymbols): Boolean {
        val bizType = invokeString(symbols.getBizType, item)
        val cardType = invokeString(symbols.getCardType, item)
        val cardGoto = invokeString(symbols.getCardGoto, item)
        return bizType == BIZ_TYPE_AD ||
            holderType?.startsWith(CM_V2) == true ||
            cardType == CM_V2 ||
            cardGoto?.startsWith(AD_GOTO_PREFIX) == true
    }

    private fun isPictureCard(item: Any, symbols: HomeRecommendAdSymbols): Boolean {
        val cardGoto = invokeString(symbols.getCardGoto, item)
        val goTo = invokeString(symbols.getGoTo, item)
        val uri = invokeString(symbols.getUri, item)
        return cardGoto == PICTURE_GOTO ||
            goTo == PICTURE_GOTO ||
            uri?.startsWith(OPUS_URI_PREFIX) == true
    }

    private fun isStructuredGamePromoCard(item: Any, holderType: String?, symbols: HomeRecommendAdSymbols): Boolean {
        val cardType = invokeString(symbols.getCardType, item)
        val cardGoto = invokeString(symbols.getCardGoto, item)
        if (HomeRecommendAdGamePromo3204.hasMarker(holderType, cardType, cardGoto)) return true
        if (!HomeRecommendAdGamePromo3204.permitsRoute(cardGoto)) return false
        val uri = invokeString(symbols.getUri, item)
        return HomeRecommendAdGamePromo3204.isGameRoute(uri)
    }

    private fun isGamePromoCard(item: Any, holderType: String?, symbols: HomeRecommendAdSymbols): Boolean {
        val title = invokeStringMethod(item, "getTitle")
        val subtitle = invokeStringMethod(item, "getSubtitle")
        val desc = invokeStringMethod(item, "getDesc")
        val param = invokeStringMethod(item, "getParam")
        val label = invokeStringMethod(item, "getLabel")
        val badge = invokeStringMethod(item, "getBadge")
        val tag = invokeStringMethod(item, "getTag")
        val cornerMark = invokeStringMethod(item, "getCornerMark")
        val buttonText = invokeStringMethod(item, "getButtonText")
        val bizType = invokeString(symbols.getBizType, item)
        val cardType = invokeString(symbols.getCardType, item)
        val cardGoto = invokeString(symbols.getCardGoto, item)
        val goTo = invokeString(symbols.getGoTo, item)
        val uri = invokeString(symbols.getUri, item)
        val args = callNoArg(item, "getArgs")
        val upArgs = callNoArg(item, "getUpArgs")
        val extra = callNoArg(item, "getExtra")

        val text = buildList {
            addAll(
                listOfNotNull(
                    title,
                    subtitle,
                    desc,
                    param,
                    label,
                    badge,
                    tag,
                    cornerMark,
                    buttonText,
                    bizType,
                    cardType,
                    cardGoto,
                    goTo,
                    uri,
                    holderType,
                ),
            )
            addAll(collectPromoSignals(args))
            addAll(collectPromoSignals(upArgs))
            addAll(collectPromoSignals(extra))
        }
            .joinToString(separator = " ")
            .lowercase()

        if (containsGamePromoSignals(text)) {
            return true
        }

        val route = listOfNotNull(bizType, cardType, cardGoto, goTo, uri, holderType)
            .joinToString(separator = " ")
            .lowercase()
        return route.contains("game") ||
            route.contains("mini_game") ||
            route.contains("game_center") ||
            route.contains("h5_game") ||
            route.contains("promotion")
    }

    private fun hasAdInfo(item: Any, symbols: HomeRecommendAdSymbols): Boolean =
        symbols.adInfoClass?.isInstance(item) == true || runCatching {
            symbols.getAdInfo?.invoke(item) != null
        }.getOrDefault(false)

    private fun invokeString(method: Method?, target: Any): String? =
        runCatching { method?.invoke(target)?.toString() }.getOrNull()

    private fun rewriteVerticalAvToDetail(item: Any?, symbols: HomeRecommendAdSymbols): Boolean {
        if (item == null) return false
        val cardGoto = invokeString(symbols.getCardGoto, item)
        val goTo = invokeString(symbols.getGoTo, item)
        val uri = invokeString(symbols.getUri, item)
        if (cardGoto != VERTICAL_AV_GOTO && goTo != VERTICAL_AV_GOTO && uri?.startsWith(STORY_URI_PREFIX) != true) {
            return false
        }

        val detailUri = verticalAvDetailUri(item, uri) ?: return false
        item.setStringProperty("cardGoto", "card_goto", AV_GOTO)
        item.setIntField("cardGotoType", AV_GOTO.hashCode())
        item.setStringProperty("goTo", "goto", AV_GOTO)
        item.setIntField("gotoType", AV_GOTO.hashCode())
        item.setStringProperty("uri", "uri", detailUri)
        item.setObjectField("stringUriCache", null)
        item.setObjectField("uriCache", null)

        val rewrittenGoTo = invokeString(symbols.getGoTo, item)
        val rewrittenUri = invokeString(symbols.getUri, item)
        return rewrittenGoTo == AV_GOTO && rewrittenUri?.startsWith(VIDEO_URI_PREFIX) == true
    }

    private fun verticalAvDetailUri(item: Any, uri: String?): String? {
        if (uri?.startsWith(STORY_URI_PREFIX) == true) {
            return VIDEO_URI_PREFIX + uri.removePrefix(STORY_URI_PREFIX)
        }
        val param = invokeStringMethod(item, "getParam")?.takeIf { it.isNotBlank() } ?: return null
        return VIDEO_URI_PREFIX + Uri.encode(param)
    }

    private fun Any.setStringProperty(fieldName: String, serializedName: String, value: String): Boolean =
        setObjectField(fieldName, value) || setSerializedNameStringField(serializedName, value)

    private fun Any.setSerializedNameStringField(serializedName: String, value: String): Boolean {
        val field = serializedStringField(javaClass, serializedName) ?: return false
        return runCatching {
            field.set(this, value)
            true
        }.getOrDefault(false)
    }

    private fun serializedStringField(type: Class<*>, serializedName: String): Field? =
        synchronized(serializedStringFieldCache) {
            val fields = serializedStringFieldCache.getOrPut(type) { mutableMapOf() }
            if (fields.containsKey(serializedName)) {
                fields[serializedName]
            } else {
                val field = type.allFields()
                    .firstOrNull {
                        it.type == String::class.java &&
                            it.serializedNameValue() == serializedName
                    }
                fields[serializedName] = field
                field
            }
        }

    private fun Field.serializedNameValue(): String? =
        declaredAnnotations.firstNotNullOfOrNull { annotation ->
            if (annotation.annotationClass.java.name != GSON_SERIALIZED_NAME) {
                null
            } else {
                runCatching {
                    annotation.annotationClass.java
                        .getMethod("value")
                        .invoke(annotation)
                        ?.toString()
                }.getOrNull()
            }
        }

    private fun invokeStringMethod(target: Any, name: String): String? =
        runCatching {
            target.javaClass.methods
                .firstOrNull { it.name == name && it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) }
                ?.invoke(target)
                ?.toString()
        }.getOrNull()

    private fun collectPromoSignals(target: Any?): List<String> {
        if (target == null) return emptyList()
        val methods = target.javaClass.methods
            .asSequence()
            .filter {
                it.parameterCount == 0 &&
                    !Modifier.isStatic(it.modifiers) &&
                    (it.returnType == String::class.java || CharSequence::class.java.isAssignableFrom(it.returnType)) &&
                    PROMO_TEXT_METHOD_HINTS.any { hint -> it.name.contains(hint, ignoreCase = true) }
            }
            .mapNotNull { method -> runCatching { method.invoke(target)?.toString() }.getOrNull() }
            .filter { it.isNotBlank() }
            .toList()
        return methods
    }

    private fun containsGamePromoSignals(text: String): Boolean {
        val hasGameKeyword = GAME_PROMO_GAME_KEYWORDS.any(text::contains)
        if (!hasGameKeyword) return false
        return GAME_PROMO_AD_KEYWORDS.any(text::contains) ||
            text.contains("点我玩玩") ||
            text.contains("去拼多多") ||
            text.contains("领取福利")
    }

    private fun isWideCard(item: Any, symbols: HomeRecommendAdSymbols): Boolean {
        val getHolderStyle = symbols.getHolderStyle ?: return symbols.unknownStyleIsWide
        val isSmallCard = symbols.isSmallCard ?: return symbols.unknownStyleIsWide
        val smallCard = runCatching {
            val style = getHolderStyle.invoke(item) ?: return@runCatching null
            isSmallCard.invoke(style) as? Boolean
        }.getOrNull()
        return smallCard?.not() ?: symbols.unknownStyleIsWide
    }

    private companion object {
        private const val BANNER_V8 = "banner_v8"
        private const val BIZ_TYPE_AD = "AD"
        private const val CM_V2 = "cm_v2"
        private const val AD_GOTO_PREFIX = "ad_"
        private const val PICTURE_GOTO = "picture"
        private const val AV_GOTO = "av"
        private const val VERTICAL_AV_GOTO = "vertical_av"
        private const val STORY_URI_PREFIX = "bilibili://story/"
        private const val VIDEO_URI_PREFIX = "bilibili://video/"
        private const val OPUS_URI_PREFIX = "bilibili://opus/"
        private const val GSON_SERIALIZED_NAME = "com.google.gson.annotations.SerializedName"
        private val PROMO_TEXT_METHOD_HINTS = listOf(
            "label",
            "badge",
            "tag",
            "mark",
            "desc",
            "text",
            "title",
            "name",
            "button",
            "corner",
            "promo",
            "ad",
        )
        private val GAME_PROMO_GAME_KEYWORDS = listOf(
            "小游戏",
            "小遊戲",
            "游戏",
            "遊戲",
            "游戏中心",
            "遊戲中心",
            "点我玩玩",
        )
        private val GAME_PROMO_AD_KEYWORDS = listOf(
            "广告",
            "廣告",
            "推广",
            "推廣",
            "福利",
            "领福利",
        )
    }
}
