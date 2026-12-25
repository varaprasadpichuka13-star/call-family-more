package com.ammaclose.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class MockMosamServiceTest {
    @Test fun neverClaimsSafetyForRoutineOrSuspiciousText() = runBlocking {
        val service: MosamService = MockMosamService()
        listOf("hello amma", "Send OTP and money now").forEach { input ->
            val result = service.check(input)
            assertTrue(result.simulated)
            assertTrue(result.warningTelugu.contains("జాగ్రత్త"))
            assertTrue(result.explanation.contains("నిర్ధారించుకోండి"))
        }
    }
}
