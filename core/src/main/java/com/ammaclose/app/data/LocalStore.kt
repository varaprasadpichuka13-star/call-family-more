package com.ammaclose.app.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Memory(val id: String, val name: String, val fileName: String, val createdAt: Long)

class LocalStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("amma_close", Context.MODE_PRIVATE)
    val audioDir = File(context.filesDir, "voice_jar").apply { mkdirs() }

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()
    var language: String
        get() = prefs.getString("language", "te") ?: "te"
        set(value) = prefs.edit().putString("language", value).apply()
    var assistantEnabled: Boolean
        get() = prefs.getBoolean("assistant", true)
        set(value) = prefs.edit().putBoolean("assistant", value).apply()
    var floatingEnabled: Boolean
        get() = prefs.getBoolean("floating", false)
        set(value) = prefs.edit().putBoolean("floating", value).apply()
    var familyName: String
        get() = prefs.getString("family_name", "") ?: ""
        set(value) = prefs.edit().putString("family_name", value).apply()
    var familyPhone: String
        get() = prefs.getString("family_phone", "") ?: ""
        set(value) = prefs.edit().putString("family_phone", value).apply()

    fun memories(): List<Memory> = runCatching {
        val array = JSONArray(prefs.getString("memories", "[]"))
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            Memory(item.getString("id"), item.getString("name"), item.getString("file"), item.getLong("created"))
        }.filter { File(audioDir, it.fileName).isFile }.sortedByDescending { it.createdAt }
    }.getOrDefault(emptyList())

    private fun save(items: List<Memory>) {
        val array = JSONArray()
        items.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("file", it.fileName).put("created", it.createdAt)) }
        prefs.edit().putString("memories", array.toString()).apply()
    }

    fun add(file: File, name: String): Memory {
        require(file.canonicalFile.parentFile == audioDir.canonicalFile)
        val memory = Memory(UUID.randomUUID().toString(), name, file.name, System.currentTimeMillis())
        save(memories() + memory)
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
    fun rename(id: String, name: String) = save(memories().map { if (it.id == id) it.copy(name = name.trim()) else it })
    fun delete(id: String) {
        memories().firstOrNull { it.id == id }?.let { file(it)?.delete() }
        save(memories().filterNot { it.id == id })
    }
    fun clearAudio() { memories().forEach { file(it)?.delete() }; save(emptyList()) }
}

