package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MarkerOptions
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJob
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJobMeta
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import com.srijeesolution.rojgaarwaala.databinding.ActivityDayJobHomeBinding
import com.srijeesolution.rojgaarwaala.presentation.ui.activity.MapPinActivity
import com.srijeesolution.rojgaarwaala.utils.DayJobFormat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 1 Day Job home. "Find Work": map of jobs near the worker, availability and the list.
 * "Hire Workers": the company's jobs and the big Add Job button.
 */
@AndroidEntryPoint
class DayJobHomeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_WORK = "work"
        const val MODE_HIRE = "hire"
        private const val PREFS = "day_job"
        /** The server's widest first reach; shown when the worker has not picked a distance. */
        private const val DEFAULT_ALERT_KM = 10
        /** The 3-question first screen was gone through once on this phone. */
        private const val KEY_WIZARD_DONE = "wizard_done_v1"
        /** The worker's own pin and name on the map. */
        private const val HOME_JOBS = 3
        private const val ME_COLOUR = 0xFF4FA3FF.toInt()

        fun intent(context: Context, mode: String) =
            Intent(context, DayJobHomeActivity::class.java).putExtra(EXTRA_MODE, mode)
    }

    @Inject lateinit var repository: DayJobRepository

    private lateinit var binding: ActivityDayJobHomeBinding
    private var mode = MODE_WORK
    private var meta: DayJobMeta? = null
    private var map: GoogleMap? = null
    private var pendingMapJobs: List<DayJob> = emptyList()
    private var center: LatLng? = null

    private val workerAdapter = DayJobAdapter(forCompany = false, compact = true) { openJob(it) }
    private val companyAdapter = DayJobAdapter(forCompany = true) { openJob(it) }

    /** The rules dialog shows once per visit to this screen. */
    private var termsShown = false

    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    private val pickLocation = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@registerForActivityResult
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val lat = data.getDoubleExtra(MapPinActivity.EXTRA_LAT, MapPinActivity.DEFAULT_LAT)
        val lng = data.getDoubleExtra(MapPinActivity.EXTRA_LNG, MapPinActivity.DEFAULT_LNG)
        prefs.edit().putFloat("lat", lat.toFloat()).putFloat("lng", lng.toFloat()).apply()
        loadNearby()
    }

    /** Asked once; with it, alerts follow the worker to the chowk instead of the home pin. */
    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        prefs.edit().putBoolean("location_asked", true).apply()
        loadNearby()
    }

    /** A reminder only: an unfinished profile never stops the worker from taking work. */
    private fun showProfileLine(worker: com.srijeesolution.rojgaarwaala.data.remote.model.DayJobWorker) {
        val line = binding.dayJobProfileLine
        line.visibility = View.VISIBLE
        line.text = if (worker.profileReady) Lang.t("👤 मेरी प्रोफ़ाइल (${worker.profilePercent}%) ›", "👤 My profile (${worker.profilePercent}%) ›") else Lang.t("⚠️ काम लेने के लिए प्रोफ़ाइल पूरी करें ›", "⚠️ Complete your profile to take work ›")
        line.setBackgroundResource(if (worker.profileReady) R.drawable.bg_royal_pill_soft else R.drawable.bg_royal_pill_gold)
        line.setOnClickListener {
            returnRefresh.launch(Intent(this, com.srijeesolution.rojgaarwaala.presentation.ui.activity.ProfileActivity::class.java)
                .putExtra(com.srijeesolution.rojgaarwaala.presentation.ui.activity.ProfileFragment.EXTRA_SHOW_WORK_DETAILS, true))
        }
    }

    private val returnRefresh = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDayJobHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.warmUp(this)

        mode = intent.getStringExtra(EXTRA_MODE) ?: prefs.getString("mode", MODE_WORK) ?: MODE_WORK
        binding.dayJobBack.setOnClickListener { finish() }
        binding.dayJobModeWork.setOnClickListener { setMode(MODE_WORK) }
        binding.dayJobModeHire.setOnClickListener { setMode(MODE_HIRE) }
        binding.dayJobRefresh.setOnRefreshListener { refresh() }
        binding.dayJobCoins.contentDescription = Lang.t("मेरे coin", "My coins")
        binding.dayJobCoins.setOnClickListener { startActivity(CoinWalletActivity.intent(this)) }
        loadCoins()
        binding.dayJobHelp.setOnClickListener {
            tutorial = if (mode == MODE_HIRE) DayJobTutorial.show(this, forCompany = true)
            else DayJobCoachTour.show(this, binding.dayJobScroll, coachSteps())
        }
        binding.dayJobSeeAll.setOnClickListener {
            returnRefresh.launch(DayJobNearbyActivity.intent(this, center?.latitude, center?.longitude))
        }
        binding.dayJobRefresh.setColorSchemeColors(ContextCompat.getColor(this, R.color.brand_color_yellow))

        binding.dayJobWorkerList.layoutManager = LinearLayoutManager(this)
        binding.dayJobWorkerList.adapter = workerAdapter
        binding.dayJobCompanyList.layoutManager = LinearLayoutManager(this)
        binding.dayJobCompanyList.adapter = companyAdapter

        binding.dayJobWorkerSave.setOnClickListener { saveWorker(available = true) }
        binding.dayJobEditTrades.setOnClickListener { openSettings() }
        binding.dayJobYesToday.setOnClickListener { if (meta?.worker?.isAvailable != true) saveWorker(available = true) }
        binding.dayJobNoToday.setOnClickListener { if (meta?.worker?.isAvailable != false) saveWorker(available = false) }
        binding.dayJobMyJobs.setOnClickListener {
            startActivity(Intent(this, DayJobMyJobsActivity::class.java))
        }
        binding.dayJobMyTeam.setOnClickListener { startActivity(Intent(this, DayJobTeamActivity::class.java)) }
        binding.dayJobMyTradesRow.setOnClickListener { openSettings() }
        binding.dayJobMyZoneRow.setOnClickListener { chooseAlertPlace() }
        binding.dayJobSetLocation.setOnClickListener { pickLocation.launch(Intent(this, MapPinActivity::class.java)) }
        binding.dayJobRegisterCompany.setOnClickListener { openCompanyForm() }
        binding.dayJobCompanyEdit.setOnClickListener { openCompanyForm() }
        binding.dayJobAddJob.setOnClickListener { returnRefresh.launch(Intent(this, DayJobPostActivity::class.java)) }

        setupMap()
        setMode(mode)
    }

    override fun onResume() {
        super.onResume()
        if (meta != null) refresh()
        loadCoins()
    }

    /** The coin chip shows what can be used now (coins held for work not done yet are left out). */
    private fun loadCoins() {
        lifecycleScope.launch {
            val result = repository.coins()
            if (result is DayJobOutcome.Ok) binding.dayJobCoins.text = "🪙 ${result.data.available}"
        }
    }

    private fun setMode(newMode: String) {
        mode = newMode
        prefs.edit().putString("mode", mode).apply()
        val work = mode == MODE_WORK
        styleToggle(binding.dayJobModeWork, work)
        styleToggle(binding.dayJobModeHire, !work)
        // Separate screens: काम ढूँढें shows only the worker side, मज़दूर चाहिए only the company side.
        binding.dayJobTitle.text = if (work) Lang.t("1 दिन का काम ढूँढें", "Find 1 Day Job") else Lang.t("मज़दूर चाहिए", "Hire workers")
        binding.dayJobWorkerPanel.visibility = if (work) View.VISIBLE else View.GONE
        binding.dayJobCompanyPanel.visibility = if (work) View.GONE else View.VISIBLE
        if (meta == null) loadMeta() else render()
        // First visit to each side: how it works, end to end.
        // Worker side gets the on-screen guide once the rows are drawn (see render).
        if (!work && tutorial?.isShowing != true) tutorial = DayJobTutorial.showOnce(this, forCompany = true) ?: tutorial
    }

    private var tutorial: android.app.Dialog? = null

    /** What each button on काम ढूँढें does, and what happens after. */
    private fun coachSteps() = listOf(
        DayJobCoachTour.Step(null, Lang.t("काम ऐसे मिलेगा", "How you get work"),
            Lang.t("1. 'आज काम चाहिए?' पर ✅ हाँ दबाएँ।\n2. पास में काम आते ही फ़ोन बजेगा, ✅ हाँ दबाएँ।\n3. हाँ दबाते ही काम पक्का। समय पर पहुँचें।",
                "1. Under 'Need work today?' tap ✅ Yes.\n2. When work comes up nearby your phone rings; tap ✅ Yes.\n3. Yes books the job at once. Reach on time."),
            Lang.t("आगे हर बटन का काम बताते हैं।", "Next we show what each button does.")),
        DayJobCoachTour.Step(binding.dayJobReadyCard, Lang.t("आज काम चाहिए?", "Need work today?"),
            Lang.t("हाँ दबाएँ तो बताते हैं कि आप आज काम लेना चाहते हैं।", "Press Yes to say you want work today."),
            Lang.t("हाँ: पास का काम आते ही ख़बर आएगी। आज नहीं: कोई ख़बर नहीं आएगी।", "Yes: you get alerts for nearby work. Not today: no alerts.")),
        DayJobCoachTour.Step(binding.dayJobProfileLine, Lang.t("प्रोफ़ाइल", "Profile"),
            Lang.t("यहाँ उम्र, अनुभव, पता और घर वालों का नंबर भरें।", "Fill in age, experience, address and a family number."),
            Lang.t("प्रोफ़ाइल पूरी होने पर ही आप काम Book कर पाएँगे।", "You can book work only after the profile is complete.")),
        DayJobCoachTour.Step(binding.dayJobMyTradesRow, Lang.t("मेरा काम", "My work"),
            Lang.t("आप कौन सा काम करते हैं। ⚙ से काम, ख़बर का समय और बोलकर सुनाना बदलें।", "The work you do. Use ⚙ to change work, alert time and read aloud."),
            Lang.t("सिर्फ़ इन्हीं कामों की ख़बर आपको आएगी।", "You get alerts only for these kinds of work.")),
        DayJobCoachTour.Step(binding.dayJobMyZoneRow, Lang.t("ख़बर कहाँ से", "Alerts from where"),
            Lang.t("अपनी जगह से कितनी दूर तक का काम चाहिए: 3, 5 या 10 km। लेबर चौक भी जोड़ सकते हैं, ज़रूरी नहीं।", "How far from your place: 3, 5 or 10 km. You can also add a labour chowk (optional)."),
            Lang.t("चुने काम की ख़बर इतनी दूरी तक आएगी। चौक जोड़ा तो उसके पास का काम भी।", "You get your work within that distance, and near your chowk if you add one.")),
        DayJobCoachTour.Step(binding.dayJobMyJobs, Lang.t("मेरे काम", "My jobs"),
            Lang.t("जिन कामों पर आपने हाँ कहा, वे यहाँ हैं।", "Jobs you said yes to are here."),
            Lang.t("यहीं से रास्ता, हाज़िरी का कोड और Job Done मिलेगा।", "Here you get directions, the attendance code and Job Done.")),
        DayJobCoachTour.Step(binding.dayJobMyTeam, Lang.t("मेरी टीम", "My team"),
            Lang.t("ठेकेदार या मुखिया अपनी टीम बना सकते हैं।", "A contractor or leader can make a team."),
            Lang.t("टीम में हों तो लीडर आपके लिए काम पक्का कर सकता है।", "In a team, the leader can confirm work for you.")),
    )

    private fun styleToggle(view: android.widget.TextView, on: Boolean) {
        view.setBackgroundResource(if (on) R.drawable.bg_day_job_toggle_on else android.R.color.transparent)
        view.setTextColor(ContextCompat.getColor(this, if (on) R.color.on_brand else R.color.search_hint))
    }

    private fun refresh() {
        meta = null
        loadMeta()
    }

    private fun loadMeta() {
        binding.dayJobLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = repository.meta()
            binding.dayJobLoading.visibility = View.GONE
            binding.dayJobRefresh.isRefreshing = false
            when (result) {
                is DayJobOutcome.Ok -> { meta = result.data; render() }
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobHomeActivity, result)
            }
        }
    }

    private fun render() {
        val meta = meta ?: return
        if (mode == MODE_WORK) {
            val registered = meta.worker.registered
            showWorkerSetup(false)
            // Coming in from the home tile: the first screen is "आप कौन सा काम करते हैं?" (design 8m ①).
            if (!inWizard && (!registered || !prefs.getBoolean(KEY_WIZARD_DONE, false))) openWizard()
            binding.dayJobWorkerStatus.visibility = if (registered) View.VISIBLE else View.GONE
            binding.dayJobAvailable.isChecked = meta.worker.isAvailable
            binding.dayJobMyTrades.text = meta.worker.trades.joinToString(", ") { key ->
                meta.trades.firstOrNull { it.key == key }?.label ?: key
            }
            binding.dayJobAlertHours.text = Lang.t("ख़बर कब: ", "Alerts: ") + DayJobFormat.alertHoursText(meta.worker.alertFrom, meta.worker.alertTo) +
                (if (com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.isOn(this)) Lang.t(" · 🔊 बोलकर", " · 🔊 read aloud") else "")
            binding.dayJobMyZone.text = Lang.t("मेरी जगह के ${meta.worker.alertRadiusKm ?: DEFAULT_ALERT_KM} km", "${meta.worker.alertRadiusKm ?: DEFAULT_ALERT_KM} km of my place")
            binding.dayJobMyZoneSub.text = if (meta.myZones.isEmpty()) Lang.t("लेबर चौक: नहीं चुना · + जोड़ें", "Labour chowk: none · + add")
            else Lang.t("लेबर चौक: ", "Labour chowk: ") + meta.myZones.joinToString(", ") { it.name }
            binding.dayJobReadyNote.text = if (meta.worker.isAvailable) Lang.t("हाँ चुना है · पास का काम आते ही ख़बर", "Yes · alert as soon as work comes")
            else Lang.t("आज नहीं · हाँ दबाएँ तो काम की ख़बर आएगी", "Not today · press Yes to get job alerts")
            showTodayChoice(meta.worker.isAvailable)
            showSteps(if (!meta.worker.isAvailable) 1 else 2)
            lifecycleScope.launch {
                // Booked: step 3 (reach), started: step 4 (get paid).
                val mine = (repository.myBookings() as? DayJobOutcome.Ok)?.data.orEmpty().mapNotNull { it.myBooking }
                    .filter { it.status == "accepted" && !it.doneByMe }
                when {
                    mine.any { it.started } -> showSteps(4)
                    mine.isNotEmpty() -> showSteps(3)
                }
            }
            showProfileLine(meta.worker)
            if (registered && tutorial?.isShowing != true) binding.root.post {
                if (!isFinishing) tutorial = DayJobCoachTour.showOnce(this, binding.dayJobScroll) { coachSteps() } ?: tutorial
            }
            val heldUntil = meta.worker.heldBackUntil
            val rating = DayJobUi.ratingText(meta.worker.ratingAvg, meta.worker.ratingCount)
            if (rating.isNotBlank()) binding.dayJobMyTrades.append("\n$rating")
            // One yellow line for whatever stops new work right now; tapping a Job Done opens it.
            val warning = listOfNotNull(
                meta.pendingDone.takeIf { it.isNotEmpty() }?.let { Lang.t("${it.size} काम का Job Done बाक़ी है। यहाँ दबाकर पूरा करें, तभी नया काम ले पाएँगे।", "Job Done is pending for ${it.size} jobs. Tap here to finish them before taking new work.") },
                meta.worker.bookingBlockMessage,
                heldUntil?.let { Lang.t("आपने हाँ करके काम छोड़े, इसलिए नए काम की ख़बर इस दिन तक बंद है: ", "You said yes and skipped jobs, so new job alerts are paused until: ") + DayJobFormat.dayText(it) + "।" },
            )
            binding.dayJobHeldBack.visibility = if (registered && warning.isNotEmpty()) View.VISIBLE else View.GONE
            binding.dayJobHeldBack.text = warning.joinToString("\n\n")
            binding.dayJobHeldBack.setOnClickListener {
                meta.pendingDone.firstOrNull()?.let { startActivity(DayJobDetailActivity.intent(this, it)) }
            }
            if (registered && meta.needsWorkerTerms && !termsShown) {
                termsShown = true
                DayJobUi.askTerms(this, Lang.t("मज़दूर के नियम बदले हैं", "Worker rules have changed"), meta.workerTerms) { agree("worker") }
            }
            loadNearby()
        } else {
            val company = meta.company
            binding.dayJobCompanyIntro.visibility = if (company == null) View.VISIBLE else View.GONE
            binding.dayJobCompanyHome.visibility = if (company == null) View.GONE else View.VISIBLE
            if (company != null) {
                binding.dayJobCompanyName.text = company.name
                val status = company.status.orEmpty()
                binding.dayJobCompanyStatus.text = when (status) {
                    "active" -> Lang.t("जाँच पूरी", "Verified")
                    "pending" -> Lang.t("जाँच बाकी", "In review")
                    "rejected" -> Lang.t("मंज़ूर नहीं", "Not approved")
                    "blocked" -> Lang.t("रोक दी गई", "Blocked")
                    else -> status
                } + DayJobUi.ratingText(company.ratingAvg, company.ratingCount).let { if (it.isBlank()) "" else "  ·  $it" }
                binding.dayJobCompanyStatus.setTextColor(ContextCompat.getColor(this, when (status) {
                    "active" -> R.color.day_job_green
                    "pending" -> R.color.brand_color_yellow
                    else -> R.color.new_tag_red
                }))
                val note = when (status) {
                    "pending" -> Lang.t("हम आपकी कंपनी की जाँच कर रहे हैं। काम अभी डाल सकते हैं, जाँच के बाद सबको दिखेगा।", "We are checking your company. You can post work now; everyone will see it after the check.")
                    "rejected" -> company.adminNote ?: Lang.t("आपकी कंपनी मंज़ूर नहीं हुई। जानकारी सुधारकर फिर भेजें।", "Your company was not approved. Fix the details and send again.")
                    "blocked" -> Lang.t("यह कंपनी रोक दी गई है। मदद के लिए हमसे बात करें।", "This company is blocked. Contact us for help.")
                    else -> null
                }
                val pending = meta.pendingDoneCompany
                val doneNote = if (pending.isEmpty()) null
                    else Lang.t("${pending.size} काम का Job Done बाक़ी है। यहाँ दबाकर मज़दूरों को स्टार दें, तभी नया काम डाल पाएँगे।", "Job Done is pending for ${pending.size} jobs. Tap here to rate workers before posting new work.")
                val shown = listOfNotNull(doneNote, note).joinToString("\n\n").ifBlank { null }
                binding.dayJobCompanyNote.text = shown
                binding.dayJobCompanyNote.visibility = if (shown == null) View.GONE else View.VISIBLE
                binding.dayJobCompanyNote.setOnClickListener {
                    pending.firstOrNull()?.let { startActivity(DayJobDetailActivity.intent(this, it)) }
                }
                if (meta.needsCompanyTerms && !termsShown) {
                    termsShown = true
                    DayJobUi.askTerms(this, Lang.t("कंपनी के नियम बदले हैं", "Company rules have changed"), meta.terms) { agree("company") }
                }
                val canPost = status == "active" || status == "pending"
                binding.dayJobAddJob.isEnabled = canPost
                binding.dayJobAddJob.alpha = if (canPost) 1f else 0.4f
                loadCompanyJobs()
            }
        }
    }

    private fun agree(audience: String) {
        lifecycleScope.launch {
            val result = repository.acceptTerms(audience)
            DayJobUi.toast(this@DayJobHomeActivity, (result as? DayJobOutcome.Ok)?.message ?: (result as? DayJobOutcome.Fail)?.message)
            refresh()
        }
    }

    private val hiddenForSetup = mutableMapOf<View, Int>()

    private fun showWorkerSetup(show: Boolean) {
        val meta = meta ?: return
        binding.dayJobWorkerSetup.visibility = if (show) View.VISIBLE else View.GONE
        // While choosing work only the question shows; the rest comes back after.
        val panel = binding.dayJobWorkerPanel
        (0 until panel.childCount).map { panel.getChildAt(it) }.filter { it != binding.dayJobWorkerSetup && it != binding.dayJobSteps }.forEach { child ->
            if (show) {
                if (hiddenForSetup[child] == null) hiddenForSetup[child] = child.visibility
                child.visibility = View.GONE
            } else hiddenForSetup.remove(child)?.let { child.visibility = it }
        }
        if (!show) binding.dayJobMap.visibility = View.VISIBLE
        if (!show) return
        val group = binding.dayJobWorkerTrades
        group.removeAllViews()
        meta.trades.forEach { trade ->
            group.addView(DayJobUi.chip(this, trade.label, trade.key in meta.worker.trades).apply {
                tag = trade.key
                // Big Royal tiles: green when picked.
                val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                chipBackgroundColor = android.content.res.ColorStateList(states, intArrayOf(ContextCompat.getColor(context, R.color.royal_green), android.graphics.Color.WHITE))
                setTextColor(android.content.res.ColorStateList(states, intArrayOf(android.graphics.Color.WHITE, ContextCompat.getColor(context, R.color.text_primary))))
                chipStrokeColor = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, R.color.royal_line))
                chipStrokeWidth = DayJobUi.dp(context, 1).toFloat()
                chipMinHeight = DayJobUi.dp(context, 52).toFloat()
                textSize = 16f
                chipCornerRadius = DayJobUi.dp(context, 14).toFloat()
                // Two tiles a row, like the design.
                val inner = resources.displayMetrics.widthPixels - DayJobUi.dp(context, 16 * 2 + 18 * 2 + 10)
                layoutParams = android.view.ViewGroup.LayoutParams(inner / 2, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
                textAlignment = android.view.View.TEXT_ALIGNMENT_CENTER
                checkedIconTint = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            })
        }
        if (!meta.worker.registered) showSteps(1)
        binding.dayJobWorkerSave.text = if (meta.worker.registered) Lang.t("सेव करें", "Save") else Lang.t("आगे ›", "Next ›")
        // While choosing work, only the question shows (design 8m ①).
        binding.dayJobWorkerStatus.visibility = View.GONE
    }

    private fun saveWorker(available: Boolean, agreed: Boolean = false) {
        val meta = meta ?: return
        val chosen = if (binding.dayJobWorkerSetup.visibility == View.VISIBLE) {
            (0 until binding.dayJobWorkerTrades.childCount)
                .map { binding.dayJobWorkerTrades.getChildAt(it) as com.google.android.material.chip.Chip }
                .filter { it.isChecked }
                .map { it.tag as String }
        } else {
            meta.worker.trades
        }
        if (chosen.isEmpty()) {
            DayJobUi.toast(this, Lang.t("कम से कम एक काम चुनें", "Choose at least one work type"))
            return
        }
        // First time (or the rules changed): read and accept the rules, then save.
        if (meta.needsWorkerTerms && !agreed) {
            DayJobUi.askTerms(this, Lang.t("मज़दूर के नियम", "Worker rules"), meta.workerTerms) { saveWorker(available, agreed = true) }
            if (meta.worker.registered) binding.dayJobAvailable.isChecked = meta.worker.isAvailable
            return
        }
        lifecycleScope.launch {
            val firstTime = !meta.worker.registered
            when (val result = repository.saveWorker(chosen, available, acceptTerms = if (agreed) true else null)) {
                is DayJobOutcome.Ok -> {
                    lastTrades = chosen
                    // First time: the second question is how far to get work from.
                    if (firstTime) chooseAlertPlace()
                    DayJobUi.toast(this@DayJobHomeActivity, if (available) Lang.t("पास के काम की ख़बर आपको मिलेगी", "You will get alerts for nearby work") else Lang.t("काम की ख़बर बंद", "Job alerts off"))
                    refresh()
                }
                is DayJobOutcome.Fail -> {
                    DayJobUi.toast(this@DayJobHomeActivity, result.message)
                    binding.dayJobAvailable.isChecked = meta.worker.isAvailable
                }
            }
        }
    }

    private fun hasLocation(): Boolean =
        ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Where the worker is now if the phone can tell us, else the pin they set here. */
    private fun loadNearby() {
        if (!hasLocation() && !prefs.getBoolean("location_asked", false)) {
            askLocation.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        if (hasLocation()) {
            try {
                val client = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(this)
                // Show the list at once from the last known place; a fresh fix can take
                // a while, and the list is redrawn when it comes.
                client.lastLocation.addOnCompleteListener { last ->
                    val known = last.result
                    if (known != null) loadNearbyAt(known.latitude, known.longitude) else loadNearbyAt(null, null)
                    client.getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
                        .addOnCompleteListener { task ->
                            val here = task.result ?: return@addOnCompleteListener
                            val moved = known == null || here.distanceTo(known) > 200f
                            if (moved) loadNearbyAt(here.latitude, here.longitude)
                        }
                }
                return
            } catch (_: SecurityException) {
                // fall through to the saved pin
            }
        }
        loadNearbyAt(null, null)
    }

    private fun loadNearbyAt(currentLat: Double?, currentLng: Double?) {
        val savedLat = prefs.getFloat("lat", Float.NaN).takeUnless { it.isNaN() }?.toDouble()
        val savedLng = prefs.getFloat("lng", Float.NaN).takeUnless { it.isNaN() }?.toDouble()
        val lat = currentLat ?: savedLat
        val lng = currentLng ?: savedLng
        lifecycleScope.launch {
            when (val result = repository.nearby(lat, lng)) {
                is DayJobOutcome.Ok -> {
                    binding.dayJobSetLocation.visibility = View.GONE
                    val from = result.data
                    center = if (from.latitude != null && from.longitude != null) LatLng(from.latitude, from.longitude) else null
                    val jobs = from.jobs
                    // Home shows a few; "सब काम देखें" opens them all as swipe cards.
                    workerAdapter.submit(jobs.take(HOME_JOBS))
                    binding.dayJobWorkerEmpty.visibility = if (jobs.isEmpty()) View.VISIBLE else View.GONE
                    if (result.data.busy) binding.dayJobWorkerEmpty.text = Lang.t("✅ इस दिन आपका एक काम बुक है। अभी उसी पर ध्यान दें। दूसरे दिन का काम आने पर यहाँ दिखेगा।", "✅ You have a job booked that day. Focus on it; work for other days will show here.")
                    binding.dayJobSeeAll.visibility = if (jobs.isEmpty()) View.GONE else View.VISIBLE
                    binding.dayJobSeeAll.text = Lang.t("सब काम देखें (${jobs.size}) ›", "See all jobs (${jobs.size}) ›")
                    binding.dayJobMapNote.text = if (jobs.isEmpty()) "" else Lang.t("● 10 km में ${jobs.size} काम", "● ${jobs.size} jobs within 10 km")
                    showOnMap(jobs)
                    flashNew(jobs)
                }
                is DayJobOutcome.Fail -> {
                    workerAdapter.submit(emptyList())
                    binding.dayJobWorkerEmpty.visibility = View.VISIBLE
                    binding.dayJobWorkerEmpty.text = result.message
                    binding.dayJobSetLocation.visibility = View.VISIBLE
                }
            }
        }
    }

    private var flash: android.app.Dialog? = null

    /** New jobs (and team picks) pop up as big cards the worker can swipe through. */
    private fun flashNew(nearby: List<DayJob>) {
        if (mode != MODE_WORK || flash?.isShowing == true || tutorial?.isShowing == true || isFinishing) return
        lifecycleScope.launch {
            val mine = (repository.myBookings() as? DayJobOutcome.Ok)?.data.orEmpty()
            val jobs = DayJobFlash.pick(this@DayJobHomeActivity, nearby, mine)
            if (jobs.isEmpty() || flash?.isShowing == true || isFinishing) return@launch
            flash = DayJobFlash.show(this@DayJobHomeActivity, jobs, DayJobFlash.Actions(
                onYes = { returnRefresh.launch(DayJobDetailActivity.acceptIntent(this@DayJobHomeActivity, it.id)) },
                onNo = { job -> lifecycleScope.launch { repository.reject(job.id); loadNearby() } },
                onTeamYes = { job -> job.myBooking?.let { b -> flashAnswer { repository.book(b.id) } } },
                onTeamNo = { job -> job.myBooking?.let { b -> flashAnswer { repository.cancelBooking(b.id) } } },
                onOpen = { openJob(it) },
            ))
        }
    }

    private fun flashAnswer(block: suspend () -> DayJobOutcome<*>) {
        lifecycleScope.launch {
            when (val result = block()) {
                is DayJobOutcome.Ok -> DayJobUi.toast(this@DayJobHomeActivity, result.message)
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobHomeActivity, result)
            }
            loadNearby()
        }
    }

    /** A new-job push while this screen is open refreshes the list, which flashes the job. */
    private val newWork = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (mode == MODE_WORK) loadNearby()
        }
    }

    /** Something moved on a job (accepted, arrived, started, done): show it without a manual refresh. */
    private val changed = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (meta != null) refresh()
        }
    }

    override fun onStart() {
        super.onStart()
        androidx.core.content.ContextCompat.registerReceiver(this, newWork,
            android.content.IntentFilter(DayJobFlash.ACTION_NEW_WORK), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        androidx.core.content.ContextCompat.registerReceiver(this, changed,
            android.content.IntentFilter(DayJobFlash.ACTION_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStop() {
        runCatching { unregisterReceiver(newWork) }
        runCatching { unregisterReceiver(changed) }
        super.onStop()
    }

    /** The 4 steps strip; [now] is gold, done ones get ✓. */
    private fun showSteps(now: Int) {
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        val steps = listOf(
            Lang.t("तैयार", "Ready") to Lang.t("काम + दूरी चुनें · आज काम चाहिए? → हाँ", "Pick work + distance · Need work today? → Yes"),
            Lang.t("हाँ दबाएँ", "Tap Yes") to Lang.t("काम आते ही फ़ोन बजेगा · एक टैप में पक्का", "Phone rings when work comes · one tap books"),
            Lang.t("पहुँचें", "Reach") to Lang.t("घर से निकलें · साइट पर कोड बताएँ", "Leave home · tell the code on site"),
            Lang.t("पैसा लें", "Get paid") to Lang.t("पैसा मिला → Job Done · स्टार दें", "Paid → Job Done · give stars"),
        )
        val box = binding.dayJobSteps
        box.removeAllViews()
        steps.forEachIndexed { i, (title, hint) ->
            val n = i + 1
            box.addView(android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = if (n == now) android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFF6D27A.toInt(), 0xFFC98F2A.toInt())).apply { cornerRadius = dp(12).toFloat() }
                else android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(android.graphics.Color.WHITE) }
                val dark = ContextCompat.getColor(context, if (n == now) R.color.royal_on_gold else R.color.text_primary)
                addView(android.widget.TextView(context).apply {
                    text = (if (n < now) "✓ " else "") + Lang.t("कदम $n", "Step $n")
                    textSize = 10f
                    setTextColor(if (n == now) dark else ContextCompat.getColor(context, R.color.royal_gold_deep))
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                addView(android.widget.TextView(context).apply {
                    text = title; textSize = 13f; setTextColor(dark); setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                addView(android.widget.TextView(context).apply {
                    text = hint; textSize = 9.5f
                    setTextColor(if (n == now) dark else ContextCompat.getColor(context, R.color.search_hint))
                })
                alpha = if (n < now) 0.7f else 1f
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (n < 4) marginEnd = dp(6) }
                setOnClickListener { DayJobUi.toast(this@DayJobHomeActivity, "$title: $hint") }
            })
        }
        box.visibility = View.VISIBLE
    }

    /** "आज काम चाहिए?": the chosen answer is gold, the other glass. */
    private fun showTodayChoice(yes: Boolean) {
        listOf(binding.dayJobYesToday to yes, binding.dayJobNoToday to !yes).forEach { (button, on) ->
            button.setBackgroundResource(R.drawable.bg_royal_choice_glass)
            button.isSelected = on
            button.setTextColor(if (on) ContextCompat.getColor(this, R.color.royal_on_gold) else android.graphics.Color.WHITE)
        }
    }

    /** ⚙: change work, alert hours, read aloud. */
    private fun openSettings() {
        val speakOn = com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.isOn(this)
        val options = arrayOf(
            Lang.t("🧱  मेरा काम बदलें", "🧱  Change my work"),
            Lang.t("🕗  ख़बर कब आए", "🕗  When alerts come"),
            if (speakOn) Lang.t("🔇  नया काम बोलकर सुनाना बंद करें", "🔇  Stop reading new jobs aloud")
            else Lang.t("🔊  नया काम बोलकर सुनाएँ", "🔊  Read new jobs aloud"),
        )
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(getString(R.string.dj_settings))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> openWizard(changeOnly = true)
                    1 -> chooseAlertHours()
                    else -> {
                        com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.setOn(this, !speakOn)
                        if (!speakOn) com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.speak(this, Lang.t("नए काम की ख़बर अब बोलकर सुनाई जाएगी।", "New jobs will now be read aloud."))
                        render()
                    }
                }
            }
            .show()
    }

    private var wizard: android.app.Dialog? = null
    private var inWizard = false

    /**
     * Design 8m ①: a full screen "आप कौन सा काम करते हैं?" with big tiles, then
     * ② काम की ख़बर कहाँ से? and ③ profile. [changeOnly]: just change the work and come back.
     */
    private fun openWizard(changeOnly: Boolean = false) {
        val meta = meta ?: return
        if (wizard?.isShowing == true || isFinishing) return
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        val chosen = meta.worker.trades.toMutableSet()
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_Light_NoActionBar)
        wizard = dialog
        fun tv(text: String, size: Float, color: Int, bold: Boolean = false) = android.widget.TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val green = ContextCompat.getColor(this, R.color.royal_green)
        val dark = ContextCompat.getColor(this, R.color.text_primary)
        val grey = ContextCompat.getColor(this, R.color.search_hint)
        val grid = android.widget.GridLayout(this).apply { columnCount = 2 }
        fun drawTiles() {
            grid.removeAllViews()
            meta.trades.forEach { trade ->
                val on = trade.key in chosen
                grid.addView(tv((if (on) "✓ " else "") + trade.label, 16f, if (on) android.graphics.Color.WHITE else dark, bold = true).apply {
                    gravity = android.view.Gravity.CENTER
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(if (on) green else android.graphics.Color.WHITE)
                        if (!on) setStroke(dp(1), ContextCompat.getColor(context, R.color.royal_line))
                    }
                    layoutParams = android.widget.GridLayout.LayoutParams(
                        android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
                        android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f),
                    ).apply { width = 0; height = dp(68); setMargins(dp(5), dp(5), dp(5), dp(5)) }
                    setOnClickListener { if (on) chosen.remove(trade.key) else chosen.add(trade.key); drawTiles() }
                })
            }
        }
        drawTiles()
        fun dots(at: Int) = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            (0..2).forEach { i ->
                addView(android.view.View(context).apply {
                    background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(if (i == at) green else 0xFFCFDCD5.toInt()) }
                    layoutParams = android.widget.LinearLayout.LayoutParams(if (i == at) dp(22) else dp(8), dp(8)).apply { marginEnd = dp(6) }
                })
            }
        }
        val body = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
            if (!changeOnly) addView(dots(0))
            addView(tv(Lang.t("आप कौन सा काम करते हैं?", "What work do you do?"), 22f, dark, bold = true).apply { setPadding(dp(4), dp(14), 0, 0) })
            addView(tv(Lang.t("एक या ज़्यादा चुनें", "Pick one or more"), 13f, grey).apply { setPadding(dp(4), dp(4), 0, dp(10)) })
            addView(grid)
            if (!changeOnly) addView(tv(Lang.t("फिर: ② दूरी और चौक (ज़रूरी नहीं) · ③ उम्र, पता, घर का नंबर", "Then: ② distance and chowk (optional) · ③ age, address, family number"), 12f, grey).apply { setPadding(dp(4), dp(14), 0, 0) })
            addView(tv(if (changeOnly) Lang.t("सेव करें", "Save") else Lang.t("आगे ›", "Next ›"), 17f, ContextCompat.getColor(context, R.color.royal_on_gold), bold = true).apply {
                gravity = android.view.Gravity.CENTER
                setBackgroundResource(R.drawable.bg_royal_pill_gold)
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(22) }
                setOnClickListener {
                    if (chosen.isEmpty()) { DayJobUi.toast(this@DayJobHomeActivity, Lang.t("कम से कम एक काम चुनें", "Choose at least one work type")); return@setOnClickListener }
                    val save = { agreed: Boolean ->
                        lifecycleScope.launch {
                            when (val r = repository.saveWorker(chosen.toList(), meta.worker.isAvailable || !meta.worker.registered, acceptTerms = if (agreed) true else null)) {
                                is DayJobOutcome.Ok -> {
                                    lastTrades = chosen.toList()
                                    dialog.dismiss()
                                    if (changeOnly) { DayJobUi.toast(this@DayJobHomeActivity, Lang.t("काम सेव हो गया", "Work saved")); refresh() }
                                    else {
                                        inWizard = true
                                        prefs.edit().putBoolean(KEY_WIZARD_DONE, true).apply()
                                        chooseAlertPlace()
                                        refresh()
                                    }
                                }
                                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobHomeActivity, r)
                            }
                        }
                    }
                    if (meta.needsWorkerTerms) DayJobUi.askTerms(this@DayJobHomeActivity, Lang.t("मज़दूर के नियम", "Worker rules"), meta.workerTerms) { save(true) }
                    else save(false)
                }
            })
        }
        val page = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(0xFFF6F4EF.toInt())
            addView(android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(dp(18), dp(60), dp(18), dp(10))
                addView(tv(Lang.t("1 दिन का काम", "1 Day Job"), 24f, ContextCompat.getColor(context, R.color.royal_green), bold = true))
                addView(tv(if (changeOnly) Lang.t("अपना काम बदलें", "Change your work") else Lang.t("पहली बार · बस 3 सवाल", "First time · just 3 questions"), 13f, 0xFF7A7363.toInt()))
            })
            addView(android.widget.ScrollView(context).apply { addView(body) }, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        }
        dialog.setContentView(page)
        dialog.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars = true }
        // Back on the first screen leaves 1 दिन का काम, like the home tile was never tapped.
        dialog.setOnCancelListener { if (!changeOnly && !meta.worker.registered) finish() }
        dialog.show()
    }

    /** The trades just saved, until meta is fetched again. */
    private var lastTrades: List<String> = emptyList()

    /** "काम की ख़बर कहाँ से?": a green card with 3 / 5 / 10 km, and an optional labour chowk. */
    private fun chooseAlertPlace() {
        val meta = meta ?: return
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        var picked = meta.worker.alertRadiusKm ?: DEFAULT_ALERT_KM
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_Light_NoActionBar)
        fun label(text: String, size: Float, color: Int, bold: Boolean = false) = android.widget.TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val white = android.graphics.Color.WHITE
        val green = ContextCompat.getColor(this, R.color.royal_green)
        val chips = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fun drawChips() {
            chips.removeAllViews()
            listOf(3, 5, 10).forEach { km ->
                chips.addView(label("$km km", 15f, if (km == picked) ContextCompat.getColor(this, R.color.royal_on_gold) else white, bold = true).apply {
                    gravity = android.view.Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_royal_choice_glass)
                    isSelected = km == picked
                    layoutParams = android.widget.LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = if (km == 10) 0 else dp(8) }
                    setOnClickListener { picked = km; drawChips() }
                })
            }
        }
        drawChips()
        val chowkText = if (meta.myZones.isEmpty()) Lang.t("जिस चौक पर सुबह खड़े होते हैं, उसके पास का काम भी आएगा", "Also get work near the chowk where you wait in the morning")
        else Lang.t("अभी: ", "Now: ") + meta.myZones.joinToString(", ") { it.name }
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
            if (inWizard) addView(label(Lang.t("○  ●  ○", "○  ●  ○"), 14f, ContextCompat.getColor(context, R.color.royal_green), bold = true).apply { gravity = android.view.Gravity.CENTER; layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2) })
            addView(android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_royal_tile_green)
                setPadding(dp(14), dp(14), dp(14), dp(14))
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
                addView(label(Lang.t("🏠  मेरी जगह के पास  ·  हमेशा चालू", "🏠  Near my place  ·  always on"), 15f, white, bold = true))
                addView(label(Lang.t("कितनी दूर तक का काम?", "How far?"), 12f, ContextCompat.getColor(context, R.color.royal_gold)).apply { setPadding(0, dp(4), 0, dp(10)) })
                addView(chips)
            })
            addView(android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat(); setColor(white); setStroke(dp(2), 0xFFC9C3B6.toInt(), dp(6).toFloat(), dp(4).toFloat())
                }
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
                addView(label(Lang.t("📍  लेबर चौक भी जोड़ें  ·  ज़रूरी नहीं", "📍  Add a labour chowk  ·  optional"), 15f, green, bold = true))
                addView(label(chowkText, 12f, ContextCompat.getColor(context, R.color.search_hint)).apply { setPadding(0, dp(4), 0, 0) })
                addView(label(Lang.t("+ चौक चुनें", "+ Choose chowk"), 14f, green, bold = true).apply {
                    setBackgroundResource(R.drawable.bg_royal_pill_soft)
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    layoutParams = android.widget.LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) }
                    setOnClickListener { saveAlertRadius(picked, quiet = true); dialog.dismiss(); openZones() }
                })
            })
            addView(label(Lang.t("ख़बर किसे: चुना काम + मेरी जगह की दूरी। चौक जोड़ा तो उस चौक के पास का काम भी।", "Who gets alerts: your work + distance from your place. Add a chowk to also get work near it."), 12f, 0xFF6B4A00.toInt()).apply {
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFFFFF6DF.toInt()) }
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
            })
            addView(label(Lang.t("आगे ›", "Next ›"), 17f, ContextCompat.getColor(context, R.color.royal_on_gold), bold = true).apply {
                gravity = android.view.Gravity.CENTER
                setBackgroundResource(R.drawable.bg_royal_pill_gold)
                layoutParams = android.widget.LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(16) }
                setOnClickListener {
                    saveAlertRadius(picked); dialog.dismiss()
                    // Wizard ③: profile, if it is not complete yet.
                    if (inWizard) {
                        inWizard = false
                        prefs.edit().putBoolean(KEY_WIZARD_DONE, true).apply()
                        if (meta.worker.profileReady != true) binding.dayJobProfileLine.performClick()
                    }
                }
            })
        }
        // Full screen, as design 8m ①b: green header, cards below.
        val tradeNames = meta.worker.trades.ifEmpty { lastTrades }.joinToString(", ") { key -> meta.trades.firstOrNull { it.key == key }?.label ?: key }
        val page = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(0xFFF6F4EF.toInt())
            addView(android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(dp(18), dp(60), dp(18), dp(10))
                addView(label(Lang.t("काम की ख़बर कहाँ से?", "Job alerts from where?"), 24f, ContextCompat.getColor(context, R.color.royal_green), bold = true))
                addView(label(Lang.t("आपके चुने काम ($tradeNames) की ही ख़बर", "Only for your work ($tradeNames)"), 13f, 0xFF7A7363.toInt()))
            })
            addView(android.widget.ScrollView(context).apply { addView(root) }, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        }
        dialog.setContentView(page)
        dialog.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars = true }
        dialog.show()
    }

    private fun openZones() {
        val lat = if (prefs.contains("lat")) prefs.getFloat("lat", 0f).toDouble() else null
        val lng = if (prefs.contains("lng")) prefs.getFloat("lng", 0f).toDouble() else null
        returnRefresh.launch(DayJobZoneActivity.intent(this, lat, lng, meta?.myZones.orEmpty().map { it.id }))
    }

    private fun saveAlertRadius(km: Int, quiet: Boolean = false) {
        val meta = meta ?: return
        lifecycleScope.launch {
            when (val result = repository.saveWorker(meta.worker.trades.ifEmpty { lastTrades }, meta.worker.isAvailable || lastTrades.isNotEmpty(), alertRadiusKm = km)) {
                is DayJobOutcome.Ok -> { if (!quiet) DayJobUi.toast(this@DayJobHomeActivity, Lang.t("अब $km km तक के काम की ख़बर आएगी", "You will get work within $km km")); refresh() }
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobHomeActivity, result)
            }
        }
    }

    private fun chooseAlertHours() {
        val meta = meta ?: return
        val options = arrayOf(Lang.t("कभी भी", "Any time"), Lang.t("सुबह 6 – रात 8", "6 am – 8 pm"), Lang.t("सुबह 5 – 11 (सिर्फ़ सुबह)", "5 – 11 am (mornings only)"), Lang.t("अपना समय चुनें…", "Choose your hours…"))
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("काम की ख़बर कब भेजें?", "When should we send job alerts?"))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> saveAlertHours(null, null)
                    1 -> saveAlertHours("06:00", "20:00")
                    2 -> saveAlertHours("05:00", "11:00")
                    else -> pickTime(Lang.t("कब से", "From"), meta.worker.alertFrom ?: "06:00") { from ->
                        pickTime(Lang.t("कब तक", "Until"), meta.worker.alertTo ?: "20:00") { to -> saveAlertHours(from, to) }
                    }
                }
            }
            .show()
    }

    private fun pickTime(title: String, current: String, then: (String) -> Unit) {
        val (h, m) = current.split(":").map { it.toIntOrNull() ?: 0 }.let { it[0] to it.getOrElse(1) { 0 } }
        android.app.TimePickerDialog(this, { _, hour, minute -> then("%02d:%02d".format(hour, minute)) }, h, m, false)
            .apply { setTitle(title) }
            .show()
    }

    private fun saveAlertHours(from: String?, to: String?) {
        val meta = meta ?: return
        lifecycleScope.launch {
            // Empty strings clear the hours on the server ("any time").
            when (val result = repository.saveWorker(meta.worker.trades, meta.worker.isAvailable, from ?: "", to ?: "")) {
                is DayJobOutcome.Ok -> { DayJobUi.toast(this@DayJobHomeActivity, Lang.t("ख़बर का समय सेव हो गया", "Alert time saved")); refresh() }
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobHomeActivity, result)
            }
        }
    }

    private fun loadCompanyJobs() {
        lifecycleScope.launch {
            when (val result = repository.mine()) {
                is DayJobOutcome.Ok -> {
                    companyAdapter.submit(result.data)
                    binding.dayJobCompanyEmpty.visibility = if (result.data.isEmpty()) View.VISIBLE else View.GONE
                    binding.dayJobCompanyEmpty.text = Lang.t("अभी कोई काम नहीं। मज़दूर चाहिए तो '+ काम डालें' दबाएँ।", "No jobs yet. Tap '+ Post work' to hire workers.")
                }
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobHomeActivity, result)
            }
            showRebookBox((repository.rebookOptions() as? DayJobOutcome.Ok)?.data.orEmpty())
        }
    }

    /** Finished work does not stay on screen; only the two call-back buttons do. */
    private fun showRebookBox(options: List<com.srijeesolution.rojgaarwaala.data.remote.model.DayJobRebookOption>) {
        val box = binding.dayJobRebookBox
        box.removeAllViews()
        box.visibility = if (options.isEmpty()) View.GONE else View.VISIBLE
        options.forEach { o ->
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_day_job_toggle)
                val pad = DayJobUi.dp(context, 12)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = DayJobUi.dp(context, 8) }
                addView(android.widget.TextView(context).apply {
                    text = "🔁 काम दोबारा करवाना है?\n${o.title} · ${o.trades.joinToString(", ")}"
                    textSize = 16f
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                if (o.bookingIds.isNotEmpty()) addView(rebookButton(Lang.t("कल वाले लेबर बुलाएँ (${o.bookingIds.size})", "Call yesterday's workers (${o.bookingIds.size})")) {
                    returnRefresh.launch(DayJobPostActivity.again(this@DayJobHomeActivity, o.id, callBack = true))
                })
                addView(rebookButton(Lang.t("नए लेबर बुलाएँ", "Call new workers")) {
                    returnRefresh.launch(DayJobPostActivity.again(this@DayJobHomeActivity, o.id, callBack = false))
                })
            })
        }
    }

    private fun rebookButton(label: String, onClick: () -> Unit) = android.widget.TextView(this).apply {
        text = label
        gravity = android.view.Gravity.CENTER
        textSize = 16f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(ContextCompat.getColor(context, R.color.on_brand))
        setBackgroundResource(R.drawable.bg_brand_button)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, DayJobUi.dp(context, 48))
            .apply { topMargin = DayJobUi.dp(context, 8) }
        setOnClickListener { onClick() }
    }

    private fun setupMap() {
        val fragment = SupportMapFragment.newInstance(
            GoogleMapOptions().mapToolbarEnabled(false).zoomControlsEnabled(false).compassEnabled(false),
        )
        supportFragmentManager.beginTransaction().replace(R.id.dayJobMap, fragment).commitNowAllowingStateLoss()
        fragment.getMapAsync { googleMap ->
            map = googleMap
            runCatching { googleMap.setMapStyle(com.google.android.gms.maps.model.MapStyleOptions.loadRawResourceStyle(this, R.raw.map_style_dark)) }
            googleMap.uiSettings.isMapToolbarEnabled = false
            googleMap.setOnInfoWindowClickListener { marker -> (marker.tag as? DayJob)?.let { openJob(it) } }
            showOnMap(pendingMapJobs)
        }
    }

    private fun showOnMap(jobs: List<DayJob>) {
        pendingMapJobs = jobs
        val googleMap = map ?: return
        googleMap.clear()
        val me = center
        if (me != null) {
            googleMap.addCircle(CircleOptions().center(me).radius(10_000.0).strokeWidth(2f)
                .strokeColor(0x66FFBB02).fillColor(0x14FFBB02))
            googleMap.addMarker(MarkerOptions().position(me).title(Lang.t("आप", "You"))
                .anchor(0.5f, DayJobPins.pinAnchorY(this, 36, Lang.t("आप", "You"))).zIndex(2f)
                .icon(DayJobPins.mapPin(this, ME_COLOUR, R.drawable.ic_day_job_person, 36, Lang.t("आप", "You"))))
        }
        val bounds = LatLngBounds.Builder()
        var any = false
        jobs.forEach { job ->
            val point = LatLng(job.latitude, job.longitude)
            googleMap.addMarker(
                MarkerOptions().position(point)
                    .title("${DayJobFormat.wageText(job)} · ${job.title}")
                    .snippet(DayJobFormat.whenText(job.workDate, job.startTime) + Lang.t(" · खोलने के लिए छुएँ", " · tap to open"))
                    .anchor(0.5f, 0.5f)
                    .icon(DayJobPins.mapPin(this, ContextCompat.getColor(this, R.color.brand_color_yellow), R.drawable.ic_day_job_site, 40)),
            )?.tag = job
            bounds.include(point)
            any = true
        }
        me?.let { bounds.include(it); any = true }
        if (!any) {
            googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(MapPinActivity.DEFAULT_LAT, MapPinActivity.DEFAULT_LNG), 11f))
            return
        }
        binding.dayJobMap.post {
            runCatching {
                if (jobs.size + (if (me != null) 1 else 0) == 1) {
                    googleMap.moveCamera(CameraUpdateFactory.newLatLngZoom(me ?: LatLng(jobs[0].latitude, jobs[0].longitude), 13f))
                } else {
                    googleMap.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), DayJobUi.dp(this, 40)))
                }
            }
        }
    }

    private fun openCompanyForm() {
        returnRefresh.launch(Intent(this, DayJobCompanyActivity::class.java))
    }

    private fun openJob(job: DayJob) {
        returnRefresh.launch(DayJobDetailActivity.intent(this, job.id))
    }
}
