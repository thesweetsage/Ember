package app.ember.ai

import app.ember.data.Character
import app.ember.data.Store
import app.ember.data.isGroup
import kotlin.coroutines.EmptyCoroutineContext

/** Fills a character's "Always" box from their Personality, as bullet points. */
object AlwaysFill {
    private val running = mutableSetOf<String>()

    /** Relationship stages she can write the Always box for, in order, with what each one means. */
    val STAGES = linkedMapOf(
        "Strangers" to "They've just met or barely know each other, and he behaves the way this particular man would with a stranger. No pet names, endearments, possessiveness, touching or sense of an instant bond yet. But how much interest he shows, and what sparks it, comes from his personality and kinks: the right word or behaviour from her (something that speaks to what he's drawn to) can catch his attention and change how he responds from the very first meeting.",
        "Rivals" to "They're at odds: friction, sharp words, competing, grudging respect, an attraction he'd never admit. No endearments or tenderness; any softness only slips out by accident and he covers it. What gets under his skin, in a good or bad way, follows his personality and kinks.",
        "Getting to know" to "Growing interest, shown the way this man shows it. He seeks her out, and what draws him in follows his personality and kinks. Still no pet names, endearments or romantic touch.",
        "Crush" to "He's clearly drawn to her: flirting, excuses to be near her, lingering looks, protectiveness, light touch at most. Nothing declared or acted on yet; a teasing nickname at most, not endearments.",
        "Dating" to "Early dating: first dates and first kisses. Affection is starting, pet names begin to slip in, and they're still discovering each other.",
        "Together" to "A committed relationship: full affection, all his endearments and pet names, his possessiveness and intimacy, their private jokes and routines.",
        "Married" to "Long-term partners, engaged or married: a shared home and daily life, deep familiarity, how he loves her day to day, their plans together.",
        "Family" to "Husband and father: how he is with their children, and with her as a parent and partner.",
    )

    fun hasSource(c: Character) = c.personality.isNotBlank() || c.members.any { it.about.isNotBlank() }

    /** For characters made before the box existed: fill it once, in the background. */
    fun fillIfMissing(c: Character) {
        if (c.always.isBlank() && hasSource(c)) refresh(c.id)
    }

    /** Rewrites the box from the current Personality. [onDone] gets the new text (or null if it failed). */
    fun refresh(id: String, onDone: (String?) -> Unit = {}) {
        val c = Store.character(id) ?: return onDone(null)
        if (!hasSource(c)) return onDone(null)
        synchronized(running) { if (!running.add(id)) return onDone(null) }
        app.ember.work.Generation.launchQuiet(EmptyCoroutineContext) {
            var out: String? = null
            try {
                val stage = c.alwaysStage ?: "Strangers"
                out = generate(c, stage)
                if (out != null) Store.character(id)?.let {
                    Store.saveCharacter(it.copy(always = out, alwaysStage = stage, alwaysByStage = it.alwaysByStage + (stage to out)))
                }
            } finally {
                synchronized(running) { running.remove(id) }
                onDone(out)
            }
        }
    }

    /** The bullets for this character as it is right now (saved or not), or null if nothing usable came back. */
    suspend fun generate(c: Character, stage: String = c.alwaysStage ?: "Strangers"): String? = try {
        val raw = Ai.complete(prompt(c, stage), null, 0.4, preferBackup = Ai.creativeOnBackup)
        raw.lines().map { it.trim() }
            .filter { it.startsWith("-") || it.startsWith("•") || it.startsWith("*") }
            .map { "- " + it.trimStart('-', '•', '*', ' ').replace("**", "").trim() }
            .filter { it.length > 4 }
            .takeIf { it.isNotEmpty() }?.joinToString("\n")
    } catch (_: Exception) { null }

    /** A new chat starts from Strangers again: switch the box back (written in the background if it isn't yet). */
    fun resetForNewChat(c: Character) {
        if (c.alwaysStage == "Strangers" && c.always.isNotBlank()) return
        val cached = c.alwaysByStage["Strangers"]
        if (cached != null) Store.saveCharacter(c.copy(always = cached, alwaysStage = "Strangers"))
        else if (hasSource(c)) { Store.saveCharacter(c.copy(alwaysStage = "Strangers")); refresh(c.id) }
    }

    private fun prompt(c: Character, stage: String): List<ChatMsg> {
        val sheet = buildString {
            if (c.isGroup && c.members.any { it.about.isNotBlank() }) {
                c.members.filter { it.about.isNotBlank() }.forEach { append("## ${it.name}\n${it.about.trim()}\n\n") }
                if (c.personality.isNotBlank()) append("## How they are together\n${c.personality.trim()}\n")
            } else append(c.personality.trim())
        }
        val group = c.isGroup && c.members.any { it.about.isNotBlank() }
        return listOf(
            ChatMsg(
                "system",
                "You read a character sheet for a private, fictional roleplay between adults and write the key things the writer must never forget " +
                    "about how the character behaves with her AT THIS STAGE of their relationship: \"$stage\": ${STAGES[stage] ?: stage}\n" +
                    "If the sheet has a relationship arc with phases, base this stage on the phase that matches it " +
                    "(Strangers, Rivals and Getting to know: the initial phase; Crush: the middle phase; Dating and Together: the late phase; " +
                    "Married and Family: the late phase plus any notes about the future) and keep its exact behaviours and example lines. " +
                    "Cover how he acts around her at this stage, what he shows and what he keeps hidden, how he talks to her, his habits, and how far affection and touch go. " +
                    "Use only what the sheet says about who he is, filtered through this stage: habits that don't fit the stage yet (pet names, endearments, possessiveness, touch) " +
                    "are either left out or written as what he holds back. When the stage allows pet names, copy his pet names exactly as written. Never invent or soften anything. " +
                    (if (group) "Start each bullet with the character's name, like \"- Jace: ...\". " else "") +
                    "Reply with 4 to 10 short bullet points, each starting with \"- \", and nothing else." +
                    listOfNotNull(
                        c.alwaysSharedNotes.trim().takeIf { it.isNotEmpty() }?.let { "\n\nHer notes for every stage (follow them; they outrank the stage description): $it" },
                        c.alwaysNotes[stage]?.trim()?.takeIf { it.isNotEmpty() }?.let { "\n\nHer notes for this stage (follow them first; they outrank everything above): $it" },
                    ).joinToString(""),
            ),
            ChatMsg("user", sheet),
        )
    }
}
