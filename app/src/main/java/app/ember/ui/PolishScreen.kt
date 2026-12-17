package app.ember.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ember.ai.Ai
import app.ember.ai.ChatMsg
import kotlinx.coroutines.launch

/** "Polish my writing": paste a reply she wrote (e.g. for roleplay with real people) and get it back elevated, in her own voice. */
object PolishState {
    var input by mutableStateOf("")
    var notes by mutableStateOf("")
    var result by mutableStateOf("")
}

private fun polishPrompt(text: String, notes: String) = listOf(
    ChatMsg(
        "system",
        "You are a skilled writing partner elevating the user's own writing: her replies in a roleplay she writes with other real people. " +
            "Rewrite her passage freely into richer, more polished, more advanced writing that still sounds like her.\n" +
            "HER NOTES COME FIRST. Whatever her notes ask for (adding things, new lines, a different tone, more or less of something, a length) you do, " +
            "and her notes outrank every other instruction here. If her notes include a sample of writing to follow, blend her voice towards that sample: " +
            "pick up its sentence length and rhythm, tone, vocabulary, pacing and the balance of dialogue, description and inner thought, " +
            "while keeping her content and something of her own voice. The rewrite must read clearly differently from her draft in the ways her notes ask.\n" +
            "By default: keep her plot beats, the order things happen in, her point of view, tense and person (first or third), the names she uses, " +
            "what her dialogue says (you may sharpen its wording) and her formatting habits (quotes for speech, asterisks, italics for thoughts). " +
            "You are free to add: sensory detail, body language, inner thoughts and feelings, atmosphere, small actions and extra lines of narration, " +
            "and to restructure sentences and paragraphs, whenever it makes the writing better. " +
            "Unless her notes ask for it, don't decide anything big for the story and don't write actions or words for anyone else's characters. " +
            "Length: whatever the writing needs; it can be longer than hers. " +
            "Output only the rewritten passage: no title, notes, explanation or quotation marks around it.",
    ),
    ChatMsg(
        "user",
        (if (notes.isNotBlank()) "My notes (follow these first; any sample of writing in them is the style to blend towards):\n${notes.trim()}\n\n" else "") +
            "My passage:\n\n${text.trim()}",
    ),
)

@Composable
fun PolishScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var copied by rememberSaveable { mutableStateOf(false) }

    fun improve() {
        if (PolishState.input.isBlank() || busy) return
        busy = true; error = null; copied = false
        scope.launch {
            try {
                PolishState.result = Ai.complete(polishPrompt(PolishState.input, PolishState.notes), null, 0.9).trim()
            } catch (e: Exception) {
                error = e.message ?: "Something went wrong. Try again."
            } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize().background(EmberColors.Bg)) {
        EmberTopBar("Polish my writing", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Paste a reply you wrote and get it back elevated, in your voice. Use the notes to ask for anything: things to add, a tone, a length, or a sample of writing to match.",
                fontSize = 13.sp, color = EmberColors.Muted)
            EmberField("Your writing", PolishState.input, { PolishState.input = it },
                placeholder = "Paste your reply here", minLines = 6, maxLines = 14)
            EmberField("Notes (optional)", PolishState.notes, { PolishState.notes = it },
                placeholder = "e.g. add his reaction to the letter, more tension, match this style: (paste a sample)", minLines = 2, maxLines = 10)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { improve() }, enabled = PolishState.input.isNotBlank() && !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = EmberColors.Red),
                ) { Text(if (PolishState.result.isBlank()) "Improve" else "Improve again") }
                if (PolishState.input.isNotBlank() || PolishState.result.isNotBlank())
                    TextButton(onClick = { PolishState.input = ""; PolishState.notes = ""; PolishState.result = ""; error = null }) {
                        Text("Clear", color = EmberColors.TextSoft)
                    }
            }
            if (busy) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.padding(2.dp))
                Text("Polishing…", color = EmberColors.Muted)
            }
            error?.let { Text(it, color = EmberColors.RedSoft, fontSize = 13.sp) }
            if (PolishState.result.isNotBlank() && !busy) {
                Column(
                    Modifier.fillMaxWidth().background(EmberColors.Surface, RoundedCornerShape(16.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Polished", fontSize = 13.sp, color = EmberColors.Muted)
                    SelectionContainer { Text(formatStory(PolishState.result), fontSize = 15.sp, lineHeight = 22.sp) }
                    Row {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(PolishState.result)); copied = true }) {
                            Text(if (copied) "✓ Copied" else "Copy", color = EmberColors.RedSoft)
                        }
                        TextButton(onClick = { improve() }) { Text("Try again", color = EmberColors.TextSoft) }
                        TextButton(onClick = { PolishState.input = PolishState.result; PolishState.result = "" }) {
                            Text("Polish this further", color = EmberColors.TextSoft)
                        }
                    }
                }
            }
        }
    }
}
