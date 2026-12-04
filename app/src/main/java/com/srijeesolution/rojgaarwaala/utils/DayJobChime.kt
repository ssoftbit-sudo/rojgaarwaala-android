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
