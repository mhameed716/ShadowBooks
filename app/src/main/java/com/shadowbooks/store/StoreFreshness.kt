package com.shadowbooks.store

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Decides whether the store should show its red "New" badge for an entry.
 * Catalog dates are UTC yyyy-MM-dd values; using UTC epoch days keeps the
 * 14-day window identical across device time zones and Android API levels.
 */
internal object StoreFreshness {
    private const val MILLIS_PER_DAY = 86_400_000L
    private val datePattern = Regex("\\d{4}-\\d{2}-\\d{2}")

    fun hasNewBadge(added: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!datePattern.matches(added)) return false
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val addedDate = try {
            parser.parse(added)
        } catch (e: Exception) {
            null
        } ?: return false
        if (parser.format(addedDate) != added) return false

        val daysSinceAdded = nowMillis / MILLIS_PER_DAY - addedDate.time / MILLIS_PER_DAY
        return daysSinceAdded in 0L until 14L
    }
}
