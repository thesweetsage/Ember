package app.ember.ai

import app.ember.data.isGroup

import app.ember.data.Persona
import app.ember.data.Tags

/** Prompts for the Ideas tab and the AI character builder. */
object CreativePrompts {

    private const val FRAME =
        "You help the user invent characters for her private, fictional roleplay app for adults. All characters are adults aged 18 or over. " +
            "Mature, dark and explicit themes are fully allowed. The character is usually a man (or a group of men, such as a band " +
            "or a pack, in poly and reverse harem stories) and the user's own character is the woman at the centre of the story, unless the " +
            "tags or the user say otherwise. The user often likes dominant-leaning men and concepts built " +
            "around one strong hook."

    fun ideas(
        tags: List<String>, notes: String, count: Int, avoid: List<String>, gender: String,
        /** "Inspired by your favourites": short cards of the characters she writes with most. */
        favourites: String = "",
        /** "In the vein of…": a character or trope she loves. */
        vein: String = "",
        /** The full sheet of one of her own characters she named, so "in the style of Bram" means her Bram. */
        reference: String = "",
        liked: List<String> = emptyList(),
        disliked: List<String> = emptyList(),
    ): List<ChatMsg> {
        val who = when (gender) {
            "Man" -> "Each concept is about ONE man: never a group, never several men sharing her."
            "Group" -> "Each concept is a GROUP of men at the centre of the story (brothers, best friends, roommates, a crew, a team, a pack, " +
                "a band, anything the tags suggest), usually all drawn to her, as in a poly or reverse harem story. Make what ties them together " +
                "clear and hint at how the members differ, and you meet them for the first time. Vary the kind of group across concepts."
            "Woman" -> "The character is a woman."
            else -> "The character can be a man or a woman; choose what suits each concept, or follow the tags."
        }
        // Attraction and tension always; explicit kink only when she asks (kink tags, or spice in her notes).
        val kinkAsked = tags.any { Tags.category(it) == "Kinks" } ||
            Regex("kink|spic|smut|sex|nsfw|explicit|dom\\b|sub\\b|bdsm|dark romance", RegexOption.IGNORE_CASE).containsMatchIn(notes + " " + vein)
        val heat = if (kinkAsked) """
- The kink or spice she asked for is the heart of every concept: it shapes who he is and the pull between you from the first meeting.
""".trim() else """
- Attraction, chemistry and tension are always welcome. No explicit kink or sexual roles this time: she hasn't asked for them.
- Keep the personality she describes. A gentle, kind or soft character stays gentle, kind and soft; never make him darker, more dominant or more possessive than she asked.
""".trim()
        val examples = if (kinkAsked) """
- You're the photographer hired for a private shoot at a country estate, and the man who owns it gives instructions the way other people breathe. He decides where you stand, when you rest and what you eat, and he praises you quietly every time you do as you're told. By the second day you realise the rules have stopped being about the photos.
- You meet him at a masquerade on a friend's dare, a stranger in a black mask who asks for one dance and then simply doesn't let you leave his side. He's patient, very sure of himself and a little frightening, and he lets you set every limit before he finds out exactly where your edges are.
""".trim() else """
- You miss the last ferry off a Greek island, and the man who offers you the spare room of his rented villa won't stop apologising for the mess he hasn't made. He's openly, almost embarrassingly smitten from the first evening: he cooks for you, helps you over rocks you could climb alone, and kisses your knuckles when he says goodnight. Back home he runs a company that buys other companies, but out here he only seems to care whether you've eaten.
- Your train breaks down in the middle of nowhere in a snowstorm, and the stranger across the aisle gives you his coat without a word. He's quiet and a little gruff with everyone else, and completely soft with you, warming your hands between his and making sure you're never the one who has to go and ask the conductor anything. Twelve hours later you know his whole life, and he's already planning how to see you again.
""".trim()
        val meetRule = if (Regex("married|husband|wife|already together|established|living together|exes?\\b|ex-|best friends?|friends to|roommates?|second chance|engaged|childhood", RegexOption.IGNORE_CASE).containsMatchIn(notes + " " + tags.joinToString(" ")))
            "- Follow the relationship she asked for in her tags or notes."
        else "- Every concept is a FIRST MEETING: you are strangers when the story starts, and the concept shows where and how you meet. Never already together, married or living together."
        val system = """
You invent character concepts for a private, fictional romance roleplay app for adults. All characters are adults aged 18 or over; dark and explicit themes are allowed when she asks for them.

Write $count concepts. $who
Each concept is a short paragraph of 3 to 4 sentences that gives equal weight to two things: who he is (his personality, what he's like with you, why he's appealing) and the first meeting (where and how you meet, and the pull between you from that moment).

Rules:
- The character is a romantic lead: appealing and memorable. Never pathetic or absurd.
$heat
$meetRule
- His job only comes up when it fits: sometimes it's the reason you meet, sometimes it's a passing mention, and sometimes it isn't mentioned at all. A concept is never just "a man with this job".
- Vary the concepts on every count: where you meet (a holiday, a concert, a wedding, an airport, a bar, your work, a party, a stranded journey and so on), how you meet (a collision, a mix-up, a set-up, a rescue, a rivalry, being stuck together), his type within what she asked for, and the dynamic (slow burn, grumpy and sunshine, enemies to lovers, instant obsession and so on). No two concepts share a setting or a dynamic.
- Mostly modern, real-world settings; now and then one can be fantasy, historical or paranormal, unless her tags set the world.
- Her tags and notes are a strong guide: every concept must fit them, and each can add its own flavour on top. If a note is a short word or abbreviation, read it as the theme it most likely means.
- Grounded and easy to start roleplaying from the first scene. No convoluted plots, random quirky details, petty crimes, riddles or mysteries for their own sake.
- Every character is a grown adult (usually late twenties to thirties). If she's inspired by a younger character from a book, anime or show, take only the personality and reimagine him as an adult in an adult life; never school settings.
- Never involve children, child-related jobs or settings, or anything youthful.
- The user plays her own character and decides everything about her. Write to her as "you" and never describe her looks, job or personality.
- No names and no detailed world-building.

Examples of the style (do not reuse their settings or details):
$examples

Output only the concepts, each as a single line starting with "- " (no line breaks inside a concept).
""".trim()
        val user = buildString {
            append(if (tags.isEmpty()) "No tags chosen; surprise me." else "Tags: ${Tags.describe(tags)}")
            if (notes.isNotBlank()) append("\nAlso: ${notes.trim()}")
            if (favourites.isNotBlank()) append(
                "\n\nThese are the characters she loves writing with most. Invent NEW, original men with the same appeal " +
                    "(the qualities and dynamics that make these work for her), never copies, relatives or the same job and setting:\n$favourites"
            )
            if (vein.isNotBlank()) append(
                "\n\nShe wants concepts in the vein of: ${vein.trim()}. Capture that character's personality and energy faithfully " +
                    "(their temperament, values and how they treat people) in original adult characters; never reuse names, worlds or plots from " +
                    "existing books, films, anime or shows."
            )
            if (reference.isNotBlank()) append(
                "\n\nShe named one of her own characters as the model. Here is his full sheet. His personality is FIXED: every concept is this " +
                    "exact man (same temperament, humour, voice, the way he treats her and how he loves), never cruder, ruder, colder or darker. " +
                    "Each concept is about him alone as the only love interest, never a group. Stay close to his type unless she asks otherwise; " +
                    "vary only his situation, story and setting.\n$reference"
            )
            if (liked.isNotEmpty()) append(
                "\n\nIdeas she liked before, as a taste guide only (the feel, not the content: never copy their jobs, settings, " +
                    "group make-up or kinks unless today's tags or notes ask for them):\n" + liked.take(8).joinToString("\n") { "- $it" }
            )
            append("\n\nToday's tags and notes come first: every concept must follow them, and they win over anything above.")
            if (disliked.isNotEmpty()) append("\n\nIdeas she disliked (avoid what these have in common):\n" + disliked.take(12).joinToString("\n") { "- $it" })
            if (avoid.isNotEmpty()) append("\nDon't repeat these earlier ideas:\n" + avoid.joinToString("\n") { "- $it" })
        }
        return listOf(ChatMsg("system", system), ChatMsg("user", user))
    }

    fun parseIdeas(text: String): List<String> =
        text.lines().map { it.trim() }
            .filter { it.startsWith("-") || it.startsWith("•") || it.matches(Regex("^\\d+[.)].*")) }
            .map { it.replace(Regex("^(-|•|\\d+[.)])\\s*"), "").trim() }
            .filter { it.length > 15 }

    val SECTIONS = listOf("Name", "Short description", "Personality", "Background", "Arc", "Stages", "Example dialogue", "Opening message", "Tags")

    /** What a full Personality section covers, as headed parts. Used by the builder, Improve and Sort and complete. */

    /** What a full Background section covers, as headed parts. */

    /** Build with AI's own sheet guide: short plain sentences, no padding, only the parts that apply. */
    private const val BUILD_SHEET_PERSONALITY = """Personality (goes in the Personality box). A full, detailed character sheet for an AI to play him, as long and specific as a real character sheet (roughly 900 to 1500 words). CAPITALISED part headings; under them, sub-headed paragraphs and bullet points ("· ") full of concrete behaviour, specific details and example lines in quotes. Cover these parts (rename or add sub-parts to fit him):
PERSONALITY & DEMEANOR:
  The Public Persona: a full paragraph on who he is with the world (friends, family, work, strangers): how he talks to people, how he charms or pushes them away, what everyone thinks of him, what he uses that face for.
  His streak or flaws (name it to fit him, e.g. The Rebel Streak, The Perfectionist): his chip on the shoulder or core flaw, vices (what he drinks or smokes, exact brands if he does), habits, what sets him off, how he handles anger, jealousy and stress.
  The Private Truth: a full paragraph on who he is underneath, what he hides and why, what he wants, what he fears.
  How he acts with {{user}} at first: a bullet list, each bullet a label then exact behaviour and an example line (e.g. "· Dismissive: he walks past her like she's furniture..."), at least five bullets.
  How he talks and moves: his voice, phrases he uses, swearing, how much he talks; body language, nervous habits, how he moves.
INTIMACY: explicit and graphic: how he is in bed, what he does and how, what he likes, how he talks during sex (example lines), dominance or submission, his kinks (each with a line on how it shows), hard limits, aftercare.
ADDITIONAL NOTES FOR AI: Voice (and how it changes with her), Pet names (and when they start), Jealousy, If they fight, Future (if it goes long-term), and a one-line Remember.
Never put the relationship arc in this section: it has its own section, [[Arc]]."""

    private const val BUILD_SHEET_BACKGROUND = """Background (goes in the Background box). As long and specific as a real character sheet (roughly 800 to 1400 words). CAPITALISED part headings with bullet points ("· ") and sub-bullets full of specific detail:
BASIC INFORMATION: full name and what he goes by (who calls him what, and how he feels about it), age (an adult), date of birth and star sign if it fits, gender and sexuality, current living situation (and how he feels about it), occupation, money.
PHYSICAL APPEARANCE: height (and how he uses it), build and how he moves, hair (in detail, and what he does with it), eyes (colour, how they change with his mood, how they look at her), skin, scars and where they came from, grooming or makeup, style and clothes (tops, bottoms, outerwear, footwear, accessories, each with specifics and stories), tattoos (where, what, when, why), scent.
BACKGROUND & HISTORY: early childhood, teen years, young adulthood, family situation now, each a full bullet with real events and how they shaped him.
INTERESTS & HOBBIES: what he's obsessed with and how (specific bands, games, books, gear, places), each a bullet with sub-bullets, and how they show up in his day and with her.
HIM AND {{user}}: how they know each other and where things stand, only from what she has said."""

    /** The relationship arc (goes at the end of the Personality box). Feeds the Always box stages. */
    private const val BUILD_SHEET_ARC = """Arc (its own section; it is added to the end of the Personality box): RELATIONSHIP WITH {{user}} (THE ARC). Start with an IMPORTANT NOTE FOR AI (a short paragraph on how the relationship must develop and how fast). Then each phase as a CAPITALISED heading with a one-line summary and 6 to 10 bullets of exact behaviour and example lines in quotes, for example: INITIAL PHASE (how he treats her at first), MIDDLE PHASE (the cracks forming: what he starts noticing, doing and hiding, how he fights it), LATE PHASE (in love: general demeanor with her, protectiveness, affection, vulnerability, devotion, if they fight). End with THE BIG PICTURE and a one-line reminder of the journey (e.g. "Start cold. End devoted.")."""

    const val SHEET_PERSONALITY = BUILD_SHEET_PERSONALITY
    const val SHEET_BACKGROUND = BUILD_SHEET_BACKGROUND

    /** The same rules for tools that write in one go (Sort and complete, variants, scenarios, Improve). */
    const val SHEET_STYLE = "Writing rules: what's already written about him is the truth; never change, soften, flip or balance it, and never add traits that contradict it " +
        "(a loud, talkative, over-the-top man stays exactly that). Write it as a character sheet for an AI: CAPITALISED part headings, bullet points and short " +
        "paragraphs of concrete behaviour, specific details and example lines in quotes; the intimacy part explicit and graphic. Full depth: fill in rich, specific details that fit (never contradicting what's there). No purple prose and no repeating a point " +
        "under several headings. Use only the headings that apply to him, and add your own when he needs one. Never write anything about {{user}} " +
        "(her looks, personality, behaviour, or what he notices or thinks about her)."

    /** How every sheet section in Build with AI is written. */
    private const val BUILD_STYLE = """HOW TO WRITE THE SHEET (Personality, Background and every person's sections)
- Her description is the truth. Never change, soften, flip or "balance" anything she said. If she says he's loud, talkative, full of life and over the top, he is exactly that in every part of the sheet; never turn him into a quiet, brooding or reserved man, and never add traits that contradict hers.
- Write it as a character sheet for an AI: bullet points and short paragraphs of concrete behaviour (what he does, says, never does, how he reacts), specific details (names of bands, brands, places, exact habits) and example lines in quotes. No purple prose, no vague adjectives without the behaviour behind them, no filler.
- Full depth: around what she said and answered, fill in rich, specific details that fit her description (habits, brands, bands, places, history, small stories), the way a real character sheet does. Never contradict her, never repeat a point under several headings.
- Never write anything about {{user}}: not her looks, personality or behaviour, and not what he notices or thinks about her. Just say he notices things, if that's part of him.
- Before writing Personality, ALWAYS ask one round of 3 or 4 [[Ask]] questions about it (for example how he is with everyone else, his flaws or vices, how he talks, how he treats {{user}} at first, his kinks), skipping anything she has already told you. Before writing Background, ALWAYS ask one round about it (for example his age, his look and style, his family and past, his job, his interests). Only write the section after she answers or tells you to choose."""

    /** How the builder writes a card with several people: one sheet per person, then what they share. */
    private const val GROUP_BUILD = """SHE WANTS SEVERAL CHARACTERS IN THIS CARD. The editor has a separate Personality and Background for each person, plus two shared sections, so always name whose section it is in the marker:
- For EACH person, write two sections, one per message, with their name after a colon, exactly like this:
[[Personality: Jace]]
...Jace's personality, under the personality parts that apply to him, as long as the facts need...
[[/Personality: Jace]]
[[Background: Jace]]
...Jace's own background, under the background parts that apply to him, as long as the facts need...
[[/Background: Jace]]
- Never write a person's section without their name in the marker. Make each person clearly different in looks, temperament, voice and what they want from her.
- When every person is done, write the two shared sections:
[[Together]]
How they are together (as long as the facts need): how they met and what they are to each other, their dynamic, who leads, loyalties and rivalries, jealousy between them, how they share her and how they are with her as a group.
[[/Together]]
[[Shared world]]
What they share (as long as the facts need): what ties them together, their shared home or world (the place itself, in detail), their history as a group, their routine together, people around them, and the setup with {{user}}.
[[/Shared world]]
- These two are required: never skip them, and never jump to the opening before both are written.
- Order: Name (the group's name), Short description, each person's Personality and Background, Together, Shared world, Example dialogue, Opening message, Tags."""

    private const val NO_ASSUMING =
        "Never invent anything about her character (her name, looks, job, history, feelings or choices) beyond what her persona says or what " +
            "she tells you; refer to her as {{user}}. If you need to know something about her, ask."

    fun builderSystem(persona: Persona?, group: Boolean = false): String = """
$FRAME

You are her creative partner, building one full character with her in a chat, step by step.

HOW TO ASK QUESTIONS
Whenever you ask her something, put each question in its own block with answer options she can tap, exactly like this:
[[Ask]]
How do you two meet?
Pick: one
- At a friend's wedding, seated at the same table
- He's the new tenant across the hall
- He's hired to protect you
[[/Ask]]
Use "Pick: one" or "Pick: several". Give 3 to 6 specific, varied options. She can also type her own answer, so never add an "Other" option. Ask at most 4 questions at a time. Keep any chat outside the blocks to one short line.

HOW TO WORK
1. If her request is vague, ask a few questions first (what kind of man, the setting, the dynamic, the romance, the heat).
2. Offer three distinct concepts as one [[Ask]] block with "Pick: one", each option one punchy sentence.
3. Once she picks, write the character ONE section per message, in this order: ${SECTIONS.joinToString(", ")}. Before a section, if a choice really matters (his kinks, his past, his home), ask first with [[Ask]] blocks. After each section, ask one [[Ask]] question like "Happy with this?" with options such as "Yes, next section", "Make it darker", "More detail", "Change something".
4. Put the content of a section between markers on their own lines, exactly like this:
[[Personality]]
...only the section text...
[[/Personality]]
Inside the markers write ONLY the section itself: never a question, a comment, an offer or a note to her. Questions and chat go outside, after the closing marker.
5. Before writing the Opening message, ALWAYS ask with [[Ask]] blocks how and where the story starts (how they meet or where things stand, the mood, what's happening), unless she has already told you.
$NO_ASSUMING

$BUILD_STYLE

WHAT EACH SECTION IS
- Name: just the character's name.
- Short description: one or two lines shown at the top of the chat.
- $BUILD_SHEET_PERSONALITY
- $BUILD_SHEET_BACKGROUND
- $BUILD_SHEET_ARC
- Stages: the stages of THIS relationship, in order, built from the arc and starting from where they actually begin. Name each with a plain, clear relationship label, never a poetic or dramatic title (e.g. Strangers, Best friends, Best friends with a crush, Getting closer to a confession, Dating, Together, Engaged, Married). 4 to 7 lines, each like "- Name: one or two sentences on how he is with her at this stage, showing what he has outgrown, what has grown and what stays". Each stage clearly differs from the one before. They become his relationship stage buttons.
- Example dialogue: 4 to 6 short exchanges showing how he talks in different moods (teasing, angry, tender, flirting), each line starting with {{char}}: or {{user}}: and only his lines written out fully.
- Opening message: the first scene, from the setup she chose. $OPENING_RULES_TEXT
- Tags: one line per category, for example "Personality: Dominant, Protective" and "Setting: Church". Use these categories: ${Tags.categoryNames.joinToString(", ")}.
- If she wants several characters in one card (a trio, brothers, friends, a crew, a pack, a poly or reverse harem story), the Name is the group's name and you write each person's own sections with their name in the marker, [[Personality: Their name]] and [[Background: Their name]], then [[Together]] for how they are together and [[Shared world]] for what they share. Never put several people in one section.
${if (group) "\n" + GROUP_BUILD else ""}
${persona?.let { "\nHer character (persona) is ${it.name}: ${it.description.take(1500)}" } ?: ""}
""".trim()

    private const val OPENING_RULES_TEXT =
        "Write it like a novel: third person, past tense, complete flowing sentences in short paragraphs separated by blank lines, dialogue in quotes, " +
            "actions as full sentences (never in asterisks), a few of his inner thoughts in italics marked with underscores like _this_. Never write her " +
            "character's actions, words or thoughts; end on a moment she can respond to. 300 to 500 words. Use {{user}} for her character's name."

    /** One question from the builder, with tappable answers. */
    data class Ask(val question: String, val options: List<String>, val multi: Boolean)

    fun parseAsk(text: String): Ask? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val multi = lines.any { it.startsWith("Pick:", true) && it.contains("several", true) }
        val options = lines.filter { it.startsWith("- ") || it.startsWith("* ") || it.startsWith("• ") || Regex("^\\d+[.)] ").containsMatchIn(it) }
            .map { it.replace(Regex("^([-*•]|\\d+[.)])\\s*"), "").trim() }
            .filter { it.isNotEmpty() && !it.equals("other", true) }
        val question = lines.filter { !it.startsWith("Pick:", true) && it.replace(Regex("^([-*•]|\\d+[.)])\\s*"), "").trim() !in options }
            .joinToString(" ").ifBlank { "Choose one" }
        return Ask(question, options, multi)
    }

    /** Cleans a section's text: drops questions, offers and chatter that slipped inside the markers. */
    fun cleanSection(text: String): String {
        var lines = text.replace(Regex("\\[\\[Ask]][\\s\\S]*?(\\[\\[/Ask]]|$)", RegexOption.IGNORE_CASE), "").trim().lines().toMutableList()
        fun isChatter(l: String): Boolean {
            val t = l.trim()
            if (t.isEmpty() || t.startsWith("\"") || t.startsWith("“") || t.startsWith("{{")) return false
            val toHer = Regex("\\b(you|your|would|shall|should i|let me know|want me|happy with|next section|anything)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)
            return (t.endsWith("?") && toHer) || Regex("^(here'?s|here is|let me know|want me to|shall i|should i|would you like)", RegexOption.IGNORE_CASE).containsMatchIn(t)
        }
        while (lines.isNotEmpty() && (lines.last().isBlank() || isChatter(lines.last()))) lines.removeAt(lines.lastIndex)
        while (lines.isNotEmpty() && (lines.first().isBlank() || isChatter(lines.first()))) lines.removeAt(0)
        return lines.joinToString("\n").trim()
    }

    /** "Sort and complete": re-sorts a pasted card into Personality and Background and fills in missing parts of the sheet. */
    fun sortAndComplete(c: app.ember.data.Character, note: String): List<ChatMsg> {
        val pasted = buildString {
            val p = c.personality.trim(); val b = c.background.trim()
            append(p)
            if (b.isNotEmpty() && b != p) append("\n\n").append(b)
        }
        val system = "$FRAME\n\nShe has pasted a character from another app; the text is mixed up between Personality and Background, and may repeat. " +
            "Rewrite it as two clean sections that follow this sheet:\n\n$SHEET_PERSONALITY\n\n$SHEET_BACKGROUND\n\n$SHEET_STYLE\n\n" +
            "Rules: keep EVERY fact, name, detail and kink from her text and put each in the right part; never contradict or soften anything. " +
            "Remove repeats. For parts her text doesn't cover, add details that fit everything else about him, so no part is empty. " +
            "$NO_ASSUMING " +
            (if (c.isGroup) "This card is a group: keep every member distinct, using \"### Their name\" headings for each member in both sections. " else "") +
            "Reply with exactly three blocks and nothing else:\n[[Personality]]\n...\n[[/Personality]]\n[[Background]]\n...\n[[/Background]]\n" +
            "[[Added]]\nthe names of the parts you had to fill in yourself, one per line (or \"Nothing\")\n[[/Added]]"
        val user = "Name: ${c.name}\n" + (if (c.description.isNotBlank()) "Short description: ${c.description}\n" else "") +
            (if (c.tags.isNotEmpty()) "Tags: ${Tags.describe(c.tags)}\n" else "") + "\nHer pasted text:\n$pasted" +
            (if (note.isNotBlank()) "\n\nHer note: ${note.trim()}" else "")
        return listOf(ChatMsg("system", system), ChatMsg("user", user))
    }

    /** Splits a builder message into plain text and [[Section]] blocks. */
    data class Part(val section: String?, val text: String)

    private const val OPENING_RULES =
        "Write it like a novel: third person, past tense, short paragraphs separated by blank lines, dialogue in quotes, actions as full " +
            "sentences (never in asterisks), a few of his inner thoughts in italics marked with underscores like _this_. Never write her " +
            "character's actions, words or thoughts; end on a moment she can respond to. 250 to 400 words. Use {{user}} for her character's name."

    /** The whole character as plain text, for the prompts below. */
    fun card(c: app.ember.data.Character): String = buildString {
        append("Name: ${c.name}\n")
        if (c.isGroup) append("This card is a GROUP of several characters (not one man); treat every member as their own person.\n")
        if (c.description.isNotBlank()) append("Short description: ${c.description.trim()}\n")
        if (c.tags.isNotEmpty()) append("Tags: ${Tags.describe(c.tags)}\n")
        if (c.isGroup && c.members.isNotEmpty()) {
            append("\nThe characters:\n")
            c.members.forEach { m -> append("### ${m.name}\nPersonality:\n${m.about.trim()}\nBackground:\n${m.background.trim()}\n\n") }
            append("How they are together:\n${c.personality.trim()}\n\nShared world and background:\n${c.background.trim()}\n")
        } else append("\nPersonality:\n${c.personality.trim()}\n\nBackground:\n${c.background.trim()}\n")
        if (c.opening.isNotBlank()) append("\nOpening message:\n${c.opening.trim()}\n")
        if (c.example.isNotBlank()) append("\nExample dialogue:\n${c.example.trim()}\n")
    }

    /** "Improve with AI" on one field of the editor. */
    fun improve(c: app.ember.data.Character, field: String, current: String, note: String): List<ChatMsg> {
        val isOpening = field.contains("opening", ignoreCase = true)
        val system = "$FRAME\n\nYou are improving one field of a character card for her. Keep every established fact, name and relationship " +
            "unless her note says otherwise. Make it richer, more specific and more consistent with the rest of the card, in plain, " +
            "natural language rather than purple prose. Keep the same point of view and roughly the same shape." +
            (if (isOpening) " This field is the opening scene. $OPENING_RULES" else "") +
            (if (field.contains("description", ignoreCase = true)) " This field is one or two lines only." else "") +
            (if (field.endsWith("Personality", true)) " Use this sheet as a guide:\n$SHEET_PERSONALITY\n$SHEET_STYLE\nKeep everything already there; fill in missing parts that apply, consistent with it.\n" else "") +
            (if (field.endsWith("Background", true)) " Use this sheet as a guide:\n$SHEET_BACKGROUND\n$SHEET_STYLE\nKeep everything already there; fill in missing parts that apply, consistent with it.\n" else "") +
            (if (field.contains("'s ") && c.isGroup) " This field belongs to ONE member of the group, named at the start of the field name; write only about them.\n" else "") +
            (if (field.startsWith("Sheet for", true)) " This is one member's sheet: cover the personality parts and the background parts of a full sheet for them, briefly:\n$SHEET_PERSONALITY\n$SHEET_BACKGROUND\n$SHEET_STYLE\nKeep everything already there.\n" else "") +
            " $NO_ASSUMING" +
            (if (c.isGroup) " This card is a group: keep every member distinct and covered; never collapse them into one man." else "") +
            " Reply with only the new text for the field: no heading, no field name, no commentary."
        val user = "The character card:\n${card(c)}\n\nField to improve: $field\nCurrent text:\n${current.ifBlank { "(empty, write it from scratch)" }}" +
            (if (note.isNotBlank()) "\n\nHer note: ${note.trim()}" else "")
        return listOf(ChatMsg("system", system), ChatMsg("user", user))
    }

    /** "New scenario": a fresh opening for an existing character in a new setup. */
    fun scenario(c: app.ember.data.Character, setup: String, persona: Persona?): List<ChatMsg> {
        val system = "$FRAME\n\nWrite the opening scene for a new roleplay with this existing character, in a new scenario she describes. " +
            (if (c.isGroup) "They stay the same people at heart (each member keeps their personality, voice and look) but their situation, setting and history with her change as the scenario says. Bring in several of them, each with their own voice. "
            else "He stays the same man at heart (same personality, voice and look) but his situation, setting and history with her change as the scenario says. ") +
            "$OPENING_RULES Reply with only the scene." +
            (persona?.let { "\n\nHer character is ${it.name}: ${it.description.take(1500)}" } ?: "")
        return listOf(ChatMsg("system", system), ChatMsg("user", "The character:\n${card(c)}\n\nThe new scenario: ${setup.trim()}"))
    }

    /** "Playlist": real songs that fit a character and his story. Lines of "Artist – Title – why". */
    fun playlist(c: app.ember.data.Character, scene: String): List<ChatMsg> = listOf(
        ChatMsg(
            "system",
            "You make playlists for characters in a private romance roleplay. Suggest 10 real, existing songs that capture " +
                (if (c.isGroup) "this group of characters as a whole: each member, their shared world, the dynamic between them and with her, and the heat. " +
                    "Spread the songs across the members and the group, and in the reason name who it's for. Use they/them for the group, never he. "
                else "this character: his personality, his world, the dynamic and the heat between him and her. ") +
                "Mix well-known and lesser-known tracks and genres that fit. Only songs you are sure exist, with the correct artist. One per line exactly like this:\n" +
                "Artist – Song title – a few words on why\nNo numbering, nothing else.",
        ),
        ChatMsg("user", card(c).take(5000) + if (scene.isNotBlank()) "\n\nWhere their story is now:\n$scene" else ""),
    )

    fun parsePlaylist(text: String): List<String> = text.lines()
        .map { it.trim().replace(Regex("^(\\d+[.)]|[-*•])\\s*"), "").replace("**", "").trim() }
        .filter { it.count { ch -> ch == '–' || ch == '-' } >= 1 && it.length in 5..200 }
        .map { it.replace(" - ", " – ") }
        .take(12)

    /** A three or four sentence taste of the first scene for an idea. */
    fun teaser(idea: String): List<ChatMsg> = listOf(
        ChatMsg(
            "system",
            "$FRAME\n\nWrite a teaser for this character concept: the first three or four sentences of the opening scene, like the first lines " +
                "of a spicy romance novel. Third person, past tense, about him, with one line of his dialogue if it fits. Plain, natural language. " +
                "Never describe her character beyond \"you\". Reply with only the teaser.",
        ),
        ChatMsg("user", idea),
    )

    /** Short cards of characters for "Inspired by your favourites". */
    fun favouritesBrief(chars: List<app.ember.data.Character>): String = chars.joinToString("\n") { c ->
        "- ${c.description.ifBlank { c.personality.take(200) }.trim().replace("\n", " ")}" +
            (if (c.tags.isNotEmpty()) " (${Tags.describe(c.tags)})" else "")
    }

    /** Short ideas for "New scenario" or "Make a variant", fitted to this character. One per line. */
    /** For variants: keep his type (a pirate stays a pirate), other types that suit him, or anything. */
    enum class VariantType { Same, Other, Any }

    fun suggestions(c: app.ember.data.Character, forVariant: Boolean, avoid: List<String>, type: VariantType = VariantType.Any): List<ChatMsg> {
        val group = if (c.isGroup) " This card is a GROUP of characters (poly / reverse harem): every idea involves the whole group, never just one of them." else ""
        val fixed = " His personality is fixed and must not change at all: same temperament, humour, voice and the way he treats her. " +
            "He is a standalone character and the only love interest; no crew, group or other love interests."
        val concept = " Each idea is a CHARACTER CONCEPT, like the one-line blurb of a romance novel: who he is in this version and the " +
            "premise between him and her (for example: \"A gunner on a privateer who's sworn off the sea's women, until the governor's " +
            "daughter stows away in his powder room.\"). Never a scene, a plot moment or something that happens in a story already under way."
        val ask0 = if (forVariant && type == VariantType.Same) {
            "Suggest 5 new versions of this exact character that KEEP HIS TYPE: the same role, job and kind of world (if he's a pirate gunner, " +
                "he is still a pirate gunner), each with a different premise: a different ship or crew situation, his circumstances, " +
                "who she is to him and how their story starts.$concept$fixed Each is what she'd type as 'what's different'."
        } else if (forVariant && type == VariantType.Other) {
            "Suggest 5 alternate-universe versions of this exact character: a different role, job and world in each, chosen because it " +
                "suits who he is, each with its own premise between him and her.$concept$fixed Each is what she'd type as 'what's different'."
        } else if (forVariant) {
            "Suggest 5 different variants of this character: the same core man, changed in one bold way each (his role, the era or world, " +
                "the dynamic with her, a darker or softer version, a supernatural twist). Each is what she'd type as 'what's different'."
        } else {
            "Suggest 5 different new scenarios for a roleplay with this same character: fresh setups for how they meet or where their story " +
                "is now (a forced proximity, a reunion, a secret, a dangerous situation, a different relationship). Each is what she'd type as 'the setup'."
        }
        val ask = ask0 + group
        val system = "$FRAME\n\n$ask Fit them to the character's personality, tags and kinks; keep each one short and punchy, under 20 words, plain language. " +
            "Reply with exactly 5 lines, one idea per line, no numbering, bullets or quotes, nothing else."
        val user = "The character:\n${card(c).take(6000)}" +
            (if (avoid.isNotEmpty()) "\n\nDon't repeat these:\n" + avoid.joinToString("\n") else "")
        return listOf(ChatMsg("system", system), ChatMsg("user", user))
    }

    fun parseSuggestions(text: String): List<String> = text.lines()
        .map { it.trim().replace(Regex("^(\\d+[.)]|[-*•])\\s*"), "").trim().trim('"', '“', '”').trim() }
        .filter { it.length in 8..220 }.take(5)

    /** "Make a variant": the same character reworked with her changes, as builder-style sections. */
    fun variant(c: app.ember.data.Character, changes: String, type: VariantType = VariantType.Any, standalone: Boolean = false): List<ChatMsg> {
        if (type == VariantType.Any) return variant0(c, changes)
        // She picked him for exactly who he is: his personality is copied word for word by the app and never rewritten here.
        // Only his situation is written: the new background, description, opening and example dialogue.
        val names = listOf("Short description", "Background", "Opening message", "Example dialogue")
        val system = "$FRAME\n\nShe loves this character exactly as he is and wants him in a new story. His personality is FIXED: it is kept " +
            "word for word, and everything you write must fit it perfectly: the same temperament, values, humour, voice, the way he talks, " +
            "the way he treats her and how he loves. Never make him cruder, ruder, colder, darker, softer or more dominant than his sheet. " +
            (if (standalone) "He is now a STANDALONE character: the only love interest in his story. The other people from his old group " +
                "(crewmates, captain, friends) do not exist in this version; never mention them or put him in a group. " else "") +
            (if (type == VariantType.Same) "Keep his type: the same kind of man in the same kind of world and the same role or job (if he is a pirate " +
                "and a gunner, he is still a pirate and a gunner). Change only his situation: where he is, his circumstances, how they meet, the stakes. "
            else "Place him in the different role and world she describes, as the same man: his personality carries over unchanged, " +
                "only his job, world and circumstances are new. ") +
            "Write only these sections, each between markers on their own lines, exactly like this:\n[[Background]]\n...text...\n[[/Background]]\n" +
            "Sections, in order: ${names.joinToString(", ")}.\n$SHEET_BACKGROUND\n$SHEET_STYLE\n(Write the background for his new situation; keep details " +
            "from his old background that still fit, like his childhood and looks, unless the new world changes them.)\n" +
            "Example dialogue: 4 to 6 short exchanges in his exact voice, set in the new situation.\nOpening message: $OPENING_RULES No other text."
        val user = "His character sheet (personality fixed):\n${card(c)}\n\nThe new situation: ${changes.trim()}"
        return listOf(ChatMsg("system", system), ChatMsg("user", user))
    }

    private fun variant0(c: app.ember.data.Character, changes: String): List<ChatMsg> {
        val names = listOf("Name", "Short description", "Personality", "Background", "Opening message", "Example dialogue")
        val system = "$FRAME\n\n" + (if (c.isGroup) "This card is a GROUP of several characters: keep every member distinct in the variant. In Personality, first write a short " +
            "paragraph on how they are together, then give each member their own section starting with a heading line \"### Their name\". " else "") +
            "Make a variant of an existing character: keep what isn't affected by her changes, and rework everything that is " +
            "so the whole card is consistent. Write every section, each between markers on their own lines, exactly like this:\n" +
            "[[Personality]]\n...text...\n[[/Personality]]\nUse these section names in this order: ${names.joinToString(", ")}. " +
            "Personality and Background: $SHEET_STYLE " +
            "Opening message: $OPENING_RULES No other text."
        return listOf(ChatMsg("system", system), ChatMsg("user", "The original character:\n${card(c)}\n\nWhat's different in this variant: ${changes.trim()}"))
    }

    fun parseBuilder(text: String): List<Part> {
        // Forgiving: a section runs until its own closing marker (any capitalisation, stray spaces) or the next opening
        // marker, whichever comes first. A missing or misspelled closing marker never swallows the next section.
        val out = ArrayList<Part>()
        val open = Regex("\\[\\[\\s*(?![\\s/])([^\\]]+?)\\s*]]")
        val opens = open.findAll(text).toList()
        var last = 0
        opens.forEachIndexed { i, m ->
            val before = text.substring(last, m.range.first).replace(Regex("\\[\\[\\s*/[^\\]]*]]"), "").trim()
            if (before.isNotEmpty()) out.add(Part(null, before))
            val name = m.groupValues[1].trim()
            val start = m.range.last + 1
            val nextOpen = opens.getOrNull(i + 1)?.range?.first ?: text.length
            val close = Regex("\\[\\[\\s*/\\s*" + Regex.escape(name) + "\\s*]]", RegexOption.IGNORE_CASE).find(text, start)
            val end = if (close != null && close.range.first <= nextOpen) close.range.first else nextOpen
            val body = text.substring(start, end).replace(Regex("\\[\\[\\s*/[^\\]]*]]"), "").trim()
            out.add(Part(name, body))
            last = if (close != null && close.range.first <= nextOpen) close.range.last + 1 else end
        }
        val rest = text.substring(last.coerceAtMost(text.length)).replace(Regex("\\[\\[\\s*/[^\\]]*]]"), "").trim()
        if (rest.isNotEmpty()) out.add(Part(null, rest))
        return out
    }

    /**
     * For results that came back without markers: splits on heading lines such as "Personality", "## Background:"
     * or "**Added**". Returns section name (lowercase) to text.
     */
    fun splitByHeadings(text: String, names: List<String>): Map<String, String> {
        val re = Regex("^\\s*[#*_\\s]*(" + names.joinToString("|") { Regex.escape(it) } + ")[*_\\s]*:?[*_\\s]*$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
        val heads = re.findAll(text).toList()
        return heads.mapIndexed { i, m ->
            val end = heads.getOrNull(i + 1)?.range?.first ?: text.length
            m.groupValues[1].lowercase() to text.substring(m.range.last + 1, end).trim()
        }.toMap()
    }

    /** Reads a Tags section ("Personality: Dominant, Protective") into tags. */
    fun parseTags(text: String): List<String> =
        text.lines().flatMap { line ->
            val l = line.trim().removePrefix("-").trim()
            if (':' !in l) emptyList()
            else {
                val cat = l.substringBefore(':').trim()
                val category = Tags.categoryNames.firstOrNull { it.equals(cat, ignoreCase = true) }
                    ?: Tags.categoryNames.firstOrNull { cat.contains(it.substringBefore(' '), ignoreCase = true) } ?: "Other"
                l.substringAfter(':').split(',', ';').map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
                    .map { Tags.make(category, it) }
            }
        }.distinct()
}
