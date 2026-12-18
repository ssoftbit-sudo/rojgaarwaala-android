package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.srijeesolution.rojgaarwaala.BuildConfig
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.EmployeeDashboardData
import com.srijeesolution.rojgaarwaala.data.remote.model.EmployeeFactory
import com.srijeesolution.rojgaarwaala.data.remote.model.PunchResponse
import com.srijeesolution.rojgaarwaala.databinding.ActivityAttendanceDashboardBinding
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.EmployeeAttendanceViewModel
import com.srijeesolution.rojgaarwaala.utils.AttendanceErrorMapper
import com.srijeesolution.rojgaarwaala.utils.AttendanceErrorParser
import com.srijeesolution.rojgaarwaala.utils.AttendanceHindi
import com.srijeesolution.rojgaarwaala.utils.GeofenceEvaluator
import com.srijeesolution.rojgaarwaala.utils.LocationHelper
import com.srijeesolution.rojgaarwaala.utils.PunchElapsedFormatter
import com.srijeesolution.rojgaarwaala.utils.PunchOutOutcome
import com.srijeesolution.rojgaarwaala.utils.PunchInReminderPolicy
import com.srijeesolution.rojgaarwaala.utils.PunchReminderSync
import com.srijeesolution.rojgaarwaala.utils.SelfAbsentPolicy
import com.srijeesolution.rojgaarwaala.utils.WageFormatter
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class AttendanceDashboardActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PUNCH = "extra_punch"
        const val PUNCH_IN = "in"
        const val PUNCH_OUT = "out"

        val COLOR_INSIDE_STROKE = Color.argb(255, 76, 175, 80)
        val COLOR_INSIDE_FILL = Color.argb(60, 76, 175, 80)
        val COLOR_OUTSIDE_STROKE = Color.argb(255, 229, 57, 53)
        val COLOR_OUTSIDE_FILL = Color.argb(50, 229, 57, 53)

        const val FACTORY_ONLY_ZOOM = 16f
        const val MAP_BOUNDS_PADDING_PX = 80
    }

    private lateinit var binding: ActivityAttendanceDashboardBinding
    private val viewModel: EmployeeAttendanceViewModel by viewModels()

    @Inject
    lateinit var sharedPrefs: SharedPrefs

    // Registered during construction so the permission / settings launchers are ready
    // before the activity reaches STARTED.
    private val locationHelper = LocationHelper(this)

    /** Set when the backend rejects a punch with a code that can never succeed for this user. */
    private var punchBlockedByError = false
    private var punchInProgress = false
    private var skipNextResumeRefresh = false

    private var googleMap: GoogleMap? = null

    /** Latest dashboard state, kept so a new GPS fix can re-render without another API call. */
    private var todayFactory: EmployeeFactory? = null
    private var employeeInactive = false
    private var serverCanPunchIn = false
    private var serverCanPunchOut = false
    private var serverCanMarkAbsent = false
    private var selfAbsent = false
    private var attendanceMarked = false
    private var dashboardLoaded = false
    private var authorisedStaff = false

    private var lastFix: LocationHelper.Result.Success? = null
    private var locationPermissionAsked = false

    /** Set while the terms gate is on screen, so the dashboard does not reopen it. */
    private var awaitingTermsAcceptance = false

    private var pendingPunchAction: String? = null
    private var pendingPunchConsumed = false

    private var punchInAtMillis: Long? = null
    private var punchOutAtMillis: Long? = null
    private val elapsedHandler = Handler(Looper.getMainLooper())
    private val elapsedTick = object : Runnable {
        override fun run() {
            renderPunchElapsed()
            elapsedHandler.postDelayed(this, 1000)
        }
    }

    private val termsGate = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        awaitingTermsAcceptance = false
        if (result.resultCode == RESULT_OK) {
            viewModel.loadDashboard()
        } else {
            // Declining is a choice to leave: attendance is unusable without the terms.
            finish()
        }
    }

    /**
     * Set when location tracking cannot start at all (permission refused, GPS off). The punch
     * button stays tappable in that case so the existing punch flow can raise the system
     * prompts, rather than locking the employee out of a screen they cannot fix from here.
     */
    private var trackingError: LocationHelper.Result.Error? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAttendanceDashboardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupNavigationRows()

        pendingPunchAction = intent.getStringExtra(EXTRA_PUNCH)

        binding.backButton.setOnClickListener { finish() }
        binding.refreshButton.setOnClickListener { viewModel.loadDashboard() }
        binding.errorRetryButton.setOnClickListener { viewModel.loadDashboard() }
        binding.punchInButton.setOnClickListener { startPunchFlow(isPunchIn = true) }
        binding.punchOutButton.setOnClickListener { confirmPunchOut() }
        binding.markAbsentButton.setOnClickListener { confirmMarkAbsent() }

        setupMap()
        observeDashboard()
        observePunchResults()

        skipNextResumeRefresh = true
        viewModel.loadDashboard()
    }

    override fun onResume() {
        super.onResume()
        startLocationTracking()
        if (skipNextResumeRefresh) {
            skipNextResumeRefresh = false
            return
        }
        if (!punchInProgress) viewModel.loadDashboard()
        startPunchElapsedTicker()
    }

    override fun onPause() {
        stopPunchElapsedTicker()
        locationHelper.stopLocationUpdates()
        super.onPause()
    }

    override fun onDestroy() {
        stopPunchElapsedTicker()
        locationHelper.cancel()
        super.onDestroy()
    }

    private fun setupMap() {
        // Without a Maps key the map renders as a blank grey box, so the distance and status
        // text stand in for it instead.
        if (!BuildConfig.HAS_MAPS_KEY) return

        binding.geofenceMapContainer.visibility = View.VISIBLE
        val fragment = SupportMapFragment.newInstance(
            // Lite mode draws a static bitmap: cheap, and it cannot fight the surrounding
            // ScrollView for touch gestures.
            GoogleMapOptions()
                .liteMode(true)
                .mapToolbarEnabled(false),
        )
        supportFragmentManager.beginTransaction()
            .replace(R.id.geofenceMapContainer, fragment)
            .commit()

        fragment.getMapAsync { map ->
            googleMap = map
            map.uiSettings.isMapToolbarEnabled = false
            renderGeofence()
        }
    }

    private fun openTermsGate() {
        if (awaitingTermsAcceptance) return
        awaitingTermsAcceptance = true
        // Stay masked so wages and attendance are never briefly readable behind the gate.
        binding.loadingOverlay.visibility = View.VISIBLE
        termsGate.launch(
            Intent(this, FactoryTermsActivity::class.java)
                .putExtra(FactoryTermsActivity.EXTRA_REQUIRE_ACCEPTANCE, true),
        )
    }

    private fun startLocationTracking() {
        if (authorisedStaff) return
        // onResume runs again as soon as the permission dialog closes, so asking more than
        // once per visit would trap a refusing user in a loop of system prompts.
        if (!locationHelper.hasLocationPermission()) {
            if (locationPermissionAsked) {
                trackingError = LocationHelper.Result.Error(
                    LocationHelper.Failure.PERMISSION_DENIED,
                    LocationHelper.MESSAGE_PERMISSION,
                )
                renderGeofence()
                return
            }
            locationPermissionAsked = true
        }

        locationHelper.trackLocation { result ->
            when (result) {
                is LocationHelper.Result.Success -> {
                    trackingError = null
                    lastFix = result
                    maybeStartPendingPunch()
                }
                is LocationHelper.Result.Error -> trackingError = result
            }
            renderGeofence()
        }
    }

    private fun setupNavigationRows() {
        binding.historyRow.navRowIcon.setImageResource(R.drawable.ic_royal_clock)
        binding.wageRow.navRowIcon.setImageResource(R.drawable.ic_royal_rupee)
        binding.paymentsRow.navRowIcon.setImageResource(R.drawable.ic_royal_list)
        binding.termsRow.navRowIcon.setImageResource(R.drawable.ic_royal_doc)
        binding.otRow.navRowIcon.setImageResource(R.drawable.ic_royal_plus)
        binding.missedPunchRow.navRowIcon.setImageResource(R.drawable.ic_royal_bell)
        binding.bulkAttendanceRow.navRowIcon.setImageResource(R.drawable.ic_royal_people)
        binding.otReviewRow.navRowIcon.setImageResource(R.drawable.ic_royal_check)
        binding.historyRow.navRowTitle.text = Lang.t("हाज़िरी इतिहास", "Attendance history")
        binding.historyRow.navRowSubtitle.text = Lang.t("किसी भी महीने की रोज़ की हाज़िरी", "Daily attendance for any month")
        binding.historyRow.root.setOnClickListener {
            startActivity(Intent(this, AttendanceHistoryActivity::class.java))
        }

        binding.wageRow.navRowTitle.text = Lang.t("महीने की मज़दूरी", "Monthly wages")
        binding.wageRow.navRowSubtitle.text = Lang.t("कमाई, एडवांस और बैलेंस", "Earnings, advance and balance")
        binding.wageRow.root.setOnClickListener {
            startActivity(Intent(this, MonthlyWageActivity::class.java))
        }

        binding.paymentsRow.navRowTitle.text = Lang.t("पेमेंट इतिहास", "Payment history")
        binding.paymentsRow.navRowSubtitle.text = Lang.t("एडवांस, सैलरी और बोनस", "Advance, salary and bonus")
        binding.paymentsRow.root.setOnClickListener {
            startActivity(Intent(this, PaymentHistoryActivity::class.java))
        }

        binding.termsRow.navRowTitle.text = Lang.t("फैक्ट्री के नियम", "Factory rules")
        binding.termsRow.navRowSubtitle.text = Lang.t("आपकी फैक्ट्री के नियम", "Your factory rules")
        binding.termsRow.root.setOnClickListener {
            startActivity(Intent(this, FactoryTermsActivity::class.java))
        }

        binding.otRow.navRowTitle.text = Lang.t("ओवरटाइम रिक्वेस्ट", "Overtime request")
        binding.otRow.navRowSubtitle.text = Lang.t("ओवरटाइम के घंटे अप्रूव करवाएं", "Get overtime hours approved")
        binding.otRow.root.setOnClickListener {
            startActivity(
                Intent(this, AttendanceRequestActivity::class.java)
                    .putExtra(AttendanceRequestActivity.EXTRA_MODE, AttendanceRequestActivity.MODE_OT),
            )
        }

        binding.missedPunchRow.navRowTitle.text = Lang.t("मिस्ड पंच", "Missed punch")
        binding.missedPunchRow.navRowSubtitle.text = Lang.t("पंच लगाना भूल गए? रिक्वेस्ट भेजें", "Forgot to punch? Send a request")
        binding.missedPunchRow.root.setOnClickListener {
            startActivity(
                Intent(this, AttendanceRequestActivity::class.java)
                    .putExtra(AttendanceRequestActivity.EXTRA_MODE, AttendanceRequestActivity.MODE_MISSED),
            )
        }

        binding.bulkAttendanceRow.navRowTitle.text = Lang.t("कई लोगों की हाज़िरी", "Team attendance")
        binding.bulkAttendanceRow.navRowSubtitle.text = Lang.t("हाज़िरी लगाएं और मिस्ड पंच अप्रूव करें", "Mark attendance and approve missed punches")
        binding.bulkAttendanceRow.root.setOnClickListener {
            startActivity(Intent(this, BulkAttendanceActivity::class.java))
        }

        binding.otReviewRow.navRowTitle.text = Lang.t("OT अप्रूव / रिजेक्ट", "Approve / reject OT")
        binding.otReviewRow.navRowSubtitle.text = Lang.t("फैक्ट्री के ओवरटाइम को मंजूर या नामंजूर करें", "Approve or reject factory overtime")
        binding.otReviewRow.root.setOnClickListener {
            startActivity(Intent(this, OtReviewActivity::class.java))
        }
    }

    private fun observeDashboard() {
        viewModel.dashboardLiveData.observe(this) { result ->
            when (result) {
                is ApiResult.Loading -> {
                    binding.loadingOverlay.visibility = View.VISIBLE
                    binding.errorStateLayout.visibility = View.GONE
                }
                is ApiResult.Success -> {
                    binding.loadingOverlay.visibility = View.GONE
                    val payload = result.data?.data
                    if (payload == null) {
                        // A 2xx with no payload would otherwise render an empty screen with
                        // no punch button and no explanation, which reads as a dead screen.
                        binding.errorStateLayout.visibility = View.VISIBLE
                        binding.errorStateText.text =
                            result.data?.message?.takeIf { it.isNotBlank() }
                                ?: AttendanceErrorMapper.GENERIC_MESSAGE
                    } else {
                        binding.errorStateLayout.visibility = View.GONE
                        bindDashboard(payload)
                    }
                }
                is ApiResult.Error -> {
                    binding.loadingOverlay.visibility = View.GONE
                    val parsed = AttendanceErrorParser.parse(result.message)
                    binding.errorStateLayout.visibility = View.VISIBLE
                    binding.errorStateText.text = parsed.message
                }
            }
        }
    }

    private fun bindDashboard(data: EmployeeDashboardData?) {
        val employee = data?.employee
        val today = data?.today
        val summary = data?.monthSummary

        binding.greetingText.text = AttendanceHindi.greeting(data?.greeting)
        binding.employeeNameText.text = employee?.name ?: "-"
        val code = employee?.employeeCode.orEmpty()
        binding.employeeCodeText.text = if (code.isBlank()) "" else Lang.t("कर्मचारी कोड: $code", "Employee code: $code")
        binding.employeeCodeText.visibility = if (code.isBlank()) View.GONE else View.VISIBLE
        // Header: who is signed in, so the worker sees their ID at the top.
        val headerUser = listOf(binding.greetingText.text.toString().takeIf { it.isNotBlank() }?.let { g ->
            binding.employeeNameText.text.toString().takeIf { it.isNotBlank() && it != "-" }?.let { "$g, $it" } ?: g
        }).filterNotNull().joinToString(" · ")
        binding.headerUserText.text = headerUser
        binding.headerUserText.visibility = if (headerUser.isBlank()) View.GONE else View.VISIBLE
        binding.headerUserText.post { binding.headerUserText.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.royal_gold)) }
        binding.headerCodeText.text = if (code.isBlank()) "" else Lang.t("कर्मचारी कोड: $code", "Employee code: $code")
        binding.headerCodeText.visibility = if (code.isBlank()) View.GONE else View.VISIBLE
        binding.headerCodeText.post { binding.headerCodeText.setTextColor(0xCCFFFFFF.toInt()) }
        binding.refreshButton.post { binding.refreshButton.setTextColor(android.graphics.Color.WHITE) }

        binding.todayDateText.text = today?.dateLabel ?: today?.date ?: Lang.t("आज", "Today")
        binding.todayStatusChip.text = when {
            today?.attendanceMarked == true -> AttendanceHindi.status(today.statusLabel ?: "Marked")
            !today?.statusLabel.isNullOrBlank() -> AttendanceHindi.status(today?.statusLabel)
            else -> AttendanceHindi.status("Not Marked")
        }

        binding.factoryNameText.text = today?.factory?.name ?: Lang.t("आज कोई फैक्ट्री नहीं मिली", "No factory today")
        val dailyWage = today?.dailyWage
        binding.dailyWageText.text =
            if (dailyWage == null) "" else Lang.t("रोज़ की मज़दूरी ${WageFormatter.format(dailyWage)}", "Daily wage ${WageFormatter.format(dailyWage)}")
        binding.dailyWageText.visibility = if (dailyWage == null) View.GONE else View.VISIBLE

        PunchReminderSync.apply(this, sharedPrefs, data)

        binding.punchInTimeText.text = today?.punchInAt?.takeIf { it.isNotBlank() } ?: "--"
        binding.punchOutTimeText.text = today?.punchOutAt?.takeIf { it.isNotBlank() } ?: "--"
        punchInAtMillis = PunchElapsedFormatter.parseClock(today?.date, today?.punchInAt)
        punchOutAtMillis = PunchElapsedFormatter.parseClock(today?.date, today?.punchOutAt)
        if (punchInAtMillis != null) startPunchElapsedTicker() else stopPunchElapsedTicker()
        binding.todayEarnedText.text = WageFormatter.format(today?.earnedWage)

        binding.monthLabelText.text = summary?.monthLabel ?: summary?.month.orEmpty()
        binding.presentDaysText.text = (summary?.presentDays ?: 0).toString()
        binding.absentDaysText.text = (summary?.absentDays ?: 0).toString()
        binding.halfDaysText.text = (summary?.halfDays ?: 0).toString()
        binding.monthTotalEarnedText.text = WageFormatter.format(summary?.totalEarned)
        binding.monthRemainingBalanceText.text = WageFormatter.format(summary?.remainingBalance)

        // Labour must accept factory terms before they can punch. Authorised staff
        // never punch themselves, so the terms gate must not hide bulk / OT review.
        if (data?.terms?.acceptanceRequired == true && employee?.isAuthorisedStaff() != true) {
            openTermsGate()
            return
        }

        employeeInactive = employee?.isActive == false
        todayFactory = today?.factory
        serverCanPunchIn = today?.canPunchIn == true
        serverCanPunchOut = today?.canPunchOut == true
        serverCanMarkAbsent = SelfAbsentPolicy.canOffer(today?.canMarkAbsent, today?.selfAbsent)
        selfAbsent = today?.selfAbsent == true
        binding.selfAbsentText.text = SelfAbsentPolicy.notice(today?.absentReason)
        attendanceMarked = today?.attendanceMarked == true
        dashboardLoaded = true

        val authorised = employee?.isAuthorisedStaff() == true
        authorisedStaff = authorised
        binding.bulkAttendanceRow.root.visibility = if (authorised) View.VISIBLE else View.GONE
        binding.otReviewRow.root.visibility = if (authorised) View.VISIBLE else View.GONE
        binding.otRow.root.visibility = if (authorised) View.GONE else View.VISIBLE
        binding.missedPunchRow.root.visibility = if (authorised) View.GONE else View.VISIBLE

        if (employeeInactive) {
            showPunchMessage(Lang.t("आपका अकाउंट बंद है।", "Your account is inactive."))
        } else if (authorised) {
            showPunchMessage(Lang.t("आप हाज़िरी नहीं लगाते। अपनी फैक्ट्री के वर्कर की हाज़िरी और OT अप्रूव करें।", "You do not mark attendance. Approve attendance and OT for your factory workers."))
        } else if (today?.hasActiveAssignment == false) {
            showPunchMessage(AttendanceErrorMapper.message(AttendanceErrorMapper.NO_ACTIVE_ASSIGNMENT))
        } else {
            hidePunchMessage()
        }

        if (authorised) {
            locationHelper.stopLocationUpdates()
        } else {
            startLocationTracking()
        }

        renderGeofence()
        maybeStartPendingPunch()
        if (!authorised && !employeeInactive && today?.hasActiveAssignment != false) {
            maybeAskForExactAlarms()
        }
    }

    /**
     * Without "Alarms & reminders", Android may hold a reminder for up to an hour,
     * so the first punch-in reminder of the morning could arrive after duty. Asked
     * once; reminders still work (less punctually) if the employee says no.
     */
    private fun maybeAskForExactAlarms() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val alarms = getSystemService(AlarmManager::class.java) ?: return
        if (alarms.canScheduleExactAlarms()) return
        if (sharedPrefs.getPrefs(SharedPrefsConstant.EXACT_ALARM_PROMPTED, false)) return
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.EXACT_ALARM_PROMPTED, true))

        showSettingsDialog(
            title = Lang.t("समय पर रिमाइंडर", "On-time reminder"),
            message = Lang.t("Punch In रिमाइंडर ठीक समय पर आएं, इसके लिए अगली स्क्रीन में ", "For Punch In reminders to arrive on time, on the next screen ") +
                Lang.t("'Alarms & reminders' चालू करें।", "turn on 'Alarms & reminders'."),
            positiveLabel = Lang.t("चालू करें", "Turn on"),
        ) {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")),
                )
            } catch (e: ActivityNotFoundException) {
                // Some OEM builds hide this screen; reminders keep their inexact timing.
            }
        }
    }

    private fun maybeStartPendingPunch() {
        if (pendingPunchConsumed || punchInProgress || employeeInactive) return
        if (!locationHelper.hasLocationPermission()) return
        when (pendingPunchAction) {
            // A punch-in reminder only opens the screen. The GPS check shows whether
            // the employee is at the factory; they still tap Punch In themselves.
            PUNCH_IN -> Unit
            PUNCH_OUT -> if (serverCanPunchOut) {
                pendingPunchConsumed = true
                confirmPunchOut()
            }
        }
    }

    /**
     * Single place that turns "where the server says we are" plus "where GPS says we are" into
     * the geofence card and the punch button state. Called on every dashboard load and every
     * new fix, so the two can never drift apart.
     */
    private fun renderGeofence() {
        if (!dashboardLoaded) return

        val evaluation = GeofenceEvaluator.evaluate(
            factory = todayFactory,
            latitude = lastFix?.latitude,
            longitude = lastFix?.longitude,
            accuracy = lastFix?.accuracy,
        )

        val hasPunchAction = serverCanPunchIn || serverCanPunchOut
        val showCard = todayFactory != null && hasPunchAction &&
            !employeeInactive && !punchBlockedByError

        binding.geofenceCard.visibility = if (showCard) View.VISIBLE else View.GONE
        // Today and the map read as one card: green on top, the map below it.
        binding.todayHero.setBackgroundResource(if (showCard) R.drawable.bg_royal_tile_green_top else R.drawable.bg_royal_tile_green)
        if (showCard) bindGeofenceCard(evaluation)

        updatePunchButtons(evaluation)
        updateMap(evaluation)
    }

    private fun bindGeofenceCard(evaluation: GeofenceEvaluator.Evaluation) {
        binding.geofenceStatusChip.text = evaluation.label
        binding.geofenceStatusChip.setBackgroundResource(
            if (evaluation.allowed) R.drawable.bg_punch_in_button else R.drawable.bg_attendance_status_chip,
        )

        // A blocked fix would otherwise show a stale distance as if it were usable.
        binding.geofenceDistanceText.text = evaluation.distanceMetres
            ?.takeIf { trackingError == null }
            ?.let { GeofenceEvaluator.formatDistance(it) }
            .orEmpty()

        // Waiting to punch in: say plainly whether they have reached the factory.
        val arrival = if (serverCanPunchIn && trackingError == null) {
            PunchInReminderPolicy.arrivalMessage(evaluation.status, evaluation.distanceMetres)
        } else {
            null
        }
        binding.geofenceMessageText.text = trackingError?.message ?: arrival ?: evaluation.message
        binding.geofenceMessageText.setTextColor(
            ContextCompat.getColor(
                this,
                if (evaluation.allowed && trackingError == null) R.color.color_green else R.color.gray_light_3,
            ),
        )
    }

    private fun updatePunchButtons(evaluation: GeofenceEvaluator.Evaluation) {
        if (employeeInactive || punchBlockedByError || punchInProgress) {
            binding.punchInButton.visibility = View.GONE
            binding.punchOutButton.visibility = View.GONE
            binding.markAbsentButton.visibility = View.GONE
            binding.selfAbsentText.visibility = View.GONE
            binding.dutyHintText.visibility = View.GONE
            binding.dayCompleteText.visibility = View.GONE
            return
        }

        // When tracking never started, the punch flow itself raises the permission and GPS
        // dialogs, so the button has to stay tappable for the employee to recover.
        val locationUndetermined = trackingError != null ||
            evaluation.status == GeofenceEvaluator.Status.LOCATING
        val enabled = evaluation.allowed || locationUndetermined

        // Both punches are gated the same way because AttendanceService enforces the
        // geofence on both: an employee leaves by the gate they entered.
        applyPunchButtonState(binding.punchInButton, visible = serverCanPunchIn, enabled = enabled)
        applyPunchButtonState(binding.punchOutButton, visible = serverCanPunchOut, enabled = enabled)
        binding.dutyHintText.visibility = if (serverCanPunchIn) View.VISIBLE else View.GONE
        // Needs no location, so it is never gated on the geofence like the punches are.
        binding.markAbsentButton.visibility = if (serverCanMarkAbsent) View.VISIBLE else View.GONE
        binding.selfAbsentText.visibility = if (selfAbsent) View.VISIBLE else View.GONE

        binding.dayCompleteText.visibility =
            if (!serverCanPunchIn && !serverCanPunchOut && attendanceMarked) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }

    private fun applyPunchButtonState(button: View, visible: Boolean, enabled: Boolean) {
        button.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) return

        button.isEnabled = enabled
        button.isClickable = enabled
        button.alpha = if (enabled) 1f else 0.6f
        if (!enabled) {
            button.setBackgroundResource(R.drawable.bg_punch_disabled_button)
        } else if (button.id == R.id.punchInButton) {
            button.setBackgroundResource(R.drawable.bg_royal_pill_gold)
        } else {
            button.setBackgroundResource(R.drawable.bg_royal_button_green)
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateMap(evaluation: GeofenceEvaluator.Evaluation) {
        val map = googleMap ?: return
        val factory = todayFactory
        val factoryLat = factory?.latitude
        val factoryLng = factory?.longitude

        map.clear()
        if (factoryLat == null || factoryLng == null) {
            binding.geofenceMapContainer.visibility = View.GONE
            return
        }
        binding.geofenceMapContainer.visibility = View.VISIBLE

        val factoryPoint = LatLng(factoryLat, factoryLng)
        map.addMarker(
            MarkerOptions()
                .position(factoryPoint)
                .title(factory.name ?: Lang.t("फैक्ट्री", "Factory")),
        )
        map.addCircle(
            CircleOptions()
                .center(factoryPoint)
                .radius(evaluation.radiusMetres.toDouble())
                .strokeWidth(3f)
                .strokeColor(if (evaluation.allowed) COLOR_INSIDE_STROKE else COLOR_OUTSIDE_STROKE)
                .fillColor(if (evaluation.allowed) COLOR_INSIDE_FILL else COLOR_OUTSIDE_FILL),
        )

        val fix = lastFix
        if (fix == null || trackingError != null) {
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(factoryPoint, FACTORY_ONLY_ZOOM))
            return
        }

        val here = LatLng(fix.latitude, fix.longitude)
        map.addMarker(
            MarkerOptions()
                .position(here)
                .title(Lang.t("आप", "You"))
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)),
        )

        val bounds = LatLngBounds.Builder().include(factoryPoint).include(here).build()
        // Lite mode has no laid-out map view to measure yet, so padding is passed explicitly.
        map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, MAP_BOUNDS_PADDING_PX))
    }

    private fun confirmPunchOut() {
        if (punchInProgress) return
        val outcome = PunchOutOutcome.evaluate(
            punchInAtMillis,
            System.currentTimeMillis(),
            todayFactory?.dutyEnd,
        )
        val title: String
        val message: String
        val confirm: String
        when (outcome) {
            PunchOutOutcome.Kind.HALF_DAY -> {
                title = Lang.t("आधा दिन की हाज़िरी", "Half-day attendance")
                message = Lang.t("शाम 6 बजे से पहले पंच आउट करने पर आधा दिन लगेगा। पक्का करें?", "Punching out before 6 pm marks a half day. Confirm?")
                confirm = Lang.t("हाँ, आधा दिन", "Yes, half day")
            }
            PunchOutOutcome.Kind.ZERO_HOURS -> {
                title = Lang.t("0 घंटे की हाज़िरी", "0-hour attendance")
                message = Lang.t("अभी 4 घंटे पूरे नहीं हुए। शाम 6 बजे से पहले पंच आउट करने पर आधा दिन भी नहीं लगेगा, हाज़िरी 0 घंटे रहेगी। पक्का करें?", "You have not completed 4 hours. Punching out before 6 pm will not even mark a half day; attendance stays 0 hours. Confirm?")
                confirm = Lang.t("हाँ, पंच आउट", "Yes, punch out")
            }
            PunchOutOutcome.Kind.FULL_DAY -> {
                title = Lang.t("क्या आप घर जा रहे हैं?", "Going home?")
                message = Lang.t("पंच आउट लग जाएगा। पक्का करें?", "You will be punched out. Confirm?")
                confirm = Lang.t("हाँ, पंच आउट", "Yes, punch out")
            }
        }
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(confirm) { dialog, _ ->
                dialog.dismiss()
                startPunchFlow(isPunchIn = false)
            }
            .setNegativeButton(Lang.t("रद्द करें", "Cancel"), null)
            .show()
    }

    /**
     * Pick a reason, then confirm: the day is unpaid, so a stray tap must not be
     * able to mark it.
     */
    private fun confirmMarkAbsent() {
        if (punchInProgress) return
        val reasons = SelfAbsentPolicy.REASONS
        var selected = 0
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("आज नहीं आएंगे? कारण चुनें", "Not coming today? Choose a reason"))
            .setSingleChoiceItems(reasons.toTypedArray(), selected) { _, which -> selected = which }
            .setPositiveButton(Lang.t("हाँ, आज नहीं आए", "Yes, absent today")) { dialog, _ ->
                dialog.dismiss()
                if (punchInProgress) return@setPositiveButton
                punchInProgress = true
                hidePunchMessage()
                binding.punchInButton.visibility = View.GONE
                binding.punchOutButton.visibility = View.GONE
                binding.markAbsentButton.visibility = View.GONE
                showPunchProgress(Lang.t("ग़ैरहाज़िरी लग रही है...", "Marking absent..."))
                viewModel.markAbsent(reasons[selected])
            }
            .setNegativeButton(Lang.t("रद्द करें", "Cancel"), null)
            .show()
    }

    private fun startPunchFlow(isPunchIn: Boolean) {
        if (punchInProgress) return
        punchInProgress = true
        hidePunchMessage()
        binding.punchInButton.visibility = View.GONE
        binding.punchOutButton.visibility = View.GONE
        binding.markAbsentButton.visibility = View.GONE
        showPunchProgress(Lang.t("आपकी लोकेशन ले रहे हैं...", "Getting your location..."))

        locationHelper.requestCurrentLocation { result ->
            when (result) {
                is LocationHelper.Result.Success -> {
                    showPunchProgress(
                        if (isPunchIn) Lang.t("आपकी हाज़िरी लग रही है...", "Marking your attendance...") else Lang.t("पंच आउट लग रहा है...", "Punching out..."),
                    )
                    if (isPunchIn) {
                        viewModel.punchIn(result.latitude, result.longitude, result.accuracy, result.isMock)
                    } else {
                        viewModel.punchOut(result.latitude, result.longitude, result.accuracy, result.isMock)
                    }
                }
                is LocationHelper.Result.Error -> onLocationFailed(result)
            }
        }
    }

    private fun onLocationFailed(error: LocationHelper.Result.Error) {
        punchInProgress = false
        hidePunchProgress()
        showPunchMessage(error.message)
        when (error.failure) {
            LocationHelper.Failure.PERMISSION_PERMANENTLY_DENIED -> showSettingsDialog(
                title = Lang.t("लोकेशन की अनुमति चाहिए", "Location permission needed"),
                message = Lang.t("हाज़िरी लगाने के लिए लोकेशन चाहिए। सेटिंग में Rojgaarwaala की लोकेशन चालू करें।", "Location is needed to mark attendance. Turn on location for Rojgaarwaala in Settings."),
                positiveLabel = Lang.t("सेटिंग खोलें", "Open settings"),
                onPositive = { locationHelper.openAppSettings() },
            )
            LocationHelper.Failure.GPS_DISABLED -> showSettingsDialog(
                title = Lang.t("GPS चालू करें", "Turn on GPS"),
                message = Lang.t("हाज़िरी लगाने के लिए लोकेशन चालू करें।", "Turn on location to mark attendance."),
                positiveLabel = Lang.t("लोकेशन सेटिंग", "Location settings"),
                onPositive = { locationHelper.openLocationSettings() },
            )
            else -> Unit
        }
        // The backend is the source of truth, so nothing is marked locally here.
        viewModel.loadDashboard()
    }

    private fun showSettingsDialog(
        title: String,
        message: String,
        positiveLabel: String,
        onPositive: () -> Unit,
    ) {
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(positiveLabel) { dialog, _ ->
                dialog.dismiss()
                onPositive()
            }
            .setNegativeButton(Lang.t("रद्द करें", "Cancel"), null)
            .show()
    }

    private fun observePunchResults() {
        viewModel.punchInLiveData.observe(this) { result ->
            // Recorded on the server: today's 2-minute reminders stop right away.
            if (result is ApiResult.Success && result.data?.status != false) {
                PunchReminderSync.onPunchedIn(this, sharedPrefs)
            }
            handlePunchResult(result, Lang.t("पंच इन लग गया", "Punched in"))
        }
        viewModel.punchOutLiveData.observe(this) { result ->
            if (result is ApiResult.Success && result.data?.status != false) {
                PunchReminderSync.onPunchedOut(this, sharedPrefs)
            }
            handlePunchResult(result, Lang.t("पंच आउट लग गया", "Punched out"))
        }
        viewModel.markAbsentLiveData.observe(this) { result ->
            if (result is ApiResult.Success && result.data?.status != false) {
                PunchReminderSync.onMarkedAbsent(this, sharedPrefs)
            }
            handlePunchResult(result, Lang.t("आज की ग़ैरहाज़िरी लग गई", "Marked absent today"))
        }
    }

    private fun handlePunchResult(result: ApiResult<PunchResponse>, successMessage: String) {
        when (result) {
            is ApiResult.Loading -> Unit
            is ApiResult.Success -> {
                punchInProgress = false
                hidePunchProgress()
                val body = result.data
                if (body?.status == false) {
                    // Defensive: a 2xx that still reports failure must not be treated as marked.
                    showPunchMessage(body.message ?: AttendanceErrorMapper.GENERIC_MESSAGE)
                } else {
                    hidePunchMessage()
                    Toast.makeText(this, body?.message ?: successMessage, Toast.LENGTH_LONG).show()
                }
                viewModel.loadDashboard()
            }
            is ApiResult.Error -> {
                punchInProgress = false
                hidePunchProgress()
                val parsed = AttendanceErrorParser.parse(result.message)
                if (AttendanceErrorMapper.disablesPunchUi(parsed.errorCode)) {
                    punchBlockedByError = true
                }
                // The terms changed while this screen was open, so agree again before retrying.
                if (AttendanceErrorMapper.requiresTermsAcceptance(parsed.errorCode)) {
                    openTermsGate()
                    return
                }
                showPunchMessage(parsed.message)
                Toast.makeText(this, parsed.message, Toast.LENGTH_LONG).show()
                viewModel.loadDashboard()
            }
        }
    }

    private fun showPunchProgress(message: String) {
        binding.punchProgressText.text = message
        binding.punchProgressLayout.visibility = View.VISIBLE
    }

    private fun hidePunchProgress() {
        binding.punchProgressLayout.visibility = View.GONE
    }

    private fun showPunchMessage(message: String) {
        binding.punchMessageText.text = message
        binding.punchMessageText.visibility = View.VISIBLE
    }

    private fun startPunchElapsedTicker() {
        val punchIn = punchInAtMillis
        if (punchIn == null) {
            stopPunchElapsedTicker()
            return
        }
        elapsedHandler.removeCallbacks(elapsedTick)
        renderPunchElapsed()
        if (punchOutAtMillis == null) {
            elapsedHandler.postDelayed(elapsedTick, 1000)
        }
    }

    private fun stopPunchElapsedTicker() {
        elapsedHandler.removeCallbacks(elapsedTick)
        if (punchInAtMillis == null) {
            binding.punchElapsedText.visibility = View.GONE
        }
    }

    private fun renderPunchElapsed() {
        val punchIn = punchInAtMillis ?: run {
            binding.punchElapsedText.visibility = View.GONE
            return
        }
        binding.punchElapsedText.visibility = View.VISIBLE
        binding.punchElapsedText.text = PunchElapsedFormatter.formatHindi(
            PunchElapsedFormatter.elapsedMillis(punchIn, System.currentTimeMillis(), punchOutAtMillis),
            running = punchOutAtMillis == null,
        )
    }

    private fun hidePunchMessage() {
        binding.punchMessageText.visibility = View.GONE
    }
}
