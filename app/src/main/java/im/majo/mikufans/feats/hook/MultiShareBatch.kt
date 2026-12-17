package im.majo.mikufans.feats.hook

/**
 * One recipient of a multi-recipient share, identified the way the host's
 * ShareContactItemModel identifies a private chat: type 1 plus the talker id.
 * The name is display-only and never used for identity or persistence.
 */
internal data class ShareTarget(
    val type: Int,
    val id: Long,
    val name: String,
) {
    val key: String = "$type:$id"

    companion object {
        const val PRIVATE_CHAT = 1

        fun of(type: Int, id: Long, name: String?): ShareTarget? =
            if (type == PRIVATE_CHAT && id > 0) ShareTarget(type, id, name?.trim().orEmpty()) else null
    }
}

internal enum class ShareOutcome { SENT, FAILED, UNKNOWN }

internal enum class BatchExit { SHARE_SUCCESS, KEEP_RESULTS }

/**
 * Pure decisions shared by the runtime hook and its JVM tests.
 *
 * A recipient is only addressable as a private chat whose receive id is the
 * selected talker id, and a receipt only confirms the exact code, type and id
 * that were dispatched. Everything else is not evidence of success.
 */
internal object MultiShareRules {
    fun conversationMatches(type: Int?, receiveId: Long?, target: ShareTarget): Boolean =
        type == ShareTarget.PRIVATE_CHAT && receiveId == target.id

    fun receiptConfirms(code: Int?, type: Int?, receiveId: Long?, target: ShareTarget): Boolean =
        code == RECEIPT_SUCCESS && conversationMatches(type, receiveId, target)

    /**
     * Only a non-empty batch whose every recipient is confirmed may report the
     * host's native share success. Failures, unknowns and still-pending targets
     * keep the per-recipient result view and its safe retry.
     */
    fun exitFor(summary: MultiShareSummary): BatchExit =
        if (summary.total > 0 && summary.sent == summary.total) {
            BatchExit.SHARE_SUCCESS
        } else {
            BatchExit.KEEP_RESULTS
        }

    const val RECEIPT_SUCCESS = 1
}

internal data class ShareAttempt(
    val target: ShareTarget,
    val attempt: Int,
    val outcome: ShareOutcome? = null,
    val detail: String? = null,
)

internal data class MultiShareSummary(
    val sent: Int,
    val failed: Int,
    val unknown: Int,
    val pending: Int,
) {
    val total: Int get() = sent + failed + unknown + pending
    val hasRetryable: Boolean get() = failed > 0
}

/**
 * In-window state for one multi-recipient share.
 *
 * A recipient is identified by [ShareTarget.key], so the same friend added
 * twice (native list plus the "more" contacts page) is only sent once.
 *
 * Exactly one attempt is in flight at a time: [next] refuses to hand out a
 * second target until [finish] accepts a receipt. A receipt is accepted only
 * for the dispatched target and attempt number, so a duplicate confirmation,
 * a late callback from an earlier attempt, or a callback that arrives after
 * [retryFailed] cannot be attributed to the new attempt. [retryFailed]
 * reopens explicit failures only and invalidates their old attempt numbers;
 * sent and unknown recipients are never retried.
 */
internal class MultiShareBatch(targets: List<ShareTarget> = emptyList()) {
    private val order = ArrayList<String>()
    private val attempts = LinkedHashMap<String, ShareAttempt>()
    private var inFlightKey: String? = null
    private var inFlightAttempt = 0

    init {
        targets.forEach(::add)
    }

    fun add(target: ShareTarget): Boolean {
        if (target.type != ShareTarget.PRIVATE_CHAT || target.id <= 0) return false
        if (attempts.containsKey(target.key)) return false
        attempts[target.key] = ShareAttempt(target, attempt = 0)
        order += target.key
        return true
    }

    val size: Int get() = order.size
    val inFlight: Boolean get() = inFlightKey != null

    fun targets(): List<ShareTarget> = order.map { attempts.getValue(it).target }

    fun attemptOf(target: ShareTarget): ShareAttempt? = attempts[target.key]

    fun position(target: ShareTarget): Int = order.indexOf(target.key) + 1

    /** First recipient without a result, handed out as a fresh attempt. */
    fun next(): ShareAttempt? {
        if (inFlightKey != null) return null
        val key = order.firstOrNull { attempts.getValue(it).outcome == null } ?: return null
        val current = attempts.getValue(key)
        val started = current.copy(attempt = current.attempt + 1, outcome = null, detail = null)
        attempts[key] = started
        inFlightKey = key
        inFlightAttempt = started.attempt
        return started
    }

    fun finish(target: ShareTarget, attempt: Int, outcome: ShareOutcome, detail: String? = null): Boolean {
        if (inFlightKey != target.key || inFlightAttempt != attempt) return false
        val current = attempts[target.key] ?: return false
        if (current.attempt != attempt || current.outcome != null) return false
        attempts[target.key] = current.copy(outcome = outcome, detail = detail)
        inFlightKey = null
        inFlightAttempt = 0
        return true
    }

    /** Reopens explicit failures only. Sent and unknown results are final. */
    fun retryFailed(): List<ShareTarget> {
        if (inFlightKey != null) return emptyList()
        val retry = ArrayList<ShareTarget>()
        order.forEach { key ->
            val current = attempts.getValue(key)
            if (current.outcome != ShareOutcome.FAILED) return@forEach
            // Bump the attempt now so a duplicate callback from the failed
            // attempt is rejected even before the retry is dispatched.
            attempts[key] = current.copy(attempt = current.attempt + 1, outcome = null, detail = null)
            retry += current.target
        }
        return retry
    }

    fun summary(): MultiShareSummary {
        var sent = 0
        var failed = 0
        var unknown = 0
        var pending = 0
        order.forEach {
            when (attempts.getValue(it).outcome) {
                ShareOutcome.SENT -> sent++
                ShareOutcome.FAILED -> failed++
                ShareOutcome.UNKNOWN -> unknown++
                null -> pending++
            }
        }
        return MultiShareSummary(sent, failed, unknown, pending)
    }

    fun lines(): List<String> = order.map { key ->
        val attempt = attempts.getValue(key)
        val label = when (attempt.outcome) {
            ShareOutcome.SENT -> "已发送"
            ShareOutcome.FAILED -> "失败"
            ShareOutcome.UNKNOWN -> "未确认"
            null -> "等待"
        }
        val detail = attempt.detail?.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
        "$label · ${attempt.target.name.ifBlank { attempt.target.id.toString() }}$detail"
    }
}
