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

    @Inject lateinit var homeRepository: com.srijeesolution.rojgaarwaala.domain.repository.HomePageRepository
    private var myName: String? = null
    private var myArea: String? = null
    private var jobsDone = 0

    /** The worker's name and area for the green card; asked once per visit. */
    private fun loadMyName() {
        if (myName != null) return
        lifecycleScope.launch {
            runCatching {
                homeRepository.getProfileData().collect { r ->
                    if (r is com.srijeesolution.rojgaarwaala.network.handler.ApiResult.Success) {
                        val u = r.data?.dataObj?.userDetails
                        myName = u?.name?.trim()?.takeIf { it.isNotEmpty() }
                        myArea = listOfNotNull(u?.colony, u?.district, u?.city).firstOrNull { it.isNotBlank() }
                        meta?.let { buildHero(it) }
                    }
                }
            }
        }
    }

    /** Avatar letter, name, and "work · area" on top of the green card. */
    private fun buildHero(meta: DayJobMeta) {
        val box = binding.dayJobHero
        box.removeAllViews()
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        val name = myName ?: Lang.t("मेरा काम", "My work")
        val trades = meta.worker.trades.take(2).joinToString(", ") { key -> meta.trades.firstOrNull { it.key == key }?.label ?: key }
        box.addView(android.widget.TextView(this).apply {
            text = name.first().uppercase()
            gravity = android.view.Gravity.CENTER
            textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.royal_on_gold))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFF7D886.toInt(), 0xFFC9922B.toInt())).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        })
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(android.widget.TextView(context).apply {
                text = name; textSize = 18f; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(android.graphics.Color.WHITE); setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(android.widget.TextView(context).apply {
                text = listOfNotNull(trades.ifBlank { null }, myArea).joinToString(" · ")
                textSize = 12.5f; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(ContextCompat.getColor(context, R.color.royal_gold))
            })
        })
    }

    /** ⭐ rating · jobs done · profile %. No coins: 1 Day Job is free for workers. */
    private fun buildStats(meta: DayJobMeta, coins: Int? = lastCoins) {
        val box = binding.dayJobStats
        box.removeAllViews()
        box.visibility = if (hasBooked) View.GONE else View.VISIBLE
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        box.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(16).toFloat(); setColor(android.graphics.Color.WHITE); setStroke(dp(1), 0xFFEAD9A8.toInt())
        }
        val w = meta.worker
        val rating = w.ratingAvg?.takeIf { w.ratingCount > 0 }?.let { "⭐ " + String.format(java.util.Locale.US, "%.1f", it) } ?: "⭐ –"
        listOf(
            Triple<String, String, (() -> Unit)?>(rating, Lang.t("रेटिंग", "Rating"), null),
            Triple("$jobsDone", Lang.t("कुल काम", "Jobs done"), null),
            Triple("${w.profilePercent}%", Lang.t("प्रोफ़ाइल", "Profile"), null),
        ).forEachIndexed { i, (value, label, go) ->
            if (i > 0) box.addView(View(this).apply {
                setBackgroundColor(0xFFEFE6CC.toInt())
                layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT).apply { topMargin = dp(10); bottomMargin = dp(10) }
            })
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
                addView(android.widget.TextView(context).apply {
                    gravity = android.view.Gravity.CENTER
                    text = value; textSize = 15f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.royal_green))
                })
                addView(android.widget.TextView(context).apply {
                    gravity = android.view.Gravity.CENTER
                    text = label; textSize = 11f; setTextColor(0xFF9A8F72.toInt())
                })
                go?.let { g -> isClickable = true; setOnClickListener { g() } }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
    }


    private var lookDone = false
    private var restNote: android.widget.TextView? = null

    /**
     * Work side look (design v3): green from the status bar down through the name card,
     * then cream. "हाँ / आज नहीं" sit as a small switch inside the duty strip.
     */
    private fun applyWorkLook() {
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        val green = 0xFF0B2E22.toInt()
        val work = mode == MODE_WORK
        val cream = ContextCompat.getColor(this, R.color.app_background)
        val bar = binding.dayJobBack.parent as View
        bar.setBackgroundColor(if (work) green else android.graphics.Color.TRANSPARENT)
        binding.dayJobTitle.setTextColor(if (work) android.graphics.Color.WHITE else ContextCompat.getColor(this, R.color.royal_green))
        binding.dayJobBack.imageTintList = android.content.res.ColorStateList.valueOf(if (work) android.graphics.Color.WHITE else ContextCompat.getColor(this, R.color.royal_green))
        binding.dayJobBack.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(if (work) 0x1FFFFFFF else android.graphics.Color.WHITE)
            setStroke(dp(1), if (work) 0x33FFFFFF else 0xFFE6DCC2.toInt())
        }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !work
        // Green under the status bar: the root's top padding is the status bar.
        binding.root.background = if (work) android.graphics.drawable.LayerDrawable(arrayOf(
            android.graphics.drawable.ColorDrawable(cream), android.graphics.drawable.ColorDrawable(green))).apply {
            setLayerGravity(1, android.view.Gravity.TOP)
            setLayerHeight(1, maxOf(binding.root.paddingTop, 1) + dp(2))
        } else android.graphics.drawable.ColorDrawable(cream)
        binding.dayJobHelp.background = if (work) android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(20).toFloat(); setStroke(dp(1), 0x99E8C672.toInt()); setColor(0x14FFFFFF)
        } else ContextCompat.getDrawable(this, R.drawable.bg_free_job_map_button)
        binding.dayJobHelp.setTextColor(if (work) 0xFFF7D886.toInt() else ContextCompat.getColor(this, R.color.accent))
        binding.dayJobHelp.textSize = if (work) 18f else 14f
        // Work side: the name sits in the header and help is a small "?" circle.
        binding.dayJobHelp.text = if (work) "?" else getString(R.string.ui_2e04b3ca)
        binding.dayJobHelp.contentDescription = getString(R.string.ui_2e04b3ca)
        binding.dayJobHelp.layoutParams = binding.dayJobHelp.layoutParams.apply { width = if (work) dp(40) else android.view.ViewGroup.LayoutParams.WRAP_CONTENT }
        binding.dayJobHelp.setPadding(if (work) 0 else dp(12), 0, if (work) 0 else dp(12), 0)
        if (work) (binding.dayJobHelp.background as? android.graphics.drawable.GradientDrawable)?.shape = android.graphics.drawable.GradientDrawable.OVAL
        binding.dayJobTitle.visibility = if (work) View.GONE else View.VISIBLE
        binding.dayJobHero.visibility = if (work) View.VISIBLE else View.GONE
        if (!work || lookDone) return
        lookDone = true
        // The name row moves from the card up into the header, in place of the title.
        val hero = binding.dayJobHero
        (hero.parent as android.view.ViewGroup).removeView(hero)
        val header = bar as android.view.ViewGroup
        header.addView(hero, header.indexOfChild(binding.dayJobTitle), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        // Name card: full width, joined to the green bar, round only at the bottom.
        val panel = binding.dayJobWorkerPanel
        (binding.dayJobWorkerStatus.layoutParams as LinearLayout.LayoutParams).topMargin = 0
        binding.dayJobWorkerStatus.clipChildren = false
        panel.clipChildren = false
        (panel.parent as? android.view.ViewGroup)?.clipChildren = false
        val card = binding.dayJobReadyCard
        // Scroll views clip, so instead of pulling the card out, the panel loses its side
        // padding and every other block gets it back as margins.
        val side = panel.paddingLeft
        panel.setPadding(0, 0, 0, panel.paddingBottom)
        fun inset(v: View) { (v.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.leftMargin += side; lp.rightMargin += side; v.layoutParams = lp } }
        (0 until panel.childCount).map { panel.getChildAt(it) }.filter { it !== binding.dayJobWorkerStatus }.forEach { inset(it) }
        val status = binding.dayJobWorkerStatus
        (0 until status.childCount).map { status.getChildAt(it) }.filter { it !== card }.forEach { inset(it) }
        card.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(green, 0xFF134A37.toInt())).apply {
            cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat())
        }
        card.setPadding(dp(16), dp(4), dp(16), dp(16))
        // Only the strip remains: hide the big question and its note.
        (0 until card.childCount).map { card.getChildAt(it) }
            .firstOrNull { it is android.widget.TextView && it.text?.toString() == getString(R.string.dj_need_work_today) }
            ?.visibility = View.GONE
        binding.dayJobReadyNote.visibility = View.GONE
        // Move the two answers into the strip as a small switch.
        val row = binding.dayJobYesToday.parent as LinearLayout
        (row.parent as android.view.ViewGroup).removeView(row)
        val strip = binding.dayJobAlertBar
        (strip.layoutParams as LinearLayout.LayoutParams).apply { height = dp(56); topMargin = 0 }
        row.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x40000000) }
        row.setPadding(dp(3), dp(3), dp(3), dp(3))
        listOf(binding.dayJobYesToday, binding.dayJobNoToday).forEach { b ->
            b.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
            b.setPadding(dp(12), 0, dp(12), 0)
            b.textSize = 13f
        }
        binding.dayJobYesToday.text = Lang.t("हाँ", "Yes")
        binding.dayJobNoToday.text = Lang.t("आज नहीं", "Not today")
        strip.addView(row, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            dp(40), android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL).apply { marginEnd = dp(8) })
        binding.dayJobAlertText.gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
        binding.dayJobAlertText.setPadding(dp(14), 0, dp(170), 0)
        binding.dayJobAlertText.textSize = 13f
        // "आज नहीं": a quiet rest note in place of the map.
        restNote = android.widget.TextView(this).apply {
            text = Lang.t("🌙\nआज आराम करें\nहाँ दबाएँ तो नक्शा और काम फिर दिखेंगे", "🌙\nRest today\nTap Yes to see the map and work again")
            gravity = android.view.Gravity.CENTER
            textSize = 14f; setLineSpacing(dp(4).toFloat(), 1f)
            setTextColor(0xFF9A8F72.toInt())
            setPadding(0, dp(40), 0, dp(40))
            visibility = View.GONE
        }
        panel.addView(restNote, panel.indexOfChild(binding.dayJobActiveBox))
    }

    private var lastCoins: Int? = null
    private var waitNote: android.widget.TextView? = null
    private var hasBooked = false

    /** "नए काम का इंतज़ार…" over the bottom of the map while free today. */
    private fun showWaitNote(show: Boolean) {
        val note = waitNote ?: android.widget.TextView(this).apply {
            text = Lang.t("नए काम का इंतज़ार हो रहा है…\nकाम आते ही घंटी बजेगी और बोलकर बताएगा", "Waiting for new work…\nThe phone rings and reads it out when work comes")
            gravity = android.view.Gravity.CENTER
            textSize = 12f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(0xFFF7D886.toInt())
            setShadowLayer(6f, 0f, 1f, 0xCC000000.toInt())
            val dp = { v: Int -> DayJobUi.dp(this@DayJobHomeActivity, v) }
            setPadding(dp(8), dp(6), dp(8), dp(8))
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xCC0B2E22.toInt(), 0x000B2E22))
            layoutParams = android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP)
            isClickable = false
            binding.dayJobMap.addView(this)
            waitNote = this
        }
        note.visibility = if (show && !hasBooked) View.VISIBLE else View.GONE
        note.bringToFront()
    }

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
        binding.dayJobAddJob.setOnClickListener {
            if (!askJobDoneFirst()) returnRefresh.launch(Intent(this, DayJobPostActivity::class.java))
        }

        setupMap()
        setMode(mode)
    }

    override fun onResume() {
        super.onResume()
        // After the shared Royal header styling, put the work side's green look back.
        binding.root.post { if (!isFinishing) applyWorkLook() }
        if (meta != null) refresh()
        loadCoins()
    }

    /** The coin chip shows what can be used now (coins held for work not done yet are left out). */
    private fun loadCoins() {
        lifecycleScope.launch {
            val result = repository.coins()
            if (result is DayJobOutcome.Ok) {
                binding.dayJobCoins.text = "🪙 ${result.data.available}"
                lastCoins = result.data.available
                if (mode == MODE_WORK) meta?.let { buildStats(it) }
            }
        }
    }

    private fun setMode(newMode: String) {
        mode = newMode
        prefs.edit().putString("mode", mode).apply()
        val work = mode == MODE_WORK
        styleToggle(binding.dayJobModeWork, work)
        styleToggle(binding.dayJobModeHire, !work)
        // Separate screens: काम ढूँढें shows only the worker side, मज़दूर चाहिए only the company side.
        binding.dayJobTitle.text = if (work) Lang.t("1 दिन का काम", "1 Day Job") else Lang.t("मज़दूर चाहिए", "Hire workers")
        // Work side: coins sit in the stats line, so "कैसे काम करता है" fits up here.
        binding.dayJobCoins.visibility = if (work) View.GONE else View.VISIBLE
        applyWorkLook()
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
        DayJobCoachTour.Step(binding.dayJobMenu, Lang.t("आपका सब कुछ यहाँ", "Everything of yours here"),
            Lang.t("प्रोफ़ाइल, आपका काम, ख़बर कहाँ से, टीम और मेरे काम: सब इसी डिब्बे में।", "Profile, your work, alerts from where, team and my jobs: all in this box."),
            Lang.t("किसी भी खाने को दबाकर बदलें या देखें।", "Tap any box to see or change it.")),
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
            buildMenu(meta)
            buildHero(meta)
            buildStats(meta)
            loadMyName()
            showTodayChoice(meta.worker.isAvailable)
            showSteps(if (!meta.worker.isAvailable) 1 else 2)
            lifecycleScope.launch {
                // Booked: step 3 (reach), started: step 4 (get paid).
                val jobs = (repository.myBookings() as? DayJobOutcome.Ok)?.data.orEmpty()
                val live = jobs.filter { j -> j.myBooking?.let { it.status == "accepted" && !it.doneByMe } == true &&
                    DayJobFormat.myTab(j.status, j.myBooking?.status) == DayJobFormat.MyTab.LIVE }
                val mine = live.mapNotNull { it.myBooking }
                when {
                    mine.any { it.started } -> showSteps(4)
                    mine.isNotEmpty() -> showSteps(3)
                }
                showActive(live)
                jobsDone = jobs.count { DayJobFormat.myTab(it.status, it.myBooking?.status) == DayJobFormat.MyTab.DONE }
                buildStats(meta)
            }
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
                    else "⚠️ " + Lang.t("${pending.size} काम का Job Done बाक़ी है। यहाँ दबाकर मज़दूरों को स्टार दें, तभी नया काम डाल पाएँगे।", "Job Done is pending for ${pending.size} jobs. Tap here to rate workers before posting new work.")
                val shown = listOfNotNull(doneNote, note).joinToString("\n\n").ifBlank { null }
                binding.dayJobCompanyNote.text = shown
                binding.dayJobCompanyNote.visibility = if (shown == null) View.GONE else View.VISIBLE
                // Job Done waiting: a solid red box that cannot be missed.
                binding.dayJobCompanyNote.apply {
                    val red = pending.isNotEmpty()
                    val pad = if (red) DayJobUi.dp(context, 14) else 0
                    background = if (red) android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = DayJobUi.dp(context, 14).toFloat(); setColor(DayJobUi.JOB_DONE_RED)
                    } else null
                    setPadding(pad, pad, pad, pad)
                    setTextColor(if (red) android.graphics.Color.WHITE else ContextCompat.getColor(context, R.color.text_secondary))
                    setTypeface(null, if (red) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                    textSize = if (red) 15f else 13f
                }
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

    private fun askJobDoneFirst(): Boolean = DayJobUi.askJobDoneFirst(this, meta?.pendingDoneCompany.orEmpty())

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
            group.addView(DayJobUi.chip(this, trade.label, meta.worker.registered && trade.key in meta.worker.trades).apply {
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
            when (val result = repository.nearby(lat, lng, isPin = currentLat == null)) {
                is DayJobOutcome.Ok -> {
                    binding.dayJobSetLocation.visibility = View.GONE
                    val from = result.data
                    center = if (from.latitude != null && from.longitude != null) LatLng(from.latitude, from.longitude) else null
                    val all = from.jobs
                    val jobs = all.filter { !it.rejectedByMe }
                    showRejected(all.filter { it.rejectedByMe })
                    // Home shows a few; "सब काम देखें" opens them all as swipe cards.
                    workerAdapter.submit(jobs.take(HOME_JOBS))
                    binding.dayJobWorkerEmpty.visibility = if (jobs.isEmpty()) View.VISIBLE else View.GONE
                    if (result.data.busy) binding.dayJobWorkerEmpty.text = Lang.t("✅ इस दिन आपका एक काम बुक है। अभी उसी पर ध्यान दें। दूसरे दिन का काम आने पर यहाँ दिखेगा।", "✅ You have a job booked that day. Focus on it; work for other days will show here.")
                    binding.dayJobSeeAll.visibility = if (jobs.isEmpty()) View.GONE else View.VISIBLE
                    binding.dayJobSeeAll.text = Lang.t("सब काम देखें (${jobs.size}) ›", "See all jobs (${jobs.size}) ›")
                    binding.dayJobMapNote.text = if (jobs.isEmpty()) "" else Lang.t("● 10 km में ${jobs.size} काम", "● ${jobs.size} jobs within 10 km")
                    showOnMap(jobs)
                    showFindArea(isYesToday())
                    flashNew(all)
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
        // The step strip is gone from this screen; "?" explains the steps.
        box.visibility = View.GONE
    }

    /** "आज काम चाहिए?": the chosen answer is gold, the other glass. Yes: moving bar + map. No: both go. */
    private fun showTodayChoice(yes: Boolean) {
        listOf(binding.dayJobYesToday to yes, binding.dayJobNoToday to !yes).forEach { (button, on) ->
            button.background = if (on) android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = DayJobUi.dp(this@DayJobHomeActivity, 8).toFloat(); setColor(android.graphics.Color.WHITE)
            } else null
            button.isSelected = on
            button.setTextColor(if (on) (if (yes) 0xFF16824F.toInt() else 0xFF454D49.toInt()) else android.graphics.Color.WHITE)
        }
        showAlertBar(yes)
        showFindArea(yes)
    }

    private fun isYesToday() = meta?.worker?.isAvailable == true

    /** Map, new work and the "said no" list show only while the worker is free today. */
    private fun showFindArea(want: Boolean) {
        // A booked worker sees only that job's steps; the map comes back once it is done or cancelled.
        val yes = want && !hasBooked
        val show = if (yes) View.VISIBLE else View.GONE
        binding.dayJobMap.visibility = show
        binding.dayJobMapNote.visibility = show
        binding.dayJobListTitle.visibility = show
        binding.dayJobWorkerList.visibility = show
        showWaitNote(yes)
        restNote?.visibility = if (yes || hasBooked) View.GONE else View.VISIBLE
        if (!yes) {
            binding.dayJobSeeAll.visibility = View.GONE
            binding.dayJobWorkerEmpty.visibility = View.GONE
            binding.dayJobRejectedBox.visibility = View.GONE
            stopRipple()
        } else map?.let { m -> center?.let { startRipple(m, it, meta?.worker?.alertRadiusKm ?: DEFAULT_ALERT_KM) } }
    }

    private var shine: android.animation.ObjectAnimator? = null
    private var blink: android.animation.ObjectAnimator? = null

    /** Yes: a bar that keeps shining with a beating green dot, "free for work today". */
    private fun showAlertBar(yes: Boolean) {
        val bar = binding.dayJobAlertBar
        shine?.cancel(); blink?.cancel()
        bar.visibility = if (hasBooked) View.GONE else View.VISIBLE
        if (!yes) {
            bar.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF5B6660.toInt(), 0xFF454D49.toInt())).apply { cornerRadius = DayJobUi.dp(this@DayJobHomeActivity, 14).toFloat() }
            binding.dayJobAlertText.alpha = 1f
            binding.dayJobAlertText.setTextColor(android.graphics.Color.WHITE)
            binding.dayJobAlertText.text = Lang.t("🌙  ड्यूटी बंद · आज कोई ख़बर नहीं", "🌙  Off duty · no alerts today")
            binding.dayJobAlertShine.visibility = View.GONE
            return
        }
        binding.dayJobAlertShine.visibility = View.VISIBLE
        bar.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = DayJobUi.dp(this@DayJobHomeActivity, 12).toFloat()
            setColor(0x29E8C672)
        }
        bar.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xFF1FA463.toInt(), 0xFF16824F.toInt())).apply { cornerRadius = DayJobUi.dp(this@DayJobHomeActivity, 14).toFloat() }
        binding.dayJobAlertText.setTextColor(android.graphics.Color.WHITE)
        binding.dayJobAlertText.text = Lang.t("🟢  ड्यूटी चालू है · काम के लिए तैयार", "🟢  On duty · ready for work")
        val glow = binding.dayJobAlertShine
        glow.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0x00FFFFFF, 0x4DFFFFFF, 0x00FFFFFF))
        bar.post {
            val w = bar.width.toFloat().takeIf { it > 0 } ?: resources.displayMetrics.widthPixels.toFloat()
            shine = android.animation.ObjectAnimator.ofFloat(glow, View.TRANSLATION_X, -DayJobUi.dp(this, 70).toFloat(), w).apply {
                duration = 2000; repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = android.view.animation.AccelerateDecelerateInterpolator(); start()
            }
            blink = android.animation.ObjectAnimator.ofFloat(binding.dayJobAlertText, View.ALPHA, 1f, 0.6f).apply {
                duration = 900; repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE; start()
            }
        }
    }

    /** One slim white line: profile, my work, alerts from, team, my jobs. */
    private fun buildMenu(meta: DayJobMeta) {
        val w = meta.worker
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        val km = w.alertRadiusKm ?: DEFAULT_ALERT_KM
        data class Cell(val icon: Int, val label: String, val warn: Boolean = false, val go: () -> Unit)
        val cells = listOf(
            Cell(R.drawable.ic_royal_user, if (w.profileReady) Lang.t("प्रोफ़ाइल", "Profile") else Lang.t("प्रोफ़ाइल ⚠", "Profile ⚠"), warn = !w.profileReady) {
                returnRefresh.launch(Intent(this, com.srijeesolution.rojgaarwaala.presentation.ui.activity.ProfileActivity::class.java)
                    .putExtra(com.srijeesolution.rojgaarwaala.presentation.ui.activity.ProfileFragment.EXTRA_SHOW_WORK_DETAILS, true))
            },
            Cell(R.drawable.ic_royal_bricks_dark, Lang.t("मेरा काम", "My work")) { openSettings() },
            Cell(R.drawable.ic_royal_pin, "$km km") { chooseAlertPlace() },
            Cell(R.drawable.ic_royal_people, Lang.t("टीम", "Team")) { startActivity(Intent(this, DayJobTeamActivity::class.java)) },
            Cell(R.drawable.ic_royal_list, Lang.t("मेरे काम", "My jobs")) { startActivity(Intent(this, DayJobMyJobsActivity::class.java)) },
        )
        val box = binding.dayJobMenu
        box.removeAllViews()
        box.orientation = LinearLayout.HORIZONTAL
        box.setPadding(dp(4), dp(6), dp(4), dp(6))
        box.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(16).toFloat(); setColor(android.graphics.Color.WHITE)
            setStroke(dp(1), 0xFFEAD9A8.toInt())
        }
        box.elevation = dp(4).toFloat()
        cells.forEach { c ->
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(2), 0, dp(2))
                addView(android.widget.ImageView(context).apply {
                    setImageResource(c.icon)
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat(); setColor(if (c.warn) 0xFFFBE7B0.toInt() else 0xFFEEF4EF.toInt())
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                })
                addView(android.widget.TextView(context).apply {
                    text = c.label; textSize = 11.5f; maxLines = 1
                    gravity = android.view.Gravity.CENTER
                    setTextColor(ContextCompat.getColor(context, if (c.warn) R.color.royal_gold_deep else R.color.text_primary))
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(0, dp(3), 0, 0)
                })
                contentDescription = c.label
                isClickable = true
                foreground = ContextCompat.getDrawable(context, android.R.drawable.list_selector_background)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { c.go() }
            })
        }
    }

    /** Booked work: the whole way from yes to Job Done + stars, step by step, on this screen. */
    /** Booked: only the header and the job's steps. Not booked: duty strip, menu, map, stats. */
    private fun bookedLook() {
        if (mode != MODE_WORK) return
        val free = if (hasBooked) View.GONE else View.VISIBLE
        binding.dayJobAlertBar.visibility = free
        binding.dayJobMenu.visibility = free
        binding.dayJobStats.visibility = free
        showFindArea(isYesToday())
    }

    private fun showActive(live: List<DayJob>) {
        val box = binding.dayJobActiveBox
        box.removeAllViews()
        box.visibility = if (live.isEmpty()) View.GONE else View.VISIBLE
        hasBooked = live.isNotEmpty()
        if (hasBooked) waitNote?.visibility = View.GONE
        bookedLook()
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        val green = ContextCompat.getColor(this, R.color.royal_green)
        val grey = 0xFFA89F88.toInt()
        val dark = ContextCompat.getColor(this, R.color.text_primary)
        live.forEach { job ->
            val b = job.myBooking ?: return@forEach
            val paidStep = b.doneByCompany || b.companyDone || b.canMarkDone
            val steps = listOf(
                Triple(Lang.t("काम पक्का", "Job booked"), Lang.t("आपने हाँ कहा, काम आपका है।", "You said yes, the job is yours."), true),
                Triple(Lang.t("घर से निकलें", "Leave home"), Lang.t("समय पर निकलें। रास्ता खोलें, लोकेशन चालू करें।", "Leave on time. Open the way, share location."), b.sharingLocation || b.arrived || b.started),
                Triple(Lang.t("पहुँचें · सुपरवाइज़र को कोड बताएँ", "Reach · tell the supervisor the code"),
                    Lang.t("पहुँचने पर यहाँ हाज़िरी का कोड आएगा।", "The attendance code shows here when you arrive."), b.started),
                Triple(Lang.t("काम चालू", "Work on"), Lang.t("काम पूरा करें। समय पूरा होने पर पैसा लें।", "Finish the work. Take your pay when time is over."), paidStep),
                Triple(Lang.t("पैसा मिला → Job Done ⭐", "Paid → Job Done ⭐"), Lang.t("पैसा मिला तो Job Done दबाएँ और स्टार दें।", "Got paid? Tap Job Done and give stars."), b.doneByMe),
            )
            val now = steps.indexOfFirst { !it.third }.let { if (it < 0) steps.size - 1 else it }
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat(); setColor(android.graphics.Color.WHITE); setStroke(dp(1), 0xFFEAD9A8.toInt())
                }
                elevation = dp(3).toFloat()
                setPadding(dp(14), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
                addView(android.widget.TextView(context).apply {
                    text = Lang.t("✓ आपका काम: ", "✓ Your job: ") + job.title + " · " + DayJobFormat.wageText(job)
                    textSize = 16f; setTextColor(green); setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                addView(android.widget.TextView(context).apply {
                    text = listOfNotNull(DayJobFormat.whenText(job.workDate, job.startTime), job.areaName ?: job.location).joinToString(" · ")
                    textSize = 12f; setTextColor(grey); setPadding(0, dp(2), 0, dp(10))
                })
                steps.forEachIndexed { i, (title, hint, done) ->
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(4), 0, dp(4))
                        addView(android.widget.TextView(context).apply {
                            text = if (done) "✓" else "${i + 1}"
                            gravity = android.view.Gravity.CENTER
                            textSize = 12f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                            setTextColor(when { done -> android.graphics.Color.WHITE; i == now -> ContextCompat.getColor(context, R.color.royal_on_gold); else -> grey })
                            background = if (i == now && !done) android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                                intArrayOf(0xFFF7D886.toInt(), 0xFFC9922B.toInt())).apply { shape = android.graphics.drawable.GradientDrawable.OVAL }
                            else android.graphics.drawable.GradientDrawable().apply {
                                shape = android.graphics.drawable.GradientDrawable.OVAL
                                setColor(if (done) green else 0xFFEFE8D6.toInt())
                            }
                            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                        })
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(10), dp(2), 0, 0)
                            addView(android.widget.TextView(context).apply {
                                text = title; textSize = if (i == now) 15f else 13f
                                setTextColor(if (i == now || done) dark else grey)
                                setTypeface(typeface, if (i == now) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                            })
                            if (i == now) {
                                val code = b.startCode
                                if (i == 2 && code != null) addView(android.widget.TextView(context).apply {
                                    text = code; textSize = 24f; letterSpacing = 0.3f
                                    setTextColor(green); setTypeface(typeface, android.graphics.Typeface.BOLD)
                                    setPadding(dp(14), dp(2), dp(14), dp(2))
                                    background = android.graphics.drawable.GradientDrawable().apply {
                                        cornerRadius = dp(10).toFloat(); setColor(0xFFFBF3DC.toInt()); setStroke(dp(1), 0xFFC9922B.toInt(), dp(4).toFloat(), dp(3).toFloat())
                                    }
                                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }
                                }) else addView(android.widget.TextView(context).apply {
                                    text = hint; textSize = 13f; setTextColor(dark)
                                })
                            }
                        })
                    })
                }
                addView(android.widget.TextView(context).apply {
                    text = when (now) {
                        1 -> Lang.t("रास्ता देखें ›", "See the way ›")
                        2 -> Lang.t("हाज़िरी का कोड देखें ›", "See attendance code ›")
                        4 -> Lang.t("Job Done करें ›", "Do Job Done ›")
                        else -> Lang.t("काम खोलें ›", "Open job ›")
                    }
                    gravity = android.view.Gravity.CENTER
                    textSize = 16f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.royal_on_gold))
                    setBackgroundResource(R.drawable.bg_royal_pill_gold)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(10) }
                    setOnClickListener { openJob(job) }
                })
            })
        }
    }

    /** Jobs the worker said no to, small and faded, under the new work. */
    private fun showRejected(jobs: List<DayJob>) {
        val box = binding.dayJobRejectedBox
        box.removeAllViews()
        box.visibility = if (jobs.isEmpty() || !isYesToday()) View.GONE else View.VISIBLE
        if (jobs.isEmpty()) return
        val dp = { v: Int -> DayJobUi.dp(this, v) }
        box.addView(android.widget.TextView(this).apply {
            text = Lang.t("आपने मना किया · ${jobs.size}", "You said no · ${jobs.size}")
            textSize = 15f; setTextColor(0xFF9A8F72.toInt())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        jobs.take(5).forEach { job ->
            box.addView(android.widget.TextView(this).apply {
                text = "${job.title} · ${DayJobFormat.wageText(job)}\n" + DayJobFormat.whenText(job.workDate, job.startTime)
                textSize = 13f; setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setBackgroundResource(R.drawable.bg_royal_tile)
                alpha = 0.55f
                setPadding(dp(14), dp(10), dp(14), dp(10))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
                setOnClickListener { openJob(job) }
            })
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
        // Setting up: nothing is picked, the worker picks. Changing work: start from what is saved.
        val chosen = (if (changeOnly) meta.worker.trades else emptyList()).toMutableSet()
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
                    if (!askJobDoneFirst()) returnRefresh.launch(DayJobPostActivity.again(this@DayJobHomeActivity, o.id, callBack = true))
                })
                addView(rebookButton(Lang.t("नए लेबर बुलाएँ", "Call new workers")) {
                    if (!askJobDoneFirst()) returnRefresh.launch(DayJobPostActivity.again(this@DayJobHomeActivity, o.id, callBack = false))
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

    private var ripple: android.animation.ValueAnimator? = null

    private fun stopRipple() { ripple?.cancel(); ripple = null }

    /** Three gold rings that keep growing from where the worker is: "looking for work". */
    private fun startRipple(googleMap: GoogleMap, me: LatLng, km: Int) {
        stopRipple()
        if (!isYesToday()) return
        val max = km * 1000.0
        val rings = (0 until 3).map {
            googleMap.addCircle(CircleOptions().center(me).radius(1.0).strokeWidth(4f).strokeColor(0x00E8B33A).fillColor(0x00E8B33A))
        }
        ripple = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3000; repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                rings.forEachIndexed { i, ring ->
                    val f = (t + i / 3f) % 1f
                    val alpha = ((1f - f) * 220).toInt().coerceIn(0, 255)
                    runCatching {
                        ring.radius = max * f
                        ring.strokeColor = (alpha shl 24) or 0xE8B33A
                        ring.fillColor = ((alpha / 7) shl 24) or 0xE8B33A
                    }
                }
            }
            start()
        }
    }

    override fun onDestroy() {
        stopRipple(); shine?.cancel(); blink?.cancel()
        super.onDestroy()
    }

    private fun showOnMap(jobs: List<DayJob>) {
        pendingMapJobs = jobs
        val googleMap = map ?: return
        stopRipple()
        googleMap.clear()
        val me = center
        if (me != null) {
            val km = meta?.worker?.alertRadiusKm ?: DEFAULT_ALERT_KM
            googleMap.addCircle(CircleOptions().center(me).radius(km * 1000.0).strokeWidth(2f)
                .strokeColor(0x66FFBB02).fillColor(0x14FFBB02))
            startRipple(googleMap, me, km)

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
