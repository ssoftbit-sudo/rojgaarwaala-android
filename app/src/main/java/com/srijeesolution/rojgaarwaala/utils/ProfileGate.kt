package com.srijeesolution.rojgaarwaala.utils

import android.content.Context
import android.content.Intent
import com.srijeesolution.rojgaarwaala.data.remote.model.UserData
import com.srijeesolution.rojgaarwaala.presentation.ui.activity.ProfileActivity
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefs
import com.srijeesolution.rojgaarwaala.utils.sp.SharedPrefsConstant

/**
 * Everything is open after login. The candidate profile (name, mobile, category,
 * district, map pin) must be finished only to apply; Home shows a small reminder.
 */
object ProfileGate {
    fun isComplete(sharedPrefs: SharedPrefs): Boolean {
        return sharedPrefs.getPrefs(SharedPrefsConstant.CANDIDATE_PROFILE_COMPLETE, false)
    }

    fun remember(sharedPrefs: SharedPrefs, complete: Boolean) {
        sharedPrefs.setPrefsData(Pair(SharedPrefsConstant.CANDIDATE_PROFILE_COMPLETE, complete))
    }

    fun remember(sharedPrefs: SharedPrefs, user: UserData?) {
        remember(sharedPrefs, !needsCompletion(user))
    }

    fun needsCompletion(user: UserData?): Boolean {
        if (user?.candidateProfileComplete == true) return false
        if (user?.needsProfileCompletion == false) return false
        return true
    }

    fun clear(sharedPrefs: SharedPrefs) {
        sharedPrefs.removeSharedPrefs(SharedPrefsConstant.CANDIDATE_PROFILE_COMPLETE)
    }

    /** Opened from "Apply": closes by itself once the profile is saved complete. */
    fun forApplyIntent(context: Context): Intent {
        return Intent(context, ProfileActivity::class.java).putExtra(EXTRA_FOR_APPLY, true)
    }

    const val EXTRA_FOR_APPLY = "extra_for_apply"

    /** The Home reminder stays away for a week after it is closed. */
    fun showReminder(sharedPrefs: SharedPrefs): Boolean = !isComplete(sharedPrefs) &&
        System.currentTimeMillis() - sharedPrefs.getPrefs(KEY_REMINDER_CLOSED, 0L) > REMINDER_REST_MS

    fun closeReminder(sharedPrefs: SharedPrefs) {
        sharedPrefs.setPrefsData(Pair(KEY_REMINDER_CLOSED, System.currentTimeMillis()))
    }

    private const val KEY_REMINDER_CLOSED = "profile_reminder_closed_at"
    private const val REMINDER_REST_MS = 7 * 24 * 60 * 60 * 1000L
}
