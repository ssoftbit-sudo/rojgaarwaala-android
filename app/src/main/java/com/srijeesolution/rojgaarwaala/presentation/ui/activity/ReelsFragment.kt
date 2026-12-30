package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.srijeesolution.rojgaarwaala.utils.VideoCacheManager
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.bumptech.glide.Priority
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.Category
import com.srijeesolution.rojgaarwaala.data.remote.model.ReelItem
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.HomePageViewModel
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.ReelsViewModel
import com.srijeesolution.rojgaarwaala.utils.ApplicationPackCopy
import com.srijeesolution.rojgaarwaala.utils.ConfettiView
import com.srijeesolution.rojgaarwaala.utils.JobTitleCopy
import com.srijeesolution.rojgaarwaala.utils.ReelText
import com.srijeesolution.rojgaarwaala.utils.VideoNewTagUtils
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Reels tab: new videos, then category videos (Apply + Call), with a story
 * (no Apply) after every few. Swipe up for the next one, pull down for a new list.
 */
@AndroidEntryPoint
class ReelsFragment : Fragment() {

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    private lateinit var reels: ReelsViewModel
    private var pendingStartId: Int? = null
    private lateinit var home: HomePageViewModel
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var pager: ViewPager2? = null
    private val adapter = ReelsAdapter(
        ::onApply, ::onCall, ::onShare, ::onStoryLink,
        onLike = { pos -> react(pos, like = true) },
        onDislike = { pos -> react(pos, like = false) },
        reaction = { item -> reactionOf(item) },
        onTap = ::togglePause,
        onDoubleTap = ::likeByDoubleTap,
    )

    /** The user paused this reel; it stays paused when the app comes back. */
    private var pausedByUser = false
    private var cache: CacheDataSource.Factory? = null
    private val preloaded = mutableSetOf<String>()
    private val preloadJobs = mutableListOf<kotlinx.coroutines.Job>()
    private val preloadWriters = java.util.concurrent.ConcurrentHashMap<String, CacheWriter>()

    /** The reel holding the player; its cover stays on top until the video really moves. */
    private var playing: ReelsAdapter.Holder? = null
    private val revealWhenMoving = object : Runnable {
        override fun run() {
            val p = player ?: return
            val holder = playing ?: return
            if (!p.isPlaying) return
            if (p.currentPosition < BLANK_START_MS) {
                holder.itemView.postDelayed(this, 50)
                return
            }
            holder.showVideo()
            // Only now, so the next reels never slow down the one on screen.
            preloadAfter(current)
        }
    }

    /** Local like/dislike counts after the user taps, keyed by video id. */
    private val counts = mutableMapOf<Int, Pair<Int, Int>>()
    private var current = -1
    private val counted = mutableSetOf<Int>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_reels, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        reels = ViewModelProvider(this)[ReelsViewModel::class.java]
        home = ViewModelProvider(this)[HomePageViewModel::class.java]
        val refresh = view.findViewById<SwipeRefreshLayout>(R.id.reelsRefresh)
        val loading = view.findViewById<View>(R.id.reelsLoading)
        val empty = view.findViewById<View>(R.id.reelsEmpty)
        val chips = view.findViewById<LinearLayout>(R.id.reelsChips)
        // No header on this tab, so keep the chips below the status bar.
        val chipsScroll = view.findViewById<View>(R.id.reelsChipsScroll)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(chipsScroll) { v, insets ->
            val top = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, top + dp(10), v.paddingRight, v.paddingBottom)
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(chipsScroll)

        player = ExoPlayer.Builder(requireContext())
            .setMediaSourceFactory(DefaultMediaSourceFactory(cacheFactory()))
            // Start after a short buffer like the old player, without a long wait.
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(1_500, 15_000, 250, 500)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build(),
            )
            .build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) countView()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) playing?.itemView?.post(revealWhenMoving)
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    playing?.wait?.visibility = View.GONE
                }
            })
        }
        playerView = PlayerView(requireContext()).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            // The cover lies on top until the video moves, see revealWhenMoving.
            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            player = this@ReelsFragment.player
        }

        view.findViewById<ConfettiView>(R.id.reelsConfetti).emojis = listOf("❤️", "😍", "😊", "👍", "🎉")

        pager = view.findViewById<ViewPager2>(R.id.reelsPager).apply {
            adapter = this@ReelsFragment.adapter
            offscreenPageLimit = 1
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    play(position)
                    reels.loadMoreIfNeeded(position)
                }
            })
        }

        refresh.setOnRefreshListener { reels.refresh() }
        view.findViewById<View>(R.id.reelsEmptyAction).setOnClickListener {
            renderChips(chips, null)
            reels.refresh(null)
        }

        reels.packBalance.observe(viewLifecycleOwner) {
            if (adapter.itemCount > 0) adapter.notifyItemRangeChanged(0, adapter.itemCount, ReelsAdapter.PAYLOAD_PACK)
        }
        reels.state.observe(viewLifecycleOwner) { s ->
            val firstLoad = adapter.itemCount == 0 || s.items.firstOrNull()?.id != adapter.items.firstOrNull()?.id
            adapter.submit(s.items)
            refresh.isRefreshing = false
            loading.visibility = if (s.loading && s.items.isEmpty()) View.VISIBLE else View.GONE
            empty.visibility = if (!s.loading && s.items.isEmpty()) View.VISIBLE else View.GONE
            view.findViewById<TextView>(R.id.reelsEmptyText).text =
                if (s.error) Lang.t("इंटरनेट नहीं है या रील्स नहीं आईं", "No internet or reels did not load") else Lang.t("इस कैटेगरी में अभी कोई रील नहीं", "No reels in this category yet")
            val jump = pendingStartId?.let { id -> s.items.indexOfFirst { !it.isStory && it.id == id } }?.takeIf { it >= 0 }
            if (jump != null) {
                pendingStartId = null
                current = -1
                pager?.setCurrentItem(jump, false)
                pager?.post { play(pager?.currentItem ?: jump) }
            } else if (firstLoad && s.items.isNotEmpty()) {
                current = -1
                pager?.setCurrentItem(0, false)
                pager?.post { play(pager?.currentItem ?: 0) }
            }
            // Not in the first list: never jump to it later, in the middle of scrolling.
            if (!s.loading && s.items.isNotEmpty()) pendingStartId = null
        }

        reels.openFailed.observe(viewLifecycleOwner) { failed ->
            if (!failed) return@observe
            reels.openFailedShown()
            android.widget.Toast.makeText(requireContext(), Lang.t("यह वीडियो नहीं खुल सका, दूसरे वीडियो देखें", "This video could not be opened, see other videos"), android.widget.Toast.LENGTH_LONG).show()
        }

        home.categoriesLiveData.observe(viewLifecycleOwner) { result ->
            val list = (result as? ApiResult.Success)?.data?.dataObj?.let { d -> d.categoryList?.takeIf { it.isNotEmpty() } ?: d.categories }.orEmpty()
            categories = list.filter { it.id != null && !it.title.isNullOrBlank() }
            renderChips(chips, reels.state.value?.categoryId)
        }
        home.getCategoriesData()
        renderChips(chips, null)

        pendingStartId = com.srijeesolution.rojgaarwaala.utils.ReelsPin.startId
        com.srijeesolution.rojgaarwaala.utils.ReelsPin.startId = null
        val startCategory = com.srijeesolution.rojgaarwaala.utils.ReelsPin.startCategoryId
            ?: arguments?.getInt(ARG_CATEGORY_ID)?.takeIf { it > 0 }
        com.srijeesolution.rojgaarwaala.utils.ReelsPin.startCategoryId = null
        if (startCategory != null) renderChips(chips, startCategory)
        if (reels.state.value?.items.isNullOrEmpty()) reels.refresh(startCategory)
    }

    private var categories: List<Category> = emptyList()

    private fun renderChips(container: LinearLayout, selected: Int?) {
        container.removeAllViews()
        // First chip opens the full category list.
        container.addView(TextView(requireContext()).apply {
            text = Lang.t("☰ सब कैटेगरी", "☰ All categories")
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_reel_chip)
            isSelected = true
            setTextColor(0xFF3A2600.toInt())
            setPadding(dp(14), dp(7), dp(14), dp(7))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
            setOnClickListener {
                com.srijeesolution.rojgaarwaala.utils.CategoryPicker.show(requireContext(), categories) { cat ->
                    renderChips(container, cat.id)
                    reels.refresh(cat.id)
                }
            }
        })
        val all = listOf<Pair<Int?, String>>(null to Lang.t("सब", "All")) + categories.map { it.id to it.title.orEmpty() }
        all.forEach { (id, title) ->
            container.addView(TextView(requireContext()).apply {
                text = title
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_reel_chip)
                isSelected = id == selected
                setTextColor(if (isSelected) 0xFF3A2600.toInt() else 0xFFFFFFFF.toInt())
                val h = dp(14)
                setPadding(h, dp(7), h, dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    if (id != reels.state.value?.categoryId) {
                        renderChips(container, id)
                        reels.refresh(id)
                    }
                }
            })
        }
        // Keep the chosen chip in view (e.g. Driver opened from home).
        container.post {
            val idx = if (selected == null) 1 else 2 + categories.indexOfFirst { it.id == selected }
            val chip = container.getChildAt(idx) ?: return@post
            (container.parent as? android.widget.HorizontalScrollView)?.smoothScrollTo(maxOf(0, chip.left - dp(24)), 0)
        }
    }

    private fun play(position: Int, tries: Int = 0) {
        val item = adapter.items.getOrNull(position) ?: return
        if (position == current) return
        current = position
        pausedByUser = false
        val p = player ?: return
        val pv = playerView ?: return
        playing?.showCover(waiting = false)
        playing = null
        (pv.parent as? ViewGroup)?.removeView(pv)
        p.stop()
        stopPreloading()
        VideoCacheManager.stopPrefetch()
        val url = item.playableUrl
        val holder = (pager?.getChildAt(0) as? RecyclerView)?.findViewHolderForAdapterPosition(position) as? ReelsAdapter.Holder
        if (holder == null && !url.isNullOrBlank() && tries < 40) {
            // The page is not laid out yet (a tapped video comes before the first layout).
            current = -1
            pager?.postDelayed({ if (current == -1 && pager?.currentItem == position) play(position, tries + 1) }, 50)
            return
        }
        holder?.paused?.visibility = View.GONE
        if (url.isNullOrBlank() || holder == null) {
            preloadAfter(position)
            return
        }
        playing = holder
        holder.showCover(waiting = true)
        holder.videoHost.addView(pv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        p.setMediaItem(MediaItem.fromUri(url))
        p.prepare()
        p.playWhenReady = true
    }

    /** The app's shared video cache (same as the old player) in front of plain HTTP. */
    private fun cacheFactory(): CacheDataSource.Factory = cache ?: CacheDataSource.Factory()
        .setCache(VideoCacheManager.getCache(requireContext()))
        .setUpstreamDataSourceFactory(
            DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(6_000)
                .setReadTimeoutMs(10_000)
                .setAllowCrossProtocolRedirects(true),
        )
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        .also { cache = it }

    /** Put the first ~1.5 MB of the next two reels in the cache so they start at once. */
    private fun preloadAfter(position: Int) {
        val factory = cacheFactory()
        // The pager already loads the next cover; get the one after it too.
        adapter.items.getOrNull(position + 2)?.coverUrl?.let { Glide.with(this).load(it).priority(Priority.LOW).preload() }
        (position + 1..position + 2).mapNotNull { adapter.items.getOrNull(it)?.playableUrl }
            .filter { preloaded.add(it) }
            .forEach { url ->
                preloadJobs += viewLifecycleOwner.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val spec = DataSpec.Builder().setUri(url).setLength(PRELOAD_BYTES).build()
                        val writer = CacheWriter(factory.createDataSourceForDownloading(), spec, null, null)
                        preloadWriters[url] = writer
                        writer.cache()
                    }
                    preloadWriters.remove(url)
                }
            }
    }

    /** The reel on screen gets the whole connection; what was cached so far is kept. */
    private fun stopPreloading() {
        preloadWriters.forEach { (url, writer) ->
            writer.cancel()
            preloaded.remove(url)
        }
        preloadJobs.forEach { it.cancel() }
        preloadJobs.clear()
    }

    private fun reactionOf(item: ReelItem): ReelsAdapter.Reaction {
        val id = item.id ?: 0
        val (likes, dislikes) = counts[id] ?: ((item.likes ?: 0) to (item.unlikes ?: 0))
        return ReelsAdapter.Reaction(sharedPrefs.isVideoLiked(id), sharedPrefs.isVideoDisliked(id), likes, dislikes)
    }

    /** Same rules as the video player: one of like / dislike, tap again to undo. */
    private fun react(position: Int, like: Boolean) {
        val item = adapter.items.getOrNull(position) ?: return
        val id = item.id ?: return
        if (item.isStory) return
        if (!sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            startActivity(Intent(requireContext(), LoginActivity::class.java))
            return
        }
        val now = reactionOf(item)
        var likes = now.likes
        var dislikes = now.dislikes
        if (like) {
            if (now.liked) {
                likes = maxOf(0, likes - 1); sharedPrefs.setVideoLiked(id, false); home.removeVideoReaction(id)
            } else {
                likes += 1; sharedPrefs.setVideoLiked(id, true)
                if (now.disliked) { dislikes = maxOf(0, dislikes - 1); sharedPrefs.setVideoDisliked(id, false) }
                home.likeVideo(id)
            }
        } else {
            if (now.disliked) {
                dislikes = maxOf(0, dislikes - 1); sharedPrefs.setVideoDisliked(id, false); home.removeVideoReaction(id)
            } else {
                dislikes += 1; sharedPrefs.setVideoDisliked(id, true)
                if (now.liked) { likes = maxOf(0, likes - 1); sharedPrefs.setVideoLiked(id, false) }
                home.unlikeVideo(id)
            }
        }
        counts[id] = likes to dislikes
        adapter.notifyItemChanged(position, ReelsAdapter.PAYLOAD_REACTION)
    }

    /** One tap: pause, tap again: play. */
    private fun togglePause(holder: ReelsAdapter.Holder) {
        val p = player ?: return
        if (holder.bindingAdapterPosition != current || p.mediaItemCount == 0) return
        pausedByUser = !pausedByUser
        p.playWhenReady = !pausedByUser
        holder.paused.visibility = if (pausedByUser) View.VISIBLE else View.GONE
    }

    /** Two taps: like with emojis. Never takes a like back; the button does that. */
    private fun likeByDoubleTap(holder: ReelsAdapter.Holder, x: Float, y: Float) {
        val position = holder.bindingAdapterPosition
        val item = adapter.items.getOrNull(position) ?: return
        if (item.id == null || item.isStory) return
        if (!reactionOf(item).liked) react(position, like = true)
        // Not logged in: the login screen opened instead.
        if (reactionOf(item).liked) showLikeBurst(x, y)
    }

    private fun showLikeBurst(x: Float, y: Float) {
        val root = view ?: return
        root.findViewById<ConfettiView>(R.id.reelsConfetti).spawnBurst(x, y)
        root.findViewById<View>(R.id.reelsHeart).apply {
            animate().cancel()
            translationX = x - width / 2f
            translationY = y - height / 2f
            scaleX = 0.2f
            scaleY = 0.2f
            alpha = 1f
            visibility = View.VISIBLE
            animate().scaleX(1.15f).scaleY(1.15f).setStartDelay(0).setDuration(260)
                .setInterpolator(android.view.animation.OvershootInterpolator())
                .withEndAction {
                    animate().alpha(0f).translationYBy(-dp(60).toFloat()).setStartDelay(250).setDuration(300)
                        .withEndAction { visibility = View.INVISIBLE }
                }
        }
    }

    private fun countView() {
        val item = adapter.items.getOrNull(current) ?: return
        val id = item.id ?: return
        if (item.isStory || !counted.add(id)) return
        home.incrementVideoView(id)
        VideoNewTagUtils.markViewed(sharedPrefs, id)
    }

    private fun onApply(item: ReelItem) {
        val id = item.id ?: return
        startActivity(
            Intent(requireContext(), ApplyFormActivity::class.java).apply {
                putExtra("video_id", id)
                item.title?.let { putExtra("video_title", JobTitleCopy.forRequest(it)) }
            },
        )
    }

    private fun onCall(item: ReelItem) {
        val phone = item.phoneNumber?.filter { it.isDigit() || it == '+' }.orEmpty()
        if (phone.isNotBlank()) startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
    }

    private fun onShare(item: ReelItem) {
        val text = ReelText.shareText(item)
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                },
                Lang.t("शेयर करें", "Share"),
            ),
        )
    }

    private fun onStoryLink(item: ReelItem) {
        val link = item.linkUrl?.takeIf { it.startsWith("http") } ?: return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
    }

    override fun onPause() {
        player?.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        // The app was left open since long ago: bring a new list instead of the same reels.
        if (reels.isStale()) reels.refresh()
        reels.loadPackBalance()
        if (current >= 0 && !pausedByUser) player?.play()
    }

    override fun onDestroyView() {
        stopPreloading()
        playing = null
        player?.release()
        player = null
        playerView = null
        pager = null
        current = -1
        super.onDestroyView()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val ARG_CATEGORY_ID = "category_id"
        private const val PRELOAD_BYTES = 1_500_000L

        /** Many job videos fade in from white; the cover hides that part. */
        private const val BLANK_START_MS = 400L

        fun forCategory(categoryId: Int?) = ReelsFragment().apply {
            arguments = bundleOf(ARG_CATEGORY_ID to (categoryId ?: 0))
        }
    }
}

private class ReelsAdapter(
    private val onApply: (ReelItem) -> Unit,
    private val onCall: (ReelItem) -> Unit,
    private val onShare: (ReelItem) -> Unit,
    private val onStoryLink: (ReelItem) -> Unit,
    private val onLike: (Int) -> Unit,
    private val onDislike: (Int) -> Unit,
    private val reaction: (ReelItem) -> Reaction,
    private val onTap: (Holder) -> Unit,
    private val onDoubleTap: (Holder, Float, Float) -> Unit,
) : RecyclerView.Adapter<ReelsAdapter.Holder>() {

    data class Reaction(val liked: Boolean, val disliked: Boolean, val likes: Int, val dislikes: Int)

    companion object {
        const val PAYLOAD_REACTION = "reaction"
        const val PAYLOAD_PACK = "pack"
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        when {
            payloads.isEmpty() -> onBindViewHolder(holder, position)
            else -> {
                if (payloads.contains(PAYLOAD_REACTION)) bindReaction(holder, items[position])
                if (payloads.contains(PAYLOAD_PACK)) bindPack(holder, items[position])
            }
        }
    }

    private fun bindReaction(holder: Holder, item: ReelItem) {
        // Stories have no like / dislike on reels.
        holder.like.visibility = if (item.isStory) View.GONE else View.VISIBLE
        holder.dislike.visibility = holder.like.visibility
        if (item.isStory) return
        val r = reaction(item)
        holder.likeIcon.setImageResource(if (r.liked) R.drawable.ic_thumb_up_filled else R.drawable.ic_thumb_up_outline)
        holder.dislikeIcon.setImageResource(if (r.disliked) R.drawable.ic_thumb_down_filled else R.drawable.ic_thumb_down_outline)
        holder.likeIcon.imageTintList = android.content.res.ColorStateList.valueOf(if (r.liked) 0xFFF6D27A.toInt() else 0xFFFFFFFF.toInt())
        holder.dislikeIcon.imageTintList = android.content.res.ColorStateList.valueOf(if (r.disliked) 0xFFF6D27A.toInt() else 0xFFFFFFFF.toInt())
        holder.likeCount.text = if (r.likes > 0) r.likes.toString() else Lang.t("पसंद", "Like")
        holder.dislikeCount.text = if (r.dislikes > 0) r.dislikes.toString() else Lang.t("नापसंद", "Dislike")
    }

    var items: List<ReelItem> = emptyList()
        private set

    fun submit(list: List<ReelItem>) {
        val grewOnly = list.size >= items.size && list.take(items.size) == items
        val old = items.size
        items = list
        if (grewOnly && old > 0) notifyItemRangeInserted(old, list.size - old) else notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_reel, parent, false)).also(::listenForTaps)

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun listenForTaps(holder: Holder) {
        val detector = GestureDetector(holder.itemView.context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            // "Confirmed" waits for a second tap, so a like never pauses the video.
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onTap(holder)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                onDoubleTap(holder, e.x, e.y)
                return true
            }
        })
        holder.tap.setOnTouchListener { _, event -> detector.onTouchEvent(event) }
    }

    /** Applications left, on jobs that use one. */
    private fun bindPack(holder: Holder, item: ReelItem) {
        val left = ApplicationPackCopy.lastBalance
        holder.pack.visibility = if (left > 0 && !item.isStory && item.isFreeApply == false) View.VISIBLE else View.GONE
        holder.pack.text = ApplicationPackCopy.left(left)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        holder.videoHost.removeAllViews()
        holder.paused.visibility = View.GONE
        holder.showCover(waiting = false)
        Glide.with(ctx).load(item.coverUrl).priority(Priority.IMMEDIATE).into(holder.cover)

        bindPack(holder, item)
        holder.badge.text = ReelText.badge(item)
        holder.badge.setBackgroundResource(R.drawable.bg_reel_badge)
        holder.badge.background.mutate().setTint(ReelText.badgeColor(item))
        holder.ago.text = ReelText.ago(item.publishDate ?: item.createdAt)
        holder.title.text = item.title.orEmpty()
        holder.sub.text = if (item.isStory) item.description.orEmpty() else item.offer.orEmpty()
        holder.sub.visibility = if (holder.sub.text.isNullOrBlank()) View.GONE else View.VISIBLE
        holder.place.text = item.location?.let { "📍 $it" }.orEmpty()
        holder.place.visibility = if (item.isStory || item.location.isNullOrBlank()) View.GONE else View.VISIBLE

        if (item.isStory) {
            // Stories never carry Apply; a story with a link gets "और जानें".
            holder.call.visibility = View.GONE
            val hasLink = item.linkUrl?.startsWith("http") == true
            holder.actions.visibility = if (hasLink) View.VISIBLE else View.GONE
            holder.apply.text = Lang.t("और जानें  →", "Read more  →")
            holder.apply.setOnClickListener { onStoryLink(item) }
        } else {
            holder.actions.visibility = View.VISIBLE
            holder.apply.text = Lang.t("आवेदन करें  →", "Apply  →")
            holder.apply.setOnClickListener { onApply(item) }
            val hasPhone = !item.phoneNumber.isNullOrBlank()
            holder.call.visibility = if (hasPhone) View.VISIBLE else View.GONE
            holder.call.setOnClickListener { onCall(item) }
        }
        holder.share.setOnClickListener { onShare(item) }
        holder.like.setOnClickListener { holder.bindingAdapterPosition.takeIf { it >= 0 }?.let(onLike) }
        holder.dislike.setOnClickListener { holder.bindingAdapterPosition.takeIf { it >= 0 }?.let(onDislike) }
        bindReaction(holder, item)
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val cover: ImageView = view.findViewById(R.id.reelCover)
        val videoHost: FrameLayout = view.findViewById(R.id.reelVideoHost)
        val tap: View = view.findViewById(R.id.reelTap)
        val paused: ImageView = view.findViewById(R.id.reelPaused)
        val badge: TextView = view.findViewById(R.id.reelBadge)
        val ago: TextView = view.findViewById(R.id.reelAgo)
        val pack: TextView = view.findViewById(R.id.reelPack)
        val title: TextView = view.findViewById(R.id.reelTitle)
        val sub: TextView = view.findViewById(R.id.reelSub)
        val place: TextView = view.findViewById(R.id.reelPlace)
        val actions: View = view.findViewById(R.id.reelActions)
        val apply: TextView = view.findViewById(R.id.reelApply)
        val call: View = view.findViewById(R.id.reelCall)
        val share: View = view.findViewById(R.id.reelShare)
        val like: View = view.findViewById(R.id.reelLike)
        val dislike: View = view.findViewById(R.id.reelDislike)
        val likeIcon: ImageView = view.findViewById(R.id.reelLikeIcon)
        val dislikeIcon: ImageView = view.findViewById(R.id.reelDislikeIcon)
        val likeCount: TextView = view.findViewById(R.id.reelLikeCount)
        val dislikeCount: TextView = view.findViewById(R.id.reelDislikeCount)
        val wait: View = view.findViewById(R.id.reelWait)

        fun showCover(waiting: Boolean) {
            cover.animate().cancel()
            cover.alpha = 1f
            wait.visibility = if (waiting) View.VISIBLE else View.GONE
        }

        fun showVideo() {
            wait.visibility = View.GONE
            cover.animate().alpha(0f).setDuration(200).start()
        }
    }
}
