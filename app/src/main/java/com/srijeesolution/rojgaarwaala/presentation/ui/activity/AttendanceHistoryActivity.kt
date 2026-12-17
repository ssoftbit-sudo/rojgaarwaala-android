package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import android.os.Bundle
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.srijeesolution.rojgaarwaala.databinding.ActivityAttendanceHistoryBinding
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.presentation.adaptor.AttendanceHistoryAdapter
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.EmployeeAttendanceViewModel
import com.srijeesolution.rojgaarwaala.utils.AttendanceCalendar
import com.srijeesolution.rojgaarwaala.utils.AttendanceErrorParser
import com.srijeesolution.rojgaarwaala.utils.MonthSelector
import com.srijeesolution.rojgaarwaala.utils.WageFormatter
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class AttendanceHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAttendanceHistoryBinding
    private val viewModel: EmployeeAttendanceViewModel by viewModels()
    private val adapter = AttendanceHistoryAdapter()

    private val currentMonth = MonthSelector.currentMonth()
    private var selectedMonth = currentMonth

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAttendanceHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.attendanceRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.attendanceRecyclerView.adapter = adapter

        binding.backButton.setOnClickListener { finish() }
        binding.errorRetryButton.setOnClickListener { loadSelectedMonth() }
        binding.monthPrevButton.setOnClickListener { shiftMonth(-1) }
        binding.monthNextButton.setOnClickListener { shiftMonth(1) }

        observeAttendance()
        loadSelectedMonth()
    }

    private fun shiftMonth(delta: Int) {
        val next = MonthSelector.shift(selectedMonth, delta)
        // The API only has history up to the current month.
        if (next.year * 12 + next.month > currentMonth.year * 12 + currentMonth.month) return
        selectedMonth = next
        loadSelectedMonth()
    }

    private fun loadSelectedMonth() {
        binding.monthLabelText.text = selectedMonth.label
        binding.monthNextButton.visibility =
            if (selectedMonth.value == currentMonth.value) View.INVISIBLE else View.VISIBLE
        viewModel.loadAttendance(selectedMonth.value)
    }

    private fun observeAttendance() {
        viewModel.attendanceLiveData.observe(this) { result ->
            when (result) {
                is ApiResult.Loading -> {
                    binding.loadingOverlay.visibility = View.VISIBLE
                    binding.errorStateLayout.visibility = View.GONE
                    binding.mainContent.visibility = View.GONE
                }
                is ApiResult.Success -> {
                    binding.loadingOverlay.visibility = View.GONE
                    binding.errorStateLayout.visibility = View.GONE
                    binding.mainContent.visibility = View.VISIBLE

                    val data = result.data?.data
                    binding.presentDaysText.text = (data?.presentDays ?: 0).toString()
                    binding.absentDaysText.text = (data?.absentDays ?: 0).toString()
                    binding.halfDaysText.text = (data?.halfDays ?: 0).toString()
                    binding.totalEarnedText.text = WageFormatter.format(data?.totalEarned)
                    data?.monthLabel?.takeIf { it.isNotBlank() }?.let {
                        binding.monthLabelText.text = it
                    }

                    val items = data?.attendanceList ?: emptyList()
                    renderCalendar(items)
                    adapter.submitList(items)
                    binding.emptyStateText.visibility =
                        if (items.isEmpty()) View.VISIBLE else View.GONE
                    binding.attendanceRecyclerView.visibility =
                        if (items.isEmpty()) View.GONE else View.VISIBLE
                }
                is ApiResult.Error -> {
                    binding.loadingOverlay.visibility = View.GONE
                    binding.mainContent.visibility = View.GONE
                    binding.errorStateLayout.visibility = View.VISIBLE
                    binding.errorStateText.text = AttendanceErrorParser.parse(result.message).message
                }
            }
        }
    }

    /** Royal 8g ②: weekday heads, then one rounded cell per day coloured by its status. */
    private fun renderCalendar(items: List<com.srijeesolution.rojgaarwaala.data.remote.model.AttendanceItem>) {
        val grid = binding.calendarGrid
        grid.removeAllViews()
        val dp = resources.displayMetrics.density
        fun lp() = android.widget.GridLayout.LayoutParams(
            android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
            android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f),
        ).apply { width = 0; height = (36 * dp).toInt(); setMargins((2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt()) }
        AttendanceCalendar.WEEK_DAYS.forEach { d ->
            grid.addView(android.widget.TextView(this).apply {
                text = d; gravity = android.view.Gravity.CENTER; textSize = 12f
                setTextColor(0xFF5A6762.toInt()); setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = lp().apply { height = (24 * dp).toInt() }
            })
        }
        AttendanceCalendar.cells(selectedMonth.year, selectedMonth.month, items).forEach { cell ->
            grid.addView(android.widget.TextView(this).apply {
                layoutParams = lp()
                gravity = android.view.Gravity.CENTER
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                val day = cell.day ?: return@apply
                text = day.toString()
                val (bg, fg) = when (cell.kind) {
                    AttendanceCalendar.Kind.PRESENT -> 0xFF177A5A.toInt() to 0xFFFFFFFF.toInt()
                    AttendanceCalendar.Kind.HALF -> 0xFFF6D27A.toInt() to 0xFF3A2600.toInt()
                    AttendanceCalendar.Kind.ABSENT -> 0xFFFDE3E3.toInt() to 0xFFC62828.toInt()
                    AttendanceCalendar.Kind.LEAVE -> 0xFFE3E7F7.toInt() to 0xFF3A4A9F.toInt()
                    AttendanceCalendar.Kind.NONE -> 0xFFF3F1EC.toInt() to 0xFF5A6762.toInt()
                }
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 10 * dp
                    setColor(bg)
                    if (cell.isToday) setStroke((2 * dp).toInt(), 0xFF0A2E22.toInt())
                }
                setTextColor(fg)
            })
        }
    }
}
