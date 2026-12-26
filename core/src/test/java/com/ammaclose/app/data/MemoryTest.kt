package com.ammaclose.app.data

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MemoryTest {
    @get:Rule val folder = TemporaryFolder()
    private val legacy = """[{"id":"1","name":"Amma","created":1,"file":"one.m4a"}]"""

    @Test fun toggleAndReloadLegacyRecording() {
        val original = decodeMemories(legacy)
        assertTrue(original.inJar(true).isEmpty())
        val saved = decodeMemories(encodeMemories(original.toggling("1")))
        assertEquals(original.single().copy(favourite = true), saved.inJar(true).single())
        assertEquals(original, decodeMemories(encodeMemories(saved.toggling("1"))))
        assertEquals(saved, saved.toggling("missing"))
    }

    @Test fun jarKeepsChronologyAndHomePrioritisesFavourites() {
        val all = decodeMemories(encodeMemories((1..5).map {
            Memory("$it", "Note", "$it.m4a", it.toLong(), it == 1 || it == 3)
        }))
        assertEquals(listOf("5","4","3","2","1"), all.inJar(false).map { it.id })
        assertEquals(listOf("3","1"), all.inJar(true).map { it.id })
        assertEquals(listOf("3","1","5"), all.recentMemories().map { it.id })
        assertEquals(listOf("3","5","4"), all.toggling("1").recentMemories().map { it.id })
    }

    @Test fun deletingFavouriteOnlyRemovesSelectedFile() {
        val first = folder.newFile("one.m4a")
        val other = folder.newFile("other.m4a").apply { writeText("fixture") }
        val keep = Memory("2", "Other", other.name, 2)
        val items = decodeMemories(legacy).toggling("1") + keep
        val remaining = items.withoutRecording("1") { File(folder.root, it.fileName) }
        assertFalse(first.exists())
        assertEquals("fixture", other.readText())
        assertEquals(listOf(keep), decodeMemories(encodeMemories(remaining)))
    }
}
