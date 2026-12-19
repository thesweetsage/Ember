package app.ember.ai

import app.ember.data.Character
import app.ember.data.Store
import app.ember.data.isGroup
import kotlin.coroutines.EmptyCoroutineContext

/**
 * A hidden, condensed version of the whole character sheet (Personality + Background, every member's too):
 * every fact kept, repetition removed. It goes in full right before every reply, so nothing in the sheet gets lost.
 * Rebuilt in the background whenever the sheet changes.
 */
object SheetSummary {
    private val running = mutableSetOf<String>()

    fun source(c: Character): String = buildString {
        if (c.personality.isNotBlank()) append(if (c.isGroup) "## How they are together\n" else "## Personality\n").append(c.personality.trim()).append("\n\n")
        if (c.background.isNotBlank()) append(if (c.isGroup) "## Their world\n" else "## Background\n").append(c.background.trim()).append("\n\n")
        c.members.filter { it.about.isNotBlank() || it.background.isNotBlank() }.forEach { m ->
            append("## ${m.name.ifBlank { "Member" }}\n")
            if (m.about.isNotBlank()) append("Personality:\n").append(m.about.trim()).append("\n")
            if (m.background.isNotBlank()) append("Background:\n").append(m.background.trim()).append("\n")
            append("\n")
        }
    }.trim()

    fun key(c: Character) = source(c).hashCode().toString()

    /** The summary if it matches the sheet as it is now, else null. */
    fun current(c: Character): String? = c.sheetSummary.takeIf { it.isNotBlank() && c.sheetSummaryKey == key(c) }

    /** Builds (or rebuilds) the summary in the background when it's missing or out of date. */
    fun ensure(c: Character) {
        val src = source(c)
        if (src.length < 300 || current(c) != null) return
        synchronized(running) { if (!running.add(c.id)) return }
        val k = key(c)
        app.ember.work.Generation.launchQuiet(EmptyCoroutineContext) {
            try {
                val out = Ai.complete(prompt(c, src), null, 0.2, preferBackup = Ai.creativeOnBackup).trim()
                if (out.length > 100) Store.character(c.id)?.let { now ->
                    if (key(now) == k) Store.saveCharacter(now.copy(sheetSummary = out, sheetSummaryKey = k))
                }
            } catch (_: Exception) {
            } finally {
                synchronized(running) { running.remove(c.id) }
            }
        }
    }

    private fun prompt(c: Character, src: String) = listOf(
        ChatMsg(
            "system",
            "You condense a character sheet for a private, fictional roleplay between adults into a compact reference a writer keeps open while writing every reply. " +
                "Keep EVERY distinct fact: personality traits and contradictions, how they talk, habits and mannerisms, likes and dislikes, fears, wants, " +
                "history and important events, family and relationships, home, job, routines, appearance, how they are in love, intimacy, kinks and boundaries, " +
                "and anything else specific. Remove only repetition, filler and flowery wording; never drop a detail because it seems minor, never soften or invent anything. " +
                (if (c.isGroup) "Keep each member separate under their own name, plus what they're like together and their shared world. " else "") +
                "Use short headings and terse bullet points. Output only the reference.",
        ),
        ChatMsg("user", src),
    )
}
