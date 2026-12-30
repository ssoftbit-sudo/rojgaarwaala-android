package com.srijeesolution.rojgaarwaala

import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import com.srijeesolution.rojgaarwaala.utils.ReelsPin
import org.junit.Assert.assertEquals
import org.junit.Test

class ReelsPinTest {
    @Test
    fun `top videos lead and are not repeated`() {
        val top = listOf(ReelItem(id = 5), ReelItem(id = 2))
        val feed = listOf(ReelItem(id = 2), ReelItem(id = 9), ReelItem(type = ReelItem.TYPE_STORY, id = 5))
        assertEquals(listOf(5, 2, 9, 5), ReelsPin.merge(top, feed).map { it.id })
    }

    @Test
    fun `the chosen video is always first and never twice`() {
        val old = ReelItem(id = 193, createdAt = "2025-11-28 07:06:31")
        val top = listOf(ReelItem(id = 5), ReelItem(id = 193))
        val feed = listOf(ReelItem(id = 9), ReelItem(id = 193), ReelItem(id = 5))
        assertEquals(listOf(193, 5, 9), ReelsPin.withPinned(old, top, feed).map { it.id })
        assertEquals(listOf(5, 193, 9), ReelsPin.withPinned(null, top, feed).map { it.id })
    }

    @Test
    fun `a later choice replaces the earlier one`() {
        ReelsPin.openAt(ReelItem(id = 7))
        ReelsPin.openAt(8)
        assertEquals(listOf(null, 8, 8), listOf(ReelsPin.openItem?.id, ReelsPin.openVideoId, ReelsPin.startId))
        ReelsPin.openAt(ReelItem(id = 7))
        assertEquals(listOf(7, null, 7), listOf(ReelsPin.openItem?.id, ReelsPin.openVideoId, ReelsPin.startId))
        ReelsPin.openItem = null
        ReelsPin.startId = null
    }

    @Test
    fun `a notification's video is found under either name`() {
        assertEquals(879, ReelsPin.videoIdOf(null, "879"))
        assertEquals(12, ReelsPin.videoIdOf("12", "12"))
        assertEquals(null, ReelsPin.videoIdOf("null", null, ""))
    }
}
