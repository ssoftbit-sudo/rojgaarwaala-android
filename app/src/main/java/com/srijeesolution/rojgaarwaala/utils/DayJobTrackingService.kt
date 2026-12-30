package com.srijeesolution.rojgaarwaala.utils

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.srijeesolution.rojgaarwaala.R
import com.srijeesolution.rojgaarwaala.data.repository.DayJobOutcome
import com.srijeesolution.rojgaarwaala.data.repository.DayJobRepository
import com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobDetailActivity
import com.srijeesolution.rojgaarwaala.presentation.ui.activity.dayjob.DayJobFlash
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Sends the worker's position to the company while they are on the way to a job.
 * Runs only after the worker taps "घर से निकल पड़ा", always with a visible
 * notification, and stops on arrival (the server says so) or when they tap
 * "लोकेशन बंद करें" on the job screen or the notification. The booking stays.
 * It uses "while using the app" location; it is started from the open screen.
 */
@AndroidEntryPoint
class DayJobTrackingService : Service() {

    companion object {
        private const val CHANNEL = "day_job_tracking"
        private const val NOTIFICATION_ID = 4711
        private const val EXTRA_BOOKING = "booking_id"
        private const val EXTRA_JOB = "job_id"
        private const val ACTION_STOP = "stop"
        private const val STOP_CALL_MS = 10_000L
        private const val INTERVAL_MS = 15_000L

        fun start(context: Context, bookingId: Int, jobId: Int) {
            val intent = Intent(context, DayJobTrackingService::class.java)
                .putExtra(EXTRA_BOOKING, bookingId).putExtra(EXTRA_JOB, jobId)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, DayJobTrackingService::class.java).setAction(ACTION_STOP))
        }

        /** The booking being shared now, or 0. In memory only: if the app is killed, sharing has ended too. */
        @Volatile
        var activeBooking = 0
            private set
    }

    @Inject lateinit var repository: DayJobRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var bookingId = 0
    private var jobId = 0

    /** One position call at a time, so none can land after the stop call and show the worker again. */
    private val calls = Mutex()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val fix = result.lastLocation ?: return
            val id = bookingId
            scope.launch {
                calls.withLock {
                    if (activeBooking != id) return@withLock // stopped while this one waited
                    when (val sent = repository.sendLocation(id, fix.latitude, fix.longitude)) {
                        is DayJobOutcome.Ok -> if (sent.data?.stop == true && activeBooking == id) {
                            if (sent.data.arrived) DayJobSpeaker.speak(this@DayJobTrackingService, "आप पहुँच गए।")
                            withContext(Dispatchers.Main) { finish(tellServer = false) }
                        }
                        is DayJobOutcome.Fail -> Unit // try again with the next fix
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finish(tellServer = true)
            return START_NOT_STICKY
        }
        bookingId = intent?.getIntExtra(EXTRA_BOOKING, 0) ?: 0
        jobId = intent?.getIntExtra(EXTRA_JOB, 0) ?: 0
        val allowed = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (bookingId == 0 || !allowed) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        activeBooking = bookingId
        requestUpdates()
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        client.removeLocationUpdates(callback)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateDistanceMeters(20f)
            .build()
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
    }

    private fun finish(tellServer: Boolean) {
        val id = activeBooking
        client.removeLocationUpdates(callback)
        activeBooking = 0
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // An open job screen shows the new state at once.
        sendBroadcast(Intent(DayJobFlash.ACTION_CHANGED).setPackage(packageName))
        if (!tellServer || id == 0) {
            stopSelf()
            return
        }
        // Tell the server first: onDestroy cancels the scope. If the call fails, the company's map drops them by itself.
        scope.launch {
            withTimeoutOrNull(STOP_CALL_MS) { calls.withLock { repository.stopLocation(id) } }
            withContext(Dispatchers.Main) { if (activeBooking == 0) stopSelf() }
        }
    }

    override fun onDestroy() {
        activeBooking = 0
        client.removeLocationUpdates(callback)
        scope.cancel()
        super.onDestroy()
    }

    private fun notification() = run {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, Lang.t("काम पर जाते समय लोकेशन", "Location on the way to work"), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(this, 1, DayJobDetailActivity.intent(this, jobId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, DayJobTrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(Lang.t("कंपनी आपकी लोकेशन देख रही है", "The company can see your location"))
            .setContentText(Lang.t("काम की जगह पहुँचते ही अपने-आप बंद हो जाएगा।", "Stops on its own when you reach the work place."))
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, Lang.t("लोकेशन बंद करें", "Stop sharing location"), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}
