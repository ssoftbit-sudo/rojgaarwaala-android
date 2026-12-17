package com.srijeesolution.rojgaarwaala

import com.srijeesolution.rojgaarwaala.utils.DayJobFormat
import com.srijeesolution.rojgaarwaala.utils.DayJobFormat.MyTab
import org.junit.Assert.assertEquals
import org.junit.Test

class DayJobMyTabTest {
    @Test
    fun `jobs go to the right tab`() {
        assertEquals(MyTab.LIVE, DayJobFormat.myTab("open", "accepted"))
        assertEquals(MyTab.LIVE, DayJobFormat.myTab("closed", "accepted"))
        assertEquals(MyTab.DONE, DayJobFormat.myTab("completed", "accepted"))
        assertEquals(MyTab.CANCELLED, DayJobFormat.myTab("cancelled", "accepted"))
        assertEquals(MyTab.CANCELLED, DayJobFormat.myTab("open", "cancelled"))
        assertEquals(MyTab.CANCELLED, DayJobFormat.myTab("closed", "no_show"))
    }
}
