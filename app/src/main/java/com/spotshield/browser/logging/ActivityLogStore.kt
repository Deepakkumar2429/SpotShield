package com.spotshield.browser.logging

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogCategory {
    PLAYBACK_STATE,
    TRACK_TRANSITION,
    INTERRUPTION,
    RECOVERY,
    BROWSER_LIFECYCLE,
    SHIELDS
}

data class ActivityLogEntry(
    val id: Long,
    val timestampMs: Long,
    val category: LogCategory,
    val trackName: String?,
    val playbackState: String,
    val message: String,
    val reason: String? = null,
    val recoveryAttempt: Int? = null,
    val recoverySuccess: Boolean? = null
) {
    fun formattedTime(): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        return sdf.format(Date(timestampMs))
    }
}

/**
 * Local-only diagnostic log store. Automatically redacts any sensitive tokens, cookies,
 * authorization headers, or query parameters before storing.
 */
class ActivityLogStore(private val maxEntries: Int = 500) {

    private val _logs = MutableStateFlow<List<ActivityLogEntry>>(emptyList())
    val logs: StateFlow<List<ActivityLogEntry>> = _logs.asStateFlow()

    private var nextId = 1L

    private val sensitivePattern = Regex(
        "(?i)(token|password|passwd|secret|cookie|authorization|bearer|code|session_id)=([^&\\s]+)"
    )

    fun add(
        category: LogCategory,
        playbackState: String,
        message: String,
        trackName: String? = null,
        reason: String? = null,
        recoveryAttempt: Int? = null,
        recoverySuccess: Boolean? = null,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val sanitizedMsg = sanitize(message)
        val sanitizedReason = reason?.let { sanitize(it) }
        val entry = ActivityLogEntry(
            id = nextId++,
            timestampMs = timestampMs,
            category = category,
            trackName = trackName?.take(120),
            playbackState = playbackState,
            message = sanitizedMsg,
            reason = sanitizedReason,
            recoveryAttempt = recoveryAttempt,
            recoverySuccess = recoverySuccess
        )
        _logs.update { current ->
            (listOf(entry) + current).take(maxEntries)
        }
    }

    fun clear() {
        _logs.value = emptyList()
    }

    fun sanitize(input: String): String {
        return sensitivePattern.replace(input) { match ->
            "${match.groupValues[1]}=[REDACTED]"
        }
    }
}
