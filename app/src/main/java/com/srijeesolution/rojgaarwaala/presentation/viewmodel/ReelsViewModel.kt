package com.srijeesolution.rojgaarwaala.presentation.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import com.srijeesolution.rojgaarwaala.domain.repository.HomePageRepository
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.utils.ReelsFeed
import com.srijeesolution.rojgaarwaala.utils.VideoNewTagUtils
import com.srijeesolution.rojgaarwaala.utils.ApplicationPackCopy
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReelsViewModel @Inject constructor(
    private val repository: HomePageRepository,
    private val sharedPrefs: SharedPrefs,
    private val applications: com.srijeesolution.rojgaarwaala.domain.repository.JobApplicationRepository,
) : ViewModel() {

    /** Applications left in the user's packs, for the pill on jobs that use one. */
    private val _packBalance = MutableLiveData(ApplicationPackCopy.lastBalance)
    val packBalance: LiveData<Int> = _packBalance

    fun loadPackBalance() {
        if (!sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            ApplicationPackCopy.lastBalance = 0
            _packBalance.value = 0
            return
        }
        viewModelScope.launch {
            applications.getPacks().collectLatest { result ->
                (result as? ApiResult.Success)?.data?.data?.balance?.let {
                    ApplicationPackCopy.lastBalance = it
                    _packBalance.value = it
                }
            }
        }
    }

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
    /** Home top videos leading this list; fixed when page 1 comes, so watching one never shifts the rest. */
    private var leadTop: List<ReelItem> = emptyList()
    private var loadedAt = 0L

    /** Loaded over half an hour ago: opening Reels again should bring a new list. */
    fun isStale(): Boolean = loadedAt > 0 && System.currentTimeMillis() - loadedAt > STALE_MS

    /** Pull-to-refresh and category change: a new seed means a new order. */
    fun refresh(categoryId: Int? = _state.value?.categoryId) {
        feed = ReelsFeed()
        loadedAt = 0L
        val tapped = com.srijeesolution.rojgaarwaala.utils.ReelsPin.openItem
        com.srijeesolution.rojgaarwaala.utils.ReelsPin.openItem = null
        if (tapped != null) {
            // It plays at once; the rest of the list joins behind it.
            pinned = tapped
            _state.value = State(items = listOf(tapped), loading = true, categoryId = categoryId)
            load(1)
            return
        }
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
                        _openFailed.value = pinned == null
                        load(1)
                    }
                    is ApiResult.Error -> { _openFailed.value = true; load(1) }
                    is ApiResult.Loading -> Unit
                }
            }
        }
    }

    /** The notification's video could not be opened (removed, or no internet): say so. */
    private val _openFailed = MutableLiveData(false)
    val openFailed: LiveData<Boolean> = _openFailed
    fun openFailedShown() { _openFailed.value = false }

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
                        // Watched ones do not lead again; the one just tapped is pinned before them.
                        if (page == 1) {
                            loadedAt = System.currentTimeMillis()
                            leadTop = com.srijeesolution.rojgaarwaala.utils.ReelsPin.topVideos.filter { v ->
                                !VideoNewTagUtils.isLocallyViewed(sharedPrefs, v.id ?: 0)
                            }
                        }
                        val top = if (categoryId == null) leadTop else emptyList()
                        val first = pinned?.takeIf { categoryId == null || it.categoryId == categoryId }
                        val items = com.srijeesolution.rojgaarwaala.utils.ReelsPin.withPinned(first, top.filter { isRecent(it.createdAt) }, feed.items)
                        _state.postValue(State(items = items, categoryId = categoryId))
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

    private companion object { const val MAX_AGE_DAYS = 7L; const val STALE_MS = 30 * 60_000L }
}
