package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import com.srijeesolution.rojgaarwaala.data.remote.model.TopVideo

/**
 * Home's टॉप वीडियो come first in Reels, in the same order, and a tap on one
 * opens Reels at that video.
 */
object ReelsPin {
    @Volatile var topVideos: List<ReelItem> = emptyList()
    @Volatile var startId: Int? = null
    /** A home category tile opens Reels already filtered to it. */
    @Volatile var startCategoryId: Int? = null

    fun fromTop(v: TopVideo) = ReelItem(
        type = ReelItem.TYPE_CATEGORY,
        id = v.id,
        title = v.title,
        description = v.description,
        videoUrl = v.videoUrl,
        thumbnail = v.thumbnail,
        phoneNumber = v.phoneNumber,
        location = v.location,
        createdAt = v.createdAt,
        canApply = true,
        showNew = v.showNew,
        views = v.views,
    )

    /** Top videos first, then the feed without repeats. */
    fun merge(top: List<ReelItem>, feed: List<ReelItem>): List<ReelItem> {
        val ids = top.mapNotNull { it.id }.toSet()
        return top + feed.filter { it.isStory || it.id !in ids }
    }
}
