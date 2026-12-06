package com.shadow.ascend.domain.mission

import kotlin.random.Random

data class MathProblem(val text: String, val answer: Int)

object MathGenerator {
    fun generate(difficulty: MathDifficulty, random: Random): MathProblem = when (difficulty) {
        MathDifficulty.EASY -> {
            val a = random.nextInt(10, 50)
            val b = random.nextInt(10, 50)
            MathProblem("$a + $b", a + b)
        }
        MathDifficulty.MEDIUM -> {
            val a = random.nextInt(3, 10)
            val b = random.nextInt(11, 20)
            val c = random.nextInt(10, 50)
            MathProblem("$a × $b + $c", a * b + c)
        }
        MathDifficulty.HARD -> {
            val a = random.nextInt(12, 40)
            val b = random.nextInt(6, 10)
            val c = random.nextInt(100, 500)
            MathProblem("$a × $b + $c", a * b + c)
        }
        MathDifficulty.EXTREME -> {
            val a = random.nextInt(12, 30)
            val b = random.nextInt(12, 30)
            val c = random.nextInt(3, 10)
            val d = random.nextInt(11, 100)
            MathProblem("$a × $b + $c × $d", a * b + c * d)
        }
    }
}

/** Immutable maths mission state. A wrong answer keeps the same problem. */
data class MathMissionState(
    val difficulty: MathDifficulty,
    val target: Int,
    val solved: Int,
    val problem: MathProblem,
    val lastWrong: Boolean = false,
) {
    val isComplete: Boolean get() = solved >= target

    fun submit(answer: Int?, random: Random): MathMissionState =
        if (answer != null && answer == problem.answer) {
            copy(solved = solved + 1, problem = MathGenerator.generate(difficulty, random), lastWrong = false)
        } else {
            copy(lastWrong = true)
        }

    companion object {
        fun start(difficulty: MathDifficulty, target: Int, random: Random) =
            MathMissionState(difficulty, target.coerceAtLeast(1), 0, MathGenerator.generate(difficulty, random))
    }
}
