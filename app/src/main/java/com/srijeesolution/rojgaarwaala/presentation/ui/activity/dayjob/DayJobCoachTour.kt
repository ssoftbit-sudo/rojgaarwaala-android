package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.DayJobSpeaker
import com.srijeesolution.rojgaarwaala.utils.Lang

/**
 * "1 दिन का काम ढूँढें" guide: a dark see-through layer with a lit ring around one
 * button at a time, and a card that says what the button does and what happens next.
 * Step 1 has no ring: the three steps to get work.
 */
object DayJobCoachTour {

    private const val PREFS = "day_job_tutorial"
    private const val KEY = "coach_worker_v1"

    class Step(val target: View?, val title: String, val what: String, val result: String)

    fun showOnce(activity: Activity, scroll: NestedScrollView?, steps: () -> List<Step>): Dialog? {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY, false)) return null
        prefs.edit().putBoolean(KEY, true).apply()
        return show(activity, scroll, steps())
    }

    fun show(activity: Activity, scroll: NestedScrollView?, all: List<Step>): Dialog {
        val steps = all.filter { it.target == null || it.target.visibility == View.VISIBLE }
        val dp = { v: Int -> DayJobUi.dp(activity, v).toFloat() }
        val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = FrameLayout(activity)
        val shade = Shade(activity)
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_royal_tile)
            elevation = dp(8)
            val p = dp(18).toInt()
            setPadding(p, p, p, p)
        }
        val count = TextView(activity).apply {
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.royal_gold_deep))
            setTypeface(typeface, Typeface.BOLD)
        }
        val title = TextView(activity).apply {
            textSize = 19f
            setTextColor(ContextCompat.getColor(activity, R.color.royal_green))
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(4).toInt(), 0, 0)
        }
        fun label(text: String) = TextView(activity).apply {
            this.text = text
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            setPadding(0, dp(10).toInt(), 0, 0)
        }
        fun body() = TextView(activity).apply {
            textSize = 15f
            setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
            setLineSpacing(0f, 1.15f)
        }
        val whatLabel = label(Lang.t("यह क्या करता है", "What it does"))
        val what = body()
        val resultLabel = label(Lang.t("इससे क्या होगा", "What happens"))
        val result = body().apply {
            setBackgroundResource(R.drawable.bg_royal_pill_soft)
            val p = dp(10).toInt()
            setPadding(p, p, p, p)
            setTextColor(ContextCompat.getColor(context, R.color.royal_green))
        }
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14).toInt(), 0, 0)
        }
        fun button(text: String, gold: Boolean) = TextView(activity).apply {
            this.text = text
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            minHeight = dp(44).toInt()
            val p = dp(14).toInt()
            setPadding(p, 0, p, 0)
            setBackgroundResource(if (gold) R.drawable.bg_royal_pill_gold else R.drawable.bg_royal_pill_soft)
            setTextColor(ContextCompat.getColor(activity, if (gold) R.color.royal_on_gold else R.color.royal_green))
        }
        val skip = button(Lang.t("छोड़ें", "Skip"), false)
        val listen = button(Lang.t("🔊 सुनें", "🔊 Listen"), false)
        val next = button("", true)
        buttons.addView(skip)
        buttons.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        buttons.addView(listen)
        buttons.addView(next, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8).toInt() })
        listOf(count, title, whatLabel, what, resultLabel, result, buttons).forEach { card.addView(it) }

        val side = dp(16).toInt()
        root.addView(card, FrameLayout.LayoutParams(-1, -2).apply { leftMargin = side; rightMargin = side })

        var at = 0
        fun place() {
            val step = steps[at]
            count.text = "${at + 1} / ${steps.size}"
            title.text = step.title
            what.text = step.what
            result.text = step.result
            next.text = if (at == steps.size - 1) Lang.t("समझ गया ✓", "Got it ✓") else Lang.t("आगे ›", "Next ›")
            val target = step.target
            whatLabel.text = if (target == null) Lang.t("पहले क्या करें", "What to do") else Lang.t("यह क्या करता है", "What it does")
            resultLabel.text = if (target == null) Lang.t("फिर", "Then") else Lang.t("इससे क्या होगा", "What happens")
            if (target == null) {
                shade.hole = null
                (card.layoutParams as FrameLayout.LayoutParams).apply { gravity = Gravity.CENTER; topMargin = 0 }
                card.requestLayout()
                return
            }
            // Bring the button on screen first, then cut the lit ring around it.
            scroll?.let { sv ->
                val r = android.graphics.Rect()
                target.getDrawingRect(r)
                sv.offsetDescendantRectToMyCoords(target, r)
                sv.scrollTo(0, (r.top - sv.height / 4).coerceAtLeast(0))
            }
            root.post {
                val t = IntArray(2).also { target.getLocationOnScreen(it) }
                val o = IntArray(2).also { root.getLocationOnScreen(it) }
                val pad = dp(6)
                val rect = RectF(t[0] - o[0] - pad, t[1] - o[1] - pad,
                    t[0] - o[0] + target.width + pad, t[1] - o[1] + target.height + pad)
                shade.hole = rect
                val lp = card.layoutParams as FrameLayout.LayoutParams
                lp.gravity = Gravity.TOP
                card.measure(View.MeasureSpec.makeMeasureSpec(root.width - 2 * side, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.UNSPECIFIED)
                val below = rect.bottom + dp(14)
                lp.topMargin = if (below + card.measuredHeight < root.height - dp(24)) below.toInt()
                else (rect.top - dp(14) - card.measuredHeight).toInt().coerceAtLeast(dp(24).toInt())
                card.layoutParams = lp
            }
        }
        skip.setOnClickListener { dialog.dismiss() }
        listen.setOnClickListener {
            val s = steps[at]
            DayJobSpeaker.speak(activity, "${s.title}। ${s.what} ${s.result}", always = true)
        }
        next.setOnClickListener {
            if (at == steps.size - 1) dialog.dismiss() else { at++; place() }
        }
        shade.setOnClickListener { /* taps outside the card do nothing */ }

        dialog.setContentView(root)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        dialog.setCancelable(true)
        dialog.show()
        root.post { place() }
        return dialog
    }

    /** Deep-green see-through layer with a rounded hole and a gold ring. */
    private class Shade(context: Context) : View(context) {
        var hole: RectF? = null
            set(value) { field = value; invalidate() }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D90A2E22") }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = DayJobUi.dp(context, 3).toFloat()
            color = Color.parseColor("#F6D27A")
        }
        private val radius = DayJobUi.dp(context, 22).toFloat()

        override fun onDraw(canvas: Canvas) {
            val h = hole
            if (h == null) { canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill); return }
            val path = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                addRoundRect(h, radius, radius, Path.Direction.CW)
            }
            canvas.drawPath(path, fill)
            canvas.drawRoundRect(h, radius, radius, ring)
        }
    }
}
