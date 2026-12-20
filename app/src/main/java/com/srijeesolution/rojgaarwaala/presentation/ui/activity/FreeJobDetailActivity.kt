package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bumptech.glide.Glide
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.remote.model.ScheduledImage
import com.srijeesolution.rojgaarwaala.utils.FreeJobFeed
import com.srijeesolution.rojgaarwaala.utils.JobTitleCopy
import com.srijeesolution.rojgaarwaala.utils.ManualEdgeToEdge
import com.srijeesolution.rojgaarwaala.utils.ReelText
import dagger.hilt.android.AndroidEntryPoint

/** Royal 8l "काम खोलने पर": one free job with apply and call at the bottom. */
@AndroidEntryPoint
class FreeJobDetailActivity : AppCompatActivity(), ManualEdgeToEdge {

    private var job: ScheduledImage? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_free_job_detail)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        // Light page under the status bar: dark icons.
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        val job = readJob() ?: run { finish(); return }
        this.job = job
        val category = intent.getStringExtra(EXTRA_CATEGORY).orEmpty()

        val hero = findViewById<View>(R.id.fjdHero)
        val bottom = findViewById<View>(R.id.fjdBottom)
        val heroTop = hero.paddingTop
        val bottomPad = bottom.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.fjdRoot)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            hero.setPadding(hero.paddingLeft, heroTop + bars.top, hero.paddingRight, hero.paddingBottom)
            findViewById<View>(R.id.fjdStatus).layoutParams.height = bars.top
            findViewById<View>(R.id.fjdStatus).requestLayout()
            bottom.setPadding(bottom.paddingLeft, bottom.paddingTop, bottom.paddingRight, bottomPad + bars.bottom)
            insets
        }

        findViewById<View>(R.id.fjdBack).setOnClickListener { finish() }
        findViewById<View>(R.id.fjdShare).setOnClickListener { share(job) }
        findViewById<TextView>(R.id.fjdCategory).text =
            listOf(category, getString(R.string.free_job)).filter { it.isNotBlank() }.joinToString(" · ")
        findViewById<TextView>(R.id.fjdTitle).text = JobTitleCopy.display(job.title, getString(R.string.free_job))
        val place = job.areaName?.takeIf { it.isNotBlank() } ?: job.location.orEmpty()
        val ago = ReelText.ago(job.createdAt?.takeIf { it.isNotBlank() } ?: job.publishDate)
        findViewById<TextView>(R.id.fjdSub).text = listOf(place, ago).filter { it.isNotBlank() }.joinToString(" · ")

        chip(R.id.fjdSalaryChip, job.salaryText)
        chip(R.id.fjdDistanceChip, FreeJobFeed.shortDistance(job.distanceKm).let { if (it.isBlank()) it else Lang.t("आपसे $it", "$it from you") })
        row(R.id.fjdPlaceRow, R.id.fjdPlace, place)
        row(R.id.fjdShiftRow, R.id.fjdShift, job.shiftText)
        row(R.id.fjdAboutRow, R.id.fjdAbout, job.description)
        tidyDividers(findViewById<View>(R.id.fjdPlaceRow).parent as android.view.ViewGroup)

        val poster = findViewById<ImageView>(R.id.fjdPoster)
        val url = job.imagePath.orEmpty()
        if (url.isBlank()) {
            poster.visibility = View.GONE
        } else {
            Glide.with(poster).load(url).fitCenter().into(poster)
            poster.setOnClickListener { openPoster(job, category) }
        }

        val map = findViewById<View>(R.id.fjdMap)
        val geo = geoUri(job)
        map.visibility = if (geo == null) View.GONE else View.VISIBLE
        map.setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(geo))) }
                .onFailure { Toast.makeText(this, getString(R.string.free_job_map_unavailable), Toast.LENGTH_SHORT).show() }
        }

        val call = findViewById<View>(R.id.fjdCall)
        call.visibility = if (job.phoneNumber.isNullOrBlank()) View.GONE else View.VISIBLE
        call.setOnClickListener { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${job.phoneNumber}"))) }
        findViewById<View>(R.id.fjdApply).setOnClickListener { apply(this, job) }
    }

    private fun chip(id: Int, value: String?) {
        val v = value?.trim().orEmpty()
        findViewById<TextView>(id).apply { text = v; visibility = if (v.isBlank()) View.GONE else View.VISIBLE }
    }

    private fun row(rowId: Int, textId: Int, value: String?) {
        val v = value?.trim().orEmpty()
        findViewById<View>(rowId).visibility = if (v.isBlank()) View.GONE else View.VISIBLE
        findViewById<TextView>(textId).text = v
    }

    /** A thin line only between two rows that are both shown. */
    private fun tidyDividers(card: android.view.ViewGroup) {
        var lastWasRow = false
        for (i in 0 until card.childCount) {
            val v = card.getChildAt(i)
            if (v.javaClass == View::class.java) {
                val nextRow = (i + 1 until card.childCount).map { card.getChildAt(it) }
                    .firstOrNull { it.javaClass != View::class.java && it.visibility == View.VISIBLE && it.id != R.id.fjdMap }
                v.visibility = if (lastWasRow && nextRow != null) View.VISIBLE else View.GONE
                if (v.visibility == View.VISIBLE) lastWasRow = false
            } else if (v.visibility == View.VISIBLE && v.id != R.id.fjdMap) {
                lastWasRow = true
            }
        }
    }

    private fun readJob(): ScheduledImage? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_JOB, ScheduledImage::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_JOB)

    private fun openPoster(job: ScheduledImage, category: String) {
        startActivity(Intent(this, ImageViewerActivity::class.java).apply {
            putParcelableArrayListExtra("scheduled_images", arrayListOf(job))
            putExtra("current_index", 0)
            putExtra(ImageViewerActivity.EXTRA_IMAGE_CATEGORY, category)
        })
    }

    private fun share(job: ScheduledImage) {
        val link = "https://play.google.com/store/apps/details?id=com.srijeesolution.rojgaarwaala"
        val text = Lang.t("${job.title.orEmpty()}\nरोज़गारवाला ऐप पर देखें: $link", "${job.title.orEmpty()}\nSee it on the Rojgaarwaala app: $link")
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
        }, null))
    }

    companion object {
        const val EXTRA_JOB = "free_job"
        const val EXTRA_CATEGORY = "free_job_category"

        /** Same rule as the old free job card: a pin, or else the place name. */
        fun geoUri(job: ScheduledImage): String? = FreeJobFeed.mapGeoUri(
            job.areaName?.takeIf { it.isNotBlank() } ?: job.location,
            job.latitude,
            job.longitude,
        )

        /** Same apply form as the poster viewer. */
        fun apply(context: Context, job: ScheduledImage) {
            val id = job.id ?: 0
            if (id <= 0) return
            context.startActivity(Intent(context, ApplyFormActivity::class.java).apply {
                putExtra("scheduled_image_id", id)
                JobTitleCopy.forRequest(job.title ?: job.description)?.let { putExtra("video_title", it) }
            })
        }

        fun open(context: Context, job: ScheduledImage, category: String?) {
            context.startActivity(Intent(context, FreeJobDetailActivity::class.java).apply {
                putExtra(EXTRA_JOB, job)
                putExtra(EXTRA_CATEGORY, category)
            })
        }
    }
}
