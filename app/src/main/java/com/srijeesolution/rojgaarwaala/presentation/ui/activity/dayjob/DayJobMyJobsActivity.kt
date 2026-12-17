package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.utils.DayJobFormat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import com.srijeesolution.rojgaarwaala.databinding.ActivityDayJobMyJobsBinding
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The jobs a worker has accepted, newest first. */
@AndroidEntryPoint
class DayJobMyJobsActivity : AppCompatActivity() {

    @Inject lateinit var repository: DayJobRepository

    private lateinit var binding: ActivityDayJobMyJobsBinding
    private val adapter = DayJobAdapter(forCompany = false) { job ->
        reopen.launch(DayJobDetailActivity.intent(this, job.id))
    }
    private val reopen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { load() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDayJobMyJobsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.myJobsBack.setOnClickListener { finish() }
        binding.myJobsList.layoutManager = LinearLayoutManager(this)
        binding.myJobsList.adapter = adapter
        renderTabs()
        load()
    }

    private fun load() {
        binding.myJobsLoading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = repository.myBookings()
            binding.myJobsLoading.visibility = View.GONE
            when (result) {
                is DayJobOutcome.Ok -> {
                    all = result.data
                    show()
                }
                is DayJobOutcome.Fail -> DayJobUi.toast(this@DayJobMyJobsActivity, result.message)
            }
        }
    }

    private var all: List<com.srijeesolution.rojgaarwaala.data.remote.model.DayJob> = emptyList()
    private var tab = DayJobFormat.MyTab.LIVE

    private fun show() {
        val list = all.filter { DayJobFormat.myTab(it.status, it.myBooking?.status) == tab }
        adapter.submit(list)
        binding.myJobsEmpty.text = when (tab) {
            DayJobFormat.MyTab.LIVE -> Lang.t("अभी कोई चालू काम नहीं। जिन कामों पर आप हाँ कहेंगे, वे यहाँ दिखेंगे।", "No live jobs. Jobs you say yes to will show here.")
            DayJobFormat.MyTab.DONE -> Lang.t("अभी कोई पूरा हुआ काम नहीं।", "No completed jobs yet.")
            DayJobFormat.MyTab.CANCELLED -> Lang.t("कोई रद्द काम नहीं।", "No cancelled jobs.")
        }
        binding.myJobsEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        renderTabs()
    }

    private fun renderTabs() {
        val row = binding.myJobsTabs
        row.removeAllViews()
        listOf(DayJobFormat.MyTab.LIVE to Lang.t("चालू", "Live"), DayJobFormat.MyTab.DONE to Lang.t("पूरे", "Done"), DayJobFormat.MyTab.CANCELLED to Lang.t("रद्द", "Cancelled")).forEach { (t, label) ->
            val count = all.count { DayJobFormat.myTab(it.status, it.myBooking?.status) == t }
            row.addView(TextView(this).apply {
                text = if (count > 0) "$label ($count)" else label
                gravity = Gravity.CENTER
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                val on = t == tab
                if (on) setBackgroundResource(R.drawable.bg_royal_button_green)
                setTextColor(if (on) Color.WHITE else ContextCompat.getColor(context, R.color.text_secondary))
                layoutParams = LinearLayout.LayoutParams(0, DayJobUi.dp(context, 40), 1f)
                setOnClickListener { if (tab != t) { tab = t; show() } }
            })
        }
    }
}
