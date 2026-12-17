package com.srijeesolution.rojgaarwaala

import com.srijeesolution.rojgaarwaala.utils.NotificationGroups
import com.srijeesolution.rojgaarwaala.utils.NotificationGroups.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class NotificationGroupsTest {

    private fun at(y: Int, m: Int, d: Int, h: Int) =
        Calendar.getInstance().apply { set(y, m - 1, d, h, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    @Test
    fun `types fall under the right chip`() {
        assertEquals(Kind.WORK, NotificationGroups.kindOf("day_job_new"))
        assertEquals(Kind.WORK, NotificationGroups.kindOf("paper_cut_job"))
        assertEquals(Kind.ATTENDANCE, NotificationGroups.kindOf("attendance_missed_punch"))
        assertEquals(Kind.PAYMENT, NotificationGroups.kindOf("day_job_paid_question"))
        assertEquals(Kind.JOB, NotificationGroups.kindOf("job_application_status"))
        assertTrue(NotificationGroups.matches("anything", Kind.ALL))
    }

    @Test
    fun `day headings`() {
        val now = at(2026, 12, 17, 15)
        assertEquals("आज", NotificationGroups.dayLabel(at(2026, 12, 17, 1), now))
        assertEquals("कल", NotificationGroups.dayLabel(at(2026, 12, 16, 23), now))
        assertEquals("इस हफ़्ते", NotificationGroups.dayLabel(at(2026, 12, 13, 9), now))
        assertEquals("पहले", NotificationGroups.dayLabel(at(2026, 12, 1, 9), now))
        // Across the new year, 1 Jan is "कल" from 2 Jan.
        assertEquals("कल", NotificationGroups.dayLabel(at(2026, 12, 31, 9), at(2027, 1, 1, 9)))
    }

    @Test
    fun `short time words`() {
        val now = at(2026, 12, 17, 15)
        assertEquals("अभी", NotificationGroups.shortAgo(now - 10_000, now))
        assertEquals("2 मिनट", NotificationGroups.shortAgo(now - 120_000, now))
        assertEquals("3 घंटे", NotificationGroups.shortAgo(at(2026, 12, 17, 12), now))
        assertEquals("कल", NotificationGroups.shortAgo(at(2026, 12, 16, 12), now))
        assertEquals("4 दिन", NotificationGroups.shortAgo(at(2026, 12, 13, 12), now))
    }
}
