package com.ammaclose.app.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MemoryTitleTest {
    @Test fun simulatedTitlesUseTheExistingTranscript() = runBlocking {
        val service = MockCloseServices()
        assertFalse(service.live)
        assertEquals("[Demo] Calling Amma tonight", service.title(service.transcribe(File("sample.m4a"))))
        assertEquals("[Demo] Birthday wishes", service.title("Happy birthday!"))
        assertEquals("[Demo] Family recipe", service.title("Here is my recipe"))
    }
}
