package com.shadow.ascend.domain

import kotlinx.serialization.Serializable
import kotlin.random.Random

/** How he proves he is really awake. Every kind needs him out of bed or at least upright and typing. */
@Serializable
enum class ProofType(val label: String) {
    /** Scan the registered code, which lives away from the bed. */
    SCAN("Scan code"),

    /** Walk 30 real steps, then type a random code. */
    STEPS("Steps and typing"),

    /** Last resort when there is no camera and no step sensor: three random codes. Weaker, and flagged. */
    TYPING("Typing only"),
}

@Serializable
enum class ProofMode(val label: String) {
    AUTO("Auto"),
    SCAN("Scan code"),
    STEPS("Steps and typing"),
}

/** What this phone can do right now (permissions and sensors included). */
data class ProofCaps(val camera: Boolean, val codeRegistered: Boolean, val steps: Boolean) {
    val scan: Boolean get() = camera && codeRegistered
}

object ProofPolicy {
    /** Picks the proof for check number [index] (0 is the pre-alarm or the first check). Never returns an unavailable type. */
    fun choose(mode: ProofMode, caps: ProofCaps, index: Int): ProofType {
        val wanted = when (mode) {
            ProofMode.SCAN -> ProofType.SCAN
            ProofMode.STEPS -> ProofType.STEPS
            // Rotate so it cannot become muscle memory: scan, steps, scan, steps.
            ProofMode.AUTO -> if (caps.scan && caps.steps) (if (index % 2 == 0) ProofType.SCAN else ProofType.STEPS) else if (caps.scan) ProofType.SCAN else ProofType.STEPS
        }
        return resolve(wanted, caps)
    }

    /** The wanted type if it works, else the next available one, else typing. Never locks him out. */
    fun resolve(wanted: ProofType, caps: ProofCaps): ProofType = when {
        wanted == ProofType.SCAN && caps.scan -> ProofType.SCAN
        wanted == ProofType.STEPS && caps.steps -> ProofType.STEPS
        wanted == ProofType.TYPING -> ProofType.TYPING
        caps.scan -> ProofType.SCAN
        caps.steps -> ProofType.STEPS
        else -> ProofType.TYPING
    }

    /** True when what the settings ask for is not what he will get (flag it in Reliability). */
    fun degraded(mode: ProofMode, caps: ProofCaps): Boolean = when (mode) {
        ProofMode.AUTO -> !(caps.scan || caps.steps) || !(caps.scan && caps.steps)
        ProofMode.SCAN -> !caps.scan
        ProofMode.STEPS -> !caps.steps
    }

    fun describe(mode: ProofMode, caps: ProofCaps): String = when {
        !caps.scan && !caps.steps -> "No camera code and no step sensor: typing only. Fix this."
        mode == ProofMode.SCAN && !caps.scan -> "Scan is not available (${if (!caps.camera) "camera off" else "no code registered"}). Using steps and typing."
        mode == ProofMode.STEPS && !caps.steps -> "Steps are not available. Using the code scan."
        mode == ProofMode.AUTO && !caps.scan -> "No code to scan (${if (!caps.camera) "camera off" else "none registered"}). Using steps and typing."
        mode == ProofMode.AUTO && !caps.steps -> "No step sensor or permission. Using the code scan only."
        mode == ProofMode.AUTO -> "Scan and steps, alternating."
        mode == ProofMode.SCAN -> "Scanning your registered code."
        else -> "Walking 30 steps then typing a code."
    }
}

/** Human-possible minimum times, and the typed-code generator. */
object ProofRules {
    const val STEP_TARGET = 30
    const val MIN_SCAN_MS = 6_000L
    const val MIN_STEPS_MS = 12_000L
    const val MIN_TYPING_MS = 20_000L
    const val CODE_LENGTH = 6
    /** A typed code cannot be accepted sooner than this after it appeared. */
    const val MIN_CODE_MS = 2_000L
    const val TYPING_ONLY_CODES = 3

    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

    fun minMs(type: ProofType): Long = when (type) {
        ProofType.SCAN -> MIN_SCAN_MS
        ProofType.STEPS -> MIN_STEPS_MS
        ProofType.TYPING -> MIN_TYPING_MS
    }

    fun newCode(random: Random = Random.Default): String = buildString { repeat(CODE_LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    fun codeMatches(code: String, typed: String): Boolean = code.equals(typed.trim().replace(" ", ""), ignoreCase = true)

    /** Default total time for a task, by kind. 0 in settings means these. */
    fun defaultTaskLimitMs(heavy: Boolean): Long = if (heavy) 180_000L else 90_000L
}

/**
 * Accepts steps only while they look like walking: a sustained cadence of roughly 1 to 3 steps a second.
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
