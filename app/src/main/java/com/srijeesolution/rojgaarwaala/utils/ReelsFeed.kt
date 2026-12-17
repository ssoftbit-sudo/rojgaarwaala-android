package com.srijeesolution.rojgaarwaala.utils

import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import java.util.UUID

/**
 * One Reels session: a seed (new on every refresh) and the pages loaded with it.
 * The server keeps the order for a seed, so pages join without repeats; a
 * duplicate that slips in anyway is dropped here.
 */
class ReelsFeed(val seed: String = UUID.randomUUID().toString().take(12)) {
    private val list = mutableListOf<ReelItem>()
    private val seen = mutableSetOf<String>()
    private var hasMore = true
    var nextPage = 1
        private set

    val items: List<ReelItem> get() = list.toList()

    fun accept(page: Int, newItems: List<ReelItem>, more: Boolean) {
        if (page != nextPage) return
        newItems.forEach { item ->
            val key = "${item.type}:${item.id}"
            if (item.id != null && seen.add(key)) list += item
        }
        hasMore = more
        nextPage = page + 1
    }

    /** Fetch the next page when the user is 3 reels from the end. */
    fun shouldLoadMore(position: Int, size: Int): Boolean = hasMore && position >= size - 3
}
