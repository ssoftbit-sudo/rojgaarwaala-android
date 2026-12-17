package com.srijeesolution.rojgaarwaala.presentation.ui.activity

import com.srijeesolution.rojgaarwaala.utils.Lang

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.srijeesolution.rojgaarwaala.data.remote.model.MissedPunchItem
import com.srijeesolution.rojgaarwaala.data.remote.model.MissedPunchResponse
import com.srijeesolution.rojgaarwaala.data.remote.model.MissedPunchSuggestion
import com.srijeesolution.rojgaarwaala.data.remote.model.OtRequestItem
import com.srijeesolution.rojgaarwaala.data.remote.model.OtRequestResponse
import com.srijeesolution.rojgaarwaala.databinding.ActivityAttendanceRequestBinding
import com.srijeesolution.rojgaarwaala.databinding.ItemOtRequestBinding
import com.srijeesolution.rojgaarwaala.network.handler.ApiResult
import com.srijeesolution.rojgaarwaala.presentation.viewmodel.EmployeeAttendanceViewModel
import com.srijeesolution.rojgaarwaala.utils.AttendanceErrorParser
import com.srijeesolution.rojgaarwaala.utils.AttendanceHindi
import com.srijeesolution.rojgaarwaala.utils.OtStatusStyle
import dagger.hilt.android.AndroidEntryPoint
import java.util.Calendar

@AndroidEntryPoint
class AttendanceRequestActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_OT = "ot"
        const val MODE_MISSED = "missed"
        private const val DEFAULT_MISSED_REASON = "हाज़िरी मिस हो गई"
    }

    private lateinit var binding: ActivityAttendanceRequestBinding
    private val viewModel: EmployeeAttendanceViewModel by viewModels()
    private val workDate = Calendar.getInstance()
    private var sendingSuggestion = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAttendanceRequestBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val missed = intent.getStringExtra(EXTRA_MODE) == MODE_MISSED
        binding.backButton.setOnClickListener { finish() }

        binding.workDateRow.visibility = View.VISIBLE
        renderWorkDate()
        binding.workDateText.setOnClickListener { openWorkDatePicker() }

        if (missed) {
            binding.titleText.text = Lang.t("मिस्ड पंच", "Missed punch")
            binding.helpText.text =
                Lang.t("मिस हुए दिन पर टैप करके रिक्वेस्ट भेजें। सुपरवाइज़र अप्रूव करेंगे।", "Tap a missed day to send a request. Your supervisor will approve it.")
            binding.hoursLabel.visibility = View.GONE
            binding.hoursInput.visibility = View.GONE
            binding.punchTypeGroup.visibility = View.VISIBLE
            binding.workDateLabel.text = Lang.t("या तारीख चुनकर भेजें", "Or pick a date and send")
            binding.submitButton.text = Lang.t("मिस्ड पंच रिक्वेस्ट भेजें", "Send missed punch request")
            viewModel.loadMissedPunches()
        } else {
            binding.workDateLabel.text = Lang.t("किस तारीख का ओवरटाइम है?", "Which date is the overtime for?")
            binding.otHistoryLabel.visibility = View.VISIBLE
            binding.otHistoryList.visibility = View.VISIBLE
            viewModel.loadOtRequests()
        }

        binding.submitButton.setOnClickListener { submit(missed) }

        viewModel.otRequestLiveData.observe(this) { result ->
            if (!missed) bindOt(result)
        }
        viewModel.missedPunchLiveData.observe(this) { result ->
            if (missed) bindMissed(result)
        }
        viewModel.missedListLiveData.observe(this) { result ->
            if (missed) bindMissedList(result)
        }
        viewModel.otListLiveData.observe(this) { result ->
            if (!missed) bindOtHistory(result)
        }
    }

    private fun submit(missed: Boolean) {
        val reason = binding.reasonInput.text?.toString()?.trim().orEmpty()
        if (reason.length < 3) {
            Toast.makeText(this, Lang.t("कारण लिखें", "Write a reason"), Toast.LENGTH_SHORT).show()
            return
        }
        if (missed) {
            val type = if (binding.punchOutOption.isChecked) "punch_out" else "punch_in"
            viewModel.submitMissedPunch(type, reason, apiWorkDate())
        } else {
            val hours = binding.hoursInput.text?.toString()?.toIntOrNull() ?: 0
            if (hours < 1) {
                Toast.makeText(this, Lang.t("ओवरटाइम के घंटे लिखें", "Enter overtime hours"), Toast.LENGTH_SHORT).show()
                return
            }
            viewModel.submitOtRequest(hours, reason, apiWorkDate())
        }
    }

    private fun bindOt(result: ApiResult<OtRequestResponse>) {
        when (result) {
            is ApiResult.Loading -> showSending()
            is ApiResult.Success -> onSent(result.data?.message)
            is ApiResult.Error -> onFailed(AttendanceErrorParser.parse(result.message).message)
        }
    }

    private fun bindMissed(result: ApiResult<MissedPunchResponse>) {
        when (result) {
            is ApiResult.Loading -> showSending()
            is ApiResult.Success -> {
                if (sendingSuggestion) {
                    sendingSuggestion = false
                    binding.submitButton.isEnabled = true
                    Toast.makeText(this, result.data?.message ?: Lang.t("रिक्वेस्ट भेज दी गई", "Request sent"), Toast.LENGTH_SHORT).show()
                    viewModel.loadMissedPunches()
                } else {
                    onSent(result.data?.message)
                }
            }
            is ApiResult.Error -> {
                sendingSuggestion = false
                onFailed(AttendanceErrorParser.parse(result.message).message)
            }
        }
    }

    private fun bindMissedList(result: ApiResult<MissedPunchResponse>) {
        if (result !is ApiResult.Success) {
            return
        }
        val data = result.data?.data
        renderSuggestions(data?.suggestedList.orEmpty())
        renderMissedHistory(data?.missedPunchList.orEmpty())
    }

    private fun renderSuggestions(items: List<MissedPunchSuggestion>) {
        binding.suggestedList.removeAllViews()
        if (items.isEmpty()) {
            binding.suggestedLabel.visibility = View.GONE
            binding.suggestedList.visibility = View.GONE
            return
        }
        binding.suggestedLabel.visibility = View.VISIBLE
        binding.suggestedList.visibility = View.VISIBLE
        items.forEach { item ->
            binding.suggestedList.addView(suggestionRow(item).root)
        }
    }

    private fun suggestionRow(item: MissedPunchSuggestion): ItemOtRequestBinding {
        val row = ItemOtRequestBinding.inflate(layoutInflater, binding.suggestedList, false)
        row.otDateText.text = item.dateLabel ?: item.workDate ?: "-"
        row.otStatusText.text = Lang.t("भेजें", "Send")
        row.otHoursText.text = AttendanceHindi.punchType(item.punchType) + Lang.t("  •  टैप करके रिक्वेस्ट भेजें", "  •  Tap to send a request")
        row.otReasonText.visibility = View.GONE
        row.root.setOnClickListener {
            sendSuggested(item.workDate, item.punchType)
        }
        return row
    }

    private fun sendSuggested(workDate: String?, punchType: String?) {
        if (sendingSuggestion || workDate.isNullOrBlank() || punchType.isNullOrBlank()) {
            return
        }
        sendingSuggestion = true
        viewModel.submitMissedPunch(punchType, DEFAULT_MISSED_REASON, workDate)
    }

    private fun renderMissedHistory(items: List<MissedPunchItem>) {
        binding.otHistoryLabel.visibility = View.VISIBLE
        binding.otHistoryList.visibility = View.VISIBLE
        binding.otHistoryList.removeAllViews()
        if (items.isEmpty()) {
            val empty = ItemOtRequestBinding.inflate(layoutInflater, binding.otHistoryList, false)
            empty.otDateText.text = Lang.t("अभी कोई रिक्वेस्ट नहीं", "No requests yet")
            empty.otStatusText.visibility = View.GONE
            empty.otHoursText.visibility = View.GONE
            empty.otReasonText.visibility = View.GONE
            binding.otHistoryList.addView(empty.root)
            return
        }
        items.forEach { item ->
            val row = ItemOtRequestBinding.inflate(layoutInflater, binding.otHistoryList, false)
            row.otDateText.text = item.workDate ?: "-"
            row.otStatusText.text = AttendanceHindi.status(item.status)
            OtStatusStyle.apply(row.otStatusText, item.status)
            row.otHoursText.text = AttendanceHindi.punchType(item.punchType)
            val reason = item.reason.orEmpty()
            row.otReasonText.text = reason
            row.otReasonText.visibility = if (reason.isBlank()) View.GONE else View.VISIBLE
            binding.otHistoryList.addView(row.root)
        }
    }

    private fun bindOtHistory(result: ApiResult<OtRequestResponse>) {
        if (result !is ApiResult.Success) {
            return
        }
        val items = result.data?.data?.otRequestList.orEmpty()
        binding.otHistoryLabel.visibility = View.VISIBLE
        binding.otHistoryList.visibility = View.VISIBLE
        binding.otHistoryList.removeAllViews()
        if (items.isEmpty()) {
            val empty = ItemOtRequestBinding.inflate(layoutInflater, binding.otHistoryList, false)
            empty.otDateText.text = Lang.t("अभी कोई रिक्वेस्ट नहीं", "No requests yet")
            empty.otStatusText.visibility = View.GONE
            empty.otHoursText.visibility = View.GONE
            empty.otReasonText.visibility = View.GONE
            binding.otHistoryList.addView(empty.root)
            return
        }
        items.forEach { binding.otHistoryList.addView(otRow(it).root) }
    }

    private fun otRow(item: OtRequestItem): ItemOtRequestBinding {
        val row = ItemOtRequestBinding.inflate(layoutInflater, binding.otHistoryList, false)
        row.otDateText.text = item.workDate ?: "-"
        row.otStatusText.text = AttendanceHindi.status(item.status)
        OtStatusStyle.apply(row.otStatusText, item.status)
        val hours = item.hours ?: 0
        val amount = item.approvedAmount
        row.otHoursText.text = buildString {
            append(Lang.t("$hours घंटे", "$hours h"))
            if (amount != null && amount > 0) {
                append("  •  ₹${amount.toInt()}")
            }
        }
        val reason = item.reason.orEmpty()
        row.otReasonText.text = reason
        row.otReasonText.visibility = if (reason.isBlank()) View.GONE else View.VISIBLE
        return row
    }

    private fun openWorkDatePicker() {
        val picker = DatePickerDialog(
            this,
            { _, year, month, day ->
                workDate.set(year, month, day)
                renderWorkDate()
            },
            workDate.get(Calendar.YEAR),
            workDate.get(Calendar.MONTH),
            workDate.get(Calendar.DAY_OF_MONTH),
        )
        picker.datePicker.maxDate = System.currentTimeMillis()
        val min = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -31) }
        picker.datePicker.minDate = min.timeInMillis
        picker.show()
    }

    private fun renderWorkDate() {
        binding.workDateText.text = hindiDate(workDate)
    }

    private fun apiWorkDate(): String {
        val year = workDate.get(Calendar.YEAR)
        val month = workDate.get(Calendar.MONTH) + 1
        val day = workDate.get(Calendar.DAY_OF_MONTH)
        return "%04d-%02d-%02d".format(year, month, day)
    }

    private fun hindiDate(calendar: Calendar): String {
        val months = arrayOf(
            Lang.t("जनवरी", "January"), Lang.t("फरवरी", "February"), Lang.t("मार्च", "March"), Lang.t("अप्रैल", "April"), Lang.t("मई", "May"), Lang.t("जून", "June"),
            Lang.t("जुलाई", "July"), Lang.t("अगस्त", "August"), Lang.t("सितंबर", "September"), Lang.t("अक्टूबर", "October"), Lang.t("नवंबर", "November"), Lang.t("दिसंबर", "December"),
        )
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val month = months[calendar.get(Calendar.MONTH)]
        val year = calendar.get(Calendar.YEAR)
        return "$day $month $year"
    }

    private fun showSending() {
        binding.submitButton.isEnabled = false
        binding.statusText.visibility = View.VISIBLE
        binding.statusText.text = Lang.t("भेज रहे हैं...", "Sending...")
    }

    private fun onSent(message: String?) {
        binding.submitButton.isEnabled = true
        Toast.makeText(this, message ?: Lang.t("रिक्वेस्ट भेज दी गई", "Request sent"), Toast.LENGTH_LONG).show()
        finish()
    }

    private fun onFailed(message: String?) {
        binding.submitButton.isEnabled = true
        binding.statusText.visibility = View.VISIBLE
        binding.statusText.text = message ?: Lang.t("रिक्वेस्ट नहीं गई", "Request not sent")
    }
}
