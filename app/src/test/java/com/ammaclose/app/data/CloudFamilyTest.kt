package com.ammaclose.app.data

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class CloudFamilyTest {
    private val now = Instant.parse("2026-12-26T09:00:00Z")

    @Test fun availabilityRequiresFreshFutureData() {
        assertTrue(available(now.plusSeconds(1), now, true))
        assertFalse(available(null, now, true))
        assertFalse(available(now, now, true))
        assertFalse(available(now.plusSeconds(60), now, false))
    }

    @Test fun pendingExpiresWithoutAnotherWrite() {
        val request = CallRequest("fixture", true, "pending", now)
        assertEquals("pending", request.state(now.minusSeconds(1)))
        assertEquals("expired", request.state(now))
        assertEquals("accepted", request.copy(status = "accepted").state(now))
    }

    @Test fun linkedCallKeepsLocalContactAndRequiresConfirmation() {
        val saved = FamilyConnection().saveContact("Local", "5550100", now)
        val linked = FamilyContact("linked", "Peer", "+15550101", now)
        val attempt = saved.startCall(now, linked)
        assertEquals(saved.contact, attempt.contact)
        assertTrue(attempt.calls.isEmpty())
        val id = attempt.pending!!.id
        assertEquals(saved, attempt.resolveCall(id, false))
        val confirmed = attempt.resolveCall(id, true)
        assertEquals("linked", confirmed.calls.single().contactId)
        assertNull(confirmed.lastCall)
    }

    @Test fun checksCodesAndPhoneNumbers() {
        assertTrue(validInvite("0aBF".repeat(8)))
        assertFalse(validInvite("a".repeat(31)))
        assertFalse(validInvite("x".repeat(32)))
        assertTrue(validSharedPhone("+15550101"))
        listOf("5550101", "+05550101", "+15550101;1", "+15550101#").forEach {
            assertFalse(validSharedPhone(it))
        }
    }
}
