package wifiwalkie.android

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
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

/**
 * The look shared by every part of the screen: one small corner, one spacing
 * step, and a short palette. Changing a value here changes it everywhere.
 */
private object Look {
    val corner = RoundedCornerShape(4.dp)
    val gap = 12.dp

    val titleBar = Color(0xFF000000)
    val background = Color(0xFF121212)
    val strip = Color(0xFF1E3A4C)
    val stripText = Color(0xFFB8CCD6)
    val control = Color(0xFF2A3038)
    val controlText = Color(0xFFECEFF1)
    val line = Color(0xFF2E3338)
    val muted = Color(0xFF8A9299)

    val talk = Color(0xFF388E3C)
    val talking = Color(0xFF1B5E20)
    val morse = Color(0xFF1565C0)
    val sending = Color(0xFFE0943A)
    val blocked = Color(0xFF555B61)
    val talkingLight = Color(0xFF66BB6A)
    val morseText = Color(0xFF64B5F6)

    val display = Color(0xFF050505)
    val digits = Color(0xFFFFB000)
    val digitsOff = Color(0xFF5C4A1E)
    val ghost = Color(0xFF1C1710)

    val sevenSegment = FontFamily(Font(R.font.dseg7_classic_bold))

    /** Roboto Mono: a plain sans-serif monospace for codes and Morse. */
    val mono = FontFamily(Font(R.font.roboto_mono_regular, FontWeight.Normal), Font(R.font.roboto_mono_bold, FontWeight.Bold))
}

/** The one screen: title bar, identity strip, channel unit, and the talk area. */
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

    Column(Modifier.fillMaxSize().background(Look.titleBar).safeDrawingPadding().background(Look.background)) {
        TitleBar(onSettings = { dialog = SETTINGS })
        IdentityStrip(state, onRename = { dialog = RENAME }, onJoinCode = { dialog = JOIN })
        ChannelUnit(state, onChannel = viewModel::setChannel)
        TalkArea(
            state,
            onPress = onPress,
            onMorseMode = viewModel::setMorseMode,
            onConnect = viewModel::connect,
            onOpenHistory = { historyOf = it },
            onToggleMute = viewModel::toggleMute,
            modifier = Modifier.weight(1f),
        )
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

// ---- 1. Title bar ----

@Composable
private fun TitleBar(onSettings: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(52.dp).background(Look.titleBar).padding(start = Look.gap),
    ) {
        Text("Wi-Fi Walkie", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxHeight().width(56.dp).clickable(onClick = onSettings),
        ) {
            Text("⚙", color = Color.White, fontSize = 22.sp)
        }
    }
}

// ---- 2. Identity strip ----

/**
 * Callsign in a box, the network under it when known, and Join Code on the right:
 * two lines tall beside both, or one line beside the callsign alone.
 */
@Composable
private fun IdentityStrip(state: WalkieState, onRename: () -> Unit, onJoinCode: () -> Unit) {
    val network = state.networkName
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().background(Look.strip).padding(horizontal = Look.gap, vertical = 10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Callsign", color = Look.stripText, fontSize = 14.sp)
                Spacer(Modifier.width(10.dp))
                Text(
                    state.name,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(Look.corner)
                        .border(1.dp, Look.stripText, Look.corner)
                        .clickable(onClick = onRename)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (network != null) {
                Text("Network  $network", color = Look.stripText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(Look.gap))
        Text(
            if (network != null) "Join\nCode" else "Join Code",
            color = Look.controlText,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(Look.corner)
                .background(Look.control)
                .clickable(onClick = onJoinCode)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

// ---- 3. Channel unit ----

/** − and + as the curved ends of one control, with the channel shown in seven-segment digits between them. */
@Composable
private fun ChannelUnit(state: WalkieState, onChannel: (Int) -> Unit) {
    val end = 28.dp
    Row(Modifier.fillMaxWidth().padding(Look.gap).height(96.dp)) {
        TunerEnd("−", RoundedCornerShape(topStart = end, bottomStart = end)) {
            onChannel((state.channel + Channels.COUNT - 2) % Channels.COUNT + 1)
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.weight(1f).fillMaxHeight().background(Look.display).border(2.dp, Look.control),
        ) {
            // Unlit segments behind the number, like a real display.
            Text("88", fontFamily = Look.sevenSegment, fontSize = 56.sp, color = Look.ghost)
            Text(
                sevenSegment(state.channel),
                fontFamily = Look.sevenSegment,
                fontSize = 56.sp,
                color = if (state.connected) Look.digits else Look.digitsOff,
            )
        }
        TunerEnd("+", RoundedCornerShape(topEnd = end, bottomEnd = end)) {
            onChannel(state.channel % Channels.COUNT + 1)
        }
    }
}

@Composable
private fun TunerEnd(label: String, shape: Shape, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.width(76.dp).fillMaxHeight().clip(shape).background(Look.control).clickable(onClick = onClick),
    ) {
        Text(label, color = Look.controlText, fontSize = 34.sp, fontWeight = FontWeight.Bold)
    }
}

/** Two digit places; DSEG draws "!" as an unlit digit, so 7 shows as " 7". */
private fun sevenSegment(channel: Int) = if (channel < 10) "!$channel" else "$channel"

// ---- 4. Talk area ----

/** Push-to-talk, edge to edge, filling whatever height the peer list doesn't need. */
@Composable
private fun TalkArea(
    state: WalkieState,
    onPress: (Boolean) -> Unit,
    onMorseMode: (Boolean) -> Unit,
    onConnect: () -> Unit,
    onOpenHistory: (Int) -> Unit,
    onToggleMute: (Int) -> Unit,
    modifier: Modifier,
) {
    Column(modifier) {
        if (state.connected) {
            PushToTalk(state, onPress, onMorseMode, Modifier.fillMaxWidth().weight(1f).heightIn(min = 140.dp))
        } else {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                Text(
                    "Connect",
                    color = Look.controlText,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(top = 24.dp)
                        .clip(Look.corner)
                        .background(Look.control)
                        .clickable(onClick = onConnect)
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
        }
        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = Look.gap, vertical = 4.dp))
        }
        Peers(state, onOpenHistory, onToggleMute, Modifier.heightIn(max = 280.dp))
    }
}

/** The push-to-talk button, with the Talk/Morse switch in its top-left corner. */
@Composable
private fun PushToTalk(state: WalkieState, onPress: (Boolean) -> Unit, onMorseMode: (Boolean) -> Unit, modifier: Modifier) {
    val currentOnPress by rememberUpdatedState(onPress)
    val color = when {
        state.morseMode && state.pressing -> Look.sending
        state.morseMode -> Look.morse
        state.pressing -> Look.talking
        state.talkBlocked -> Look.blocked
        else -> Look.talk
    }
    val text = when {
        state.morseMode && state.pressing -> "SENDING…"
        state.morseMode -> "HOLD FOR MORSE"
        state.pressing -> "TALKING…"
        state.talkBlocked -> "WAIT, SOMEONE'S TALKING"
        else -> "HOLD TO TALK"
    }
    // The switch is a sibling drawn on top, so touching it never presses the button.
    Box(modifier.background(color)) {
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
        Text(
            if (state.morseMode) "MORSE ✓" else "MORSE",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(Look.gap)
                .clip(Look.corner)
                .background(if (state.morseMode) Color(0x55000000) else Color(0x33FFFFFF))
                .border(1.dp, Color(0x88FFFFFF), Look.corner)
                .clickable { onMorseMode(!state.morseMode) }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun Peers(state: WalkieState, onOpenHistory: (Int) -> Unit, onToggleMute: (Int) -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(
            if (state.connected) "ON THIS CHANNEL  ${state.peers.size}" else "NOT CONNECTED",
            color = Look.muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = Look.gap, end = Look.gap, top = 10.dp, bottom = 4.dp),
        )
        if (state.suggestJoinCode) {
            Text(
                "Nobody here yet. If others are on this channel but don't show up, the network may be blocking " +
                    "automatic discovery. Use Join Code to connect directly.",
                color = Look.muted,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = Look.gap, vertical = 6.dp),
            )
        }
        for (peer in state.peers) {
            PeerRow(peer, onOpenHistory = { onOpenHistory(peer.id) }, onToggleMute = { onToggleMute(peer.id) })
        }
    }
}

/**
 * Talking light, name (lit while keying), their Morse, muted mark and ping.
 * Tapping their Morse opens its history (only if there is any); holding anywhere mutes their beep.
 */
@Composable
private fun PeerRow(peer: PeerView, onOpenHistory: () -> Unit, onToggleMute: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val currentPeer by rememberUpdatedState(peer)
    val currentOnOpen by rememberUpdatedState(onOpenHistory)
    val currentOnToggleMute by rememberUpdatedState(onToggleMute)
    val morseBounds = remember { arrayOf(Rect.Zero) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 0.5.dp, color = Look.line)
            // Padding first, so tap positions line up with the Morse text's bounds.
            .padding(horizontal = Look.gap, vertical = 12.dp)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { at -> if (currentPeer.hasMorseHistory && morseBounds[0].contains(at)) currentOnOpen() },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnToggleMute()
                    },
                )
            },
    ) {
        Text(if (peer.talking) "●" else "○", color = if (peer.talking) Look.talkingLight else Look.muted, fontSize = 14.sp)
        Text(
            peer.name.ifBlank { "…" },
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(Look.corner)
                .background(if (peer.keying) Look.morse else Color.Transparent)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
            when {
                peer.morse.isNotEmpty() -> peer.morse
                peer.hasMorseHistory -> "history ›"
                else -> ""
            },
            color = if (peer.morse.isNotEmpty()) Look.morseText else Look.muted,
            fontFamily = Look.mono,
            fontSize = if (peer.morse.isNotEmpty()) 15.sp else 12.sp,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            modifier = Modifier.weight(1f).onGloballyPositioned { morseBounds[0] = it.boundsInParent() },
        )
        if (peer.muted) Text("muted", color = Look.muted, fontSize = 12.sp)
        peer.pingMs?.let { Text("$it ms", color = Look.muted, fontSize = 12.sp) }
    }
}

// ---- Dialogs ----

@Composable
private fun RenameDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Look.corner,
        title = { Text("Change callsign") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(Names.MAX_LENGTH) },
                singleLine = true,
                shape = Look.corner,
                supportingText = { Text("${text.length}/${Names.MAX_LENGTH}") },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = Names.clean(text).isNotEmpty(), shape = Look.corner) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss, shape = Look.corner) { Text("Cancel") } },
    )
}

@Composable
private fun JoinCodeDialog(state: WalkieState, onJoin: (String) -> JoinCode.Result, onDismiss: () -> Unit) {
    var letters by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    val complete = letters.length == JoinCode.LETTERS
    val submit = {
        when (onJoin(letters)) {
            is JoinCode.Result.Valid -> onDismiss()
            JoinCode.Result.Typo -> problem = "That code has a typo. Check each letter."
            JoinCode.Result.Invalid -> problem = "That isn't a join code."
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Look.corner,
        title = { Text("Join Code") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Your join code for channel ${state.channel}:")
                Text(state.joinCode ?: "none (not on a network)", fontFamily = Look.mono, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Have someone else's code? Enter it to join them:")
                CodeEntry(
                    letters,
                    onChange = {
                        letters = it
                        problem = null
                    },
                    onDone = { if (complete) submit() },
                    error = problem != null,
                )
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, enabled = complete, shape = Look.corner) { Text("Join") }
        },
        dismissButton = { TextButton(onClick = onDismiss, shape = Look.corner) { Text("Close") } },
    )
}

/**
 * Nine letter places in three groups, with the two dashes always shown between
 * them. You type plain letters (anything else is ignored); a thin bar marks
 * where the next one goes.
 */
@Composable
private fun CodeEntry(letters: String, onChange: (String) -> Unit, onDone: () -> Unit, error: Boolean) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // The field keeps exactly what the keyboard sent, composing state included, unless something has to be
    // dropped. Rewriting it on every key (even just to capitalize) makes keyboards like SwiftKey lose
    // track and ignore presses.
    var field by remember { mutableStateOf(TextFieldValue(letters, TextRange(letters.length))) }
    BasicTextField(
        value = field,
        onValueChange = { typed ->
            val clean = typed.text.filter { it.uppercaseChar() in 'A'..'Z' }.take(JoinCode.LETTERS)
            field = if (clean == typed.text) typed else TextFieldValue(clean, TextRange(clean.length))
            onChange(clean.uppercase())
        },
        singleLine = true,
        // A password-style keyboard turns off predictions and word composing, which a code doesn't want.
        // Nothing is hidden: the letters are drawn below, not by the field.
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { onDone() }),
        modifier = Modifier.focusRequester(focus),
        // The typed text itself isn't drawn; the places below show it.
        decorationBox = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(Look.corner)
                    .background(Look.display)
                    .border(1.dp, if (error) MaterialTheme.colorScheme.error else Look.control, Look.corner)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                for (i in 0 until JoinCode.LETTERS) {
                    if (i == 3 || i == 6) Text("-", fontFamily = Look.mono, fontSize = 24.sp, color = Look.muted)
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.width(24.dp).height(36.dp)) {
                        val letter = letters.getOrNull(i)
                        if (letter != null) {
                            Text("$letter", fontFamily = Look.mono, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Color.White)
                        } else if (i == letters.length) {
                            Box(Modifier.width(2.dp).height(26.dp).background(Look.morseText))
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun SettingsDialog(state: WalkieState, onOneTalker: (Boolean) -> Unit, onConnection: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Look.corner,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("One talker at a time")
                        Text("Hear only whoever started first", color = Look.muted, fontSize = 12.sp)
                    }
                    Switch(checked = state.oneTalkerAtATime, onCheckedChange = onOneTalker)
                }
                Text(
                    if (state.connected) "Disconnect" else "Connect",
                    color = Look.controlText,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(Look.corner)
                        .background(Look.control)
                        .clickable(onClick = onConnection)
                        .padding(vertical = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shape = Look.corner) { Text("Close") } },
    )
}

@Composable
private fun HistoryDialog(name: String, history: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = Look.corner,
        title = { Text("Morse from $name") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (message in history) Text(message, fontFamily = Look.mono)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shape = Look.corner) { Text("Close") } },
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
