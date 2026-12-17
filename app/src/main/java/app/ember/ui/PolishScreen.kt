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
        "You are an editor polishing the user's own writing: her replies in a roleplay she writes with other real people. " +
            "Rewrite her passage so it reads as stronger, more polished, more advanced writing, while it stays unmistakably hers.\n" +
            "Keep: her voice and style, her point of view, tense and person (first or third), every action, thought, line of dialogue and plot beat she wrote, in the same order, " +
            "the names she uses, and her formatting habits (quotes for speech, asterisks, italics for thoughts, paragraphing style). Keep her own words wherever they already work.\n" +
            "Elevate: sharper and more specific verbs, richer sensory detail, better rhythm and flow between sentences, deeper inner life where she hints at it, " +
            "smoother transitions, fresher wording in place of clichés, and dialogue that sounds natural.\n" +
            "Never add new events, decisions or dialogue of her own, and never write actions, words or reactions for anyone else's characters beyond what she wrote. " +
            "Keep the length close to hers (up to about half as long again), unless her notes ask otherwise. " +
            "Output only the improved passage: no title, notes, explanation or quotation marks around it.",
    ),
    ChatMsg("user", (if (notes.isNotBlank()) "My notes for this one: ${notes.trim()}\n\n" else "") + "My passage:\n\n${text.trim()}"),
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
                PolishState.result = Ai.complete(polishPrompt(PolishState.input, PolishState.notes), null, 0.8).trim()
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
            Text("Paste a reply you wrote. You'll get it back polished, in your own voice and style, with nothing added that you didn't write.",
                fontSize = 13.sp, color = EmberColors.Muted)
            EmberField("Your writing", PolishState.input, { PolishState.input = it },
                placeholder = "Paste your reply here", minLines = 6, maxLines = 14)
            EmberField("Notes (optional)", PolishState.notes, { PolishState.notes = it },
                placeholder = "e.g. a bit longer, more tension, keep it casual", minLines = 1, maxLines = 3)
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
