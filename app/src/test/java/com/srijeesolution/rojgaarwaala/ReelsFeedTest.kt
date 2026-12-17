package com.srijeesolution.rojgaarwaala

import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import com.srijeesolution.rojgaarwaala.utils.ReelText
import com.srijeesolution.rojgaarwaala.utils.ReelsFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReelsFeedTest {

    private fun video(id: Int, type: String = ReelItem.TYPE_CATEGORY) = ReelItem(type = type, id = id)

    @Test
    fun `pages join in order and a repeated item is dropped`() {
        val feed = ReelsFeed("s")
        feed.accept(1, listOf(video(1), video(2)), more = true)
        feed.accept(2, listOf(video(2), video(3)), more = false)
        assertEquals(listOf(1, 2, 3), feed.items.map { it.id })
        assertEquals(3, feed.nextPage)
    }

    @Test
    fun `a story and a video with the same id are both kept`() {
        val feed = ReelsFeed("s")
        feed.accept(1, listOf(video(5), ReelItem(type = ReelItem.TYPE_STORY, id = 5)), more = false)
        assertEquals(2, feed.items.size)
    }

    @Test
    fun `a late page from an old request is ignored`() {
        val feed = ReelsFeed("s")
        feed.accept(2, listOf(video(9)), more = true)
        assertTrue(feed.items.isEmpty())
    }

    @Test
    fun `loads more near the end only while the server has more`() {
        val feed = ReelsFeed("s")
        feed.accept(1, (1..10).map { video(it) }, more = true)
        assertFalse(feed.shouldLoadMore(5, 10))
        assertTrue(feed.shouldLoadMore(7, 10))
        feed.accept(2, emptyList(), more = false)
        assertFalse(feed.shouldLoadMore(9, 10))
    }

    @Test
    fun `every new feed gets a different seed`() {
        assertNotEquals(ReelsFeed().seed, ReelsFeed().seed)
    }

    @Test
    fun `stories never play an image and job reels prefer the direct file`() {
        assertNull(ReelItem(type = "story", id = 1, mediaType = "image", videoUrl = "v").playableUrl)
        assertEquals("v", ReelItem(type = "story", id = 1, mediaType = "video", videoUrl = "v").playableUrl)
        assertEquals("v", ReelItem(type = "new", id = 1, streamUrl = "s", videoUrl = "v").playableUrl)
        assertEquals("s", ReelItem(type = "new", id = 1, streamUrl = "s", videoUrl = "").playableUrl)
    }

    @Test
    fun `badge words follow the type`() {
        assertEquals("📢 स्टोरी", ReelText.badge(ReelItem(type = "story")))
        assertEquals("🆕 नया", ReelText.badge(ReelItem(type = "new")))
        assertEquals("📂 Driver", ReelText.badge(ReelItem(type = "category", categoryName = "Driver")))
    }

    @Test
    fun `time ago reads in hindi`() {
        val now = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        }.parse("2026-12-17 12:00:00")!!.time
        assertEquals("10 मिनट पहले", ReelText.ago("2026-12-17 11:50:00", now))
        assertEquals("2 घंटे पहले", ReelText.ago("2026-12-17 10:00:00", now))
        assertEquals("3 दिन पहले", ReelText.ago("2026-12-14 11:00:00", now))
        assertEquals("", ReelText.ago(null, now))
    }
}
