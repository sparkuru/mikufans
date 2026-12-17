package im.majo.mikufans.feats.hook

/** International 3.20.4 repeats the same status in the result code and share_result. */
internal enum class ForwardOutcome {
    CANCELLED, SENT, UNCONFIRMED;

    companion object {
        fun from(code: Int?, reply: Int?): ForwardOutcome = when {
            code == 1 && reply == 1 -> SENT
            code == 0 && (reply == null || reply == 0) -> CANCELLED
            else -> UNCONFIRMED
        }
    }
}
