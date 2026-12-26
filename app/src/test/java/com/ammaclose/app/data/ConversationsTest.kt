package com.ammaclose.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ConversationsTest {
    private val day = LocalDate.of(2026, 12, 25)
    private val service = BundledConversations

    @Test fun restartAndRollover() {
        val first = service.pick(day, null)
        assertEquals(first, service.pick(day, "bad:999"))
        val another = service.pick(day, "$day:$first", true)
        assertNotEquals(first, another)
        assertEquals(another, service.pick(day, "$day:$another"))
        assertNotEquals(another, service.pick(day.plusDays(1), "$day:$another"))
    }

    @Test fun everyPromptHasTwoLanguagesAndOfflineSpeech() = runBlocking {
        val mock = MockCloseServices().conversations
        val gateway = GatewayServices("https://example.invalid", "a".repeat(64)).conversations
        assertSame(mock, gateway)
        val seen = mutableSetOf<String>()
        var index = service.pick(day, null)
        repeat(12) {
            val english = mock.generate(StarterRequest(day, "en"), index)
            val telugu = gateway.generate(StarterRequest(day, "te"), index)
            assertEquals("en-IN", english.languageTag)
            assertEquals("te-IN", telugu.languageTag)
            assertTrue(telugu.text.any { it in 'ఀ'..'౿' })
            for (prompt in listOf(english, telugu)) {
                assertTrue(prompt.text.isNotBlank() && seen.add(prompt.text))
                assertEquals(StarterSpeech.Offline(prompt), gateway.synthesize(prompt))
            }
            index = service.pick(day, "$day:$index", true)
        }
        assertEquals(service.pick(day, null), index)
    }
}
