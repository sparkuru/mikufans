package com.bilibili.pegasus.promo.index

import com.bilibili.pegasus.api.model.BasicIndexItem

class IndexFeedFragmentV2 {
    var received: List<BasicIndexItem>? = null
    private fun lC(items: List<BasicIndexItem>) { received = items }
    private fun DB(items: List<BasicIndexItem>) {
        (items as MutableList<BasicIndexItem>).clear()
        received = items
    }
}
