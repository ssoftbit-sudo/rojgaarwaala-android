package com.srijeesolution.rojgaarwaala.utils

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * "जाऊँगा" / "नहीं जाऊँगा" pressed on the notification a team member gets when their
 * leader picks them: answers the server without opening the app, then says and shows
 * what happened.
 */
@AndroidEntryPoint
class DayJobTeamAnswerReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: DayJobRepository

    override fun onReceive(context: Context, intent: Intent) {
        val bookingId = intent.getIntExtra(EXTRA_BOOKING, 0)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION, 0)
        if (bookingId == 0) return
        DayJobChime.stop()
        val yes = intent.action == ACTION_YES
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            val result = if (yes) repository.book(bookingId) else repository.cancelBooking(bookingId)
            val (title, words) = when (result) {
                is DayJobOutcome.Ok -> if (yes) Lang.t("काम बुक हो गया", "Job booked") to Lang.t("बधाई हो! काम बुक हो गया है। घर से निकलते समय, घर से निकल पड़ा दबाइए।", "Congratulations! The job is booked. Tap Left home when you leave.")
                    else Lang.t("ठीक है, नहीं जाएँगे", "OK, not going") to Lang.t("ठीक है। लीडर को बता दिया कि आप नहीं जाएँगे।", "OK. We told the leader you are not going.")
                is DayJobOutcome.Fail -> Lang.t("नहीं हो पाया", "Could not do it") to result.message
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(notificationId, NotificationCompat.Builder(context, NotificationUtils.DAY_JOB_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(words)
                .setStyle(NotificationCompat.BigTextStyle().bigText(words))
                .setAutoCancel(true)
                .build())
            DayJobSpeaker.speak(context, words)
            context.sendBroadcast(Intent(com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobFlash.ACTION_CHANGED).setPackage(context.packageName))
            pending.finish()
        }
    }

    companion object {
        const val ACTION_YES = "com.srijeesolution.rojgaarwaala.DAY_JOB_TEAM_YES"
        const val ACTION_NO = "com.srijeesolution.rojgaarwaala.DAY_JOB_TEAM_NO"
        const val EXTRA_BOOKING = "booking_id"
        const val EXTRA_NOTIFICATION = "notification_id"
    }
}
