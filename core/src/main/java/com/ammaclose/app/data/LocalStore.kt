package com.ammaclose.app.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Memory(val id: String, val name: String, val fileName: String, val createdAt: Long,
                  val favourite: Boolean = false)

fun List<Memory>.inJar(favouritesOnly: Boolean) = if (favouritesOnly) filter { it.favourite } else this

// The store already returns newest first. Keep that order within each group.
fun List<Memory>.recentMemories() = sortedByDescending { it.favourite }.take(3)

fun List<Memory>.toggling(id: String) = map {
    if (it.id == id) it.copy(favourite = !it.favourite) else it
}

internal fun decodeMemories(json: String): List<Memory> {
    val array = JSONArray(json)
    return List(array.length()) { index ->
        val item = array.getJSONObject(index)
        Memory(item.getString("id"), item.getString("name"), item.getString("file"),
            item.getLong("created"), item.optBoolean("favourite", false))
    }.sortedByDescending { it.createdAt }
}

internal fun encodeMemories(items: List<Memory>) = JSONArray().apply {
    items.forEach {
        put(JSONObject().put("id", it.id).put("name", it.name).put("file", it.fileName)
            .put("created", it.createdAt).put("favourite", it.favourite))
    }
}.toString()

internal fun List<Memory>.withoutRecording(id: String, resolve: (Memory) -> File?): List<Memory> {
    val target = firstOrNull { it.id == id } ?: return this
    if (resolve(target)?.delete() == false) return this
    return filterNot { it.id == id }
}

class LocalStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("amma_close", Context.MODE_PRIVATE)
    val audioDir = File(context.filesDir, "voice_jar").apply { mkdirs() }

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()
    var language: String
        get() = prefs.getString("language", "te") ?: "te"
        set(value) = prefs.edit().putString("language", value).apply()
    var dailyConversation: String?
        get() = prefs.getString("daily_conversation", null)
        set(value) = prefs.edit().putString("daily_conversation", value).apply()
    var assistantEnabled: Boolean
        get() = prefs.getBoolean("assistant", true)
        set(value) = prefs.edit().putBoolean("assistant", value).apply()
    var saveHistory: Boolean
        get() = prefs.getBoolean("save_voice_history", true)
        set(value) = prefs.edit().putBoolean("save_voice_history", value).apply()

    fun observeMemories(update: () -> Unit): () -> Unit {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "memories") update()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun saveAssistantRecording(source: File, title: String = "") {
        require(source.isFile && source.length() > 0)
        val destination = File(audioDir, "${UUID.randomUUID()}.m4a")
        check(source.renameTo(destination))
        try {
            val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
            add(destination, title.ifBlank { "Voice note · $time" })
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
    }

    var floatingEnabled: Boolean
        get() = prefs.getBoolean("floating", false)
        set(value) = prefs.edit().putBoolean("floating", value).apply()
    fun memories(): List<Memory> = runCatching {
        stored().filter { file(it) != null }
    }.getOrDefault(emptyList())

    // Never replace an unreadable index with the empty UI fallback.
    private fun stored() = decodeMemories(prefs.getString("memories", "[]") ?: "[]")
    private fun save(items: List<Memory>) {
        prefs.edit().putString("memories", encodeMemories(items)).apply()
    }

    fun toggleFavourite(id: String) = save(stored().toggling(id))

    fun add(file: File, name: String): Memory {
        require(file.canonicalFile.parentFile == audioDir.canonicalFile)
        val memory = Memory(UUID.randomUUID().toString(), name, file.name, System.currentTimeMillis())
        save(stored() + memory)
        return memory
    }

    fun import(uri: Uri, displayName: String): Memory {
        val file = File(audioDir, "${UUID.randomUUID()}.audio")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use(input::copyTo) }
                ?: error("Unable to read selected audio")
            return add(file, displayName)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    fun file(memory: Memory): File? = File(audioDir, memory.fileName).takeIf {
        it.canonicalFile.parentFile == audioDir.canonicalFile && it.isFile
    }
    fun rename(id: String, name: String) = save(stored().map { if (it.id == id) it.copy(name = name.trim()) else it })
    fun delete(id: String) {
        val items = stored()
        save(items.withoutRecording(id, ::file))
    }
    fun clearAudio() { memories().forEach { file(it)?.delete() }; save(emptyList()) }
}

