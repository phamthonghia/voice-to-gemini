package com.example.voicetogemini

import java.util.Calendar
import java.util.Locale
import java.util.regex.Pattern

data class ParsedAlarm(
    val triggerAtMillis: Long,
    val label: String
)

object AlarmTimeParser {
    private val TIME_PATTERN: Pattern = Pattern.compile(
        """(?<!\d)([01]?\d|2[0-3])\s*(?:h|g|:)\s*([0-5]\d)?(?!\d)""",
        Pattern.CASE_INSENSITIVE
    )

    fun parseNextOccurrence(text: String, nowMillis: Long = System.currentTimeMillis()): ParsedAlarm? {
        val matcher = TIME_PATTERN.matcher(text)
        if (!matcher.find()) return null

        val hour = matcher.group(1)?.toIntOrNull() ?: return null
        val minute = matcher.group(2)?.toIntOrNull() ?: 0

        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis) add(Calendar.DAY_OF_YEAR, 1)
        }

        val label = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
        return ParsedAlarm(triggerAtMillis = cal.timeInMillis, label = label)
    }
}
