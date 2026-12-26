package com.ammaclose.app.data

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class FamilyConnectionTest {
    private val monday = Instant.parse("2026-12-07T15:00:00Z")
    private val family = FamilyConnection().saveContact("Amma", "+91 98765 43210", monday)

    @Test fun onlyExplicitConfirmationRecordsACallOnce() {
        val attempted = family.startCall(monday)
        val id = attempted.pending!!.id
        assertTrue(attempted.calls.isEmpty())
        assertNull(attempted.lastCall)
        assertEquals(attempted, attempted.startCall(monday.plusSeconds(1)))
        assertEquals(attempted, attempted.resolveCall("wrong attempt", true))
        val declined = attempted.resolveCall(id, false)
        assertNull(declined.pending)
        assertTrue(declined.calls.isEmpty())
        val confirmed = attempted.resolveCall(id, true)
        assertEquals(monday, confirmed.lastCall)
        assertEquals(1, confirmed.calls.size)
        assertEquals(confirmed, confirmed.resolveCall(id, true))
    }

    @Test fun editingPreservesHistoryAndReplacingDoesNotAttributeOldCallsToNewContact() {
        val confirmed = family.confirmAt(monday)
        val edited = confirmed.saveContact("Mom", "+91 (98765) 43210", monday.plusSeconds(1))
        assertEquals(confirmed.contact!!.id, edited.contact!!.id)
        assertEquals(monday, edited.lastCall)
        val replacement = edited.saveContact("Dad", "+91 98765 43211", monday.plusSeconds(2))
        assertNull(replacement.lastCall)
        assertEquals(confirmed.calls, replacement.calls)
        assertNull(normalizedFamilyPhone("*123#"))
        assertNull(normalizedFamilyPhone("98,765"))
    }

    @Test fun streakCountsConsecutiveLocalWeeksAndToleratesAnOpenWeek() {
        val zone = ZoneId.of("Asia/Kolkata")
        val sundayUtc = Instant.parse("2026-12-13T19:00:00Z") // Monday in India.
        val connected = family.confirmAt(monday).confirmAt(sundayUtc).confirmAt(sundayUtc.plusSeconds(60))
        assertEquals(2, connected.weeklyStreak(Instant.parse("2026-12-15T12:00:00Z"), zone))
        assertEquals(2, connected.weeklyStreak(Instant.parse("2026-12-22T12:00:00Z"), zone))
        assertEquals(0, connected.weeklyStreak(Instant.parse("2026-12-29T12:00:00Z"), zone))
    }

    @Test fun remindersWaitThreeDaysHonorTheTimeAndBackOffAfterDelivery() {
        val enabled = family.copy(reminder = FamilyReminder(true, LocalTime.of(18, 0)))
        val threshold = monday.plusSeconds(3 * 24 * 60 * 60L)
        assertFalse(enabled.isOverdue(threshold.minusSeconds(1)))
        assertFalse(enabled.canNotify(threshold.minusSeconds(1)))
        assertTrue(enabled.isOverdue(threshold))
        assertTrue(enabled.canNotify(threshold))
        val first = Instant.parse("2026-12-10T18:00:00Z")
        assertEquals(first, enabled.nextReminderAt(monday, ZoneOffset.UTC))
        val notified = enabled.copy(remindedAt = first)
        assertFalse(notified.canNotify(first.plusSeconds(60)))
        assertEquals(Instant.parse("2026-12-13T18:00:00Z"), notified.nextReminderAt(first, ZoneOffset.UTC))
        val spoke = enabled.confirmAt(first.plusSeconds(60))
        assertFalse(spoke.isOverdue(first.plusSeconds(60)))
        assertNull(spoke.copy(reminder = FamilyReminder()).nextReminderAt(first, ZoneOffset.UTC))
        assertNull(FamilyConnection(reminder = enabled.reminder).nextReminderAt(first, ZoneOffset.UTC))
    }

    private fun FamilyConnection.confirmAt(time: Instant): FamilyConnection {
        val attempt = startCall(time)
        return attempt.resolveCall(attempt.pending!!.id, true)
    }
}
