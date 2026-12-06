package com.shadow.ascend.alarm

import com.shadow.ascend.R
import com.shadow.ascend.domain.AlarmConfig

enum class ToneCategory(val label: String) { WAKE_SCIENCE("Wake science"), EXTRA_LOUD("Crazy loud") }

/**
 * A built-in alarm tone. [loudnessDb] is the A-weighted level of the loop in dBFS, measured by
 * tools/make_tones.py (higher is louder). [loopFromMs] > 0 means the file plays once from the start
 * and then loops from that point (used by the rising Sunrise Ramp). [why] is the plain-English reason shown in the picker.
 */
data class Tone(
    val id: String,
    val name: String,
    val res: Int,
    val category: ToneCategory,
    val loudnessDb: Double,
    val why: String,
    val loopFromMs: Long = 0L,
)

object Tones {
    const val DEFAULT_ID = "deep_sleeper"
    const val PRE_ALARM_ID = "gentle_rise"

    /** Honest framing for the Wake science group. */
    const val SCIENCE_NOTE = "Designs informed by sleep research. They are not medical claims, and nothing beats a loud alarm and getting up."

    private val all = listOf(
        Tone("deep_sleeper", "Deep Sleeper", R.raw.tone_deep_sleeper, ToneCategory.WAKE_SCIENCE, -9.7,
            "A low 520 Hz square wave, the best studied signal for waking from deep sleep, layered with detuned tones and an uneven rhythm you can't tune out."),
        Tone("sunrise_ramp", "Sunrise Ramp", R.raw.tone_sunrise_ramp, ToneCategory.WAKE_SCIENCE, -17.6,
            "Melodic notes that climb in pitch and speed for 40 seconds, then hold. Melodic alarms are linked to less morning grogginess.", loopFromMs = 40_000L),
        Tone("arousal_pulse", "Arousal Pulse", R.raw.tone_arousal_pulse, ToneCategory.WAKE_SCIENCE, -8.2,
            "Pulses centred on 3 kHz, where hearing is most sensitive, chopped about four times a second and slowly speeding up."),
        Tone("cortex_sweep", "Cortex Sweep", R.raw.tone_cortex_sweep, ToneCategory.WAKE_SCIENCE, -10.6,
            "Chirps sweeping 500 Hz to 4 kHz in uneven lengths. A sound that keeps changing is harder for the brain to get used to."),
        Tone("gentle_rise", "Gentle Rise", R.raw.tone_gentle_rise, ToneCategory.WAKE_SCIENCE, -18.2,
            "Soft rising chimes for the pre-alarm, so the main alarm meets lighter sleep."),
        Tone("overdrive", "Overdrive", R.raw.tone_overdrive, ToneCategory.EXTRA_LOUD, -4.9,
            "Stacked buzzing square waves around 2 to 4 kHz, chopped hard at 12 times a second."),
        Tone("red_alert", "Red Alert", R.raw.tone_red_alert, ToneCategory.EXTRA_LOUD, -4.3,
            "A fast 2 to 4 kHz sweep with noise, switched on and off 16 times a second."),
        Tone("no_mercy", "No Mercy", R.raw.tone_no_mercy, ToneCategory.EXTRA_LOUD, -4.2,
            "Three square waves in the 2 to 4 kHz band plus noise, almost no gaps."),
        Tone("air_raid", "Air Raid", R.raw.tone_air_raid, ToneCategory.EXTRA_LOUD, -3.2,
            "A rising and falling wail built from 2.5 to 4.5 kHz square waves, chopped 14 times a second. The loudest of all."),
    )

    /** Grouped for the picker. Crazy loud is listed loudest first; Wake science keeps its listed order. */
    val grouped: Map<ToneCategory, List<Tone>> = ToneCategory.entries.associateWith { cat ->
        all.filter { it.category == cat }.let { list ->
            if (cat == ToneCategory.EXTRA_LOUD) list.sortedByDescending { it.loudnessDb } else list
        }
    }

    val list: List<Tone> get() = ToneCategory.entries.flatMap { grouped.getValue(it) }

    fun byId(id: String?): Tone? = all.firstOrNull { it.id == id }

    val default: Tone get() = byId(DEFAULT_ID)!!
    val preAlarm: Tone get() = byId(PRE_ALARM_ID)!!

    /**
     * The built-in tone for the main alarm: the saved choice, else Deep Sleeper. Null only when a custom
     * file or phone tone is saved and no built-in tone was picked.
     */
    fun chosen(config: AlarmConfig): Tone? = byId(config.toneId) ?: if (config.soundUri == null) default else null

    /** Loudness boost is on unless he switches it off. */
    fun boostEnabled(config: AlarmConfig): Boolean = config.loudnessBoost ?: true
}
