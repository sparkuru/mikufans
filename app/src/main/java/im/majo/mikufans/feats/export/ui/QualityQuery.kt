package im.majo.mikufans.feats.export.ui

import java.util.concurrent.atomic.AtomicBoolean

/** Main-thread ownership of a cancellable metadata query and its late callbacks. */
internal class QualityQuery {
    private var current: AtomicBoolean? = null

    fun begin(): AtomicBoolean {
        cancel()
        return AtomicBoolean(false).also { current = it }
    }

    fun accepts(token: AtomicBoolean): Boolean = current === token && !token.get()

    fun cancel() {
        current?.set(true)
        current = null
    }
}
