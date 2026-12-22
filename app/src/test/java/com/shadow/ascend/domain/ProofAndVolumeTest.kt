package com.shadow.ascend.domain

import com.shadow.ascend.domain.TaskVolumeGovernor.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ProofPolicyTest {
    private val both = ProofCaps(camera = true, codeRegistered = true, steps = true)

    @Test fun autoRotatesScanStepsScan() {
        val types = (0..3).map { ProofPolicy.choose(ProofMode.AUTO, both, it) }
        assertEquals(listOf(ProofType.SCAN, ProofType.STEPS, ProofType.SCAN, ProofType.STEPS), types)
    }

    @Test fun noRegisteredCodeMeansSteps() {
        val caps = both.copy(codeRegistered = false)
        assertEquals(ProofType.STEPS, ProofPolicy.choose(ProofMode.AUTO, caps, 0))
        assertEquals(ProofType.STEPS, ProofPolicy.choose(ProofMode.SCAN, caps, 0))
    }

    @Test fun cameraPermissionMissingFallsBackToSteps() {
        assertEquals(ProofType.STEPS, ProofPolicy.choose(ProofMode.AUTO, both.copy(camera = false), 0))
    }

    @Test fun stepSensorMissingFallsBackToScan() {
        val caps = both.copy(steps = false)
        assertEquals(ProofType.SCAN, ProofPolicy.choose(ProofMode.STEPS, caps, 1))
        assertEquals(ProofType.SCAN, ProofPolicy.choose(ProofMode.AUTO, caps, 1))
    }

    @Test fun nothingAvailableFallsBackToTypingNeverALockout() {
        val none = ProofCaps(camera = false, codeRegistered = false, steps = false)
        ProofMode.entries.forEach { mode -> (0..3).forEach { assertEquals(ProofType.TYPING, ProofPolicy.choose(mode, none, it)) } }
    }

    @Test fun modesForceTheirTypeWhenAvailable() {
        assertEquals(ProofType.SCAN, ProofPolicy.choose(ProofMode.SCAN, both, 1))
        assertEquals(ProofType.STEPS, ProofPolicy.choose(ProofMode.STEPS, both, 0))
    }

    @Test fun degradedIsFlaggedForTheReliabilityChecklist() {
        assertFalse(ProofPolicy.degraded(ProofMode.AUTO, both))
        assertTrue(ProofPolicy.degraded(ProofMode.AUTO, both.copy(camera = false)))
        assertTrue(ProofPolicy.degraded(ProofMode.SCAN, both.copy(codeRegistered = false)))
        assertTrue(ProofPolicy.degraded(ProofMode.STEPS, both.copy(steps = false)))
        assertTrue(ProofPolicy.describe(ProofMode.AUTO, ProofCaps(false, false, false)).contains("typing only"))
    }

    @Test fun minimumTimesAreHumanAndTypedCodesAreRandomSixCharacters() {
        assertTrue(ProofRules.minMs(ProofType.SCAN) >= 6_000L)
        assertTrue(ProofRules.minMs(ProofType.STEPS) >= 12_000L)
        assertTrue(ProofRules.minMs(ProofType.TYPING) > ProofRules.minMs(ProofType.STEPS))
        val a = ProofRules.newCode(Random(1))
        val b = ProofRules.newCode(Random(2))
        assertEquals(6, a.length)
        assertNotEquals(a, b)
        assertTrue(ProofRules.codeMatches(a, a.lowercase()))
        assertFalse(ProofRules.codeMatches(a, b))
    }
}

class StepPlausibilityTest {
    private fun walk(p: StepPlausibility, gapMs: Long, steps: Int, start: Long = 1_000L): Long {
        var t = start
        repeat(steps) { p.onStep(t); t += gapMs }
        return t
    }

    @Test fun aRealWalkOf30StepsIsAccepted() {
        val p = StepPlausibility()
        walk(p, 450L, 30)
        assertTrue(p.complete)
        assertTrue(p.accepted())
    }

    @Test fun shakingInShortFastBurstsNeverCompletes() {
        val p = StepPlausibility()
        var t = 1_000L
        repeat(10) {
            repeat(8) { p.onStep(t); t += 120L }
            t += 800L
        }
        assertFalse("shaking must not count 30 steps", p.complete && p.accepted())
        assertTrue(p.rejected > 0)
    }

    @Test fun tooFastACadenceIsRejectedEvenIfEveryGapIsLegal() {
        val p = StepPlausibility()
        walk(p, 300L, 30)
        assertTrue(p.complete)
        assertFalse("3.3 steps a second is not walking", p.accepted())
    }

    @Test fun tooSlowACadenceIsRejected() {
        val p = StepPlausibility()
        walk(p, 2_000L, 30)
        assertFalse(p.accepted())
    }

    @Test fun aLongPauseRestartsTheRun() {
        val p = StepPlausibility()
        var t = walk(p, 500L, 20)
        t += 10_000L
        p.onStep(t)
        assertEquals(1, p.count)
    }

    @Test fun anIncompleteWalkNeverPasses() {
        val p = StepPlausibility()
        walk(p, 500L, 29)
        assertFalse(p.complete)
        assertFalse(p.accepted())
    }

    @Test fun threeFastStepsInARunThrowTheRunAway() {
        val p = StepPlausibility()
        walk(p, 500L, 10)
        val last = 1_000L + 9 * 500L
        p.onStep(last + 100); p.onStep(last + 200); p.onStep(last + 300)
        assertEquals(0, p.count)
    }
}

class CheckScheduleTest {
    private val min = 60_000L

    @Test fun finalCheckIsExactlyAtMainTimeWhenItIsAhead() {
        val start = 1_000_000L
        val main = start + 14 * min
        val plan = CheckSchedule.plan(start, main, count = 3, firstDelayMin = 5, spacingMin = 7)
        assertEquals(listOf(start + 5 * min, start + 12 * min, main), plan)
    }

    @Test fun oneCheckIsTheFinalCheckAtMainTime() {
        val start = 0L
        assertEquals(listOf(10 * min), CheckSchedule.plan(start, 10 * min, 1, 5, 7))
    }

    @Test fun mainAboutToFireIsTheOnlyCheckBeforeIt() {
        assertEquals(listOf(4 * min), CheckSchedule.plan(0L, 4 * min, 3, 5, 7))
    }

    @Test fun afterMainTimeTheChecksJustRunFromTheFirst() {
        val plan = CheckSchedule.plan(100 * min, 0L, 3, 5, 7)
        assertEquals(listOf(105 * min, 112 * min, 119 * min), plan)
    }

    @Test fun countIsClampedToFour() {
        assertEquals(4, CheckSchedule.plan(0L, 0L, 9, 5, 5).size)
        assertEquals(1, CheckSchedule.plan(0L, 0L, 0, 5, 5).size)
    }

    @Test fun theNextCheckIsNeverSoonerThanAMinuteAfterPassing() {
        assertEquals(1_000_000L + min, CheckSchedule.nextAt(listOf(0L, 10L), 1, 1_000_000L))
    }
}

class TaskVolumeGovernorTest {
    private val limit = 90_000L
    private fun gov(quietOnFirstStart: Boolean = true) = TaskVolumeGovernor(quietOnFirstStart, limit)

    @Test fun loudUntilStartIsPressed() {
        val g = gov()
        assertFalse(g.quiet(0))
        g.onProgress(1_000)
        assertFalse("progress before Start does nothing", g.quiet(1_000))
        assertEquals(State.WAITING, g.state)
    }

    @Test fun quizGoesQuietStraightAfterTheFirstStart() {
        val g = gov()
        g.onStart(0)
        assertTrue(g.quiet(1_000))
    }

    @Test fun aCheckStaysLoudAfterStartUntilRealProgress() {
        val g = gov(quietOnFirstStart = false)
        g.onStart(0)
        assertFalse(g.quiet(1_000))
        g.onProgress(5_000)
        assertTrue(g.quiet(5_001))
    }

    @Test fun tappingWithoutProgressNeverKeepsItQuiet() {
        val g = gov()
        g.onStart(0)
        // Taps are not signals at all: only 30 s of nothing matters.
        assertTrue(g.quiet(29_000))
        assertFalse(g.quiet(30_500))
        assertEquals(State.STALLED, g.state)
    }

    @Test fun progressResetsTheIdleTimerAndExtendsTheLimit() {
        val g = gov()
        g.onStart(0)
        var t = 0L
        repeat(10) { t += 25_000; g.onProgress(t); assertTrue(g.quiet(t)) }
        // 250 s in: far past the 90 s limit, kept alive only by real progress.
        assertTrue(g.quiet(t + 1))
    }

    @Test fun theTimeLimitSendsItBackToFull() {
        val g = gov()
        g.onStart(0)
        g.onProgress(20_000)
        g.onProgress(40_000)
        g.onProgress(60_000)
        g.onProgress(80_000)
        // limit 90 s + 4 x 20 s extensions = 170 s; no more progress after 80 s, so the idle rule hits first.
        assertFalse(g.quiet(115_000))
        val h = TaskVolumeGovernor(true, 40_000L, idleMs = 1_000_000L)
        h.onStart(0)
        assertTrue(h.quiet(39_000))
        assertFalse(h.quiet(41_000))
    }

    @Test fun leavingTheScreenIsLoudAndLatched() {
        val g = gov()
        g.onStart(0)
        assertTrue(g.quiet(1_000))
        g.onLeave(2_000)
        assertFalse(g.quiet(2_001))
        g.onProgress(3_000)
        assertFalse("progress alone does not bring the quiet back", g.quiet(3_001))
    }

    @Test fun threeWrongAnswersInARowGoLoudAndARightOneResetsTheStreak() {
        val g = gov()
        g.onStart(0)
        g.onWrong(1_000); g.onWrong(2_000)
        g.onProgress(3_000)
        g.onWrong(4_000); g.onWrong(5_000)
        assertTrue(g.quiet(5_001))
        g.onWrong(6_000)
        assertFalse(g.quiet(6_001))
    }

    @Test fun afterAStallStartPlusFreshProgressEarnsTheQuietAgain() {
        val g = gov()
        g.onStart(0)
        g.onLeave(1_000)
        assertFalse(g.quiet(1_001))
        g.onStart(10_000)
        assertFalse("Start alone is not enough the second time", g.quiet(10_001))
        g.onProgress(12_000)
        assertTrue(g.quiet(12_001))
    }

    @Test fun startIsIgnoredWhileAlreadyQuiet() {
        val g = gov()
        g.onStart(0)
        g.onStart(5_000)
        assertTrue(g.quiet(5_001))
    }

    @Test fun aNewTaskInAChainGetsItsOwnLimit() {
        val g = TaskVolumeGovernor(true, 40_000L, idleMs = 1_000_000L)
        g.onStart(0)
        g.onNewTask(35_000, 180_000L)
        assertTrue(g.quiet(100_000))
    }
}
