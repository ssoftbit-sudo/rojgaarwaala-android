package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.MarkerOptions
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJob
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import com.srijeesolution.rojgaarwaala.databinding.ActivityDayJobDetailBinding
import com.srijeesolution.rojgaarwaala.utils.DayJobFormat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/**
 * One job, map on top like a ride app. What the buttons do depends on who looks:
 * a worker can accept a seat, a worker who is coming can call or cancel, and the
 * company sees who is coming and can cancel or post the job again.
 */
@AndroidEntryPoint
class DayJobDetailActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_ID = "day_job_id"
        private const val EXTRA_ACCEPT = "accept"
        fun intent(context: Context, id: Int) = Intent(context, DayJobDetailActivity::class.java).putExtra(EXTRA_ID, id)

        /** Opens the job and goes straight to "हाँ" (from the flash card). */
        fun acceptIntent(context: Context, id: Int) = intent(context, id).putExtra(EXTRA_ACCEPT, true)
    }

    @Inject lateinit var repository: DayJobRepository

    private lateinit var binding: ActivityDayJobDetailBinding
    private var job: DayJob? = null
    /** Work the viewer chose as a worker; seats for other work are shown but not offered. */
    private var myTrades: List<String> = emptyList()
    private var mapReady: SupportMapFragment? = null
    /** True when the viewer leads a team, so they can take seats for it. */
    private var leadsTeam = false
    private var cancelReasons: List<String> = emptyList()
    private var companyCancelReasons: List<String> = emptyList()
    private var companyOwnCancelReasons: List<String> = emptyList()
    private var workerTerms: List<String> = emptyList()
    /** Booking to start sharing for once location is allowed. */
    private var pendingShare: Pair<Int, Int>? = null
    private val askLocation = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val share = pendingShare ?: return@registerForActivityResult
        pendingShare = null
        if (granted[android.Manifest.permission.ACCESS_FINE_LOCATION] == true) startSharing(share.first, share.second)
        else DayJobUi.toast(this, Lang.t("लोकेशन की इजाज़त नहीं मिली, इसलिए कंपनी आपको नक्शे पर नहीं देख पाएगी।", "Location permission was denied, so the company cannot see you on the map."))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDayJobDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.detailBack.setOnClickListener { finish() }
        binding.detailRoyalBack.setOnClickListener { finish() }
        val fragment = SupportMapFragment.newInstance(GoogleMapOptions().liteMode(false).mapToolbarEnabled(false))
        supportFragmentManager.beginTransaction().replace(R.id.detailMap, fragment).commitNowAllowingStateLoss()
        mapReady = fragment
        load()
        tickCountdown()
    }

    private fun load() {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        binding.detailLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            (repository.meta() as? DayJobOutcome.Ok)?.let { myTrades = it.data.worker.trades; cancelReasons = it.data.cancelReasons; companyCancelReasons = it.data.companyCancelReasons; companyOwnCancelReasons = it.data.companyOwnCancelReasons; workerTerms = it.data.workerTerms }
            (repository.team() as? DayJobOutcome.Ok)?.let { leadsTeam = it.data.role == "leader" }
            val result = repository.show(id)
            binding.detailLoading.visibility = View.GONE
            when (result) {
                is DayJobOutcome.Ok -> result.data?.let { render(it) }
                is DayJobOutcome.Fail -> { DayJobUi.toast(this@DayJobDetailActivity, result.message); finish() }
            }
        }
    }

    /** A push about any job, or every 20 seconds while a job is moving: fetch it again quietly. */
    private val changed = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) = quietReload()
    }
    private var watching: kotlinx.coroutines.Job? = null

    override fun onStart() {
        super.onStart()
        androidx.core.content.ContextCompat.registerReceiver(this, changed,
            android.content.IntentFilter(DayJobFlash.ACTION_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        if (job != null) quietReload()
        watching = lifecycleScope.launch {
            while (isActive) {
                delay(20_000)
                if (job?.status in setOf("open", "full", "closed", "in_review")) quietReload()
            }
        }
    }

    override fun onStop() {
        runCatching { unregisterReceiver(changed) }
        watching?.cancel()
        super.onStop()
    }

    /** The booking being shared when the screen was last drawn. */
    private var sharingShown = 0

    private fun quietReload() {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        lifecycleScope.launch {
            val fresh = (repository.show(id) as? DayJobOutcome.Ok)?.data ?: return@launch
            // Only redraw when something changed, so the screen does not jump. Sharing is known only to this phone.
            if (fresh != job || sharingShown != com.srijeesolution.rojgaarwaala.utils.DayJobTrackingService.activeBooking) render(fresh)
        }
    }

    private fun tickCountdown() {
        lifecycleScope.launch {
            var tick = 0
            while (isActive) {
                updateHoldTimer()
                if (tick++ % 30 == 0) {
                    job?.let { binding.detailCloses.text = if (it.isAccepting) DayJobFormat.closesInText(it.acceptClosesAt) else DayJobFormat.statusText(it.status) }
                }
                delay(1_000)
            }
        }
    }

    private fun render(job: DayJob) {
        this.job = job
        sharingShown = com.srijeesolution.rojgaarwaala.utils.DayJobTrackingService.activeBooking
        setResult(RESULT_OK)
        val isOwner = job.bookings != null
        val booked = job.myBooking?.status == "accepted"

        binding.detailTitle.text = job.title
        binding.detailCompany.text = listOfNotNull(
            job.company.name,
            DayJobUi.ratingText(job.company.ratingAvg, job.company.ratingCount).ifBlank { null },
            job.company.paidRate?.let { Lang.t("$it% मज़दूरों को समय पर पैसा मिला", "$it% of workers were paid on time") },
        ).joinToString(" · ")
        binding.detailWage.text = DayJobFormat.wageText(job)
        binding.detailWhen.text = Lang.t("${DayJobFormat.whenText(job.workDate, job.startTime)} · ${job.hours} घंटे", "${DayJobFormat.whenText(job.workDate, job.startTime)} · ${job.hours} hours")
        binding.detailPlace.text = listOfNotNull(job.place.ifBlank { null }, job.district).joinToString(" · ")
        binding.detailDistance.text = if (isOwner) "" else DayJobFormat.distanceText(job.distanceKm)
        binding.detailCloses.text = if (job.isAccepting) DayJobFormat.closesInText(job.acceptClosesAt) else DayJobFormat.statusText(job.status)
        DayJobUi.styleStatus(binding.detailStatus, job.status)
        binding.detailStatus.text = if (isOwner) "${DayJobFormat.statusText(job.status)} · ${DayJobFormat.comingText(job)}" else DayJobFormat.statusText(job.status)
        binding.detailDescription.text = job.description.orEmpty()
        binding.detailDescription.visibility = if (job.description.isNullOrBlank()) View.GONE else View.VISIBLE

        renderJobCard(job, isOwner)
        renderSlots(job)
        // Booked worker: the ticket below says it all, so the long facts and seats hide.
        val ticketMode = !isOwner && job.myBooking?.status == "accepted" && job.myBooking?.onHold != true
        val hide = if (ticketMode) View.GONE else View.VISIBLE
        listOf(binding.detailMapFrame, binding.detailTopRow, binding.detailTitle, binding.detailCompany, binding.detailStatus,
            binding.detailSlotsLabel, binding.detailSlots).forEach { it.visibility = hide }
        if (ticketMode) {
            binding.detailFactsCard.visibility = View.GONE
            binding.detailListen.visibility = View.GONE
            binding.detailPhotosScroll.visibility = View.GONE
            binding.detailDescription.visibility = View.GONE
        }
        binding.detailRoyalHeader.visibility = if (ticketMode) View.VISIBLE else View.GONE
        (binding.detailSheet.layoutParams as android.view.ViewGroup.MarginLayoutParams).topMargin = if (ticketMode) 0 else DayJobUi.dp(this, -20)
        binding.detailSheet.setBackgroundResource(if (ticketMode) android.R.color.transparent else R.drawable.bg_day_job_card)
        if (ticketMode) job.myBooking?.let { b ->
            val (title, sub) = when {
                b.canMarkDone || b.doneByMe -> Lang.t("काम पूरा हुआ", "Work finished") to Lang.t("आख़िरी कदम", "Last step")
                b.started -> Lang.t("काम चालू है ✓", "Work running ✓") to Lang.t("हाज़िरी लग गई", "Attendance marked")
                b.startCode != null -> Lang.t("काम की जगह पहुँचे ✓", "Reached the work place ✓") to Lang.t("सुपरवाइज़र को यह कोड बताएँ", "Tell this code to the supervisor")
                else -> Lang.t("काम पक्का ✓", "Job confirmed ✓") to DayJobFormat.whenText(job.workDate, job.startTime)
            }
            binding.detailRoyalTitle.text = title
            binding.detailRoyalSub.text = sub
        }
        renderPhotos(job)
        renderMap(job)
        binding.detailActions.removeAllViews()
        holdTimer = null
        when {
            isOwner -> renderOwner(job)
            booked -> renderBooked(job)
            else -> renderWorker(job)
        }
    }

    /** A worker sees one big card with every fact, and can have it read out. */
    private fun renderJobCard(job: DayJob, isOwner: Boolean) {
        val facts = DayJobFormat.jobCardFacts(job)
        binding.detailFactsCard.visibility = if (isOwner) View.GONE else View.VISIBLE
        binding.detailListen.visibility = binding.detailFactsCard.visibility
        listOf(binding.detailWage, binding.detailWhen, binding.detailPlace).forEach {
            it.visibility = if (isOwner) View.VISIBLE else View.GONE
        }
        if (isOwner) return
        binding.detailFactsCard.text = DayJobUi.factsText(facts)
        com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.bindPlayPause(this, binding.detailListen) { DayJobFormat.spokenCard(job, facts) }
    }

    private fun renderSlots(job: DayJob) {
        val box = binding.detailSlots
        box.removeAllViews()
        job.slots.forEach { slot ->
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, DayJobUi.dp(context, 4), 0, DayJobUi.dp(context, 4))
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = slot.label
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 15f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(context).apply {
                    text = if (slot.left == 0) "${slot.needed} · ✓ Booked" else Lang.t("${slot.filled}/${slot.needed} · ${slot.left} खाली", "${slot.filled}/${slot.needed} · ${slot.left} open")
                    setTextColor(ContextCompat.getColor(context, if (slot.left == 0) R.color.day_job_green else R.color.search_hint))
                    textSize = 14f
                })
                // Booking has closed with seats of this work still empty: post just those again.
                if (job.bookings != null && !job.isAccepting && slot.left > 0 && job.status in setOf("closed", "expired")) {
                    addView(TextView(context).apply {
                        text = "ReBooking"
                        textSize = 14f
                        setTextColor(ContextCompat.getColor(context, R.color.black))
                        setBackgroundResource(R.drawable.bg_brand_button)
                        val pad = DayJobUi.dp(context, 10)
                        setPadding(pad, pad / 2, pad, pad / 2)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                            .apply { marginStart = DayJobUi.dp(context, 8) }
                        setOnClickListener { startActivity(DayJobPostActivity.emptySeats(context, job.id, slot.trade, slot.left)) }
                    })
                }
            })
        }
    }

    private fun renderPhotos(job: DayJob) {
        binding.detailPhotosScroll.visibility = if (job.photos.isEmpty()) View.GONE else View.VISIBLE
        val box = binding.detailPhotos
        box.removeAllViews()
        val size = DayJobUi.dp(this, 90)
        job.photos.forEach { url ->
            box.addView(ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(size * 4 / 3, size).apply { marginEnd = DayJobUi.dp(context, 8) }
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                setBackgroundResource(R.drawable.bg_day_job_card)
                Glide.with(this).load(url).into(this)
                setOnClickListener { DayJobUi.showPhoto(context, url) }
            })
        }
    }

    override fun onPause() {
        super.onPause()
        com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.stop()
    }

    private fun renderMap(job: DayJob) {
        mapReady?.getMapAsync { map ->
            runCatching { map.setMapStyle(MapStyleOptions.loadRawResourceStyle(this, R.raw.map_style_dark)) }
            map.clear()
            val point = LatLng(job.latitude, job.longitude)
            map.addMarker(MarkerOptions().position(point).title(job.place.ifBlank { job.title })
                .anchor(0.5f, 0.5f)
                .icon(DayJobPins.mapPin(this, ContextCompat.getColor(this, R.color.brand_color_yellow), R.drawable.ic_day_job_site, 44)))
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(point, 14f))
            map.uiSettings.isMapToolbarEnabled = false
        }
    }

    // ------------------------------------------------------------ buttons

    private fun button(text: String, style: Int, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = 16f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, DayJobUi.dp(context, 50)).apply {
            bottomMargin = DayJobUi.dp(context, 10)
        }
        when (style) {
            0 -> { setBackgroundResource(R.drawable.bg_royal_pill_gold); setTextColor(ContextCompat.getColor(context, R.color.royal_on_gold)) }
            1 -> { setBackgroundResource(R.drawable.bg_royal_tile); setTextColor(ContextCompat.getColor(context, R.color.royal_green)) }
            else -> { setBackgroundResource(R.drawable.bg_royal_button_green); setTextColor(android.graphics.Color.WHITE) }
        }
        setOnClickListener { onClick() }
    }

    private fun renderWorker(job: DayJob) {
        val actions = binding.detailActions
        holdTimer = null
        job.teamTurn?.let { turn ->
            renderTeamTurn(job, turn)
            return
        }
        job.canTakeFrom?.let { from ->
            actions.addView(note(Lang.t("यह काम ${DayJobFormat.dayText(from)} ${DayJobFormat.clockText(from)} से ले सकेंगे। 20 rating के बाद 3 दिन आगे तक का काम ले सकते हैं।", "You can take this job from ${DayJobFormat.dayText(from)} ${DayJobFormat.clockText(from)}. After 20 ratings you can take work up to 3 days ahead."), R.color.brand_color_yellow))
            if (!job.rejectedByMe) actions.addView(button(Lang.t("✗  नहीं, यह काम नहीं", "✗  No, not this job"), 1) { act { repository.reject(job.id) } })
            actions.addView(button(Lang.t("🧭  रास्ता देखें", "🧭  Directions"), 1) { DayJobUi.directions(this, job) })
            return
        }
        if (job.reservedForMe) {
            actions.addView(note(Lang.t("${job.company.name} ने आपको फिर बुलाया है। यह काम ${DayJobFormat.clockText(job.reservedUntil)} तक सिर्फ़ आपके लिए है।", "${job.company.name} called you again. This job is only for you until ${DayJobFormat.clockText(job.reservedUntil)}."), R.color.day_job_green))
        } else if (job.rejectedByMe && job.isAccepting) {
            actions.addView(note(Lang.t("आपने इस काम को मना किया था। जगह खाली है तो अब भी ले सकते हैं।", "You declined this job. If a place is open you can still take it.")))
        }
        if (!job.isAccepting) {
            actions.addView(note(Lang.t("इस काम के लिए अब मज़दूर नहीं लिए जा रहे।", "This job is no longer taking workers.")))
        } else {
            if (job.workerCoinCost > 0) actions.addView(coinNote(Lang.t(
                "🪙 ${job.workerCoinCost} coin लगेगा · काम पूरा होने पर ही कटेगा",
                "🪙 ${job.workerCoinCost} coin · cut only when the work is done",
            )))
            job.slots.filter { it.left > 0 }.forEach { slot ->
                if (slot.trade in myTrades) {
                    actions.addView(button("", 0) { confirmAccept(job, slot.trade, slot.label) }.apply {
                        // The trade stands out, so with 2-3 kinds of work on one job nobody picks the wrong one.
                        val label = " ${slot.label} "
                        text = android.text.SpannableStringBuilder(Lang.t("✓  हाँ, ", "✓  Yes, ")).apply {
                            val from = length
                            append(label)
                            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), from, length, 0)
                            setSpan(android.text.style.RelativeSizeSpan(1.2f), from, length, 0)
                            append(Lang.t(" बनकर आऊँगा", " — I will come"))
                            if (job.slots.mapNotNull { it.wagePerDay }.distinct().size > 1) slot.wagePerDay?.let { append(" · ₹$it") }
                        }
                    })
                } else {
                    actions.addView(note(Lang.t("${slot.label}: यह जगह लेने के लिए 'काम ढूँढें' में 'बदलें' से इसे अपने काम में जोड़ें।", "${slot.label}: to take this place, add it to your work via 'Change' in 'Find work'.")))
                }
            }
            if (intent.getBooleanExtra(EXTRA_ACCEPT, false)) {
                intent.removeExtra(EXTRA_ACCEPT)
                job.slots.filter { it.left > 0 && it.trade in myTrades }.let { open ->
                    when {
                        open.size == 1 -> confirmAccept(job, open[0].trade, open[0].label)
                        leadsTeam && open.isNotEmpty() -> Unit
                        open.size > 1 -> DayJobUi.toast(this, Lang.t("आप किस काम के लिए आएँगे? नीचे चुनें।", "Which work will you come for? Choose below."))
                    }
                }
            }
            if (job.slots.none { it.left > 0 }) actions.addView(note(Lang.t("सारी जगह भर गई हैं।", "All places are filled.")))
            else if (leadsTeam) actions.addView(button(Lang.t("👥  टीम के साथ हाँ करें", "👥  Say yes with team"), 2) { pickTeam(job) })
            if (!job.rejectedByMe) actions.addView(button(Lang.t("✗  नहीं, यह काम नहीं", "✗  No, not this job"), 1) { act { repository.reject(job.id) } })
        }
        actions.addView(button(Lang.t("🧭  रास्ता देखें", "🧭  Directions"), 1) { DayJobUi.directions(this, job) })
    }

    private fun renderBooked(job: DayJob) {
        val actions = binding.detailActions
        val trade = job.slots.firstOrNull { it.trade == job.myBooking?.trade }?.label ?: ""
        val booking = job.myBooking!!
        postStars = null
        if (booking.onHold) {
            renderHold(job, booking)
            return
        }
        holdTimer = null
        booking.coinText?.let { actions.addView(coinNote("🪙 $it", warn = booking.coinStatus == "auto_tonight")) }
        when (booking.otStatus) {
            "asked" -> {
                actions.addView(note(Lang.t("कंपनी पूछ रही है: ${otHoursText(booking.otHours)} और रुक सकते हैं? ₹${booking.otAmount ?: 0} extra मिलेंगे।", "The company asks: can you stay ${otHoursText(booking.otHours)} more? You get ₹${booking.otAmount ?: 0} extra."), R.color.brand_color_yellow))
                actions.addView(button(Lang.t("✓  हाँ, रुकूँगा", "✓  Yes, I will stay"), 2) { act { repository.answerOvertime(booking.id, true) } })
                actions.addView(button(Lang.t("✗  नहीं रुक सकता", "✗  Cannot stay"), 1) { act { repository.answerOvertime(booking.id, false) } })
            }
            "accepted" -> actions.addView(note("✓ OT: ${otHoursText(booking.otHours)} · ₹${booking.otAmount ?: 0} extra", R.color.day_job_green))
            "requested" -> actions.addView(note(Lang.t("आपने ${otHoursText(booking.otHours)} OT (₹${booking.otAmount ?: 0}) के लिए पूछा है। कंपनी के जवाब का इंतज़ार।", "You asked for ${otHoursText(booking.otHours)} OT (₹${booking.otAmount ?: 0}). Waiting for the company."), R.color.brand_color_yellow))
            "declined" -> actions.addView(note(Lang.t("कंपनी को अभी OT नहीं चाहिए।", "The company does not need OT now.")))
        }
        if (booking.canRequestOvertime) {
            actions.addView(button(Lang.t("⏱  काम बाक़ी है? OT के लिए पूछें", "⏱  Work left? Ask for OT"), 1) {
                val choices = listOf(1.0, 1.5, 2.0, 3.0, 4.0)
                DayJobUi.pickOne(this, Lang.t("कितने घंटे और रुक सकते हैं?", "How many more hours can you stay?"), choices.map { "${otHoursText(it)} · ₹${(booking.hourlyRate * it).toInt()} extra" }) { i ->
                    act { repository.requestOvertime(booking.id, choices[i]) }
                }
            })
        }
        when {
            booking.doneByMe -> actions.addView(note(
                (if (booking.paidAnswer == "no") Lang.t("आपने बताया कि पूरा पैसा नहीं मिला। हमारी टीम कंपनी से बात करेगी।", "You said you were not paid in full. Our team will talk to the company.")
                else "✓ Job Done" + (booking.myRating?.let { Lang.t(" · आपने कंपनी को $it ★ दिए", " · you gave the company $it ★") } ?: "")) +
                    (booking.companyRating?.let { Lang.t("\nकंपनी ने आपको $it ★ दिए।", "\nThe company gave you $it ★.") } ?: ""),
                R.color.day_job_green,
            ))
            booking.canMarkDone -> {
                val card = greenCard()
                card.addView(whiteLine(Lang.t("पूरा पैसा मिला?", "Paid in full?"), 22f))
                card.addView(whiteLine("₹${job.wagePerDay} · ${job.company.name}", 14f, bold = false))
                val answers = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                card.addView(answers)
                var stars = 0
                val starRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
                fun drawStars() {
                    starRow.removeAllViews()
                    (1..5).forEach { n ->
                        starRow.addView(TextView(this).apply {
                            text = if (n <= stars) "★" else "☆"
                            textSize = 34f
                            setTextColor(ContextCompat.getColor(context, R.color.royal_gold_deep))
                            setPadding(DayJobUi.dp(context, 6), 0, DayJobUi.dp(context, 6), 0)
                            contentDescription = "$n"
                            setOnClickListener { stars = n; drawStars() }
                        })
                    }
                }
                drawStars()
                answers.addView(choice(Lang.t("✅ हाँ, मिला", "✅ Yes, paid"), gold = true) {
                    if (stars == 0) DayJobUi.askStars(this, "Job Done", Lang.t("${job.company.name} कैसी थी?", "How was ${job.company.name}?")) { s -> act { repository.workerDone(booking.id, true, s) } }
                    else act { repository.workerDone(booking.id, true, stars) }
                })
                postStars = greenCard().apply {
                    addView(whiteLine(Lang.t("कंपनी कैसी थी?", "How was the company?"), 16f).apply { gravity = Gravity.CENTER })
                    addView(starRow)
                }
                actions.addView(card)
                postStars?.let { actions.addView(it) }
                actions.addView(note(Lang.t("Job Done ✓ के बाद आप अगला काम ले सकते हैं। अच्छी रेटिंग से काम पहले मिलता है।", "After Job Done ✓ you can take the next job. Good ratings get work first."), R.color.royal_green))
                answers.addView(choice(Lang.t("नहीं मिला", "Not paid"), gold = false) {
                    AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
                        .setTitle(Lang.t("पूरा पैसा नहीं मिला?", "Not paid in full?"))
                        .setMessage(Lang.t("हमारी टीम कंपनी से बात करेगी। आप नया काम ले सकेंगे।", "Our team will talk to the company. You can take new work."))
                        .setPositiveButton(Lang.t("हाँ, नहीं मिला", "Yes, not paid")) { _, _ -> act { repository.workerDone(booking.id, false, null) } }
                        .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
                        .show()
                })
            }
            booking.bookedByLeader && job.isAccepting && !booking.confirmAsked -> actions.addView(note(
                "${booking.leaderName ?: "आपके लीडर"} ने आपकी जगह पक्की की। आप $trade बनकर जा रहे हैं। न जा सकें तो कंपनी को Call करें।",
                R.color.day_job_green,
            ))
            booking.confirmAsked && !booking.confirmed && job.isAccepting -> {
                actions.addView(note(Lang.t("क्या आप इस काम पर आ रहे हैं?", "Are you coming to this job?"), R.color.text_primary))
                actions.addView(button(Lang.t("हाँ, मैं आ रहा हूँ", "Yes, I am coming"), 2) { act { repository.confirm(booking.id, true) } })
                actions.addView(button(Lang.t("नहीं आ पाऊँगा, कंपनी को बताएँ", "Cannot come, tell the company"), 1) { act { repository.confirm(booking.id, false) } })
            }
            booking.started -> Unit
            booking.startCode == null -> actions.addView(ticket(job, trade, booking.confirmed))
            else -> Unit
        }
        // On site: the worker tells this code to the supervisor, who types it to start the work.
        if (booking.started && !booking.canMarkDone) {
            actions.addView(note(Lang.t("✅ काम शुरू हो गया। आपकी हाज़िरी लग गई।", "✅ Work started. Your attendance is marked."), R.color.day_job_green).apply { textSize = 18f })
            if (!booking.doneByCompany) actions.addView(workTimeline(booking.startedAt, booking.workEndsAt))
            booking.doneCode?.let { code ->
                actions.addView(codeBox(Lang.t("काम पूरा कोड", "Work done code"), code, Lang.t("यह कोड सुपरवाइज़र को बताएँ। वह डालेगा तो काम पूरा होगा।", "Tell this code to the supervisor. Work is complete when they enter it.")))
                actions.addView(button(Lang.t("🔊  कोड सुनें", "🔊  Hear code"), 1) {
                    com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.speak(this,
                        "आपका काम पूरा कोड है: ${code.toCharArray().joinToString(", ")}। यह कोड सुपरवाइज़र को बताएँ।", always = true)
                })
            }
        } else booking.startCode?.let { code ->
            actions.addView(codeBox(Lang.t("काम शुरू कोड", "Work start code"), code, Lang.t("आप साइट पर पहुँच गए। यह कोड सुपरवाइज़र को बताएँ। वह डालेगा तो हाज़िरी लगेगी।", "You reached the site. Tell this code to the supervisor; attendance is marked when they enter it.")))
            actions.addView(button(Lang.t("🔊  कोड सुनें", "🔊  Hear code"), 1) {
                com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.speak(this,
                    "आपका काम शुरू कोड है: ${code.toCharArray().joinToString(", ")}। यह कोड सुपरवाइज़र को बताएँ।", always = true)
            })
            actions.addView(greenCard().apply {
                addView(goldLine(Lang.t("इसके बाद", "After this")))
                addView(whiteLine(Lang.t("सुपरवाइज़र कोड डालेगा → आपकी हाज़िरी लग जाएगी। काम ख़त्म होने पर यहीं काम पूरा कोड दिखेगा।", "The supervisor enters the code → your attendance is marked. The work-done code shows here when work ends."), 14f, bold = false))
            })
        }
        // On the way: nothing is shared until the worker taps this.
        val sharingHere = com.srijeesolution.rojgaarwaala.utils.DayJobTrackingService.activeBooking == booking.id
        when {
            booking.arrived -> actions.addView(note(Lang.t("✓ आप काम की जगह पहुँच गए।", "✓ You reached the work place."), R.color.day_job_green))
            // Google Play needs a way to stop: this ends only the sharing, never the booking.
            sharingHere -> {
                actions.addView(note(Lang.t("● कंपनी आपको नक्शे पर देख रही है। पहुँचते ही अपने-आप बंद हो जाएगा।", "● The company can see you on the map. It stops on its own when you arrive."), R.color.day_job_green))
                actions.addView(button(Lang.t("लोकेशन बंद करें", "Stop sharing location"), 1) {
                    com.srijeesolution.rojgaarwaala.utils.DayJobTrackingService.stop(this)
                    DayJobUi.toast(this, Lang.t("लोकेशन बंद हो गई। आपका काम बुक है।", "Location sharing stopped. Your job is still booked."))
                })
            }
            booking.canShareLocation -> {
                actions.addView(button(Lang.t("🛵  घर से निकल पड़ा", "🛵  Left home"), 0) { askToShare(booking.id, job.id) })
                actions.addView(note(Lang.t("दबाने पर कंपनी देख पाएगी कि आप आ रहे हैं", "The company will see you are coming")).apply { gravity = Gravity.CENTER })
            }
        }
        if (booking.started || booking.startCode != null || booking.doneByMe) {
            actions.addView(button(Lang.t("📞  कंपनी को Call करें", "📞  Call company"), 1) { DayJobUi.call(this, job.company.phone) })
        }
    }

    private fun codeBox(title: String, code: String, hint: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.bg_royal_tile)
        setPadding(DayJobUi.dp(context, 16), DayJobUi.dp(context, 14), DayJobUi.dp(context, 16), DayJobUi.dp(context, 14))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = DayJobUi.dp(context, 10) }
        addView(note(title, R.color.search_hint).apply { gravity = Gravity.CENTER; textSize = 14f })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            code.forEach { digit ->
                addView(TextView(context).apply {
                    text = digit.toString()
                    textSize = 36f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.royal_green))
                    setBackgroundResource(R.drawable.bg_royal_icon_soft)
                    layoutParams = LinearLayout.LayoutParams(DayJobUi.dp(context, 60), DayJobUi.dp(context, 72)).apply { marginStart = DayJobUi.dp(context, 5); marginEnd = DayJobUi.dp(context, 5) }
                })
            }
        })
        addView(note(hint, R.color.text_primary).apply { gravity = Gravity.CENTER; setPadding(0, DayJobUi.dp(context, 12), 0, 0) })
    }

    /** Booked, not started: a green ticket with when, where and the three steps left. */
    private fun ticket(job: DayJob, trade: String, confirmed: Boolean) = greenCard().apply {
        addView(whiteLine(job.title, 22f))
        addView(factRow(R.drawable.ic_royal_rupee, Lang.t("मज़दूरी", "Wage"), "₹${job.wagePerDay}" + (trade.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")))
        addView(factRow(R.drawable.ic_royal_clock, Lang.t("कब", "When"), DayJobFormat.whenText(job.workDate, job.startTime)))
        addView(factRow(R.drawable.ic_royal_pin, Lang.t("कहाँ", "Where"), job.place.ifBlank { "—" }))
        addView(factRow(R.drawable.ic_royal_user, Lang.t("कंपनी", "Company"), job.company.name))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, DayJobUi.dp(context, 12), 0, 0)
            listOf(Lang.t("🧭  रास्ता", "🧭  Directions") to { DayJobUi.directions(this@DayJobDetailActivity, job) },
                Lang.t("📞  Call", "📞  Call") to { DayJobUi.call(this@DayJobDetailActivity, job.company.phone) }).forEachIndexed { i, (label, go) ->
                addView(TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    textSize = 15f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.royal_green))
                    setBackgroundResource(R.drawable.bg_royal_pill_soft)
                    layoutParams = LinearLayout.LayoutParams(0, DayJobUi.dp(context, 46), 1f).apply { if (i == 0) marginEnd = DayJobUi.dp(context, 8) }
                    setOnClickListener { go() }
                })
            }
        })
        addView(TextView(context).apply {
            text = Lang.t("① घर से निकलें  ·  ② पहुँचकर कोड बताएँ  ·  ③ पैसा लें, Job Done", "① Leave home  ·  ② Tell the code on site  ·  ③ Get paid, Job Done")
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.royal_on_gold))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_royal_pill_gold)
            setPadding(DayJobUi.dp(context, 12), DayJobUi.dp(context, 8), DayJobUi.dp(context, 12), DayJobUi.dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = DayJobUi.dp(context, 12) }
        })
        addView(TextView(context).apply {
            text = Lang.t("⏰ याद रहे: काम से पहले फ़ोन याद दिलाएगा। कुछ बदले तो कंपनी को Call करें।", "⏰ Remember: the phone reminds you before work. Call the company if anything changes.")
            textSize = 13f
            setTextColor(0xFF6B4A00.toInt())
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = DayJobUi.dp(context, 12).toFloat(); setColor(0xFFFFF6DF.toInt()) }
            setPadding(DayJobUi.dp(context, 12), DayJobUi.dp(context, 10), DayJobUi.dp(context, 12), DayJobUi.dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = DayJobUi.dp(context, 12) }
        })
    }

    private fun factRow(icon: Int, label: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, DayJobUi.dp(context, 10), 0, 0)
        addView(android.widget.ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(ContextCompat.getColor(context, R.color.royal_green))
            setBackgroundResource(R.drawable.bg_royal_icon_soft)
            val p = DayJobUi.dp(context, 9); setPadding(p, p, p, p)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(DayJobUi.dp(context, 40), DayJobUi.dp(context, 40)).apply { marginEnd = DayJobUi.dp(context, 12) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(whiteLine(label, 12f, bold = false).apply { setPadding(0, 0, 0, 0) })
            addView(whiteLine(value, 16f).apply { setPadding(0, 0, 0, 0) })
        })
    }

    private var postStars: LinearLayout? = null

    private fun greenCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_royal_tile)
        val p = DayJobUi.dp(context, 18)
        setPadding(p, p, p, DayJobUi.dp(context, 12))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = DayJobUi.dp(context, 12) }
    }

    private fun goldLine(text: String) = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(ContextCompat.getColor(context, R.color.royal_green))
    }

    private fun whiteLine(text: String, size: Float, bold: Boolean = true) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(ContextCompat.getColor(context, if (bold) R.color.text_primary else R.color.search_hint))
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setLineSpacing(DayJobUi.dp(context, 3).toFloat(), 1f)
        setPadding(0, DayJobUi.dp(context, 6), 0, 0)
    }

    /** Big answer button on a green card: gold for yes, glass for the other. */
    private fun choice(text: String, gold: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = if (gold) 17f else 15f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setBackgroundResource(if (gold) R.drawable.bg_royal_pill_gold else R.drawable.bg_royal_pill_soft)
        setTextColor(ContextCompat.getColor(context, if (gold) R.color.royal_on_gold else R.color.royal_red))
        // Two answers side by side, the gold one a little wider.
        layoutParams = LinearLayout.LayoutParams(0, DayJobUi.dp(context, 54), if (gold) 1.3f else 1f).apply {
            topMargin = DayJobUi.dp(context, 12)
            if (gold) marginEnd = DayJobUi.dp(context, 8)
        }
        setOnClickListener { onClick() }
    }

    /** Work running: start time, end time, how far along, with a hammer that keeps working. */
    private fun workTimeline(startedAt: String?, endsAt: String?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.bg_day_job_card)
        setPadding(DayJobUi.dp(context, 14), DayJobUi.dp(context, 12), DayJobUi.dp(context, 14), DayJobUi.dp(context, 12))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = DayJobUi.dp(context, 10) }
        val start = runCatching { java.time.OffsetDateTime.parse(startedAt) }.getOrNull()
        val end = runCatching { java.time.OffsetDateTime.parse(endsAt) }.getOrNull()
        val now = java.time.OffsetDateTime.now()
        val running = end != null && now.isBefore(end)
        addView(TextView(context).apply {
            text = "🔨"
            textSize = 34f
            gravity = Gravity.CENTER
            if (running) android.animation.ObjectAnimator.ofFloat(this, View.ROTATION, -25f, 25f).apply {
                duration = 500
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
                start()
            }
        })
        addView(note(if (running) Lang.t("काम चल रहा है", "Work in progress") else Lang.t("काम का समय पूरा हुआ", "Work time is over"), R.color.text_primary).apply { gravity = Gravity.CENTER; textSize = 16f })
        addView(android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            if (start != null && end != null) {
                val total = java.time.Duration.between(start, end).toMinutes().coerceAtLeast(1)
                progress = (java.time.Duration.between(start, now).toMinutes() * 100 / total).toInt().coerceIn(0, 100)
            }
            progressTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, R.color.brand_color_yellow))
        })
        if (start != null && end != null) addView(note("${DayJobFormat.clockText(startedAt!!)}  →  ${DayJobFormat.clockText(endsAt!!)}", R.color.text_primary).apply { gravity = Gravity.CENTER })
    }

    private fun renderOwner(job: DayJob) {
        val actions = binding.detailActions
        if (job.status == "in_review") {
            actions.addView(note(Lang.t("कंपनी की जाँच पूरी होते ही यह काम सबको दिखेगा।", "Everyone will see this job once the company check is done.")))
        } else if (job.teamsTurnNow) {
            actions.addView(note(Lang.t("अभी पास की टीमों से एक-एक करके पूछ रहे हैं। बची जगह के लिए फिर सबको ख़बर जाएगी।", "Asking nearby teams one by one. Everyone will be alerted for the places left."), R.color.brand_color_yellow))
        } else if (job.reservedUntil != null) {
            actions.addView(note(Lang.t("यह काम ${DayJobFormat.clockText(job.reservedUntil)} तक सिर्फ़ उसी मज़दूर के लिए रखा है जिसे आपने फिर बुलाया। उसके बाद सबको ख़बर जाएगी।", "Until ${DayJobFormat.clockText(job.reservedUntil)} this job is held for the worker you called again. Then everyone is alerted."), R.color.day_job_green))
        } else if (job.notifiedCount > 0) {
            actions.addView(note("${job.radiusKm} km के ${job.notifiedCount} ${if (job.notifiedCount == 1) "मज़दूर" else "मज़दूरों"} को ख़बर भेजी गई।"))
        }
        if (job.canTrack && job.filledTotal > 0) {
            actions.addView(button(Lang.t("🗺  नक्शे पर देखें, कौन कहाँ है", "🗺  See who is where on the map"), 2) { startActivity(DayJobTrackActivity.intent(this, job.id)) })
        }
        if (job.canAskOvertime && job.bookings.orEmpty().any { it.started && !it.companyDone }) {
            actions.addView(button(Lang.t("⏱  OT माँगें (ज़्यादा देर रुकें)", "⏱  Ask for OT (stay longer)"), 0) { askOvertime(job) })
        }
        // Coins: what this job still holds, and a warning for work nobody marked done.
        val autoCut = job.bookings.orEmpty().filter { it.coinStatus == "auto_tonight" }
        if (autoCut.isNotEmpty()) {
            autoCut.first().coinText?.let { actions.addView(coinNote("🪙 " + (if (autoCut.size > 1) Lang.t("${autoCut.size} मज़दूर: ", "${autoCut.size} workers: ") else "") + it, warn = true)) }
        } else if (job.coinsHeld > 0) {
            actions.addView(coinNote(Lang.t("🪙 ${job.coinsHeld} coin रुके हैं · काम पूरा होने पर ही कटेंगे", "🪙 ${job.coinsHeld} coins held · cut only when the work is done")))
        }
        val waitingDone = job.bookings.orEmpty().filter { it.canPlainDone }
        if (waitingDone.isNotEmpty()) {
            actions.addView(note(Lang.t("काम पूरा हुआ? मज़दूरों को स्टार देकर Job Done दबाएँ। तभी नया काम डाल पाएँगे।", "Work finished? Rate workers and tap Job Done. Then you can post new work."), R.color.text_primary))
            if (waitingDone.size > 1) actions.addView(button(Lang.t("✅  सबका Job Done (${waitingDone.size})", "✅  Job Done for all (${waitingDone.size})"), 2) {
                DayJobUi.askStars(this, Lang.t("सबका Job Done", "Job Done for all"), Lang.t("सभी ${waitingDone.size} मज़दूरों को कितने स्टार देंगे? किसी को अलग देना हो तो नीचे उसके नाम पर Job Done दबाएँ।", "How many stars for all ${waitingDone.size} workers? To rate someone differently, tap Job Done on their name below.")) { stars ->
                    act(then = { afterDone(Lang.t("सबका", "All")) }) { repository.companyDoneAll(job.id, stars) }
                }
            })
        }
        // Someone is coming: another post would only double the booking.
        val stillComing = job.bookings.orEmpty().any { it.status == "accepted" && !it.companyDone }
        if (!stillComing && job.reservedUntil == null) {
            val callBack = job.bookings.orEmpty().filter { it.canRebook }
            if (callBack.isNotEmpty()) actions.addView(button(Lang.t("🔁  कल वाले लेबर बुलाएँ (${callBack.size})", "🔁  Call yesterday's workers (${callBack.size})"), 2) { askRebookAll(callBack) })
            actions.addView(button(if (callBack.isEmpty()) Lang.t("🔁  दोबारा बुक करें", "🔁  Book again") else Lang.t("➕  नए लेबर बुलाएँ", "➕  Call new workers"), 0) { askRepost(job) })
        }
        if (job.canCancel ?: (job.status in listOf("in_review", "open", "full", "closed"))) {
            actions.addView(button(Lang.t("🚫  काम रद्द करें", "🚫  Cancel job"), 1) {
                AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
                    .setTitle(Lang.t("यह काम रद्द करें?", "Cancel this job?"))
                    .setMessage(Lang.t("जिसने भी हाँ कहा है, सबको ख़बर जाएगी।", "Everyone who said yes will be told."))
                    .setPositiveButton(Lang.t("काम रद्द करें", "Cancel job")) { _, _ -> act { repository.cancelJob(job.id) } }
                    .setNegativeButton(Lang.t("नहीं", "No"), null)
                    .show()
            })
        }

        val list = binding.detailWorkers
        list.removeAllViews()
        val coming = job.bookings.orEmpty().filter { it.status == "accepted" || it.status == "no_show" }
        binding.detailWorkersTitle.visibility = View.VISIBLE
        binding.detailWorkersTitle.text = Lang.t("कौन आ रहा है (${job.filledTotal}/${job.neededTotal})", "Who is coming (${job.filledTotal}/${job.neededTotal})")
        if (coming.isEmpty()) list.addView(note(Lang.t("अभी कोई नहीं। कोई हाँ करेगा तो आपको ख़बर आएगी।", "No one yet. You will be told when someone says yes.")))
        // A team shows as one block with a single Call, to its leader.
        val teams = coming.filter { it.teamName != null }.groupBy { it.teamName!! }
        teams.forEach { (name, people) ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_day_job_card)
                setPadding(DayJobUi.dp(context, 12), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = DayJobUi.dp(context, 8) }
                addView(TextView(context).apply {
                    val lines = people.joinToString("\n") { b ->
                        "• ${b.name ?: "मज़दूर"} · ${b.tradeLabel.orEmpty()}" + when {
                            b.status == "no_show" -> Lang.t(" · नहीं आया", " · did not come")
                            b.companyDone -> " · Job Done ${b.companyRating ?: ""}★"
                            b.confirmed -> " · ✓"
                            else -> ""
                        }
                    }
                    text = "$name टीम (${people.size})\nलीडर: ${people.first().leaderName.orEmpty()}\n$lines"
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(context).apply {
                    text = "Call"
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.day_job_on_green))
                    setBackgroundResource(R.drawable.bg_day_job_green_button)
                    setPadding(DayJobUi.dp(context, 16), DayJobUi.dp(context, 8), DayJobUi.dp(context, 16), DayJobUi.dp(context, 8))
                    contentDescription = Lang.t("लीडर को Call करें", "Call leader")
                    setOnClickListener { DayJobUi.call(context, people.first().callMobile) }
                })
            })
        }
        // Free people of the teams coming: the company can call them for empty seats.
        job.teamFreeMembers.orEmpty().forEach { m ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(DayJobUi.dp(context, 12), DayJobUi.dp(context, 4), DayJobUi.dp(context, 8), DayJobUi.dp(context, 8))
                addView(TextView(context).apply {
                    text = "${m.name ?: "सदस्य"} · ${m.teamName} टीम · खाली"
                    setTextColor(ContextCompat.getColor(context, R.color.search_hint))
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(context).apply {
                    text = Lang.t("बुलाएँ", "Call")
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                    setPadding(DayJobUi.dp(context, 12), DayJobUi.dp(context, 6), DayJobUi.dp(context, 12), DayJobUi.dp(context, 6))
                    setOnClickListener { act { repository.inviteMember(job.id, m.userId) } }
                })
            })
        }
        coming.forEach { b ->
            list.addView(LinearLayout(this).apply {
                // Name on top, actions on a row of their own so neither gets squeezed.
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_day_job_pill)
                setPadding(DayJobUi.dp(context, 12), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = DayJobUi.dp(context, 8) }
                addView(TextView(context).apply {
                    val state = when {
                        b.status == "no_show" -> Lang.t(" · नहीं आया", " · did not come")
                        b.onHold -> Lang.t(" · बुक कर रहा है (4 मिनट)", " · booking (4 min)")
                        b.companyDone -> " · Job Done, आपने ${b.companyRating ?: ""}★ दिए"
                        b.otStatus == "requested" -> " · OT माँगा: ${otHoursText(b.otHours)}, ₹${b.otAmount ?: 0}"
                        b.otStatus == "asked" -> Lang.t(" · OT पूछा, जवाब बाक़ी", " · OT asked, awaiting reply")
                        b.otStatus == "accepted" -> " · OT हाँ: ${otHoursText(b.otHours)}, ₹${b.otAmount ?: 0}"
                        b.otStatus == "declined" -> Lang.t(" · OT नहीं", " · no OT")
                        b.confirmed -> Lang.t(" · ✓ पक्का आएगा", " · ✓ confirmed")
                        else -> ""
                    }
                    val rating = DayJobUi.ratingText(b.workerRatingAvg, b.workerRatingCount)
                    val who = "${b.name ?: "मज़दूर"} · ${b.tradeLabel.orEmpty()}"
                    val arrival = if (b.arrived && !b.started) Lang.t(" · ✓ पहुँच गया", " · ✓ arrived") else ""
                    val facts = listOfNotNull(b.workerAge?.let { Lang.t("$it साल", "$it yrs") }, b.workerExperienceYears?.let { Lang.t("$it साल का अनुभव", "$it years experience") })
                        .joinToString(" · ").let { if (it.isEmpty()) "" else " · $it" }
                    val detail = (facts + state + arrival).removePrefix(" · ")
                    text = android.text.SpannableString("$who${if (rating.isBlank()) "" else "  $rating"}" + (if (detail.isEmpty()) "" else "\n$detail") +
                        if (b.notPaid) Lang.t("\nमज़दूर ने कहा: पूरा पैसा नहीं मिला", "\nWorker says: not paid in full") else "").apply {
                        setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, who.length, 0)
                        setSpan(android.text.style.RelativeSizeSpan(1.2f), 0, who.length, 0)
                        setSpan(android.text.style.ForegroundColorSpan(ContextCompat.getColor(context, R.color.brand_color_yellow)), 0, who.length, 0)
                    }
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                })
                val actionsRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = DayJobUi.dp(context, 6) }
                }
                // The star sits beside the name, so the action row keeps room for Call.
                val nameView = getChildAt(0)
                removeView(nameView)
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    // The worker's photo, so the site knows who to expect; tap to see it big.
                    b.workerPhoto?.let { url ->
                        val size = DayJobUi.dp(context, 52)
                        addView(ImageView(context).apply {
                            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = DayJobUi.dp(context, 10) }
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            clipToOutline = true
                            setBackgroundResource(R.drawable.bg_day_job_card)
                            contentDescription = "${b.name ?: "मज़दूर"} की फ़ोटो"
                            Glide.with(this).load(url).circleCrop().into(this)
                            setOnClickListener { DayJobUi.showPhoto(context, url) }
                        })
                    }
                    nameView.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    addView(nameView)
                    if (b.status == "accepted" && b.workerId > 0) addView(TextView(context).apply {
                        text = if (b.favourite) "★" else "☆"
                        textSize = 22f
                        contentDescription = if (b.favourite) Lang.t("पसंदीदा से हटाएँ", "Remove from favourites") else Lang.t("पसंदीदा में जोड़ें", "Add to favourites")
                        setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                        setPadding(DayJobUi.dp(context, 8), 0, DayJobUi.dp(context, 8), 0)
                        setOnClickListener { act { repository.toggleFavourite(b.workerId) } }
                    })
                }, 0)
                addView(actionsRow)
                // Less frequent actions go on a row above, so the main row never runs out of room.
                val extraRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                }
                addView(extraRow, childCount - 1)
                if (b.otStatus == "requested") extraRow.addView(TextView(context).apply {
                    text = Lang.t("OT हाँ/ना", "OT yes/no")
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                    setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                    setOnClickListener { decideOvertime(b) }
                })
                if (b.canRebook && b.companyDone) extraRow.addView(TextView(context).apply {
                    text = if (b.companyDone) Lang.t("फिर बुलाएँ", "Call again") else Lang.t("कल फिर बुलाएँ", "Call again tomorrow")
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.day_job_green))
                    setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                    setOnClickListener { askRebook(b.id, b.name ?: Lang.t("मज़दूर", "Worker")) }
                })
                if (b.started) extraRow.addView(TextView(context).apply {
                    text = Lang.t("✅ काम शुरू", "✅ Work started")
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.day_job_green))
                    setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                }) else if (b.canStart) extraRow.addView(TextView(context).apply {
                    text = Lang.t("▶ काम शुरू (कोड डालें)", "▶ Start work (enter code)")
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.day_job_on_green))
                    setBackgroundResource(R.drawable.bg_day_job_green_button)
                    setPadding(DayJobUi.dp(context, 14), DayJobUi.dp(context, 8), DayJobUi.dp(context, 14), DayJobUi.dp(context, 8))
                    setOnClickListener { askStartCode(b.id, b.name ?: Lang.t("मज़दूर", "Worker")) }
                })
                if (b.canPlainDone) actionsRow.addView(TextView(context).apply {
                    text = "Job Done"
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                    setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                    setOnClickListener {
                        DayJobUi.askStars(this@DayJobDetailActivity, "Job Done", "${b.name ?: "मज़दूर"} को कितने स्टार देंगे?") { stars ->
                            act(then = { afterDone(b.name ?: Lang.t("मज़दूर", "Worker")) }) { repository.companyDone(b.id, stars) }
                        }
                    }
                })
                if (b.canMarkNoShow) actionsRow.addView(TextView(context).apply {
                    text = Lang.t("नहीं आया", "Did not come")
                    setTextColor(ContextCompat.getColor(context, R.color.new_tag_red))
                    setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                    setOnClickListener {
                        AlertDialog.Builder(this@DayJobDetailActivity, R.style.Theme_Rojgaarwaala_AlertDialog)
                            .setTitle("${b.name ?: "मज़दूर"} नहीं आया?")
                            .setMessage(Lang.t("तभी दबाएँ जब वह बिल्कुल नहीं आया। काम छोड़ने वालों को कम काम की ख़बर जाती है।", "Tap only if they did not come at all. No-shows get fewer job alerts."))
                            .setPositiveButton(Lang.t("हाँ, नहीं आया", "Yes, did not come")) { _, _ -> act { repository.markNoShow(b.id) } }
                            .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
                            .show()
                    }
                })
                if (b.started && !b.companyDone) addView(workTimeline(b.startedAt, b.workEndsAt), childCount - 1)
                if (b.canAskDoneCode) {
                    val sent = b.doneCodeSent
                    val finishRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    }
                    addView(finishRow, childCount - 1)
                    finishRow.addView(TextView(context).apply {
                        text = if (sent) Lang.t("✅ कोड डालें", "✅ Enter code") else Lang.t("✅ काम पूरा (कोड बनाएँ)", "✅ Work done (make code)")
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.day_job_on_green))
                        setBackgroundResource(R.drawable.bg_day_job_green_button)
                        setPadding(DayJobUi.dp(context, 14), DayJobUi.dp(context, 8), DayJobUi.dp(context, 14), DayJobUi.dp(context, 8))
                        setOnClickListener {
                            if (sent) askDoneCode(b.id, b.name ?: Lang.t("मज़दूर", "Worker")) else act(failAsDialog = true) { repository.askDoneCode(b.id) }
                        }
                    })
                    if (b.otStatus != "accepted") finishRow.addView(TextView(context).apply {
                        text = Lang.t("⏱ ओवरटाइम", "⏱ Overtime")
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                        setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                        setOnClickListener { askOvertime(job) }
                    })
                }
                if (b.canCancel) actionsRow.addView(TextView(context).apply {
                    text = Lang.t("❌ रद्द", "❌ Cancel")
                    setTextColor(ContextCompat.getColor(context, R.color.new_tag_red))
                    setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                    setOnClickListener {
                        DayJobUi.askReason(this@DayJobDetailActivity, "${b.name ?: "मज़दूर"} की बुकिंग क्यों रद्द कर रहे हैं?", companyCancelReasons) { reason ->
                            if (reason == null) return@askReason
                            if (reason !in companyOwnCancelReasons) {
                                act(failAsDialog = true) { repository.companyCancel(b.id, reason) }
                                return@askReason
                            }
                            // The company's own reason: say first that its rating drops.
                            AlertDialog.Builder(this@DayJobDetailActivity, R.style.Theme_Rojgaarwaala_AlertDialog)
                                .setTitle(Lang.t("आपकी रेटिंग घटेगी", "Your rating will drop"))
                                .setMessage(Lang.t("\"$reason\" आपकी तरफ़ का कारण है। इससे रद्द करने पर आपकी कंपनी को 1★ मिलेगा और रेटिंग घटेगी। फिर भी रद्द करें?", "\"$reason\" is a reason on your side. Cancelling gives your company 1★ and lowers the rating. Cancel anyway?"))
                                .setPositiveButton(Lang.t("हाँ, रद्द करें", "Yes, cancel")) { _, _ -> act(failAsDialog = true) { repository.companyCancel(b.id, reason) } }
                                .setNegativeButton(Lang.t("नहीं", "No"), null)
                                .show()
                        }
                    }
                })
                if (job.canTrack && b.status == "accepted" && !b.arrived) actionsRow.addView(TextView(context).apply {
                    text = Lang.t("📍 लोकेशन", "📍 Location")
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                    setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 8), DayJobUi.dp(context, 10), DayJobUi.dp(context, 8))
                    setOnClickListener { startActivity(DayJobTrackActivity.intent(this@DayJobDetailActivity, job.id)) }
                })
                actionsRow.addView(TextView(context).apply {
                    text = "Call"
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(context, R.color.day_job_on_green))
                    setBackgroundResource(R.drawable.bg_day_job_green_button)
                    setPadding(DayJobUi.dp(context, 16), DayJobUi.dp(context, 8), DayJobUi.dp(context, 16), DayJobUi.dp(context, 8))
                    setOnClickListener { DayJobUi.call(context, b.callMobile ?: b.mobile) }
                })
            })
        }
    }

    /** A coin line: pale gold, or pale red when coins will be cut tonight unless the work is marked done. */
    private fun coinNote(text: String, warn: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(android.graphics.Color.parseColor(if (warn) "#791F1F" else "#6B4A06"))
        val pad = DayJobUi.dp(context, 12)
        setPadding(pad, pad * 2 / 3, pad, pad * 2 / 3)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.parseColor(if (warn) "#FCEBEB" else "#FFF8E6"))
            cornerRadius = DayJobUi.dp(context, 10).toFloat()
        }
        layoutParams = android.widget.LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = DayJobUi.dp(context, 12) }
    }

    private fun note(text: String, color: Int = R.color.search_hint) = TextView(this).apply {
        this.text = text
        setTextColor(ContextCompat.getColor(context, color))
        textSize = 14f
        setPadding(0, 0, 0, DayJobUi.dp(context, 12))
    }

    /** "हाँ" holds the seat for 4 minutes; the Booking Summary then asks for "अभी Book करें". */
    @Suppress("UNUSED_PARAMETER")
    /** The supervisor asks the worker for their 4-digit code and types it here. */
    private fun askStartCode(bookingId: Int, name: String) {
        val input = android.widget.EditText(this).apply {
            DayJobUi.readable(this)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
            hint = Lang.t("4 अंक का कोड", "4-digit code")
            textSize = 28f
            gravity = Gravity.CENTER
            letterSpacing = 0.3f
        }
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("$name का काम शुरू करें", "Start work for $name"))
            .setMessage(Lang.t("$name से उनके फ़ोन पर दिख रहा कोड पूछें और यहाँ डालें।", "Ask $name for the code on their phone and enter it here."))
            .setView(android.widget.FrameLayout(this).apply {
                setPadding(DayJobUi.dp(context, 24), 0, DayJobUi.dp(context, 24), 0)
                addView(input)
            })
            .setPositiveButton(Lang.t("काम शुरू ✓", "Start work ✓")) { _, _ -> act(failAsDialog = true) { repository.startWork(bookingId, input.text.toString().trim()) } }
            .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
            .show()
    }

    /** Job Done given: only two ways on — more work (ask OT) or the worker goes home. */
    private fun afterDone(name: String) {
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("✓ $name का Job Done", "✓ Job Done for $name"))
            .setMessage(Lang.t("अब क्या करना है?", "What next?"))
            .setCancelable(false)
            .setPositiveButton(Lang.t("⏱  काम बाकी है? OT पूछें", "⏱  Work left? Ask OT")) { _, _ -> job?.let { askOvertime(it) } }
            .setNegativeButton(Lang.t("🏠  घर जाना है", "🏠  Going home")) { _, _ -> }
            .show()
    }

    /** Work over: the supervisor types the worker's done code and gives stars. */
    private fun askDoneCode(bookingId: Int, name: String) {
        val input = android.widget.EditText(this).apply {
            DayJobUi.readable(this)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
            hint = Lang.t("4 अंक का कोड", "4-digit code")
            textSize = 28f
            gravity = Gravity.CENTER
        }
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("$name का काम पूरा करें", "Finish work for $name"))
            .setMessage(Lang.t("$name से उनके फ़ोन पर दिख रहा कोड पूछें और यहाँ डालें।", "Ask $name for the code on their phone and enter it here."))
            .setView(android.widget.FrameLayout(this).apply {
                setPadding(DayJobUi.dp(context, 24), 0, DayJobUi.dp(context, 24), 0)
                addView(input)
            })
            .setPositiveButton(Lang.t("आगे", "Next")) { _, _ ->
                val code = input.text.toString().trim()
                DayJobUi.askStars(this, "Job Done", Lang.t("$name को कितने स्टार देंगे?", "How many stars for $name?")) { stars ->
                    act(failAsDialog = true, then = { afterDone(name) }) { repository.finishWork(bookingId, code, stars) }
                }
            }
            .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
            .show()
    }

    private fun confirmAccept(job: DayJob, trade: String, label: String) {
        act(failAsDialog = true) { repository.accept(job.id, trade) }
    }

    /** The leader's turn: 1 minute to say yes for the team, then 2 minutes to pick who goes. */
    private fun renderTeamTurn(job: DayJob, turn: com.srijeesolution.rojgaarwaala.data.remote.model.DayJobTeamTurn) {
        val actions = binding.detailActions
        val seats = job.neededTotal - job.filledTotal
        if (turn.status == "yes") {
            actions.addView(note(Lang.t("आपकी टीम की बारी है। $seats लोग चाहिए। लोग चुनकर पक्का करें।", "Your team's turn. $seats people needed. Pick people and confirm."), R.color.day_job_green))
            val left = note("", R.color.brand_color_yellow).apply { textSize = 18f; tag = turn.pickBy to Lang.t(" में लोग चुनें, नहीं तो काम अगली टीम को जाएगा।", " to pick people, or the job goes to the next team.") }
            holdTimer = left
            updateHoldTimer()
            actions.addView(left)
            actions.addView(button(Lang.t("✓  टीम के लोग चुनें", "✓  Pick team members"), 2) { pickTeam(job) })
        } else {
            actions.addView(note(Lang.t("आपकी टीम के लिए काम आया है: $seats लोग चाहिए। सबसे पहले आपको पूछा जा रहा है।", "Work for your team: $seats people needed. You are asked first."), R.color.text_primary))
            val left = note("", R.color.brand_color_yellow).apply { textSize = 18f; tag = turn.respondBy to Lang.t(" में हाँ करें, नहीं तो अगली टीम को जाएगा।", " to say yes, or it goes to the next team.") }
            holdTimer = left
            updateHoldTimer()
            actions.addView(left)
            actions.addView(button(Lang.t("✓  हाँ, टीम भेजूँगा", "✓  Yes, I will send the team"), 2) { act { repository.answerTeamTurn(job.id, true) } })
            actions.addView(button(Lang.t("✗  नहीं", "✗  No"), 1) { act { repository.answerTeamTurn(job.id, false) } })
        }
        actions.addView(button(Lang.t("🧭  रास्ता देखें", "🧭  Directions"), 1) { DayJobUi.directions(this, job) })
    }

    /** Booking Summary for a held seat, with the minutes left and a big Book button. */
    /** The leader picked this member: just "जाऊँगा" or "नहीं जाऊँगा". */
    private fun renderTeamAsk(job: DayJob, booking: com.srijeesolution.rojgaarwaala.data.remote.model.DayJobBooking) {
        val actions = binding.detailActions
        actions.addView(note("${booking.leaderName ?: "आपके लीडर"} ने आपको यह काम के लिए चुना है। क्या आप जाएँगे?", R.color.brand_color_yellow).apply { textSize = 18f })
        val left = note("", R.color.brand_color_yellow).apply { tag = booking.heldUntil to Lang.t(" में बताएँ, नहीं तो जगह छूट जाएगी।", " to answer, or the place will be lost.") }
        holdTimer = left
        updateHoldTimer()
        actions.addView(left)
        actions.addView(button(Lang.t("✅  जाऊँगा", "✅  I will go"), 2) {
            binding.detailLoading.visibility = View.VISIBLE
            lifecycleScope.launch {
                val result = repository.book(booking.id)
                binding.detailLoading.visibility = View.GONE
                when (result) {
                    is DayJobOutcome.Ok -> {
                        DayJobUi.toast(this@DayJobDetailActivity, result.message)
                        com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.speak(this@DayJobDetailActivity,
                            Lang.t("बधाई हो! काम बुक हो गया है। घर से निकलते समय, घर से निकल पड़ा दबाइए।", "Congratulations! The job is booked. Tap Left home when you leave."))
                    }
                    is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobDetailActivity, result)
                }
                load()
            }
        })
        actions.addView(button(Lang.t("❌  नहीं जाऊँगा", "❌  Not going"), 1) { act { repository.cancelBooking(booking.id) } })
        actions.addView(button(Lang.t("🧭  रास्ता देखें", "🧭  Directions"), 1) { DayJobUi.directions(this, job) })
    }

    private fun renderHold(job: DayJob, booking: com.srijeesolution.rojgaarwaala.data.remote.model.DayJobBooking) {
        val actions = binding.detailActions
        if (booking.teamAsk) {
            renderTeamAsk(job, booking)
            return
        }
        val trade = job.slots.firstOrNull { it.trade == booking.trade }?.label.orEmpty()
        actions.addView(TextView(this).apply {
            text = "Booking Summary\n\n" +
                Lang.t("काम: ${job.title} · $trade\n", "Work: ${job.title} · $trade\n") +
                Lang.t("मज़दूरी: ${DayJobFormat.wageText(job)}\n", "Wage: ${DayJobFormat.wageText(job)}\n") +
                Lang.t("कब: ${DayJobFormat.whenText(job.workDate, job.startTime)} · ${job.hours} घंटे\n", "When: ${DayJobFormat.whenText(job.workDate, job.startTime)} · ${job.hours} hours\n") +
                (job.place.ifBlank { job.district.orEmpty() }.takeIf { it.isNotBlank() }?.let { Lang.t("कहाँ: $it\n", "Where: $it\n") } ?: "") +
                Lang.t("कंपनी: ${job.company.name}", "Company: ${job.company.name}")
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 16f
            setBackgroundResource(R.drawable.bg_day_job_card)
            setPadding(DayJobUi.dp(context, 16), DayJobUi.dp(context, 14), DayJobUi.dp(context, 16), DayJobUi.dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = DayJobUi.dp(context, 12) }
        })
        val left = note("", R.color.brand_color_yellow).apply { textSize = 18f; tag = booking.heldUntil to Lang.t(" में Book करें, नहीं तो जगह छूट जाएगी।", " to book, or the place will be lost.") }
        holdTimer = left
        updateHoldTimer()
        actions.addView(left)
        actions.addView(button(Lang.t("✅  अभी Book करें", "✅  Book now"), 2) {
            binding.detailLoading.visibility = View.VISIBLE
            lifecycleScope.launch {
                val result = repository.book(booking.id)
                binding.detailLoading.visibility = View.GONE
                when (result) {
                    is DayJobOutcome.Ok -> {
                        DayJobUi.toast(this@DayJobDetailActivity, result.message)
                        com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.speak(this@DayJobDetailActivity,
                            Lang.t("बधाई हो! काम बुक हो गया है। घर से निकलते समय, घर से निकल पड़ा दबाइए।", "Congratulations! The job is booked. Tap Left home when you leave."))
                    }
                    is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobDetailActivity, result)
                }
                load()
            }
        })
        actions.addView(button(Lang.t("📞  कंपनी को Call करें", "📞  Call company"), 1) { DayJobUi.call(this, job.company.phone) })
        actions.addView(button(Lang.t("नहीं चाहिए, छोड़ दें", "Not needed, skip"), 1) { act { repository.cancelBooking(booking.id) } })
    }

    private var holdTimer: TextView? = null

    /** "3:42 में Book करें…" (any countdown line on screen); at zero the screen reloads. */
    private fun updateHoldTimer() {
        val view = holdTimer ?: return
        val (iso, suffix) = (view.tag as? Pair<*, *>) ?: return
        val until = (iso as? String)?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: return
        val seconds = java.time.Duration.between(java.time.Instant.now(), until).seconds
        if (seconds <= 0) {
            holdTimer = null
            view.text = Lang.t("समय ख़त्म।", "Time is up.")
            load()
            return
        }
        view.text = String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60) + suffix
    }

    /** The leader ticks who goes and as what; all seats are taken together or none. */
    /**
     * The leader books the team in one go: only people who can go now are listed, the leader
     * first, and everyone is ticked up to the seats left, so one press sends it to them all.
     */
    private fun pickTeam(job: DayJob) {
        binding.detailLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = repository.teamOptions(job.id)
            binding.detailLoading.visibility = View.GONE
            val options = (result as? DayJobOutcome.Ok)?.data ?: run {
                DayJobUi.toast(this@DayJobDetailActivity, (result as DayJobOutcome.Fail).message); return@launch
            }
            val ready = options.people.filter { it.available }.sortedByDescending { it.isMe }
            if (ready.isEmpty()) {
                DayJobUi.toast(this@DayJobDetailActivity, Lang.t("टीम में अभी कोई इस काम के लिए खाली नहीं है।", "No one in the team is free for this job."))
                return@launch
            }
            // One row per person and work they can do, e.g. "Ramesh · हेल्पर".
            val rows = ready.flatMap { p -> p.trades.map { t -> Triple(p.userId, t.key, "${if (p.isMe) "आप खुद" else p.name ?: "मज़दूर"} · ${t.label}") } }
            val left = options.seatsLeft.toMutableMap()
            val taken = mutableSetOf<Int>()
            val checked = BooleanArray(rows.size) { i ->
                val (user, trade) = rows[i]
                val free = (left[trade] ?: 0) > 0 && user !in taken
                if (free) { left[trade] = (left[trade] ?: 0) - 1; taken += user }
                free
            }
            fun count() = rows.filterIndexed { i, _ -> checked[i] }.distinctBy { it.first }.size
            val dialog = AlertDialog.Builder(this@DayJobDetailActivity, R.style.Theme_Rojgaarwaala_AlertDialog)
                .setTitle(Lang.t("कौन जाएगा? (${options.seatsLeft.values.sum()} जगह खाली)", "Who will go? (${options.seatsLeft.values.sum()} places open)"))
                .setMultiChoiceItems(rows.map { it.third }.toTypedArray(), checked) { d, i, on ->
                    checked[i] = on
                    // One person goes for one work only.
                    if (on) rows.forEachIndexed { j, r ->
                        if (j != i && r.first == rows[i].first && checked[j]) {
                            checked[j] = false
                            (d as AlertDialog).listView.setItemChecked(j, false)
                        }
                    }
                    (d as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE)?.text = Lang.t("${count()} लोगों को भेजें", "Send ${count()} people")
                }
                .setPositiveButton(Lang.t("${count()} लोगों को भेजें", "Send ${count()} people")) { _, _ ->
                    val picks = rows.filterIndexed { i, _ -> checked[i] }.distinctBy { it.first }
                        .map { com.srijeesolution.rojgaarwaala.data.remote.model.DayJobTeamPick(it.first, it.second) }
                    if (picks.isEmpty()) {
                        DayJobUi.toast(this@DayJobDetailActivity, Lang.t("कम से कम एक व्यक्ति चुनें।", "Pick at least one person."))
                    } else {
                        // The leader agrees to the rules for everyone they send.
                        val rules = workerTerms.ifEmpty { listOf(Lang.t("समय पर पहुँचें और पूरा पैसा मिलने पर ही Job Done दबाएँ।", "Be on time and tap Job Done only after full payment.")) }
                        DayJobUi.askTerms(this@DayJobDetailActivity, Lang.t("टीम के ${picks.size} लोगों के लिए नियम", "Rules for ${picks.size} team members"), rules + Lang.t("ये नियम टीम के हर व्यक्ति को बता दें।", "Tell these rules to every team member.")) {
                            act { repository.acceptForTeam(job.id, picks) }
                        }
                    }
                }
                .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
                .create()
            dialog.show()
        }
    }

    private fun askToShare(bookingId: Int, jobId: Int) {
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("काम पर निकल रहे हैं?", "Leaving for work?"))
            .setMessage(Lang.t("रास्ते में कंपनी आपको नक्शे पर देख सकेगी। ऐप बंद होने पर भी लोकेशन जाती रहेगी। काम की जगह पहुँचते ही यह अपने-आप बंद हो जाएगी। आप इसे कभी भी बंद कर सकते हैं।", "The company can see you on the map on the way, even when the app is closed. Sharing stops when you reach the site, and you can stop it any time."))
            .setPositiveButton(Lang.t("हाँ, निकल पड़ा", "Yes, leaving")) { _, _ ->
                val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
                if (androidx.core.content.ContextCompat.checkSelfPermission(this, fine) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    startSharing(bookingId, jobId)
                } else {
                    pendingShare = bookingId to jobId
                    val perms = mutableListOf(fine, android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (android.os.Build.VERSION.SDK_INT >= 33) perms += android.Manifest.permission.POST_NOTIFICATIONS
                    askLocation.launch(perms.toTypedArray())
                }
            }
            .setNegativeButton(Lang.t("नहीं", "No"), null)
            .show()
    }

    private fun startSharing(bookingId: Int, jobId: Int) {
        com.srijeesolution.rojgaarwaala.utils.DayJobTrackingService.start(this, bookingId, jobId)
        DayJobUi.toast(this, Lang.t("ठीक है, कंपनी को ख़बर भेज दी। सुरक्षित पहुँचें।", "OK, the company has been told. Travel safe."))
        binding.root.postDelayed({ load() }, 800)
    }

    private fun otHoursText(hours: Double?): String {
        val h = hours ?: 0.0
        val whole = h.toInt()
        return (if (whole > 0) "$whole" else "") + (if (h - whole >= 0.5) "½" else "") + Lang.t(" घंटे", " hours")
    }

    /** Hours on a picker; the app works out the money (day's wage ÷ hours × extra), the company can change it. */
    private fun askOvertime(job: DayJob) {
        val choices = listOf(1.0, 1.5, 2.0, 3.0, 4.0)
        DayJobUi.pickOne(this, Lang.t("कितने घंटे और रुकना है?", "How many more hours?"), choices.map { Lang.t("${otHoursText(it)} · ₹${(job.hourlyRate * it).toInt()} हर मज़दूर", "${otHoursText(it)} · ₹${(job.hourlyRate * it).toInt()} per worker") }) { i ->
            val hours = choices[i]
            val suggested = (job.hourlyRate * hours).toInt()
            val input = android.widget.EditText(this).apply {
                DayJobUi.readable(this)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText(suggested.toString())
                setSelectAllOnFocus(true)
                selectAll()
            }
            AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
                .setTitle(Lang.t("हर मज़दूर को कितने रुपये?", "How much per worker?"))
                .setMessage(Lang.t("मज़दूरी ₹${job.wagePerDay} ÷ ${job.hours} घंटे × ${otHoursText(hours)} = ₹$suggested। चाहें तो बदलें।", "Wage ₹${job.wagePerDay} ÷ ${job.hours} h × ${otHoursText(hours)} = ₹$suggested. Change if you like."))
                .setView(input)
                .setPositiveButton(Lang.t("OT माँगें", "Ask for OT")) { _, _ ->
                    val amount = input.text.toString().toIntOrNull()
                    if (amount == null || amount > 5000) DayJobUi.toast(this, Lang.t("OT के रुपये ₹0 से ₹5000 तक लिखें।", "Enter OT amount from ₹0 to ₹5000."))
                    else act { repository.askOvertime(job.id, hours, amount) }
                }
                .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
                .show()
        }
    }

    /** A worker offered OT: yes (amount editable) or no. */
    private fun decideOvertime(b: com.srijeesolution.rojgaarwaala.data.remote.model.DayJobBooking) {
        val input = android.widget.EditText(this).apply {
            DayJobUi.readable(this)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText((b.otAmount ?: 0).toString())
            // Selected, so typing a new amount replaces the suggestion.
            setSelectAllOnFocus(true)
            selectAll()
        }
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle("${b.name ?: "मज़दूर"}: ${otHoursText(b.otHours)} OT")
            .setMessage(Lang.t("कितने रुपये देंगे? चाहें तो बदलें।", "How much will you pay? Change if you like."))
            .setView(input)
            .setPositiveButton(Lang.t("हाँ, OT करें", "Yes, do OT")) { _, _ ->
                val amount = input.text.toString().toIntOrNull()
                if (amount == null || amount > 5000) DayJobUi.toast(this, Lang.t("OT के रुपये ₹0 से ₹5000 तक लिखें।", "Enter OT amount from ₹0 to ₹5000."))
                else act { repository.decideOvertime(b.id, true, amount) }
            }
            .setNegativeButton(Lang.t("नहीं", "No")) { _, _ -> act { repository.decideOvertime(b.id, false, null) } }
            .show()
    }

    /** Same worker, a new date; the form comes filled in to change what is different. */
    private fun askRebook(bookingId: Int, @Suppress("UNUSED_PARAMETER") name: String) {
        job?.let { startActivity(DayJobPostActivity.again(this, it.id, callBack = true, onlyBooking = bookingId)) }
    }

    private fun askRebookAll(@Suppress("UNUSED_PARAMETER") bookings: List<com.srijeesolution.rojgaarwaala.data.remote.model.DayJobBooking>) {
        job?.let { startActivity(DayJobPostActivity.again(this, it.id, callBack = true)) }
    }

    private fun askRepost(job: DayJob) {
        startActivity(DayJobPostActivity.again(this, job.id, callBack = false))
    }

    /** Runs an action, shows the server's message, and reloads (or opens the new job). */
    /** [failAsDialog]: a refusal the worker must read (e.g. Job Done pending) stays on screen instead of a toast. */
    private fun act(failAsDialog: Boolean = false, then: (() -> Unit)? = null, block: suspend () -> DayJobOutcome<Any?>) {
        binding.detailLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = block()
            binding.detailLoading.visibility = View.GONE
            when (result) {
                is DayJobOutcome.Ok -> {
                    DayJobUi.toast(this@DayJobDetailActivity, result.message)
                    val newJob = result.data as? DayJob
                    if (newJob != null && newJob.id != job?.id) {
                        startActivity(DayJobDetailActivity.intent(this@DayJobDetailActivity, newJob.id))
                        finish()
                    } else {
                        load()
                    }
                    then?.invoke()
                }
                is DayJobOutcome.Fail -> if (result.needCoins != null) {
                    DayJobUi.failed(this@DayJobDetailActivity, result)
                } else if (failAsDialog) {
                    // Refused for an unfilled profile: the button takes them straight there.
                    val needsProfile = result.message.contains("प्रोफ़ाइल पूरी करें")
                    AlertDialog.Builder(this@DayJobDetailActivity, R.style.Theme_Rojgaarwaala_AlertDialog)
                        .setTitle(Lang.t("यह नहीं हो सका", "This could not be done"))
                        .setMessage(result.message)
                        .apply {
                            if (needsProfile) {
                                setPositiveButton(Lang.t("प्रोफ़ाइल पूरी करें", "Complete profile")) { _, _ ->
                                    startActivity(Intent(this@DayJobDetailActivity, com.srijeesolution.rojgaarwaala.presentation.ui.activity.ProfileActivity::class.java)
                                        .putExtra(com.srijeesolution.rojgaarwaala.presentation.ui.activity.ProfileFragment.EXTRA_SHOW_WORK_DETAILS, true))
                                }
                                setNegativeButton(Lang.t("बाद में", "Later"), null)
                            } else {
                                setPositiveButton(Lang.t("ठीक है", "OK"), null)
                            }
                        }
                        .show()
                    com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker.speak(this@DayJobDetailActivity, result.message)
                } else {
                    DayJobUi.toast(this@DayJobDetailActivity, result.message)
                }
            }
        }
    }
}
