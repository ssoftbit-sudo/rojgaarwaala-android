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
    /** A notification's video: fetched and put first, even if it is old. */
    @Volatile var openVideoId: Int? = null

    /** The video tapped on home: shown at once as the first reel, however old it is. */
    @Volatile var openItem: ReelItem? = null

    /** Reels must open at this very video. */
    fun openAt(item: ReelItem) {
        openVideoId = null
        openItem = item
        startId = item.id
    }

    /** The same when only the number is known (notifications); Reels fetches the video. */
    fun openAt(videoId: Int) {
        openItem = null
        openVideoId = videoId
        startId = videoId
    }

    /** The chosen video, then the top videos without it, then the feed. */
    fun withPinned(pinned: ReelItem?, top: List<ReelItem>, feed: List<ReelItem>): List<ReelItem> =
        merge(listOfNotNull(pinned) + top.filter { it.id != pinned?.id }, feed)

    /** A video notification names its video as id (shown by the app) or video_id (shown by the phone). */
    fun videoIdOf(vararg values: String?): Int? = values.firstNotNullOfOrNull { it?.trim()?.toIntOrNull()?.takeIf { n -> n > 0 } }

    fun fromDetails(v: com.srijeesolution.rojgaarwaala.data.remote.model.VideoDetailsData) = ReelItem(
        type = ReelItem.TYPE_CATEGORY,
        id = v.id,
        title = v.title,
        description = v.description,
        videoUrl = v.videoUrl,
        streamUrl = v.stream_url,
        thumbnail = v.thumbnail,
        phoneNumber = v.phoneNumber,
        categoryId = v.category?.id,
        location = v.location,
        createdAt = v.createdAt,
        canApply = true,
        isFreeApply = v.isFreeApply,
        likes = v.likes,
        unlikes = v.unlikes,
        views = v.views,
    )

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
        isFreeApply = v.isFreeApply,
        showNew = v.showNew,
        views = v.views,
    )

    /** Top videos first, then the feed without repeats. */
    fun merge(top: List<ReelItem>, feed: List<ReelItem>): List<ReelItem> {
        val ids = top.mapNotNull { it.id }.toSet()
        return top + feed.filter { it.isStory || it.id !in ids }
    }
}
