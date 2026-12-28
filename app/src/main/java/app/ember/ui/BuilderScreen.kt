package app.ember.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.ember.ai.Ai
import app.ember.ai.ChatMsg
import app.ember.ai.CreativePrompts
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.remember
import app.ember.data.BuildMsg
import app.ember.data.BuildSession
import app.ember.data.Character
import app.ember.data.newId
import app.ember.data.Idea
import app.ember.data.Store
import app.ember.data.Tags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class BuilderViewModel : ViewModel() {
    var messages by mutableStateOf(listOf<BuildMsg>())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** Sections you've accepted, by section name. */
    var draft by mutableStateOf(mapOf<String, String>())
        private set
    var tags by mutableStateOf(listOf<String>())
    /** Her choice on the One character / Several characters switch; null = decided automatically. */
    var several by mutableStateOf<Boolean?>(null)
        private set
    var sessionId: String = newId()
        private set
    private var started = false
    private var job: Job? = null

    /** Saves the conversation so it survives leaving the screen or closing the app. */
    private var discarded = false

    private fun persist() {
        if (discarded || messages.none { it.fromUser }) return
        Store.saveBuild(BuildSession(sessionId, messages.filter { it.text.isNotBlank() }, draft, tags, several = several))
    }

    fun updateTags(list: List<String>) { tags = list; persist() }

    fun discard() { discarded = true; job?.cancel(); Store.deleteBuild(sessionId) }

    fun start(buildId: String?, seed: Idea?) {
        if (started) return
        started = true
        Store.build(buildId)?.let { b ->
            sessionId = b.id; messages = b.messages; draft = b.draft; tags = b.tags; several = b.several
            return
        }
        if (seed != null) {
            tags = seed.tags
            send(
                "I want to build a character from this concept: ${seed.text}" +
                    (if (seed.tags.isNotEmpty()) "\nTags: ${Tags.describe(seed.tags)}" else "") +
                    "\nWe can skip the three concepts; ask me anything you need, then let's start with the name."
            )
        }
    }

    fun send(text: String) {
        if (busy || text.isBlank()) return
        messages = messages + BuildMsg(true, text.trim())
        persist()
        val persona = Store.persona(Store.settings.defaultPersonaId)
        val prompt = buildList {
            add(ChatMsg("system", CreativePrompts.builderSystem(persona, groupBuild)))
            if (tags.isNotEmpty()) add(ChatMsg("system", "Tags she has picked so far: ${Tags.describe(tags)}"))
            messages.forEach { add(ChatMsg(if (it.fromUser) "user" else "assistant", it.text)) }
        }
        messages = messages + BuildMsg(false, "")
        val idx = messages.lastIndex
        // The opening message is real story prose, so it goes to your main writer; everything else to the backup.
        val openingPhase = text.contains("opening", ignoreCase = true) ||
            ("Background" in draft && "Opening message" !in draft)
        busy = true; error = null
        job = viewModelScope.launch {
            try {
                val bm = Store.settings.builderModel
                Ai.stream(
                    prompt, null, 1.0,
                    preferBackup = when (bm) { "backup" -> Store.backupReady; "main" -> false; "" -> Ai.creativeOnBackup && !openingPhase; else -> false },
                    model = bm.takeIf { it.isNotBlank() && it != "main" && it != "backup" },
                ) { t -> messages = messages.toMutableList().also { if (idx < it.size) it[idx] = BuildMsg(false, t) } }
            } catch (e: CancellationException) {
                // stopped
            } catch (e: Exception) {
                error = e.message ?: "Something went wrong."
            } finally {
                if (messages.getOrNull(idx)?.text.isNullOrBlank()) messages = messages.filterIndexed { i, _ -> i != idx }
                busy = false
                persist()
            }
        }
    }

    fun stop() { job?.cancel() }

    /** Names of the people in a group build so far. */
    val people: List<String>
        get() = draft.keys.filter { it.startsWith("Member:") || it.startsWith("MemberP:") || it.startsWith("MemberB:") || it.startsWith("MemberN:") }
            .map { it.substringAfter(':').trim() }.distinct()

    /** Building several characters in one card (asked for in words or tags, or sheets already written). */
    // Only her first request counts: later messages describing one man's life ("his band", "his brothers") never make it a group.
    val groupBuild: Boolean
        get() = several ?: (people.size >= 2 ||
            tags.any { app.ember.data.Tags.name(it).lowercase() in setOf("poly", "reverse harem", "why choose", "group", "polyamory") } ||
            messages.firstOrNull { it.fromUser }?.text?.let { first ->
                !first.startsWith("I want to build a character from this concept") && app.ember.data.GROUP_WORDS.containsMatchIn(first)
            } == true)

    fun setSeveral(on: Boolean) { several = on; persist() }

    fun accept(section: String, text: String) {
        if (section.equals("Tags", ignoreCase = true)) {
            tags = (tags + CreativePrompts.parseTags(text)).distinct()
            draft = draft + ("Tags" to text)
        } else {
            val key = CreativePrompts.SECTIONS.firstOrNull { it.equals(section, ignoreCase = true) } ?: section
            draft = draft + (key to text)
        }
        persist()
    }

    fun toCharacter(): Character {
        // Group cards come back with one "### Name" section per member: those become member sheets.
        // Only when she actually asked for a group: one man's sheet also has headings, and those are not people.
        // Only for a group build: a solo sheet keeps all its headings in Personality.
        val split = if (groupBuild) app.ember.data.splitMembers(draft["Personality"].orEmpty()) else null
        return toCharacter(split)
    }

    private fun toCharacter(split: Pair<String, List<app.ember.data.Member>>?): Character {
        // Each person's own sheet from the builder ("Member: Jace" sections) becomes a member sheet in the editor.
        val sheets = people.map { who ->
            val whole = draft["Member: $who"]?.let { app.ember.data.splitSheet(it) }
            app.ember.data.Member(
                name = who,
                about = draft["MemberP: $who"] ?: whole?.first.orEmpty(),
                background = draft["MemberB: $who"] ?: whole?.second.orEmpty(),
            )
        }
        val members = when {
            !groupBuild -> emptyList()
            sheets.isNotEmpty() -> sheets
            else -> split?.second.orEmpty()
        }.let { if (groupBuild) it + List((2 - it.size).coerceAtLeast(0)) { app.ember.data.Member() } else it }
        val solo = sheets.singleOrNull().takeIf { members.isEmpty() }
        return Character(
        members = members,
        group = groupBuild,
        name = draft["Name"]?.lines()?.firstOrNull()?.trim()?.trim('*', '"')?.take(60).orEmpty(),
        description = draft["Short description"].orEmpty(),
        personality = when {
            solo != null -> listOf(solo.about, draft["Personality"].orEmpty()).filter { it.isNotBlank() }.joinToString("\n\n")
            groupBuild && sheets.isNotEmpty() -> draft["Personality"].orEmpty()
            else -> split?.first ?: draft["Personality"].orEmpty()
        }.let { pers -> draft["Arc"]?.takeIf { it.isNotBlank() }?.let { arc -> listOf(pers, arc).filter { it.isNotBlank() }.joinToString("\n\n---\n\n") } ?: pers },
        background = if (solo != null) listOf(solo.background, draft["Background"].orEmpty()).filter { it.isNotBlank() }.joinToString("\n\n")
            else draft["Background"].orEmpty(),
        openings = listOf(draft["Opening message"].orEmpty()),
        example = draft["Example dialogue"].orEmpty(),
        tags = tags,
        replyWords = 0,
        stages = draft["Stages"]?.let { app.ember.ai.AlwaysFill.parseStages("STAGES:\n$it") }?.takeIf { it.isNotEmpty() }
            ?: app.ember.ai.AlwaysFill.parseStages(draft["Arc"].orEmpty()),
    )
    }
}

private val QUICK_GROUP = listOf(
    "Next character", "Write how they are together", "Write their shared world and background", "More detail", "Start the opening message",
)
private val QUICK = listOf("Give me 3 concepts", "Next section", "More detail", "Make it darker", "Make it softer", "Start the opening message")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BuilderScreen(buildId: String?, onBack: () -> Unit, openEditor: () -> Unit) {
    val vm: BuilderViewModel = viewModel()
    LaunchedEffect(Unit) {
        vm.start(buildId, Store.builderSeed)
        Store.builderSeed = null
    }
    ShownNames.user = app.ember.ai.PromptBuilder.callName(Store.persona(Store.settings.defaultPersonaId)?.name)
    ShownNames.char = vm.draft["Name"]?.lines()?.firstOrNull()?.trim()?.trim('*', '"')?.substringBefore(" \"")?.takeIf { it.isNotBlank() }
    var confirmLeave by remember { mutableStateOf(false) }
    val tryLeave: () -> Unit = { if (vm.messages.any { it.fromUser }) { confirmLeave = true } else { onBack() } }
    BackHandler { tryLeave() }
    var input by rememberSaveable { mutableStateOf("") }
    var pickTags by rememberSaveable { mutableStateOf(false) }
    // Answers picked on the latest questions, keyed "message:question".
    val picks = remember { androidx.compose.runtime.mutableStateMapOf<String, Set<String>>() }
    val own = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // Group build: a plain Personality/Background waiting for her to say whose it is ("p"/"b" to text).
    var assigning by remember { mutableStateOf<Pair<String, String>?>(null) }
    var newName by remember { mutableStateOf("") }
    var rewriting by remember { mutableStateOf<String?>(null) }
    assigning?.let { (kind, text) ->
        AlertDialog(
            onDismissRequest = { assigning = null; newName = "" },
            title = { Text("Which character is this for?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.people.forEach { who ->
                        OutlinedButton(onClick = { vm.accept((if (kind == "p") "MemberP: " else "MemberB: ") + who, text); assigning = null }, modifier = Modifier.fillMaxWidth()) {
                            Text(who, color = EmberColors.Text)
                        }
                    }
                    androidx.compose.material3.OutlinedTextField(
                        value = newName, onValueChange = { newName = it }, singleLine = true,
                        label = { Text("New character's name") }, modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = newName.isNotBlank(), onClick = {
                    vm.accept((if (kind == "p") "MemberP: " else "MemberB: ") + newName.trim(), text); assigning = null; newName = ""
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { assigning = null; newName = "" }) { Text("Cancel") } },
        )
    }
    val listState = rememberLazyListState()
    val lastLen = vm.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(vm.messages.size, lastLen) {
        val total = listState.layoutInfo.totalItemsCount
        if (total > 0) listState.scrollToItem(total - 1, Int.MAX_VALUE / 4)
    }

    // Calmer palette for the builder (approved mockup): warm greys, cream text, gold for picks, green for sections in use.
    val bBg = Color(0xFF1B1211); val bBubble = Color(0xFF271C1B); val bMe = Color(0xFF3A2A28)
    val bChip = Color(0xFF2B201F); val bCream = Color(0xFFEFE6E2); val bMuted = Color(0xFFA8958F)
    val bDoneBg = Color(0xFF26302A); val bDone = Color(0xFFB9D3BF)
    var modelMenu by remember { mutableStateOf(false) }
    var pickingModel by remember { mutableStateOf(false) }
    val imeOpen = androidx.compose.foundation.layout.WindowInsets.isImeVisible

    Column(Modifier.fillMaxSize().background(bBg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        // Compact header: back, name, model, tags, open in editor.
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = tryLeave, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = bCream) }
            Text(
                vm.draft["Name"]?.lines()?.firstOrNull()?.trim()?.trim('*', '"')?.takeIf { it.isNotBlank() } ?: "Build with AI",
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = bCream, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            val s = Store.settings
            val modelLabel = when (s.builderModel) {
                "" -> "Default"; "main" -> s.model.substringAfter('/'); "backup" -> s.backupModel.substringAfter('/')
                else -> s.builderModel.substringAfter('/')
            }
            Box {
                Text("$modelLabel ▾", fontSize = 11.sp, color = bMuted, maxLines = 1,
                    modifier = Modifier.widthIn(max = 120.dp).clip(RoundedCornerShape(10.dp)).background(bChip).clickable { modelMenu = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp))
                androidx.compose.material3.DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Default (backup builds, main writes the opening)") },
                        onClick = { modelMenu = false; Store.updateSettings(s.copy(builderModel = "")) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text("${s.model.substringAfter('/')} (main)") },
                        onClick = { modelMenu = false; Store.updateSettings(s.copy(builderModel = "main")) })
                    if (Store.backupReady) androidx.compose.material3.DropdownMenuItem(text = { Text("${s.backupModel} (backup)") },
                        onClick = { modelMenu = false; Store.updateSettings(s.copy(builderModel = "backup")) })
                    if (s.baseUrl.contains("openrouter", ignoreCase = true)) androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Another OpenRouter model…", color = EmberColors.RedSoft) },
                        onClick = { modelMenu = false; pickingModel = true })
                }
            }
            Spacer(Modifier.width(4.dp))
            Text("Tags ${vm.tags.size}", fontSize = 11.sp, color = bMuted,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(bChip).clickable { pickTags = true }.padding(horizontal = 8.dp, vertical = 4.dp))
            if (vm.draft.containsKey("Name")) {
                Spacer(Modifier.width(4.dp))
                Text("Editor", fontSize = 11.sp, color = bBg, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(bCream).clickable {
                        Store.editorDraft = vm.toCharacter()
                        Store.editorDraftBuildId = vm.sessionId
                        openEditor()
                    }.padding(horizontal = 8.dp, vertical = 4.dp))
            }
            Spacer(Modifier.width(6.dp))
        }

        // Steps: green when used, cream for the one being written now.
        LazyRow(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val people = vm.people
            val steps = if (vm.groupBuild) listOf(
                "Name", "Short description",
                if (people.isEmpty()) "Characters" else "Characters: " + people.joinToString(", "),
                "How they are together", "Their world", "Example dialogue", "Opening message", "Tags",
            ) else CreativePrompts.SECTIONS
            fun isDone(s: String) = when {
                s.startsWith("Characters") -> people.size >= 2
                s == "How they are together" -> vm.draft.containsKey("Personality")
                s == "Their world" -> vm.draft.containsKey("Background")
                else -> vm.draft.containsKey(s) || (s == "Tags" && vm.tags.isNotEmpty())
            }
            val current = steps.firstOrNull { !isDone(it) }
            item {
                Text(if (vm.groupBuild) "Several characters ⇄" else "One character ⇄", fontSize = 11.sp, color = bMuted,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(bChip).clickable { vm.setSeveral(!vm.groupBuild) }
                        .padding(horizontal = 8.dp, vertical = 4.dp))
            }
            items(steps) { s ->
                val done = isDone(s); val now = s == current
                Text((if (done) "✓ " else "") + s, fontSize = 11.sp,
                    color = when { done -> bDone; now -> bBg; else -> bMuted },
                    fontWeight = if (now) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(when { done -> bDoneBg; now -> bCream; else -> bChip })
                        .padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (vm.messages.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().background(bBubble, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Tell me what you'd like", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = bCream)
                        Text("Describe the character, a setting, a dynamic, a kink, or pick tags. I'll ask a few quick questions, offer concepts, " +
                            "then write him section by section. Tap Use on each section you like.", fontSize = 13.sp, color = bMuted, lineHeight = 18.sp)
                    }
                }
            }
            itemsIndexed(vm.messages) { i, m ->
                if (m.fromUser) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Text(m.text, fontSize = 13.5.sp, lineHeight = 19.sp, color = bCream,
                            modifier = Modifier.widthIn(max = 290.dp).background(bMe, RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp)).padding(horizontal = 11.dp, vertical = 8.dp))
                    }
                } else {
                    val streaming = vm.busy && i == vm.messages.lastIndex
                    val isLast = i == vm.messages.lastIndex
                    val parts = CreativePrompts.parseBuilder(m.text)
                    val asks = parts.filter { it.section.equals("Ask", true) }.mapNotNull { CreativePrompts.parseAsk(it.text) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (m.text.isEmpty()) Text("…", color = bMuted)
                        parts.forEach { part ->
                            val sec = part.section
                            when {
                                sec.equals("Ask", true) -> Unit // all questions are shown together below, one at a time
                                sec != null && Regex("^(Personality|Background)\\s*:\\s*\\S", RegexOption.IGNORE_CASE).containsMatchIn(sec) -> {
                                    val kind = sec.substringBefore(':').trim().lowercase()
                                    val who = sec.substringAfter(':').trim()
                                    val body = CreativePrompts.cleanSection(part.text)
                                    val key = (if (kind == "personality") "MemberP: " else "MemberB: ") + who
                                    SectionCard("$who's $kind", body, streaming, accepted = vm.draft[key] == body,
                                        alternatives = listOf("Use for another character…" to { assigning = (if (kind == "personality") "p" else "b") to body }),
                                        onRewrite = { rewriting = "$who's $kind" }) { vm.accept(key, body) }
                                }
                                sec != null && (sec.startsWith("Member", true) ||
                                    (sec.equals("Personality", true) && parts.count { it.section.equals("Personality", true) } > 1)) -> {
                                    val (who, body) = memberOf(sec, CreativePrompts.cleanSection(part.text))
                                    val key = "Member: $who"
                                    SectionCard("$who's sheet", body, streaming, accepted = vm.draft[key] == body, onRewrite = { rewriting = "$who's sheet" }) { vm.accept(key, body) }
                                }
                                sec != null && (sec.equals("Together", true) || sec.equals("How they are together", true)) -> {
                                    val clean = CreativePrompts.cleanSection(part.text)
                                    SectionCard("How they are together", clean, streaming, accepted = vm.draft["Personality"] == clean,
                                        onRewrite = { rewriting = "How they are together" }) { vm.accept("Personality", clean) }
                                }
                                sec != null && (sec.equals("Shared world", true) || sec.equals("Their world", true) || sec.equals("Their world and background", true)) -> {
                                    val clean = CreativePrompts.cleanSection(part.text)
                                    SectionCard("Their world and background", clean, streaming, accepted = vm.draft["Background"] == clean,
                                        onRewrite = { rewriting = "Their world" }) { vm.accept("Background", clean) }
                                }
                                sec != null && CreativePrompts.SECTIONS.any { it.equals(sec, true) } -> {
                                    val clean = CreativePrompts.cleanSection(part.text)
                                    val isP = sec.equals("Personality", true)
                                    val isB = sec.equals("Background", true)
                                    val isName = sec.equals("Name", true)
                                    if (vm.groupBuild && (isP || isB)) {
                                        val kind = if (isP) "personality" else "background"
                                        val owner = vm.people.firstOrNull { vm.draft[(if (isP) "MemberP: " else "MemberB: ") + it] == clean }
                                        val alt = vm.people.filter { it != owner }.map { who ->
                                            "Use as $who's $kind" to { vm.accept((if (isP) "MemberP: " else "MemberB: ") + who, clean) }
                                        } + listOf(
                                            "Use for a new character…" to { assigning = (if (isP) "p" else "b") to clean },
                                            (if (isP) "Use as how they are together" else "Use as their world and background") to { vm.accept(sec, clean) },
                                        )
                                        SectionCard(if (owner != null) "$owner's $kind" else sec, clean, streaming,
                                            accepted = owner != null || vm.draft[sectionKey(sec)] == clean, alternatives = alt,
                                            useLabel = if (owner != null) null else "Choose the character…", onRewrite = { rewriting = sec },
                                        ) { if (owner == null) assigning = (if (isP) "p" else "b") to clean }
                                    } else if (vm.groupBuild && isName) {
                                        val nm = clean.lines().firstOrNull()?.trim()?.trim('*', '"').orEmpty()
                                        SectionCard("Name", clean, streaming, accepted = vm.people.contains(nm),
                                            alternatives = listOf("Use as the group's name" to { vm.accept("Name", clean) }),
                                            useLabel = "Add $nm as a character") { vm.accept("MemberN: $nm", "") }
                                    } else SectionCard(sec, clean, streaming, accepted = vm.draft[sectionKey(sec)] == clean,
                                        onRewrite = { rewriting = sec }) { vm.accept(sec, clean) }
                                }
                                else -> if (part.text.isNotBlank()) Column {
                                    Text(formatStory(part.text), fontSize = 13.5.sp, lineHeight = 19.sp, color = bCream,
                                        modifier = Modifier.widthIn(max = 320.dp).background(bBubble, RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp))
                                            .padding(horizontal = 11.dp, vertical = 8.dp))
                                    if (!streaming) Text("Copy", fontSize = 11.sp, color = bMuted,
                                        modifier = Modifier.padding(start = 6.dp, top = 2.dp).clickable { clipboard.setText(androidx.compose.ui.text.AnnotatedString(part.text.trim())) })
                                }
                            }
                        }
                        // Questions: one card, one question at a time (like Claude's), sent together at the end.
                        if (asks.isNotEmpty() && !streaming) AskFlow(asks, enabled = isLast && !vm.busy) { answer -> vm.send(answer) }
                    }
                }
            }
            vm.error?.let { item { Text(it, color = EmberColors.RedSoft, fontSize = 13.sp) } }
        }

        // Quick replies hide while typing, so the chat stays visible above the keyboard.
        if (!imeOpen) LazyRow(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            items(if (vm.groupBuild) QUICK_GROUP else QUICK) { q ->
                Text(q, fontSize = 11.5.sp, color = bMuted,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(bChip).clickable(enabled = !vm.busy) { vm.send(q) }
                        .padding(horizontal = 9.dp, vertical = 5.dp))
            }
        }

        // Slim reply box.
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.text.BasicTextField(
                value = input, onValueChange = { input = it }, maxLines = 4,
                textStyle = androidx.compose.ui.text.TextStyle(color = bCream, fontSize = 14.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(bCream),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Row(Modifier.background(bBubble, RoundedCornerShape(20.dp)).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            if (input.isEmpty()) Text("Message…", color = bMuted, fontSize = 14.sp)
                            inner()
                        }
                        MicButton({ input = appendDictation(input, it) })
                    }
                },
            )
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(EmberColors.Red).clickable {
                    if (vm.busy) vm.stop() else if (input.isNotBlank()) { vm.send(input); input = "" }
                },
                contentAlignment = Alignment.Center,
            ) {
                if (vm.busy) Icon(Icons.Filled.Stop, "Stop", tint = Color.White, modifier = Modifier.size(20.dp))
                else Icon(Icons.Filled.ArrowUpward, "Send", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }

    if (pickingModel) {
        ModelPicker(Store.settings.builderModel, onPick = { id, _, _ ->
            Store.updateSettings(Store.settings.copy(builderModel = id)); pickingModel = false
        }, onDismiss = { pickingModel = false })
    }
    rewriting?.let { what ->
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { rewriting = null },
            title = { Text("Rewrite $what") },
            text = {
                TextField(value = note, onValueChange = { note = it }, maxLines = 5,
                    placeholder = { Text("What to change", color = EmberColors.Dim) },
                    trailingIcon = { MicButton({ note = appendDictation(note, it) }) },
                    colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
            },
            confirmButton = { TextButton(enabled = note.isNotBlank(), onClick = { vm.send("Rewrite the $what section: ${note.trim()}"); rewriting = null }) { Text("Rewrite") } },
            dismissButton = { TextButton(onClick = { rewriting = null }) { Text("Cancel") } },
            containerColor = EmberColors.Surface,
        )
    }

    if (pickTags) {
        TagPickerSheet(
            title = "Tags for this character", initial = vm.tags,
            onDone = { vm.updateTags(it); pickTags = false }, onDismiss = { pickTags = false },
        )
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave the builder?") },
            text = {
                Text("Your progress is saved. Pick it up any time from + → Continue building, or discard it now.")
            },
            confirmButton = { TextButton(onClick = { confirmLeave = false; onBack() }) { Text("Leave, keep it saved") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false; vm.discard(); onBack() }) { Text("Discard", color = EmberColors.RedSoft) }
                    TextButton(onClick = { confirmLeave = false }) { Text("Stay") }
                }
            },
            containerColor = EmberColors.Surface,
        )
    }
}

private fun sectionKey(s: String) = CreativePrompts.SECTIONS.firstOrNull { it.equals(s, ignoreCase = true) } ?: s

/**
 * The person a member section is about, and its text. "Member: Jace" names them directly; a Personality block that
 * starts with a short heading like "### Jace" or "Jace:" takes its name from that line.
 */
private fun memberOf(section: String, text: String): Pair<String, String> {
    section.substringAfter(':', "").trim().takeIf { it.isNotEmpty() }?.let { return it to text }
    val first = text.lineSequence().firstOrNull().orEmpty()
    val name = first.trim().trim('#', '*', ' ').removeSuffix(":").trim('*', ' ')
    return if (name.isNotEmpty() && name.split(' ').size <= 4 && first.length < 50) name to text.substringAfter('\n', "").trim()
    else "Character" to text
}

@Composable
private fun SectionCard(
    title: String, text: String, streaming: Boolean, accepted: Boolean,
    alternatives: List<Pair<String, () -> Unit>> = emptyList(), useLabel: String? = null,
    onCopy: (() -> Unit)? = null, onRewrite: (() -> Unit)? = null, onUse: () -> Unit,
) {
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val copy = onCopy ?: { clip.setText(androidx.compose.ui.text.AnnotatedString(text)) }
    val cream = Color(0xFFEFE6E2); val chip = Color(0xFF2B201F); val muted = Color(0xFFA8958F)
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF231918), RoundedCornerShape(14.dp))
            .border(0.5.dp, if (accepted) Color(0xFF4E6B57) else Color(0xFF3B2D2B), RoundedCornerShape(14.dp)).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cream, modifier = Modifier.weight(1f))
            if (accepted) Text("✓ In use", fontSize = 11.sp, color = Color(0xFFB9D3BF))
        }
        Spacer(Modifier.height(6.dp))
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(formatStory(text), fontSize = 13.5.sp, lineHeight = 19.sp, color = Color(0xFFD8CCC8))
        }
        if (!streaming) {
            Spacer(Modifier.height(8.dp))
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val primary = useLabel ?: if (accepted) "Use again" else "Use"
                Text(primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = if (accepted && useLabel == null) cream else Color(0xFF1B1211),
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(if (accepted && useLabel == null) chip else cream)
                        .clickable { onUse() }.padding(horizontal = 10.dp, vertical = 5.dp))
                Text("Copy", fontSize = 12.sp, color = cream,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(chip).clickable { copy() }.padding(horizontal = 10.dp, vertical = 5.dp))
                if (onRewrite != null) Text("Rewrite…", fontSize = 12.sp, color = cream,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(chip).clickable { onRewrite() }.padding(horizontal = 10.dp, vertical = 5.dp))
            }
            alternatives.forEach { (label, action) ->
                Text(label, fontSize = 12.sp, color = muted, modifier = Modifier.padding(top = 6.dp).clickable { action() })
            }
        }
    }
}

/** The builder's questions in one card, one at a time (like Claude's): tap an answer or type your own, Skip or Next, then all answers go together. */
@Composable
private fun AskFlow(asks: List<CreativePrompts.Ask>, enabled: Boolean, onSubmit: (String) -> Unit) {
    var step by remember(asks) { mutableStateOf(0) }
    val picks = remember(asks) { androidx.compose.runtime.mutableStateMapOf<Int, Set<String>>() }
    val own = remember(asks) { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    var typing by remember(asks, step) { mutableStateOf(false) }
    var sent by remember(asks) { mutableStateOf(false) }
    val cream = Color(0xFFEFE6E2); val muted = Color(0xFFA8958F); val line = Color(0xFF3B2D2B)
    val gold = Color(0xFFC9A76A); val goldBg = Color(0xFF2C2418)
    val ask = asks[step.coerceIn(0, asks.lastIndex)]
    fun submit() {
        val answer = asks.mapIndexedNotNull { j, a ->
            val chosen = picks[j].orEmpty().toList() + listOfNotNull(own[j]?.trim()?.takeIf { it.isNotEmpty() })
            if (chosen.isEmpty()) null else if (asks.size == 1) chosen.joinToString(", ") else "${a.question} ${chosen.joinToString(", ")}"
        }
        if (answer.isNotEmpty()) { sent = true; onSubmit(answer.joinToString("\n")) }
    }
    fun next() { if (step < asks.lastIndex) step++ else submit() }
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF231918), RoundedCornerShape(14.dp)).border(0.5.dp, line, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text((if (asks.size > 1) "Question ${step + 1} of ${asks.size} · " else "") + if (ask.multi) "pick any" else "pick one", fontSize = 11.sp, color = muted)
        Text(ask.question, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cream, lineHeight = 19.sp)
        ask.options.forEach { opt ->
            val on = opt in picks[step].orEmpty()
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if (on) goldBg else Color.Transparent)
                    .border(0.5.dp, if (on) gold else line, RoundedCornerShape(9.dp))
                    .clickable(enabled = enabled && !sent) {
                        val cur = picks[step].orEmpty()
                        picks[step] = if (ask.multi) (if (opt in cur) cur - opt else cur + opt) else setOf(opt)
                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(if (ask.multi) RoundedCornerShape(3.dp) else CircleShape)
                    .background(if (on) gold else Color.Transparent).border(1.5.dp, if (on) gold else muted, if (ask.multi) RoundedCornerShape(3.dp) else CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(opt, fontSize = 13.sp, color = cream, lineHeight = 18.sp)
            }
        }
        if (enabled && !sent) {
            if (typing || !own[step].isNullOrEmpty()) androidx.compose.foundation.text.BasicTextField(
                value = own[step].orEmpty(), onValueChange = { own[step] = it }, maxLines = 3,
                textStyle = androidx.compose.ui.text.TextStyle(color = cream, fontSize = 13.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(cream),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth().border(0.5.dp, line, RoundedCornerShape(9.dp)).padding(horizontal = 10.dp, vertical = 8.dp)) {
                        if (own[step].isNullOrEmpty()) Text("Your own answer", color = muted, fontSize = 13.sp)
                        inner()
                    }
                },
            ) else Text("✎  Type your own…", fontSize = 13.sp, color = muted,
                modifier = Modifier.fillMaxWidth().border(0.5.dp, line, RoundedCornerShape(9.dp)).clickable { typing = true }.padding(horizontal = 10.dp, vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) Text("Back", fontSize = 12.sp, color = muted, modifier = Modifier.clickable { step-- }.padding(6.dp))
                Text("Skip", fontSize = 12.sp, color = muted, modifier = Modifier.clickable { next() }.padding(6.dp))
                Spacer(Modifier.weight(1f))
                val last = step == asks.lastIndex
                Text(if (last) "Send" else "Next", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1B1211),
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(cream).clickable { next() }.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        } else if (sent) Text("Answered", fontSize = 11.sp, color = muted)
    }
}
