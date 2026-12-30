package app.ember.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ember.data.Character
import app.ember.data.Store
import app.ember.data.isGroup
import coil.compose.AsyncImage
import java.io.File

@Composable
fun EditCharacterScreen(characterId: String, onBack: () -> Unit, onCreated: (String) -> Unit) {
    val context = LocalContext.current
    val existing = remember(characterId) { Store.character(characterId) }
    val isNew = existing == null
    val draft = remember(characterId) { if (characterId == "new") Store.editorDraft else null }
    val base = existing ?: draft ?: Character()

    var name by rememberSaveable { mutableStateOf(base.name) }
    var description by rememberSaveable { mutableStateOf(base.description) }
    var personality by rememberSaveable { mutableStateOf(base.personality) }
    var background by rememberSaveable { mutableStateOf(base.background) }
    var openings by remember { mutableStateOf(base.openings.ifEmpty { listOf("") }) }
    var tags by remember { mutableStateOf(base.tags) }
    var pickTags by remember { mutableStateOf(false) }
    var personaId by rememberSaveable { mutableStateOf(base.personaId) }
    var useBackup by rememberSaveable { mutableStateOf(base.useBackup) }
    var pickPersona by remember { mutableStateOf(false) }
    var example by rememberSaveable { mutableStateOf(base.example) }
    var always by rememberSaveable { mutableStateOf(base.always) }
    var fillingAlways by remember { mutableStateOf(false) }
    var alwaysStage by rememberSaveable { mutableStateOf(base.alwaysStage) }
    var stages by remember { mutableStateOf(base.stages) }
    var editingStages by remember { mutableStateOf(false) }
    var makingStages by remember { mutableStateOf(false) }
    var alwaysByStage by remember { mutableStateOf(base.alwaysByStage) }
    var alwaysNotes by remember { mutableStateOf(base.alwaysNotes) }
    var alwaysSharedNotes by rememberSaveable { mutableStateOf(base.alwaysSharedNotes) }
    var notesOpen by remember { mutableStateOf(false) }
    var replyWords by rememberSaveable { mutableStateOf(base.replyWords.toString()) }
    var avatar by rememberSaveable { mutableStateOf(base.avatar) }
    var chatBg by rememberSaveable { mutableStateOf(base.chatBg) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var groupOn by rememberSaveable { mutableStateOf(base.isGroup) }
    var sorting by remember { mutableStateOf(false) }
    var sortingMember by remember { mutableStateOf<String?>(null) }
    // A group always shows at least two character boxes, even when it arrives without sheets.
    var members by remember { mutableStateOf(if (base.isGroup) base.members + List((2 - base.members.size).coerceAtLeast(0)) { app.ember.data.Member() } else base.members) }
    /** Which field "Improve with AI" is open for: label, current text, and where the result goes. */
    var improving by remember { mutableStateOf<Triple<String, String, (String) -> Unit>?>(null) }
    fun current() = base.copy(
        name = name, description = description, personality = personality, background = background,
        openings = openings, example = example, always = always, alwaysStage = alwaysStage, alwaysByStage = alwaysByStage, stages = stages,
        alwaysNotes = alwaysNotes, alwaysSharedNotes = alwaysSharedNotes,
        tags = tags, group = groupOn, members = members,
    )

    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Store.importImage(context, uri)?.let { avatar = it }
    }
    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Store.importImage(context, uri)?.let { chatBg = it }
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    fun save() {
        if (name.isBlank()) { error = "Give your character a name."; return }
        val words = replyWords.toIntOrNull()?.let { if (it <= 0) 0 else it.coerceIn(30, 2000) } ?: 0
        val c = base.copy(
            name = name.trim(), description = description, personality = personality,
            background = background, openings = openings.ifEmpty { listOf("") }, example = example, always = always,
            alwaysStage = alwaysStage, alwaysNotes = alwaysNotes, alwaysSharedNotes = alwaysSharedNotes, stages = stages,
            // A changed personality makes every stage's box out of date; the current one is rewritten below.
            alwaysByStage = if (personality.trim() != base.personality.trim() || members.map { it.about.trim() } != base.members.map { it.about.trim() }) emptyMap()
                else alwaysByStage + listOfNotNull(alwaysStage?.let { it to always }),
            avatar = avatar, chatBg = chatBg, replyWords = words,
            tags = tags, personaId = personaId, useBackup = useBackup,
            group = groupOn, members = members.filter { !it.isEmpty },
            tint = if (avatar != base.avatar || chatBg != base.chatBg || base.tint == null) Store.computeTint(chatBg ?: avatar) else base.tint,
        )
        Store.saveCharacter(c)
        app.ember.ai.SheetSummary.ensure(c)
        // Always box follows Personality: refill whenever the personality changed, or if it's still empty.
        val personalityChanged = c.personality.trim() != base.personality.trim() ||
            c.members.map { it.about.trim() } != base.members.map { it.about.trim() }
        if ((personalityChanged && c.always.trim() == base.always.trim()) || c.always.isBlank()) app.ember.ai.AlwaysFill.refresh(c.id)
        if (draft != null) Store.editorDraftBuildId?.let { Store.deleteBuild(it) }
        Store.editorDraft = null
        Store.editorDraftBuildId = null
        if (isNew) onCreated(c.id) else onBack()
    }

    // One member's sheet: sorted and completed as if they were a single character.
    sortingMember?.let { id ->
        members.firstOrNull { it.id == id }?.let { m ->
            SortCompleteDialog(
                Character(name = m.name, personality = m.about, background = m.background, tags = tags, description = "One of the characters in \"$name\""),
                onReplace = { p, b -> members = members.map { if (it.id == id) it.copy(about = p, background = b) else it } },
                onDismiss = { sortingMember = null },
            )
        }
    }
    if (sorting) SortCompleteDialog(current(), onReplace = { p, b -> personality = p; background = b }, onDismiss = { sorting = false })

    improving?.let { (field, text, apply) ->
        ImproveFieldDialog(field, text, current(), onReplace = apply, onDismiss = { improving = null })
    }

    Scaffold(
        containerColor = EmberColors.Bg,
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) (if (draft != null) "Review your character" else "New character") else "Edit ${base.name}", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = EmberColors.Bg),
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(EmberColors.Bg).navigationBarsPadding().imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.weight(1f).height(54.dp)
                        .border(1.5.dp, EmberColors.Outline, RoundedCornerShape(27.dp)),
                ) { Text("Cancel", color = EmberColors.Text, fontSize = 16.sp) }
                Button(
                    onClick = { save() },
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(27.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmberColors.Red),
                ) { Text(if (isNew) "Create" else "Save", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ImageSlot("Avatar", avatar, required = false, hint = "Upload photo", Modifier.weight(1f)) {
                    pickAvatar.launch(imageOnly)
                }
                ImageSlot("Chat background", chatBg, required = false, hint = "Optional\nUses avatar if empty", Modifier.weight(1f)) {
                    pickBg.launch(imageOnly)
                }
            }
            if (chatBg != null) {
                TextButton(onClick = { chatBg = null }) { Text("Remove chat background", color = EmberColors.RedSoft) }
            }

            ToggleRow(
                "Several characters", groupOn,
                sub = "Brothers, friends, a crew, a pack, a band, a poly or reverse harem story: one sheet per character, plus their shared world",
                divider = false,
            ) { on ->
                groupOn = on
                if (on && members.isEmpty()) {
                    // A group written as one block ("### Jace", "### Theo"…) is split into one sheet per person.
                    val split = app.ember.data.splitMembers(personality)
                    if (split != null) { members = split.second; personality = split.first }
                    else members = listOf(app.ember.data.Member(), app.ember.data.Member())
                }
                // Turning it off folds any sheets back into Personality, so nothing is lost
                // (this also repairs a single character that was wrongly split into "members").
                if (!on && members.any { !it.isEmpty }) {
                    val merged = members.filter { !it.isEmpty }
                        .joinToString("\n\n") { m -> (if (m.name.isNotBlank()) m.name.trim() + ":\n" else "") + listOf(m.about.trim(), m.background.trim()).filter { it.isNotEmpty() }.joinToString("\n\n") }
                    personality = listOf(personality.trim(), merged).filter { it.isNotEmpty() }.joinToString("\n\n")
                    members = emptyList()
                }
            }
            EmberField(if (groupOn) "Group name" else "Name", name, { name = it; error = null }, required = true,
                placeholder = if (groupOn) "e.g. The Hale brothers" else "Character name", singleLine = true)
            EmberField("Short description", description, { description = it },
                placeholder = "One or two lines, shown at the top of the chat.", minLines = 2, maxLines = 4,
                onImprove = { improving = Triple("Short description", description) { v: String -> description = v } })
            // Relationship stage: tapping one rewrites the Always box for that stage (kept, so switching back is instant).
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Stage", fontSize = 13.sp, color = EmberColors.TextSoft, modifier = Modifier.weight(1f))
                if (stages.isNotEmpty()) TextButton(onClick = { editingStages = true }) { Text("Edit stages", fontSize = 13.sp, color = EmberColors.RedSoft) }
            }
            if (stages.isEmpty()) {
                // Characters made before stages existed: write his own from his sheet and arc.
                OutlinedButton(
                    enabled = !makingStages && (personality.isNotBlank() || members.any { it.about.isNotBlank() }),
                    onClick = {
                        makingStages = true
                        val snapshot = current()
                        app.ember.work.Generation.launchQuiet(kotlin.coroutines.EmptyCoroutineContext) {
                            val got = app.ember.ai.AlwaysFill.makeStages(snapshot)
                            if (got.isNotEmpty()) stages = got
                            makingStages = false
                        }
                    },
                    shape = RoundedCornerShape(20.dp),
                ) { Text(if (makingStages) "Writing his stages…" else if (groupOn) "Make their stages" else "Make his stages", color = EmberColors.Text) }
                TextButton(onClick = { stages = listOf(app.ember.data.Stage("")); editingStages = true }) {
                    Text("Or write them myself", fontSize = 13.sp, color = EmberColors.Muted)
                }
            }
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(stages.map { it.name }.filter { it.isNotBlank() }) { st ->
                    val on = st == alwaysStage
                    Text(
                        st, fontSize = 13.sp, color = if (on) EmberColors.Bg else EmberColors.Text,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) EmberColors.Text else EmberColors.Field)
                            .clickable(enabled = !fillingAlways) {
                                // Keep what's in the box for the stage she's leaving.
                                alwaysStage?.let { old -> if (always.isNotBlank()) alwaysByStage = alwaysByStage + (old to always) }
                                alwaysStage = st
                                val cached = alwaysByStage[st]
                                if (cached != null) always = cached
                                else if (personality.isNotBlank() || members.any { it.about.isNotBlank() }) {
                                    fillingAlways = true
                                    val snapshot = current()
                                    app.ember.work.Generation.launchQuiet(kotlin.coroutines.EmptyCoroutineContext) {
                                        val got = app.ember.ai.AlwaysFill.generate(snapshot, st)
                                        if (got != null) { always = got; alwaysByStage = alwaysByStage + (st to got) }
                                        fillingAlways = false
                                    }
                                }
                            }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            if (editingStages) {
                var rows by remember { mutableStateOf(stages.ifEmpty { listOf(app.ember.data.Stage("")) }) }
                AlertDialog(
                    onDismissRequest = { editingStages = false },
                    title = { Text("Stages") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("In order. A new chat starts at the first one.", fontSize = 12.sp, color = EmberColors.Muted)
                            var remaking by remember { mutableStateOf(false) }
                            OutlinedButton(
                                enabled = !remaking && (personality.isNotBlank() || members.any { it.about.isNotBlank() }),
                                onClick = {
                                    remaking = true
                                    val snapshot = current()
                                    app.ember.work.Generation.launchQuiet(kotlin.coroutines.EmptyCoroutineContext) {
                                        val got = app.ember.ai.AlwaysFill.makeStages(snapshot)
                                        if (got.isNotEmpty()) rows = got
                                        remaking = false
                                    }
                                },
                                shape = RoundedCornerShape(20.dp),
                            ) { Text(if (remaking) "Writing new stages…" else "Remake them from the sheet", color = EmberColors.Text) }
                            Text("Replaces the list below. Nothing changes until you tap Save.", fontSize = 12.sp, color = EmberColors.Dim)
                            rows.forEachIndexed { i, st ->
                                Column(Modifier.fillMaxWidth().background(EmberColors.Field, RoundedCornerShape(12.dp)).padding(8.dp)) {
                                    androidx.compose.material3.OutlinedTextField(st.name, { v -> rows = rows.toMutableList().also { it[i] = st.copy(name = v) } },
                                        label = { Text("Stage ${i + 1}") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    androidx.compose.material3.OutlinedTextField(st.meaning, { v -> rows = rows.toMutableList().also { it[i] = st.copy(meaning = v) } },
                                        label = { Text("How he is with her here") }, maxLines = 4, modifier = Modifier.fillMaxWidth())
                                    Row {
                                        TextButton(enabled = i > 0, onClick = { rows = rows.toMutableList().also { val t = it[i]; it[i] = it[i - 1]; it[i - 1] = t } }) { Text("Up") }
                                        TextButton(enabled = i < rows.lastIndex, onClick = { rows = rows.toMutableList().also { val t = it[i]; it[i] = it[i + 1]; it[i + 1] = t } }) { Text("Down") }
                                        Spacer(Modifier.weight(1f))
                                        TextButton(onClick = { rows = rows.filterIndexed { j, _ -> j != i } }) { Text("Remove", color = EmberColors.RedSoft) }
                                    }
                                }
                            }
                            TextButton(onClick = { rows = rows + app.ember.data.Stage("") }) { Text("+ Add a stage") }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val clean = rows.map { app.ember.data.Stage(it.name.trim(), it.meaning.trim()) }.filter { it.name.isNotBlank() }
                            // A renamed or removed stage loses its saved box; the rest are kept.
                            alwaysByStage = alwaysByStage.filterKeys { k -> clean.any { it.name == k } }
                            stages = clean; editingStages = false
                            // If the stage she was on is gone, move to the first stage and write its box.
                            if (alwaysStage != null && clean.none { it.name == alwaysStage }) {
                                val first = clean.firstOrNull()?.name
                                alwaysStage = first
                                val cached = first?.let { alwaysByStage[it] }
                                if (cached != null) always = cached
                                else if (first != null && (personality.isNotBlank() || members.any { it.about.isNotBlank() })) {
                                    fillingAlways = true
                                    val snapshot = current()
                                    app.ember.work.Generation.launchQuiet(kotlin.coroutines.EmptyCoroutineContext) {
                                        val got = app.ember.ai.AlwaysFill.generate(snapshot, first)
                                        if (got != null) { always = got; alwaysByStage = alwaysByStage + (first to got) }
                                        fillingAlways = false
                                    }
                                }
                            }
                        }) { Text("Save") }
                    },
                    dismissButton = { TextButton(onClick = { editingStages = false }) { Text("Cancel") } },
                    containerColor = EmberColors.Surface,
                )
            }
            EmberField(if (alwaysStage != null) "Always · $alwaysStage" else "Always", always, { always = it },
                placeholder = if (groupOn) "What they do in every reply, e.g. Jace calls her sweetheart and never lets go of her hand"
                    else "What he does in every reply, e.g. clingy, always touching and kissing her, pet names: my sweet baby, my gorgeous thing",
                minLines = 2, maxLines = 5)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Written from his sheet for the stage you pick. A new chat starts at his first stage. Refill rewrites it for this stage.",
                    fontSize = 12.sp, color = EmberColors.Dim, modifier = Modifier.weight(1f))
                TextButton(
                    enabled = !fillingAlways && (personality.isNotBlank() || members.any { it.about.isNotBlank() }),
                    onClick = {
                        fillingAlways = true
                        val snapshot = current()
                        app.ember.work.Generation.launchQuiet(kotlin.coroutines.EmptyCoroutineContext) {
                            val st = alwaysStage ?: stages.firstOrNull()?.name ?: "Strangers"
                            val got = app.ember.ai.AlwaysFill.generate(snapshot, st)
                            if (got != null) { always = got; alwaysStage = st; alwaysByStage = alwaysByStage + (st to got) }
                            fillingAlways = false
                        }
                    },
                ) { Text(if (fillingAlways) "Filling…" else "Refill", fontSize = 13.sp) }
            }
            TextButton(onClick = { notesOpen = true }, enabled = !fillingAlways) {
                val hasNotes = alwaysSharedNotes.isNotBlank() || alwaysNotes[alwaysStage ?: stages.firstOrNull()?.name ?: "Strangers"].orEmpty().isNotBlank()
                Text(if (hasNotes) "Rewrite with notes… (notes saved)" else "Rewrite with notes…", fontSize = 13.sp, color = EmberColors.RedSoft)
            }
            if (notesOpen) {
                val st = alwaysStage ?: stages.firstOrNull()?.name ?: "Strangers"
                var stageNote by remember { mutableStateOf(alwaysNotes[st].orEmpty()) }
                var sharedNote by remember { mutableStateOf(alwaysSharedNotes) }
                AlertDialog(
                    onDismissRequest = { notesOpen = false },
                    title = { Text("Rewrite · $st") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            EmberField("Notes for $st", stageNote, { stageNote = it },
                                placeholder = "e.g. praise from her sparks his interest right away; he's curious, not dismissive", minLines = 3, maxLines = 8)
                            EmberField("Notes for every stage", sharedNote, { sharedNote = it },
                                placeholder = "e.g. his kink and what draws him to a partner", minLines = 2, maxLines = 6)
                            Text("Both are kept and used every time this box is rewritten.", fontSize = 12.sp, color = EmberColors.Muted)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            alwaysNotes = alwaysNotes + (st to stageNote.trim())
                            alwaysSharedNotes = sharedNote.trim()
                            alwaysStage = st
                            notesOpen = false
                            fillingAlways = true
                            val snapshot = current()
                            app.ember.work.Generation.launchQuiet(kotlin.coroutines.EmptyCoroutineContext) {
                                val got = app.ember.ai.AlwaysFill.generate(snapshot, st)
                                if (got != null) { always = got; alwaysByStage = alwaysByStage + (st to got) }
                                fillingAlways = false
                            }
                        }) { Text("Rewrite") }
                    },
                    dismissButton = { TextButton(onClick = { notesOpen = false }) { Text("Cancel") } },
                    containerColor = EmberColors.Surface,
                )
            }
            if (groupOn) {
                members.forEachIndexed { i, m ->
                    Column(
                        Modifier.fillMaxWidth().border(1.dp, EmberColors.Line, RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Character ${i + 1}", fontSize = 13.sp, color = EmberColors.RedSoft, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (members.size > 1) TextButton(onClick = { members = members.filterIndexed { j, _ -> j != i } }) {
                                Text("Remove", color = EmberColors.Muted, fontSize = 13.sp)
                            }
                        }
                        EmberField("Name", m.name, { v -> members = members.toMutableList().also { it[i] = m.copy(name = v) } },
                            placeholder = "e.g. Jace", singleLine = true)
                        val who = m.name.ifBlank { "Character ${i + 1}" }
                        fun update(f: (app.ember.data.Member) -> app.ember.data.Member) { members = members.map { if (it.id == m.id) f(it) else it } }
                        EmberField(
                            "Personality", m.about, { v -> update { it.copy(about = v) } },
                            placeholder = "Their temperament, how they talk, what they want from you, in love, romance, intimacy and kinks.",
                            minLines = 4, maxLines = 8,
                            onImprove = { improving = Triple("$who's Personality", m.about) { v: String -> update { it.copy(about = v) } } },
                        )
                        EmberField(
                            "Background", m.background, { v -> update { it.copy(background = v) } },
                            placeholder = "Their looks, work, home, childhood, past, likes and dislikes, secrets, who they are to the others.",
                            minLines = 4, maxLines = 8,
                            onImprove = { improving = Triple("$who's Background", m.background) { v: String -> update { it.copy(background = v) } } },
                        )
                        if (m.about.isNotBlank() || m.background.isNotBlank()) {
                            OutlinedButton(onClick = { sortingMember = m.id }, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                                Text("✦ Sort and complete $who", color = EmberColors.TextSoft, fontSize = 13.5.sp)
                            }
                        }
                    }
                }
                TextButton(
                    onClick = { members = members + app.ember.data.Member() },
                    modifier = Modifier.border(1.dp, EmberColors.Outline, RoundedCornerShape(20.dp)),
                ) { Text("+ Add a character", color = EmberColors.TextSoft) }
            }
            if (!groupOn && (personality.isNotBlank() || background.isNotBlank())) {
                OutlinedButton(onClick = { sorting = true }, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("✦ Sort and complete Personality and Background", color = EmberColors.TextSoft, fontSize = 13.5.sp)
                }
            }
            EmberField(if (groupOn) "How they are together" else "Personality", personality, { personality = it },
                placeholder = if (groupOn) "Optional. The dynamic between them: who leads, rivalries, how they share, how they are with you as a group."
                else "Temperament, how they talk, what they want, what they hide, habits.",
                minLines = if (groupOn) 3 else 5, maxLines = 8,
                onImprove = { improving = Triple(if (groupOn) "How they are together" else "Personality", personality) { v: String -> personality = v } })
            EmberField(if (groupOn) "Their world and background" else "Background", background, { background = it },
                placeholder = if (groupOn) "What ties them together, where they live, their history, how they know you, the setup. Paste as much as you like."
                else "Appearance, history, world, relationships, the setup between them and your character. Paste as much as you like.",
                minLines = 7, maxLines = 9,
                trailingInfo = "${wordCount(background)} words",
                onImprove = { improving = Triple(if (groupOn) "Their world and background" else "Background", background) { v: String -> background = v } })
            openings.forEachIndexed { i, text ->
                EmberField(
                    if (i == 0) "Opening message" else "Alternate opening $i", text,
                    { v -> openings = openings.toMutableList().also { it[i] = v } },
                    placeholder = "Write the opening scene like a novel: third person, \"quotes\" for dialogue, actions as full sentences.",
                    minLines = 5, maxLines = 8,
                    onImprove = { improving = Triple(if (i == 0) "Opening message" else "Alternate opening $i", text) { v: String ->
                        openings = openings.toMutableList().also { if (i < it.size) it[i] = v }
                    } },
                )
                if (i > 0) {
                    TextButton(onClick = { openings = openings.toMutableList().also { it.removeAt(i) } }) {
                        Text("Remove alternate opening $i", color = EmberColors.RedSoft)
                    }
                }
            }
            TextButton(
                onClick = { openings = openings + "" },
                modifier = Modifier.border(1.dp, EmberColors.Outline, RoundedCornerShape(20.dp)),
            ) { Text("+ Add alternate opening", color = EmberColors.TextSoft) }
            EmberField("Example dialogue", example, { example = it },
                placeholder = "Optional. A few lines in their voice so the model copies the style.", minLines = 3, maxLines = 6,
                onImprove = { improving = Triple("Example dialogue", example) { v: String -> example = v } })
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tags", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${tags.size} · no limit", fontSize = 12.sp, color = EmberColors.Dim)
                }
                Spacer(Modifier.height(8.dp))
                if (tags.isNotEmpty()) {
                    TagSummary(tags)
                    Spacer(Modifier.height(10.dp))
                }
                TextButton(
                    onClick = { pickTags = true },
                    modifier = Modifier.border(1.dp, EmberColors.Outline, RoundedCornerShape(20.dp)),
                ) { Text(if (tags.isEmpty()) "+ Add tags" else "Edit tags", color = EmberColors.TextSoft) }
            }

            Column {
                SectionLabel("Defaults for new chats")
                Column(Modifier.fillMaxWidth().background(EmberColors.Surface, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp)) {
                    SettingRow("Your persona", Store.persona(personaId)?.name ?: "Your default") { pickPersona = true }
                    ToggleRow("Use backup model", useBackup, sub = if (Store.backupReady) Store.settings.backupModel else "Set up a backup model in Settings", divider = false) { useBackup = it }
                }
            }
            EmberField("Default reply length (words, 0 = Auto)", replyWords, { replyWords = it.filter(Char::isDigit).take(4) },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Text(
                "Tip: write {{char}} for the character's name and {{user}} for yours.",
                color = EmberColors.Dim, fontSize = 13.sp,
            )
            error?.let { Text(it, color = EmberColors.RedSoft) }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (pickTags) {
        TagPickerSheet(
            title = "Tags for ${name.ifBlank { "this character" }}", initial = tags,
            onDone = { tags = it; pickTags = false }, onDismiss = { pickTags = false },
        )
    }

    if (pickPersona) {
        PickerDialog(
            title = "Default persona for ${name.ifBlank { "this character" }}",
            items = Store.personas, label = { it.name }, sub = { it.description.take(80) },
            isSelected = { it.id == personaId },
            noneLabel = "Your default persona", noneSelected = personaId == null,
            onPick = { p -> personaId = p?.id; pickPersona = false },
            onDismiss = { pickPersona = false },
        )
    }
}

@Composable
private fun ImageSlot(
    label: String,
    path: String?,
    required: Boolean,
    hint: String,
    modifier: Modifier = Modifier,
    onPick: () -> Unit,
) {
    Column(modifier) {
        Text(
            if (required) "$label *" else label,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = EmberColors.Text,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(14.dp))
                .background(EmberColors.Surface)
                .border(1.5.dp, EmberColors.Outline, RoundedCornerShape(14.dp))
                .clickable(onClick = onPick),
            contentAlignment = Alignment.Center,
        ) {
            if (path != null) {
                AsyncImage(
                    model = File(path), contentDescription = label,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.AddPhotoAlternate, null, tint = EmberColors.Muted)
                    Spacer(Modifier.height(8.dp))
                    Text(hint, color = EmberColors.Muted, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}
