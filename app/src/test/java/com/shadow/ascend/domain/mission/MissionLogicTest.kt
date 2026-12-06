package com.shadow.ascend.domain.mission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MissionLogicTest {
    @Test
    fun mathAnswersAreCorrectForEveryDifficulty() {
        val r = Random(42)
        for (d in MathDifficulty.entries) {
            repeat(200) {
                val p = MathGenerator.generate(d, r)
                assertEquals(p.text, evaluate(p.text), p.answer)
            }
        }
    }

    private fun evaluate(text: String): Int =
        text.split(" + ").sumOf { term -> term.split(" × ").map { it.trim().toInt() }.reduce { a, b -> a * b } }

    @Test
    fun mathMissionCompletesAfterTargetCorrectAnswers() {
        val r = Random(1)
        var s = MathMissionState.start(MathDifficulty.MEDIUM, 3, r)
        val first = s.problem
        s = s.submit(first.answer + 1, r)
        assertTrue(s.lastWrong)
        assertEquals(first, s.problem)
        assertEquals(0, s.solved)
        s = s.submit(null, r)
        assertEquals(0, s.solved)
        repeat(3) { s = s.submit(s.problem.answer, r) }
        assertTrue(s.isComplete)
        assertFalse(s.lastWrong)
    }

    @Test
    fun typingIgnoresCaseAndExtraSpaces() {
        assertTrue(TypingMission.matches("I am awake", "  i   AM awake "))
        assertFalse(TypingMission.matches("I am awake", "I am awak"))
        assertEquals(4, TypingMission.correctPrefix("I am awake", "I am"))
        assertEquals(2, TypingMission.correctPrefix("I am awake", "I x"))
        val custom = MissionSpec(MissionType.TYPING, phrase = "Kettle on")
        assertEquals("Kettle on", TypingMission.pickPhrase(custom, Random(0)))
        assertTrue(TypingMission.pickPhrase(MissionSpec(MissionType.TYPING), Random(0)) in TypingMission.DEFAULT_PHRASES)
    }

    @Test
    fun codeMustMatchRegisteredCode() {
        assertTrue(CodeMatcher.matches("ASCEND-KETTLE", "ASCEND-KETTLE "))
        assertFalse(CodeMatcher.matches("ASCEND-KETTLE", "5012345678900"))
        assertFalse(CodeMatcher.matches(null, "anything"))
        assertFalse(CodeMatcher.matches("", ""))
    }

    @Test
    fun shakeDetectorCountsDebouncedPeaks() {
        val d = ShakeDetector(thresholdG = 2f, minIntervalMs = 250)
        assertFalse(d.onSample(0f, 0f, 9.8f, 0))
        assertTrue(d.onSample(25f, 0f, 0f, 100))
        assertFalse(d.onSample(25f, 0f, 0f, 200)) // too soon
        assertTrue(d.onSample(0f, 25f, 0f, 400))
        assertEquals(2, d.count)
        d.reset()
        assertEquals(0, d.count)
    }

    @Test
    fun accelStepDetectorNeedsAPeakAndARelease() {
        val d = AccelStepDetector()
        var t = 0L
        repeat(10) {
            d.onSample(0f, 0f, 13f, t); t += 100
            d.onSample(0f, 0f, 13f, t); t += 100
            d.onSample(0f, 0f, 8f, t); t += 200
        }
        assertEquals(10, d.steps)
        val still = AccelStepDetector()
        repeat(50) { still.onSample(0f, 0f, 9.8f, it * 50L) }
        assertEquals(0, still.steps)
    }

    @Test
    fun chainAdvancesAndCompletes() {
        var c = MissionChainState.of(listOf(MissionSpec(MissionType.STEPS), MissionSpec(MissionType.QR)))
        assertEquals(MissionType.STEPS, c.current?.type)
        assertEquals("1 of 2", c.position)
        c = c.completeCurrent()
        assertEquals(MissionType.QR, c.current?.type)
        c = c.fallbackCurrent()
        assertEquals(MissionSpec.EMERGENCY, c.current)
        assertTrue(1 in c.fallbackIndices)
        c = c.completeCurrent()
        assertTrue(c.isComplete)
        assertEquals(c, c.completeCurrent())
    }

    @Test
    fun emptyChainDefaultsToMathsAndLongChainIsCapped() {
        assertEquals(MissionType.MATH, MissionChainState.of(emptyList()).current?.type)
        assertEquals(MissionSpec.MAX_CHAIN, MissionChainState.of(List(9) { MissionSpec() }).missions.size)
    }

    @Test
    fun missingHardwareIsReplacedUpFront() {
        val chain = listOf(MissionSpec(MissionType.QR), MissionSpec(MissionType.STEPS), MissionSpec(MissionType.SHAKE))
        val none = Capabilities(camera = false, stepDetector = false, accelerometer = false)
        assertTrue(MissionChainState.resolve(chain, none, "code").all { it == MissionSpec.EMERGENCY })
        val accelOnly = Capabilities(camera = true, stepDetector = false, accelerometer = true)
        val resolved = MissionChainState.resolve(chain, accelOnly, null)
        assertEquals(MissionSpec.EMERGENCY, resolved[0]) // no registered code
        assertEquals(MissionType.STEPS, resolved[1].type)
        assertEquals(MissionType.SHAKE, resolved[2].type)
    }

    @Test
    fun fallbackPolicy() {
        val qr = MissionSpec(MissionType.QR)
        val math = MissionSpec(MissionType.MATH)
        val shake = MissionSpec(MissionType.SHAKE)
        assertTrue(MissionFallbackPolicy.shouldFallback(qr, errored = true, expectsContinuousEvents = false, startedAtMs = 0, lastEventAtMs = null, nowMs = 1))
        assertFalse(MissionFallbackPolicy.shouldFallback(math, errored = true, expectsContinuousEvents = false, startedAtMs = 0, lastEventAtMs = null, nowMs = 1))
        assertFalse(MissionFallbackPolicy.shouldFallback(shake, false, true, 0, 50_000, 100_000))
        assertTrue(MissionFallbackPolicy.shouldFallback(shake, false, true, 0, null, 60_000))
        assertFalse(MissionFallbackPolicy.shouldFallback(MissionSpec(MissionType.STEPS), false, false, 0, null, 600_000))
        assertFalse(MissionFallbackPolicy.escapeHatchAvailable(qr, 0, 179_999))
        assertTrue(MissionFallbackPolicy.escapeHatchAvailable(qr, 0, 180_000))
        assertFalse(MissionFallbackPolicy.escapeHatchAvailable(math, 0, 999_999))
    }
}
