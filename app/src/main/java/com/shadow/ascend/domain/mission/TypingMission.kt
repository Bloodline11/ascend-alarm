package com.shadow.ascend.domain.mission

import kotlin.random.Random

object TypingMission {
    val DEFAULT_PHRASES = listOf(
        "I am awake and I am getting out of bed now",
        "Every early morning builds the life I want",
        "Discipline today buys freedom tomorrow",
        "Up first, curtains open, feet on the floor",
        "I keep the promises I make to myself",
    )

    private val spaces = Regex("\\s+")

    fun normalise(text: String): String = text.trim().lowercase().replace(spaces, " ")

    fun matches(target: String, input: String): Boolean = normalise(target) == normalise(input)

    /** Number of leading characters typed correctly, for a progress bar. */
    fun correctPrefix(target: String, input: String): Int {
        val t = normalise(target)
        val i = input.lowercase().replace(spaces, " ").trimStart()
        var n = 0
        while (n < t.length && n < i.length && t[n] == i[n]) n++
        return n
    }

    fun pickPhrase(spec: MissionSpec, random: Random): String =
        spec.phrase?.takeIf { it.isNotBlank() } ?: DEFAULT_PHRASES[random.nextInt(DEFAULT_PHRASES.size)]
}

object CodeMatcher {
    /** A scanned code must match the code registered at setup exactly (surrounding whitespace ignored). */
    fun matches(registered: String?, scanned: String?): Boolean =
        !registered.isNullOrBlank() && scanned != null && registered.trim() == scanned.trim()
}
