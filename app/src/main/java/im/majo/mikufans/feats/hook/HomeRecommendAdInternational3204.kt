package im.majo.mikufans.feats.hook

import im.majo.mikufans.feats.from
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The response getter and card interface verified in International 3.20.4. */
internal object HomeRecommendAdInternational3204 {
    const val PACKAGE = "com.bilibili.app.in"

    data class Target(
        val getItems: Method,
        val holderType: Class<*>,
        val symbols: HomeRecommendAdSymbols,
    )

    fun isTarget(packageName: String, processName: String, versionName: String?, versionCode: Long): Boolean =
        packageName == PACKAGE && processName == PACKAGE && versionName == "3.20.4" && versionCode == 8_230_800L

    fun resolve(loader: ClassLoader): Target? = runCatching {
        resolveTypes(
            "com.bilibili.pegasus.data.base.h".from(loader) ?: return null,
            "com.bilibili.pegasus.PegasusHolderData".from(loader) ?: return null,
            "com.bilibili.pegasus.data.base.b".from(loader) ?: return null,
            "com.bilibili.pegasus.BizType".from(loader) ?: return null,
            "com.bilibili.pegasus.HolderStyle".from(loader) ?: return null,
            "com.bilibili.adcommon.data.AdInfo".from(loader) ?: return null,
        )
    }.getOrNull()

    internal fun resolveTypes(
        response: Class<*>,
        holder: Class<*>,
        base: Class<*>,
        bizType: Class<*>,
        holderStyle: Class<*>,
        adInfo: Class<*>,
    ): Target? = runCatching {
        if (!holder.isInterface || !base.isInterface || !holder.isAssignableFrom(base)) return null
        val items = response.getDeclaredMethod("e").instanceReturning(List::class.java) ?: return null
        if (Modifier.isAbstract(items.modifiers)) return null
        val holderType = holder.getDeclaredMethod("getHolderType").instanceReturning(String::class.java) ?: return null
        val getBizType = holder.getDeclaredMethod("getBizType").instanceReturning(bizType) ?: return null
        val getHolderStyle = holder.getDeclaredMethod("getHolderStyle").instanceReturning(holderStyle) ?: return null
        val getAdInfo = base.getDeclaredMethod("getAdInfo").instanceReturning(adInfo) ?: return null
        val getCardType = base.getDeclaredMethod("getCardType").instanceReturning(String::class.java) ?: return null
        val getCardGoto = base.getDeclaredMethod("getCardGoto").instanceReturning(String::class.java) ?: return null
        val getUri = base.getDeclaredMethod("getUri").instanceReturning(String::class.java) ?: return null
        val isSmallCard = runCatching {
            holderStyle.getMethod("isSmallCard").instanceReturning(Boolean::class.javaPrimitiveType!!)
        }.getOrNull()
        Target(
            items, holder,
            HomeRecommendAdSymbols(
                holderType, getBizType, getHolderStyle, isSmallCard, getAdInfo, getCardType,
                getCardGoto, null, getUri, null, null, unknownStyleIsWide = false,
            ),
        )
    }.getOrNull()

    private fun Method.instanceReturning(type: Class<*>): Method? =
        takeIf { returnType == type && !Modifier.isStatic(modifiers) && Modifier.isPublic(modifiers) }
}
