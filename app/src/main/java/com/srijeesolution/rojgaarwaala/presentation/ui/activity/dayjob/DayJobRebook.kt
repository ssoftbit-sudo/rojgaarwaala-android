package com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob

import android.app.Activity
import android.app.DatePickerDialog
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.srijeesolution.rojgaarwaala.R
import java.time.LocalDate

/** The call-back form, shared by the home box and the job screen. */
object DayJobRebook {
    /** Date first, then a chance to change the time and the wage before anything is sent. */
    fun edit(activity: Activity, title: String, wageNow: Int?, then: (String, String?, Int?) -> Unit) {
        val tomorrow = LocalDate.now().plusDays(1)
        DatePickerDialog(activity, { _, y, m, d ->
            val date = LocalDate.of(y, m + 1, d).toString()
            val wage = android.widget.EditText(activity).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                hint = "मज़दूरी ₹ / दिन"
                wageNow?.let { setText(it.toString()) }
            }
            val time = android.widget.EditText(activity).apply {
                inputType = android.text.InputType.TYPE_CLASS_DATETIME or android.text.InputType.TYPE_DATETIME_VARIATION_TIME
                hint = "समय, जैसे 08:30 (ख़ाली = पहले वाला)"
            }
            AlertDialog.Builder(activity, R.style.Theme_Rojgaarwaala_AlertDialog)
                .setTitle("बदलना हो तो बदलें")
                .setView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(DayJobUi.dp(context, 24), 0, DayJobUi.dp(context, 24), 0)
                    addView(wage)
                    addView(time)
                })
                .setPositiveButton("बुक करें") { _, _ ->
                    then(date, time.text.toString().trim().takeIf { Regex("\\d{2}:\\d{2}").matches(it) }, wage.text.toString().toIntOrNull())
                }
                .setNegativeButton("रहने दें", null)
                .show()
        }, tomorrow.year, tomorrow.monthValue - 1, tomorrow.dayOfMonth).apply {
            setTitle(title)
            datePicker.minDate = System.currentTimeMillis() - 1000
            datePicker.maxDate = System.currentTimeMillis() + 14L * 24 * 3600 * 1000
        }.show()
    }
}
