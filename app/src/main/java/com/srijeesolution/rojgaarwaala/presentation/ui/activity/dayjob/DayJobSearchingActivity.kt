package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJob
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shown right after the company posts or rebooks: rings spread out while the alert goes
 * 3 → 5 → 10 km, with how many workers were told; the moment someone takes a seat their
 * photo and details flash up.
 */
@AndroidEntryPoint
class DayJobSearchingActivity : AppCompatActivity() {

    @Inject lateinit var repository: DayJobRepository

    private val jobId get() = intent.getIntExtra(EXTRA_ID, 0)
    private val shown = mutableSetOf<Int>()
    private var first = true
    private var poll: Job? = null

    private lateinit var told: TextView
    private lateinit var coming: TextView
    private lateinit var steps: LinearLayout
    private lateinit var people: LinearLayout
    private lateinit var rings: Rings

    private val changed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val white = ContextCompat.getColor(this, R.color.day_job_card_2)
        val yellow = ContextCompat.getColor(this, R.color.brand_color_yellow)
        val pad = DayJobUi.dp(this, 20)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad * 2, pad, pad)
        }
        rings = Rings(this, yellow)
        page.addView(rings, LinearLayout.LayoutParams(DayJobUi.dp(this, 220), DayJobUi.dp(this, 220)))
        told = TextView(this).apply {
            textSize = 20f
            setTextColor(white)
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            text = Lang.t("पास के मज़दूरों को ख़बर भेज रहे हैं…", "Alerting nearby workers…")
        }
        page.addView(told)
        coming = TextView(this).apply {
            textSize = 16f
            setTextColor(yellow)
            gravity = Gravity.CENTER
            setPadding(0, DayJobUi.dp(context, 8), 0, DayJobUi.dp(context, 12))
        }
        page.addView(coming)
        steps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(steps, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        people = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(people, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        page.addView(TextView(this).apply {
            text = Lang.t("काम देखें", "View job")
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.black))
            setBackgroundResource(R.drawable.bg_brand_button)
            setPadding(0, DayJobUi.dp(context, 14), 0, DayJobUi.dp(context, 14))
            setOnClickListener {
                startActivity(DayJobDetailActivity.intent(this@DayJobSearchingActivity, jobId))
                finish()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = DayJobUi.dp(this@DayJobSearchingActivity, 20) })
        setContentView(ScrollView(this).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.black))
            isFillViewport = true
            addView(page)
        })
        ContextCompat.registerReceiver(this, changed, IntentFilter(DayJobFlash.ACTION_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStart() {
        super.onStart()
        rings.start()
        poll = lifecycleScope.launch {
            while (isActive) {
                refresh()
                delay(POLL_MS)
            }
        }
    }

    override fun onStop() {
        poll?.cancel()
        rings.stop()
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(changed) }
        super.onDestroy()
    }

    private fun refresh() {
        lifecycleScope.launch {
            val job = (repository.show(jobId) as? DayJobOutcome.Ok)?.data ?: return@launch
            render(job)
        }
    }

    private fun render(job: DayJob) {
        val full = job.neededTotal > 0 && job.filledTotal >= job.neededTotal
        told.text = when {
            full -> Lang.t("🎉 सारे मज़दूर मिल गए", "🎉 All workers found")
            job.notifiedCount > 0 -> Lang.t("ये काम पास के ${job.notifiedCount} लोगों को भेज दिया गया है", "This job was sent to ${job.notifiedCount} people nearby")
            first -> Lang.t("पास के मज़दूरों को ख़बर भेज रहे हैं…", "Alerting nearby workers…")
            else -> Lang.t("${job.radiusKm} km में अभी कोई खाली मज़दूर नहीं मिला। दूरी बढ़ाकर फिर भेजेंगे।", "No free workers within ${job.radiusKm} km yet. We will widen the area and send again.")
        }
        coming.text = Lang.t("आ रहे हैं: ${job.filledTotal}/${job.neededTotal}", "Coming: ${job.filledTotal}/${job.neededTotal}")
        if (full) rings.stop()
        renderSteps(job.radiusKm)
        // Booked seats only, not someone still inside their 4 minutes.
        val booked = job.bookings.orEmpty().filter { it.status == "accepted" && !it.onHold }
        booked.filter { it.id !in shown }.forEach { b ->
            shown += b.id
            people.addView(card(b), 0)
            if (!first) DayJobSpeaker.speak(this, "${b.name ?: "एक मज़दूर"} ने काम ले लिया।")
        }
        first = false
    }

    private fun renderSteps(radius: Int) {
        steps.removeAllViews()
        listOf(3 to Lang.t("अभी", "Now"), 5 to Lang.t("1 मिनट बाद", "In 1 min"), 10 to Lang.t("20 मिनट बाद", "In 20 min")).forEach { (km, whenText) ->
            val done = radius >= km
            steps.addView(TextView(this).apply {
                text = "${if (done) "●" else "○"}  $km km तक · $whenText"
                textSize = 15f
                setTextColor(ContextCompat.getColor(context, if (done) R.color.day_job_green else R.color.search_hint))
                setPadding(0, DayJobUi.dp(context, 4), 0, DayJobUi.dp(context, 4))
            })
        }
    }

    /** Who just took a seat: photo, name, work and stars, popping in. */
    private fun card(b: com.srijeesolution.rojgaarwaala.data.remote.model.DayJobBooking): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_day_job_card)
            val p = DayJobUi.dp(context, 12)
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = DayJobUi.dp(context, 10) }
        }
        val size = DayJobUi.dp(this, 56)
        row.addView(ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = DayJobUi.dp(context, 12) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (b.workerPhoto != null) Glide.with(this).load(b.workerPhoto).circleCrop().into(this)
            else setImageResource(R.mipmap.ic_launcher)
        })
        val facts = listOfNotNull(
            b.tradeLabel,
            DayJobUi.ratingText(b.workerRatingAvg, b.workerRatingCount).ifBlank { null },
            b.workerAge?.let { Lang.t("$it साल", "$it yrs") },
            b.workerExperienceYears?.let { Lang.t("$it साल का अनुभव", "$it years experience") },
        ).joinToString(" · ")
        row.addView(TextView(this).apply {
            text = "✅ ${b.name ?: "मज़दूर"} ने काम ले लिया\n$facts"
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.day_job_card_2))
        })
        if (!first) {
            row.scaleX = 0.6f
            row.scaleY = 0.6f
            row.alpha = 0f
            row.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(450).setInterpolator(OvershootInterpolator()).start()
        }
        return row
    }

    /** Rings spreading out from the site, like an alert going wider. */
    private class Rings(context: Context, color: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = DayJobUi.dp(context, 3).toFloat()
            this.color = color
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private var phase = 0f
        private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
        }

        fun start() { if (!animator.isStarted) animator.start() }
        fun stop() { animator.cancel() }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val max = minOf(cx, cy)
            for (i in 0 until 3) {
                val t = (phase + i / 3f) % 1f
                paint.alpha = ((1 - t) * 255).toInt()
                canvas.drawCircle(cx, cy, max * t, paint)
            }
            canvas.drawCircle(cx, cy, max * 0.12f, dot)
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val POLL_MS = 5_000L

        fun intent(context: Context, jobId: Int) = Intent(context, DayJobSearchingActivity::class.java).putExtra(EXTRA_ID, jobId)
    }
}
