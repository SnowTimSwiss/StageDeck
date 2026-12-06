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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.stagedeck.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.FaderScale
import app.stagedeck.core.ucnet.MixerState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
internal fun ChannelType.title(): String = stringResource(when (this) {
    ChannelType.LINE -> R.string.ct_line; ChannelType.RETURN -> R.string.ct_return; ChannelType.FXRETURN -> R.string.ct_fxreturn
    ChannelType.AUX -> R.string.ct_aux; ChannelType.FX -> R.string.ct_fx; ChannelType.SUB -> R.string.ct_sub
    ChannelType.MAIN -> R.string.ct_main; ChannelType.DCA -> R.string.ct_dca
})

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
                    Text(if (isNew) stringResource(R.string.btn_new) else stringResource(R.string.btn_edit), style = MaterialTheme.typography.headlineSmall)
                    OutlinedTextField(draft.label, { draft = draft.copy(label = it) }, label = { Text(stringResource(R.string.label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.color))
                        Palette.forEach { c ->
                            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(c.toInt()))
                                .border(if (draft.color == c) 3.dp else 0.dp, Color.White, CircleShape).clickable { draft = draft.copy(color = c) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.width))
                        (1..maxSpan).forEach { n -> FilterChip(draft.span.coerceAtMost(maxSpan) == n, { draft = draft.copy(span = n) }, label = { Text("$n") }) }
                    }
                    HorizontalDivider()

                    Text(if (draft.holdToFire) stringResource(R.string.actions_hold) else stringResource(R.string.actions_tap), style = MaterialTheme.typography.titleMedium)
                    ActionList(draft.actions, mixer, decks, onFaderAdded = { if (draft.span < 2 && maxSpan >= 2) draft = draft.copy(span = 2) }) { draft = draft.copy(actions = it) }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(draft.holdToFire, { draft = draft.copy(holdToFire = it) })
                        Column {
                            Text(stringResource(R.string.hold_only))
                            Text(stringResource(R.string.hold_only_hint), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }

                    if (!draft.holdToFire) {
                        HorizontalDivider()
                        Text(stringResource(R.string.long_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.long_hint), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        ActionList(draft.longActions, mixer, decks) { draft = draft.copy(longActions = it) }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!isNew) TextButton(onDelete) { Text(stringResource(R.string.btn_delete), color = MaterialTheme.colorScheme.error) }
                    if (!isNew) TextButton({ onDuplicate(draft) }) { Text(stringResource(R.string.duplicate)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onDismiss) { Text(stringResource(R.string.cancel)) }
                    Button({ onSave(draft) }, enabled = draft.label.isNotBlank()) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
private fun ActionList(actions: List<DeckAction>, mixer: StateFlow<MixerState>, decks: List<Deck>, onFaderAdded: () -> Unit = {}, onChange: (List<DeckAction>) -> Unit) {
    fun set(i: Int, a: DeckAction) = onChange(actions.toMutableList().also { it[i] = a })
    var capturing by remember { mutableStateOf(false) }
    if (capturing) CaptureLevelsDialog(mixer.value, onDismiss = { capturing = false }) { added -> onChange(actions + added); capturing = false }

    actions.forEachIndexed { i, a ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (a) { is MuteAction -> stringResource(R.string.act_mute); is LevelAction -> stringResource(R.string.act_level); is StepAction -> stringResource(R.string.act_step); is SceneAction -> stringResource(R.string.act_scene); is FaderAction -> stringResource(R.string.act_fader); is PageAction -> stringResource(R.string.act_page); is WaitAction -> stringResource(R.string.act_wait) },
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                    )
                    TextButton({ onChange(actions.filterIndexed { j, _ -> j != i }) }) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
                }
                when (a) {
                    is MuteAction -> MuteActionEditor(a, mixer) { set(i, it) }
                    is LevelAction -> LevelActionEditor(a, mixer) { set(i, it) }
                    is StepAction -> StepActionEditor(a, mixer.value) { set(i, it) }
                    is SceneAction -> SceneActionEditor(a) { set(i, it) }
                    is FaderAction -> {
                        ChannelRef(a.channelType, a.number, mixer.value) { t, n -> set(i, a.copy(channelType = t, number = n)) }
                        Text(stringResource(R.string.fader_hint), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    is PageAction -> PageActionEditor(a, decks) { set(i, it) }
                    is WaitAction -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(500 to "0.5 s", 1000 to "1 s", 2000 to "2 s", 3000 to "3 s", 5000 to "5 s", 10000 to "10 s").forEach { (ms, t) ->
                                FilterChip(a.ms == ms, { set(i, a.copy(ms = ms)) }, label = { Text(t) })
                            }
                        }
                        Text(stringResource(R.string.wait_hint), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton({ onChange(actions + MuteAction(listOf(ChannelSet(ChannelType.LINE, "1")))) }) { Text(stringResource(R.string.add_mute)) }
        OutlinedButton({ onChange(actions + LevelAction(ChannelType.LINE, 1, FaderScale.positionAt(0.0))) }) { Text(stringResource(R.string.add_level)) }
        OutlinedButton({ onChange(actions + StepAction(ChannelType.MAIN, 1, 1f)) }) { Text(stringResource(R.string.add_step)) }
        OutlinedButton({ onChange(actions + SceneAction("", "")) }) { Text(stringResource(R.string.add_scene)) }
        OutlinedButton({ onChange(actions + FaderAction(ChannelType.LINE, 1)); onFaderAdded() }) { Text(stringResource(R.string.add_fader)) }
        OutlinedButton({ onChange(actions + WaitAction(1000)) }) { Text(stringResource(R.string.add_wait)) }
        OutlinedButton({ capturing = true }) { Text(stringResource(R.string.capture_btn)) }
        if (decks.isNotEmpty()) OutlinedButton({ onChange(actions + PageAction(decks.first().id)) }) { Text(stringResource(R.string.add_page_action)) }
    }
}

@Composable
private fun MuteActionEditor(a: MuteAction, mixer: StateFlow<MixerState>, onChange: (MuteAction) -> Unit) {
    val names = mixer.value // names don't change while editing; no need to observe
    var picking by remember { mutableStateOf<Int?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(MuteMode.TOGGLE to stringResource(R.string.mode_toggle), MuteMode.MUTE to stringResource(R.string.mode_mute), MuteMode.UNMUTE to stringResource(R.string.mode_unmute)).forEach { (m, t) ->
            FilterChip(a.mode == m, { onChange(a.copy(mode = m)) }, label = { Text(t) })
        }
    }
    a.targets.forEachIndexed { i, t ->
        fun set(n: ChannelSet) = onChange(a.copy(targets = a.targets.toMutableList().also { it[i] = n }))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            TypeDropdown(t.type) { set(t.copy(type = it)) }
            Column(Modifier.weight(1f)) {
                OutlinedTextField(t.spec, { set(t.copy(spec = it)) }, label = { Text(stringResource(R.string.numbers_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = t.numbers().isEmpty())
                Text(preview(t, names), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            OutlinedButton({ picking = i }, Modifier.height(56.dp)) { Text(stringResource(R.string.choose)) }
            if (a.targets.size > 1) TextButton({ onChange(a.copy(targets = a.targets.filterIndexed { j, _ -> j != i })) }) { Text("✕") }
        }
    }
    TextButton({ onChange(a.copy(targets = a.targets + ChannelSet(ChannelType.LINE, ""))) }) { Text(stringResource(R.string.more_channels)) }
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
        title = { Text(stringResource(if (multi) R.string.picker_title else R.string.picker_title_one, type.title())) },
        text = {
            Column {
                if (multi) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ sel = (1..count).toSet() }) { Text(stringResource(R.string.all)) }
                    TextButton({ sel = emptySet() }) { Text(stringResource(R.string.none)) }
                }
                FlowRow(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 360.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    (1..count).forEach { n ->
                        val name = mixer.nameOf(type.path, n)
                        FilterChip(n in sel, { sel = if (multi) (if (n in sel) sel - n else sel + n) else setOf(n) }, label = { Text(if (name.isNullOrBlank()) "$n" else "$n $name") })
                    }
                }
            }
        },
        confirmButton = { TextButton({ onOk(sel) }, enabled = sel.isNotEmpty()) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PageActionEditor(a: PageAction, decks: List<Deck>, onChange: (PageAction) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        decks.forEach { d -> FilterChip(a.deckId == d.id, { onChange(a.copy(deckId = d.id)) }, label = { Text(d.name) }) }
    }
}

@Composable
private fun preview(t: ChannelSet, mixer: MixerState): String {
    val nums = t.numbers()
    if (nums.isEmpty()) return stringResource(R.string.no_valid_numbers)
    val max = mixer.counts[t.type.path]
    val shown = nums.take(8).joinToString(", ") { n -> mixer.nameOf(t.type.path, n)?.let { "$n $it" } ?: "$n" }
    val more = if (nums.size > 8) " … (+${nums.size - 8})" else ""
    val warn = if (max != null && nums.any { it > max }) stringResource(R.string.preview_warn, max) else ""
    return stringResource(R.string.preview_fmt, nums.size, shown + more, warn)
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
            label = { Text(stringResource(R.string.nr)) }, singleLine = true, modifier = Modifier.width(100.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = text.toIntOrNull() == null,
        )
        OutlinedButton({ picking = true }, Modifier.height(56.dp)) { Text(stringResource(R.string.choose)) }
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
        Button({ current?.let { onChange(a.copy(level = it)) } }, enabled = current != null) { Text(stringResource(R.string.take_console)) }
        Text(current?.let { stringResource(R.string.console_now_fmt, FaderScale.label(it)) } ?: stringResource(R.string.console_unknown), color = Color.Gray, style = MaterialTheme.typography.bodySmall)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.fade))
        listOf(0 to stringResource(R.string.instant), 1000 to "1 s", 3000 to "3 s", 10000 to "10 s").forEach { (ms, t) ->
            FilterChip(a.fadeMs == ms, { onChange(a.copy(fadeMs = ms)) }, label = { Text(t) })
        }
    }
}

@Composable
private fun StepActionEditor(a: StepAction, mixer: MixerState, onChange: (StepAction) -> Unit) {
    ChannelRef(a.channelType, a.number, mixer) { t, n -> onChange(a.copy(channelType = t, number = n)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.step))
        listOf(-6f, -3f, -1f, 1f, 3f, 6f).forEach { d ->
            FilterChip(a.db == d, { onChange(a.copy(db = d)) }, label = { Text((if (d > 0) "+" else "−") + Math.abs(d).toInt() + " dB") })
        }
    }
    Text(stringResource(R.string.step_hint), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
}

@Composable
private fun TypeDropdown(value: ChannelType, onChange: (ChannelType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, Modifier.height(56.dp)) { Text(value.title() + " ▾") }
        DropdownMenu(open, { open = false }) {
            ChannelType.entries.forEach { ct -> DropdownMenuItem({ Text(ct.title()) }, { onChange(ct); open = false }) }
        }
    }
}

@Composable
private fun SceneActionEditor(a: SceneAction, onChange: (SceneAction) -> Unit) {
    OutlinedTextField(a.project, { onChange(a.copy(project = it)) }, label = { Text(stringResource(R.string.project_file)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(a.scene, { onChange(a.copy(scene = it)) }, label = { Text(stringResource(R.string.scene_file)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

/** Records the console's current levels of the chosen channels as ready-made "set level" actions (a one-tap "look"). */
@Composable
private fun CaptureLevelsDialog(mixer: MixerState, onDismiss: () -> Unit, onAdd: (List<LevelAction>) -> Unit) {
    var type by remember { mutableStateOf(ChannelType.LINE) }
    var sel by remember { mutableStateOf(emptySet<Int>()) }
    val count = mixer.counts[type.path] ?: 32
    val known = (1..count).filter { mixer.faderOf("${type.path}/ch$it") != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.capture_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.capture_hint), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TypeDropdown(type) { type = it; sel = emptySet() }
                    TextButton({ sel = known.toSet() }) { Text(stringResource(R.string.all)) }
                    TextButton({ sel = emptySet() }) { Text(stringResource(R.string.none)) }
                }
                if (known.isEmpty()) Text(stringResource(R.string.console_unknown), color = Color.Gray)
                FlowRow(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 320.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    known.forEach { n ->
                        val name = mixer.nameOf(type.path, n)
                        FilterChip(n in sel, { sel = if (n in sel) sel - n else sel + n }, label = { Text(if (name.isNullOrBlank()) "$n" else "$n $name") })
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ onAdd(sel.sorted().map { LevelAction(type, it, mixer.faderOf("${type.path}/ch$it")!!) }) }, enabled = sel.isNotEmpty()) { Text(stringResource(R.string.capture_add)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
