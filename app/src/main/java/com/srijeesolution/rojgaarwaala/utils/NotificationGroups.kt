package com.srijeesolution.rojgaarwaala.utils

import java.util.Calendar

/** Design 8k: the chips (सब · काम · हाज़िरी · पेमेंट · नौकरी) and the day headings. */
object NotificationGroups {

    enum class Kind(val label: String) { ALL("सब"), WORK("काम"), ATTENDANCE("हाज़िरी"), PAYMENT("पेमेंट"), JOB("नौकरी") }

    fun kindOf(type: String): Kind {
        val t = type.lowercase()
        return when {
            t.startsWith("attendance") -> Kind.ATTENDANCE
            "payment" in t || "paid" in t || "salary" in t || "wage" in t -> Kind.PAYMENT
            t.startsWith("day_job") || t == "paper_cut_job" -> Kind.WORK
            else -> Kind.JOB
        }
    }

    fun matches(type: String, chip: Kind) = chip == Kind.ALL || kindOf(type) == chip

    /** "आज", "कल", "इस हफ़्ते" or "पहले". */
    fun dayLabel(at: Long, now: Long = System.currentTimeMillis()): String {
        val days = dayIndex(now) - dayIndex(at)
        return when {
            days <= 0 -> "आज"
            days == 1L -> "कल"
            days < 7 -> "इस हफ़्ते"
            else -> "पहले"
        }
    }

    /** "अभी", "5 मिनट", "3 घंटे", "कल", "4 दिन". */
    fun shortAgo(at: Long, now: Long = System.currentTimeMillis()): String {
        if (at <= 0) return ""
        val min = (now - at).coerceAtLeast(0) / 60_000
        return when {
            min < 1 -> "अभी"
            min < 60 -> "$min मिनट"
            min < 24 * 60 && dayIndex(now) == dayIndex(at) -> "${min / 60} घंटे"
            dayIndex(now) - dayIndex(at) == 1L -> "कल"
            else -> "${dayIndex(now) - dayIndex(at)} दिन"
        }
    }

    private fun dayIndex(t: Long): Long {
        // Local midnight, counted in whole days, so a new year does not jump.
        val c = Calendar.getInstance().apply {
            timeInMillis = t
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return (c.timeInMillis + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)) / 86_400_000L
    }
}
