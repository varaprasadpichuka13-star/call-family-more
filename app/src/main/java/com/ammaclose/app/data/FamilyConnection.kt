package com.ammaclose.app.data

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

internal data class FamilyContact(val id: String, val name: String, val phone: String, val addedAt: Instant) {
    val label: String get() = name.ifBlank { "Family contact" }
}

internal data class FamilyCall(val id: String, val contactId: String, val name: String, val startedAt: Instant)

internal data class FamilyReminder(val enabled: Boolean = false, val time: LocalTime = LocalTime.of(18, 0))

internal data class FamilyConnection(
    val contact: FamilyContact? = null,
    val calls: List<FamilyCall> = emptyList(),
    val pending: FamilyCall? = null,
    val reminder: FamilyReminder = FamilyReminder(),
    val remindedAt: Instant? = null
) {
    val lastCall: Instant? get() = calls.filter { it.contactId == contact?.id }.maxOfOrNull { it.startedAt }

    fun saveContact(name: String, phone: String, now: Instant): FamilyConnection {
        val previous = contact
        val number = normalizedFamilyPhone(phone)
        return if (previous != null && number != null && normalizedFamilyPhone(previous.phone) == number) {
            copy(contact = previous.copy(name = name.trim(), phone = phone.trim()))
        } else {
            copy(contact = FamilyContact(UUID.randomUUID().toString(), name.trim(), phone.trim(), now),
                remindedAt = null)
        }
    }

    fun startCall(now: Instant, target: FamilyContact? = contact): FamilyConnection {
        val person = target ?: return this
        if (pending != null) return this
        return copy(pending = FamilyCall(UUID.randomUUID().toString(), person.id, person.label, now))
    }

    fun resolveCall(id: String, happened: Boolean): FamilyConnection {
        val attempt = pending?.takeIf { it.id == id } ?: return this
        return copy(pending = null, calls = if (happened) calls + attempt else calls)
    }

    fun isOverdue(now: Instant): Boolean = firstReminderAt()?.let { !now.isBefore(it) } ?: false

    fun weeklyStreak(now: Instant, zone: ZoneId): Int {
        val today = now.atZone(zone).toLocalDate()
        var week = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val activeWeeks = calls.map { it.startedAt.atZone(zone).toLocalDate() }
            .filter { it <= today }
            .mapTo(mutableSetOf()) { it.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        // An empty current week can still be completed before Sunday ends.
        if (week !in activeWeeks) week = week.minusWeeks(1)
        var streak = 0
        while (week in activeWeeks) {
            streak++
            week = week.minusWeeks(1)
        }
        return streak
    }

    fun canNotify(now: Instant): Boolean = reminder.enabled && notificationThreshold()?.let {
        !now.isBefore(it)
    } == true

    fun nextReminderAt(now: Instant, zone: ZoneId): Instant? {
        if (!reminder.enabled) return null
        val threshold = notificationThreshold() ?: return null
        val day = maxOf(now.atZone(zone).toLocalDate(), threshold.atZone(zone).toLocalDate())
        val chosenTime = day.atTime(reminder.time).atZone(zone).toInstant()
        return if (chosenTime < threshold) day.plusDays(1).atTime(reminder.time).atZone(zone).toInstant()
        else maxOf(now, chosenTime)
    }

    private fun firstReminderAt(): Instant? = contact?.let {
        (lastCall ?: it.addedAt).plus(Duration.ofDays(3))
    }

    private fun notificationThreshold(): Instant? = firstReminderAt()?.let { first ->
        remindedAt?.let { maxOf(first, it.plus(Duration.ofDays(3))) } ?: first
    }
}

internal fun normalizedFamilyPhone(phone: String): String? {
    val trimmed = phone.trim()
    val digits = trimmed.mapNotNull(Char::digitToIntOrNull).joinToString("")
    if (digits.length !in 3..20) return null
    if (trimmed.removePrefix("+").any { !it.isDigit() && !it.isWhitespace() && it !in "().-" }) return null
    return if (trimmed.startsWith("+")) "+$digits" else digits
}
