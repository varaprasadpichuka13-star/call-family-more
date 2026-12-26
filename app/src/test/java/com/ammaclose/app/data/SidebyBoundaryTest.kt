package com.ammaclose.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SidebyBoundaryTest {
    @Test fun sundayToMondayAcrossNewYearDependsOnLocalCalendar() {
        val a = Instant.parse("2022-01-02T18:29:59Z")
        val b = a.plusSeconds(1)
        val calls = listOf(a,b).mapIndexed { i,t -> FamilyCall("$i", "one", "Fixture", t) }
        val family = FamilyConnection(calls = calls)
        assertEquals(2, family.weeklyStreak(b, ZoneId.of("Asia/Kolkata")))
        assertEquals(1, family.weeklyStreak(b, ZoneOffset.UTC))
        assertEquals(1, family.weeklyStreak(a, ZoneId.of("Asia/Kolkata")))
    }

    @Test fun reminderNeverRunsBeforeThresholdEvenWhenClockSkipsAnHour() {
        val base = Instant.parse("2026-03-05T06:00:00Z")
        val family = FamilyConnection().saveContact("Fixture", "5550100", base)
            .copy(reminder = FamilyReminder(true, LocalTime.of(2,30)))
        val zone = ZoneId.of("America/New_York")
        val next = family.nextReminderAt(base, zone)!!
        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), next)
        assertTrue(family.canNotify(next))
        assertFalse(family.canNotify(base.plusSeconds(259199)))
        assertEquals(next.plusSeconds(600), family.nextReminderAt(next.plusSeconds(600), zone))
    }

    @Test fun localizedDigitsAreDialableAndControlSequencesRejected() {
        assertEquals("+915550100", normalizedFamilyPhone("+౯౧ (౫౫౫) ౦౧౦౦"))
        listOf("12", "12;345", "91+555", "123#456", "5".repeat(21)).forEach {
            assertNull(normalizedFamilyPhone(it))
        }
    }

    @Test fun languageRoundTripKeepsChosenPromptUntilLeapDayEnds() {
        val day = LocalDate.of(2028,2,29)
        val service = BundledConversations
        val saved = "$day:11"
        fun prompt(language: String) = service.localPrompt(StarterRequest(day,language), service.pick(day,saved))
        val te = prompt("te")
        assertNotEquals(te.text, prompt("en").text)
        assertEquals(te, prompt("te"))
        assertEquals(0, service.pick(day.plusDays(1), saved))
    }

    @Test fun invalidSessionAndOriginFailBeforeNetwork() {
        val token = "a".repeat(64)
        for (url in listOf("http://example.invalid","https://u@example.invalid","https://example.invalid/sub","https://example.invalid/?x=1")) {
            assertThrows(IllegalArgumentException::class.java) { GatewayServices(url,token) }
        }
        assertThrows(IllegalArgumentException::class.java) { GatewayServices("https://example.invalid","bad") }
    }

    @Test fun previewSpeechFailsExplicitlyAndNeverReturnsFakeAudio() {
        assertThrows(ServiceFailure::class.java) { runBlocking { MockCloseServices().speak("fixture") } }
    }
}
