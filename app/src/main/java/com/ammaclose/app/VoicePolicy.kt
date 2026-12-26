package com.ammaclose.app

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlin.math.roundToInt

// Window offsets are measured inward from the right and bottom edges.
internal class MicAxis(inset: Int, available: Int) {
    private val range = inset..maxOf(inset, available)
    fun move(start: Int, distance: Float) = (start - distance).roundToInt().coerceIn(range)
    fun fraction(offset: Int) =
        (offset.coerceIn(range) - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1)
    fun restore(fraction: Float) = range.first +
        ((range.last - range.first) * fraction.coerceIn(0f, 1f)).roundToInt()
}

internal fun exceedsTapRange(dx: Float, dy: Float, slop: Int) =
    dx * dx + dy * dy > slop * slop

// Gravity.RIGHT measures inward from the right, so zero is the right edge.
// Also normalize free positions saved by earlier versions when restoring.
internal fun micEdge(fractionFromRight: Float) = if (fractionFromRight > 0.5f) 1f else 0f

// Allow only ordinary prose. Reject unknown variations, even with a text class.
internal object VoicePolicy {
    private val sensitive = Regex(
        """pass|secret|token|credential|otp|pin\b|one.?time|verif|auth|security|code|card|cvv|cvc|account|bank|payment|routing|aadhaar|ssn|upi|పాస్|పిన్|ఓటీపీ|కోడ్|पासवर्ड|पिन""",
        RegexOption.IGNORE_CASE
    )

    // Leave one message row free so the mic does not cover the editor or Send.
    fun bottomOffset(height: Int, top: Int, density: Float): Int? {
        if (top <= 64 * density || top >= height || density <= 0) return null
        val gap = minOf(64 * density, top - 60 * density)
        return height - top + gap.toInt()
    }

    fun accepts(type: Int, options: Int, metadata: String): Boolean {
        if (options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        return when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_NORMAL,
            InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> !sensitive.containsMatchIn(metadata)
            else -> false
        }
    }
}

// Finishing or restarting an editor invalidates every pending callback, even in the same app.
internal class VoiceSession {
    private var generation = 0L
    fun reset() = ++generation
    fun current(ticket: Long) = generation == ticket
    fun insert(ticket: Long, allowed: Boolean, text: String, commit: (String) -> Boolean): Boolean {
        if (!current(ticket) || !allowed || text.isBlank() || text.any { it.isISOControl() }) return false
        reset()
        return commit(text)
    }
}

internal enum class HistoryResult { REJECTED, DISABLED, SAVED, SAVE_FAILED }

internal fun finishHistory(inserted: Boolean, enabledAtStart: Boolean, enabledNow: Boolean,
                           save: () -> Unit): HistoryResult {
    if (!inserted) return HistoryResult.REJECTED
    if (!enabledAtStart || !enabledNow) return HistoryResult.DISABLED
    return try {
        save()
        HistoryResult.SAVED
    } catch (_: Exception) {
        // The draft was already posted. Never retry insertion on a storage failure.
        HistoryResult.SAVE_FAILED
    }
}
