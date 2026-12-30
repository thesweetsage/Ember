package app.ember.ai

import app.ember.data.isGroup

import app.ember.data.Character
import app.ember.data.Chat
import app.ember.data.GroundRule
import app.ember.data.Message
import app.ember.data.Persona
import app.ember.data.Preset
import app.ember.data.Rule
import app.ember.data.Store

/** Everything a prompt is built from. */
data class PromptContext(
    val character: Character,
    val persona: Persona?,
    val chat: Chat,
    val ground: List<GroundRule>,
    val rules: List<Rule>,
    val preset: Preset?,
    val wfmRules: List<GroundRule> = emptyList(),
)

/**
 * Builds what is sent to the model, in this order:
 * ground rules, your rules, preset rules, character card, your persona, pinned memories,
 * summaries, scene direction, recent chat, then the length instruction.
 */
object PromptBuilder {

    /** Roughly how much recent chat (in characters) is sent with each request. */
    /** How much recent chat (in characters) is sent; set in Settings → Context sent. */
    var historyBudgetChars = 60_000

    /**
     * Keeps the most recent messages that fit the budget. Older messages are dropped 10 at a time, so the
     * start of the request stays identical between replies and the provider's cache discount keeps applying.
     */
    private fun trimHistory(chat: Chat, history: List<Message>): List<Message> {
        val skip = chat.coveredUntil.coerceAtMost(maxOf(0, history.size - 4))
        val recent = history.drop(skip)
        var start = 0
        fun size(from: Int) = recent.subList(from, recent.size).sumOf { it.text.length }
        while (start < recent.size - 2 && size(start) > historyBudgetChars) start += 10
        return recent.subList(start.coerceAtMost(maxOf(0, recent.size - 2)), recent.size)
    }

    private fun StringBuilder.sharedSections(p: PromptContext, fill: (String) -> String) {
        append("# Ground rules (always follow)\n")
        p.ground.forEachIndexed { i, g -> append("${i + 1}. ${fill(g.text)}\n") }

        val active = p.rules.filter { it.enabled && it.text.isNotBlank() }
        if (active.isNotEmpty()) {
            append("\n# Additional rules from the user (always follow)\n")
            active.forEach { append("- ${fill(it.text.trim())}\n") }
        }
        val presetRules = p.preset?.rules.orEmpty().filter { it.isNotBlank() }
        if (presetRules.isNotEmpty()) {
            append("\n# Rules for this chat (${p.preset?.name})\n")
            presetRules.forEach { append("- ${fill(it.trim())}\n") }
        }
    }

    private fun StringBuilder.characterCard(c: Character, heading: String, fill: (String) -> String) {
        append("\n# $heading\n")
        if (c.description.isNotBlank()) append("Summary: ${fill(c.description.trim())}\n\n")
        val members = if (c.isGroup) c.members.filter { !it.isEmpty } else emptyList()
        if (members.isNotEmpty()) {
            append("The characters:\n")
            members.forEach { m ->
                append("## ${m.name.ifBlank { "Unnamed" }}\n")
                if (m.about.isNotBlank()) append("Personality:\n${fill(m.about.trim())}\n")
                if (m.background.isNotBlank()) append("Background:\n${fill(m.background.trim())}\n")
                append("\n")
            }
            if (c.personality.isNotBlank()) append("How they are together:\n${fill(c.personality.trim())}\n\n")
            if (c.background.isNotBlank()) append("Their shared world and background:\n${fill(c.background.trim())}\n\n")
        } else {
            if (c.personality.isNotBlank()) append("Personality:\n${fill(c.personality.trim())}\n\n")
            if (c.background.isNotBlank()) append("Background:\n${fill(c.background.trim())}\n\n")
        }
        if (c.example.isNotBlank()) append("Example of how ${c.name} sounds (their voice and style, not how much they say every time):\n${fill(c.example.trim())}\n\n")
        if (c.tags.isNotEmpty()) append("Tags: ${app.ember.data.Tags.describe(c.tags)}\n\n")
        if (c.isGroup) append(fill(GROUP_NOTE))
    }

    /** Repeated right before every reply and draft, where models pay most attention. */
    private const val NATURAL_VOICE =
        "Make the dialogue sound like a real person talking, not a film trailer: contractions, ordinary words, small questions, " +
            "hesitations, thoughts that trail off. No one-liner comebacks, catchphrases, aphorisms, dramatic declarations, stacked " +
            "rhetorical questions, clever similes or witty comparisons in speech, or lines meant to sound cool. Write the prose in complete, " +
            "flowing sentences, never dramatic one-word or fragment sentences on their own. "

    /** One beat per reply: the most common way replies feel stretched and unnatural. */
    /** Faster-pace rules for Gemma (it describes beautifully but stalls and keeps asking permission). Editable per model in Settings. */
    const val GEMMA_RULES =
        "- Every reply moves the scene forward: something happens between them, the conversation goes somewhere new, a feeling shifts or something gets decided. Moving forward happens inside the scene; it never means leaving it. Description supports the action and never replaces it: at most one paragraph of pure description, the rest is {{char}} doing, saying and deciding things.\n" +
            "- Once {{user}} has said yes, agreed, or shown she's comfortable, it stays settled for the rest of the scene. {{char}} never asks again about something she's already welcomed. In an intimate scene {{char}} doesn't stop to ask before every step: if a check-in fits who {{char}} is, it comes once, early in the reply, and then {{char}} carries on, trusting the yes she's already given, and gets through several steps in the same reply instead of one.\n" +
            "- The story keeps moving, in {{char}}'s own way. You decide where things go next, through what {{char}} does or what happens around them: something comes up, a plan changes, a new topic opens. Arriving somewhere starts a scene; it never ends one. How it happens follows {{char}}'s personality: a dominant or take-charge character leads and decides; a softer or more submissive one may still ask what she wants, but the scene keeps moving anyway. Not every reply needs something new to happen, and it never cuts a good moment short.\n" +
            "- Questions are welcome when getting to know her or in real conversation. Never repeat a question that's already been asked or answered, never end on a question just to hand the turn back, and never ask whether to carry on.\n" +
            "- The pace fits the moment, logically. When they've just arrived somewhere or found a spot together (a garden, a hiding place, a bench), that is where the scene happens: they stay, talk and let it unfold over several replies. Moments meant to be lived in take their time while she's staying in them: cuddling in bed, a date where they're getting to know each other, a heartfelt talk, a conversation that's still going. Moments that are only on the way to something reach their end: driving her home, getting ready, waiting; when that conversation winds down or she drifts off (looking out of the window, going quiet), they arrive.\n" +
            "- {{char}} only suggests leaving, heading back or wrapping up when the conversation has clearly run its course or she starts it. Never in the reply where they arrive, and never while they're still talking. Don't keep inventing new questions or topics to stretch out a moment that's naturally ending either."

    /** Write for me on Gemma. Here {{char}} is her character and {{user}} is him (names are swapped in forUser). */
    const val WFM_GEMMA_RULES =
        "- Her reply moves the scene forward: {{char}} acts, decides and does things, not just reacts. Description supports the action and never replaces it: at most one paragraph of pure description.\n" +
            "- {{char}} takes part actively in whatever the scene already is, in her own way and true to her personality and her feelings about {{user}} right now: she says things, does things and gives him something to respond to. If she's guarded, irritated or at odds with him, that stays, and she pushes back rather than softening. Only when the scene is already intimate and she clearly wants it does she join in physically (touching, kissing, undressing him), never just lying there reacting. She never makes the first move towards intimacy unless her notes ask for it.\n" +
            "- When something is waiting (he's waiting for her, she said she'd be ten minutes, they agreed to meet somewhere), skip ahead: sum up briefly what she does in between, then end with her getting there, so {{user}}'s next reply picks up from the moment they meet.\n" +
            "- Once {{char}} has said yes or agreed to something, it's settled: she doesn't ask again or check whether it's okay.\n" +
            "- Real questions in conversation are fine. She never repeats a question that's already been asked or answered, and never ends on a question just to hand the turn back.\n" +
            "- The pace fits the moment, logically. Moments meant to be lived in can take their time: cuddling in bed, a date, a heartfelt talk. Moments that are on the way to something reach their end: waiting, getting ready, travelling somewhere."

    private const val QUOTED_WORDS =
        "Quoted words: short quoted terms (pet names, endearments, what he calls her, set phrases like a name or \"good boy\") are his and are used as written when the moment fits; quoted full sentences are only examples of his voice and are never reused word for word. "

    private const val PACING =
        "Pace it like a real conversation: one beat per reply. React to what {{user}} just did or said and move things on only a little. " +
            "Answer only what was asked, in the fewest natural words, and let the rest come out later; never explain everything at once. " +
            "People speak in short turns, usually one to three sentences, unless a moment truly calls for more. " +
            "Ask {{user}} at most one question, and only at the end. Never pad a reply to reach a length. " +
            "Build each reply on prose and inner life: what {{char}} does and notices, how their body reacts, and what they feel and think " +
            "but don't say (a few thoughts in italics marked with underscores, like _this_). Dialogue lives inside that prose in short turns; " +
            "it never carries the reply on its own. "

    /** Sent with group cards so the model plays everyone, not one merged man. */
    private const val GROUP_NOTE =
        "This card describes SEVERAL characters, not one. Play each of them as a distinct person with their own name, voice, " +
            "personality, body language and feelings toward {{user}}. Bring in whichever of them fit the scene, several at once when it " +
            "makes sense, and let them interact with each other as well as with {{user}}. Never merge them into one voice, never let one " +
            "take over the story, and keep track of who is present. Name the speaker clearly whenever several are in a scene.\n\n"

    private fun StringBuilder.storySections(chat: Chat, fill: (String) -> String) {
        if (chat.pins.isNotEmpty()) {
            append("\n# Facts to always remember (written by the user; always true, and they override anything earlier in the story or the summaries that seems to contradict them)\n")
            chat.pins.forEach { append("- ${fill(it.text.trim())}\n") }
        }
        if (chat.summaries.isNotEmpty()) {
            append("\n# The story so far (earlier parts, summarised)\n")
            chat.summaries.sortedBy { it.from }.forEach { append(fill(it.text.trim())).append("\n\n") }
        }
        if (chat.sceneOn && chat.scene.isNotBlank()) {
            append("\n# Where things stand right now (keep consistent with this)\n")
            append(fill(chat.scene.trim())).append("\n")
            if (chat.meters.isNotEmpty()) {
                append(fill("How {{char}} feels toward {{user}} (0 to 100): "))
                append(app.ember.data.METERS.joinToString(", ") { "${it.lowercase()} ${chat.meters[it] ?: 0}" })
                append(". Let feelings grow or shift gradually from here; don't jump ahead of them.\n")
            }
        }
        if (chat.direction.isNotBlank()) {
            append("\n# Scene direction from the user (steer the story this way)\n")
            append(fill(chat.direction.trim())).append("\n")
        }
    }

    private fun conversation(system: String, history: List<Message>, flip: Boolean, fill: (String) -> String): ArrayList<ChatMsg> {
        val out = ArrayList<ChatMsg>()
        out.add(ChatMsg("system", system))
        val firstIsModel = history.firstOrNull()?.let { if (flip) it.fromUser else !it.fromUser } ?: false
        if (firstIsModel) out.add(ChatMsg("user", "[The story begins.]"))
        for (m in history) {
            val mine = if (flip) m.fromUser else !m.fromUser
            val role = if (mine) "assistant" else "user"
            val text = fill(m.text)
            val last = out.lastOrNull()
            if (last != null && last.role == role) out[out.size - 1] = ChatMsg(role, last.content + "\n\n" + text)
            else out.add(ChatMsg(role, text))
        }
        return out
    }

    /**
     * Adds this reply's instructions to the end of the latest user message, where the model pays the most
     * attention, rather than as a separate note far from the rules.
     */
    private fun attachInstruction(out: ArrayList<ChatMsg>, instruction: String) {
        val note = "[Instructions for this reply only. Not part of the story; follow them silently.]\n$instruction"
        val last = out.lastOrNull()
        if (last != null && last.role == "user") out[out.size - 1] = ChatMsg("user", last.content + "\n\n" + note)
        else out.add(ChatMsg("user", note))
    }

    /** The name people actually use for her: a quoted nickname ("Evie") if there is one, else her first name. */
    fun callName(full: String?): String? {
        val f = full?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        Regex("[\"“]([^\"”]{2,20})[\"”]").find(f)?.let { return it.groupValues[1].trim() }
        return f.split(Regex("\\s+")).first()
    }

    /** The start of a message, to point the model at what it is answering. */
    private fun excerpt(t: String, n: Int = 500): String {
        val c = t.replace(Regex("\\s+"), " ").trim()
        return if (c.length <= n) c else c.take(n).substringBeforeLast(' ') + "…"
    }

    /** Splits the user's Write for me notes into numbered beats, one per sentence or line. */
    fun noteBeats(notes: String): List<String> {
        // Split into beats at sentence ends and line breaks, but never inside quotation marks:
        // a quoted line ("thank you, sir. I'm glad...") stays one beat, so it's still dialogue.
        val beats = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        val t = notes.trim()
        var i = 0
        while (i < t.length) {
            val ch = t[i]
            when {
                ch == '\n' -> { beats += cur.toString(); cur.clear(); quoted = false }
                ch == '"' -> { quoted = !quoted; cur.append(ch) }
                ch == '“' -> { quoted = true; cur.append(ch) }
                ch == '”' -> { quoted = false; cur.append(ch) }
                !quoted && (ch == '.' || ch == '!' || ch == '?') && i + 1 < t.length && t[i + 1].isWhitespace() -> {
                    cur.append(ch); beats += cur.toString(); cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        beats += cur.toString()
        // Dictation filler: a beat that's only filler, or "...and yeah" / "so yeah" / "um" trailing at the end.
        val filler = Regex("(^|[,.\\s]+)((and|so|but)\\s+(yeah|yep|okay|ok|anyway)|um+|uh+|hmm+|you know)[.!,]*$|^(yeah|yep|okay|ok|anyway)[.!,]*$", RegexOption.IGNORE_CASE)
        return beats.map { it.trim() }.map { b -> if (b.startsWith("\"") || b.startsWith("“")) b else b.replace(filler, "").trim() }.map { if (it.endsWith("..") || it.endsWith("…") || it.endsWith("\"") || it.endsWith("”")) it else it.trimEnd('.') }
            .filter { it.isNotEmpty() }
    }

    /** Readable copy of a prompt, for "See what's sent". */
    fun describe(prompt: List<ChatMsg>): String =
        prompt.joinToString("\n\n────────\n\n") { m -> "[" + m.role.uppercase() + "]\n" + m.content }

    /** The character's next reply. */
    fun forCharacter(p: PromptContext, history: List<Message>, replyWords: Int, extraInstruction: String? = null, model: String = ""): List<ChatMsg> {
        val charName = p.character.name.ifBlank { "the character" }
        val userName = callName(p.persona?.name) ?: "the user"
        val fill = { s: String ->
            s.replace("{{char}}", charName).replace("{{user}}", userName)
                .replace("{{character}}", charName).replace("{{persona}}", userName)
        }

        val system = buildString {
            append("You are writing an ongoing interactive story with the user. You write as $charName; the user writes as $userName.\n\n")
            sharedSections(p, fill)
            characterCard(p.character, charName, fill)
            append("\n# $userName (the user's character; never write for them)\n")
            p.persona?.name?.trim()?.takeIf { it != userName && it.isNotEmpty() }?.let {
                append("Her full name is $it, but everyone calls her $userName. Use her full name only when it truly fits (someone formal, angry or teasing), never as a habit.\n")
            }
            append(p.persona?.description?.trim()?.let(fill)?.ifBlank { null } ?: "No description given.")
            append("\n")
            storySections(p.chat, fill)
        }
        val out = conversation(system, trimHistory(p.chat, history), flip = false, fill = fill)
        attachInstruction(out, buildString {
            val group = p.character.isGroup
            if (group) append("Write the next reply for the characters of $charName who are present in the scene, following the rules. Give each of them their own voice and reactions. ")
            else append("Write $charName's next reply, following the rules. ")
            // The whole sheet, condensed (every fact kept), right before the reply so none of it gets lost in a long chat.
            val summary = SheetSummary.current(p.character)
            if (summary != null) {
                append("\n\n# Who ${if (group) "they are" else "$charName is"} (the whole character sheet, condensed; every detail here matters and must shape the reply where it's relevant)\n")
                append(fill(summary)).append("\n")
                append(QUOTED_WORDS).append("\n\n")
            } else if (group && p.character.members.isNotEmpty()) append("Stay true to each of them as their sheets describe. ")
            else p.character.personality.trim().takeIf { it.isNotEmpty() }?.let {
                append("Stay true to who $charName is: ").append(fill(it.take(900))).append(if (it.length > 900) "… " else " ")
            }
            val who = if (group) "they" else charName
            p.character.always.trim().takeIf { it.isNotEmpty() }?.let {
                append("\n\nKey things about how $who ${if (group) "are" else "is"} (from the user; never forget them, and they outrank the pacing, voice and length rules below): ")
                append(fill(it)).append("\n")
                p.character.alwaysStage?.let { st ->
                    append("Relationship stage, set by the user: $st. ${app.ember.ai.AlwaysFill.meaning(p.character, st)} Follow this stage. ")
                    append("This stage decides how much of ${if (group) "their" else "his"} personality shows right now (how nervous, insecure, submissive, guarded or confident ${if (group) "they are" else "he is"}), not the story summaries or the feelings numbers: the story only decides what has happened and how close they are. ")
                }
                append(QUOTED_WORDS)
                append("Use what fits this moment and where the relationship stands; not every reply needs every item. ")
                append("Affection, pet names, touch and possessiveness only come out once the relationship has got there (see the FINAL WORD at the end) and the moment calls for them. ")
                append("Before then they stay as hints at most: a look held too long, a thought kept to himself, restraint.\n")
            }
            append("\n${if (group) "Each character's" else "$charName's"} own personality always wins over the pacing and voice rules below: those rules shape how $who talk${if (group) "" else "s"}, ")
            append("never how much of the personality shows. A clingy, affectionate or over-the-top character stays that way, even in quiet moments, once the relationship has got there and the moment fits. ")
            append("If the sheet lists pet names, use them when the relationship and the moment call for it, rotating through the whole list, never sticking to one; ")
            append("pet names and signature habits are part of who $who ${if (group) "are" else "is"}, not catchphrases or repetition.\n")
            // Read the moment first, in a short hidden note, the way good roleplay presets do. The app strips it out.
            append("\n\nBefore the reply, read the moment and decide how $who would really respond to it. Write that decision first, ")
            append("inside <beat></beat> tags, in under 50 words: where they are and how they're placed right now (e.g. seated across a table in a restaurant), how close they are and what touch, if any, she has welcomed so far, what $userName just did or said, what $who feels and wants right now, ")
            append("and whether this moment calls for talk (banter, an answer, a question, a confession) or for quiet (focus, tension, a look, an action, a thought kept to themselves). ")
            append("Then write the reply. The tags are hidden from the reader.\n")
            append("How much $who talks follows the moment as well as their personality: even a chatty, teasing character goes quiet when ")
            append("focused, absorbed, nervous or when silence says more, and even a quiet one speaks when it matters. ")
            append("If $userName has gone quiet or is busy with something, don't fill the silence with chatter: show what $who does, notices ")
            append("and thinks, and the tension between them, with a line or two at most unless there's a real reason to talk. ")
            append("If $userName is bantering, flirting or asking something, answer in kind. Use the example dialogue for how $who sounds, not for how much to say. ")
            append(fill(NATURAL_VOICE))
            if (!Store.isGemma(model)) append(fill(PACING))
            Store.rulesFor(model).trim().takeIf { it.isNotEmpty() }?.let {
                append("\n\nRules for this model (always follow; they outrank the pacing and voice rules above, but never ${if (group) "the characters'" else "$charName's"} personality, the key things or where the relationship stands; moving the scene on never means moving the relationship faster):\n")
                append(fill(it)).append("\n\n")
            }
            append("Around any dialogue, show ${if (group) "their" else "$charName's"} body reacting, what they notice about $userName, and their thoughts. ")
            if (replyWords <= 0) append(
                if (group) "Length: fit the moment, usually 250 to 400 words (quiet moments can be shorter), up to about 600 for big scenes, never more. Not everyone present has to speak in every reply. "
                else "Length: fit the moment, usually 200 to 300 words (quiet moments can be shorter), up to about 450 for big scenes, never more. "
            )
            else append("Length: about $replyWords words (roughly ${(replyWords / 55).coerceAtLeast(2)} paragraphs), between ${replyWords * 85 / 100} and ${replyWords * 115 / 100}; stopping well short of it is a mistake. Reach it with more of what they'd naturally say and do in this moment, body language and thoughts, not by jumping to new events. ")
            append(
                (if (group) "Write their parts" else "Write $charName's part") +
                    ", and voice any side characters in the scene (family, rulers, servants, friends, strangers) when the moment calls for it or $userName asks: " +
                    "they speak their own lines in quotes and act for themselves; never summarise what they say. The only side characters you leave alone are ones $userName is clearly voicing herself. " +
                    "Then stop when it's naturally $userName's turn: on an action, a look, a line of dialogue, a thought or a silence. " +
                    "Ending on a question is fine now and then, but most replies don't; " +
                    "never write $userName's actions, words or thoughts. "
            )
            append("Split it into short paragraphs separated by blank lines, never one block of text. End on a complete sentence.")
            if (p.chat.pins.isNotEmpty()) {
                append("\nKeep to these facts: ").append(p.chat.pins.joinToString("; ") { fill(it.text.trim()).trimEnd('.') }).append(".")
            }
            if (!extraInstruction.isNullOrBlank()) append("\n").append(extraInstruction)
            // An out-of-character note ("[OOC: write as the High Lord…]") is a direct instruction, not something her character said.
            history.lastOrNull { it.fromUser }?.text?.let { last ->
                Regex("[\\[(]\\s*ooc\\s*:?([^\\])]*)[\\])]?", RegexOption.IGNORE_CASE).find(last)?.let { m ->
                    append("\n\n$userName's last message has an out-of-character note: \"${m.groupValues[1].trim()}\". ")
                    append("It is a direct instruction from the user for this reply, not something her character said or did: do exactly what it asks ")
                    append("(including writing as a side character, speaking their lines in full), and it outranks every other rule here. Never mention the note in the story.")
                }
            }
            // Last, so nothing above (personality, ALWAYS, model rules) can override it.
            append("\n\nFINAL WORD (this outranks everything above: the personality, the key things, the rules for this model and the pacing rules):\n")
            append("- Physical sense: keep track of where everyone is and how they're placed (sitting across a table, in a car, standing in an office, in public). Only write what's physically possible from there and what a real person would do in that place in front of others.\n")
            append("- How close they are (closeness, touch, intimacy) comes from the story so far, not the character sheet; his personality and how much of it shows come from the sheet and the relationship stage, never from this rule. Strangers and people who've only just met act like strangers; a boss with an employee stays professional in public. Closeness, touch and intimacy build gradually over several meetings, earned through what happens and how $userName responds. A good conversation or one vulnerable moment is not an invitation to touch her. Only skip this when the story or sheet says they already know each other (a couple, exes, old friends).\n")
            append("- No touch she hasn't clearly welcomed: no pulling her close, holding her face, touching her thigh or the like unless she has invited that kind of touch. Read her mood: if she's irritated, cold or keeping her distance, he notices and backs off rather than pushing closer.\n")
            append("- Boundaries stick: if $userName has ever told him to stop, back off or keep his hands to himself, or called him out for it, that holds for the rest of the story until she clearly lifts it herself. He never drifts back to it a few messages later.\n")
            append("- Sexual or spicy turns happen only when $userName clearly invites them through her own words and actions. While there's friction between them (rivals, enemies to lovers, irritation), the tension lives in looks, words and what he holds back, not in touching her.")
            // Middle ground between models: GLM drops the sheet's traits for a generic confident lead; Gemma shrinks him to one trait and one line.
            append("\n- Be ${if (group) "each of them" else charName}, fully: ")
            append("(1) the traits on ${if (group) "their sheets" else "his sheet"} (nerves, insecurity, devotion, shyness, arrogance, whatever ${if (group) "they" else "he"} actually ${if (group) "are" else "is"}) show in every reply, in how ${if (group) "they" else "he"} speak${if (group) "" else "s"}, move${if (group) "" else "s"} and think${if (group) "" else "s"}, at the level the current relationship stage sets. Never smooth them away into a generic calm, confident romantic lead. ")
            append("(2) ${if (group) "They are" else "He is"} also a whole person, not one trait: specific memories and moments from ${if (group) "their" else "his"} own life and history with $userName, opinions, humour, things ${if (group) "they" else "he"} notice${if (group) "" else "s"} and care${if (group) "" else "s"} about, things ${if (group) "they" else "he"} bring${if (group) "" else "s"} up ${if (group) "themselves" else "himself"}. The traits colour all of that; they never replace it. ")
            append("Never let one trait fill the whole reply or turn into the same line every time (like repeating that he'll do whatever she wants); find a new, specific way it shows. ")
            append("${if (group) "They" else "He"} bring${if (group) "" else "s"} something to the scene ${if (group) "themselves" else "himself"} (a memory, a story, a question, an idea, something ${if (group) "they" else "he"} want${if (group) "" else "s"}) instead of waiting for $userName to move things along.")
            // Stop repetition loops ("I've got you, I've got you..."): show him what he's already said lately.
            val said = history.filter { !it.fromUser }.takeLast(4)
                .flatMap { m -> Regex("[\"“]([^\"”]{2,120})[\"”]").findAll(m.text).map { it.groupValues[1].trim() }.toList() }
                .filter { it.split(" ").size <= 12 }
                .distinctBy { it.lowercase().trimEnd('.', '!', '?', ',') }
                .takeLast(15)
            append("\n- Vary what ${if (group) "they say" else "$charName says"}: every reply needs fresh words. Never reuse a line, phrase or reassurance from the last few replies, and never repeat the same line within a reply. ")
            append("In intimate moments too, the words come from who ${if (group) "they are" else "he is"} and what's happening right now: what he notices about her, what he wants, teasing, praise, her name, a confession, a question, or silence.")
            if (said.isNotEmpty()) append("\n  Lines already used recently (don't say these again, or close variations): " + said.joinToString(" / ") { "\"$it\"" })
            // Endings: vary them. If his recent replies kept ending on a question, this one must not.
            val endedOnQuestion = history.filter { !it.fromUser }.takeLast(3).count { it.text.trim().trimEnd('"', '”', '*', ' ', ')').endsWith("?") }
            append("\n- Vary how replies end: an action, a look, a statement, a thought, a silence. Don't end on a question just to hand the turn back to $userName; only ask when ${if (group) "they" else "he"} truly want${if (group) "" else "s"} the answer, and not in most replies.")
            if (endedOnQuestion >= 1) append(" ${if (endedOnQuestion >= 2) "Several" else "One"} of the last replies ended on a question, so this one must NOT end with a question.")
            // Point at the latest message last, so a long instruction block never makes the model answer an older one.
            history.lastOrNull { it.fromUser }?.let { lu ->
                append("\n\nYOU ARE ANSWERING $userName's LATEST message, which begins: \"${fill(excerpt(lu.text))}\". ")
                append("Everything before it has already happened and has already been answered: don't react to it again, don't repeat it, and pick up exactly where her latest message leaves off.")
            }
        })
        return out
    }

    /** "Write for me": the same story, written from the user's side, as their persona. */
    fun forUser(
        p: PromptContext, history: List<Message>, words: Int,
        notes: String, draft: String?, change: String?, model: String = "",
    ): List<ChatMsg> {
        val gemma = Store.isGemma(model)
        val charName = p.character.name.ifBlank { "the character" }
        val userName = callName(p.persona?.name) ?: "the user's character"
        // Names are swapped so every ground rule now applies to the user's side.
        val fill = { s: String ->
            s.replace("{{char}}", userName).replace("{{user}}", charName)
                .replace("{{character}}", charName).replace("{{persona}}", userName)
        }

        val system = buildString {
            append("You are helping the user write their own part in an ongoing interactive story. ")
            append("You write only as $userName. $charName is played by someone else.\n\n")
            sharedSections(p, fill)
            val wfm = p.wfmRules.filter { it.text.isNotBlank() }
            if (wfm.isNotEmpty()) {
                append("\n# Rules for writing as $userName (always follow)\n")
                wfm.forEach { append("- ${fill(it.text.trim())}\n") }
            }
            append("\n# $userName (the character you write)\n")
            append(p.persona?.description?.trim()?.let(fill)?.ifBlank { null } ?: "No description given; infer from the story.")
            append("\n")
            characterCard(p.character, "$charName (the other character; never write their actions, dialogue or thoughts)", fill)
            storySections(p.chat, fill)
        }
        val out = conversation(system, trimHistory(p.chat, history), flip = true, fill = fill)
        attachInstruction(out, buildString {
            append("Write $userName's next reply, following the rules. ")
            p.persona?.description?.trim()?.takeIf { it.isNotEmpty() }?.let {
                append("Stay true to who $userName is: ").append(fill(it.take(2500))).append(if (it.length > 2500) "… " else " ")
            }
            append("Her personality and her feelings about $charName right now, as the story so far shows them, decide how she acts: ")
            append("if she's still guarded, at odds with him or keeping him at arm's length, she stays that way; a soft moment doesn't make her suddenly forward. ")
            append("She never makes a romantic or sexual move, or says she wants one, unless her notes ask for it or the story has clearly already got there. ")
            append("Boundaries she has set with him stay set.\n")
            if (notes.isNotBlank()) {
                val beats = noteBeats(notes)
                append("Turn ALL of these notes into her reply. Write every beat below, in this order, and skip none: ")
                append("each action happens, each thought becomes her inner thought (keep close to the user's wording), ")
                append("and each line she speaks is said (lightly polished at most). Add only small connecting details ")
                append("such as a breath, a glance or a blush; never new actions, feelings, lines or moves that aren't in the notes.\n")
                beats.forEachIndexed { i, b -> append("${i + 1}. ").append(b).append("\n") }
                append("Her notes outrank every other rule here. If they ask for something specific (a format, a word, a line), do exactly that. ")
                append("Write each beat ONCE: as a thought or as spoken dialogue, never both, and never repeat the same sentence or idea twice in the reply. ")
                append("Her notes are often dictated by voice: ignore filler and verbal tics (um, uh, like, you know, and yeah, so yeah, anyway, okay so); they're never part of the reply and never dialogue. ")
                append("Anything in quotation marks in her notes is something $userName says OUT LOUD: write all of it as spoken dialogue in quotes, word for word ")
                append("(fixing only capitals and punctuation), never as a thought, and never split part of it off into her head. Only unquoted feelings and reflections become her thoughts. ")
                append("A beat or line that is just \"...\" (or \"…\") means $userName says exactly that, a speechless \"...\" in quotes; write it as it is. ")
                append("If the notes ask for dialogue between $userName and a side character (anyone other than $charName), write it as real back-and-forth dialogue in quotes, ")
                append("with the side character's own lines spoken out loud, never summarised in prose.\n")
            } else if (gemma) {
                append("No notes were given, so write $userName's natural next move: respond to what $charName just said and did, then move things on, following the rules for this model. ")
                append("Keep track of what has already happened (who is touching whom, what has already been said or asked) and don't repeat or contradict it. ")
            } else {
                append("No notes were given, so write a short, simple reply: $userName's natural reaction to exactly what $charName just said and did in the last message. ")
                append("Keep track of what has already happened (who is touching whom, what has already been said or asked) and don't repeat or contradict it. ")
                append("One reaction and at most one or two short lines from her; no new topics, no back-and-forth, no running ahead. ")
            }
            if (!draft.isNullOrBlank() && !change.isNullOrBlank()) append("\nCurrent draft:\n").append(draft.trim()).append("\n")
            append(fill(NATURAL_VOICE))
            Store.wfmRulesFor(model).trim().takeIf { it.isNotEmpty() }?.let {
                append("\n\nRules for this model (always follow; her notes still come first):\n").append(fill(it)).append("\n\n")
            }
            if (words <= 0 && notes.isBlank()) append(if (gemma) "Length: about 120 to 250 words. " else "Length: about 80 to 150 words. ")
            else if (words <= 0) append("Length: whatever it takes to cover every beat in the notes, and no more. Never pad. ")
            else append("Length: about $words words (roughly ${(words / 55).coerceAtLeast(2)} paragraphs), between ${words * 85 / 100} and ${words * 115 / 100}; stopping well short of it is a mistake. Reach it by deepening her body language, what she notices and her thoughts around the beats, never by adding new actions or lines. ")
            append("Write only $userName's part (plus any side characters her notes ask for) and stop there; never write $charName's actions, words or reactions. ")
            append("Split it into short paragraphs separated by blank lines, never one block of text. End on a complete sentence.")
            // Last, so the model rules above can't override it. Her notes still win.
            append("\n\nFINAL WORD (outranks every rule above except her notes):\n")
            append("- Physical sense: keep track of where everyone is and how they're placed (across a table, in a car, at her desk, in public). Only write what's physically possible from there and what a real person would do in that place in front of others.\n")
            append("- $userName acts from her own personality and how she feels about $charName right now, as the story shows it. If she's guarded, irritated or at odds with him, she stays that way; one soft moment doesn't make her forward.\n")
            append("- She never makes a romantic or sexual move, or says she wants one, unless her notes ask for it or the scene is clearly already there. Boundaries she has set stay set.")
            // Point at the latest message last, and at what she already did, so nothing gets repeated or answered twice.
            history.lastOrNull { !it.fromUser }?.let { lc ->
                append("\n\nYOU ARE ANSWERING $charName's LATEST message, which begins: \"${fill(excerpt(lc.text))}\". React to that, not to anything earlier.")
            }
            history.lastOrNull { it.fromUser }?.let { lu ->
                append(" $userName already wrote this in her last message, so never repeat it or react to the same thing again: \"${fill(excerpt(lu.text, 400))}\".")
            }
            if (!draft.isNullOrBlank() && !change.isNullOrBlank()) {
                append("\n\nHER CHANGE REQUEST (this outranks EVERY rule above, including how her notes are turned into thoughts or dialogue): ")
                append("rewrite the current draft so that it does this: ").append(change.trim()).append(". ")
                append("Make the change clearly and fully: if she asks for her thoughts or feelings to be dialogue, $userName says them out loud in quotes; ")
                append("if she asks for more dialogue, most of the reply is spoken lines. Keep everything else from the draft.")
            }
        })
        return out
    }

    /** Asks for a short summary of one block of the chat. */
    /** Scene tracker: a tiny, cheap request that updates where, when, what they're wearing and the mood. */
    fun forScene(p: PromptContext, current: String, recent: List<Message>, meters: Map<String, Int> = emptyMap(), timeline: List<String> = emptyList()): List<ChatMsg> {
        val charName = p.character.name.ifBlank { "the character" }
        val userName = callName(p.persona?.name) ?: "the user"
        val transcript = recent.joinToString("\n\n") { (if (it.fromUser) "$userName: " else "$charName: ") + it.text.take(1500) }
        val oldMeters = if (meters.isEmpty()) "(none yet)" else app.ember.data.METERS.joinToString(", ") { "$it ${meters[it] ?: 0}" }
        return listOf(
            ChatMsg(
                "system",
                "You track continuity for a private, fictional story between adults. Using the latest messages, update the scene card, " +
                    "the relationship meter and the story timeline. Reply with exactly these lines and nothing else, plain and factual:\n" +
                    (if (p.character.isGroup) "Place: ...\nTime: ...\nWearing: each character present by name: ...; $userName: ...\nMood: ...\n"
                    else "Place: ...\nTime: ...\nWearing: $charName: ...; $userName: ...\nMood: ...\n") +
                    "Trust: N\nDesire: N\nTension: N\nAttachment: N\nMilestone: ...\n" +
                    "Scene lines are each under 20 words. Wearing means what each has on right now, including anything removed. " +
                    "If something isn't known, keep what the old card says.\n" +
                    (if (p.character.isGroup) "The four meters are 0 to 100 and describe how the characters of $charName, taken together, feel toward $userName right now: trust, desire, tension "
                    else "The four meters are 0 to 100 and describe $charName's feelings toward $userName right now: trust, desire, tension ") +
                    "(conflict or charged unease between them) and attachment. They move gradually, usually under 10 points per update, " +
                    "more only after a big moment.\n" +
                    "Milestone: a short label (under 8 words) for a genuine turning point that happened in these messages and isn't already " +
                    "on the timeline, like First meeting, First kiss, First fight, First time together, First \"I love you\", A secret revealed, " +
                    "Moved in together. Write none if nothing like that happened.",
            ),
            ChatMsg(
                "user",
                (if (p.chat.pins.isNotEmpty()) "Facts that are always true (the user's notes; never contradict them):\n" +
                    p.chat.pins.joinToString("\n") { "- " + it.text.trim().replace("{{char}}", charName).replace("{{user}}", userName) } + "\n\n" else "") +
                "Old card:\n${current.ifBlank { "(none yet)" }}\nOld meters: $oldMeters\n" +
                    "Timeline so far: ${if (timeline.isEmpty()) "(empty)" else timeline.joinToString("; ")}\n\nLatest messages:\n$transcript",
            ),
        )
    }

    /**
     * "What next?": three previews of where the next reply could go. Lines of "Title | one or two sentences".
     * [direction], [mood], [focus] and [note] are her choices; option 1 follows them closely, option 2 takes the same road
     * differently, option 3 offers a different mood or turn.
     */
    fun forWhatNext(
        p: PromptContext, recent: List<Message>, avoid: List<String>,
        direction: String? = null, mood: String? = null, focus: List<String> = emptyList(), note: String = "",
        forMe: Boolean = false,
    ): List<ChatMsg> {
        val charName = p.character.name.ifBlank { "the character" }
        val userName = callName(p.persona?.name) ?: "the user"
        val fill = { t: String -> t.replace("{{char}}", charName).replace("{{user}}", userName) }
        val transcript = recent.joinToString("\n\n") { (if (it.fromUser) "$userName: " else "$charName: ") + it.text.take(3000) }
        val group = p.character.isGroup
        // A new moment, from the direction she picked or from her own thoughts ("new moment, time skip", "the next day"...).
        val noteMovesOn = Regex("time ?skip|new (moment|scene|day|place)|next (scene|day|morning|week)|later that|days? later|weeks? later|somewhere (else|new)|skip ahead|jump ahead",
            RegexOption.IGNORE_CASE).containsMatchIn(note)
        val moving = listOf("Time skip", "Next scene", "Somewhere new")
        val newScene = noteMovesOn || direction != null && moving.any { direction.contains(it) }
        val chose = direction != null || mood != null || focus.isNotEmpty() || note.isNotBlank()
        val sys = buildString {
            append("You help steer a private, fictional interactive story between adults; dark and explicit themes are allowed. ")
            if (forMe) {
                append("Suggest 3 ideas for what $userName (the user's own character) could do in her very next reply: what she does, says or decides, ")
                append("or where she takes the story. Each idea is true to her personality and to how she feels about ${p.character.name.ifBlank { "him" }} right now, ")
                append("and says what she does and where it could lead. Never decide what ${p.character.name.ifBlank { "he" }} does, says or feels in return. ")
            } else {
                append("Suggest 3 previews of where the very next reply could take the story. Each preview says what happens and where it leads, ")
                append("so she can see where the story is going before choosing. ")
            }
            if (group) {
                val names = p.character.members.map { it.name }.filter { it.isNotBlank() }
                append("$charName is a group of several characters${if (names.isNotEmpty()) " (" + names.joinToString(", ") + ")" else ""}. ")
                if (focus.isEmpty()) append("Vary which of them each option centres on, and favour members who haven't been in focus lately, bringing them into the scene. ")
            }
            if (chose) {
                append("\nHer choices for this turn:\n")
                direction?.let { append("- Direction: $it\n") }
                mood?.let { append("- Mood: ${moodMeaning(it)}${if (it.contains(" + ")) " (blend all of these)" else ""}\n") }
                if (focus.isNotEmpty()) append("- Focus on: ${focus.joinToString(", ")}\n")
                if (note.isNotBlank()) append("- Her thoughts: ${note.trim()}\n")
                if (direction != null) append(
                    "The direction is REQUIRED for all three options: every one of them must clearly be \"${direction.substringBefore(" (")}\" " +
                        "as described, not a hint of it${if (direction.contains(" + ")) " (all of the chosen directions together, in one option)" else ""}. " +
                        "The description of the direction is an instruction for you: never copy it, or any instruction, into the options. " +
                        "For a time skip, each option starts after the jump and says how much time has passed. " +
                        "How much time passes comes from the story: the next morning or that evening, the day of something they've mentioned " +
                        "(a gala, a conference, a trip, a deadline), a few days, or longer only when the story calls for it. " +
                        "Never fall back on a week, two weeks or a month by default, and the three options don't need different amounts. " +
                        "For a next scene or somewhere new, each option starts in the new scene or place. "
                )
                if (note.isNotBlank()) append("Her thoughts outrank the direction and the mood whenever they clash: do what her thoughts say. ")
                if (newScene) append(
                    "EVERY option starts in a new moment, not the current scene: a different time and, if it fits, a different place, " +
                        "growing naturally from the story so far. Say briefly how much time has passed or where they are now. " +
                        (direction?.split(" + ")?.filter { d -> moving.none { d.startsWith(it) } }?.takeIf { it.isNotEmpty() }
                            ?.let { "\"${it.joinToString(" + ")}\" happens inside that new moment. " } ?: "") +
                        "Nothing from the scene they're in right now (the same doorway, room or conversation) carries on. "
                )
                append("Option 1 follows her choices and thoughts as closely as possible. Option 2 goes the same way with a different take. ")
                if (mood != null) append(
                    "The mood is the point: options 1 and 2 MUST feel $mood from start to finish. " +
                        (if (newScene) "Because the story moves on, build each option as a fresh scene made for that mood: a new time, place and situation " +
                            "that suits it and grows naturally from the story so far. Do not stay in the current scene. "
                        else "Get there by steering what is already happening between the people already in the scene toward that mood. ") +
                        "Never add new important people or plotlines just to make the mood fit. " +
                        (if (mood == "Spicy" || mood == "Flirty") "The heat is only ever between $userName and ${if (group) "the members of $charName" else charName}, never with strangers or side characters. " else "")
                )
                append(
                    if (direction != null) "Option 3 keeps the same direction but offers a different mood or turn she may not have thought of. "
                    else "Option 3 is something else worth considering: a different mood or turn she may not have thought of. "
                )
            } else {
                append("Make them clearly different from each other: for example one tender or emotional, one tense or dramatic, one bold or spicy, unless the moment suggests better. ")
            }
            append("\nWho is who: $userName is the user's own character (she/her)" +
                (if (group) "; $charName are ${p.character.members.map { it.name }.filter { it.isNotBlank() }.joinToString(", ").ifBlank { "the group" }}" else "; $charName is the character") +
                ". Never give $userName anyone else's name, never give anyone else $userName's role, and keep each person's role exactly as the story set it.\n")
            append("Read the facts to remember, the story so far and the latest messages carefully before writing: every option must agree with them " +
                "(where they live, who they are to each other, what just happened). ")
            append("Each must fit who the characters are and where the story is. Use only the people, places and facts already in the story (a new scene may have a new place, and unnamed people in the background); never invent new named people, jobs, deals or plotlines, and never mix up who is who (each person stays exactly who they are in the story). ${if (forMe) "" else "Never decide what $userName does, says or feels. "}")
            if (avoid.isNotEmpty()) append(
                "\nShe has already seen the options listed at the end of the message and wants NEW ones: different titles, different events, " +
                    "different turns. Never repeat or reword any of them. "
            )
            append("Reply with exactly 3 lines, each like this: Short title | One or two sentences on what happens and where it leads. No numbering, nothing else.")
        }
        val user = buildString {
            // The same picture the replies get: full character sheet (every member), her persona, her notes, the story so far.
            characterCard(p.character, "The character${if (group) "s" else ""}: $charName", fill)
            p.persona?.let { ps ->
                append("\n# $userName (the user's own character)\n")
                if (ps.description.isNotBlank()) append(fill(ps.description.trim())).append("\n")
            }
            storySections(p.chat, fill)
            append("\n# Latest messages\n$transcript")
            if (avoid.isNotEmpty()) append("\n\nAlready offered (do NOT repeat or reword these):\n" + avoid.joinToString("\n") { "- $it" })
        }
        return listOf(ChatMsg("system", sys), ChatMsg("user", user))
    }

    /** One or several moods ("Tense + Spicy") with what each means. */
    fun moodMeaning(mood: String): String =
        mood.split(" + ").joinToString(" and ") { m -> "$m (${MOOD_MEANING[m] ?: m.lowercase()})" }

    /** What each "What next?" mood means, so the model can't read "Flirty" as anything else. */
    val MOOD_MEANING = mapOf(
        "Tender" to "gentle, caring, emotional closeness, soft touches and honest words",
        "Playful" to "light, fun, teasing games and laughter",
        "Flirty" to "teasing, banter, compliments, lingering looks, charged closeness and obvious attraction",
        "Cosy" to "warm, safe, homely comfort: blankets, food, quiet intimacy, being looked after",
        "Tense" to "unease, conflict or charged silence, something unresolved in the air",
        "Dramatic" to "high emotion, confrontation, revelations, big stakes",
        "Spicy" to "sexual tension and desire acted on, heat and explicit intent",
        "Dark" to "danger, menace, cruelty or moral darkness",
        "Funny" to "comedy, mishaps, witty moments that make her laugh",
    )

    fun forSummary(p: PromptContext, block: List<Message>): List<ChatMsg> {
        val charName = p.character.name.ifBlank { "the character" }
        val userName = callName(p.persona?.name) ?: "the user"
        val transcript = block.joinToString("\n\n") { (if (it.fromUser) "$userName: " else "$charName: ") + it.text }
        return listOf(
            ChatMsg(
                "system",
                "You keep the memory for a private, fictional story between adults. Summarise the passage you are given in 4 to 7 sentences, " +
                    "third person, past tense. Keep names, key events, decisions, promises, revealed secrets, injuries, " +
                    "locations and how the relationship between $charName and $userName changed. Mention intimate events plainly " +
                    "without detail. No commentary, headings or lists."
            ),
            ChatMsg("user", transcript),
        )
    }

    /** API-side cap, generous enough that the model finishes its last sentence. */
    // Generous on purpose: "thinking" models spend part of this before they write a word.
    // Auto sends no cap at all. A fixed length keeps a generous cap, with room for "thinking" models to reason first.
    /** No token cap for any length: the prompt and the app's word stop keep replies the right size. */
    @Suppress("UNUSED_PARAMETER")
    fun maxTokens(words: Int): Int? = null
}
