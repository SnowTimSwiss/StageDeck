package app.stagedeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.MixerState

private val Palette = listOf(0xFF1565C0, 0xFF2E7D32, 0xFFC62828, 0xFFEF6C00, 0xFF6A1B9A, 0xFF00838F, 0xFFAD1457, 0xFF546E7A)
    .map { it and 0xFFFFFFFF }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ButtonEditor(
    initial: DeckButton, isNew: Boolean, mixer: MixerState,
    onSave: (DeckButton) -> Unit, onDelete: () -> Unit, onMove: (Int) -> Unit, onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    fun setAction(i: Int, a: DeckAction) { draft = draft.copy(actions = draft.actions.toMutableList().also { it[i] = a }) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(if (isNew) "Neue Taste" else "Taste bearbeiten", style = MaterialTheme.typography.headlineSmall)
                    OutlinedTextField(draft.label, { draft = draft.copy(label = it) }, label = { Text("Beschriftung") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Farbe")
                        Palette.forEach { c ->
                            val sel = draft.color == c
                            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(c.toInt()))
                                .border(if (sel) 3.dp else 0.dp, Color.White, CircleShape).clickable { draft = draft.copy(color = c) })
                        }
                    }
                    if (!isNew) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Position")
                        OutlinedButton({ onMove(-1) }) { Text("← früher") }
                        OutlinedButton({ onMove(1) }) { Text("später →") }
                    }
                    HorizontalDivider()
                    draft.actions.forEachIndexed { i, a ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (a is MuteAction) "Aktion ${i + 1}: Mute" else "Aktion ${i + 1}: Szene laden", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    TextButton({ draft = draft.copy(actions = draft.actions.filterIndexed { j, _ -> j != i }) }) { Text("Entfernen", color = MaterialTheme.colorScheme.error) }
                                }
                                when (a) {
                                    is MuteAction -> MuteActionEditor(a, mixer) { setAction(i, it) }
                                    is SceneAction -> SceneActionEditor(a) { setAction(i, it) }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton({ draft = draft.copy(actions = draft.actions + MuteAction(listOf(ChannelSet(ChannelType.LINE, "1")))) }) { Text("+ Mute-Aktion") }
                        OutlinedButton({ draft = draft.copy(actions = draft.actions + SceneAction("", "")) }) { Text("+ Szene laden") }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!isNew) TextButton(onDelete) { Text("Taste löschen", color = MaterialTheme.colorScheme.error) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onDismiss) { Text("Abbrechen") }
                    Button({ onSave(draft) }, enabled = draft.label.isNotBlank()) { Text("Speichern") }
                }
            }
        }
    }
}

@Composable
private fun MuteActionEditor(a: MuteAction, mixer: MixerState, onChange: (MuteAction) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(MuteMode.TOGGLE to "Umschalten", MuteMode.MUTE to "Immer muten", MuteMode.UNMUTE to "Immer unmuten").forEach { (m, t) ->
            FilterChip(a.mode == m, { onChange(a.copy(mode = m)) }, label = { Text(t) })
        }
    }
    a.targets.forEachIndexed { i, t ->
        fun set(n: ChannelSet) = onChange(a.copy(targets = a.targets.toMutableList().also { it[i] = n }))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            TypeDropdown(t.type) { set(t.copy(type = it)) }
            Column(Modifier.weight(1f)) {
                OutlinedTextField(t.spec, { set(t.copy(spec = it)) }, label = { Text("Nummern, z. B. 5, 15, 20-25") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = t.numbers().isEmpty())
                Text(preview(t, mixer), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            if (a.targets.size > 1) TextButton({ onChange(a.copy(targets = a.targets.filterIndexed { j, _ -> j != i })) }) { Text("✕") }
        }
    }
    TextButton({ onChange(a.copy(targets = a.targets + ChannelSet(ChannelType.LINE, ""))) }) { Text("+ weitere Kanäle / DCAs") }
}

private fun preview(t: ChannelSet, mixer: MixerState): String {
    val nums = t.numbers()
    if (nums.isEmpty()) return "Keine gültigen Nummern"
    val max = mixer.counts[t.type.path]
    val shown = nums.take(8).joinToString(", ") { n -> mixer.nameOf(t.type.path, n)?.let { "$n $it" } ?: "$n" }
    val more = if (nums.size > 8) " … (+${nums.size - 8})" else ""
    val warn = if (max != null && nums.any { it > max }) "  ⚠ Pult hat nur $max" else ""
    return "${nums.size}×: $shown$more$warn"
}

@Composable
private fun TypeDropdown(value: ChannelType, onChange: (ChannelType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, Modifier.height(56.dp)) { Text(value.label + " ▾") }
        DropdownMenu(open, { open = false }) {
            ChannelType.entries.forEach { ct -> DropdownMenuItem({ Text(ct.label) }, { onChange(ct); open = false }) }
        }
    }
}

@Composable
private fun SceneActionEditor(a: SceneAction, onChange: (SceneAction) -> Unit) {
    OutlinedTextField(a.project, { onChange(a.copy(project = it)) }, label = { Text("Projekt-Datei, z. B. 01.Show.proj") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(a.scene, { onChange(a.copy(scene = it)) }, label = { Text("Szenen-Datei, z. B. 02.Akt1.scn") }, singleLine = true, modifier = Modifier.fillMaxWidth())
}
