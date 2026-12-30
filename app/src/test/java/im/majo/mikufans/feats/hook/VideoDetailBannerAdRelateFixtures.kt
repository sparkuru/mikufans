package com.bilibili.ship.theseus.united.page.intro.module.relate

import com.bilibili.app.gemini.base.ui.RunningUIComponent

enum class RelateCardType { CM, GAME, AV, LIVE, UNKNOWN }

class t(var type: RelateCardType?, var throwOnType: Boolean = false) {
    fun t(): RelateCardType? {
        if (throwOnType) error("controlled failure")
        return type
    }
}

@Suppress("unused", "UNUSED_PARAMETER")
class DetailRelateService {
    private fun K(card: t): RunningUIComponent? = RunningUIComponent("cm")
    private fun S(card: t): RunningUIComponent? = RunningUIComponent("game")
    private fun I(card: t): RunningUIComponent? = RunningUIComponent("other")
}
