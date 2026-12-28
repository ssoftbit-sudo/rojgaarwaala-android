package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.DayJob
import com.srijeesolution.rojgaarwaala.utils.DayJobFormat

/** Small shared pieces for the 1 Day Job screens. */
internal object DayJobUi {

    /** Opens a site photo full screen; pinch to zoom, drag to move, tap ✕ to close. */
    fun showPhoto(context: android.content.Context, url: String) {
        val dialog = android.app.Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val image = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
        var scale = 1f
        var lastX = 0f
        var lastY = 0f
        val pinch = android.view.ScaleGestureDetector(context, object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: android.view.ScaleGestureDetector): Boolean {
                scale = (scale * detector.scaleFactor).coerceIn(1f, 5f)
                image.scaleX = scale
                image.scaleY = scale
                if (scale == 1f) { image.translationX = 0f; image.translationY = 0f }
                return true
            }
        })
        image.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { lastX = event.rawX; lastY = event.rawY }
                android.view.MotionEvent.ACTION_MOVE -> if (scale > 1f && !pinch.isInProgress) {
                    image.translationX += event.rawX - lastX
                    image.translationY += event.rawY - lastY
                    lastX = event.rawX
                    lastY = event.rawY
                }
            }
            true
        }
        com.bumptech.glide.Glide.with(context).load(url).into(image)
        val root = android.widget.FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(image, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(android.widget.TextView(context).apply {
                text = Lang.t("✕  बंद करें", "✕  Close")
                textSize = 16f
                setTextColor(android.graphics.Color.WHITE)
                setBackgroundResource(com.srijeesolution.rojgaarwaala.R.drawable.bg_day_job_flash_close)
                setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
                setOnClickListener { dialog.dismiss() }
            }, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.END).apply {
                setMargins(0, dp(context, 40), dp(context, 16), 0)
            })
        }
        dialog.setContentView(root)
        dialog.show()
    }


    /** Typed text on the dark dialogs: light text, visible hint, big enough to read. */
    fun readable(input: android.widget.EditText) {
        input.setTextColor(androidx.core.content.ContextCompat.getColor(input.context, com.srijeesolution.rojgaarwaala.R.color.text_primary))
        input.setHintTextColor(androidx.core.content.ContextCompat.getColor(input.context, com.srijeesolution.rojgaarwaala.R.color.gray_light_3))
        input.textSize = 18f
    }

    /** Large phone photos are cut down to about 1280 px so the upload stays small. */
    fun shrinkPhoto(context: Context, uri: android.net.Uri): java.io.File? = runCatching {
        val contentResolver = context.contentResolver
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1280) sample *= 2
        val bitmap = contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        // Camera photos are often stored sideways with a note saying how to turn them.
        val turn = contentResolver.openInputStream(uri)?.use {
            when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val upright = if (turn == 0f) bitmap
        else android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, android.graphics.Matrix().apply { postRotate(turn) }, true)
        java.io.File(context.cacheDir, "day_job_${System.nanoTime()}.jpg").also { out ->
            out.outputStream().use { upright.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }
        }
    }.getOrNull()

    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    /** Green when chosen, white otherwise (Royal). */
    fun chip(context: Context, text: String, checked: Boolean): Chip = Chip(context).apply {
        this.text = text
        isCheckable = true
        isChecked = checked
        isCheckedIconVisible = false
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        // Royal: green when chosen, white with a soft line otherwise.
        chipBackgroundColor = ColorStateList(states, intArrayOf(
            ContextCompat.getColor(context, R.color.royal_green), Color.WHITE,
        ))
        setTextColor(ColorStateList(states, intArrayOf(Color.WHITE, ContextCompat.getColor(context, R.color.text_primary))))
        chipStrokeWidth = dp(context, 1).toFloat()
        chipStrokeColor = ColorStateList(states, intArrayOf(
            ContextCompat.getColor(context, R.color.royal_green), ContextCompat.getColor(context, R.color.royal_line),
        ))
    }

    /** Status pill: green when people are coming, amber while open, red/grey when it ended badly. */
    fun styleStatus(view: TextView, status: String) {
        view.text = DayJobFormat.statusText(status)
        val color = when (status) {
            "open" -> R.color.brand_color_yellow
            "full", "closed", "completed" -> R.color.day_job_green
            "in_review" -> R.color.search_hint
            else -> R.color.new_tag_red
        }
        view.setTextColor(ContextCompat.getColor(view.context, color))
        tintPill(view)
    }

    /** Royal pill: a soft tint of the text colour behind it. */
    fun tintPill(view: TextView) {
        val c = view.currentTextColor
        view.backgroundTintList = ColorStateList.valueOf(Color.argb(38, Color.red(c), Color.green(c), Color.blue(c)))
    }

    fun call(context: Context, phone: String?) {
        val number = phone?.filter { it.isDigit() || it == '+' }.orEmpty()
        if (number.isBlank()) {
            Toast.makeText(context, Lang.t("फ़ोन नंबर नहीं है", "Phone number not available"), Toast.LENGTH_SHORT).show()
            return
        }
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
    }

    fun directions(context: Context, job: DayJob) {
        val uri = Uri.parse("google.navigation:q=${job.latitude},${job.longitude}")
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps")
        val fallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${job.latitude},${job.longitude}"))
        runCatching { context.startActivity(intent) }.onFailure { runCatching { context.startActivity(fallback) } }
    }

    /** A refused step: the "coin कम हैं" sheet when coins were short, otherwise the message. */
    fun failed(context: Context, fail: com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome.Fail) {
        val need = fail.needCoins
        if (need == null) {
            toast(context, fail.message)
            return
        }
        needCoins(context, need.first, need.second)
    }

    fun needCoins(context: Context, need: Int, have: Int) {
        androidx.appcompat.app.AlertDialog.Builder(context, com.srijeesolution.rojgaarwaala.R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(com.srijeesolution.rojgaarwaala.utils.Lang.t("coin कम हैं", "Not enough coins"))
            .setMessage(com.srijeesolution.rojgaarwaala.utils.Lang.t(
                "इसके लिए $need coin चाहिए, आपके पास $have coin हैं।\n\ncoin सिर्फ़ काम पूरा होने पर कटेंगे।",
                "This needs $need coins; you have $have.\n\nCoins are cut only when the work is done.",
            ))
            .setPositiveButton(com.srijeesolution.rojgaarwaala.utils.Lang.t("coin खरीदें", "Buy coins")) { _, _ ->
                context.startActivity(CoinWalletActivity.intent(context))
            }
            .setNegativeButton(com.srijeesolution.rojgaarwaala.utils.Lang.t("अभी नहीं", "Not now"), null)
            .show()
    }

    const val JOB_DONE_RED = 0xFFC62828.toInt()

    /**
     * A Job Done is waiting: say so before the company fills the whole form. True when it
     * stopped them; [onClose] runs once the box is gone, whichever button was pressed.
     */
    fun askJobDoneFirst(context: Context, pending: List<Int>, onClose: () -> Unit = {}): Boolean {
        val first = pending.firstOrNull() ?: return false
        val dialog = androidx.appcompat.app.AlertDialog.Builder(context, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(Lang.t("⚠️ पहले Job Done पूरा करें", "⚠️ Finish Job Done first"))
            .setMessage(Lang.t("पिछले ${pending.size} काम का Job Done बाक़ी है। मज़दूरों को स्टार देकर Job Done दबाएँ, तभी नया काम डाल पाएँगे।",
                "Job Done is pending for ${pending.size} jobs. Give the workers stars and press Job Done, then you can post new work."))
            .setPositiveButton(Lang.t("काम खोलें", "Open the job")) { _, _ -> context.startActivity(DayJobDetailActivity.intent(context, first)) }
            .setNegativeButton(Lang.t("बाद में", "Later"), null)
            .setOnDismissListener { onClose() }
            .show()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTextColor(JOB_DONE_RED)
        return true
    }

    fun toast(context: Context, message: String?) {
        if (!message.isNullOrBlank()) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    /** The rules as a list, with "मैं मानता हूँ"; nothing happens until it is pressed. */
    fun askTerms(context: Context, title: String, rules: List<String>, onAgree: () -> Unit) {
        androidx.appcompat.app.AlertDialog.Builder(context, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title)
            .setMessage(rules.joinToString("\n\n") { "• $it" })
            .setCancelable(false)
            .setPositiveButton(Lang.t("मैं मानता हूँ", "I agree")) { _, _ -> onAgree() }
            .setNegativeButton(Lang.t("बाद में", "Later"), null)
            .show()
    }

    /** 1 to 5 big stars; Job Done waits for a choice. */
    fun askStars(context: Context, title: String, message: String, onPick: (Int) -> Unit) {
        val bar = android.widget.RatingBar(context).apply {
            numStars = 5
            stepSize = 1f
            rating = 0f
            progressTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.brand_color_yellow))
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#8A8A8A"))
            layoutParams = android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val box = android.widget.LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), 0)
            addView(bar)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(context, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title)
            .setMessage(message)
            .setView(box)
            .setPositiveButton("Job Done", null)
            .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
            .show()
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val stars = bar.rating.toInt()
            if (stars < 1) {
                toast(context, Lang.t("1 से 5 स्टार चुनें", "Choose 1 to 5 stars"))
            } else {
                dialog.dismiss()
                onPick(stars)
            }
        }
    }

    /** Why the worker leaves the seat; the list comes from the admin. */
    fun askReason(context: Context, title: String, reasons: List<String>, onPick: (String?) -> Unit) {
        if (reasons.isEmpty()) {
            onPick(null)
            return
        }
        pickOne(context, title, reasons) { onPick(reasons[it]) }
    }

    /** A list to pick one from, in large white text (the dialog theme's own list is too faint). */
    fun pickOne(context: Context, title: String, items: List<String>, onPick: (Int) -> Unit) {
        androidx.appcompat.app.AlertDialog.Builder(context, R.style.Theme_Rojgaarwaala_AlertDialog)
            .setTitle(title)
            .setAdapter(object : android.widget.ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, items) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    (super.getView(position, convertView, parent) as TextView).apply {
                        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                        textSize = 17f
                    }
            }) { _, i -> onPick(i) }
            .setNegativeButton(Lang.t("रहने दें", "Cancel"), null)
            .show()
    }

    /** "label: value" lines with the value in bold yellow, for the big job cards. */
    fun factsText(facts: List<Pair<String, String>>, valueColor: Int = 0xFFFFBB02.toInt()): CharSequence {
        val out = android.text.SpannableStringBuilder()
        facts.forEachIndexed { i, (label, value) ->
            if (i > 0) out.append("\n")
            out.append("$label:  ")
            val start = out.length
            out.append(value)
            out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(android.text.style.ForegroundColorSpan(valueColor), start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    /** "★ 4.3 (12)", or empty before the first rating. */
    fun ratingText(avg: Double?, count: Int): String =
        if (avg == null || count == 0) "" else "★ " + String.format(java.util.Locale.US, "%.1f", avg) + " ($count)"
}

/** Cards for jobs: a worker sees wage, distance and seats; a company sees how many are coming. */
internal class DayJobAdapter(
    private val forCompany: Boolean,
    /** Home's short list: one line "काम · ₹मज़दूरी" and when/how far; the full cards are on their own page. */
    private val compact: Boolean = false,
    private val onClick: (DayJob) -> Unit,
) : RecyclerView.Adapter<DayJobAdapter.Holder>() {

    private val items = mutableListOf<DayJob>()

    fun submit(jobs: List<DayJob>) {
        items.clear()
        items.addAll(jobs)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_day_job, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val job = items[position]
        holder.title.text = job.title
        holder.wage.text = DayJobFormat.wageText(job)
        holder.slots.text = DayJobFormat.slotsText(job)
        val meta = listOf(
            if (forCompany) "" else job.company.name,
            DayJobFormat.whenText(job.workDate, job.startTime),
            if (forCompany) job.place else DayJobFormat.distanceText(job.distanceKm),
        ).filter { it.isNotBlank() }
        holder.meta.text = meta.joinToString(" · ")
        val booked = job.myBooking?.status == "accepted"
        when {
            !forCompany && booked -> {
                holder.badge.text = Lang.t("आप जा रहे हैं", "You are going")
                holder.badge.setTextColor(ContextCompat.getColor(holder.itemView.context, R.color.day_job_green))
            }
            !forCompany && job.reservedForMe -> {
                holder.badge.text = Lang.t("आपके लिए रखा है", "Held for you")
                holder.badge.setTextColor(ContextCompat.getColor(holder.itemView.context, R.color.day_job_green))
            }
            !forCompany && job.rejectedByMe -> {
                holder.badge.text = Lang.t("आपने मना किया", "You declined")
                holder.badge.setTextColor(ContextCompat.getColor(holder.itemView.context, R.color.search_hint))
            }
            else -> DayJobUi.styleStatus(holder.badge, job.status)
        }
        DayJobUi.tintPill(holder.badge)
        holder.seats.text = if (forCompany) DayJobFormat.comingText(job) else DayJobFormat.whenText(job.workDate, job.startTime)
        // A worker gets one bold box with just what they need; the rest is on "देखें".
        holder.facts.visibility = if (forCompany) View.GONE else View.VISIBLE
        listOf(holder.wage, holder.slots, holder.meta).forEach { it.visibility = if (forCompany) View.VISIBLE else View.GONE }
        if (!forCompany) holder.facts.text = DayJobUi.factsText(DayJobFormat.cardFacts(job))
        if (compact) {
            holder.title.text = "${job.title} · ${DayJobFormat.wageText(job)}"
            holder.facts.visibility = View.GONE
            holder.meta.visibility = View.VISIBLE
            holder.meta.text = listOf(DayJobFormat.whenText(job.workDate, job.startTime), DayJobFormat.distanceText(job.distanceKm))
                .filter { it.isNotBlank() }.joinToString(" · ")
            holder.seats.text = ""
        }
        holder.itemView.setOnClickListener { onClick(job) }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.itemDayJobTitle)
        val wage: TextView = view.findViewById(R.id.itemDayJobWage)
        val slots: TextView = view.findViewById(R.id.itemDayJobSlots)
        val meta: TextView = view.findViewById(R.id.itemDayJobMeta)
        val badge: TextView = view.findViewById(R.id.itemDayJobBadge)
        val seats: TextView = view.findViewById(R.id.itemDayJobSeats)
        val facts: TextView = view.findViewById(R.id.itemDayJobFacts)
    }
}
