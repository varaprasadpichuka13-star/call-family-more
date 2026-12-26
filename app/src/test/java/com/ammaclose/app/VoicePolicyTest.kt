package com.ammaclose.app

import android.text.InputType.*
import android.view.inputmethod.EditorInfo
import org.junit.Assert.*
import org.junit.Test

class VoicePolicyTest {
    @Test fun nearestEdgeUsesUsableWidthAndBreaksTiesToTheRight() {
        val axis = MicAxis(20, 820)
        fun dock(x: Int) = axis.restore(micEdge(axis.fraction(x)))
        assertEquals(20, dock(419))
        assertEquals(20, dock(420))
        assertEquals(820, dock(421))
        assertEquals(20, dock(20))
        assertEquals(820, dock(820))
        assertEquals(20, MicAxis(20, 20).restore(micEdge(.75f)))
    }

    @Test fun oldFreePositionsStayDockedAfterRotationAndPanelExpansion() {
        for (axis in listOf(MicAxis(12, 760), MicAxis(12, 260))) {
            assertEquals(12, axis.restore(micEdge(.37f)))
            assertEquals(axis.restore(1f), axis.restore(micEdge(.76f)))
        }
    }

    @Test fun smallTapJitterDoesNotStartDrag() {
        assertFalse(exceedsTapRange(3f, -4f, 5))
        assertTrue(exceedsTapRange(-4f, 4f, 5))
    }

    @Test fun micFollowsFingerAndStaysInsideUsableScreen() {
        val axis = MicAxis(20, 820)
        assertEquals(320, axis.move(420, 100f))
        assertEquals(520, axis.move(420, -100f))
        assertEquals(20, axis.move(420, 2000f))
        assertEquals(820, axis.move(420, -2000f))
        assertEquals(420, axis.restore(axis.fraction(420)))
        assertEquals(210, MicAxis(10, 410).restore(axis.fraction(420)))
        assertEquals(20, MicAxis(20, 0).restore(0.8f))
    }

    @Test fun anchorsAboveKeyboardAndRejectsHiddenOrInvalidBounds() {
        assertEquals(992, VoicePolicy.bottomOffset(2400, 1600, 3f))
        assertEquals(800, VoicePolicy.bottomOffset(2400, 1792, 3f))
        assertNull(VoicePolicy.bottomOffset(2400, 2400, 3f))
        assertNull(VoicePolicy.bottomOffset(2400, 0, 3f))
        assertNull(VoicePolicy.bottomOffset(1080, 160, 3f))
    }

    @Test fun ordinaryProse() {
        for (variation in listOf(TYPE_TEXT_VARIATION_NORMAL, TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            TYPE_TEXT_VARIATION_LONG_MESSAGE, TYPE_TEXT_VARIATION_WEB_EDIT_TEXT)) {
            assertTrue(VoicePolicy.accepts(TYPE_CLASS_TEXT or variation or TYPE_TEXT_FLAG_MULTI_LINE,
                EditorInfo.IME_ACTION_SEND, "Message"))
        }
    }

    @Test fun restrictedFields() {
        for (type in listOf(TYPE_NULL, TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME,
            TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_WEB_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_URI)) {
            assertFalse(VoicePolicy.accepts(type, 0, ""))
        }
        assertFalse(VoicePolicy.accepts(TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, ""))
        for (hint in listOf("Enter PIN", "OTP", "Password", "Bank", "Verification code", "CVV", "పిన్")) {
            assertFalse(VoicePolicy.accepts(TYPE_CLASS_TEXT, 0, hint))
        }
    }

    @Test fun staleOrCancelledResultsCannotCommit() {
        val session = VoiceSession()
        val ticket = session.reset()
        session.reset()
        assertFalse(session.insert(ticket, true, "draft") { error("stale") })
    }

    @Test fun commitOnceWithoutControlCharacters() {
        val session = VoiceSession()
        val ticket = session.reset()
        val text = "అమ్మా, 5:30 · Ram"
        assertFalse(session.insert(ticket, false, text) { error("blocked") })
        for (bad in listOf("", " ", "send\n", "a\rb", "a\tb")) {
            assertFalse(session.insert(ticket, true, bad) { error("invalid") })
        }
        assertTrue(session.insert(ticket, true, text) { it == text })
        assertFalse(session.insert(ticket, true, text) { error("duplicate") })
    }

    @Test fun onlyOneCompletedDraftSavesAudio() {
        val session = VoiceSession()
        var saves = 0
        fun finish(ticket: Long) = finishHistory(
            session.insert(ticket, true, "draft") { true }, true, true
        ) { saves++ }
        val cancelled = session.reset()
        val current = session.reset()
        assertEquals(HistoryResult.REJECTED, finish(cancelled))
        assertEquals(HistoryResult.SAVED, finish(current))
        assertEquals(HistoryResult.REJECTED, finish(current))
        assertEquals(1, saves)
    }

    @Test fun historyRequiresBothPreferencesAndSuccessfulStorage() {
        for ((start, end) in listOf(false to true, true to false, false to false)) {
            assertEquals(HistoryResult.DISABLED, finishHistory(true, start, end) { fail() })
        }
        assertEquals(HistoryResult.SAVE_FAILED, finishHistory(true, true, true) { error("full") })
    }
}
