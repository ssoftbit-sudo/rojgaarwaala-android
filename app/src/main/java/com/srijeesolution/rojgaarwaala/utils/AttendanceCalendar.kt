package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.AttendanceItem
import java.util.Calendar

/** Month grid for हाज़िरी का हिसाब (Royal 8g ②): weeks start on Sunday. */
object AttendanceCalendar {
    enum class Kind { PRESENT, HALF, ABSENT, LEAVE, NONE }

    data class Cell(val day: Int?, val kind: Kind, val isToday: Boolean = false)

    val WEEK_DAYS = listOf(Lang.t("र", "S"), Lang.t("सो", "M"), Lang.t("मं", "T"), Lang.t("बु", "W"), Lang.t("गु", "T"), Lang.t("शु", "F"), Lang.t("श", "S"))

    fun kindOf(status: String?): Kind {
        val key = status?.trim()?.lowercase()?.replace('_', ' ') ?: return Kind.NONE
        return when {
            key == "present" -> Kind.PRESENT
            key == "half day" -> Kind.HALF
            key == "absent" -> Kind.ABSENT
            key.contains("leave") -> Kind.LEAVE
            else -> Kind.NONE
        }
    }

    /** Leading blanks for the first week, then one cell per day of the month. */
    fun cells(year: Int, month: Int, items: List<AttendanceItem>, today: Calendar = Calendar.getInstance()): List<Cell> {
        val byDay = items.mapNotNull { item ->
            val date = item.attendanceDate?.take(10) ?: return@mapNotNull null
            val parts = date.split("-")
            if (parts.size != 3 || parts[0].toIntOrNull() != year || parts[1].toIntOrNull() != month) return@mapNotNull null
            parts[2].toIntOrNull()?.let { it to kindOf(item.status ?: item.statusLabel) }
        }.toMap()
        val first = Calendar.getInstance().apply { clear(); set(year, month - 1, 1) }
        val blanks = first.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        val days = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val isThisMonth = today.get(Calendar.YEAR) == year && today.get(Calendar.MONTH) == month - 1
        return List(blanks) { Cell(null, Kind.NONE) } + (1..days).map { d ->
            Cell(d, byDay[d] ?: Kind.NONE, isThisMonth && today.get(Calendar.DAY_OF_MONTH) == d)
        }
    }
}
