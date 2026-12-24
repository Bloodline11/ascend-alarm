package com.shadow.ascend.domain

import kotlinx.serialization.Serializable
import kotlin.random.Random

/** How he proves he is really awake. Never steps: he should not have to walk to prove it. */
@Serializable
enum class ProofType(val label: String) {
    /** Scan the registered code, which lives away from the bed. */
    SCAN("Scan code"),

    /** Fallback when no code can be scanned: three fresh random 8 character codes, typed. Flagged in Reliability. */
    TYPING("Typed codes"),
}

@Serializable
enum class ProofMode(val label: String) {
    AUTO("Auto"),
    SCAN("Scan code"),
}

/** What this phone can do right now (permissions included). */
data class ProofCaps(val camera: Boolean, val codeRegistered: Boolean) {
    val scan: Boolean get() = camera && codeRegistered
}

object ProofPolicy {
    /** Picks the proof for check number [index] (0 is the pre-alarm or the first check). Never returns an unavailable type. */
    @Suppress("UNUSED_PARAMETER")
    fun choose(mode: ProofMode, caps: ProofCaps, index: Int): ProofType = resolve(ProofType.SCAN, caps)

    /** The wanted type if it works, else typing. Never locks him out. */
    fun resolve(wanted: ProofType, caps: ProofCaps): ProofType = when {
        wanted == ProofType.SCAN && caps.scan -> ProofType.SCAN
        else -> ProofType.TYPING
    }

    /** True when what the settings ask for is not what he will get (flag it in Reliability). */
    fun degraded(mode: ProofMode, caps: ProofCaps): Boolean = !caps.scan

    fun describe(mode: ProofMode, caps: ProofCaps): String = when {
        caps.scan -> "Scanning your registered code."
        else -> "No code to scan (${if (!caps.camera) "camera off" else "none registered"}). Typing random codes instead. Weaker, fix this."
    }
}

/** Human-possible minimum times, and the typed-code generator. */
object ProofRules {
    const val STEP_TARGET = 30
    const val MIN_STEPS_MS = 12_000L
    const val MIN_SCAN_MS = 6_000L
    const val MIN_TYPING_MS = 20_000L
    const val CODE_LENGTH = 8
    /** A typed code cannot be accepted sooner than this after it appeared. */
    const val MIN_CODE_MS = 2_000L
    const val TYPING_ONLY_CODES = 3

    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

    fun minMs(type: ProofType): Long = when (type) {
        ProofType.SCAN -> MIN_SCAN_MS
        ProofType.TYPING -> MIN_TYPING_MS
    }

    /** A fresh code that never repeats a character next to itself and never equals [previous]. */
    fun newCode(random: Random = Random.Default, previous: String? = null): String {
        while (true) {
            val code = buildString {
                repeat(CODE_LENGTH) {
                    var ch: Char
                    do { ch = ALPHABET[random.nextInt(ALPHABET.length)] } while (isNotEmpty() && last() == ch)
                    append(ch)
                }
            }
            if (previous == null || !code.equals(previous, ignoreCase = true)) return code
        }
    }

    fun codeMatches(code: String, typed: String): Boolean = code.equals(typed.trim().replace(" ", ""), ignoreCase = true)

    /** Default total time for a task, by kind. 0 in settings means these. */
    fun defaultTaskLimitMs(heavy: Boolean): Long = if (heavy) 180_000L else 90_000L
}

/**
 * Accepts steps only (used by the Steps mission quiz, not by any awake proof) while they look like walking: a sustained cadence of roughly 1 to 3 steps a second.
 * Shaking the phone makes short fast bursts and pauses, and fails here. Feed it every step event.
 */
class StepPlausibility(private val target: Int = ProofRules.STEP_TARGET) {
    var count: Int = 0
        private set
    var rejected: Int = 0
        private set
    private var firstAt = 0L
    private var lastAt = 0L
    private var violations = 0

    val complete: Boolean get() = count >= target

    /** Returns true when the step counted. */
    fun onStep(atMs: Long): Boolean {
        if (complete) return false
        if (count == 0) {
            firstAt = atMs; lastAt = atMs; count = 1
            return true
        }
        val gap = atMs - lastAt
        when {
            gap < MIN_GAP_MS -> {
                // Faster than 3.5 steps a second is not walking. Three of these in a run throws the run away.
                rejected++
                violations++
                if (violations >= 3) reset()
                return false
            }
            gap > MAX_GAP_MS -> {
                // A long pause: start the run again from this step.
                reset()
                firstAt = atMs; lastAt = atMs; count = 1
                return true
            }
        }
        count++
        lastAt = atMs
        if (violations > 0 && count % 6 == 0) violations--
        return true
    }

    /** True only when the whole run was a believable walk: cadence 1 to 3 steps a second. */
    fun accepted(): Boolean {
        if (!complete) return false
        val seconds = (lastAt - firstAt) / 1000.0
        if (seconds < ProofRules.MIN_STEPS_MS / 1000.0 - 4) return false
        val cadence = (count - 1) / seconds
        return cadence in 1.0..3.0
    }

    /** Called when the run is complete but implausible: throw it away so he has to walk again. */
    fun reset() {
        count = 0
        violations = 0
        firstAt = 0L
        lastAt = 0L
    }

    companion object {
        const val MIN_GAP_MS = 285L
        const val MAX_GAP_MS = 2_500L
    }
}
