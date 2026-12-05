package im.majo.mikufans.feats.hook

import im.majo.mikufans.SkipVideoAdMode
import im.majo.mikufans.feats.BilibiliSponsorBlock

internal fun effectiveSkipMode(
    source: BilibiliSponsorBlock.SegmentSource,
    configured: SkipVideoAdMode,
): SkipVideoAdMode =
    if (source == BilibiliSponsorBlock.SegmentSource.HISTORICAL_UNVERIFIED && configured == SkipVideoAdMode.AUTO_SKIP) {
        SkipVideoAdMode.MANUAL_SKIP
    } else {
        configured
    }
