package app.stagedeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.stagedeck.MainViewModel
import app.stagedeck.R
import app.stagedeck.core.deck.ChannelType
import app.stagedeck.core.ucnet.FaderScale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Classic mixer: one strip per channel with name, fader and mute. Every strip observes only its own values. */
@Composable
fun MixerView(vm: MainViewModel, modifier: Modifier = Modifier) {
    val counts by remember { vm.mixer.map { it.counts }.distinctUntilChanged() }.collectAsStateWithLifecycle(vm.mixer.value.counts)
    val types = ChannelType.entries.filter { (counts[it.path] ?: 0) > 0 }
    var sel by rememberSaveable { mutableStateOf(ChannelType.LINE.path) }
    val type = types.firstOrNull { it.path == sel } ?: types.firstOrNull()
    Column(modifier.fillMaxWidth()) {
        if (type == null) {
            Text(stringResource(R.string.mixer_empty), color = Color.Gray, modifier = Modifier.padding(24.dp))
            return@Column
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            items(types) { t -> FilterChip(t == type, { sel = t.path }, label = { Text(t.title()) }) }
        }
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items((1..counts.getValue(type.path)).toList(), key = { "${type.path}$it" }) { n ->
                Strip(type, n, vm.faderFlow("${type.path}/ch$n"), vm.muteFlow("${type.path}/ch$n"), vm.nameFlow(type.path, n),
                    onLevel = { vm.setFader("${type.path}/ch$n", it) }, onMute = { vm.toggleMute("${type.path}/ch$n") })
            }
        }
    }
}

@Composable
internal fun Strip(
    type: ChannelType, n: Int, level: Flow<Float?>, muted: Flow<Boolean?>, name: Flow<String?>,
    onLevel: (Float) -> Unit, onMute: () -> Unit,
) {
    val lvl by remember(level) { level }.collectAsStateWithLifecycle(null)
    val mute by remember(muted) { muted }.collectAsStateWithLifecycle(null)
    val label by remember(name) { name }.collectAsStateWithLifecycle(null)
    val lvlNow = rememberUpdatedState(lvl)
    val onLevelNow = rememberUpdatedState(onLevel)
    val haptic = LocalHapticFeedback.current
    val unity = remember { FaderScale.positionAt(0.0) }
    val accent = if (type == ChannelType.DCA) Color(0xFF6A1B9A) else Color(0xFF1565C0)

    Column(
        Modifier.width(92.dp).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(Color(0xFF1C1C20)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("$n", fontSize = 12.sp, color = Color.Gray)
        Text(label ?: "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.height(18.dp))
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF131316))
                .drawBehind {
                    val l = lvl ?: 0f
                    drawRect(accent.copy(alpha = 0.7f), topLeft = Offset(0f, size.height * (1 - l)), size = Size(size.width, size.height * l))
                    drawLine(Color.White.copy(alpha = 0.4f), Offset(0f, size.height * (1 - unity)), Offset(size.width, size.height * (1 - unity)), 2f)
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onLevelNow.value(unity) }) }
                .pointerInput(Unit) {
                    var start = -1f; var travelled = 0f; var last = -1f; var sentAt = 0L; var onUnity = false
                    detectVerticalDragGestures(
                        onDragStart = { start = lvlNow.value ?: -1f; travelled = 0f; last = start; onUnity = false },
                        onDragEnd = { if (start >= 0f && last != start) onLevelNow.value(last); start = -1f },
                        onDragCancel = { start = -1f },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            if (start < 0f) return@detectVerticalDragGestures // position unknown: never guess
                            travelled -= dy // up = louder
                            var p = (start + travelled / size.height).coerceIn(0f, 1f) // relative, never jumps
                            val near = kotlin.math.abs(p - unity) < 0.006f
                            if (near) p = unity
                            if (near != onUnity) { onUnity = near; if (near) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            if (p != last) {
                                last = p
                                if (change.uptimeMillis - sentAt >= 40) { sentAt = change.uptimeMillis; onLevelNow.value(p) }
                            }
                        },
                    )
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(lvl?.let { FaderScale.label(it) } ?: "–", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
        }
        val on = mute == true
        Box(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
                .background(if (on) Color(0xFFC62828) else Color(0xFF2A2A2F)).clickable(enabled = mute != null, onClick = onMute),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.act_mute), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (mute == null) Color.Gray else Color.White) }
    }
}
