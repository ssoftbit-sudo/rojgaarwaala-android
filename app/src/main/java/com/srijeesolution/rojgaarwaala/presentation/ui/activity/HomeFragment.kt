package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang
import com.srijeesolution.rojgaarwaala.utils.ProfileGate

import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobHomeActivity
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.databinding.FragmentHomeBinding
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.presentation.adaptor.ImagePagerAdapter
import com.srijeesolution.rojgaarwaala.data.remote.model.BannerList
import com.srijeesolution.rojgaarwaala.data.remote.model.Category
import com.srijeesolution.rojgaarwaala.data.remote.model.CategoryVideo
import com.srijeesolution.rojgaarwaala.data.remote.model.ImageData
import com.srijeesolution.rojgaarwaala.data.remote.model.TopVideo
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.HomePageViewModel
import com.srijeesolution.rojgaarwaala.utils.MainTabs
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.MainToolbarViewModel
import com.srijeesolution.rojgaarwaala.presentation.adaptor.TopVideosAdapter
import com.srijeesolution.rojgaarwaala.presentation.adaptor.VideoAdapter
import com.srijeesolution.rojgaarwaala.presentation.adaptor.CategoryGridAdapter
import dagger.hilt.android.AndroidEntryPoint
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.srijeesolution.rojgaarwaala.data.remote.model.EmployeeToday
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.EmployeeAttendanceViewModel
import com.srijeesolution.rojgaarwaala.utils.PunchElapsedFormatter
import com.srijeesolution.rojgaarwaala.utils.PunchReminderSync
import android.os.Handler
import android.os.Looper
import androidx.viewpager2.widget.ViewPager2
import com.srijeesolution.rojgaarwaala.utils.VideoCacheManager
import com.srijeesolution.rojgaarwaala.utils.HomeLocationDefaults
import com.srijeesolution.rojgaarwaala.utils.JobMapPins
import com.srijeesolution.rojgaarwaala.utils.NewJobPopupStore
import com.srijeesolution.rojgaarwaala.utils.ProfileLocationStore
import com.srijeesolution.rojgaarwaala.utils.TimeUtils
import com.srijeesolution.rojgaarwaala.utils.VideoListUtils
import com.srijeesolution.rojgaarwaala.utils.VideoLocationFilter
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import javax.inject.Inject
import com.google.android.material.bottomsheet.BottomSheetDialog
import android.util.Log

@AndroidEntryPoint
class HomeFragment : Fragment() {
    @Inject
    lateinit var sharedPrefs: SharedPrefs

    @Inject
    lateinit var dayJobRepository: com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
    private lateinit var homePageViewModel: HomePageViewModel
    private lateinit var attendanceViewModel: EmployeeAttendanceViewModel
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private var bannerHandler: Handler? = null
    private var bannerRunnable: Runnable? = null
    private var bannerList: List<BannerList> = emptyList()
    private var currentBannerPage = 0
    
    // Search related variables
    private var allTopVideos: List<TopVideo> = emptyList()
    private var allCategoryList: List<Category> = emptyList()
    private var allCategoryVideos: List<CategoryVideo> = emptyList()
    private var isSearchMode = false
    private var isEmployee = false
    private var topVideosHasMore = false
    private lateinit var topVideosAdapter: TopVideosAdapter
    private var punchInAtMillis: Long? = null
    private var punchOutAtMillis: Long? = null
    private var elapsedHandler: Handler? = null
    private val elapsedTick = object : Runnable {
        override fun run() {
            renderPunchElapsed()
            elapsedHandler?.postDelayed(this, 1000)
        }
    }

    private lateinit var mainToolbarViewModel: MainToolbarViewModel

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View? {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        homePageViewModel = ViewModelProvider(this)[HomePageViewModel::class.java]
        attendanceViewModel = ViewModelProvider(this)[EmployeeAttendanceViewModel::class.java]
        mainToolbarViewModel = ViewModelProvider(requireActivity())[MainToolbarViewModel::class.java]

        topVideosAdapter = TopVideosAdapter(
            onViewMoreClick = { openTopVideosList() },
            onVideoClick = { video ->
                // Reels opens at this video; the old player stays for other screens.
                com.srijeesolution.rojgaarwaala.utils.ReelsPin.openAt(com.srijeesolution.rojgaarwaala.utils.ReelsPin.fromTop(video))
                (activity as? MainActivity)?.selectTabFromFragment(com.srijeesolution.rojgaarwaala.utils.MainTabs.REELS)
            },
        )
        observeMainToolbarFilters()
        
        // Set up View All click listeners
        setupViewAllClickListeners()
        binding.homeDayJobFindWork.setOnClickListener {
            startActivity(DayJobHomeActivity.intent(requireContext(), DayJobHomeActivity.MODE_WORK))
        }
        binding.homeDayJobHire.setOnClickListener {
            startActivity(DayJobHomeActivity.intent(requireContext(), DayJobHomeActivity.MODE_HIRE))
        }
        setupRoyalHome()
        
        observeHomePageData()
        observeNearbyJobs()
        maybeLoadNearbyJobs()
        attendanceViewModel.dashboardLiveData.observe(viewLifecycleOwner) { result ->
            val payload = (result as? ApiResult.Success)?.data?.data
            val today = payload?.today
            PunchReminderSync.apply(requireContext(), sharedPrefs, payload)
            bindHomeAttendance(today)
        }
        callApi()
    }

    override fun onResume() {
        super.onResume()
        showProfileReminder()
        showNearbyDayJobs()
        if (isEmployee) attendanceViewModel.loadDashboard()
        startPunchElapsedTicker()
    }

    override fun onPause() {
        stopPunchElapsedTicker()
        super.onPause()
    }

    private fun observeMainToolbarFilters() {
        mainToolbarViewModel.searchQuery.observe(viewLifecycleOwner) {
            if (hasHomeListData()) applyFromToolbarState()
        }
        mainToolbarViewModel.selectedLocation.observe(viewLifecycleOwner) {
            if (hasHomeListData()) applyFromToolbarState()
        }
    }

    private fun hasHomeListData(): Boolean =
        allCategoryList.isNotEmpty() || allTopVideos.isNotEmpty() || allCategoryVideos.isNotEmpty()

    private fun districtFilterQuery(): String {
        val loc = mainToolbarViewModel.selectedLocation.value.orEmpty().trim()
        return if (HomeLocationDefaults.skipsDistrictFilter(loc)) "" else loc
    }

    private fun hasActiveTextSearch(): Boolean =
        mainToolbarViewModel.searchQuery.value.orEmpty().trim().isNotEmpty()

    private fun applyFromToolbarState() {
        val q = mainToolbarViewModel.searchQuery.value.orEmpty().trim()
        val loc = districtFilterQuery()
        if (q.isEmpty() && loc.isEmpty()) {
            isSearchMode = false
            showAllContent()
        } else {
            isSearchMode = true
            filterContent(q, loc)
        }
    }

    /** "● आपके 10 km में 3 काम खुले हैं" on the 1 दिन का काम card; silent when none or offline. */
    private fun showNearbyDayJobs() {
        viewLifecycleOwner.lifecycleScope.launch {
            val result = dayJobRepository.nearby(null, null, isPin = true)
            val b = _binding ?: return@launch
            val count = (result as? com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome.Ok)
                ?.data?.jobs?.count { it.myBooking?.status != "accepted" } ?: 0
            b.homeDayJobLive.visibility = if (count > 0) View.VISIBLE else View.GONE
            b.homeDayJobLive.text = Lang.t("● आपके 10 km में $count काम ", "● $count jobs within 10 km ") + if (count == 1) Lang.t("खुला है", "open") else Lang.t("खुले हैं", "open")
        }
    }

    private fun setupViewAllClickListeners() {
        binding.topVideosViewAll.setOnClickListener { openTopVideosList() }
        binding.employeeAttendanceHeader.setOnClickListener {
            startActivity(Intent(requireContext(), AttendanceDashboardActivity::class.java))
        }
        binding.homePunchInButton.setOnClickListener {
            startActivity(
                Intent(requireContext(), AttendanceDashboardActivity::class.java)
                    .putExtra(AttendanceDashboardActivity.EXTRA_PUNCH, AttendanceDashboardActivity.PUNCH_IN),
            )
        }
        binding.homePunchOutButton.setOnClickListener {
            startActivity(
                Intent(requireContext(), AttendanceDashboardActivity::class.java)
                    .putExtra(AttendanceDashboardActivity.EXTRA_PUNCH, AttendanceDashboardActivity.PUNCH_OUT),
            )
        }
    }

    /** Design 8b: hero with greeting and place, and the five tiles. */
    private fun setupRoyalHome() {
        // The hero runs under the status bar like the design; keep its text below it.
        val hero = binding.homeHero
        val baseTop = hero.paddingTop
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(hero) { v, insets ->
            val top = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(v.paddingLeft, baseTop + top, v.paddingRight, v.paddingBottom)
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(hero)
        // The "मेरी हाज़िरी" tile opens the dashboard, so the punch card keeps only the punch.
        binding.employeeAttendanceHeader.visibility = View.GONE
        val main = activity as? MainActivity
        binding.homeTileDayJob.setOnClickListener { binding.homeDayJobFindWork.performClick() }
        binding.homeTileHire.setOnClickListener { binding.homeDayJobHire.performClick() }
        binding.homeTileVideoJobs.setOnClickListener { main?.selectTabFromFragment(com.srijeesolution.rojgaarwaala.utils.MainTabs.REELS) }
        binding.homeTileFreeJob.setOnClickListener { main?.selectTabFromFragment(com.srijeesolution.rojgaarwaala.utils.MainTabs.FREE_JOB) }
        binding.homeTileAttendance.setOnClickListener {
            startActivity(Intent(requireContext(), AttendanceDashboardActivity::class.java))
        }
        binding.homeHeroLocation.setOnClickListener { main?.openLocationPicker() }
        setHeroLocation(main?.currentLocationText())
        homePageViewModel.profileUpdateLiveData.observe(viewLifecycleOwner) { result ->
            val user = (result as? ApiResult.Success)?.data?.dataObj?.userDetails
            if (user != null) {
                ProfileGate.remember(sharedPrefs, user)
                showProfileReminder()
            }
            val name = user?.name
                ?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("User_") }
            binding.homeHeroGreeting.text = if (name != null) Lang.t("नमस्ते, ${name.substringBefore(' ')} 👋", "Hello, ${name.substringBefore(' ')} 👋") else Lang.t("नमस्ते 👋", "Hello 👋")
        }
        homePageViewModel.getProfileData()
        binding.profileReminder.setOnClickListener {
            startActivity(Intent(requireContext(), ProfileActivity::class.java))
        }
        binding.profileReminderClose.setOnClickListener {
            ProfileGate.closeReminder(sharedPrefs)
            showProfileReminder()
        }
    }

    private fun showProfileReminder() {
        val b = _binding ?: return
        b.profileReminder.visibility = if (ProfileGate.showReminder(sharedPrefs)) View.VISIBLE else View.GONE
        b.profileReminderText.text = Lang.t("प्रोफ़ाइल पूरी करें, सही नौकरी पाएँ  ›", "Complete your profile, get the right jobs  ›")
        b.profileReminderClose.contentDescription = Lang.t("बंद करें", "Close")
    }

    fun setHeroLocation(text: String?) {
        if (_binding == null) return
        binding.homeHeroLocation.text = text?.takeIf { it.isNotBlank() && it != "All Chhattisgarh" } ?: Lang.t("पूरा छत्तीसगढ़", "All Chhattisgarh")
    }

    private fun openTopVideosList() {
        // "सब देखें" opens the Reels tab.
        (activity as? MainActivity)?.let {
            it.selectTabFromFragment(com.srijeesolution.rojgaarwaala.utils.MainTabs.REELS)
            return
        }
        val intent = Intent(requireContext(), CategoryVideosActivity::class.java)
        intent.putExtra("category_id", -1)
        intent.putExtra("category_title", "Top Videos")
        intent.putExtra("category_icon", "null")
        startActivity(intent)
    }

    private fun openCategoryPicker(all: List<com.srijeesolution.rojgaarwaala.data.remote.model.Category>) {
        com.srijeesolution.rojgaarwaala.utils.CategoryPicker.show(requireContext(), all) { openCategoryReels(it) }
    }

    private fun openCategoryReels(cat: com.srijeesolution.rojgaarwaala.data.remote.model.Category) {
        com.srijeesolution.rojgaarwaala.utils.ReelsPin.startCategoryId = cat.id
        (activity as? MainActivity)?.selectTabFromFragment(com.srijeesolution.rojgaarwaala.utils.MainTabs.REELS)
    }

    private fun openCategoryVideosList(category: CategoryVideo) {
        val intent = Intent(requireContext(), CategoryVideosActivity::class.java)
        intent.putExtra("category_id", category.id ?: -1)
        intent.putExtra("category_title", category.title)
        intent.putExtra("category_icon", category.iconFile)
        startActivity(intent)
    }

    private fun filterContent(query: String, locationQuery: String = "") {
        val lowerQuery = query.lowercase()
        val hasSearch = query.isNotEmpty()
        val hasLocation = locationQuery.isNotEmpty()

        // Top videos: never filter by toolbar location; search text still applies
        val filteredTopVideos = if (hasSearch) {
            allTopVideos.filter { matchesSearch(it, lowerQuery) }
        } else {
            allTopVideos
        }

        // Category rows: filter by location (and optional search)
        val filteredCategoryVideos = allCategoryVideos.mapNotNull { categoryVideo ->
            val filteredVideos = categoryVideo.videos?.filter { video ->
                val searchOk = !hasSearch || matchesSearch(video, lowerQuery, categoryVideo.title)
                val locationOk = !hasLocation || VideoLocationFilter.matches(video, locationQuery)
                searchOk && locationOk
            } ?: emptyList()

            if (filteredVideos.isNotEmpty()) {
                categoryVideo.copy(videos = ArrayList(filteredVideos))
            } else {
                null
            }
        }

        val filteredCategories = when {
            hasLocation && !hasSearch -> {
                val idsWithVideos = filteredCategoryVideos.mapNotNull { it.id }.toSet()
                allCategoryList.filter { it.id in idsWithVideos }
            }
            hasSearch -> {
                allCategoryList.filter { category ->
                    category.title?.lowercase()?.contains(lowerQuery) == true ||
                        category.id in filteredCategoryVideos.mapNotNull { it.id }.toSet()
                }
            }
            else -> allCategoryList
        }

        updateUIWithFilteredContent(filteredCategories, filteredTopVideos, filteredCategoryVideos)
    }

    private fun matchesSearch(video: TopVideo, lowerQuery: String, categoryTitle: String? = null): Boolean {
        return video.title?.lowercase()?.contains(lowerQuery) == true ||
            video.description?.lowercase()?.contains(lowerQuery) == true ||
            video.user?.name?.lowercase()?.contains(lowerQuery) == true ||
            categoryTitle?.lowercase()?.contains(lowerQuery) == true
    }

    private fun showAllContent() {
        updateUIWithFilteredContent(allCategoryList, allTopVideos, allCategoryVideos)
    }

    private fun updateUIWithFilteredContent(
        categories: List<Category>,
        topVideos: List<TopVideo>,
        categoryVideos: List<CategoryVideo>
    ) {
        // Attendance entry point is only for linked employees, and is irrelevant while searching
        binding.employeeAttendanceCard.visibility =
            if (isEmployee && !isSearchMode) View.VISIBLE else View.GONE
        if (binding.employeeAttendanceCard.visibility != View.VISIBLE) {
            stopPunchElapsedTicker()
        } else {
            startPunchElapsedTicker()
        }

        // Check if we have any results
        val hasResults = categories.isNotEmpty() || topVideos.isNotEmpty() || categoryVideos.isNotEmpty()
        
        if (isSearchMode && !hasResults) {
            // Show no results message
            binding.noResultsLayout.visibility = View.VISIBLE
            binding.searchResultsCount.visibility = View.GONE
            binding.topVideosLabel.visibility = View.GONE
            binding.topVideosRecyclerView.visibility = View.GONE
            binding.categoryGridRecyclerView.visibility = View.GONE
            binding.categorySectionsContainer.visibility = View.GONE
            return
        } else {
            binding.noResultsLayout.visibility = View.GONE
        }
        
        // Show search results count
        if (isSearchMode) {
            val totalResults = categories.size + topVideos.size + categoryVideos.sumOf { it.videos?.size ?: 0 }
            binding.searchResultsCount.text = "$totalResults result${if (totalResults != 1) "s" else ""} found"
            binding.searchResultsCount.visibility = View.VISIBLE
        } else {
            binding.searchResultsCount.visibility = View.GONE
        }
        
        // Update category grid
        // Royal 8i: 7 categories + सब देखें; a tap opens Reels filtered to it.
        val displayCategories = if (categories.size > 7) categories.take(7) else categories
        val showViewAll = categories.size > 7
        val showGrid = categories.isNotEmpty() && !hasActiveTextSearch()
        binding.categoryGridRecyclerView.visibility = if (showGrid) View.VISIBLE else View.GONE
        binding.homeCategoryHeader.visibility = if (showGrid) View.VISIBLE else View.GONE
        binding.homeCategorySeeAll.setOnClickListener { openCategoryPicker(categories) }
        binding.categoryGridRecyclerView.layoutManager = GridLayoutManager(requireContext(), 4)
        binding.categoryGridRecyclerView.isNestedScrollingEnabled = false
        binding.categoryGridRecyclerView.adapter = CategoryGridAdapter(
            displayCategories,
            onItemClick = fun(cat) {
                if (cat.id == -1) openCategoryPicker(categories) else openCategoryReels(cat)
            },
            showViewAll = showViewAll
        )

        // Update top videos
        if (topVideos.isNotEmpty()) {
            val orderedTopVideos = VideoListUtils.orderVideos(topVideos)
            val showTopViewMore = if (hasActiveTextSearch()) {
                false
            } else {
                topVideosHasMore
            }
            binding.topVideosLabel.visibility = View.VISIBLE
            binding.topVideosRecyclerView.visibility = View.VISIBLE
            binding.topVideosViewAll.visibility = if (showTopViewMore) View.VISIBLE else View.GONE
            binding.topVideosRecyclerView.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            binding.topVideosRecyclerView.adapter = topVideosAdapter
            topVideosAdapter.submitList(
                VideoListUtils.withViewMoreTile(orderedTopVideos, showTopViewMore)
            )
            com.srijeesolution.rojgaarwaala.utils.ReelsPin.topVideos =
                orderedTopVideos.filter { it.id != null && !it.videoUrl.isNullOrBlank() }.map(com.srijeesolution.rojgaarwaala.utils.ReelsPin::fromTop)
        } else {
            binding.topVideosLabel.visibility = View.GONE
            binding.topVideosRecyclerView.visibility = View.GONE
            binding.topVideosViewAll.visibility = View.GONE
        }

        // Design 8b: home shows only Top Videos; category videos live in Reels.
        if (SHOW_CATEGORY_ROWS && categoryVideos.isNotEmpty()) {
            binding.categorySectionsContainer.visibility = View.GONE
            binding.categorySectionsContainer.removeAllViews()
            for (cat in categoryVideos) {
                if (!cat.videos.isNullOrEmpty()) {
                    val sectionView = LayoutInflater.from(requireContext()).inflate(R.layout.item_category_section, binding.categorySectionsContainer, false)
                    val sectionTitle = sectionView.findViewById<TextView>(R.id.sectionTitle)
                    val sectionIcon = sectionView.findViewById<ImageView>(R.id.sectionIcon)
                    val sectionViewAll = sectionView.findViewById<TextView>(R.id.sectionViewAll)
                    val sectionRecycler = sectionView.findViewById<RecyclerView>(R.id.sectionRecyclerView)
                    
                    sectionTitle.text = cat.title
                    Glide.with(sectionIcon.context).load(cat.iconFile).placeholder(R.drawable.no_image_placeholder).into(sectionIcon)

                    val orderedVideos = VideoListUtils.orderVideos(cat.videos ?: emptyList())
                    val sourceCategory = allCategoryVideos.find { it.id == cat.id } ?: cat
                    val sourcePreviewCount = sourceCategory.videos?.size ?: orderedVideos.size
                    val hasMoreInCategory = VideoListUtils.inferHasMore(
                        previewCount = sourcePreviewCount,
                        hasMore = sourceCategory.hasMore,
                        total = sourceCategory.videoTotal,
                    )
                    val showCategoryViewAll = !hasActiveTextSearch()
                    sectionViewAll.visibility = if (showCategoryViewAll) View.VISIBLE else View.GONE

                    sectionViewAll.setOnClickListener { openCategoryVideosList(cat) }

                    sectionRecycler.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
                    val adapter = VideoAdapter(onViewMoreClick = { openCategoryVideosList(cat) })
                    sectionRecycler.adapter = adapter
                    adapter.submitList(
                        VideoListUtils.withViewMoreTile(orderedVideos, showCategoryViewAll && hasMoreInCategory)
                    )
                    binding.categorySectionsContainer.addView(sectionView)
                }
            }
        } else {
            binding.categorySectionsContainer.visibility = View.GONE
        }
    }

    private fun maybeLoadNearbyJobs() {
        homePageViewModel.getNearbyScheduledImages(
            lat = ProfileLocationStore.latitude(sharedPrefs),
            lng = ProfileLocationStore.longitude(sharedPrefs),
            radiusKm = ProfileLocationStore.radiusKm(sharedPrefs),
            limit = 6,
            allCategories = true,
        )
    }

    private fun observeNearbyJobs() {
        homePageViewModel.nearbyJobsLiveData.observe(viewLifecycleOwner) { result ->
            val jobs = (result as? ApiResult.Success)?.data?.data?.images.orEmpty()
            val unseen = NewJobPopupStore.unseen(sharedPrefs, jobs)
            if (unseen.isNotEmpty()) {
                showNearbyJobsSheet(unseen)
            }
        }
    }

    private fun showNearbyJobsSheet(jobs: List<ImageData>) {
        val ctx = context ?: return
        NewJobPopupStore.markSeen(sharedPrefs, jobs)
        val dialog = BottomSheetDialog(ctx)
        val sheet = layoutInflater.inflate(R.layout.dialog_nearby_jobs, null)
        val cards = sheet.findViewById<android.widget.LinearLayout>(R.id.nearbyJobsCards)
        val withDistance = JobMapPins.withDistanceFrom(
            jobs,
            ProfileLocationStore.latitude(sharedPrefs),
            ProfileLocationStore.longitude(sharedPrefs),
        )
        sheet.findViewById<android.widget.TextView>(R.id.nearbyJobsTitle).text = Lang.t("पास के ${jobs.size} नए काम", "${jobs.size} new jobs near you")
        withDistance.take(6).forEach { job ->
            val card = layoutInflater.inflate(R.layout.item_nearby_job_card, cards, false)
            card.findViewById<android.widget.TextView>(R.id.nearbyJobTitle).text =
                job.title.orEmpty().ifBlank { "Free Job" }
            val place = job.areaName ?: job.location
            val salary = job.salaryText
            val posted = TimeUtils.formatPublishMeta(ctx, job.publishDate, job.createdAt)
            card.findViewById<android.widget.TextView>(R.id.nearbyJobMeta).text =
                listOfNotNull(place, salary, posted.takeIf { it.isNotBlank() }).joinToString(" · ")
            val distance = JobMapPins.distanceLabel(job.distanceKm)
            card.findViewById<android.widget.TextView>(R.id.nearbyJobDistance).apply {
                text = if (distance.isNotBlank()) "📍 $distance" else ""
                visibility = if (distance.isNotBlank()) View.VISIBLE else View.GONE
            }
            card.setOnClickListener {
                dialog.dismiss()
                (activity as? MainActivity)?.selectTabFromFragment(MainTabs.FREE_JOB)
            }
            cards.addView(card)
        }
        sheet.findViewById<View>(R.id.nearbyJobsSeeAll).setOnClickListener {
            dialog.dismiss()
            (activity as? MainActivity)?.selectTabFromFragment(MainTabs.FREE_JOB)
        }
        dialog.setContentView(sheet)
        // Let the sheet's own rounded top show instead of the default white box.
        (sheet.parent as? View)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        dialog.show()
    }

    private fun callApi() {
        binding.loaderLayout.visibility = View.VISIBLE
        binding.homeProgressBar.visibility = View.VISIBLE
        binding.topVideosLabel.visibility = View.INVISIBLE
        binding.topVideosRecyclerView.visibility = View.INVISIBLE
        binding.topVideosViewAll.visibility = View.INVISIBLE
        binding.categoryGridRecyclerView.visibility = View.INVISIBLE
        binding.categorySectionsContainer.visibility = View.INVISIBLE
        homePageViewModel.getHomePageData("")
    }

    override fun onDestroyView() {
        stopPunchElapsedTicker()
        bannerHandler?.removeCallbacksAndMessages(null)
        _binding = null
        super.onDestroyView()
    }

    private fun bindHomeAttendance(today: EmployeeToday?) {
        punchInAtMillis = PunchElapsedFormatter.parseClock(today?.date, today?.punchInAt)
        punchOutAtMillis = PunchElapsedFormatter.parseClock(today?.date, today?.punchOutAt)

        val showIn = today?.canPunchIn == true
        val showOut = today?.canPunchOut == true
        binding.homePunchInButton.visibility = if (showIn) View.VISIBLE else View.GONE
        binding.homePunchOutButton.visibility = if (showOut) View.VISIBLE else View.GONE
        binding.homePunchOutButton.apply {
            val params = layoutParams as? android.widget.LinearLayout.LayoutParams
            params?.topMargin = if (showIn && showOut) {
                (8 * resources.displayMetrics.density).toInt()
            } else {
                0
            }
            layoutParams = params
        }
        binding.homePunchHintText.visibility = if (showIn) View.VISIBLE else View.GONE
        binding.homePunchButtonsRow.visibility =
            if (showIn || showOut) View.VISIBLE else View.GONE

        if (punchInAtMillis != null) {
            binding.homePunchElapsedText.visibility = View.VISIBLE
            startPunchElapsedTicker()
        } else {
            stopPunchElapsedTicker()
            binding.homePunchElapsedText.visibility = View.GONE
        }
    }

    private fun startPunchElapsedTicker() {
        if (_binding == null || punchInAtMillis == null) return
        if (elapsedHandler == null) elapsedHandler = Handler(Looper.getMainLooper())
        elapsedHandler?.removeCallbacks(elapsedTick)
        renderPunchElapsed()
        if (punchOutAtMillis == null) {
            elapsedHandler?.postDelayed(elapsedTick, 1000)
        }
    }

    private fun stopPunchElapsedTicker() {
        elapsedHandler?.removeCallbacks(elapsedTick)
    }

    private fun renderPunchElapsed() {
        val binding = _binding ?: return
        val punchIn = punchInAtMillis ?: return
        binding.homePunchElapsedText.text = PunchElapsedFormatter.formatHindi(
            PunchElapsedFormatter.elapsedMillis(punchIn, System.currentTimeMillis(), punchOutAtMillis),
            running = punchOutAtMillis == null,
        )
    }

    private fun observeHomePageData() {
        homePageViewModel.homepageLiveData.observe(viewLifecycleOwner) { apiResponse ->
            when (apiResponse) {
                is ApiResult.Loading -> {
                    binding.loaderLayout.visibility = View.VISIBLE
                    binding.homeProgressBar.visibility = View.VISIBLE
                    binding.topVideosLabel.visibility = View.INVISIBLE
                    binding.topVideosRecyclerView.visibility = View.INVISIBLE
                    binding.categoryGridRecyclerView.visibility = View.INVISIBLE
                    binding.categorySectionsContainer.visibility = View.INVISIBLE
                }
                is ApiResult.Success -> {
                    binding.loaderLayout.visibility = View.GONE
                    binding.homeProgressBar.visibility = View.GONE
                    binding.topVideosLabel.visibility = View.VISIBLE
                    binding.topVideosRecyclerView.visibility = View.VISIBLE
                    binding.categorySectionsContainer.visibility = View.GONE
                    
                    val data = apiResponse.data?.dataObj
                    isEmployee = data?.userDetails?.isEmployee == true
                    if (isEmployee) {
                        attendanceViewModel.loadDashboard()
                    }
                    bannerList = orderBanners(data?.bannerList ?: emptyList())
                    setupBannerSlider()
                    
                    // Store all data for search functionality
                    allTopVideos = VideoListUtils.orderVideos(data?.topVideos ?: emptyList())
                    topVideosHasMore = VideoListUtils.inferHasMore(
                        previewCount = allTopVideos.size,
                        hasMore = data?.topVideosHasMore,
                        total = data?.topVideosTotal,
                    )
                    allCategoryList = data?.categoryList ?: emptyList<Category>()
                    allCategoryVideos = (data?.categoryVideos ?: emptyList()).map { category ->
                        val orderedVideos = VideoListUtils.orderVideos(category.videos ?: emptyList())
                        category.copy(videos = ArrayList(orderedVideos))
                    }

                    // Start background video preloading for better user experience
                    startBackgroundVideoPreloading()

                    // Apply toolbar search/location if any
                    applyFromToolbarState()
                }
                is ApiResult.Error -> {
                    binding.loaderLayout.visibility = View.GONE
                    binding.homeProgressBar.visibility = View.GONE
                    binding.topVideosLabel.visibility = View.VISIBLE
                    binding.topVideosRecyclerView.visibility = View.VISIBLE
                    binding.categorySectionsContainer.visibility = View.GONE
                    Toast.makeText(requireContext(), Lang.t("होम लोड नहीं हुआ, फिर कोशिश करें", "Could not load home, try again"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun orderBanners(banners: List<BannerList>): List<BannerList> {
        return banners.sortedWith(
            compareBy<BannerList> { it.position ?: Int.MAX_VALUE }
                .thenBy { it.id ?: Int.MAX_VALUE }
        )
    }

    private fun setupBannerSlider() {
        currentBannerPage = 0
        if (bannerList.isEmpty()) {
            binding.bannerViewPager.visibility = View.GONE
            binding.bannerIndicator.visibility = View.GONE
            bannerHandler?.removeCallbacksAndMessages(null)
            return
        }
        binding.bannerViewPager.visibility = View.VISIBLE
        binding.bannerIndicator.visibility = View.VISIBLE
        val bannerAdapter = ImagePagerAdapter(ArrayList(bannerList)) { hold ->
            // Paused or full screen: stop sliding to the next banner until the user lets go.
            if (hold) bannerHandler?.removeCallbacksAndMessages(null) else startBannerAutoSlide()
        }
        binding.bannerViewPager.adapter = bannerAdapter
        setupBannerIndicator()
        startBannerAutoSlide()
        binding.bannerViewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                currentBannerPage = position
                updateBannerIndicator(position)
            }
        })
    }

    private fun setupBannerIndicator() {
        val indicatorLayout = binding.bannerIndicator
        indicatorLayout.removeAllViews()
        val size = bannerList.size
        for (i in 0 until size) {
            val dot = ImageView(requireContext())
            val params = LinearLayout.LayoutParams(16, 16)
            params.marginEnd = 8
            dot.layoutParams = params
            dot.setImageResource(if (i == 0) R.drawable.indicator_dot_selected else R.drawable.indicator_dot_unselected)
            indicatorLayout.addView(dot)
        }
    }

    private fun updateBannerIndicator(selected: Int) {
        val indicatorLayout = binding.bannerIndicator
        for (i in 0 until indicatorLayout.childCount) {
            val dot = indicatorLayout.getChildAt(i) as ImageView
            dot.setImageResource(if (i == selected) R.drawable.indicator_dot_selected else R.drawable.indicator_dot_unselected)
        }
    }

    private fun startBannerAutoSlide() {
        bannerHandler?.removeCallbacksAndMessages(null)
        if (bannerList.size <= 1) return
        bannerHandler = Handler(Looper.getMainLooper())
        bannerRunnable = object : Runnable {
            override fun run() {
                val nextPage = (currentBannerPage + 1) % bannerList.size
                binding.bannerViewPager.setCurrentItem(nextPage, true)
                bannerHandler?.postDelayed(this, 3500)
            }
        }
        bannerHandler?.postDelayed(bannerRunnable!!, 3500)
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun startBackgroundVideoPreloading() {
        try {
            // Collect all video URLs from top videos and category videos
            val videoUrls = mutableListOf<String>()
            
            // Add top videos
            allTopVideos.forEach { video ->
                video.videoUrl?.let { url ->
                    if (url.isNotEmpty()) {
                        videoUrls.add(url)
                    }
                }
            }
            
            // Add category videos (limit to first 10 videos per category to avoid overwhelming)
            allCategoryVideos.forEach { categoryVideo ->
                categoryVideo.videos?.take(VideoListUtils.PREVIEW_LIMIT)?.forEach { video ->
                    video.videoUrl?.let { url ->
                        if (url.isNotEmpty()) {
                            videoUrls.add(url)
                        }
                    }
                }
            }
            
            // Start background preloading
            if (videoUrls.isNotEmpty()) {
                Log.d("HomeFragment", "Starting background preload for ${videoUrls.size} videos")
                VideoCacheManager.preloadVideosInBackground(requireContext(), videoUrls)
            }
            
        } catch (e: Exception) {
            Log.e("HomeFragment", "Error starting background preload: ${e.message}")
        }
    }
}

class CategoryGridViewHolder(view: View) : RecyclerView.ViewHolder(view) {
    val icon: ImageView = view.findViewById(R.id.categoryGridIcon)
    val title: TextView = view.findViewById(R.id.categoryGridTitle)
}

/** Design 8b: no category video rows on home. */
private const val SHOW_CATEGORY_ROWS = false
