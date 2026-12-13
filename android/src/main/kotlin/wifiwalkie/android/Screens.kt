package wifiwalkie.android

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import wifiwalkie.core.Channels
import wifiwalkie.core.JoinCode
import wifiwalkie.core.Names
import wifiwalkie.core.PeerView
import wifiwalkie.core.WalkieState

/** The one screen: callsign, network, channel tuner, push-to-talk and the peers. */
@Composable
fun WalkieApp(viewModel: WalkieViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    // Location only reveals the Wi-Fi network's name; if it's refused, the name just isn't shown.
    val askForLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refreshNetwork()
    }
    LaunchedEffect(Unit) {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            askForLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    // After the microphone is allowed, the next hold talks.
    val askForMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val onPress: (Boolean) -> Unit = { down ->
        if (down && !state.morseMode && !granted(Manifest.permission.RECORD_AUDIO)) {
            askForMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            viewModel.setPressed(down)
        }
    }

    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var historyOf by rememberSaveable { mutableStateOf<Int?>(null) }
    KeepScreenOn()

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Wi-Fi Walkie", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())

        Header(state, onRename = { dialog = RENAME }, onJoinCode = { dialog = JOIN })

        Tuner(state, onSettings = { dialog = SETTINGS }, onChannel = viewModel::setChannel)

        if (state.connected) {
            PushToTalk(state, onPress = onPress, onMorseMode = viewModel::setMorseMode, modifier = Modifier.fillMaxWidth().height(200.dp))
        } else {
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.TopCenter) {
                Button(onClick = viewModel::connect, modifier = Modifier.padding(top = 24.dp)) { Text("Connect") }
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        Peers(state, onOpen = { historyOf = it }, onToggleMute = viewModel::toggleMute, modifier = Modifier.weight(1f))
    }

    when (dialog) {
        RENAME -> RenameDialog(state.name, onSave = { viewModel.rename(it); dialog = null }, onDismiss = { dialog = null })
        JOIN -> JoinCodeDialog(state, onJoin = viewModel::join, onDismiss = { dialog = null })
        SETTINGS -> SettingsDialog(
            state,
            onOneTalker = viewModel::setOneTalkerAtATime,
            onConnection = {
                if (state.connected) viewModel.disconnect() else viewModel.connect()
                dialog = null
            },
            onDismiss = { dialog = null },
        )
    }
    historyOf?.let { id ->
        val name = state.peers.firstOrNull { it.id == id }?.name ?: "Someone"
        HistoryDialog(name, viewModel.morseHistory(id), onDismiss = { historyOf = null })
    }
}

/**
 * Callsign, with the network name under it when it's known, and the Join Code
 * button on the right: two lines tall beside both, or one line beside the callsign.
 */
@Composable
private fun Header(state: WalkieState, onRename: () -> Unit, onJoinCode: () -> Unit) {
    val network = state.networkName
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Callsign:", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(10.dp))
                OutlinedButton(onClick = onRename) {
                    Text(state.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (network != null) {
                Text(
                    "Network: $network",
                    color = Color.Gray,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        FilledTonalButton(onClick = onJoinCode, shape = RoundedCornerShape(12.dp)) {
            Text(if (network != null) "Join\nCode" else "Join Code", textAlign = TextAlign.Center)
        }
    }
}

/** Settings on the left, the big channel number, and + / − stacked on the right. Greyed while disconnected. */
@Composable
private fun Tuner(state: WalkieState, onSettings: () -> Unit, onChannel: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        FilledTonalButton(onClick = onSettings, modifier = Modifier.size(64.dp, 112.dp), shape = RoundedCornerShape(16.dp)) {
            Text("⚙", fontSize = 26.sp)
        }
        Text(
            "${state.channel}",
            fontSize = 88.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = if (state.connected) Color.White else Color(0xFF5A5A5A),
            modifier = Modifier.weight(1f),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onChannel(state.channel % Channels.COUNT + 1) }, modifier = Modifier.size(64.dp, 52.dp)) {
                Text("+", fontSize = 22.sp)
            }
            FilledTonalButton(onClick = { onChannel((state.channel + Channels.COUNT - 2) % Channels.COUNT + 1) }, modifier = Modifier.size(64.dp, 52.dp)) {
                Text("−", fontSize = 22.sp)
            }
        }
    }
}

/** The big push-to-talk button, with the Talk/Morse switch in its top-left corner. */
@Composable
private fun PushToTalk(state: WalkieState, onPress: (Boolean) -> Unit, onMorseMode: (Boolean) -> Unit, modifier: Modifier) {
    val currentOnPress by rememberUpdatedState(onPress)
    val color = when {
        state.morseMode && state.pressing -> Color(0xFFE0943A)
        state.morseMode -> Color(0xFF3F89CA)
        state.pressing -> Color(0xFF2E7D32)
        state.talkBlocked -> Color(0xFF616161)
        else -> Color(0xFF43A047)
    }
    val text = when {
        state.morseMode && state.pressing -> "SENDING…"
        state.morseMode -> "HOLD FOR MORSE"
        state.pressing -> "TALKING…"
        state.talkBlocked -> "WAIT, SOMEONE'S TALKING"
        else -> "HOLD TO TALK"
    }
    // The switch is a sibling drawn on top, so touching it never presses the button.
    Box(modifier.clip(RoundedCornerShape(24.dp)).background(color)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onPress = {
                    currentOnPress(true)
                    tryAwaitRelease()
                    currentOnPress(false)
                })
            },
        ) {
            Text(text, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        FilterChip(
            selected = state.morseMode,
            onClick = { onMorseMode(!state.morseMode) },
            label = { Text("Morse") },
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
        )
    }
}

@Composable
private fun Peers(state: WalkieState, onOpen: (Int) -> Unit, onToggleMute: (Int) -> Unit, modifier: Modifier) {
    Column(modifier) {
        Text(
            if (state.connected) "On this channel (${state.peers.size})" else "Not connected",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        if (state.suggestJoinCode) {
            Text(
                "Nobody here yet. If others are on this channel but don't show up, the network may be blocking " +
                    "automatic discovery: use Join Code to connect directly.",
                color = Color.Gray,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        LazyColumn {
            items(state.peers, key = { it.id }) { peer ->
                PeerCard(peer, onOpen = { onOpen(peer.id) }, onToggleMute = { onToggleMute(peer.id) })
                HorizontalDivider(color = Color(0xFF333333))
            }
        }
    }
}

/** Name (lit while keying), their current Morse (newest end shown), muted mark and ping. Tap: history. Hold: mute. */
@Composable
private fun PeerCard(peer: PeerView, onOpen: () -> Unit, onToggleMute: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val currentOnOpen by rememberUpdatedState(onOpen)
    val currentOnToggleMute by rememberUpdatedState(onToggleMute)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { currentOnOpen() },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnToggleMute()
                    },
                )
            }
            .padding(vertical = 10.dp),
    ) {
        Text(if (peer.talking) "●" else "○", color = if (peer.talking) Color(0xFF66BB6A) else Color.Gray, fontSize = 16.sp)
        Text(
            peer.name.ifBlank { "…" },
            fontWeight = FontWeight.Bold,
            color = if (peer.keying) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (peer.keying) Color(0xFF1565C0) else Color.Transparent)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
            peer.morse,
            color = Color(0xFF64B5F6),
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            modifier = Modifier.weight(1f),
        )
        if (peer.muted) Text("muted", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        peer.pingMs?.let { Text("$it ms", color = Color.Gray, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun RenameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change callsign") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(Names.MAX_LENGTH) },
                singleLine = true,
                supportingText = { Text("${text.length}/${Names.MAX_LENGTH}") },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = Names.clean(text).isNotEmpty()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun JoinCodeDialog(state: WalkieState, onJoin: (String) -> JoinCode.Result, onDismiss: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join Code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Your join code for channel ${state.channel}:")
                Text(state.joinCode ?: "none (not on a network)", fontFamily = FontFamily.Monospace, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Have someone else's code? Enter it to join them:")
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it; problem = null },
                    placeholder = { Text("KQM-TRB-XAZ") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    isError = problem != null,
                    supportingText = problem?.let { message -> { Text(message) } },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (onJoin(code)) {
                    is JoinCode.Result.Valid -> onDismiss()
                    JoinCode.Result.Typo -> problem = "That code has a typo. Check each letter."
                    JoinCode.Result.Invalid -> problem = "That isn't a join code."
                }
            }, enabled = code.isNotBlank()) { Text("Join") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun SettingsDialog(state: WalkieState, onOneTalker: (Boolean) -> Unit, onConnection: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("One talker at a time")
                        Text("Hear only whoever started first", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = state.oneTalkerAtATime, onCheckedChange = onOneTalker)
                }
                OutlinedButton(onClick = onConnection, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.connected) "Disconnect" else "Connect")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun HistoryDialog(name: String, history: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Morse from $name") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (history.isEmpty()) Text("Nothing yet.")
                for (message in history) Text(message, fontFamily = FontFamily.Monospace)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Keeps the display on while the app is open, so a conversation isn't interrupted. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private const val RENAME = "rename"
private const val JOIN = "join"
private const val SETTINGS = "settings"
