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
}
