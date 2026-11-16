package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import java.time.LocalDate

/** Helpers for calling work back. */
object DayJobRebook {
    /**
     * The time to fill in: the old start time, unless that is too soon today. Then the first
     * half hour at least 2 hours away, so the 1½-hour rule does not refuse it; null when today is
     * too late for that.
     */
    fun startFor(date: LocalDate, before: String?): String? {
        val old = runCatching { java.time.LocalTime.parse(before?.take(5)) }.getOrNull() ?: java.time.LocalTime.of(9, 0)
        if (date != LocalDate.now()) return old.toString()
        val earliest = java.time.LocalTime.now().plusHours(2)
        if (earliest.isBefore(java.time.LocalTime.of(2, 0)) || earliest.isAfter(java.time.LocalTime.of(21, 0))) return null
        if (!old.isBefore(earliest)) return old.toString()
        val rounded = earliest.withSecond(0).withNano(0).let { if (it.minute % 30 == 0) it else it.plusMinutes((30 - it.minute % 30).toLong()) }
        return rounded.toString()
    }
}
