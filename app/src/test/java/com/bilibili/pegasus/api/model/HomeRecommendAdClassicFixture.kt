package com.bilibili.pegasus.api.model

open class BasicIndexItem {
    @JvmField var cardType: String? = null
    @JvmField var cardGoto: String? = null
    @JvmField var goTo: String? = null
    @JvmField var isAd: Boolean = false
    @JvmField var adInfo: Any? = null
    @JvmField var title: String? = null
    private var uriValue: String? = null

    fun getUri(): String? = uriValue
    fun setUri(value: String?) { uriValue = value }
    open fun isAdCard(): Boolean = false
}
