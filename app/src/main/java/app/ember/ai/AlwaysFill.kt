package app.ember.ai

import app.ember.data.Character
import app.ember.data.Stage
import app.ember.data.Store
import app.ember.data.isGroup
import kotlin.coroutines.EmptyCoroutineContext

/** Fills a character's "Always" box from their Personality, as bullet points. */
object AlwaysFill {
    private val running = mutableSetOf<String>()

    /** This character's first stage: where a new chat starts. */
    fun firstStage(c: Character): String = c.stages.firstOrNull()?.name ?: "Strangers"

    /** What a stage means for this character (his own stages first, then the old general list). */
    fun meaning(c: Character, stage: String): String =
        c.stages.firstOrNull { it.name.equals(stage, true) }?.meaning?.takeIf { it.isNotBlank() } ?: STAGES[stage].orEmpty()

    /** Pulls the "STAGES:" list from the end of an Arc ("- Name: meaning" lines). */
    fun parseStages(arc: String): List<Stage> {
        val i = Regex("(?im)^\\s*(#+\\s*)?STAGES\\b.*$").find(arc)?.range?.last ?: return emptyList()
        return arc.substring(i + 1).lines().map { it.trim() }.takeWhile { it.isEmpty() || it.startsWith("-") || it.startsWith("·") || it.startsWith("*") || Regex("^\\d+[.)]").containsMatchIn(it) }
            .filter { it.isNotEmpty() }
            .mapNotNull { l ->
                val t = l.replace(Regex("^([-·*]|\\d+[.)])\\s*"), "").replace("**", "")
                val name = t.substringBefore(":").trim().trim('"')
                if (name.isBlank() || name.length > 40) null else Stage(name, t.substringAfter(":", "").trim())
            }
    }

    /** Writes stages for a character from his sheet and arc (for characters made before stages existed). */
    suspend fun makeStages(c: Character): List<Stage> = try {
        val raw = Ai.complete(listOf(
            ChatMsg("system", STAGES_PROMPT),
            ChatMsg("user", buildString {
                append(c.personality.trim()).append("\n\n").append(c.background.trim())
                c.members.forEach { append("\n\n## ${it.name}\n${it.about}\n${it.background}") }
            }),
        ), null, 0.5, preferBackup = Ai.creativeOnBackup)
        parseStages("STAGES:\n" + raw)
    } catch (_: Exception) { emptyList() }

    /** How stages are written, here and in the builder: plain relationship labels that fit this story, never poetic titles. */
    const val STAGES_PROMPT =
        "You read a character sheet for a private, fictional roleplay between adults and write the stages of HIS relationship with {{user}}, in order, as it should naturally progress in this particular story. " +
            "Start from where they actually begin according to the sheet (strangers, coworkers, rivals, best friends, stepsiblings, exes...) and follow his arc if the sheet has one. " +
            "Name each stage with a plain, clear relationship label, never a poetic or dramatic title: for example \"Strangers\", \"Coworkers\", \"Best friends\", \"Best friends with a crush\", \"Getting closer to a confession\", \"Dating\", \"Together\", \"Living together\", \"Engaged\", \"Married\". " +
            "Add a short plain detail only when it really helps (\"Best friends with a crush\"), never metaphors. 4 to 7 stages. " +
            "For each one, write one or two sentences on how he is with her at that stage, showing how his personality has shifted by then: what he has outgrown or shed, what has grown, and what stays. Each stage must clearly differ from the one before. " +
            "Reply with only the stages, one per line, like: \"- Name: how he is with her at this stage\"."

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
                val stage = c.alwaysStage ?: firstStage(c)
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
    suspend fun generate(c: Character, stage: String = c.alwaysStage ?: firstStage(c)): String? = try {
        val raw = Ai.complete(prompt(c, stage), null, 0.4, preferBackup = Ai.creativeOnBackup)
        raw.lines().map { it.trim() }
            .filter { it.startsWith("-") || it.startsWith("•") || it.startsWith("*") }
            .map { "- " + it.trimStart('-', '•', '*', ' ').replace("**", "").trim() }
            .filter { it.length > 4 }
            .takeIf { it.isNotEmpty() }?.joinToString("\n")
    } catch (_: Exception) { null }

    /** A new chat starts from Strangers again: switch the box back (written in the background if it isn't yet). */
    fun resetForNewChat(c: Character) {
        val first = firstStage(c)
        if (c.alwaysStage == first && c.always.isNotBlank()) return
        val cached = c.alwaysByStage[first]
        if (cached != null) Store.saveCharacter(c.copy(always = cached, alwaysStage = first))
        else if (hasSource(c)) { Store.saveCharacter(c.copy(alwaysStage = first)); refresh(c.id) }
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
                "You read a character sheet for a private, fictional roleplay between adults and work out the key things the writer must never forget " +
                    "about how the character behaves with her AT THIS STAGE of their relationship: \"$stage\": ${meaning(c, stage).ifBlank { stage }}\n" +
                    (if (c.stages.size > 1) "All his stages, in order (this one is number ${c.stages.indexOfFirst { it.name.equals(stage, true) } + 1}): " + c.stages.joinToString("; ") { it.name + (if (it.meaning.isNotBlank()) " (" + it.meaning + ")" else "") } + "\n" else "") +
                    "Don't copy the sheet. Work out, from his personality, history and arc, how this particular man would really be with her at this point: " +
                    "how he acts around her, how he talks to her, what he shows and what he keeps hidden, his habits, how far affection and touch go, and how he is in intimacy if they've got there. " +
                    "Show where he is in his growth: behaviours the sheet describes for the start (\"at first\", the initial phase) belong to the first stage only. By later stages he has outgrown or softened some of them (for example he stutters less, seeks her out, stops seeing her as above him because she keeps reassuring him), while what is core to him stays (things he loves doing for her, what he likes in bed). " +
                    "This stage must read clearly differently from the stages before and after it. " +
                    "Habits that don't fit the stage yet (pet names, endearments, possessiveness, touch) are left out or written as what he holds back. When the stage allows pet names, copy his pet names exactly as written. " +
                    "Write behaviours, not sample dialogue: no full quoted sentences, only short quoted terms like his pet names. Stay true to who he is; don't invent a different man. " +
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
