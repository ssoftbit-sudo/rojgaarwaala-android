package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import java.time.LocalDate

/** Helpers for calling work back. */
object DayJobRebook {
    /** Work can start this soon at the earliest (the server allows 30 minutes; a little spare). */
    private const val SOON_MINUTES = 35L

    /**
     * The time to fill in: the old start time, unless that is too soon today. Then the first
     * 5 minutes at least [SOON_MINUTES] away, so a booking cancelled during the day is filled
     * again at once; null when today is too late for that.
     */
    fun startFor(date: LocalDate, before: String?): String? {
        val old = runCatching { java.time.LocalTime.parse(before?.take(5)) }.getOrNull() ?: java.time.LocalTime.of(9, 0)
        if (date != LocalDate.now()) return old.toString()
        val now = java.time.LocalTime.now()
        val earliest = now.plusMinutes(SOON_MINUTES)
        if (earliest.isBefore(now) || earliest.isAfter(java.time.LocalTime.of(21, 0))) return null
        if (!old.isBefore(earliest)) return old.toString()
        val rounded = earliest.withSecond(0).withNano(0).let { if (it.minute % 5 == 0) it else it.plusMinutes((5 - it.minute % 5).toLong()) }
        return rounded.toString()
    }
}
