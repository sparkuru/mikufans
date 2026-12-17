package im.majo.mikufans.feats.hook

internal object OriginalCopyGuard {
    private val allowed = ThreadLocal<Boolean>()
    private val dynamicLink = ThreadLocal<Boolean>()

    fun isAllowed(): Boolean = allowed.get() == true

    fun isDynamicLink(): Boolean = dynamicLink.get() == true

    fun <T> allow(block: () -> T): T {
        val previous = allowed.get()
        allowed.set(true)
        return try {
            block()
        } finally {
            if (previous == null) allowed.remove() else allowed.set(previous)
        }
    }

    /** A write can return normally while the previous clip remains in place. */
    fun writeDynamicLink(link: String, write: (String) -> Unit, read: () -> CharSequence?) {
        preserveDynamicLink { write(link) }
        // Never include either value in an error message.
        check(read()?.toString() == link) { "Clipboard write unconfirmed" }
    }

    fun <T> preserveDynamicLink(block: () -> T): T {
        val previous = dynamicLink.get()
        dynamicLink.set(true)
        return try {
            allow(block)
        } finally {
            if (previous == null) dynamicLink.remove() else dynamicLink.set(previous)
        }
    }
}
