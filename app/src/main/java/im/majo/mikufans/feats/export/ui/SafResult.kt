package im.majo.mikufans.feats.export.ui

/** Result of one system document-picker round trip. */
internal enum class SafOutcome {
    ACCEPTED,
    CANCELLED,
    INVALID,
}

/**
 * Classifies a document-picker result without touching Android types.
 *
 * The values are the platform constants (`Activity.RESULT_OK == -1`,
 * `Activity.RESULT_CANCELED == 0`, `Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0x2`).
 * Only a new `content` document with write access is accepted; anything else is
 * reported as cancelled or invalid instead of being written to on a guess.
 *
 * A flag value of 0 is treated as "provider did not report flags" because some
 * document providers omit them; the caller still has to open the descriptor with
 * `rw` before any media is written.
 */
internal object SafResultClassifier {
    const val RESULT_OK = -1
    const val RESULT_CANCELED = 0
    const val FLAG_GRANT_WRITE_URI_PERMISSION = 0x00000002

    fun classify(resultCode: Int, scheme: String?, writePermissionFlags: Int?): SafOutcome {
        if (resultCode == RESULT_CANCELED) return SafOutcome.CANCELLED
        if (resultCode != RESULT_OK) return SafOutcome.INVALID
        if (scheme != "content") return SafOutcome.INVALID
        if (writePermissionFlags != null && writePermissionFlags != 0 &&
            writePermissionFlags and FLAG_GRANT_WRITE_URI_PERMISSION == 0
        ) {
            return SafOutcome.INVALID
        }
        return SafOutcome.ACCEPTED
    }
}
