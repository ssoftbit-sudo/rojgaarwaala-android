package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.srijeesolution.rojgaarwaala.BuildConfig
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.AndroidUpdateConfig
import com.srijeesolution.rojgaarwaala.network.constant.NetworkBaseUrls
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.network.retorfit.RetrofitApiService
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.HomePageViewModel
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.MainToolbarViewModel
import com.srijeesolution.rojgaarwaala.utils.AppUpdatePolicy
import com.srijeesolution.rojgaarwaala.utils.DeviceKeyUtils
import com.srijeesolution.rojgaarwaala.utils.InAppNotification
import com.srijeesolution.rojgaarwaala.utils.InAppNotificationInbox
import com.srijeesolution.rojgaarwaala.utils.InAppNotificationStore
import com.srijeesolution.rojgaarwaala.utils.JobAlertNavigation
import com.srijeesolution.rojgaarwaala.utils.JobPreferenceGate
import com.srijeesolution.rojgaarwaala.utils.MainTabs
import com.srijeesolution.rojgaarwaala.utils.NotificationUtils
import com.srijeesolution.rojgaarwaala.utils.HomeLocationDefaults
import com.srijeesolution.rojgaarwaala.utils.ProfileGate
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity(), com.srijeesolution.rojgaarwaala.utils.ManualEdgeToEdge {

    private lateinit var rootView: LinearLayout
    private lateinit var mainToolbar: LinearLayout
    private lateinit var mainSearchRow: LinearLayout
    private lateinit var mainSearchEdit: EditText
    private lateinit var mainSearchClear: ImageButton
    private lateinit var toolbarTitle: TextView
    private lateinit var toolbarLocationLabel: TextView
    private lateinit var toolbarNotification: ImageButton
    private lateinit var toolbarNotificationContainer: FrameLayout
    private lateinit var toolbarNotificationBadge: TextView
    private lateinit var toolbarOverflow: ImageButton
    private lateinit var bottomNav: LinearLayout

    private lateinit var tabReels: LinearLayout
    private lateinit var tabFreeJob: LinearLayout
    private lateinit var tabHome: LinearLayout
    private lateinit var tabNotifications: LinearLayout
    private lateinit var tabSettings: LinearLayout

    private lateinit var iconReels: ImageView
    private lateinit var iconFreeJob: ImageView
    private lateinit var iconHome: ImageView
    private lateinit var iconNotifications: ImageView
    private lateinit var iconSettings: ImageView

    private lateinit var textReels: TextView
    private lateinit var textFreeJob: TextView
    private lateinit var textHome: TextView
    private lateinit var textNotifications: TextView
    private lateinit var textSettings: TextView

    private lateinit var pillHome: FrameLayout
    private lateinit var reelsNavBadge: View
    private lateinit var notificationsNavBadge: TextView

    private val mainToolbarViewModel: MainToolbarViewModel by viewModels()
    private val homePageViewModel: HomePageViewModel by viewModels()

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    @Inject
    lateinit var dayJobRepository: com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository

    private var currentTabIndex = MainTabs.HOME
    private var notificationProcessed = false

    private var jobPreferenceState = JobPreferenceGate.State.UNKNOWN
    private var missingJobPreferences: List<JobPreferenceGate.Field> = emptyList()
    private var jobPreferenceDialog: AlertDialog? = null
    private var swallowingGesture = false

    private var updateCheckJob: Job? = null
    private var updateDialog: AlertDialog? = null

    private val pickLocationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val location =
                result.data?.getStringExtra(LocationPickerActivity.EXTRA_SELECTED_LOCATION).orEmpty()
            if (location.isNotBlank()) {
                val normalized = HomeLocationDefaults.normalize(location)
                mainToolbarViewModel.setSelectedLocation(normalized)
                sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.HOME_SELECTED_LOCATION, normalized))
                Toast.makeText(this, location, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 16 no longer calls onBackPressed(); route back here instead.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })
        if (!sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        if (!ProfileGate.isComplete(sharedPrefs)) {
            startActivity(ProfileGate.requiredProfileIntent(this))
            finish()
            return
        }
        setContentView(R.layout.activity_main)

        NotificationUtils.requestNotificationPermission(this)
        NotificationUtils.getFirebaseToken { token ->
            if (token.isNotEmpty()) {
                val changed = sharedPrefs.getPrefs(SharedPrefsConstant.FCM_TOKEN, "") != token
                sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.FCM_TOKEN, token))
                // The server links the token on any signed-in call. Make one now, so a new
                // user gets alerts even if they close the app straight away.
                if (changed) lifecycleScope.launch { dayJobRepository.meta() }
            }
        }

        bindViews()
        setupSystemNavigationBar()
        restoreToolbarState()
        setupToolbarChrome()
        setupBottomNav()
        setupStoriesNavBadgeObserver()
        observeJobPreference()
        preloadStories()

        // After a language change the activity is recreated: reopen the same tab
        // so the toolbar and bottom bar match it.
        selectTab(savedInstanceState?.getInt(STATE_TAB, MainTabs.HOME) ?: MainTabs.HOME)

        handleNotificationNavigation(intent)
        checkForBackgroundNotification()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_TAB, currentTabIndex)
    }

    private fun bindViews() {
        rootView = findViewById(R.id.root)
        mainToolbar = findViewById(R.id.mainToolbar)
        mainSearchRow = findViewById(R.id.mainSearchRow)
        mainSearchEdit = findViewById(R.id.mainSearchEdit)
        mainSearchClear = findViewById(R.id.mainSearchClear)
        toolbarTitle = findViewById(R.id.toolbarTitle)
        toolbarLocationLabel = findViewById(R.id.toolbarLocationLabel)
        toolbarNotification = findViewById(R.id.toolbarNotification)
        toolbarNotificationContainer = findViewById(R.id.toolbarNotificationContainer)
        toolbarNotificationBadge = findViewById(R.id.toolbarNotificationBadge)
        toolbarOverflow = findViewById(R.id.toolbarOverflow)
        bottomNav = findViewById(R.id.customBottomNav)

        tabReels = findViewById(R.id.tabReels)
        tabFreeJob = findViewById(R.id.tabFreeJob)
        tabHome = findViewById(R.id.tabHome)
        tabNotifications = findViewById(R.id.tabNotifications)
        tabSettings = findViewById(R.id.tabSettings)

        iconReels = findViewById(R.id.iconReels)
        iconFreeJob = findViewById(R.id.iconFreeJob)
        iconHome = findViewById(R.id.iconHome)
        iconNotifications = findViewById(R.id.iconNotifications)
        iconSettings = findViewById(R.id.iconSettings)

        textReels = findViewById(R.id.textReels)
        textFreeJob = findViewById(R.id.textFreeJob)
        textHome = findViewById(R.id.textHome)
        textNotifications = findViewById(R.id.textNotifications)
        textSettings = findViewById(R.id.textSettings)
        // Labels follow the app's language (as the screen titles do), not the phone's.
        textReels.text = Lang.t("जॉब रील्स", "Job Reels")
        textFreeJob.text = Lang.t("फ्री जॉब", "Free Job")
        textHome.text = Lang.t("होम", "Home")
        textNotifications.text = Lang.t("सूचनाएँ", "Alerts")
        textSettings.text = Lang.t("सेटिंग्स", "More")

        pillHome = findViewById(R.id.pillHome)
        reelsNavBadge = findViewById(R.id.reelsNavBadge)
        notificationsNavBadge = findViewById(R.id.notificationsNavBadge)
    }

    private fun restoreToolbarState() {
        val savedLocation = sharedPrefs.getPrefs(
            SharedPrefsConstant.HOME_SELECTED_LOCATION,
            "",
        ).orEmpty()
        val location = HomeLocationDefaults.normalize(savedLocation)
        mainToolbarViewModel.setSelectedLocation(location)
        if (savedLocation.isBlank()) {
            sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.HOME_SELECTED_LOCATION, location))
        }

        mainToolbarViewModel.searchQuery.observe(this) { query ->
            val safeQuery = query.orEmpty()
            if (mainSearchEdit.text?.toString().orEmpty() != safeQuery) {
                mainSearchEdit.setText(safeQuery)
                mainSearchEdit.setSelection(safeQuery.length)
            }
            mainSearchClear.visibility = if (safeQuery.isBlank()) View.GONE else View.VISIBLE
        }

        mainToolbarViewModel.selectedLocation.observe(this) { location ->
            updateSelectedLocationUi(location.orEmpty())
        }
    }

    private fun setupToolbarChrome() {
        mainSearchEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                mainToolbarViewModel.setSearchQuery(query)
                mainSearchClear.visibility = if (query.isBlank()) View.GONE else View.VISIBLE
            }
        })

        mainSearchClear.setOnClickListener {
            mainSearchEdit.setText("")
            mainToolbarViewModel.setSearchQuery("")
            hideKeyboard(mainSearchEdit)
        }

        // The bell lives in the bottom bar and the old ⋮ menu items live in Settings.
        toolbarNotificationContainer.visibility = View.GONE
        toolbarOverflow.visibility = View.GONE
        toolbarLocationLabel.setOnClickListener {
            pickLocationLauncher.launch(Intent(this, LocationPickerActivity::class.java))
        }

        refreshNotificationUi()
    }

    fun currentLocationText(): String = toolbarLocationLabel.text?.toString().orEmpty()

    fun openLocationPicker() {
        pickLocationLauncher.launch(Intent(this, LocationPickerActivity::class.java))
    }

    fun openJobStatusScreen() {
        if (sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            startActivity(Intent(this, AppliedJobsActivity::class.java))
        } else {
            startActivity(Intent(this, LoginActivity::class.java))
            Toast.makeText(this, Lang.t("नौकरी का हाल देखने के लिए लॉगिन करें", "Log in to see job status"), Toast.LENGTH_SHORT).show()
        }
    }

    fun openPaidApplicationsScreen() {
        if (sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            startActivity(
                Intent(this, AppliedJobsActivity::class.java).apply {
                    putExtra(AppliedJobsActivity.EXTRA_PAID_ONLY, true)
                },
            )
        } else {
            startActivity(Intent(this, LoginActivity::class.java))
            Toast.makeText(this, Lang.t("पैसे दिए आवेदन देखने के लिए लॉगिन करें", "Log in to see paid applications"), Toast.LENGTH_SHORT).show()
        }
    }

    fun openAddJob() {
        if (sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            selectTab(MainTabs.ADD_JOB)
        } else {
            startActivity(Intent(this, LoginActivity::class.java))
            Toast.makeText(this, Lang.t("काम डालने के लिए लॉगिन करें", "Log in to post a job"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateNotificationBadge(count: Int) {
        if (count > 0) {
            notificationsNavBadge.visibility = View.VISIBLE
            notificationsNavBadge.text = if (count > 9) "9+" else count.toString()
        } else {
            notificationsNavBadge.visibility = View.GONE
        }
    }

    fun refreshNotificationUi() {
        updateNotificationBadge(InAppNotificationStore.unreadCount(sharedPrefs))
    }

    private fun showOverflowMenu() {
        val popup = PopupMenu(this, toolbarOverflow)
        popup.menu.add(0, MENU_ADD_JOB, 0, getString(R.string.add_job))
        popup.menu.add(0, MENU_JOB_STATUS, 1, getString(R.string.job_status))
        popup.menu.add(0, MENU_PAID_APPLICATIONS, 2, getString(R.string.paid_applications))
        popup.menu.add(0, MENU_HELP_DESK, 3, getString(R.string.help_desk))
        popup.menu.add(0, MENU_LOCATION, 4, getString(R.string.change_location))

        val isDefaultLocation = HomeLocationDefaults.skipsDistrictFilter(
            mainToolbarViewModel.selectedLocation.value,
        )
        if (!isDefaultLocation) {
            popup.menu.add(0, MENU_CLEAR_LOCATION, 5, getString(R.string.reset_all_chhattisgarh))
        }

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_ADD_JOB -> {
                    openAddJob()
                    true
                }
                MENU_JOB_STATUS -> {
                    openJobStatusScreen()
                    true
                }
                MENU_HELP_DESK -> {
                    startActivity(Intent(this, HelpDeskActivity::class.java))
                    true
                }
                MENU_PAID_APPLICATIONS -> {
                    openPaidApplicationsScreen()
                    true
                }
                MENU_LOCATION -> {
                    pickLocationLauncher.launch(Intent(this, LocationPickerActivity::class.java))
                    true
                }
                MENU_CLEAR_LOCATION -> {
                    clearSelectedLocation()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    fun openProfileSection() {
        if (sharedPrefs.getPrefs(SharedPrefsConstant.USER_LOGGED_IN_STATUS, false)) {
            selectTab(MainTabs.PROFILE)
        } else {
            startActivity(Intent(this, LoginActivity::class.java))
            Toast.makeText(this, Lang.t("प्रोफ़ाइल के लिए लॉगिन करें", "Log in to open your profile"), Toast.LENGTH_SHORT).show()
        }
    }

    fun clearSelectedLocation() {
        val defaultLocation = HomeLocationDefaults.ALL_CHHATTISGARH
        mainToolbarViewModel.setSelectedLocation(defaultLocation)
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.HOME_SELECTED_LOCATION, defaultLocation))
        Toast.makeText(this, R.string.location_reset_all_cg, Toast.LENGTH_SHORT).show()
    }

    private fun updateSelectedLocationUi(location: String) {
        val safeLocation = location.trim()
        toolbarLocationLabel.text = safeLocation
        (supportFragmentManager.findFragmentById(R.id.fragment_container) as? HomeFragment)?.setHeroLocation(safeLocation)
        toolbarLocationLabel.visibility = if (safeLocation.isBlank()) View.GONE else View.VISIBLE
    }

    private fun setupStoriesNavBadgeObserver() {
        homePageViewModel.hasUnseenStoriesLiveData.observe(this) { hasUnseen ->
            reelsNavBadge.visibility = if (hasUnseen) View.VISIBLE else View.GONE
        }
    }

    private fun setupBottomNav() {
        tabReels.setOnClickListener { selectTab(MainTabs.REELS) }
        tabFreeJob.setOnClickListener { selectTab(MainTabs.FREE_JOB) }
        tabHome.setOnClickListener { selectTab(MainTabs.HOME) }
        tabNotifications.setOnClickListener { selectTab(MainTabs.NOTIFICATIONS) }
        tabSettings.setOnClickListener { selectTab(MainTabs.SETTINGS) }
    }

    private fun updateChromeForTab(index: Int) {
        val isHome = index == MainTabs.HOME
        // Reels run edge to edge like the design; every other tab keeps the header.
        // Reels run edge to edge; Home has its own Royal hero.
        mainToolbar.visibility = if (index in setOf(MainTabs.REELS, MainTabs.HOME, MainTabs.SETTINGS, MainTabs.NOTIFICATIONS, MainTabs.PROFILE, MainTabs.FREE_JOB, MainTabs.ADD_JOB)) View.GONE else View.VISIBLE
        // Profile and Post a job have no green header: dark status-bar icons on the light page.
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars =
            index == MainTabs.PROFILE || index == MainTabs.ADD_JOB
        // Screens opened from More (Profile, Post a job) have a back arrow, not the bottom bar.
        (bottomNav.parent as? View)?.visibility = if (index in MainTabs.bottomOrder) View.VISIBLE else View.GONE
        // Search left the home header in the Royal design.
        mainSearchRow.visibility = View.GONE
        toolbarTitle.alpha = if (isHome) 1f else 0.92f
        toolbarTitle.text = getString(
            when (index) {
                MainTabs.HOME -> R.string.home
                MainTabs.PROFILE -> R.string.profile
                MainTabs.ADD_JOB -> R.string.add_job
                MainTabs.CATEGORIES -> R.string.categories
                MainTabs.FREE_JOB -> R.string.free_job
                MainTabs.STORIES -> R.string.stories
                MainTabs.REELS -> R.string.nav_reels
                MainTabs.NOTIFICATIONS -> R.string.nav_notifications
                MainTabs.SETTINGS -> R.string.nav_settings
                else -> R.string.app_name
            }
        )
    }

    private fun refreshNotificationBadgeUi() {
        updateNotificationBadge(InAppNotificationStore.unreadCount(sharedPrefs))
    }

    /** Tabs visited before this one, so back returns to them in order. */
    private val tabHistory = ArrayDeque<Int>()
    private var goingBack = false

    private fun selectTab(index: Int) {
        if (!goingBack && index != currentTabIndex) {
            tabHistory.remove(index)
            tabHistory.addLast(currentTabIndex)
        }
        currentTabIndex = index
        // Coming back from Profile, the preference may just have been saved. Ask again
        // rather than block on the old answer while the fresh one is on its way.
        if (JobPreferenceGate.blocks(jobPreferenceState, index)) {
            refreshJobPreference()
        }
        val selectedColor = ContextCompat.getColor(this, R.color.royal_gold)
        val unselectedColor = ContextCompat.getColor(this, R.color.nav_unselected)

        listOf(iconReels, iconFreeJob, iconNotifications, iconSettings).forEach {
            it.setColorFilter(unselectedColor)
        }
        listOf(textReels, textFreeJob, textHome, textNotifications, textSettings).forEach {
            it.setTextColor(unselectedColor)
        }
        fun mark(icon: ImageView, text: TextView) {
            icon.setColorFilter(selectedColor)
            text.setTextColor(selectedColor)
        }

        // Home is the raised button: filled when it is the current tab, a quiet
        // disc with an orange icon otherwise so it still reads as the way back.
        val onHome = index == MainTabs.HOME
        pillHome.setBackgroundResource(
            if (onHome) R.drawable.bg_bottom_nav_home_selected else R.drawable.bg_bottom_nav_home_idle,
        )
        iconHome.setColorFilter(if (onHome) ContextCompat.getColor(this, R.color.on_brand) else selectedColor)

        when (index) {
            MainTabs.HOME -> {
                textHome.setTextColor(selectedColor)
                showFragment(HomeFragment())
            }
            MainTabs.REELS -> {
                mark(iconReels, textReels)
                homePageViewModel.dismissStoriesNavBadge()
                showFragment(ReelsFragment())
            }
            MainTabs.FREE_JOB -> {
                mark(iconFreeJob, textFreeJob)
                showFragment(ImagesFragment())
            }
            MainTabs.NOTIFICATIONS -> {
                mark(iconNotifications, textNotifications)
                showFragment(NotificationsFragment())
            }
            MainTabs.SETTINGS -> {
                mark(iconSettings, textSettings)
                showFragment(SettingsFragment())
            }
            MainTabs.PROFILE -> showFragment(ProfileFragment.newInstance())
            MainTabs.ADD_JOB -> showFragment(AddJobFragment())
            MainTabs.CATEGORIES -> showFragment(CategoriesFragment())
            MainTabs.STORIES -> {
                homePageViewModel.dismissStoriesNavBadge()
                showFragment(StoriesFragment())
            }
        }
        updateChromeForTab(index)
        refreshNotificationUi()
    }

    private fun showFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }

    private fun preloadStories() {
        val deviceKey = DeviceKeyUtils.getOrCreateDeviceKey(sharedPrefs)
        homePageViewModel.preloadStories(deviceKey)
    }

    fun selectTabFromFragment(index: Int) {
        selectTab(index)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        notificationProcessed = false
        handleNotificationNavigation(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationBadgeUi()
        refreshNotificationUi()
        val deviceKey = DeviceKeyUtils.getOrCreateDeviceKey(sharedPrefs)
        homePageViewModel.getActiveStories(deviceKey, forceRefresh = true)
        intent?.let { incoming ->
            if (incoming.hasExtra("type") || incoming.hasExtra("notification_type") || incoming.data != null) {
                handleNotificationNavigation(incoming)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        checkForBackgroundNotification()
        checkForAppUpdate()
        refreshJobPreference()
    }

    private fun observeJobPreference() {
        homePageViewModel.profileUpdateLiveData.observe(this) { result ->
            // A failed load leaves the last known answer alone: no network must not lock anyone out.
            val profile = (result as? ApiResult.Success)?.data?.dataObj?.userDetails ?: return@observe
            missingJobPreferences = JobPreferenceGate.missingFields(
                categories = profile.preferredJobCategories,
                legacyCategory = profile.preferredJobCategory,
                address = profile.address,
                latitude = profile.latitude,
                longitude = profile.longitude,
                district = profile.district,
            )
            jobPreferenceState = JobPreferenceGate.stateFor(missingJobPreferences)
            if (jobPreferenceState == JobPreferenceGate.State.PRESENT) {
                jobPreferenceDialog?.dismiss()
            }
        }
    }

    private fun refreshJobPreference() {
        if (jobPreferenceState == JobPreferenceGate.State.PRESENT) return
        jobPreferenceState = JobPreferenceGate.State.UNKNOWN
        homePageViewModel.getProfileData()
    }

    /**
     * Any touch on the Home or Free Job content is stopped here while the profile is
     * missing preferred work, the current address or the district. The toolbar and bottom bar stay live so Profile is reachable.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swallowingGesture = JobPreferenceGate.blocks(jobPreferenceState, currentTabIndex) &&
                    isInsideTabContent(ev)
                if (swallowingGesture) {
                    showJobPreferenceDialog()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swallowingGesture) {
                    swallowingGesture = false
                    return true
                }
            }
            else -> if (swallowingGesture) return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun isInsideTabContent(ev: MotionEvent): Boolean {
        val content = findViewById<View>(R.id.fragment_container) ?: return false
        val location = IntArray(2)
        content.getLocationOnScreen(location)
        return ev.rawX >= location[0] && ev.rawX <= location[0] + content.width &&
            ev.rawY >= location[1] && ev.rawY <= location[1] + content.height
    }

    private fun showJobPreferenceDialog() {
        if (jobPreferenceDialog?.isShowing == true || isFinishing || isDestroyed) return
        jobPreferenceDialog = AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("पहले नौकरी की पसंद पूरी करें", "Complete your job preferences first"))
            .setMessage(JobPreferenceGate.message(missingJobPreferences))
            .setPositiveButton(Lang.t("प्रोफ़ाइल खोलें", "Open profile")) { _, _ -> selectTab(MainTabs.PROFILE) }
            .setNegativeButton(Lang.t("रद्द करें", "Cancel"), null)
            .show()
    }

    override fun onDestroy() {
        updateDialog?.dismiss()
        updateDialog = null
        jobPreferenceDialog?.dismiss()
        jobPreferenceDialog = null
        super.onDestroy()
    }

    /**
     * Silent version check against /api/app-config. Runs on every return to the
     * home screen, not only cold start, so an app left in the background still
     * learns about a release once admin raises the latest version code.
     */
    private fun checkForAppUpdate() {
        if (updateDialog?.isShowing == true || updateCheckJob?.isActive == true) return
        val sinceLastCheck = SystemClock.elapsedRealtime() - lastUpdateCheckAt
        if (lastUpdateCheckAt > 0 && sinceLastCheck < UPDATE_CHECK_INTERVAL_MS) return

        updateCheckJob = lifecycleScope.launch {
            val config = try {
                val response = withContext(Dispatchers.IO) {
                    RetrofitApiService.create(NetworkBaseUrls.BASE_URL)
                        .getAppConfig(BuildConfig.VERSION_CODE)
                }
                if (response.isSuccessful) response.body()?.data?.android else null
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w("MainActivity", "app-config check failed; continuing", t)
                null
            } ?: return@launch

            lastUpdateCheckAt = SystemClock.elapsedRealtime()
            if (isFinishing || isDestroyed) return@launch

            val prompt = AppUpdatePolicy.decide(
                installedVersionCode = BuildConfig.VERSION_CODE,
                minVersionCode = config.minVersionCode,
                latestVersionCode = config.latestVersionCode,
                forceUpdate = config.forceUpdate,
            )
            when (prompt) {
                AppUpdatePolicy.Prompt.NONE -> Unit
                AppUpdatePolicy.Prompt.REQUIRED -> showUpdateDialog(config, required = true)
                AppUpdatePolicy.Prompt.OPTIONAL -> {
                    // "Later" hides the prompt for this release until the app is reopened.
                    if (snoozedLatestVersionCode != config.latestVersionCode) {
                        showUpdateDialog(config, required = false)
                    }
                }
            }
        }
    }

    private fun showUpdateDialog(config: AndroidUpdateConfig, required: Boolean) {
        val title = if (required) {
            config.title?.takeIf { it.isNotBlank() } ?: Lang.t("अपडेट ज़रूरी है", "Update required")
        } else {
            Lang.t("नया अपडेट आया है", "Update available")
        }
        val message = config.message?.takeIf { it.isNotBlank() }
            ?: Lang.t("रोज़गारवाला का नया रूप तैयार है। Play Store से अपडेट करें।", "A new version of Rojgaarwaala is ready. Update from Play Store.")
        val storeUrl = config.storeUrl?.takeIf { it.isNotBlank() }
            ?: "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"

        val dialog = AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(!required)
            .setPositiveButton(Lang.t("अपडेट करें", "Update"), null)
            .setNegativeButton(if (required) Lang.t("बंद करें", "Exit") else Lang.t("बाद में", "Later")) { _, _ ->
                if (required) {
                    finishAffinity()
                } else {
                    snoozedLatestVersionCode = config.latestVersionCode
                }
            }
            .create()
        dialog.setOnCancelListener { snoozedLatestVersionCode = config.latestVersionCode }
        dialog.show()
        // Set after show() so a required dialog stays up when the user comes
        // back from Play Store without updating.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            openPlayStore(storeUrl)
            if (!required) dialog.dismiss()
        }
        updateDialog = dialog
    }

    private fun openPlayStore(storeUrl: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(storeUrl)))
        } catch (_: Exception) {
            try {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("market://details?id=${BuildConfig.APPLICATION_ID}"),
                    ),
                )
            } catch (_: Exception) {
                Toast.makeText(this, "Play Store could not be opened.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleBack() {
        val prev = tabHistory.removeLastOrNull()
            ?: if (currentTabIndex != MainTabs.HOME) MainTabs.HOME else null
        if (prev == null) {
            finish()
        } else {
            goingBack = true
            selectTab(prev)
            goingBack = false
        }
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun handleNotificationNavigation(intent: Intent?) {
        if (notificationProcessed) return

        intent?.let {
            if (it.getBooleanExtra(EXTRA_OPEN_REELS, false)) {
                it.removeExtra(EXTRA_OPEN_REELS)
                selectTab(MainTabs.REELS)
                return
            }
            var notificationType = it.getStringExtra("notification_type")
            var notificationId = it.getStringExtra("notification_id")

            if (notificationType.isNullOrEmpty()) notificationType = it.getStringExtra("type")
            if (notificationId.isNullOrEmpty()) notificationId = it.getStringExtra("id")
            if (notificationId.isNullOrEmpty()) notificationId = it.getStringExtra("scheduled_image_id")

            if (notificationType.isNullOrEmpty() && notificationId.isNullOrEmpty()) {
                it.data?.let { uri ->
                    notificationType = uri.getQueryParameter("type")
                    notificationId = uri.getQueryParameter("id")
                        ?: uri.getQueryParameter("application_id")
                }
            }

            var applicationId = it.getStringExtra("application_id")
            if (applicationId.isNullOrEmpty()) {
                applicationId = notificationId
            }
            if (applicationId.isNullOrEmpty()) {
                it.data?.let { uri ->
                    applicationId = uri.getQueryParameter("application_id")
                }
            }

            val resolvedType = notificationType?.takeIf { it.isNotEmpty() } ?: return
            if (!it.getBooleanExtra("from_inbox", false)) {
                rememberIncomingNotification(it, resolvedType, notificationId ?: applicationId)
            }

            when (resolvedType) {
                "home" -> selectTab(MainTabs.HOME)
                "vlp" -> {
                    val videoIntent = Intent(this, CategoryVideosActivity::class.java)
                    videoIntent.putExtra("category_id", notificationId)
                    videoIntent.putExtra("category_title", "Videos")
                    startActivity(videoIntent)
                }
                "vdp", "video_published" -> {
                    // Opens in Reels (the old player is no longer used for this).
                    val id = notificationId?.toIntOrNull()
                    com.srijeesolution.rojgaarwaala.utils.ReelsPin.openVideoId = id
                    com.srijeesolution.rojgaarwaala.utils.ReelsPin.startId = id
                    selectTab(MainTabs.REELS)
                }
                "clp" -> {
                    val categoryIntent = Intent(this, CategoryVideosActivity::class.java)
                    categoryIntent.putExtra("category_id", notificationId)
                    categoryIntent.putExtra("category_title", "Category")
                    startActivity(categoryIntent)
                }
                "job_application_status" -> {
                    if (!applicationId.isNullOrBlank()) {
                        val statusIntent = Intent(this, ApplicationStatusActivity::class.java)
                        statusIntent.putExtra("application_id", applicationId)
                        startActivity(statusIntent)
                    } else {
                        openJobStatusScreen()
                    }
                }
                "application_pack" -> openJobStatusScreen()
                "day_job_new", "day_job_accepted", "day_job_full", "day_job_live",
                "day_job_cancelled", "day_job_booking_cancelled", "day_job_expired",
                "day_job_confirm", "day_job_confirmed", "day_job_paid_question", "day_job_no_show",
                "day_job_team_booked", "day_job_team_declined", "day_job_arrived",
                "day_job_done_ask", "day_job_worker_done", "day_job_company_done", "day_job_started", "day_job_done_code", "day_job_rebook", "day_job_team_turn", "day_job_invite", "day_job_ot", "day_job_ot_answer", "day_job_ot_request",
                "day_job_team_ask", "day_job_team_member_yes" -> {
                    notificationId?.toIntOrNull()?.let {
                        startActivity(com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobDetailActivity.intent(this, it))
                    }
                }
                "day_job_on_way" -> notificationId?.toIntOrNull()?.let {
                    startActivity(com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobTrackActivity.intent(this, it))
                }
                "day_job_blocked", "day_job_zone" -> startActivity(
                    com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobHomeActivity.intent(this, com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobHomeActivity.MODE_WORK),
                )
                "day_job_team_invite", "day_job_team_member" -> startActivity(
                    Intent(this, com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobTeamActivity::class.java),
                )
                "ot_request" -> startActivity(Intent(this, OtReviewActivity::class.java))
                "missed_punch_request" -> startActivity(Intent(this, BulkAttendanceActivity::class.java))
                "missed_punch_submitted" -> startActivity(
                    Intent(this, AttendanceRequestActivity::class.java)
                        .putExtra(AttendanceRequestActivity.EXTRA_MODE, AttendanceRequestActivity.MODE_MISSED),
                )
                "ot_approved",
                "ot_rejected" -> startActivity(
                    Intent(this, AttendanceRequestActivity::class.java)
                        .putExtra(AttendanceRequestActivity.EXTRA_MODE, AttendanceRequestActivity.MODE_OT),
                )
                "missed_punch_approved",
                "missed_punch_rejected" -> startActivity(
                    Intent(this, AttendanceRequestActivity::class.java)
                        .putExtra(AttendanceRequestActivity.EXTRA_MODE, AttendanceRequestActivity.MODE_MISSED),
                )
                "paper_cut_job", "scheduled_image", "free_job" -> {
                    selectTab(JobAlertNavigation.TAB_FREE_JOB)
                }
                "attendance_punch_in_reminder",
                "attendance_punch_out_reminder",
                "attendance_missed_punch",
                "attendance_geofence_arrival" -> {
                    val punch = if (resolvedType == "attendance_punch_out_reminder") {
                        AttendanceDashboardActivity.PUNCH_OUT
                    } else {
                        AttendanceDashboardActivity.PUNCH_IN
                    }
                    startActivity(
                        Intent(this, AttendanceDashboardActivity::class.java)
                            .putExtra(AttendanceDashboardActivity.EXTRA_PUNCH, punch),
                    )
                }
                else -> selectTab(MainTabs.HOME)
            }

            it.removeExtra("notification_type")
            it.removeExtra("notification_id")
            it.removeExtra("type")
            it.removeExtra("id")
            it.removeExtra("from_notification")
            it.removeExtra("from_inbox")
            notificationProcessed = true
        }
    }

    private fun rememberIncomingNotification(intent: Intent, type: String, targetId: String?) {
        val resolvedId = InAppNotificationInbox.resolveTargetId(
            id = targetId,
            scheduledImageId = intent.getStringExtra("scheduled_image_id"),
            videoId = intent.getStringExtra("video_id"),
            applicationId = intent.getStringExtra("application_id"),
            categoryId = intent.getStringExtra("category_id"),
        )
        val title = intent.getStringExtra("title")
            ?: intent.getStringExtra("notification_title")
            ?: ""
        val body = intent.getStringExtra("body")
            ?: intent.getStringExtra("notification_body")
            ?: ""
        InAppNotificationStore.add(
            sharedPrefs,
            InAppNotification(
                type = type,
                title = title.ifBlank { getString(R.string.app_name) },
                body = body,
                targetId = resolvedId,
                receivedAt = System.currentTimeMillis(),
                read = false,
            ),
        )
        refreshNotificationUi()
    }

    private fun checkForBackgroundNotification() {
        intent?.let { incoming ->
            val hasNotificationData = incoming.hasExtra("type") ||
                incoming.hasExtra("notification_type") ||
                incoming.hasExtra("id") ||
                incoming.hasExtra("notification_id") ||
                incoming.data != null

            if (hasNotificationData) {
                handleNotificationNavigation(incoming)
            }
        }
    }

    private fun setupSystemNavigationBar() {
        val toolbarStart = mainToolbar.paddingLeft
        val toolbarTop = mainToolbar.paddingTop
        val toolbarEnd = mainToolbar.paddingRight
        val toolbarBottom = mainToolbar.paddingBottom
        val bottomStart = bottomNav.paddingLeft
        val bottomTop = bottomNav.paddingTop
        val bottomEnd = bottomNav.paddingRight
        val bottomBottom = bottomNav.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            mainToolbar.setPadding(
                toolbarStart + insets.left,
                toolbarTop + insets.top,
                toolbarEnd + insets.right,
                toolbarBottom
            )
            bottomNav.setPadding(
                bottomStart + insets.left,
                bottomTop,
                bottomEnd + insets.right,
                bottomBottom + insets.bottom
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(rootView)
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    companion object {
        /** "दूसरी नौकरी देखें" after applying. */
        const val EXTRA_OPEN_REELS = "open_reels"
        private const val MENU_ADD_JOB = 1
        private const val STATE_TAB = "main_tab"
        private const val MENU_JOB_STATUS = 6
        private const val MENU_HELP_DESK = 4
        private const val MENU_PAID_APPLICATIONS = 5
        private const val MENU_LOCATION = 2
        private const val MENU_CLEAR_LOCATION = 3

        private const val UPDATE_CHECK_INTERVAL_MS = 15 * 60 * 1000L

        // Process-wide, so rotating the screen does not re-ask or re-fetch.
        private var lastUpdateCheckAt = 0L
        private var snoozedLatestVersionCode: Int? = null
    }
}
