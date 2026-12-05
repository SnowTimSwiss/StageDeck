package app.stagedeck.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
        Text("Inoffizieller Controller für PreSonus StudioLive Series III", color = Color.Gray)
        Spacer(Modifier.height(32.dp))
        Row(Modifier.widthIn(max = 720.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Gefundene Pulte", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                if (found.isEmpty()) Text("Suche läuft …", color = Color.Gray)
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
                Text("Manuell verbinden", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    ip, { ip = it }, label = { Text("IP-Adresse") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button({ vm.connect(ip) }, enabled = ip.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Verbinden") }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
private fun DeckScreen(vm: MainViewModel) {
    val config by vm.config.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val mixer by vm.mixer.collectAsStateWithLifecycle()
    val statuses by vm.buttonStatus.collectAsStateWithLifecycle()

    var deckId by remember { mutableStateOf(config.decks.first().id) }
    val deck = config.decks.firstOrNull { it.id == deckId } ?: config.decks.first()
    var editing by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<DeckButton?>(null) }
    var editorIsNew by remember { mutableStateOf(false) }
    var deckSettings by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(config.decks, key = { it.id }) { d ->
                    FilterChip(d.id == deck.id, { deckId = d.id }, label = { Text(d.name, fontSize = 16.sp) })
                }
                if (editing) item { AssistChip({ deckId = vm.addDeck() }, label = { Text("+ Seite") }) }
            }
            StatusBadge(status, mixer.scene)
            if (editing) TextButton({ deckSettings = true }) { Text("Seite …") }
            FilledTonalButton({ editing = !editing }) { Text(if (editing) "Fertig" else "Bearbeiten") }
            TextButton({ vm.disconnect() }) { Text("Trennen") }
        }
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(
            GridCells.Fixed(deck.columns),
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(deck.buttons, key = { it.id }) { b ->
                ButtonTile(b, statuses[b.id] ?: ButtonStatus.UNKNOWN, editing) {
                    if (editing) { editor = b; editorIsNew = false }
                    else { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.press(b) }
                }
            }
            if (editing) item {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF1E1E1E)).clickable {
                            editor = DeckButton(vm.newId(), "Neu", actions = listOf(MuteAction(listOf(ChannelSet(ChannelType.LINE, "1")))))
                            editorIsNew = true
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("+ Taste", fontSize = 22.sp, color = Color.Gray) }
            }
        }
    }

    editor?.let { b ->
        ButtonEditor(
            initial = b, isNew = editorIsNew, mixer = mixer,
            onSave = { vm.upsertButton(deck.id, it); editor = null },
            onDelete = { vm.deleteButton(deck.id, b.id); editor = null },
            onMove = { vm.moveButton(deck.id, b.id, it) },
            onDismiss = { editor = null },
        )
    }
    if (deckSettings) DeckSettingsDialog(
        deck, canDelete = config.decks.size > 1,
        onSave = { n, c -> vm.updateDeck(deck.id, n, c); deckSettings = false },
        onDelete = { vm.deleteDeck(deck.id); deckId = config.decks.first { it.id != deck.id }.id; deckSettings = false },
        onDismiss = { deckSettings = false },
    )
}

@Composable
private fun StatusBadge(status: ConnectionStatus, scene: String?) {
    val (color, text) = when (status) {
        ConnectionStatus.CONNECTED -> Color(0xFF66BB6A) to "Verbunden"
        ConnectionStatus.CONNECTING -> Color(0xFFFFCA28) to "Verbinde …"
        ConnectionStatus.DISCONNECTED -> Color(0xFFEF5350) to "Getrennt"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Column {
            Text(text, fontSize = 14.sp)
            if (status == ConnectionStatus.CONNECTED && scene != null)
                Text("Szene: $scene", fontSize = 11.sp, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
        }
    }
}

private fun caption(b: DeckButton, s: ButtonStatus): String {
    val pureMute = b.actions.isNotEmpty() && b.actions.all { it is MuteAction && it.mode != MuteMode.UNMUTE }
    return when (s) {
        ButtonStatus.ON -> if (pureMute) "MUTE" else "AKTIV"
        ButtonStatus.OFF -> if (pureMute) "LIVE" else "–"
        ButtonStatus.PARTIAL -> "TEILWEISE"
        ButtonStatus.NEUTRAL -> if (b.actions.any { it is SceneAction }) "SZENE" else ""
        ButtonStatus.UNKNOWN -> "–"
    }
}

@Composable
private fun ButtonTile(b: DeckButton, status: ButtonStatus, editing: Boolean, onClick: () -> Unit) {
    val base = Color(b.color.toInt())
    val bg = when (status) {
        ButtonStatus.ON -> base
        ButtonStatus.PARTIAL -> base.copy(alpha = 0.55f)
        ButtonStatus.OFF, ButtonStatus.NEUTRAL -> base.copy(alpha = 0.22f)
        ButtonStatus.UNKNOWN -> Color(0xFF2A2A2A)
    }
    val border = when {
        editing -> BorderStroke(3.dp, Color.White.copy(alpha = 0.6f))
        status == ButtonStatus.ON -> BorderStroke(4.dp, Color.White.copy(alpha = 0.85f)) // "glow" ring
        status == ButtonStatus.PARTIAL -> BorderStroke(4.dp, Color(0xFFFFCA28))
        else -> BorderStroke(2.dp, base.copy(alpha = 0.5f))
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(16.dp)).background(bg)
            .then(Modifier.clickable(onClick = onClick))
            .padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(Modifier.matchParentSize(), shape = RoundedCornerShape(16.dp), color = Color.Transparent, border = border) {}
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
            Text(b.label, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (status == ButtonStatus.UNKNOWN) Color.Gray else Color.White)
            val c = caption(b, status)
            if (c.isNotEmpty()) Text(c, fontSize = 14.sp, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.8f))
        }
    }
}

// ---------------------------------------------------------------------------------------------
@Composable
private fun DeckSettingsDialog(deck: Deck, canDelete: Boolean, onSave: (String, Int) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(deck.name) }
    var cols by remember { mutableIntStateOf(deck.columns) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Seite bearbeiten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Spalten")
                    OutlinedButton({ cols = (cols - 1).coerceAtLeast(1) }) { Text("−") }
                    Text("$cols", fontSize = 20.sp)
                    OutlinedButton({ cols = (cols + 1).coerceAtMost(8) }) { Text("+") }
                }
                if (canDelete) TextButton(onDelete) { Text("Seite löschen", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({ onSave(name, cols) }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}
