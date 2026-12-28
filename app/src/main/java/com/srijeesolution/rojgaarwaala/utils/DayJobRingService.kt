package com.srijeesolution.rojgaarwaala.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.srijeesolution.rojgaarwaala.R

/**
 * Keeps the phone awake and the app running while a 1 Day Job alert rings and is read
 * aloud. Without it Android freezes the app a moment after the push arrives, so with the
 * app closed or the screen off nothing was heard. Ends by itself within three minutes.
 */
class DayJobRingService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val end = Runnable { stopSelf() }
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0)
        } catch (e: Exception) {
            Log.w(TAG, "Could not go foreground", e)
        }
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rojgaarwaala:day_job_ring")
                .apply { setReferenceCounted(false) }
        }
        wake?.acquire(MAX_MS)
        val words = intent?.getStringExtra(EXTRA_WORDS)
        val alertId = intent?.getIntExtra(EXTRA_ALERT, 0) ?: 0
        main.removeCallbacks(end)
        if (intent?.getBooleanExtra(EXTRA_RING, false) == true) {
            // The voice may still be speaking when the worker answers; leave it a moment.
            DayJobChime.ringUntilAnswered(this, alertId, words) { endIn(1_000) }
            // Set after: starting a new ring ends the one before it.
            endIn(MAX_MS)
        } else {
            endIn(ONCE_MS)
            DayJobChime.playThen(this) { DayJobSpeaker.speak(this, words) }
        }
        return START_NOT_STICKY
    }

    private fun endIn(ms: Long) {
        main.removeCallbacks(end)
        main.postDelayed(end, ms)
    }

    /** Android 14+: the short service's time is up. */
    override fun onTimeout(startId: Int) = stopSelf()

    override fun onDestroy() {
        main.removeCallbacks(end)
        wake?.takeIf { it.isHeld }?.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun notification() = run {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "घंटी बजते समय", NotificationManager.IMPORTANCE_LOW))
        }
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("1 दिन का काम: घंटी बज रही है")
            .setSilent(true)
            .build()
    }

    companion object {
        private const val TAG = "DayJobRingService"
        private const val CHANNEL = "day_job_ringing"
        private const val NOTIFICATION_ID = 7302
        private const val EXTRA_WORDS = "words"
        private const val EXTRA_ALERT = "alert"
        private const val EXTRA_RING = "ring"
        private const val MAX_MS = 150_000L
        private const val ONCE_MS = 25_000L

        /** False when Android did not let the app start it; the caller must make a sound another way. */
        fun start(context: Context, alertId: Int, words: String?, ring: Boolean): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, DayJobRingService::class.java)
                .putExtra(EXTRA_ALERT, alertId).putExtra(EXTRA_WORDS, words).putExtra(EXTRA_RING, ring))
            true
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException: the push was not sent as urgent.
            Log.w(TAG, "Not allowed to start", e)
            false
        }
    }
}
