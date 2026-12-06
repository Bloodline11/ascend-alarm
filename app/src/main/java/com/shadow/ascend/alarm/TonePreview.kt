package com.shadow.ascend.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/**
 * Tap-to-preview in the tone picker: 3 seconds at a capped volume, never touching the alarm stream
 * volume, and stopped as soon as the picker is left. The real alarm is much louder.
 */
class TonePreview(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null

    fun play(toneId: String, onDone: () -> Unit = {}) {
        stop()
        val tone = Tones.byId(toneId) ?: return
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            mp.setDataSource(context, Sounds.raw(context, tone.res))
            mp.prepare()
            mp.setVolume(VOLUME, VOLUME)
            mp.start()
            player = mp
            handler.postDelayed({
                stop()
                onDone()
            }, PREVIEW_MS)
        } catch (e: Exception) {
            runCatching { mp.release() }
            player = null
            onDone()
        }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.let { p ->
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        player = null
    }

    val isPlaying: Boolean get() = player != null

    companion object {
        const val PREVIEW_MS = 3_000L
        const val VOLUME = 0.3f
    }
}
