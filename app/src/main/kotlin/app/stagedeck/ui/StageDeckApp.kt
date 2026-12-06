@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.stagedeck.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import app.stagedeck.core.ucnet.FaderScale
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import app.stagedeck.R
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.stagedeck.MainViewModel
import app.stagedeck.core.deck.*
import app.stagedeck.core.ucnet.ConnectionStatus

private val Dark = darkColorScheme(
    background = Color(0xFF000000), surface = Color(0xFF121212),
    primary = Color(0xFF4FC3F7), onPrimary = Color.Black,
)

@Composable
fun StageDeckApp(vm: MainViewModel) {
    MaterialTheme(colorScheme = Dark) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val ctx = LocalContext.current
            LaunchedEffect(Unit) { vm.messages.collect { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() } }
            val host by vm.host.collectAsStateWithLifecycle()
            if (host == null) ConnectScreen(vm) else DeckScreen(vm)
        }
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
private fun ConnectScreen(vm: MainViewModel) {
    val found by vm.discovered.collectAsStateWithLifecycle()
    var ip by remember { mutableStateOf(vm.lastHost) }
    Column(
        Modifier.fillMaxSize().padding(48.dp).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text("StageDeck", fontSize = 40.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.tagline), color = Color.Gray)
        Spacer(Modifier.height(32.dp))
        Row(Modifier.widthIn(max = 720.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.found_consoles), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                if (found.isEmpty()) Text(stringResource(R.string.searching), color = Color.Gray)
                found.forEach { m ->
                    OutlinedCard(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { vm.connect(m.host) }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(m.name, fontWeight = FontWeight.Bold)
                            Text("${m.model} · ${m.host}", color = Color.Gray, fontSize = 13.sp)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.connect_manually), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    ip, { ip = it }, label = { Text(stringResource(R.string.ip_address)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button({ vm.connect(ip) }, enabled = ip.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.connect)) }
                Spacer(Modifier.height(24.dp))
                OutlinedButton({ vm.connectDemo() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.demo_mode)) }
                Text(stringResource(R.string.demo_hint), color = Color.Gray, fontSize = 12.sp)
                var about by remember { mutableStateOf(false) }
                TextButton({ about = true }) { Text(stringResource(R.string.about)) }
                if (about) AboutDialog(vm) { about = false }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
private fun DeckScreen(vm: MainViewModel) {
    val config by vm.config.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val scene by vm.scene.collectAsStateWithLifecycle()
    val statuses by vm.buttonStatus.collectAsStateWithLifecycle()
    val newLabel = stringResource(R.string.new_button)
    val copyFmt = stringResource(R.string.copy_fmt)

    var deckId by remember { mutableStateOf(config.decks.first().id) }
    val deck = config.decks.firstOrNull { it.id == deckId } ?: config.decks.first()
    var editing by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = dashboard, 1 = mixer
    var locked by rememberSaveable { mutableStateOf(false) } // show mode: no editing / disconnecting by accident
    var editor by remember { mutableStateOf<DeckButton?>(null) }
    var editorIsNew by remember { mutableStateOf(false) }
    var deckSettings by remember { mutableStateOf(false) }
    var backup by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    val latestConfig by rememberUpdatedState(config)
    LaunchedEffect(Unit) { vm.pageRequests.collect { id -> if (latestConfig.decks.any { it.id == id }) deckId = id } }
    val haptic = LocalHapticFeedback.current

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mode == 0, { mode = 0 }, label = { Text(stringResource(R.string.mode_dashboard), fontSize = 16.sp) })
            FilterChip(mode == 1, { mode = 1 }, label = { Text(stringResource(R.string.mode_mixer), fontSize = 16.sp) })
            if (mode == 1) Spacer(Modifier.weight(1f))
            else LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(config.decks, key = { it.id }) { d ->
                    FilterChip(d.id == deck.id, { deckId = d.id }, label = { Text(d.name, fontSize = 16.sp) })
                }
                if (editing) item { AssistChip({ deckId = vm.addDeck() }, label = { Text(stringResource(R.string.add_page)) }) }
            }
            StatusBadge(status, scene)
            if (mode == 0 && editing) TextButton({ deckSettings = true }) { Text(stringResource(R.string.page_dots)) }
            if (mode == 0 && editing) TextButton({ backup = true }) { Text(stringResource(R.string.backup)) }
            if (mode == 0 && editing) TextButton({ about = true }) { Text(stringResource(R.string.about)) }
            if (mode == 1) {
                TextButton({ about = true }) { Text(stringResource(R.string.about)) }
                TextButton({ vm.disconnect() }) { Text(stringResource(R.string.disconnect)) }
            } else if (locked) {
                var tipped by remember { mutableStateOf(false) }
                LaunchedEffect(tipped) { if (tipped) { kotlinx.coroutines.delay(1500); tipped = false } }
                Text(
                    if (tipped) stringResource(R.string.unlock_hint) else "🔒 " + stringResource(R.string.locked),
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = { tipped = true }, onLongClick = { locked = false; haptic.performHapticFeedback(HapticFeedbackType.LongPress) })
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = Color.Gray, fontSize = 14.sp,
                )
            } else {
                FilledTonalButton({ editing = !editing }) { Text(if (editing) stringResource(R.string.done) else stringResource(R.string.edit)) }
                if (!editing) TextButton({ locked = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }) { Text(stringResource(R.string.lock)) }
                TextButton({ vm.disconnect() }) { Text(stringResource(R.string.disconnect)) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (mode == 1) MixerView(vm, Modifier.weight(1f)) else if (editing) Text(
            stringResource(R.string.edit_hint),
            fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(bottom = 6.dp),
        )
        if (mode == 0) DeckGrid(
            deck, statuses, editing,
            onPress = { b, long ->
                // repeating +/- steps get a light tick, everything else a firm confirmation
                val step = !long && b.actions.singleOrNull() is StepAction
                haptic.performHapticFeedback(if (step) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress)
                vm.press(b, long)
            },
            onEdit = { editor = it; editorIsNew = false },
            onResize = { vm.upsertButton(deck.id, it.copy(span = deck.spanOf(it) % deck.columns + 1)) },
            onAdd = { editor = DeckButton(vm.newId(), newLabel, actions = listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1"))))); editorIsNew = true },
            onReorder = { vm.reorderButtons(deck.id, it) },
            faderOf = vm::faderFlow, onFader = vm::setFader,
        )
    }

    editor?.let { b ->
        ButtonEditor(
            initial = b, isNew = editorIsNew, mixer = vm.mixer, maxSpan = deck.columns,
            onSave = { vm.upsertButton(deck.id, it); editor = null },
            onDelete = { vm.deleteButton(deck.id, b.id); editor = null },
            onDuplicate = { vm.duplicateButton(deck.id, it, String.format(copyFmt, it.label)); editor = null },
            decks = config.decks,
            onDismiss = { editor = null },
        )
    }
    if (backup) BackupDialog(vm) { backup = false }
    if (about) AboutDialog(vm) { about = false }
    if (deckSettings) DeckSettingsDialog(
        deck, canDelete = config.decks.size > 1,
        onSave = { n, c -> vm.updateDeck(deck.id, n, c); deckSettings = false },
        onDelete = { vm.deleteDeck(deck.id); deckId = config.decks.first { it.id != deck.id }.id; deckSettings = false },
        onDismiss = { deckSettings = false },
    )
}

@Composable
internal fun DeckGrid(
    deck: Deck, statuses: Map<String, ButtonStatus>, editing: Boolean,
    onPress: (DeckButton, Boolean) -> Unit, onEdit: (DeckButton) -> Unit, onResize: (DeckButton) -> Unit,
    onAdd: () -> Unit, onReorder: (List<String>) -> Unit,
    faderOf: (String) -> Flow<Float?> = { flowOf(null) }, onFader: (String, Float) -> Unit = { _, _ -> },
) {
    val haptic = LocalHapticFeedback.current
    // Order while dragging lives here; it is saved once the finger lifts.
    var items by remember(deck.buttons) { mutableStateOf(deck.buttons) }
    val gridState = rememberLazyGridState()
    val reorder = rememberReorderableLazyGridState(gridState) { from, to ->
        items = items.toMutableList().apply { add(to.index, removeAt(from.index)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    val gap = 12.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cellW = (maxWidth - gap * (deck.columns - 1)) / deck.columns
        val tileH = minOf(cellW / 1.6f, 200.dp) // same height for every tile, so wide tiles line up in rows
        LazyVerticalGrid(
            GridCells.Fixed(deck.columns), Modifier.fillMaxSize(), state = gridState,
            horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            items(items, key = { it.id }, span = { GridItemSpan(deck.spanOf(it)) }) { b ->
                ReorderableItem(reorder, key = b.id, enabled = editing) { dragging ->
                    ButtonTile(
                        b, statuses[b.id] ?: ButtonStatus.UNKNOWN, editing, dragging, deck.spanOf(b), tileH,
                        dragModifier = if (editing) Modifier.longPressDraggableHandle(onDragStopped = { onReorder(items.map { it.id }) }) else Modifier,
                        onResize = { onResize(b) },
                        onEdit = { onEdit(b) },
                        onPress = { long -> onPress(b, long) },
                        faderOf = faderOf, onFader = onFader,
                    )
                }
            }
            if (editing) item {
                Box(
                    Modifier.fillMaxWidth().height(tileH).clip(RoundedCornerShape(20.dp))
                        .border(2.dp, Color(0xFF3A3A40), RoundedCornerShape(20.dp)).clickable(onClick = onAdd),
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(R.string.add_button), fontSize = 22.sp, color = Color.Gray) }
            }
        }
    }
}

@Composable
private fun StatusBadge(status: ConnectionStatus, scene: String?) {
    val (color, text) = when (status) {
        ConnectionStatus.CONNECTED -> Color(0xFF66BB6A) to stringResource(R.string.st_connected)
        ConnectionStatus.CONNECTING -> Color(0xFFFFCA28) to stringResource(R.string.st_connecting)
        ConnectionStatus.DISCONNECTED -> Color(0xFFEF5350) to stringResource(R.string.st_disconnected)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Column {
            Text(text, fontSize = 14.sp)
            if (status == ConnectionStatus.CONNECTED && scene != null)
                Text(stringResource(R.string.scene_fmt, scene), fontSize = 11.sp, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
        }
    }
}

private fun dbText(db: Float): String {
    val v = Math.round(db)
    return (if (v > 0) "+$v" else if (v < 0) "−${-v}" else "0") + " dB"
}

@Composable
private fun caption(b: DeckButton, s: ButtonStatus, hint: Boolean): String {
    if (hint) return stringResource(R.string.hold_to_fire)
    val step = b.actions.singleOrNull() as? StepAction
    val base = when {
        step != null -> dbText(step.db)
        else -> {
            val pureMute = b.actions.isNotEmpty() && b.actions.all { it is MuteAction && it.mode != MuteMode.UNMUTE }
            when (s) {
                ButtonStatus.ON -> if (pureMute) stringResource(R.string.cap_mute) else stringResource(R.string.cap_active)
                ButtonStatus.OFF -> if (pureMute) stringResource(R.string.cap_live) else "–"
                ButtonStatus.PARTIAL -> stringResource(R.string.cap_partial)
                ButtonStatus.NEUTRAL -> when { b.actions.any { it is SceneAction } -> stringResource(R.string.cap_scene); b.actions.any { it is PageAction } -> stringResource(R.string.cap_page); else -> "" }
                ButtonStatus.UNKNOWN -> "–"
            }
        }
    }
    return if (b.holdToFire) (if (base.isEmpty() || base == "–") stringResource(R.string.cap_hold) else stringResource(R.string.caption_hold_fmt, base)) else base
}

@Composable
private fun ButtonTile(
    b: DeckButton, status: ButtonStatus, editing: Boolean, dragging: Boolean, span: Int, height: androidx.compose.ui.unit.Dp,
    dragModifier: Modifier, onResize: () -> Unit, onEdit: () -> Unit, onPress: (Boolean) -> Unit,
    faderOf: (String) -> Flow<Float?>, onFader: (String, Float) -> Unit,
) {
    val base = Color(b.color.toInt())
    // Fader tile: the button's only action is a FaderAction -> shows the live level, drag = move relative
    val fader = b.actions.singleOrNull() as? FaderAction
    val levelState: State<Float?>? = fader?.let { f -> remember(f.path()) { faderOf(f.path()) }.collectAsState(null) }
    val levelNow = rememberUpdatedState(levelState?.value)
    val onFaderNow = rememberUpdatedState(onFader)
    val haptic = LocalHapticFeedback.current
    val unity = remember { FaderScale.positionAt(0.0) }
    val faderGestures: Modifier = if (fader != null && !editing) {
        val path = fader.path()
        Modifier
            .pointerInput(path) { detectTapGestures(onDoubleTap = { onFaderNow.value(path, unity) }) }
            .pointerInput(path) {
                var start = -1f; var travelled = 0f; var last = -1f; var sentAt = 0L; var onUnity = false
                detectHorizontalDragGestures(
                    onDragStart = { start = levelNow.value ?: -1f; travelled = 0f; last = start; onUnity = false },
                    onDragEnd = { if (start >= 0f && last != start) onFaderNow.value(path, last); start = -1f },
                    onDragCancel = { start = -1f },
                    onHorizontalDrag = { change, dx ->
                        change.consume()
                        if (start < 0f) return@detectHorizontalDragGestures // position unknown (offline): do nothing
                        travelled += dx
                        var p = (start + travelled / size.width).coerceIn(0f, 1f) // relative: never jumps
                        val near = kotlin.math.abs(p - unity) < 0.006f
                        if (near) p = unity // detent at 0 dB
                        if (near != onUnity) { onUnity = near; if (near) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        if (p != last) {
                            last = p
                            if (change.uptimeMillis - sentAt >= 40) { sentAt = change.uptimeMillis; onFaderNow.value(path, p) } // ~25 updates/s
                        }
                    },
                )
            }
    } else Modifier

    val shape = RoundedCornerShape(20.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var hint by remember { mutableStateOf(false) } // "hold to fire" buttons: a tap only explains
    LaunchedEffect(hint) { if (hint) { kotlinx.coroutines.delay(1500); hint = false } }
    // single +/- step button (e.g. main fader): a tap = one step on release; holding repeats after 400 ms
    val repeats = !editing && !b.holdToFire && b.longActions.isEmpty() && b.actions.singleOrNull() is StepAction
    val didRepeat = remember { booleanArrayOf(false) }
    LaunchedEffect(pressed, repeats) {
        if (repeats && pressed) {
            didRepeat[0] = false
            kotlinx.coroutines.delay(400)
            didRepeat[0] = true
            while (true) { onPress(false); kotlinx.coroutines.delay(110) }
        }
    }
    val scale by animateFloatAsState(if (dragging) 1.06f else if (pressed) 0.94f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")

    val top by animateColorAsState(
        when (status) {
            ButtonStatus.ON -> lerp(base, Color.White, 0.18f)
            ButtonStatus.PARTIAL -> lerp(base, Color.Black, 0.35f)
            ButtonStatus.UNKNOWN -> Color(0xFF26262A)
            else -> Color(0xFF232327)
        }, tween(180), label = "top"
    )
    val bottom by animateColorAsState(
        when (status) {
            ButtonStatus.ON -> lerp(base, Color.Black, 0.25f)
            ButtonStatus.PARTIAL -> lerp(base, Color.Black, 0.6f)
            ButtonStatus.UNKNOWN -> Color(0xFF1B1B1E)
            else -> Color(0xFF18181B)
        }, tween(180), label = "bottom"
    )
    val ring by animateColorAsState(
        when {
            editing -> Color.White.copy(alpha = 0.7f)
            status == ButtonStatus.ON -> Color.White.copy(alpha = 0.9f)
            status == ButtonStatus.PARTIAL -> Color(0xFFFFCA28)
            status == ButtonStatus.UNKNOWN -> Color(0xFF333338)
            else -> base.copy(alpha = 0.55f)
        }, tween(180), label = "ring"
    )
    val glow = status == ButtonStatus.ON && !editing
    val lit = status == ButtonStatus.ON || status == ButtonStatus.PARTIAL

    Box(
        dragModifier.fillMaxWidth().height(height).graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (glow) Modifier.shadow(20.dp, shape, ambientColor = base, spotColor = base) else Modifier)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .then(
                if (levelState == null) Modifier else Modifier.drawBehind {
                    val l = levelState.value ?: 0f
                    drawRect(base.copy(alpha = 0.55f), size = Size(size.width * l, size.height)) // level bar
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(size.width * unity, 0f), Offset(size.width * unity, size.height), 2f) // 0 dB marker
                }
            )
            .border(if (status == ButtonStatus.ON || editing) 3.dp else 2.dp, ring, shape)
            .then(
                if (editing) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onEdit)
                else if (fader != null) faderGestures
                else Modifier.combinedClickable(
                    interactionSource = interaction, indication = null,
                    onClick = { if (repeats) { if (!didRepeat[0]) onPress(false); didRepeat[0] = false } else if (b.holdToFire) hint = true else onPress(false) },
                    onLongClick = if (b.holdToFire || b.longActions.isNotEmpty()) ({ onPress(true) }) else null,
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!lit && status != ButtonStatus.UNKNOWN) // colour accent so idle buttons stay recognisable
            Box(Modifier.align(Alignment.CenterStart).fillMaxHeight(0.5f).width(6.dp).clip(RoundedCornerShape(3.dp)).background(base))
        if (fader != null) Box(Modifier.fillMaxSize().padding(14.dp)) {
            Text(b.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.TopStart))
            Text(levelState?.value?.let { FaderScale.label(it) } ?: "–", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(14.dp)) {
            Text(
                b.label, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = 31.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = when { lit -> Color.White; status == ButtonStatus.UNKNOWN -> Color(0xFF6E6E76); else -> Color(0xFFE6E6EA) },
            )
            val c = caption(b, status, hint)
            if (c.isNotEmpty()) Text(
                c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp,
                color = if (lit) Color.White else Color(0xFF9A9AA3),
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = if (lit) 0.25f else 0.35f)).padding(horizontal = 12.dp, vertical = 3.dp),
            )
        }
        if (editing) Text(
            "↔ $span", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onResize).padding(horizontal = 12.dp, vertical = 6.dp),
        )
        if (editing) Text("✎", fontSize = 18.sp, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
private fun AboutDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("StageDeck $version") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.about_unofficial), fontSize = 14.sp)
                Text(stringResource(R.string.about_ai), fontSize = 14.sp)
                Text(stringResource(R.string.about_license), fontSize = 14.sp)
                TextButton({ uri.openUri("https://github.com/SnowTimSwiss/StageDeck") }) { Text("github.com/SnowTimSwiss/StageDeck") }
                HorizontalDivider()
                val rec by vm.recording.collectAsStateWithLifecycle()
                val dump = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { u -> if (u != null) vm.exportDump(u) }
                val live = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { u -> if (u != null) vm.exportLive(u) }
                Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.diag_hint), fontSize = 12.sp, color = Color.Gray)
                OutlinedButton({ dump.launch("stagedeck-parameter.txt") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.diag_dump)) }
                OutlinedButton({ vm.toggleRecording() }, Modifier.fillMaxWidth()) { Text(stringResource(if (rec) R.string.diag_record_off else R.string.diag_record_on)) }
                OutlinedButton({ live.launch("stagedeck-aenderungen.txt") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.diag_live)) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun BackupDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.exportTo(uri) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFrom(uri) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.backup_text), fontSize = 14.sp)
                OutlinedButton({ export.launch("stagedeck-seiten.json"); onDismiss() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_save)) }
                OutlinedButton({ import.launch(arrayOf("*/*")); onDismiss() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_load)) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun DeckSettingsDialog(deck: Deck, canDelete: Boolean, onSave: (String, Int) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(deck.name) }
    var cols by remember { mutableIntStateOf(deck.columns) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.page_edit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.columns))
                    OutlinedButton({ cols = (cols - 1).coerceAtLeast(1) }) { Text("−") }
                    Text("$cols", fontSize = 20.sp)
                    OutlinedButton({ cols = (cols + 1).coerceAtMost(8) }) { Text("+") }
                }
                if (canDelete) TextButton(onDelete) { Text(stringResource(R.string.page_delete), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({ onSave(name, cols) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
