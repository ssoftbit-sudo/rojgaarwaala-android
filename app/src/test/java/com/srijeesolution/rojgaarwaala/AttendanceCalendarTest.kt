package com.srijeesolution.rojgaarwaala

import com.srijeesolution.rojgaarwaala.data.remote.model.AttendanceItem
import com.srijeesolution.rojgaarwaala.utils.AttendanceCalendar
import com.srijeesolution.rojgaarwaala.utils.AttendanceCalendar.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AttendanceCalendarTest {
    @Test
    fun `december 2026 starts on tuesday and colours days by status`() {
        val items = listOf(
            AttendanceItem(attendanceDate = "2026-12-01", status = "present"),
            AttendanceItem(attendanceDate = "2026-12-02", status = "absent"),
            AttendanceItem(attendanceDate = "2026-12-03", status = "half_day"),
            AttendanceItem(attendanceDate = "2026-12-04", status = "paid_leave"),
            AttendanceItem(attendanceDate = "2026-11-30", status = "present"),
        )
        val today = Calendar.getInstance().apply { clear(); set(2026, 11, 17) }
        val cells = AttendanceCalendar.cells(2026, 12, items, today)
        assertEquals(2, cells.takeWhile { it.day == null }.size)
        assertEquals(2 + 31, cells.size)
        assertEquals(listOf(Kind.PRESENT, Kind.ABSENT, Kind.HALF, Kind.LEAVE, Kind.NONE), cells.drop(2).take(5).map { it.kind })
        assertTrue(cells.first { it.day == 17 }.isToday)
    }
}
