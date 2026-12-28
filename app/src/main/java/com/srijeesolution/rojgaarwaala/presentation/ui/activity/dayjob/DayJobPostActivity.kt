package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJob
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJobTrade
import com.srijeesolution.rojgaarwaala.data.repository.DayJobDraft
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import com.srijeesolution.rojgaarwaala.databinding.ActivityDayJobPostBinding
import com.srijeesolution.rojgaarwaala.presentation.ui.activity.MapPinActivity
import com.srijeesolution.rojgaarwaala.utils.DayJobFormat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/** The company's job form: who, how much, when, where, photos. Then a preview and Publish. */
@AndroidEntryPoint
class DayJobPostActivity : AppCompatActivity() {

    @Inject lateinit var repository: DayJobRepository

    private lateinit var binding: ActivityDayJobPostBinding
    private val counts = linkedMapOf<String, Int>()
    private var trades: List<DayJobTrade> = emptyList()
    private var workDate: LocalDate? = null
    private var startTime: String? = null
    private var lat: Double? = null
    private var lng: Double? = null
    private var siteName = ""
    private val photos = mutableListOf<File>()
    private var district: String? = null
    private var hintFor: String? = null
    /** Opened from a finished job: its form comes filled in. */
    private var fromJob: DayJob? = null
    private val callBack get() = intent.getBooleanExtra(EXTRA_CALL_BACK, false)
    /** "कल वाले लेबर": the people to call back, ticked by default; untick to leave someone out. */
    private val callBackIds = linkedSetOf<Int>()
    /** A trade's own wage, when it differs from the one for all. */
    private val tradeWages = linkedMapOf<String, Int>()

    /** Labour zones picked for this job, id to name. */
    private val pickedZones = linkedMapOf<Int, String>()

    private val pickSite = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@registerForActivityResult
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        lat = data.getDoubleExtra(MapPinActivity.EXTRA_LAT, MapPinActivity.DEFAULT_LAT)
        lng = data.getDoubleExtra(MapPinActivity.EXTRA_LNG, MapPinActivity.DEFAULT_LNG)
        siteName = data.getStringExtra(MapPinActivity.EXTRA_ADDRESS).orEmpty()
        binding.postSite.text = siteName.ifBlank { Lang.t("नक्शे पर लगा दी", "Pinned on map") }
    }

    /** The phone's own speech screen in Hindi; no microphone permission needed here. */
    private val listen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode != RESULT_OK || spoken.isNullOrBlank()) return@registerForActivityResult
        fillFromVoice(spoken)
    }

    private val pickPhotos = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        lifecycleScope.launch {
            val added = withContext(Dispatchers.IO) {
                uris.take(4 - photos.size).mapNotNull { shrink(it) }
            }
            photos.addAll(added)
            renderPhotos()
        }
    }

    // A photo taken now goes to this cache file first, then is shrunk like a gallery one.
    private var cameraFile: File? = null

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = cameraFile ?: return@registerForActivityResult
        cameraFile = null
        if (!saved || photos.size >= 4) {
            file.delete()
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            val shrunk = withContext(Dispatchers.IO) { shrink(Uri.fromFile(file)).also { file.delete() } }
            shrunk?.let { photos.add(it) }
            renderPhotos()
        }
    }

    /** Camera or gallery, the company's choice. */
    private fun addPhoto() {
        DayJobUi.pickOne(this, Lang.t("फ़ोटो जोड़ें", "Add photo"), listOf(Lang.t("📷  कैमरा से फ़ोटो लें", "📷  Take photo"), Lang.t("🖼️  गैलरी से चुनें", "🖼️  Choose from gallery"))) { which ->
            if (which == 1) {
                pickPhotos.launch("image/*")
                return@pickOne
            }
            val file = File(cacheDir, "day_job_camera_${System.nanoTime()}.jpg")
            cameraFile = file
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            runCatching { takePhoto.launch(uri) }.onFailure {
                cameraFile = null
                DayJobUi.toast(this, Lang.t("कैमरा नहीं खुला। गैलरी से फ़ोटो चुनें।", "Camera did not open. Choose from gallery."))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDayJobPostBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Newer Android does not always resize the screen for the keyboard: measure what it
        // covers, make that much room, and keep the field being typed in above it.
        binding.root.viewTreeObserver.addOnGlobalLayoutListener {
            val visible = android.graphics.Rect()
            binding.root.getWindowVisibleDisplayFrame(visible)
            val at = IntArray(2)
            binding.root.getLocationOnScreen(at)
            val covered = (at[1] + binding.root.height - visible.bottom).coerceAtLeast(0)
            if (covered != binding.root.paddingBottom) {
                binding.root.setPadding(binding.root.paddingLeft, binding.root.paddingTop, binding.root.paddingRight, covered)
                binding.root.post {
                    currentFocus?.let { it.requestRectangleOnScreen(android.graphics.Rect(0, 0, it.width, it.height), true) }
                }
            }
        }
        binding.postBack.setOnClickListener { finish() }
        binding.postSite.setOnClickListener {
            val intent = Intent(this, MapPinActivity::class.java)
            lat?.let { intent.putExtra(MapPinActivity.EXTRA_LAT, it) }
            lng?.let { intent.putExtra(MapPinActivity.EXTRA_LNG, it) }
            pickSite.launch(intent)
        }
        binding.postTime.setOnClickListener { pickTime() }
        binding.postZones.setOnClickListener { pickZones() }
        binding.postSubmit.setOnClickListener { preview() }
        lifecycleScope.launch {
            (repository.coins() as? DayJobOutcome.Ok)?.data?.let { coinRate = it.companyRate; coinsAvailable = it.available }
        }
        binding.postHours.adapter = ArrayAdapter(this, R.layout.item_day_job_spinner, (1..12).map { Lang.t("$it घंटे", "$it hours") })
        binding.postHours.setSelection(7)
        setupDates()
        renderPhotos()

        lifecycleScope.launch {
            when (val result = repository.meta()) {
                is DayJobOutcome.Ok -> {
                    if (!isFinishing && DayJobUi.askJobDoneFirst(this@DayJobPostActivity, result.data.pendingDoneCompany) { finish() }) return@launch
                    if (result.data.voiceAvailable) addMicButton()
                    trades = result.data.trades
                    district = result.data.company?.district
                    result.data.company?.let { c ->
                        if (lat == null && c.latitude != null && c.longitude != null) {
                            lat = c.latitude; lng = c.longitude; siteName = c.address.orEmpty()
                            binding.postSite.text = siteName.ifBlank { Lang.t("नक्शे पर लगा दी", "Pinned on map") }
                        }
                    }
                    if (intent.getIntExtra(EXTRA_FROM_JOB, 0) == 0) restoreSaved()
                    renderSlots()
                    renderWages()
                }
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobPostActivity, result)
            }
            val from = intent.getIntExtra(EXTRA_FROM_JOB, 0)
            if (from > 0) (repository.show(from) as? DayJobOutcome.Ok)?.data?.let { fillFrom(it) }
        }
    }

    private var posted = false

    private fun savedPrefs() = getSharedPreferences("day_job_post", MODE_PRIVATE)

    /** A new job's form is kept on the phone, so a lost network or a closed app loses nothing. */
    override fun onPause() {
        super.onPause()
        if (posted || intent.getIntExtra(EXTRA_FROM_JOB, 0) != 0 || trades.isEmpty()) return
        val o = org.json.JSONObject()
            .put("title", binding.postTitle.text.toString())
            .put("description", binding.postDescription.text.toString())
            .put("wage", binding.postWage.text.toString())
            .put("hours", binding.postHours.selectedItemPosition)
            .put("date", workDate?.toString())
            .put("time", startTime)
            .put("site", siteName)
            .put("counts", org.json.JSONObject(counts.filterValues { it > 0 } as Map<*, *>))
            .put("wages", org.json.JSONObject(tradeWages as Map<*, *>))
            .put("zones", org.json.JSONObject(pickedZones.mapKeys { it.key.toString() } as Map<*, *>))
            .put("photos", org.json.JSONArray(photos.map { it.absolutePath }))
        lat?.let { o.put("lat", it) }
        lng?.let { o.put("lng", it) }
        val empty = o.optString("title").isBlank() && counts.values.all { it == 0 } && o.optString("wage").isBlank()
        savedPrefs().edit().apply { if (empty) remove(KEY_SAVED) else putString(KEY_SAVED, o.toString()) }.apply()
    }

    private fun restoreSaved() {
        val o = runCatching { org.json.JSONObject(savedPrefs().getString(KEY_SAVED, null) ?: return) }.getOrNull() ?: return
        binding.postTitle.setText(o.optString("title"))
        binding.postDescription.setText(o.optString("description"))
        binding.postWage.setText(o.optString("wage"))
        binding.postHours.setSelection(o.optInt("hours", 7).coerceIn(0, 11))
        val today = LocalDate.now()
        runCatching { LocalDate.parse(o.optString("date")) }.getOrNull()?.takeIf { !it.isBefore(today) }?.let { d ->
            workDate = d
            val chip = binding.postDateChips.getChildAt(if (d == today) 0 else if (d == today.plusDays(1)) 1 else 2) as? com.google.android.material.chip.Chip
            if (d.isAfter(today.plusDays(1))) chip?.text = DayJobFormat.whenText(d.toString(), "", today).substringBefore(",")
            chip?.isChecked = true
        }
        o.optString("time").takeIf { it.isNotBlank() && it != "null" }?.let {
            startTime = it
            binding.postTime.text = DayJobFormat.whenText(today.toString(), it).substringAfter(", ")
        }
        if (o.has("lat") && o.has("lng")) {
            lat = o.getDouble("lat"); lng = o.getDouble("lng"); siteName = o.optString("site")
            binding.postSite.text = siteName.ifBlank { Lang.t("नक्शे पर लगा दी", "Pinned on map") }
        }
        o.optJSONObject("counts")?.let { c -> counts.clear(); c.keys().forEach { k -> counts[k] = c.optInt(k) } }
        o.optJSONObject("wages")?.let { w -> tradeWages.clear(); w.keys().forEach { k -> tradeWages[k] = w.optInt(k) } }
        o.optJSONObject("zones")?.let { z -> pickedZones.clear(); z.keys().forEach { k -> k.toIntOrNull()?.let { pickedZones[it] = z.optString(k) } }; showZones() }
        o.optJSONArray("photos")?.let { a ->
            photos.clear()
            for (i in 0 until a.length()) File(a.getString(i)).takeIf { it.exists() }?.let { photos.add(it) }
            renderPhotos()
        }
        DayJobUi.toast(this, Lang.t("पिछली बार भरा हुआ काम वापस आ गया।", "Your last job details are filled in."))
    }

    /** Everything of the old job, for today; the company changes only what is different. */
    private fun fillFrom(job: DayJob) {
        fromJob = job
        binding.postTitle.setText(job.title)
        binding.postDescription.setText(job.description.orEmpty())
        binding.postWage.setText(job.wagePerDay.toString())
        binding.postHours.setSelection((job.hours - 1).coerceIn(0, 11))
        // Today if there is still time to reach the site today, else tomorrow.
        val today = DayJobRebook.startFor(LocalDate.now(), job.startTime)
        workDate = if (today != null) LocalDate.now() else LocalDate.now().plusDays(1)
        (binding.postDateChips.getChildAt(if (today != null) 0 else 1) as? com.google.android.material.chip.Chip)?.isChecked = true
        startTime = today ?: DayJobRebook.startFor(workDate!!, job.startTime)
        binding.postTime.text = DayJobFormat.whenText(LocalDate.now().toString(), startTime!!).substringAfter(", ")
        lat = job.latitude; lng = job.longitude
        siteName = job.areaName ?: job.location.orEmpty()
        binding.postSite.text = siteName.ifBlank { Lang.t("नक्शे पर लगा दी", "Pinned on map") }
        pickedZones.clear()
        job.zones.forEach { pickedZones[it.id] = it.name }
        showZones()
        val form = binding.postPhotos.parent as LinearLayout
        if (job.photos.isNotEmpty()) form.addView(TextView(this).apply {
            text = Lang.t("पिछले काम की ${job.photos.size} फ़ोटो साथ रहेंगी। नई फ़ोटो जोड़ेंगे तो उनकी जगह नई लगेंगी।", "${job.photos.size} photos from the last job are kept. New photos will replace them.")
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.search_hint))
        }, form.indexOfChild(binding.postPhotos) + 1)
        tradeWages.clear()
        if (job.slots.mapNotNull { it.wagePerDay }.distinct().size > 1) {
            job.slots.forEach { s -> s.wagePerDay?.let { tradeWages[s.trade] = it } }
        }
        if (!callBack) {
            counts.clear()
            val onlyTrade = intent.getStringExtra(EXTRA_ONLY_TRADE)
            if (onlyTrade != null) counts[onlyTrade] = intent.getIntExtra(EXTRA_ONLY_COUNT, 1)
            else job.slots.forEach { counts[it.trade] = it.needed }
            renderSlots()
            renderWages()
            return
        }
        // Calling the same people back: their seats come from them, not from the counter.
        val only = intent.getIntExtra(EXTRA_ONLY_BOOKING, 0)
        val people = job.bookings.orEmpty().filter { it.canRebook && (only == 0 || it.id == only) }
        callBackIds.clear()
        callBackIds.addAll(people.map { it.id })
        val box = binding.postSlots
        box.removeAllViews()
        box.addView(TextView(this).apply {
            text = Lang.t("किसे बुलाना है? जिसे नहीं बुलाना, उसका ✓ हटा दें।", "Who to call? Untick anyone you do not want.")
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        })
        people.forEach { b ->
            box.addView(android.widget.CheckBox(this).apply {
                text = "${b.name ?: "मज़दूर"} · ${b.tradeLabel ?: b.trade.orEmpty()}"
                textSize = 17f
                isChecked = true
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                buttonTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, R.color.brand_color_yellow))
                setOnCheckedChangeListener { _, on ->
                    if (on) callBackIds.add(b.id) else callBackIds.remove(b.id)
                    renderWages()
                }
            })
        }
        binding.postSubmit.text = Lang.t("कल वाले लेबर बुलाएँ", "Call yesterday's workers")
        listOf(binding.postZonesLabel, binding.postZones, binding.postZonesHelp).forEach { it.visibility = android.view.View.GONE }
        renderWages()
    }

    private fun addMicButton() {
        val form = binding.postTitle.parent as? LinearLayout ?: return
        form.addView(TextView(this).apply {
            text = Lang.t("🎤  बोलकर काम डालें", "🎤  Post by voice")
            textSize = 17f
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.day_job_on_green))
            setBackgroundResource(R.drawable.bg_day_job_green_button)
            setPadding(0, DayJobUi.dp(context, 14), 0, DayJobUi.dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = DayJobUi.dp(context, 8); bottomMargin = DayJobUi.dp(context, 4) }
            contentDescription = Lang.t("बोलकर काम डालें", "Post by voice")
            setOnClickListener { startListening() }
        }, 0)
        form.addView(TextView(this).apply {
            text = Lang.t("जैसे: \"कल सुबह 8 बजे 5 हेल्पर चाहिए, 600 रुपये, गोल चौक\"", "e.g. \"5 helpers tomorrow 8 am, 600 rupees, Gol Chowk\"")
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.search_hint))
            setPadding(0, 0, 0, DayJobUi.dp(context, 8))
        }, 1)
    }

    private fun startListening() {
        val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, Lang.t("काम, कितने लोग, मज़दूरी, कब और कहाँ — बोलें", "Say the work, how many, wage, when and where"))
        runCatching { listen.launch(intent) }.onFailure { DayJobUi.toast(this, Lang.t("इस फ़ोन में बोलकर लिखने की सुविधा नहीं है।", "Voice typing is not available on this phone.")) }
    }

    /** Sends what was said to the server and fills the form; the company checks and posts. */
    private fun fillFromVoice(spoken: String) {
        DayJobUi.toast(this, Lang.t("सुना: $spoken", "Heard: $spoken"))
        lifecycleScope.launch {
            when (val result = repository.voice(spoken)) {
                is DayJobOutcome.Ok -> result.data?.let { d ->
                    d.title?.let { binding.postTitle.setText(it) }
                    if (d.slots.isNotEmpty()) {
                        counts.clear()
                        d.slots.forEach { counts[it.trade] = it.count }
                        renderSlots()
                    }
                    d.wagePerDay?.let { binding.postWage.setText(it.toString()) }
                    d.hours?.let { binding.postHours.setSelection((it - 1).coerceIn(0, 11)) }
                    d.startTime?.let { t ->
                        startTime = t
                        binding.postTime.text = DayJobFormat.whenText(LocalDate.now().toString(), t).substringAfter(", ")
                    }
                    d.workDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { date ->
                        workDate = date
                        val group = binding.postDateChips
                        val index = when (date) { LocalDate.now() -> 0; LocalDate.now().plusDays(1) -> 1; else -> 2 }
                        (group.getChildAt(index) as? com.google.android.material.chip.Chip)?.let { chip ->
                            if (index == 2) chip.text = DayJobFormat.whenText(date.toString(), "", LocalDate.now()).substringBefore(",")
                            chip.isChecked = true
                        }
                    }
                    d.description?.let { binding.postDescription.setText(it) }
                    d.areaName?.let { if (siteName.isBlank()) binding.postSite.text = Lang.t("$it — नक्शे पर जगह लगाएँ", "$it — pin the place on map") }
                    DayJobUi.toast(this@DayJobPostActivity, result.message)
                }
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobPostActivity, result)
            }
        }
    }

    private fun setupDates() {
        val group = binding.postDateChips
        val today = LocalDate.now()
        listOf(Lang.t("आज", "Today") to today, Lang.t("कल", "Tomorrow") to today.plusDays(1)).forEach { (label, date) ->
            group.addView(DayJobUi.chip(this, label, false).apply {
                setOnClickListener { workDate = date }
            })
        }
        group.addView(DayJobUi.chip(this, Lang.t("तारीख़ चुनें", "Choose date"), false).apply {
            setOnClickListener {
                val base = workDate ?: today.plusDays(2)
                DatePickerDialog(this@DayJobPostActivity, { _, y, m, d ->
                    workDate = LocalDate.of(y, m + 1, d)
                    text = DayJobFormat.whenText(workDate.toString(), "", LocalDate.now()).substringBefore(",")
                    isChecked = true
                }, base.year, base.monthValue - 1, base.dayOfMonth).apply {
                    datePicker.minDate = System.currentTimeMillis() - 1000
                    datePicker.maxDate = System.currentTimeMillis() + 14L * 24 * 3600 * 1000
                }.show()
            }
        })
    }

    private fun pickTime() {
        val parts = startTime?.split(":")?.mapNotNull { it.toIntOrNull() }
        TimePickerDialog(this, { _, h, m ->
            startTime = "%02d:%02d".format(h, m)
            binding.postTime.text = DayJobFormat.whenText(LocalDate.now().toString(), startTime!!).substringAfter(", ")
        }, parts?.getOrNull(0) ?: 8, parts?.getOrNull(1) ?: 0, false).show()
    }

    /** One row per trade with − count +, so a company can ask for 5 masons and 10 helpers. */
    private fun renderSlots() {
        val box = binding.postSlots
        box.removeAllViews()
        trades.forEach { trade ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(DayJobUi.dp(context, 10), DayJobUi.dp(context, 4), DayJobUi.dp(context, 4), DayJobUi.dp(context, 4))
            }
            val label = TextView(this).apply {
                text = trade.label
                textSize = 15f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val count = TextView(this).apply {
                textSize = 18f
                gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                minWidth = DayJobUi.dp(context, 36)
            }
            fun show() {
                val n = counts[trade.key] ?: 0
                count.text = n.toString()
                val on = n > 0
                val color = ContextCompat.getColor(this, if (on) R.color.brand_color_yellow else R.color.search_hint)
                count.setTextColor(color)
                label.setTextColor(ContextCompat.getColor(this, if (on) R.color.text_primary else R.color.search_hint))
            }
            fun stepper(sign: String, delta: Int) = TextView(this).apply {
                text = sign
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                setBackgroundResource(R.drawable.bg_day_job_pill)
                layoutParams = LinearLayout.LayoutParams(DayJobUi.dp(context, 42), DayJobUi.dp(context, 38))
                setOnClickListener {
                    counts[trade.key] = ((counts[trade.key] ?: 0) + delta).coerceIn(0, 200)
                    show()
                    loadWageHint()
                    renderWages()
                }
            }
            row.addView(label)
            row.addView(stepper("−", -1))
            row.addView(count)
            row.addView(stepper("+", 1))
            show()
            box.addView(row)
        }
    }

    /** The trades this post is for: the counted ones, or those of the people being called back. */
    private fun tradesInPlay(): List<String> = if (callBack)
        fromJob?.bookings.orEmpty().filter { it.id in callBackIds }.mapNotNull { it.trade }.distinct()
    else counts.filterValues { it > 0 }.keys.toList()

    /** With two or more trades, each gets its own wage box; left empty it pays the wage above. */
    private fun renderWages() {
        val box = binding.postWages
        box.removeAllViews()
        val inPlay = tradesInPlay()
        box.visibility = if (inPlay.size > 1) android.view.View.VISIBLE else android.view.View.GONE
        if (inPlay.size < 2) return
        box.addView(TextView(this).apply {
            text = Lang.t("हर काम की अलग मज़दूरी (ख़ाली छोड़ें तो ऊपर वाली लगेगी)", "Wage per work type (blank uses the one above)")
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.search_hint))
            setPadding(0, DayJobUi.dp(context, 10), 0, DayJobUi.dp(context, 4))
        })
        inPlay.forEach { trade ->
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = trades.firstOrNull { it.key == trade }?.label ?: trade
                    textSize = 16f
                    setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(android.widget.EditText(context).apply {
                    DayJobUi.readable(this)
                    hint = "₹ " + (binding.postWage.text.toString().ifBlank { "600" })
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    filters = arrayOf(android.text.InputFilter.LengthFilter(4))
                    tradeWages[trade]?.let { setText(it.toString()) }
                    layoutParams = LinearLayout.LayoutParams(DayJobUi.dp(context, 120), LinearLayout.LayoutParams.WRAP_CONTENT)
                    addTextChangedListener(object : android.text.TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                        override fun afterTextChanged(s: android.text.Editable?) {
                            s.toString().toIntOrNull()?.let { tradeWages[trade] = it } ?: tradeWages.remove(trade)
                        }
                    })
                })
            })
        }
    }

    /** "Helper usually gets ₹600–₹650 a day in Raipur" for the first trade asked for. */
    private fun loadWageHint() {
        val trade = counts.entries.firstOrNull { it.value > 0 }?.key
        if (trade == hintFor) return
        hintFor = trade
        if (trade == null) {
            binding.postWageHint.visibility = android.view.View.GONE
            return
        }
        lifecycleScope.launch {
            val hint = (repository.wageHint(trade, district) as? DayJobOutcome.Ok)?.data
            if (hintFor != trade) return@launch
            binding.postWageHint.visibility = if (hint == null) android.view.View.GONE else android.view.View.VISIBLE
            binding.postWageHint.text = hint?.let { DayJobFormat.wageHintText(it.label, it.low, it.high, it.district) }
        }
    }

    private fun renderPhotos() {
        val box = binding.postPhotos
        box.removeAllViews()
        val size = DayJobUi.dp(this, 68)
        photos.forEachIndexed { index, file ->
            box.addView(FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = DayJobUi.dp(context, 8) }
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
                    clipToOutline = true
                    setBackgroundResource(R.drawable.bg_day_job_card)
                })
                setOnClickListener {
                    photos.removeAt(index)
                    renderPhotos()
                }
            })
        }
        if (photos.size < 4) {
            box.addView(TextView(this).apply {
                text = Lang.t("+\nफ़ोटो", "+\nPhoto")
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.brand_color_yellow))
                setBackgroundResource(R.drawable.bg_free_job_map_button)
                layoutParams = LinearLayout.LayoutParams(size, size)
                setOnClickListener { addPhoto() }
            })
        }
    }

    private fun shrink(uri: Uri): File? = DayJobUi.shrinkPhoto(this, uri)

    private fun draft(): DayJobDraft? {
        val title = binding.postTitle.text.toString().trim()
        val inPlay = tradesInPlay()
        val own = if (inPlay.size > 1) tradeWages.filterKeys { it in inPlay } else emptyMap()
        // No wage for all but one for every trade: the lowest stands as the job's wage.
        val wage = binding.postWage.text.toString().toIntOrNull()
            ?: own.values.minOrNull()?.takeIf { own.keys.containsAll(inPlay) }
        val slots = if (callBack) fromJob?.bookings.orEmpty().filter { it.id in callBackIds }
            .groupingBy { it.trade.orEmpty() }.eachCount()
        else counts.filterValues { it > 0 }
        val errors = DayJobFormat.postErrors(title, slots, wage, workDate != null, startTime != null, lat != null)
        if (errors.isNotEmpty()) {
            AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
                .setTitle(Lang.t("पहले यह भरें", "Fill this first"))
                .setMessage(errors.joinToString("\n") { "• $it" })
                .setPositiveButton(Lang.t("ठीक है", "OK"), null)
                .show()
            return null
        }
        return DayJobDraft(
            title = title,
            slots = slots,
            wagePerDay = wage!!,
            workDate = workDate.toString(),
            startTime = startTime!!,
            hours = binding.postHours.selectedItemPosition + 1,
            areaName = siteName,
            latitude = lat!!,
            longitude = lng!!,
            description = binding.postDescription.text.toString().trim(),
            photos = photos.toList(),
            repostedFromId = fromJob?.id,
            slotWages = own.filterValues { it != wage },
            zoneIds = pickedZones.keys.toList(),
        )
    }

    /** Zones nearest the site first, with how many workers stand there; up to [MAX_ZONES]. */
    private fun pickZones() {
        binding.postZones.isEnabled = false
        lifecycleScope.launch {
            val result = repository.zones(lat, lng)
            binding.postZones.isEnabled = true
            val zones = (result as? DayJobOutcome.Ok)?.data?.zones.orEmpty()
            if (result is DayJobOutcome.Fail) return@launch DayJobUi.toast(this@DayJobPostActivity, result.message)
            if (zones.isEmpty()) return@launch DayJobUi.toast(this@DayJobPostActivity, Lang.t("अभी कोई चौक नहीं बना है।", "No chowks yet."))
            val labels = zones.map { z ->
                listOfNotNull(z.name, z.distanceKm?.let { DayJobFormat.distanceText(it) }, z.workersCount?.let { Lang.t("$it लेबर", "$it workers") }).joinToString(" · ")
            }.toTypedArray()
            val checked = zones.map { it.id in pickedZones }.toBooleanArray()
            val chosen = linkedMapOf<Int, String>().apply { putAll(pickedZones) }
            AlertDialog.Builder(this@DayJobPostActivity, R.style.Theme_Rojgaarwaala_AlertDialog)
                .setTitle(Lang.t("किस चौक पर ख़बर भेजें? ($MAX_ZONES तक)", "Alert which chowk? (up to $MAX_ZONES)"))
                .setMultiChoiceItems(labels, checked) { dialog, which, on ->
                    val z = zones[which]
                    if (on && chosen.size >= MAX_ZONES) {
                        (dialog as AlertDialog).listView.setItemChecked(which, false)
                        checked[which] = false
                        DayJobUi.toast(this@DayJobPostActivity, Lang.t("$MAX_ZONES चौक से ज़्यादा नहीं चुन सकते।", "You cannot pick more than $MAX_ZONES chowks."))
                        return@setMultiChoiceItems
                    }
                    if (on) chosen[z.id] = z.name else chosen.remove(z.id)
                }
                .setPositiveButton(Lang.t("ठीक है", "OK")) { _, _ ->
                    pickedZones.clear()
                    pickedZones.putAll(chosen)
                    showZones()
                }
                .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
                .show()
        }
    }

    private fun showZones() {
        binding.postZones.text = pickedZones.values.joinToString(", ")
    }

    private fun preview() {
        val draft = draft() ?: return
        if (callBack) {
            AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
                .setTitle(Lang.t("${callBackIds.size} लेबर को बुलाएँ?", "Call ${callBackIds.size} workers?"))
                .setMessage(Lang.t("${draft.title}\n${DayJobFormat.wageText(draft.wagePerDay)} · ${DayJobFormat.whenText(draft.workDate, draft.startTime)}\n\nहर लेबर को 1 घंटे तक यह काम सिर्फ़ उसके लिए दिखेगा।", "${draft.title}\n${DayJobFormat.wageText(draft.wagePerDay)} · ${DayJobFormat.whenText(draft.workDate, draft.startTime)}\n\nFor 1 hour only these workers will see this job."))
                .setPositiveButton(Lang.t("बुलाएँ", "Call")) { _, _ -> callBackAll(draft) }
                .setNegativeButton(Lang.t("बदलें", "Edit"), null)
                .show()
            return
        }
        val who = draft.slots.entries.joinToString(", ") { (key, n) -> "$n ${trades.firstOrNull { it.key == key }?.label ?: key}" }
        val summary = listOf(
            draft.title,
            Lang.t("मज़दूर: $who", "Workers: $who"),
            Lang.t("मज़दूरी: ", "Wage: ") + if (draft.slotWages.isEmpty()) DayJobFormat.wageText(draft.wagePerDay)
            else draft.slots.keys.joinToString(", ") { key -> "${trades.firstOrNull { it.key == key }?.label ?: key} ₹${draft.slotWages[key] ?: draft.wagePerDay}" },
            Lang.t("कब: ${DayJobFormat.whenText(draft.workDate, draft.startTime)} · ${draft.hours} घंटे", "When: ${DayJobFormat.whenText(draft.workDate, draft.startTime)} · ${draft.hours} hours"),
            "कहाँ: ${draft.areaName.ifBlank { "नक्शे पर लगा दी" }}",
            Lang.t("फ़ोटो: ${draft.photos.size}", "Photos: ${draft.photos.size}"),
        ).plus(if (pickedZones.isEmpty()) emptyList() else listOf(Lang.t("चौक: ", "Chowk: ") + pickedZones.values.joinToString(", ")))
            .joinToString("\n")
        AlertDialog.Builder(this, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("यह काम डालें?", "Post this job?"))
            .setMessage(summary + Lang.t("\n\nपास के मज़दूरों को ख़बर जाएगी", "\n\nNearby workers will be alerted") + (if (pickedZones.isEmpty()) "।" else Lang.t(", और चुने हुए चौक के लेबर को भी।", ", and workers at the chosen chowks too.")) + coinLine(draft.slots.values.sum()))
            .setPositiveButton(Lang.t("काम डालें", "Post job")) { _, _ -> publish(draft) }
            .setNegativeButton(Lang.t("बदलें", "Edit"), null)
            .show()
    }

    /** Coins per worker and what the company can use now; the post confirm says what will be held. */
    private var coinRate = 1
    private var coinsAvailable: Int? = null

    private fun coinLine(seats: Int): String {
        val need = coinRate * seats
        if (need <= 0) return ""
        val have = coinsAvailable?.let { Lang.t(" (आपके पास $it)", " (you have $it)") }.orEmpty()
        return Lang.t(
            "\n\n🪙 इस काम पर $need coin लगेंगे$have। हर मज़दूर पर $coinRate coin, काम पूरा होने पर ही कटेंगे। काम रद्द हुआ तो नहीं कटेंगे।",
            "\n\n🪙 This job holds $need coins$have: $coinRate per worker, cut only when the work is done. Not cut if the job is cancelled.",
        )
    }

    private fun callBackAll(draft: DayJobDraft) {
        binding.postSubmit.isEnabled = false
        binding.postSubmit.text = Lang.t("भेज रहे हैं…", "Sending…")
        lifecycleScope.launch {
            val people = fromJob?.bookings.orEmpty().associateBy { it.id }
            val results = callBackIds.toList().map {
                val pay = draft.slotWages[people[it]?.trade] ?: draft.wagePerDay
                repository.rebook(it, draft.workDate, draft.startTime, pay, draft.title, draft.description, draft.hours)
            }
            binding.postSubmit.isEnabled = true
            binding.postSubmit.text = Lang.t("कल वाले लेबर बुलाएँ", "Call yesterday's workers")
            val failed = results.firstOrNull { it is DayJobOutcome.Fail } as? DayJobOutcome.Fail
            if (failed != null) {
                DayJobUi.failed(this@DayJobPostActivity, failed)
                if (results.none { it is DayJobOutcome.Ok }) return@launch
            } else {
                DayJobUi.toast(this@DayJobPostActivity, Lang.t("${results.size} लेबर को ख़बर भेजी। 1 घंटे तक काम उन्हीं के लिए है।", "Alert sent to ${results.size} workers. The job is theirs for 1 hour."))
            }
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun publish(draft: DayJobDraft) {
        binding.postSubmit.isEnabled = false
        binding.postSubmit.text = Lang.t("डाल रहे हैं…", "Posting…")
        lifecycleScope.launch {
            val result = repository.create(draft)
            binding.postSubmit.isEnabled = true
            binding.postSubmit.text = Lang.t("देखें और डालें", "Review and post")
            when (result) {
                is DayJobOutcome.Ok -> {
                    DayJobUi.toast(this@DayJobPostActivity, result.message)
                    // Open jobs show the alert going out; one still in review goes to its page.
                    result.data?.let {
                        startActivity(if (it.status == "open") DayJobSearchingActivity.intent(this@DayJobPostActivity, it.id)
                        else DayJobDetailActivity.intent(this@DayJobPostActivity, it.id))
                    }
                    posted = true
                    savedPrefs().edit().remove(KEY_SAVED).apply()
                    setResult(RESULT_OK)
                    finish()
                }
                is DayJobOutcome.Fail -> DayJobUi.failed(this@DayJobPostActivity, result)
            }
        }
    }

    companion object {
        private const val MAX_ZONES = 5
        private const val KEY_SAVED = "saved_form"

        private const val EXTRA_FROM_JOB = "from_job"
        private const val EXTRA_CALL_BACK = "call_back"
        private const val EXTRA_ONLY_BOOKING = "only_booking"
        private const val EXTRA_ONLY_TRADE = "only_trade"
        private const val EXTRA_ONLY_COUNT = "only_count"

        /** The form filled from [jobId] for just the [count] empty seats of [trade], starting soon. */
        fun emptySeats(context: android.content.Context, jobId: Int, trade: String, count: Int) =
            again(context, jobId, callBack = false).putExtra(EXTRA_ONLY_TRADE, trade).putExtra(EXTRA_ONLY_COUNT, count)

        /** The form filled from [jobId]: for new people, or to call back its workers ([onlyBooking] = just one). */
        fun again(context: android.content.Context, jobId: Int, callBack: Boolean, onlyBooking: Int = 0) =
            Intent(context, DayJobPostActivity::class.java)
                .putExtra(EXTRA_FROM_JOB, jobId).putExtra(EXTRA_CALL_BACK, callBack).putExtra(EXTRA_ONLY_BOOKING, onlyBooking)
    }
}
