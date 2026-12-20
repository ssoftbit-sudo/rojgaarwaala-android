package com.srijeesolution.rojgaarwaala.presentation.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import com.srijeesolution.rojgaarwaala.domain.repository.HomePageRepository
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.utils.ReelsFeed
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReelsViewModel @Inject constructor(
    private val repository: HomePageRepository,
) : ViewModel() {

    data class State(
        val items: List<ReelItem> = emptyList(),
        val loading: Boolean = false,
        val error: Boolean = false,
        val categoryId: Int? = null,
    )

    private val _state = MutableLiveData(State())
    val state: LiveData<State> = _state

    private var feed = ReelsFeed()
    private var job: Job? = null
    /** The notification's video, kept first for this screen. */
    private var pinned: ReelItem? = null

    /** Pull-to-refresh and category change: a new seed means a new order. */
    fun refresh(categoryId: Int? = _state.value?.categoryId) {
        feed = ReelsFeed()
        _state.value = State(loading = true, categoryId = categoryId)
        val openId = com.srijeesolution.rojgaarwaala.utils.ReelsPin.openVideoId
        com.srijeesolution.rojgaarwaala.utils.ReelsPin.openVideoId = null
        if (openId == null) { load(1); return }
        viewModelScope.launch {
            repository.getVideoDetails(openId).collectLatest { r ->
                when (r) {
                    is ApiResult.Success -> {
                        pinned = r.data?.data?.takeIf { !it.videoUrl.isNullOrBlank() || !it.stream_url.isNullOrBlank() }
                            ?.let(com.srijeesolution.rojgaarwaala.utils.ReelsPin::fromDetails)
                        load(1)
                    }
                    is ApiResult.Error -> load(1)
                    is ApiResult.Loading -> Unit
                }
            }
        }
    }

    fun loadMoreIfNeeded(position: Int) {
        val s = _state.value ?: return
        if (!s.loading && feed.shouldLoadMore(position, s.items.size)) load(feed.nextPage)
    }

    private fun load(page: Int) {
        job?.cancel()
        val categoryId = _state.value?.categoryId
        _state.value = _state.value?.copy(loading = true, error = false)
        job = viewModelScope.launch {
            repository.getReels(feed.seed, categoryId, page).collectLatest { result ->
                when (result) {
                    is ApiResult.Success -> {
                        val data = result.data?.data
                        feed.accept(page, data?.items.orEmpty(), data?.pagination?.hasMore == true)
                        // सब: home's टॉप वीडियो lead, same order as on home.
                        val top = if (categoryId == null) com.srijeesolution.rojgaarwaala.utils.ReelsPin.topVideos else emptyList()
                        val lead = listOfNotNull(pinned).filter { categoryId == null || it.categoryId == categoryId } + top.filter { it.id != pinned?.id && isRecent(it.createdAt) }
                        _state.postValue(State(items = com.srijeesolution.rojgaarwaala.utils.ReelsPin.merge(lead, feed.items), categoryId = categoryId))
                    }
                    is ApiResult.Error -> _state.postValue(_state.value?.copy(loading = false, error = true))
                    is ApiResult.Loading -> Unit
                }
            }
        }
    }

    /** Home top videos lead the reels only while new (7 days); older ones come in the feed by age. */
    private fun isRecent(createdAt: String?): Boolean {
        val day = createdAt?.take(10) ?: return false
        val date = runCatching { java.time.LocalDate.parse(day) }.getOrNull() ?: return false
        return !date.isBefore(java.time.LocalDate.now().minusDays(MAX_AGE_DAYS))
    }

    private companion object { const val MAX_AGE_DAYS = 7L }
}
