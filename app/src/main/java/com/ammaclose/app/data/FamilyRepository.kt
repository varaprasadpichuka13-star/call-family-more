package com.ammaclose.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime
import java.util.UUID

internal interface FamilyRepository {
    fun read(now: Instant): FamilyConnection
    fun save(connection: FamilyConnection)
}

internal class LocalFamilyRepository(context: Context) : FamilyRepository {
    private val prefs = context.getSharedPreferences("amma_close", Context.MODE_PRIVATE)

    override fun read(now: Instant): FamilyConnection {
        val phone = prefs.getString("family_phone", "").orEmpty()
        val contact = phone.takeIf(String::isNotBlank)?.let {
            val savedId = prefs.getString("family_contact_id", null)
            val id = savedId ?: UUID.randomUUID().toString()
            val addedAt = if (savedId == null) now else
                Instant.ofEpochMilli(prefs.getLong("family_contact_added", now.toEpochMilli()))
            if (savedId == null) prefs.edit().putString("family_contact_id", id)
                .putLong("family_contact_added", addedAt.toEpochMilli()).apply()
            FamilyContact(id, prefs.getString("family_name", "").orEmpty(), phone, addedAt)
        }
        val calls = JSONArray(prefs.getString("family_confirmed_calls", "[]"))
        return FamilyConnection(
            contact = contact,
            calls = List(calls.length()) { calls.getJSONObject(it).toCall() },
            pending = prefs.getString("family_pending_call", null)?.let { JSONObject(it).toCall() },
            reminder = FamilyReminder(
                prefs.getBoolean("family_reminders_enabled", false),
                LocalTime.MIDNIGHT.plusMinutes(prefs.getInt("family_reminder_minute", 18 * 60).toLong())
            ),
            remindedAt = prefs.getLong("family_reminded_at", 0).takeIf { it != 0L }?.let(Instant::ofEpochMilli)
        )
    }

    override fun save(connection: FamilyConnection) {
        val contact = connection.contact
        val calls = JSONArray()
        connection.calls.forEach { calls.put(it.toJson()) }
        prefs.edit()
            .putString("family_name", contact?.name)
            .putString("family_phone", contact?.phone)
            .putString("family_contact_id", contact?.id)
            .putLong("family_contact_added", contact?.addedAt?.toEpochMilli() ?: 0)
            .putString("family_confirmed_calls", calls.toString())
            .putString("family_pending_call", connection.pending?.toJson()?.toString())
            .putBoolean("family_reminders_enabled", connection.reminder.enabled)
            .putInt("family_reminder_minute", connection.reminder.time.toSecondOfDay() / 60)
            .putLong("family_reminded_at", connection.remindedAt?.toEpochMilli() ?: 0)
            .apply()
    }

    private fun FamilyCall.toJson() = JSONObject().put("id", id).put("contact", contactId)
        .put("name", name).put("started", startedAt.toEpochMilli())

    private fun JSONObject.toCall() = FamilyCall(
        getString("id"), getString("contact"), getString("name"), Instant.ofEpochMilli(getLong("started"))
    )
}
