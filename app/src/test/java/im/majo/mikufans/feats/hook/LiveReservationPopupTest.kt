package im.majo.mikufans.feats.hook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveReservationPopupTest {
    private enum class RequestType {
        NONE, WATCH_TIME_REACH, ATTENTION_ANCHOR, JOIN_ROOM, BROADCAST, CLOSE_LIVE_VIEW, UNKNOWN,
    }

    @Test
    fun automaticResponsesAreFilteredEvenWhenTheyArriveAroundAManualResponse() {
        assertTrue(isAutomaticReservationPopup(RequestType.JOIN_ROOM, manual = false, showDetail = true))
        assertFalse(isAutomaticReservationPopup(RequestType.NONE, manual = true, showDetail = true))
        assertTrue(isAutomaticReservationPopup(RequestType.ATTENTION_ANCHOR, manual = false, showDetail = true))
        assertTrue(isAutomaticReservationPopup(RequestType.WATCH_TIME_REACH, manual = false, showDetail = true))
        assertTrue(isAutomaticReservationPopup(RequestType.BROADCAST, manual = false, showDetail = true))
    }

    @Test
    fun manualAmbiguousAndNonPopupResponsesStayWithTheHost() {
        assertFalse(isAutomaticReservationPopup(RequestType.JOIN_ROOM, manual = true, showDetail = true))
        assertFalse(isAutomaticReservationPopup(RequestType.NONE, manual = false, showDetail = true))
        assertFalse(isAutomaticReservationPopup(RequestType.JOIN_ROOM, manual = false, showDetail = false))
        assertFalse(isAutomaticReservationPopup(RequestType.CLOSE_LIVE_VIEW, manual = false, showDetail = true))
        assertFalse(isAutomaticReservationPopup(RequestType.UNKNOWN, manual = false, showDetail = true))
        assertFalse(isAutomaticReservationPopup(null, manual = false, showDetail = true))
    }
}
