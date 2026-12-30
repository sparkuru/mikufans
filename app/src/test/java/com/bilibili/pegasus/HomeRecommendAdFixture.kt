package com.bilibili.pegasus

enum class BizType { NORMAL, AD }

class HolderStyle {
    fun isSmallCard(): Boolean = false
}

interface PegasusHolderData {
    fun getHolderType(): String?
    fun getBizType(): BizType
    fun getHolderStyle(): HolderStyle?
}
