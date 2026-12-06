@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.stagedeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.FaderScale
import app.stagedeck.core.ucnet.MixerState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Palette = listOf(0xFF1565C0, 0xFF2E7D32, 0xFFC62828, 0xFFEF6C00, 0xFF6A1B9A, 0xFF00838F, 0xFFAD1457, 0xFF546E7A)

@Composable
fun ButtonEditor(
    initial: DeckButton, isNew: Boolean, mixer: StateFlow<MixerState>, maxSpan: Int,
    onSave: (DeckButton) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
    onDuplicate: (DeckButton) -> Unit = {}, decks: List<Deck> = emptyList(),
) {
    var draft by remember { mutableStateOf(initial) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(if (isNew) "Neue Taste" else "Taste bearbeiten", style = MaterialTheme.typography.headlineSmall)
                    OutlinedTextField(draft.label, { draft = draft.copy(label = it) }, label = { Text("Beschriftung") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Farbe")
                        Palette.forEach { c ->
                            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(c.toInt()))
                                .border(if (draft.color == c) 3.dp else 0.dp, Color.White, CircleShape).clickable { draft = draft.copy(color = c) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Breite")
                        (1..maxSpan).forEach { n -> FilterChip(draft.span.coerceAtMost(maxSpan) == n, { draft = draft.copy(span = n) }, label = { Text("$n") }) }
                    }
                    HorizontalDivider()

                    Text(if (draft.holdToFire) "Aktionen beim Gedrückt-Halten" else "Aktionen beim Antippen", style = MaterialTheme.typography.titleMedium)
                    ActionList(draft.actions, mixer, decks, onFaderAdded = { if (draft.span < 2 && maxSpan >= 2) draft = draft.copy(span = 2) }) { draft = draft.copy(actions = it) }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(draft.holdToFire, { draft = draft.copy(holdToFire = it) })
                        Column {
                            Text("Nur durch Gedrückt-Halten auslösen")
                            Text("Schutz vor versehentlichem Tippen, z. B. für Szenen oder „Alles muten“", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }

                    if (!draft.holdToFire) {
                        HorizontalDivider()
                        Text("Beim langen Drücken (optional)", style = MaterialTheme.typography.titleMedium)
                        Text("Eine zweite Belegung: Antippen macht das Obere, langes Drücken das hier.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        ActionList(draft.longActions, mixer, decks) { draft = draft.copy(longActions = it) }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!isNew) TextButton(onDelete) { Text("Taste löschen", color = MaterialTheme.colorScheme.error) }
                    if (!isNew) TextButton({ onDuplicate(draft) }) { Text("Duplizieren") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onDismiss) { Text("Abbrechen") }
                    Button({ onSave(draft) }, enabled = draft.label.isNotBlank()) { Text("Speichern") }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
private fun ActionList(actions: List<DeckAction>, mixer: StateFlow<MixerState>, decks: List<Deck>, onFaderAdded: () -> Unit = {}, onChange: (List<DeckAction>) -> Unit) {
    fun set(i: Int, a: DeckAction) = onChange(actions.toMutableList().also { it[i] = a })

    actions.forEachIndexed { i, a ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (a) { is MuteAction -> "Mute"; is LevelAction -> "Pegel setzen"; is StepAction -> "Pegel ändern (Schritt)"; is SceneAction -> "Szene laden"; is FaderAction -> "Fader (Ziehen)"; is PageAction -> "Seite wechseln" },
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                    )
                    TextButton({ onChange(actions.filterIndexed { j, _ -> j != i }) }) { Text("Entfernen", color = MaterialTheme.colorScheme.error) }
                }
                when (a) {
                    is MuteAction -> MuteActionEditor(a, mixer) { set(i, it) }
                    is LevelAction -> LevelActionEditor(a, mixer) { set(i, it) }
                    is StepAction -> StepActionEditor(a, mixer.value) { set(i, it) }
                    is SceneAction -> SceneActionEditor(a) { set(i, it) }
                    is FaderAction -> {
                        ChannelRef(a.channelType, a.number, mixer.value) { t, n -> set(i, a.copy(channelType = t, number = n)) }
                        Text("Auf der Taste seitlich ziehen = Fader relativ bewegen (springt nie). Doppeltippen = 0 dB. Am besten mit Breite 2 oder mehr, allein auf der Taste.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    is PageAction -> PageActionEditor(a, decks) { set(i, it) }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton({ onChange(actions + MuteAction(listOf(ChannelSet(ChannelType.LINE, "1")))) }) { Text("+ Mute") }
        OutlinedButton({ onChange(actions + LevelAction(ChannelType.LINE, 1, FaderScale.positionAt(0.0))) }) { Text("+ Pegel setzen") }
        OutlinedButton({ onChange(actions + StepAction(ChannelType.MAIN, 1, 1f)) }) { Text("+ Pegel ±") }
        OutlinedButton({ onChange(actions + SceneAction("", "")) }) { Text("+ Szene laden") }
        OutlinedButton({ onChange(actions + FaderAction(ChannelType.LINE, 1)); onFaderAdded() }) { Text("+ Fader (Ziehen)") }
        if (decks.isNotEmpty()) OutlinedButton({ onChange(actions + PageAction(decks.first().id)) }) { Text("+ Seite wechseln") }
    }
}

@Composable
private fun MuteActionEditor(a: MuteAction, mixer: StateFlow<MixerState>, onChange: (MuteAction) -> Unit) {
    val names = mixer.value // names don't change while editing; no need to observe
    var picking by remember { mutableStateOf<Int?>(null) }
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
                OutlinedTextField(t.spec, { set(t.copy(spec = it)) }, label = { Text("Nummern, z. B. 1,2-5,7") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = t.numbers().isEmpty())
                Text(preview(t, names), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            OutlinedButton({ picking = i }, Modifier.height(56.dp)) { Text("Wählen") }
            if (a.targets.size > 1) TextButton({ onChange(a.copy(targets = a.targets.filterIndexed { j, _ -> j != i })) }) { Text("✕") }
        }
    }
    TextButton({ onChange(a.copy(targets = a.targets + ChannelSet(ChannelType.LINE, ""))) }) { Text("+ weitere Kanäle / DCAs") }
    picking?.let { i ->
        val t = a.targets[i]
        ChannelPicker(t.type, names, multi = true, selected = t.numbers().toSet(), onDismiss = { picking = null }) { sel ->
            onChange(a.copy(targets = a.targets.toMutableList().also { it[i] = t.copy(spec = ChannelSpec.format(sel)) }))
            picking = null
        }
    }
}

/** Pick channels by name instead of typing numbers. */
@Composable
private fun ChannelPicker(type: ChannelType, mixer: MixerState, multi: Boolean, selected: Set<Int>, onDismiss: () -> Unit, onOk: (Set<Int>) -> Unit) {
    var sel by remember { mutableStateOf(selected) }
    val count = mixer.counts[type.path] ?: 32
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(type.label + if (multi) " wählen" else " wählen (einer)") },
        text = {
            Column {
                if (multi) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ sel = (1..count).toSet() }) { Text("Alle") }
                    TextButton({ sel = emptySet() }) { Text("Keine") }
                }
                FlowRow(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 360.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    (1..count).forEach { n ->
                        val name = mixer.nameOf(type.path, n)
                        FilterChip(n in sel, { sel = if (multi) (if (n in sel) sel - n else sel + n) else setOf(n) }, label = { Text(if (name.isNullOrBlank()) "$n" else "$n $name") })
                    }
                }
            }
        },
        confirmButton = { TextButton({ onOk(sel) }, enabled = sel.isNotEmpty()) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun PageActionEditor(a: PageAction, decks: List<Deck>, onChange: (PageAction) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        decks.forEach { d -> FilterChip(a.deckId == d.id, { onChange(a.copy(deckId = d.id)) }, label = { Text(d.name) }) }
    }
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

/** Channel type + number, shared by the level and step editors. */
@Composable
private fun ChannelRef(type: ChannelType, number: Int, mixer: MixerState, onChange: (ChannelType, Int) -> Unit) {
    var text by remember(number) { mutableStateOf(number.toString()) }
    var picking by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        TypeDropdown(type) { onChange(it, number) }
        OutlinedTextField(
            text, { v ->
                text = v.filter { it.isDigit() }.take(3)
                text.toIntOrNull()?.let { onChange(type, it.coerceIn(1, ChannelSpec.MAX)) }
            },
            label = { Text("Nr.") }, singleLine = true, modifier = Modifier.width(100.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = text.toIntOrNull() == null,
        )
        OutlinedButton({ picking = true }, Modifier.height(56.dp)) { Text("Wählen") }
        mixer.nameOf(type.path, number)?.let { Text(it, color = Color.Gray) }
    }
    if (picking) ChannelPicker(type, mixer, multi = false, selected = setOf(number), onDismiss = { picking = false }) { sel ->
        sel.firstOrNull()?.let { onChange(type, it) }; picking = false
    }
}

@Composable
private fun LevelActionEditor(a: LevelAction, mixer: StateFlow<MixerState>, onChange: (LevelAction) -> Unit) {
    val current by remember(a.channelType, a.number) { mixer.map { it.faderOf(a.path()) }.distinctUntilChanged() }
        .collectAsState(mixer.value.faderOf(a.path()))
    ChannelRef(a.channelType, a.number, mixer.value) { t, n -> onChange(a.copy(channelType = t, number = n)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Slider(a.level, { onChange(a.copy(level = it)) }, Modifier.weight(1f))
        Text(FaderScale.label(a.level), Modifier.width(90.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button({ current?.let { onChange(a.copy(level = it)) } }, enabled = current != null) { Text("Pult-Wert übernehmen") }
        Text(current?.let { "Pult jetzt: ${FaderScale.label(it)}" } ?: "Pult-Wert unbekannt (nicht verbunden?)", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Überblenden")
        listOf(0 to "Sofort", 1000 to "1 s", 3000 to "3 s", 10000 to "10 s").forEach { (ms, t) ->
            FilterChip(a.fadeMs == ms, { onChange(a.copy(fadeMs = ms)) }, label = { Text(t) })
        }
    }
}

@Composable
private fun StepActionEditor(a: StepAction, mixer: MixerState, onChange: (StepAction) -> Unit) {
    ChannelRef(a.channelType, a.number, mixer) { t, n -> onChange(a.copy(channelType = t, number = n)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Schritt")
        listOf(-6f, -3f, -1f, 1f, 3f, 6f).forEach { d ->
            FilterChip(a.db == d, { onChange(a.copy(db = d)) }, label = { Text((if (d > 0) "+" else "−") + Math.abs(d).toInt() + " dB") })
        }
    }
    Text("Gedrückt halten wiederholt den Schritt. Die dB-Werte sind ungefähr.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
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
