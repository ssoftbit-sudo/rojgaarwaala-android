package com.srijeesolution.rojgaarwaala.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.srijeesolution.rojgaarwaala.R

/**
 * The "टिंग-टिंग" before a 1 Day Job alert is read aloud, so a worker or supervisor
 * looks up even with the phone in a pocket. Plays as an alarm sound, so it rings with
 * the phone on silent too; the voice starts once it ends.
 */
object DayJobChime {

    private var player: MediaPlayer? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var ringing: Runnable? = null
    private var onEnd: (() -> Unit)? = null

    /** The ringing is over, however it ended; told once. */
    private fun ended() {
        val told = onEnd
        onEnd = null
        told?.invoke()
    }

    /** Gap between rings while new work waits for an answer. */
    private const val RING_GAP_MS = 4_500L

    /** Rings stop by themselves after this, so a phone left alone does not ring all day. */
    private const val RING_FOR_MS = 2 * 60_000L

    /**
     * New work: "टिंग" now, the words once, then "टिंग" every few seconds until the
     * worker answers (accept / reject / opens or swipes away the notification).
     */
    fun ringUntilAnswered(context: Context, notificationId: Int, words: String?, onEnd: () -> Unit = {}) {
        stop()
        this.onEnd = onEnd
        val app = context.applicationContext
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val until = System.currentTimeMillis() + RING_FOR_MS
        val tick = object : Runnable {
            override fun run() {
                val stillShown = manager.activeNotifications.any { it.id == notificationId }
                if (ringing !== this || !stillShown || System.currentTimeMillis() > until) {
                    if (ringing === this) {
                        ringing = null
                        ended()
                    }
                    return
                }
                playThen(app) { if (ringing === this) main.postDelayed(this, RING_GAP_MS) }
            }
        }
        ringing = tick
        playThen(app) {
            DayJobSpeaker.speak(app, words)
            if (ringing === tick) main.postDelayed(tick, RING_GAP_MS + 4_000L)
        }
    }

    /** The worker answered: stop ringing. */
    fun stop() {
        ringing?.let { main.removeCallbacks(it) }
        ringing = null
        player?.release()
        player = null
        ended()
    }

    fun playThen(context: Context, then: () -> Unit) {
        player?.release()
        val mp = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                val file = context.resources.openRawResourceFd(R.raw.day_job_ting)
                setDataSource(file.fileDescriptor, file.startOffset, file.length)
                file.close()
                prepare()
            }
        }.getOrNull()
        if (mp == null) {
            then()
            return
        }
        player = mp
        mp.setOnCompletionListener {
            it.release()
            if (player === it) player = null
            then()
        }
        mp.start()
    }
}
