package com.bilibili.pegasus.data.base

import com.bilibili.adcommon.data.AdInfo
import com.bilibili.pegasus.PegasusHolderData

interface b : PegasusHolderData {
    fun getAdInfo(): AdInfo?
    fun getCardType(): String?
    fun getCardGoto(): String?
    fun getUri(): String?
}

class h(private val items: List<PegasusHolderData>) {
    fun e(): List<PegasusHolderData> = items
}
