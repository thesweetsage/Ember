package app.ember.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.palette.graphics.Palette
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * All app data, kept in memory as Compose state and saved as JSON files in the app's
 * private folder. Nothing leaves the phone except the requests sent to the model provider.
 */
object Store {
    private lateinit var dir: File
    private lateinit var chatDir: File
    private lateinit var imageDir: File
    private lateinit var prefs: SharedPreferences
    private var writer = Executors.newSingleThreadExecutor()

    var characters by mutableStateOf(listOf<Character>())
        private set
    var chats by mutableStateOf(listOf<Chat>())
        private set
    var rules by mutableStateOf(listOf<Rule>())
        private set
    var presets by mutableStateOf(listOf<Preset>())
        private set
    var personas by mutableStateOf(listOf<Persona>())
        private set
    var ideas by mutableStateOf(listOf<Idea>())
        private set

    /** A concept handed from the Ideas tab to the AI character builder. */
    var builderSeed by mutableStateOf<Idea?>(null)

    /** A character drafted by the AI builder, waiting to be reviewed in the editor. */
    var editorDraft by mutableStateOf<Character?>(null)
    /** The builder conversation that [editorDraft] came from; removed once the character is created. */
    var editorDraftBuildId: String? = null

    var builds by mutableStateOf(listOf<BuildSession>())
        private set

    /** Tags you created yourself; they appear in every tag picker. */
    var customTags by mutableStateOf(listOf<String>())
        private set
    var groundRules by mutableStateOf(DEFAULT_GROUND_RULES)
        private set
    var wfmRules by mutableStateOf(DEFAULT_WFM_RULES)
        private set
    var settings by mutableStateOf(Settings())
        private set
    var hasApiKey by mutableStateOf(false)
        private set
    var hasBackupKey by mutableStateOf(false)
        private set
    var hasVoiceKey by mutableStateOf(false)
        private set
    private var activeChats by mutableStateOf(mapOf<String, String>())

    /** Spending log, one row per month, model and character. */
    var usage by mutableStateOf(listOf<UsageRow>())
        private set

    /** The exact text of the last request sent to the model, for "See what's sent". */
    var lastPrompt by mutableStateOf<String?>(null)

    /** A message to scroll to when a chat opens (set by search). */
    var focusMessageId by mutableStateOf<String?>(null)

    fun init(context: Context) {
        if (::dir.isInitialized) return
        dir = File(context.filesDir, "ember").apply { mkdirs() }
        chatDir = File(dir, "chats").apply { mkdirs() }
        imageDir = File(dir, "images").apply { mkdirs() }
        prefs = context.getSharedPreferences("ember", Context.MODE_PRIVATE)
        load()
    }

    private fun load() {
        characters = read("characters.json")?.let { Json.parseList(it) { o -> Json.character(o) } } ?: emptyList()
        rules = read("rules.json")?.let { Json.parseList(it) { o -> Json.rule(o) } } ?: emptyList()
        presets = read("presets.json")?.let { Json.parseList(it) { o -> Json.preset(o) } } ?: emptyList()
        personas = read("personas.json")?.let { Json.parseList(it) { o -> Json.persona(o) } } ?: emptyList()
        ideas = read("ideas.json")?.let { Json.parseList(it) { o -> Json.idea(o) } } ?: emptyList()
        dailyIdea = prefs.getString("dailyIdeaDate", null)?.let { d -> prefs.getString("dailyIdea", null)?.let { d to it } }
        read("taste.json")?.let { t ->
            runCatching {
                val o = org.json.JSONObject(t)
                fun list(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                liked = list("liked"); disliked = list("disliked")
            }
        }
        builds = read("builds.json")?.let { Json.parseList(it) { o -> Json.build(o) } } ?: emptyList()
        customTags = read("tags.json")?.let { t ->
            runCatching { org.json.JSONArray(t).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrNull()
        } ?: emptyList()
        groundRules = read("ground.json")?.let { Json.parseList(it) { o -> Json.ground(o) } }
            ?.takeIf { it.isNotEmpty() }?.let { withNewGroundRules(it) } ?: DEFAULT_GROUND_RULES
        wfmRules = read("wfm_rules.json")?.let { Json.parseList(it) { o -> Json.ground(o) } } ?: DEFAULT_WFM_RULES
        condenseRulesOnce()
        updateWfmRulesV3()
        updateDialogueRulesV4()
        updateNaturalVoiceV5()
        updateMomentRulesV6()
        updatePacingV7()
        updatePacingV8()
        markGroundSeen()
        settings = read("settings.json")?.let { runCatching { Json.settings(JSONObject(it)) }.getOrNull() } ?: Settings()
        app.ember.ai.PromptBuilder.historyBudgetChars = budgetFor(settings.contextChars)
        chats = chatDir.listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { f ->
            runCatching { Json.chat(JSONObject(f.readText())) }.getOrNull()
        }
        activeChats = prefs.all.filterKeys { it.startsWith("active_") }
            .mapKeys { it.key.removePrefix("active_") }.mapValues { it.value.toString() }
        hasApiKey = prefs.contains("apiKey")
        hasBackupKey = prefs.contains("backupKey")
        hasVoiceKey = prefs.contains("voiceKey")
        loadTrash()
        stories = read("stories.json")?.let { Json.parseList(it) { o -> Json.story(o) } } ?: emptyList()
        usage = read("usage.json")?.let { Json.parseList(it) { o -> Json.usage(o) } } ?: emptyList()
        migrateLegacyUser()
        addStarterPresets()
    }

    // ---------- daily stories ----------

    var stories by mutableStateOf(listOf<Story>())
        private set

    private fun saveStories() = write(File(dir, "stories.json"), Json.list(stories) { Json.story(it) })

    fun story(id: String) = stories.firstOrNull { it.id == id }

    fun putStory(st: Story) {
        stories = if (stories.any { it.id == st.id }) stories.map { if (it.id == st.id) st else it } else stories + st
        saveStories()
    }

    fun updateStory(id: String, f: (Story) -> Story) { story(id)?.let { putStory(f(it)) } }

    fun deleteStory(id: String) { stories = stories.filter { it.id != id }; saveStories() }

    // ---------- spending ----------

    fun monthKey(time: Long = System.currentTimeMillis()): String =
        java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(java.util.Date(time))

    /** Price per million tokens (in, out) for a model, from Settings, if known. */
    fun priceFor(model: String): Pair<Double, Double>? = when {
        model == settings.model && (settings.priceIn > 0 || settings.priceOut > 0) -> settings.priceIn to settings.priceOut
        model == settings.backupModel && model.isNotBlank() -> settings.backupPriceIn to settings.backupPriceOut
        else -> null
    }

    /** Adds one request's tokens and cost to this month's log. [cost] is what the provider reported, if it did. */
    @Synchronized
    fun recordUsage(model: String, tag: String, input: Long, output: Long, cost: Double?) {
        if (!::dir.isInitialized || input + output <= 0) return
        val c = cost ?: priceFor(model)?.let { (pi, po) -> input * pi / 1e6 + output * po / 1e6 } ?: 0.0
        val month = monthKey()
        val list = usage.toMutableList()
        val i = list.indexOfFirst { it.month == month && it.model == model && it.tag == tag }
        if (i < 0) list.add(UsageRow(month, model, tag, input, output, c))
        else list[i] = list[i].let { it.copy(input = it.input + input, output = it.output + output, cost = it.cost + c) }
        usage = list
        write(File(dir, "usage.json"), Json.list(list) { Json.usage(it) })
    }

    fun spentThisMonth(): Double = monthKey().let { m -> usage.filter { it.month == m }.sumOf { it.cost } }

    /** Adds built-in ground rules introduced after you edited your copy, at their usual position. */
    private fun withNewGroundRules(saved: List<GroundRule>): List<GroundRule> {
        // Only built-in rules you've never had are added, so renamed or deleted ones don't come back.
        val seen = prefs.getStringSet("groundSeen", null)
        val out = saved.toMutableList()
        DEFAULT_GROUND_RULES.forEachIndexed { i, d ->
            val isNew = if (seen != null) d.title !in seen else out.none { it.title == d.title }
            if (isNew && out.none { it.title == d.title }) out.add(i.coerceAtMost(out.size), d)
        }
        return out
    }

    /**
     * Version 2 replaced the long ground rules with a short, condensed set. The old lists are kept as
     * ground_old.json / wfm_rules_old.json inside the app folder (and in backups), just in case.
     */
    private fun condenseRulesOnce() {
        if (prefs.getInt("rulesVersion", 1) >= 2) return
        File(dir, "ground.json").takeIf { it.exists() }?.copyTo(File(dir, "ground_old.json"), overwrite = true)
        File(dir, "wfm_rules.json").takeIf { it.exists() }?.copyTo(File(dir, "wfm_rules_old.json"), overwrite = true)
        groundRules = DEFAULT_GROUND_RULES
        wfmRules = DEFAULT_WFM_RULES
        saveGround()
        write(File(dir, "wfm_rules.json"), Json.list(wfmRules) { Json.ground(it) })
        prefs.edit().putInt("rulesVersion", 2).apply()
    }

    /**
     * Version 4: "Dialogue" and "Show, don't tell" stop holding talkative characters back.
     * Only rules still worded as the old defaults are updated; ones you edited stay yours.
     */
    private fun updateDialogueRulesV4() {
        if (prefs.getInt("rulesVersion", 1) >= 4) return
        val oldTexts = setOf(
            "Dialogue goes in double quotes and sounds like real people talking: plain, natural, sometimes awkward. No speeches or poetic, quotable lines.",
            "Most of each reply is body language, reactions, sensation and inner thought. Every action carries feeling.",
        )
        val fresh = DEFAULT_GROUND_RULES.associateBy { it.title }
        if (groundRules.any { it.text in oldTexts }) {
            updateGroundRules(groundRules.map { r -> if (r.text in oldTexts) fresh[r.title] ?: r else r })
        }
        prefs.edit().putInt("rulesVersion", 4).apply()
    }

    /** Version 5: precise rules against film-trailer dialogue and fragment sentences (only unedited defaults change). */
    private fun updateNaturalVoiceV5() {
        if (prefs.getInt("rulesVersion", 1) >= 5) return
        val oldGround = setOf(
            "Third person, past tense, novel prose. No asterisks or roleplay shorthand; every action is a full sentence.",
            "Dialogue goes in double quotes and sounds like real people talking: plain, natural, sometimes awkward. No speeches or poetic, quotable lines. How much {{char}} talks comes from the character card: a talkative, teasing or flirty character talks a lot (banter, teasing, several lines in a reply); a quiet one says little.",
            "Dialogue goes in double quotes and sounds like real people talking: plain, natural, sometimes awkward. No speeches or poetic, quotable lines.",
        )
        val freshGround = DEFAULT_GROUND_RULES.associateBy { it.title }
        if (groundRules.any { it.text in oldGround }) updateGroundRules(groundRules.map { r -> if (r.text in oldGround) freshGround[r.title] ?: r else r })
        val oldWfm = "Write {{persona}} exactly as her persona describes her. If she's sweet or shy, she stays that way unless the notes say otherwise."
        val freshWfm = DEFAULT_WFM_RULES.associateBy { it.title }
        if (wfmRules.any { it.text == oldWfm }) updateWfmRules(wfmRules.map { r -> if (r.text == oldWfm) freshWfm[r.title] ?: r else r })
        prefs.edit().putInt("rulesVersion", 5).apply()
    }

    /** Version 6: how much a character talks follows the moment, not a fixed amount (only unedited defaults change). */
    private fun updateMomentRulesV6() {
        if (prefs.getInt("rulesVersion", 1) >= 6) return
        val old = setOf(
            "Dialogue goes in double quotes and sounds like a real person mid-conversation: contractions, everyday words, half-finished thoughts, small questions, the odd hesitation or ramble. Never film-trailer lines: no one-liner comebacks, catchphrases, aphorisms, dramatic declarations, stacked rhetorical questions, or anything written to sound cool or quotable. How much {{char}} talks comes from the character card: a talkative, teasing or flirty character talks a lot; a quiet one says little.",
            "Mix dialogue with body language, reactions, sensation and inner thought, in the balance that fits {{char}}. Every action carries feeling.",
        )
        val fresh = DEFAULT_GROUND_RULES.associateBy { it.title }
        if (groundRules.any { it.text in old }) updateGroundRules(groundRules.map { r -> if (r.text in old) fresh[r.title] ?: r else r })
        prefs.edit().putInt("rulesVersion", 6).apply()
    }

    /** Version 7: Pacing becomes "one beat per reply" (only an unedited default changes). */
    private fun updatePacingV7() {
        if (prefs.getInt("rulesVersion", 1) >= 7) return
        val old = setOf(
            "Move the scene forward a little and end on a moment {{user}} can respond to. Don't repeat earlier phrasing.",
            "Mix dialogue with body language, reactions, sensation and inner thought, in the balance the moment calls for. Every action carries feeling.",
        )
        val fresh = DEFAULT_GROUND_RULES.associateBy { it.title }
        if (groundRules.any { it.text in old }) updateGroundRules(groundRules.map { r -> if (r.text in old) fresh[r.title] ?: r else r })
        prefs.edit().putInt("rulesVersion", 7).apply()
    }

    /** Version 8: Pacing no longer pushes every reply to end on something to answer (only an unedited default changes). */
    private fun updatePacingV8() {
        if (prefs.getInt("rulesVersion", 1) >= 8) return
        val old = "One beat per reply: react to what {{user}} just did, move the scene forward a little, and end on a moment {{user}} can respond to. Answer only what was asked and let things come out over time, never everything at once. Don't repeat earlier phrasing."
        val fresh = DEFAULT_GROUND_RULES.associateBy { it.title }
        if (groundRules.any { it.text == old }) updateGroundRules(groundRules.map { r -> if (r.text == old) fresh[r.title] ?: r else r })
        prefs.edit().putInt("rulesVersion", 8).apply()
    }

    /** Version 3: the Write for me rule "Only the notes" became "Follow the notes" (every beat, in order). */
    private fun updateWfmRulesV3() {
        if (prefs.getInt("rulesVersion", 1) >= 3) return
        val replacement = DEFAULT_WFM_RULES.first { it.title == "Follow the notes" }
        if (wfmRules.any { it.title == "Only the notes" }) {
            updateWfmRules(wfmRules.map { if (it.title == "Only the notes") replacement else it })
        }
        prefs.edit().putInt("rulesVersion", 3).apply()
    }

    private fun markGroundSeen() {
        prefs.edit().putStringSet("groundSeen", DEFAULT_GROUND_RULES.map { it.title }.toSet()).apply()
    }

    /** Older builds had one "your character" in Settings; it becomes your first persona. */
    private fun migrateLegacyUser() {
        val s = settings
        if (personas.isEmpty() && s.legacyUserName.isNotBlank()) {
            val p = Persona(name = s.legacyUserName, description = s.legacyUserDescription)
            personas = listOf(p); savePersonas()
            updateSettings(s.copy(defaultPersonaId = p.id, legacyUserName = "", legacyUserDescription = ""))
        }
    }

    /**
     * Presets were removed: every rule is now a general rule you switch on or off, applying to all chats.
     * Rules from older presets are moved into that list (only the explicit-scene ones start switched on).
     */
    private fun addStarterPresets() {
        if (presets.isNotEmpty()) {
            rules = rules + presets.flatMap { p ->
                p.rules.filter { it.isNotBlank() }.map { Rule(label = p.name, text = it, enabled = p.name == "Explicit scene") }
            }
            presets = emptyList()
            saveRules()
            File(dir, "presets.json").delete()
        } else if (!prefs.getBoolean("starterPresets", false) && rules.isEmpty()) {
            rules = listOf(
                Rule(label = "Explicit scene", text = "This scene is intimate. Write it explicitly and without fading to black."),
                Rule(label = "Explicit scene", text = "Slow the pacing down and stay in the moment, describing each touch and reaction."),
                Rule(label = "Explicit scene", text = "Keep dialogue in the scene; let the characters talk to each other."),
                Rule(label = "Explicit scene", text = "Stay true to each character's personality, even in intimacy."),
                Rule(label = "Slow burn", text = "Build tension slowly through glances, near-touches and charged dialogue.", enabled = false),
                Rule(label = "Slow burn", text = "Do not rush to a kiss or anything physical; let it simmer.", enabled = false),
                Rule(label = "Slow burn", text = "Keep the attraction mostly in subtext and inner thoughts.", enabled = false),
                Rule(label = "Short and punchy", text = "Favour dialogue over description.", enabled = false),
                Rule(label = "Short and punchy", text = "Keep paragraphs short and the pace quick.", enabled = false),
            )
            saveRules()
        }
        prefs.edit().putBoolean("starterPresets", true).apply()
    }

    // ---------- files ----------

    private fun read(name: String): String? = File(dir, name).takeIf { it.exists() }?.readText()

    private fun write(file: File, text: String) {
        writer.execute {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.delete(); tmp.renameTo(file)
            }
        }
    }

    private fun saveCharacters() = write(File(dir, "characters.json"), Json.list(characters) { Json.character(it) })
    private fun saveRules() = write(File(dir, "rules.json"), Json.list(rules) { Json.rule(it) })
    private fun savePresets() = write(File(dir, "presets.json"), Json.list(presets) { Json.preset(it) })
    private fun savePersonas() = write(File(dir, "personas.json"), Json.list(personas) { Json.persona(it) })
    private fun saveBuilds() = write(File(dir, "builds.json"), Json.list(builds) { Json.build(it) })

    fun build(id: String?): BuildSession? = id?.let { bid -> builds.firstOrNull { it.id == bid } }

    fun saveBuild(b: BuildSession) {
        val updated = b.copy(updatedAt = System.currentTimeMillis())
        builds = listOf(updated) + builds.filter { it.id != b.id }
        saveBuilds()
    }

    fun deleteBuild(id: String) { builds = builds.filter { it.id != id }; saveBuilds() }

    private fun saveIdeas() = write(File(dir, "ideas.json"), Json.list(ideas) { Json.idea(it) })

    fun saveIdea(i: Idea) { if (ideas.none { it.id == i.id }) { ideas = listOf(i) + ideas; saveIdeas() } }
    fun deleteIdea(id: String) { ideas = ideas.filter { it.id != id }; saveIdeas() }
    fun updateIdea(id: String, f: (Idea) -> Idea) { ideas = ideas.map { if (it.id == id) f(it) else it }; saveIdeas() }

    // ---------- your taste in ideas ----------

    /** Ideas you gave a thumbs up / down; the latest are fed back into idea generation. */
    var liked by mutableStateOf(listOf<String>())
        private set
    var disliked by mutableStateOf(listOf<String>())
        private set

    private fun saveTaste() = write(File(dir, "taste.json"), org.json.JSONObject()
        .put("liked", org.json.JSONArray(liked)).put("disliked", org.json.JSONArray(disliked)).toString())

    fun rateIdea(text: String, up: Boolean?) {
        liked = liked.filter { it != text }; disliked = disliked.filter { it != text }
        when (up) {
            true -> liked = (listOf(text) + liked).take(40)
            false -> disliked = (listOf(text) + disliked).take(40)
            null -> {}
        }
        saveTaste()
    }

    // ---------- Write for me models ----------

    val recentWfmModels: List<String>
        get() = prefs.getString("recentWfmModels", "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun rememberWfmModel(id: String) {
        val list = (listOf(id) + recentWfmModels).distinct().take(4)
        prefs.edit().putString("recentWfmModels", list.joinToString("\n")).apply()
    }

    // ---------- idea of the day ----------

    /** (date yyyy-MM-dd, idea text). */
    var dailyIdea by mutableStateOf<Pair<String, String>?>(null)
        private set

    fun setDailyIdea(date: String, text: String) {
        dailyIdea = date to text
        prefs.edit().putString("dailyIdeaDate", date).putString("dailyIdea", text).apply()
    }

    private fun saveCustomTags() = write(File(dir, "tags.json"), org.json.JSONArray(customTags).toString())

    fun addCustomTag(tag: String) {
        if (tag !in customTags) { customTags = customTags + tag; saveCustomTags() }
    }

    fun removeCustomTag(tag: String) { customTags = customTags - tag; saveCustomTags() }

    /** Tags beyond the built-in suggestions: ones you created, plus any already used on a character. */
    fun extraTags(category: String): List<String> {
        val builtIn = Tags.categories.firstOrNull { it.name == category }?.suggestions.orEmpty()
        return (customTags + characters.flatMap { it.tags } + ideas.flatMap { it.tags })
            .filter { Tags.category(it) == category && Tags.name(it) !in builtIn }
            .map { Tags.name(it) }.distinct()
    }

    /** Every tag used by any character, for the library's tag filter. */
    val allTags: List<String> get() = characters.flatMap { it.tags }.distinct()

    private fun saveGround() = write(File(dir, "ground.json"), Json.list(groundRules) { Json.ground(it) })
    private fun saveSettings() = write(File(dir, "settings.json"), Json.settings(settings).toString())

    /** Copies a picked photo into the app's own folder and returns its path. */
    fun importImage(context: Context, uri: Uri): String? = runCatching {
        val out = File(imageDir, newId() + ".img")
        context.contentResolver.openInputStream(uri)!!.use { input ->
            out.outputStream().use { input.copyTo(it) }
        }
        out.absolutePath
    }.getOrNull()

    private fun deleteImage(path: String?) {
        if (path != null && path.startsWith(imageDir.absolutePath)) File(path).delete()
    }

    /** A dark colour taken from a photo, used to tint that character's chat. */
    fun computeTint(path: String?): Int? = runCatching {
        if (path == null) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 300 || bounds.outHeight / sample > 300) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val p = Palette.from(bmp).generate()
        val sw = p.mutedSwatch ?: p.darkMutedSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch ?: return null
        val hsv = FloatArray(3)
        Color.colorToHSV(sw.rgb, hsv)
        hsv[1] = hsv[1].coerceAtMost(0.55f)
        hsv[2] = hsv[2].coerceIn(0.28f, 0.42f)
        Color.HSVToColor(hsv)
    }.getOrNull()

    // ---------- API keys ----------

    fun apiKey(): String = prefs.getString("apiKey", null)?.let { KeyVault.decrypt(it) }.orEmpty()
    fun backupKey(): String = prefs.getString("backupKey", null)?.let { KeyVault.decrypt(it) }.orEmpty()

    fun setApiKey(key: String) {
        if (key.isBlank()) prefs.edit().remove("apiKey").apply()
        else prefs.edit().putString("apiKey", KeyVault.encrypt(key.trim())).apply()
        hasApiKey = key.isNotBlank()
    }

    fun setBackupKey(key: String) {
        if (key.isBlank()) prefs.edit().remove("backupKey").apply()
        else prefs.edit().putString("backupKey", KeyVault.encrypt(key.trim())).apply()
        hasBackupKey = key.isNotBlank()
    }

    fun voiceKey(): String = prefs.getString("voiceKey", null)?.let { KeyVault.decrypt(it) }.orEmpty()

    fun setVoiceKey(key: String) {
        if (key.isBlank()) prefs.edit().remove("voiceKey").apply()
        else prefs.edit().putString("voiceKey", KeyVault.encrypt(key.trim())).apply()
        hasVoiceKey = key.isNotBlank()
    }

    val voiceReady: Boolean
        get() = hasVoiceKey && settings.voiceBaseUrl.isNotBlank() && settings.voiceModel.isNotBlank()

    val backupReady: Boolean
        get() = hasBackupKey && settings.backupBaseUrl.isNotBlank() && settings.backupModel.isNotBlank()

    // ---------- characters ----------

    fun character(id: String): Character? = characters.firstOrNull { it.id == id }

    fun saveCharacter(c: Character) {
        val old = character(c.id)
        if (old != null) {
            if (old.avatar != c.avatar) deleteImage(old.avatar)
            if (old.chatBg != c.chatBg) deleteImage(old.chatBg)
        }
        characters = if (old == null) characters + c else characters.map { if (it.id == c.id) c else it }
        saveCharacters()
    }

    /** Moves the character and all their chats to Recently deleted (kept 30 days). Photos stay until then. */
    fun deleteCharacter(id: String) {
        val c = character(id) ?: return
        val theirChats = chats.filter { it.characterId == id }
        putInTrash(c.id, JSONObject().put("kind", "character").put("name", c.name)
            .put("character", Json.character(c)).put("chats", org.json.JSONArray().apply { theirChats.forEach { put(Json.chat(it)) } }))
        theirChats.forEach { File(chatDir, it.id + ".json").delete() }
        chats = chats.filter { it.characterId != id }
        characters = characters.filter { it.id != id }
        saveCharacters()
    }

    // ---------- recently deleted ----------

    data class TrashItem(val id: String, val kind: String, val name: String, val deletedAt: Long, val chatCount: Int)

    var trash by mutableStateOf(listOf<TrashItem>())
        private set
    private val trashDir get() = File(dir, "trash").apply { mkdirs() }
    private const val TRASH_DAYS = 30L

    private fun putInTrash(id: String, o: JSONObject) {
        o.put("deletedAt", System.currentTimeMillis())
        File(trashDir, "$id.json").writeText(o.toString())
        loadTrash()
    }

    private fun loadTrash() {
        val cutoff = System.currentTimeMillis() - TRASH_DAYS * 24 * 3600 * 1000
        trash = trashDir.listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { f ->
            val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return@mapNotNull null
            val at = o.optLong("deletedAt", 0)
            if (at < cutoff) { purgeTrashFile(f, o); return@mapNotNull null }
            TrashItem(f.name.removeSuffix(".json"), o.optString("kind"), o.optString("name"), at, o.optJSONArray("chats")?.length() ?: 0)
        }.sortedByDescending { it.deletedAt }
    }

    private fun purgeTrashFile(f: File, o: JSONObject) {
        o.optJSONObject("character")?.let { j ->
            val c = Json.character(j)
            // Photos go only if no current character uses them.
            listOf(c.avatar, c.chatBg).forEach { p -> if (p != null && characters.none { it.avatar == p || it.chatBg == p }) deleteImage(p) }
        }
        f.delete()
    }

    /** Puts a deleted character (with their chats) or chat back. Returns a problem to show, or null. */
    fun restore(id: String): String? {
        val f = File(trashDir, "$id.json")
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return "That item is gone."
        when (o.optString("kind")) {
            "character" -> {
                val c = Json.character(o.getJSONObject("character"))
                val arr = o.optJSONArray("chats")
                val restored = (0 until (arr?.length() ?: 0)).mapNotNull { i -> runCatching { Json.chat(arr!!.getJSONObject(i)) }.getOrNull() }
                characters = characters.filter { it.id != c.id } + c
                saveCharacters()
                restored.forEach { putChat(it, persist = true, touch = false) }
            }
            "chat" -> {
                val chat = Json.chat(o.getJSONObject("chat"))
                if (character(chat.characterId) == null) return "Restore ${o.optString("name")} first; this chat belongs to them."
                putChat(chat, persist = true, touch = false)
            }
        }
        f.delete()
        loadTrash()
        return null
    }

    fun deleteForever(id: String) {
        val f = File(trashDir, "$id.json")
        runCatching { JSONObject(f.readText()) }.getOrNull()?.let { purgeTrashFile(f, it) } ?: f.delete()
        loadTrash()
    }

    /** A copy of a photo under a new file name, so two characters never share (and delete) the same file. */
    fun copyImage(path: String?): String? = runCatching {
        if (path == null || !File(path).exists()) return null
        val out = File(imageDir, newId() + ".img")
        File(path).copyTo(out)
        out.absolutePath
    }.getOrNull()

    /** Starts a new chat with a given opening (for "New scenario"). */
    fun newChatWithOpening(c: Character, opening: String): Chat {
        val chat = newChat(c)
        val withOpening = chat.copy(messages = listOf(Message(fromUser = false, versions = listOf(opening.trim()))))
        putChat(withOpening, persist = true)
        return withOpening
    }

    /** Light mode (0) sends what isn't summarised yet, capped at 30k characters. */
    private fun budgetFor(contextChars: Int) = if (contextChars <= 0) 30_000 else contextChars

    /** Pins one character to the top of the library (null unpins). */
    fun setPinned(id: String?) = updateSettings(settings.copy(pinnedCharacterId = id))

    fun messageCount(characterId: String): Int =
        chats.filter { it.characterId == characterId }.sumOf { it.messages.size }

    fun lastActivity(characterId: String): Long =
        chats.filter { it.characterId == characterId }.maxOfOrNull { it.updatedAt } ?: 0L

    // ---------- personas ----------

    fun persona(id: String?): Persona? = id?.let { pid -> personas.firstOrNull { it.id == pid } }

    fun savePersona(p: Persona) {
        val old = persona(p.id)
        if (old != null && old.avatar != p.avatar) deleteImage(old.avatar)
        personas = if (old == null) personas + p else personas.map { if (it.id == p.id) p else it }
        savePersonas()
        if (settings.defaultPersonaId == null) updateSettings(settings.copy(defaultPersonaId = p.id))
    }

    fun deletePersona(id: String) {
        persona(id)?.let { deleteImage(it.avatar) }
        personas = personas.filter { it.id != id }
        savePersonas()
        if (settings.defaultPersonaId == id) updateSettings(settings.copy(defaultPersonaId = personas.firstOrNull()?.id))
    }

    /** The persona a chat uses: its own choice, else the character's default, else your default. */
    fun personaFor(chat: Chat?, character: Character?): Persona? =
        persona(chat?.personaId) ?: persona(character?.personaId) ?: persona(settings.defaultPersonaId)

    // ---------- chats ----------

    fun chat(id: String): Chat? = chats.firstOrNull { it.id == id }

    fun chatsFor(characterId: String): List<Chat> =
        chats.filter { it.characterId == characterId }.sortedByDescending { it.updatedAt }

    /** The chat that opens for a character: the one you last picked, else the newest. */
    fun activeChat(characterId: String): Chat? =
        activeChats[characterId]?.let { chat(it) } ?: chatsFor(characterId).firstOrNull()

    fun setActiveChat(characterId: String, chatId: String) {
        activeChats = activeChats + (characterId to chatId)
        prefs.edit().putString("active_$characterId", chatId).apply()
    }

    fun newChat(c: Character): Chat {
        val openings = c.openings.map { it.trim() }.filter { it.isNotEmpty() }
        val chat = Chat(
            characterId = c.id,
            replyWords = c.replyWords,
            useBackup = c.useBackup,
            autoSwitch = settings.autoSwitchDefault,
            messages = if (openings.isEmpty()) emptyList()
            else listOf(Message(fromUser = false, versions = openings)),
        )
        putChat(chat, persist = true)
        setActiveChat(c.id, chat.id)
        // A new story starts at the first meeting: the Always box goes back to the Strangers stage.
        app.ember.ai.AlwaysFill.resetForNewChat(character(c.id) ?: c)
        return chat
    }

    fun deleteChat(id: String) {
        val c = chat(id) ?: return
        putInTrash(id, JSONObject().put("kind", "chat").put("name", character(c.characterId)?.name.orEmpty()).put("chat", Json.chat(c)))
        File(chatDir, "$id.json").delete()
        chats = chats.filter { it.id != id }
        if (activeChats[c.characterId] == id) {
            activeChats = activeChats - c.characterId
            prefs.edit().remove("active_${c.characterId}").apply()
        }
    }

    /** Replaces a chat in memory; persist = false while a reply is still streaming in. */
    fun putChat(chat: Chat, persist: Boolean = true, touch: Boolean = true) {
        val updated = if (touch) chat.copy(updatedAt = System.currentTimeMillis()) else chat
        chats = if (chats.any { it.id == chat.id }) chats.map { if (it.id == chat.id) updated else it }
        else chats + updated
        if (persist) persistChat(chat.id)
    }

    fun updateChat(id: String, persist: Boolean = true, f: (Chat) -> Chat) {
        val c = chat(id) ?: return
        putChat(f(c), persist)
    }

    fun persistChat(id: String) {
        val c = chat(id) ?: return
        write(File(chatDir, c.id + ".json"), Json.chat(c).toString())
    }

    fun updateMessage(chatId: String, messageId: String, persist: Boolean, f: (Message) -> Message) {
        updateChat(chatId, persist) { c -> c.copy(messages = c.messages.map { if (it.id == messageId) f(it) else it }) }
    }

    // ---------- rules, presets & settings ----------

    fun updateRules(list: List<Rule>) { rules = list; saveRules() }
    fun updatePresets(list: List<Preset>) { presets = list; savePresets() }
    fun preset(id: String?): Preset? = id?.let { pid -> presets.firstOrNull { it.id == pid } }
    fun updateGroundRules(list: List<GroundRule>) { groundRules = list; saveGround() }
    fun resetGroundRules() = updateGroundRules(DEFAULT_GROUND_RULES)
    fun updateWfmRules(list: List<GroundRule>) {
        wfmRules = list
        write(File(dir, "wfm_rules.json"), Json.list(list) { Json.ground(it) })
    }
    fun resetWfmRules() = updateWfmRules(DEFAULT_WFM_RULES)
    /** Rules for this model: what she saved for it, or Ember's faster-pace rules for Gemma until she edits them. */
    fun rulesFor(model: String): String =
        settings.modelRules[model] ?: if (isGemma(model)) app.ember.ai.PromptBuilder.GEMMA_RULES else ""

    fun setRulesFor(model: String, rules: String) {
        if (model.isBlank()) return
        updateSettings(settings.copy(modelRules = settings.modelRules + (model to rules)))
    }

    /** Write for me rules for this model (stored under "wfm:<model>"). */
    fun wfmRulesFor(model: String): String =
        settings.modelRules["wfm:$model"] ?: if (isGemma(model)) app.ember.ai.PromptBuilder.WFM_GEMMA_RULES else ""

    fun setWfmRulesFor(model: String, rules: String) {
        if (model.isBlank()) return
        updateSettings(settings.copy(modelRules = settings.modelRules + ("wfm:$model" to rules)))
    }

    fun isGemma(model: String) = model.contains("gemma", ignoreCase = true)

    fun updateSettings(s: Settings) {
        settings = s
        app.ember.ai.PromptBuilder.historyBudgetChars = budgetFor(s.contextChars)
        saveSettings()
    }

    // ---------- backup & restore ----------

    private fun flushWrites() {
        writer.shutdown()
        writer.awaitTermination(10, TimeUnit.SECONDS)
        writer = Executors.newSingleThreadExecutor()
    }

    /** Writes characters, chats, photos, personas, rules and settings into one zip. API keys are not included. */
    fun exportTo(context: Context, uri: Uri, header: Pair<String, String>? = null) {
        flushWrites()
        context.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
            ZipOutputStream(out).use { zip ->
                // Sync files start with a small stamp, so the other device can tell how new it is without unpacking everything.
                header?.let { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
                dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                    zip.putNextEntry(ZipEntry(f.relativeTo(dir).path))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Replaces everything in the app with the contents of a backup zip made by [exportTo]. */
    fun importFrom(context: Context, uri: Uri) {
        flushWrites()
        val staging = File(dir.parentFile, "ember_restore").apply { deleteRecursively(); mkdirs() }
        val root = staging.canonicalPath + File.separator
        var sawData = false
        context.contentResolver.openInputStream(uri)!!.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val target = File(staging, e.name)
                    if (!target.canonicalPath.startsWith(root)) continue
                    if (e.isDirectory) { target.mkdirs(); continue }
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                    if (e.name == "characters.json") sawData = true
                    if (e.name == "sync.json") { target.delete(); continue }
                }
            }
        }
        require(sawData) { "That file isn't an Ember backup." }
        dir.deleteRecursively()
        staging.renameTo(dir)
        chatDir = File(dir, "chats").apply { mkdirs() }
        imageDir = File(dir, "images").apply { mkdirs() }
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith("active_") }.forEach { remove(it) } }.apply()
    }

    /** Newest change to Ember's saved data on this device. */
    fun lastLocalChange(): Long {
        flushWrites()
        return dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") && it.name != "usage.json" }.maxOfOrNull { it.lastModified() } ?: 0L
    }

    /** Device-only settings (not synced): kept in this phone's or tablet's own preferences. */
    fun localPref(key: String): String? = prefs.getString(key, null)
    fun setLocalPref(key: String, value: String?) = prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()

    /** Reloads everything from disk (call on the main thread after a restore). */
    fun reload() = load()
}
