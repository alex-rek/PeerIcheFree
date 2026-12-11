package com.arcticfoxapps.peerichefree.translation

import java.util.Locale

data class Direction(val source: String, val target: String)

/** Explicit source language: language identification is a separate future backend. */
fun normalizeLanguage(tag: String): String {
    require(Regex("[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*").matches(tag)) { "Invalid language tag" }
    val parts = tag.lowercase(Locale.ROOT).split('-')
    return when (parts[0]) {
        "iw" -> "he"
        "zh" -> if (parts.any { it in setOf("hant", "tw", "hk", "mo") }) "zh-Hant" else "zh-Hans"
        else -> parts[0]
    }
}
fun translationRoute(source: String, target: String): List<Direction> {
    val from = normalizeLanguage(source); val to = normalizeLanguage(target)
    return when {
        from == to -> emptyList()
        from == "en" || to == "en" -> listOf(Direction(from, to))
        else -> listOf(Direction(from, "en"), Direction("en", to))
    }
}
data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String) {
    init { require(startMs >= 0 && endMs > startMs) }
}
/** Retain source timing and order even if a backend misbehaves. */
fun replaceCueText(cues: List<SubtitleCue>, translated: List<String>): List<SubtitleCue> {
    require(cues.size == translated.size) { "Translation result count does not match cues" }
    return cues.zip(translated).map { (cue, text) -> cue.copy(text = text) }
}
