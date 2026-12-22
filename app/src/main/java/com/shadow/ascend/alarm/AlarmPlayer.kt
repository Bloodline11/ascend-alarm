package com.shadow.ascend.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.audiofx.LoudnessEnhancer
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.shadow.ascend.R
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.VolumeRamp

/**
 * Alarm audio: USAGE_ALARM (plays through DND/silent on the alarm stream), our own volume ramp,
 * optional alarm-stream boost to max (restored afterwards), output pinned to the built-in speaker
 * so it never plays only into earbuds, and a ToneGenerator fallback if no sound can be opened.
 * Pauses only for a phone call; other apps taking audio focus do not silence it.
 */
class AlarmPlayer(private val context: Context, private val log: (String, String) -> Unit = { _, _ -> }) {
    private val audio: AudioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var focusRequest: AudioFocusRequest? = null
    private var savedStreamVolume: Int? = null
    private var startedAt = 0L
    private var rampMs = 0L
    private var from = 1f
    private var to = 1f
    /** 1 = normal. Lower while he is actively solving the mission (see SolveVolume). */
    private var duckFactor = 1f
    private var pausedForCall = false
    private var enhancer: LoudnessEnhancer? = null
    private var keepMax = false
    private var volumeObserver: android.database.ContentObserver? = null
    private var lastForceLogAt = 0L

    val isPlaying: Boolean get() = player != null || tone != null

    /** True when sound is really coming out (a paused-for-call player counts as fine), not just an object that exists. */
    val isAudible: Boolean get() = tone != null || pausedForCall || runCatching { player?.isPlaying == true }.getOrDefault(false)

    /** True when the loudness boost effect is attached and enabled. */
    val boostActive: Boolean get() = enhancer?.enabled == true

    fun start(
        sources: List<Uri>,
        startVolume: Float,
        endVolume: Float,
        rampMillis: Long,
        boostStream: Boolean,
        loudnessBoost: Boolean = false,
        loopFromMs: Long = 0L,
    ) {
        stop()
        // A new ring or check always starts at its own volume, never inheriting a lowered or silent solve level.
        duckFactor = 1f
        adjustStream(boostStream)
        keepMax = boostStream
        if (boostStream) watchVolumeKeys()
        logRoute()
        requestFocus()
        from = startVolume
        to = endVolume
        rampMs = rampMillis
        startedAt = SystemClock.elapsedRealtime()
        player = sources.firstNotNullOfOrNull { open(it, if (it == sources.first()) loopFromMs else 0L) }
        if (player == null) {
            log("error", "No sound could be opened, using the built-in beeper")
            startTone()
        } else if (loudnessBoost) {
            attachBoost(player!!)
        }
        applyVolume()
        handler.post(tick)
    }

    /**
     * Scales the playing volume by [factor] (1 = full, 0 = silent but still playing and still counting as ringing).
     * The +6 dB loudness boost is switched off while lowered so it cannot lift a quiet alarm back up.
     */
    fun setDuckFactor(factor: Float) {
        val f = factor.coerceIn(0f, 1f)
        if (duckFactor == f) return
        duckFactor = f
        runCatching { enhancer?.enabled = f >= 1f }
        applyVolume()
    }

    /** Moves the volume from wherever it is now to [target] over [millis]. */
    fun rampTo(target: Float, millis: Long) {
        from = VolumeRamp.volumeAt(SystemClock.elapsedRealtime() - startedAt, rampMs, from, to)
        to = target
        rampMs = millis
        startedAt = SystemClock.elapsedRealtime()
        applyVolume()
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        player?.let { p ->
            runCatching { p.stop() }
            p.release()
        }
        player = null
        tone?.release()
        tone = null
        runCatching { enhancer?.release() }
        enhancer = null
        pausedForCall = false
        focusRequest?.let { audio.abandonAudioFocusRequest(it) }
        focusRequest = null
        keepMax = false
        volumeObserver?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
        volumeObserver = null
        savedStreamVolume?.let { v -> runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } }
        savedStreamVolume = null
    }

    /** Re-forces the alarm stream to maximum if the volume keys (or anything else) lowered it while ringing. */
    private fun watchVolumeKeys() {
        volumeObserver?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
        val observer = object : android.database.ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) = forceMax()
        }
        volumeObserver = observer
        runCatching { context.contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, observer) }
    }

    fun forceMax() {
        if (!keepMax) return
        runCatching {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            if (current < max) {
                if (savedStreamVolume == null) savedStreamVolume = current
                audio.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
                val now = SystemClock.elapsedRealtime()
                if (now - lastForceLogAt > 5_000L) {
                    lastForceLogAt = now
                    log("player", "Alarm volume was lowered to $current/$max, forced back to maximum")
                }
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            forceMax()
            applyVolume()
            if (pausedForCall && !inCall()) {
                pausedForCall = false
                runCatching { player?.start() }
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun applyVolume() {
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        val v = VolumeRamp.volumeAt(elapsed, rampMs, from, to) * duckFactor
        runCatching { player?.setVolume(v, v) }
    }

    private fun open(uri: Uri, loopFromMs: Long = 0L): MediaPlayer? {
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(attributes)
            mp.setDataSource(context, uri)
            if (loopFromMs > 0) {
                // Play the whole file once, then loop from the steady tail.
                mp.setOnCompletionListener { m ->
                    runCatching {
                        m.seekTo(loopFromMs.toInt())
                        m.start()
                    }
                }
            } else {
                mp.isLooping = true
            }
            mp.prepare()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) speaker()?.let { mp.setPreferredDevice(it) }
            mp.setOnErrorListener { _, what, extra ->
                log("error", "Player error what=$what extra=$extra")
                false
            }
            mp.setVolume(from, from)
            mp.start()
            log("player", "Playing ${uri.lastPathSegment ?: uri} (playing=${mp.isPlaying})")
            mp
        } catch (e: Exception) {
            log("error", "Could not play $uri: ${e.javaClass.simpleName} ${e.message}")
            mp.release()
            null
        }
    }

    /** +6 dB through LoudnessEnhancer. Optional: the alarm still plays if the effect is missing. */
    private fun attachBoost(mp: MediaPlayer) {
        try {
            val e = LoudnessEnhancer(mp.audioSessionId)
            e.setTargetGain(BOOST_MB)
            e.enabled = true
            enhancer = e
            log("player", "Loudness boost on (+${BOOST_MB / 100} dB)")
        } catch (t: Throwable) {
            enhancer = null
            log("player", "Loudness boost unavailable: ${t.javaClass.simpleName}")
        }
    }

    private fun logRoute() {
        runCatching {
            val stream = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val outs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.filter { it != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && it != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE && it != AudioDeviceInfo.TYPE_TELEPHONY }
            log("player", "Alarm volume $stream/$max, extra outputs=$outs")
        }
    }

    private fun speaker(): AudioDeviceInfo? =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    private fun startTone() {
        val generator = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME) }.getOrNull() ?: return
        tone = generator
        val beep = object : Runnable {
            override fun run() {
                if (tone == null) return
                runCatching { generator.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900) }
                handler.postDelayed(this, 1_200)
            }
        }
        handler.post(beep)
    }

    private fun adjustStream(boost: Boolean) {
        runCatching {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            val target = when {
                boost -> max
                current == 0 -> (max * 2) / 3
                else -> current
            }
            if (target != current) {
                savedStreamVolume = current
                audio.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
            }
        }
    }

    private fun requestFocus() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                        if (inCall()) {
                            pausedForCall = true
                            runCatching { player?.pause() }
                        }
                    AudioManager.AUDIOFOCUS_GAIN -> if (pausedForCall) {
                        pausedForCall = false
                        runCatching { player?.start() }
                    }
                }
            }, handler)
            .build()
        focusRequest = request
        runCatching { audio.requestAudioFocus(request) }
    }

    private fun inCall(): Boolean =
        audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION

    private companion object {
        const val BOOST_MB = 600
    }
}

/** Sound choice: chosen sound, else weekly rotation (so he doesn't habituate), always with fallbacks. */
object Sounds {
    fun raw(context: Context, id: Int): Uri = Uri.parse("android.resource://${context.packageName}/$id")

    fun main(context: Context, config: AlarmConfig, epochDay: Long): List<Uri> {
        val bundled = raw(context, R.raw.ascend_alarm)
        val list = mutableListOf<Uri>()
        val tone = Tones.chosen(config)
        val chosen = config.soundUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (tone != null) list += raw(context, tone.res) else if (chosen != null) list += chosen
        list += bundled
        runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM) }.getOrNull()?.let { list += it }
        return list.distinct()
    }

    fun gentle(context: Context): List<Uri> = listOf(raw(context, Tones.preAlarm.res), raw(context, R.raw.ascend_gentle), raw(context, R.raw.ascend_alarm))
}
