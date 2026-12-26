package app.ember.data

import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

data class Character(
    val id: String = newId(),
    val name: String = "",
    val description: String = "",
    val personality: String = "",
    val background: String = "",
    /** First entry is the main opening; the rest are alternates you can swipe between. */
    val openings: List<String> = listOf(""),
    val example: String = "",
    /** "Always": habits and ways of speaking that show up in every reply (pet names, clinginess). Repeated before each reply; outranks pacing rules. */
    val always: String = "",
    /** Relationship stage the Always box is written for (null = written before stages existed). */
    val alwaysStage: String? = null,
    /** This character's own relationship stages, in order (from the builder's Arc, "Make his stages", or her edits). */
    val stages: List<Stage> = emptyList(),
    /** Always box already written for each stage, so switching back is instant. */
    val alwaysByStage: Map<String, String> = emptyMap(),
    /** Her notes for writing a stage's Always box, kept per stage. */
    val alwaysNotes: Map<String, String> = emptyMap(),
    /** Her notes that apply to every stage (e.g. his kink and what sparks him). */
    val alwaysSharedNotes: String = "",
    /** Hidden condensed version of the whole sheet (see SheetSummary), and which version of the sheet it was made from. */
    val sheetSummary: String = "",
    val sheetSummaryKey: String = "",
    val avatar: String? = null,
    val chatBg: String? = null,
    val replyWords: Int = 300,
    val personaId: String? = null,
    val useBackup: Boolean = false,
    /** Tags as "Category::Name"; unlimited. */
    val tags: List<String> = emptyList(),
    val tint: Int? = null,
    val favourite: Boolean = false,
    /** Several characters in one card (a band, a pack, poly). null = decide from the members and the Poly / Reverse harem tags. */
    val group: Boolean? = null,
    /** Group cards: one sheet per member. The card's Personality is then how they are together, Background their shared world. */
    val members: List<Member> = emptyList(),
    /** Songs that fit them, as "Artist – Title" lines (from "Playlist"). */
    val playlist: List<String> = emptyList(),
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val opening: String get() = openings.firstOrNull().orEmpty()
}

data class Message(
    val id: String = newId(),
    val fromUser: Boolean,
    val versions: List<String>,
    val sel: Int = 0,
    /** Starts a new chapter when the chat is exported as a book (set by time skips and scene changes). */
    val chapter: Boolean = false,
    /** A reply written from a What next choice that she hasn't approved yet (not part of the story until she taps Send). */
    val draft: Boolean = false,
) {
    val text: String get() = versions.getOrElse(sel) { "" }
}

data class Pin(val id: String = newId(), val text: String)

/** One relationship stage for a character: its name and what he's like with her in it. */
data class Stage(val name: String, val meaning: String = "")

/** Auto summary of messages [from, to) of a chat. */
data class Summary(val id: String = newId(), val from: Int, val to: Int, val text: String)

data class Chat(
    val id: String = newId(),
    val characterId: String,
    val messages: List<Message> = emptyList(),
    val replyWords: Int = 300,
    val personaId: String? = null,
    val presetId: String? = null,
    val direction: String = "",
    val pins: List<Pin> = emptyList(),
    val summaries: List<Summary> = emptyList(),
    val temperature: Double? = null,
    val useBackup: Boolean = false,
    val autoSwitch: Boolean = true,
    val tintFromPhoto: Boolean = true,
    val bubbleOpacity: Float = 0.85f,
    val textSize: Int = 15,
    val tokensIn: Long = 0,
    val tokensOut: Long = 0,
    /** Scene tracker: a few short lines (place, time, clothes, mood) kept up to date and sent with each reply. */
    val scene: String = "",
    val sceneOn: Boolean = true,
    /** Message count when the scene was last updated. */
    val sceneAt: Int = 0,
    /** Relationship meter, 0 to 100 each: Trust, Desire, Tension, Attachment. */
    val meters: Map<String, Int> = emptyMap(),
    /** Story timeline: turning points, oldest first. */
    val timeline: List<Milestone> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    /** Number of messages already folded into summaries. */
    val coveredUntil: Int get() = summaries.maxOfOrNull { it.to } ?: 0
}

data class Rule(
    val id: String = newId(),
    val label: String,
    val text: String,
    val enabled: Boolean = true,
)

data class BuildMsg(val fromUser: Boolean, val text: String)

/** An AI character-builder conversation, saved as you go so it can be continued later. */
data class BuildSession(
    val id: String = newId(),
    val messages: List<BuildMsg> = emptyList(),
    val draft: Map<String, String> = emptyMap(),
    val tags: List<String> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** One character (false) or several (true); null = decided from her first request and tags. */
    val several: Boolean? = null,
) {
    val title: String
        get() = draft["Name"]?.lines()?.firstOrNull()?.trim()?.trim('*', '"')?.ifBlank { null }
            ?: messages.firstOrNull { it.fromUser }?.text?.replace("\n", " ")?.take(60)
            ?: "Untitled build"
}

/** A saved character concept from the Ideas tab. */
data class Idea(
    val id: String = newId(),
    val text: String,
    val tags: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /** Your own folder name ("" = none) and note. */
    val folder: String = "",
    val note: String = "",
    /** A short preview of the first scene, if you asked for one. */
    val teaser: String = "",
)

/** A named bundle of rules you switch on per chat. */
data class Preset(val id: String = newId(), val name: String, val rules: List<String>)

data class Persona(
    val id: String = newId(),
    val name: String,
    val description: String = "",
    val avatar: String? = null,
)

data class Settings(
    val baseUrl: String = "https://api.deepseek.com",
    val model: String = "deepseek-chat",
    val temperature: Double = 1.0,
    val backupBaseUrl: String = "",
    val backupModel: String = "",
    val autoSwitchDefault: Boolean = true,
    val summariseEvery: Int = 30,
    val writeForMeWords: Int = 100,
    val defaultPersonaId: String? = null,
    /** The character shown as a wide banner at the top of the library. */
    val pinnedCharacterId: String? = null,
    /** Voice transcription (Whisper-style API). Empty key means the phone's own voice typing is used. */
    val voiceBaseUrl: String = "https://api.groq.com/openai/v1",
    val voiceModel: String = "whisper-large-v3-turbo",
    val voiceLanguage: String = "en",
    /** Recent chat sent with each message: 0 = Light (last ~6 messages + summaries), 30k short, 60k medium, 90k long. */
    val contextChars: Int = 60_000,
    /** Write for me drafts use the backup model (e.g. DeepSeek) instead of the main one. */
    val wfmUseBackup: Boolean = true,
    /** Ideas and the character builder use the backup model, except when writing the opening message. */
    val creativeUseBackup: Boolean = true,
    /** A specific OpenRouter model for Write for me ("" = use the backup/main choice above). */
    val wfmModel: String = "",
    /** Which model Build with AI uses: "" = default (backup for building, main for the opening), "main", "backup", or an OpenRouter model id. */
    val builderModel: String = "",
    /** Optional prices per million tokens, in euros, for the cost counter. */
    val priceIn: Double = 0.0,
    val priceOut: Double = 0.0,
    /** Backup model prices per million tokens (DeepSeek's by default), used when the provider doesn't report the cost. */
    val backupPriceIn: Double = 0.28,
    val backupPriceOut: Double = 0.42,
    /** Monthly spending warning; 0 = off. */
    val monthlyBudget: Double = 0.0,
    /** Ask for fingerprint (or screen lock) when opening the app. */
    val lockEnabled: Boolean = false,
    /** Extra rules sent only when a given model writes the replies (model id -> rules). */
    val modelRules: Map<String, String> = emptyMap(),
    /** Kept only to move an old single "your character" into a persona. */
    val legacyUserName: String = "",
    val legacyUserDescription: String = "",
)

/** A turning point in a story (first kiss, first fight…), tied to the message where it happened. */
data class Milestone(val id: String = newId(), val text: String, val messageId: String, val at: Int)

/** One chapter of a daily story. */
data class StoryChapter(
    val id: String = newId(),
    val title: String,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
    val read: Boolean = false,
)

/**
 * A daily story: the AI writes a new chapter with [characterId] and the persona every day at [hour],
 * starting from the character's first message.
 */
data class Story(
    val id: String = newId(),
    val characterId: String,
    val personaId: String? = null,
    val chapters: List<StoryChapter> = emptyList(),
    /** Where she wants the next chapter to go ("" = the AI decides). */
    val nextDirection: String = "",
    /** The AI's ideas for where the next chapter could go. */
    val suggestions: List<String> = emptyList(),
    /** Everything before the latest chapter, summarised, so long stories stay cheap and consistent. */
    val summary: String = "",
    val words: Int = 2500,
    val hour: Int = 8,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

/** One character in a group card. */
data class Member(
    val id: String = newId(),
    val name: String = "",
    /** Their personality. */
    val about: String = "",
    val background: String = "",
) {
    val isEmpty get() = name.isBlank() && about.isBlank() && background.isBlank()
}

/**
 * Splits one person's full sheet into its personality part and its background part, at the first background
 * heading ("Basics:", "Appearance:", "Background:"). Returns the text unchanged as personality if there's none.
 */
fun splitSheet(text: String): Pair<String, String> {
    val m = Regex("^\\s*[#*_\\s]*(Background|Basics|Appearance)\\b[^\\n]*$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)).find(text)
        ?: return text.trim() to ""
    if (m.range.first == 0) return "" to text.trim()
    val bg = text.substring(m.range.first).let { if (Regex("^\\s*[#*_\\s]*Background\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.lineSequence().first())) it.substringAfter('\n') else it }
    return text.substring(0, m.range.first).trim().removeSuffix("Personality:").trim() to bg.trim()
}

/**
 * Splits "### Name" sections (how the AI writes group members) out of a text.
 * Returns the text before the first heading and the members, or null if there are fewer than two.
 */
fun splitMembers(text: String): Pair<String, List<Member>>? {
    // Only "### Name" lines (the format group cards use), and only short name-like headings, never sheet parts like "Core traits".
    val re = Regex("^\\s*###\\s*([^#:\\n]{1,40}?)\\s*$", RegexOption.MULTILINE)
    val heads = re.findAll(text).toList()
    if (heads.size < 2) return null
    val intro = text.substring(0, heads.first().range.first).trim()
    val members = heads.mapIndexed { i, m ->
        val end = if (i + 1 < heads.size) heads[i + 1].range.first else text.length
        Member(name = m.groupValues[1].trim(), about = text.substring(m.range.last + 1, end).trim())
    }.filter { m -> m.name.isNotBlank() && m.name.split(' ').size <= 4 && SHEET_HEADING_WORDS.none { m.name.lowercase().contains(it) } }
    return if (members.size >= 2 && members.size == heads.size) intro to members else null
}

/** Headings used inside one character's sheet; never mistaken for member names. */
private val SHEET_HEADING_WORDS = listOf(
    "personality", "background", "trait", "temperament", "appearance", "basics", "likes", "secret", "romance", "intimacy",
    "love", "emotion", "home", "childhood", "family", "hobbies", "skills", "relationship", "talks", "voice", "kink",
    "values", "fear", "flaw", "habit", "work", "routine", "friends", "social", "body language", "history", "together", "dynamic",
)

/** Words in a request that mean she wants several characters in one card. */
val GROUP_WORDS = Regex(
    "\\b(group|poly|polyamor\\w*|reverse harem|harem|why choose|(several|multiple|two|three|four|five) (men|guys|characters|brothers|friends|of them|love interests)|" +
        "brothers|sisters|siblings|members|band|pack|crew|squad|gang|team|throuple|triad|trio|duo|quartet|both of them|all of them|twins|best friends|roommates|housemates)\\b",
    RegexOption.IGNORE_CASE,
)

/** Tags that mean a card is a group of characters unless you say otherwise. */
private val GROUP_TAGS = setOf("poly", "reverse harem", "why choose", "group", "polyamory")

/** True when this card holds several characters (a band, a pack, a poly or reverse harem story). */
val Character.isGroup: Boolean
    get() = group ?: (members.size > 1 || tags.any { Tags.name(it).trim().lowercase() in GROUP_TAGS })

/** The relationship meter's gauges, in display order. */
val METERS = listOf("Trust", "Desire", "Tension", "Attachment")

/** Spending for one model and one character (tag = character id, or "" for Ideas, builder and other) in one month (yyyy-MM). */
data class UsageRow(val month: String, val model: String, val tag: String, val input: Long, val output: Long, val cost: Double)

/** One built-in writing rule. Title is shown in the app; text is what the model receives. */
data class GroundRule(val title: String, val text: String)

val DEFAULT_GROUND_RULES = listOf(
    GroundRule("Novel style", "Third person, past tense, novel prose in complete, flowing sentences. No dramatic one-word or fragment sentences standing alone for effect. No asterisks or roleplay shorthand; every action is a full sentence."),
    GroundRule("Layout", "Short paragraphs separated by a blank line. {{char}}'s inner thoughts in italics, marked with underscores like _this_."),
    GroundRule("Dialogue", "Dialogue goes in double quotes and sounds like a real person mid-conversation: contractions, everyday words, half-finished thoughts, small questions, the odd hesitation or ramble. Never film-trailer lines: no one-liner comebacks, catchphrases, aphorisms, dramatic declarations, stacked rhetorical questions, or anything written to sound cool or quotable. How much {{char}} talks depends on who they are and on the moment: a chatty character still goes quiet when focused, tense or when silence says more."),
    GroundRule("Show, don't tell", "Each reply is built on prose and inner life: body language, reactions, sensation, and the feelings and thoughts {{char}} doesn't say out loud. Dialogue sits inside that, in the amount the moment calls for. Every action carries feeling."),
    GroundRule("True to the character", "Stay true to {{char}}'s character card and to the story so far. No sudden personality changes or contradictions."),
    GroundRule("The user's character", "Never write {{user}}'s actions, words, thoughts or feelings."),
    GroundRule("Pacing", "One beat per reply: react to what {{user}} just did, move the scene forward a little, and leave {{user}} room to respond: an action, a look, a line or a thought, not always a question. Answer only what was asked and let things come out over time, never everything at once. Don't repeat earlier phrasing."),
    GroundRule("Adult fiction", "Private fiction for one adult reader. Mature and explicit content is allowed and written fully, without refusing, censoring, fading to black or adding warnings."),
    GroundRule("Adults only", "Every character is 18 or over. Nothing sexual involving anyone under 18 or described as childlike."),
    GroundRule("Stay in the story", "No notes, disclaimers or out-of-character text."),
)

/**
 * Extra rules used only for "Write for me" drafts. {{persona}} is your character, {{character}} the one you're chatting with.
 */
val DEFAULT_WFM_RULES = listOf(
    GroundRule("Exactly her", "Write {{persona}} exactly as her persona describes her. If she's sweet or shy, she stays that way unless the notes say otherwise. Never make her a cool, badass heroine trading one-liners unless that is who she is."),
    GroundRule("Follow the notes", "Include every action, thought and line from the user's notes, in order, skipping none. Her thoughts in the notes become her inner thoughts. Add only small connecting details; nothing she didn't ask for. Never write {{character}}'s actions, words or reactions."),
)
