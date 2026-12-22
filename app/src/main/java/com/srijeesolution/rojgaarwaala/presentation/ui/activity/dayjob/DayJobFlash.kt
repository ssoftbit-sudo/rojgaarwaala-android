package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJob
import com.srijeesolution.rojgaarwaala.utils.DayJobFormat
import com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker

/**
 * New work pops up as big Job Cards over the screen, one per job; the worker swipes
 * to the next. A new job has "हाँ" and "ना"; a job the leader picked them for has
 * "जाऊँगा" and "नहीं जाऊँगा". Each card shows once.
 */
object DayJobFlash {

    /** Sent inside the app when a new-job or team-pick push arrives. */
    const val ACTION_NEW_WORK = "com.srijeesolution.rojgaarwaala.DAY_JOB_NEW_WORK"
    /** Any 1 Day Job push: open screens fetch again so the next step shows at once. */
    const val ACTION_CHANGED = "com.srijeesolution.rojgaarwaala.DAY_JOB_CHANGED"

    private const val PREFS = "day_job"
    private const val KEY_SEEN = "flash_seen"

    class Actions(
        val onYes: (DayJob) -> Unit,
        val onNo: (DayJob) -> Unit,
        val onTeamYes: (DayJob) -> Unit,
        val onTeamNo: (DayJob) -> Unit,
        val onOpen: (DayJob) -> Unit,
    )

    /** New jobs to flash: open to the worker, not answered, not shown before. Team asks first. */
    fun pick(context: Context, nearby: List<DayJob>, mine: List<DayJob>): List<DayJob> {
        val seen = seen(context)
        val asks = mine.filter { it.myBooking?.teamAsk == true && "t${it.id}" !in seen }
        val fresh = nearby.filter {
            it.myBooking == null && !it.rejectedByMe && it.isAccepting && it.canTakeFrom == null && "n${it.id}" !in seen
        }
        return asks + fresh.filter { f -> asks.none { it.id == f.id } }
    }

    private fun seen(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_SEEN, emptySet()).orEmpty()

    private fun markSeen(context: Context, job: DayJob) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Keep the list short; old ids no longer come back.
        val next = (seen(context) + key(job)).toList().takeLast(300).toSet()
        prefs.edit().putStringSet(KEY_SEEN, next).apply()
    }

    private fun key(job: DayJob) = if (job.myBooking?.teamAsk == true) "t${job.id}" else "n${job.id}"

    /**
     * [title] "नया काम" for fresh alerts; the nearby page passes its own title and
     * [remember] false, so browsing does not stop a job flashing later.
     *
     * Royal layout: a deep-green screen, "N नए काम आए" with "1 / N", one white card at a
     * time with the next ones peeking behind it, dots and an "अगला: ₹…" button, and the big
     * answer buttons at the bottom for the card in front. "ना" moves on to the next card.
     */
    fun show(context: Context, jobs: List<DayJob>, actions: Actions, title: String? = null, remember: Boolean = true): Dialog? {
        if (jobs.isEmpty()) return null
        val dialog = Dialog(context, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dp = { v: Int -> DayJobUi.dp(context, v) }
        val gold = ContextCompat.getColor(context, R.color.royal_gold)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0A2E22.toInt(), 0xFF0F4D3A.toInt(), 0xFF177A5A.toInt()),
            )
            // Clear of the status bar and the gesture bar.
            setPadding(0, dp(48), 0, dp(40))
            setOnClickListener { }
        }
        val list = jobs.toMutableList()
        var current = 0

        val heading = text(context, "", 19f, R.color.royal_gold, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val count = pill(context, "").apply { (layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(8) }
        root.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(16), dp(12))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_royal_bell)
                setColorFilter(gold)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            addView(heading)
            addView(count)
            addView(pill(context, "✕").apply {
                contentDescription = Lang.t("बंद करें", "Close")
                setOnClickListener { dialog.dismiss() }
            })
        })

        val pager = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val dots = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val next = pill(context, "")
        val hint = text(context, Lang.t("← बाएँ खिसकाएँ: अगला काम", "← Swipe left: next job"), 12f, R.color.royal_gold).apply {
            gravity = Gravity.CENTER
            alpha = 0.85f
            setPadding(0, dp(6), 0, 0)
        }
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        lateinit var adapter: RecyclerView.Adapter<RecyclerView.ViewHolder>
        lateinit var show: (Int) -> Unit

        fun answered(job: DayJob, then: (DayJob) -> Unit) {
            val at = list.indexOfFirst { it.id == job.id }
            if (at >= 0) {
                list.removeAt(at)
                adapter.notifyItemRemoved(at)
                // Cards before it lose one card behind them.
                adapter.notifyItemRangeChanged(0, list.size)
            }
            if (list.isEmpty()) dialog.dismiss() else show(at.coerceAtMost(list.size - 1).coerceAtLeast(0))
            then(job)
        }
        val wrapped = Actions(
            onYes = { answered(it, actions.onYes) },
            onNo = { answered(it, actions.onNo) },
            onTeamYes = { answered(it, actions.onTeamYes) },
            onTeamNo = { answered(it, actions.onTeamNo) },
            onOpen = { dialog.dismiss(); actions.onOpen(it) },
        )

        show = { at ->
            current = at
            val many = list.size > 1
            heading.text = title ?: if (many) Lang.t("${list.size} नए काम आए", "${list.size} new jobs") else Lang.t("नया काम आया!", "New job!")
            count.text = "${at + 1} / ${list.size}"
            count.visibility = if (many) View.VISIBLE else View.GONE
            dots.removeAllViews()
            if (many) list.indices.take(8).forEach { i ->
                dots.addView(View(context).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(if (i == at) gold else 0x73FFFFFF)
                    }
                    layoutParams = LinearLayout.LayoutParams(if (i == at) dp(20) else dp(8), dp(8)).apply { marginEnd = dp(5) }
                })
            }
            val following = list.getOrNull(at + 1)
            next.visibility = if (following != null) View.VISIBLE else View.GONE
            next.text = following?.let { Lang.t("अगला: ₹${it.wagePerDay} · ${it.title.take(14)} ›", "Next: ₹${it.wagePerDay} · ${it.title.take(14)} ›") }.orEmpty()
            hint.visibility = if (many) View.VISIBLE else View.GONE
            buttons.removeAllViews()
            list.getOrNull(at)?.let { answerButtons(context, buttons, it, wrapped) }
            if (remember) list.getOrNull(at)?.let { markSeen(context, it) }
        }
        next.setOnClickListener { if (current + 1 < list.size) pager.smoothScrollToPosition(current + 1) }

        adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = list.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                object : RecyclerView.ViewHolder(ScrollView(parent.context).apply {
                    layoutParams = RecyclerView.LayoutParams(parent.width.takeIf { it > 0 } ?: ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    isVerticalScrollBarEnabled = false
                }) {}

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val scroll = holder.itemView as ScrollView
                scroll.removeAllViews()
                scroll.addView(page(context, list[position], behind = (list.size - 1 - position).coerceAtMost(2), actions = wrapped))
            }
        }
        pager.adapter = adapter
        PagerSnapHelper().attachToRecyclerView(pager)
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) DayJobSpeaker.stop()
                if (state == RecyclerView.SCROLL_STATE_IDLE) {
                    (rv.layoutManager as LinearLayoutManager).findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 && it != current }?.let { show(it) }
                }
            }
        })
        root.addView(pager)
        root.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
            addView(dots, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(next)
        })
        root.addView(hint)
        root.addView(buttons)
        dialog.setContentView(root)
        dialog.setOnDismissListener { DayJobSpeaker.stop() }
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        // Green under the status bar too, not a black band.
        dialog.window?.let { w ->
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
            androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightStatusBars = false
        }
        show(0)
        // Read the first card aloud, like the alert does.
        if (remember) DayJobSpeaker.speak(context, spokenIntro(list[0], list.size))
        return dialog
    }

    private fun spokenIntro(job: DayJob, total: Int = 1): String = DayJobFormat.forSpeech(job,
        if (job.myBooking?.teamAsk == true) "${job.myBooking.leaderName ?: "लीडर"} ने आपको काम के लिए चुना है। ${job.title}। जाऊँगा या नहीं जाऊँगा दबाइए।"
        else (if (total > 1) "आपके लिए $total नए काम आए हैं। पहला: " else "आपके लिए नया काम आया है। ") + "${job.title}, ${job.wagePerDay} रुपये रोज़।")

    /** The big buttons under the cards, for the job in front. */
    private fun answerButtons(context: Context, into: LinearLayout, job: DayJob, actions: Actions) {
        val dp = { v: Int -> DayJobUi.dp(context, v) }
        fun note(value: String) = into.addView(text(context, value, 15f, R.color.royal_gold, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(4))
        })
        when {
            job.myBooking?.teamAsk == true -> {
                into.addView(bigButton(context, Lang.t("✅  हाँ, जाऊँगा", "✅  Yes, I will go"), gold = true) { actions.onTeamYes(job) })
                into.addView(bigButton(context, Lang.t("नहीं जाऊँगा", "Not going"), gold = false) { actions.onTeamNo(job) })
            }
            job.myBooking != null -> note(Lang.t("✅ यह काम आपका बुक है", "✅ This job is booked for you"))
            !job.isAccepting || job.canTakeFrom != null -> note(if (job.isAccepting) Lang.t("यह काम अभी नहीं ले सकते। पूरी जानकारी देखें।", "You cannot take this job now. See full details.") else Lang.t("इस काम के लिए अब मज़दूर नहीं लिए जा रहे।", "This job is no longer taking workers."))
            job.teamTurn != null -> into.addView(bigButton(context, Lang.t("👥  टीम की बारी: खोलें", "👥  Team turn: open"), gold = true) { actions.onOpen(job) })
            job.rejectedByMe -> {
                note(Lang.t("आपने इसे मना किया था, जगह अब भी खाली है", "You declined this, but a place is still open"))
                into.addView(bigButton(context, Lang.t("✅  हाँ, अब जाऊँगा", "✅  Yes, I will go now"), gold = true) { actions.onYes(job) })
            }
            else -> {
                into.addView(bigButton(context, Lang.t("✅  हाँ, जाऊँगा", "✅  Yes, I will go"), gold = true) { actions.onYes(job) })
                into.addView(bigButton(context, Lang.t("नहीं जाऊँगा", "Not going"), gold = false) { actions.onNo(job) })
                into.addView(text(context, Lang.t("\"नहीं\" पर अगला काम अपने-आप आएगा", "\"Not going\" shows the next job"), 12f, R.color.royal_gold).apply {
                    gravity = Gravity.CENTER
                    alpha = 0.85f
                    setPadding(0, dp(8), 0, 0)
                })
                val coins = job.workerCoinCost ?: 0
                if (coins > 0) into.addView(text(context, Lang.t("🪙 $coins coin लगेगा · काम पूरा होने पर ही कटेगा", "🪙 $coins coin · cut only when the work is done"), 13f, R.color.royal_gold, bold = true).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, 0)
                })
            }
        }
    }

    private fun bigButton(context: Context, label: String, gold: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = if (gold) 20f else 17f
        setTypeface(typeface, Typeface.BOLD)
        setBackgroundResource(R.drawable.bg_royal_choice_glass)
        isSelected = gold
        setTextColor(if (gold) ContextCompat.getColor(context, R.color.royal_on_gold) else android.graphics.Color.WHITE)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, DayJobUi.dp(context, if (gold) 62 else 52)).apply { topMargin = DayJobUi.dp(context, 10) }
        setOnClickListener { onClick() }
    }

    private fun pill(context: Context, label: String) = TextView(context).apply {
        text = label
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(android.graphics.Color.WHITE)
        setBackgroundResource(R.drawable.bg_royal_chip_glass)
        val dp = { v: Int -> DayJobUi.dp(context, v) }
        setPadding(dp(12), dp(7), dp(12), dp(7))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** One white job card; [behind] cards still to come peek out on its right. */
    private fun page(context: Context, job: DayJob, behind: Int, actions: Actions): View {
        val dp = { v: Int -> DayJobUi.dp(context, v) }
        val teamAsk = job.myBooking?.teamAsk == true
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(android.graphics.Color.WHITE)
            }
            job.photos.firstOrNull()?.let { url ->
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)).apply { topMargin = dp(12) }
                    Glide.with(context).load(url).into(this)
                    setOnClickListener { DayJobUi.showPhoto(context, url) }
                })
            }
            if (teamAsk) {
                addView(text(context, "${job.myBooking?.leaderName ?: "आपके लीडर"} ने आपको चुना है", 16f, R.color.royal_green, bold = true).apply { setPadding(0, dp(12), 0, 0) })
            }
            addView(text(context, job.title, 22f, R.color.text_primary, bold = true).apply { setPadding(0, dp(12), 0, dp(2)) })
            addView(TextView(context).apply {
                text = android.text.SpannableStringBuilder().apply {
                    append("₹${job.wagePerDay}")
                    setSpan(android.text.style.AbsoluteSizeSpan(dp(34)), 0, length, 0)
                    setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                    append(Lang.t("  / दिन", "  / day"))
                }
                setTextColor(ContextCompat.getColor(context, R.color.royal_green))
                textSize = 15f
                setPadding(0, 0, 0, dp(8))
            })
            // कब / कहाँ / कंपनी, each with a soft icon chip, as in design 8m.
            addView(fact(context, R.drawable.ic_royal_clock, Lang.t("कब", "When"),
                DayJobFormat.whenText(job.workDate, job.startTime) + Lang.t(" · ${job.hours} घंटे", " · ${job.hours} hours")))
            addView(fact(context, R.drawable.ic_royal_pin, Lang.t("कहाँ", "Where"),
                listOfNotNull(job.place.ifBlank { job.areaName ?: job.location }, job.distanceKm?.let { DayJobFormat.distanceText(it) }).joinToString(" · ")))
            addView(fact(context, R.drawable.ic_royal_star, Lang.t("कंपनी", "Company"), job.company.name))
            addView(text(context, DayJobFormat.seatsLeftText(job), 13f, R.color.search_hint).apply { setPadding(0, dp(10), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, 0)
                addView(text(context, Lang.t("🔊 सुनें", "🔊 Listen"), 15f, R.color.royal_green, bold = true).apply {
                    setPadding(dp(4), dp(8), dp(12), dp(8))
                    DayJobSpeaker.bindPlayPause(context, this) { DayJobFormat.spokenCard(job, DayJobFormat.jobCardFacts(job)) }
                })
                addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                addView(text(context, Lang.t("पूरी जानकारी ›", "Full details ›"), 15f, R.color.royal_gold_deep, bold = true).apply {
                    setPadding(dp(12), dp(8), dp(4), dp(8))
                    setOnClickListener { actions.onOpen(job) }
                })
            })
        }
        // The card with up to two lighter edges behind it, like a small deck.
        return android.widget.FrameLayout(context).apply {
            setPadding(dp(20), dp(4), dp(20), dp(4))
            if (behind >= 2) addView(edge(context, 0x59FFFFFF), android.widget.FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).apply { topMargin = dp(18); bottomMargin = dp(18) })
            if (behind >= 1) addView(edge(context, 0x99FFFFFF.toInt()), android.widget.FrameLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).apply { topMargin = dp(9); bottomMargin = dp(9); marginEnd = dp(8) })
            addView(card, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(behind.coerceAtMost(2) * 8) })
        }
    }

    private fun fact(context: Context, icon: Int, label: String, value: String) = LinearLayout(context).apply {
        val dp = { v: Int -> DayJobUi.dp(context, v) }
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(10), 0, 0)
        addView(ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(ContextCompat.getColor(context, R.color.royal_green))
            setBackgroundResource(R.drawable.bg_royal_icon_soft)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(context, label, 12f, R.color.search_hint))
            addView(text(context, value, 16f, R.color.text_primary, bold = true))
        })
    }

    private fun edge(context: Context, color: Int) = View(context).apply {
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = DayJobUi.dp(context, 20).toFloat()
            setColor(color)
        }
    }

    private fun text(context: Context, value: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(ContextCompat.getColor(context, color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
}
