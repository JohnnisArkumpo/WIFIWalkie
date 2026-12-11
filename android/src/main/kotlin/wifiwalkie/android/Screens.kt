package wifiwalkie.android

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import wifiwalkie.core.Channels
import wifiwalkie.core.Names
import wifiwalkie.core.PeerInfo

/** Shows the start screen, or the call screen while on a channel. */
@Composable
fun WalkieApp(viewModel: WalkieViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Only an Activity can ask for a permission, so this one lives here. After it's granted, the next hold talks.
    val askForMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val onTalk: (Boolean) -> Unit = { on ->
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (on && !allowed) askForMicrophone.launch(Manifest.permission.RECORD_AUDIO) else viewModel.setTalking(on)
    }
    if (state.onCall) {
        CallScreen(
            state,
            onTalk = onTalk,
            onSignal = viewModel::setLocalSignal,
            onOneTalkerChanged = viewModel::setOneTalkerAtATime,
            onLeave = viewModel::leave,
        )
    } else {
        StartScreen(
            state,
            joinCode = remember(state.channel) { viewModel.joinCode(state.channel) },
            onNameChanged = viewModel::setName,
            onChannelChanged = viewModel::setChannel,
            onStart = viewModel::start,
        )
    }
}

@Composable
fun StartScreen(
    state: WalkieViewModel.State,
    joinCode: String?,
    onNameChanged: (String) -> Unit,
    onChannelChanged: (Int) -> Unit,
    onStart: (joinText: String) -> Unit,
) {
    var joinText by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Wi-fi Walkie", style = MaterialTheme.typography.headlineMedium)
        OutlinedTextField(
            value = state.name,
            onValueChange = onNameChanged,
            label = { Text("Your name") },
            singleLine = true,
            supportingText = { Text("${state.name.length}/${Names.MAX_LENGTH}") },
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Channel", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledTonalButton(onClick = { onChannelChanged(wrap(state.channel - 1)) }) { Text("−", fontSize = 24.sp) }
            Text(
                "${state.channel}",
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(96.dp),
                textAlign = TextAlign.Center,
            )
            FilledTonalButton(onClick = { onChannelChanged(wrap(state.channel + 1)) }) { Text("+", fontSize = 24.sp) }
        }
        Text(
            "Your join code: ${joinCode ?: "none (not on a network)"}",
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "Others on this Wi-Fi find you automatically. If they can't, read them your join code.",
            style = MaterialTheme.typography.bodySmall,
        )

        OutlinedTextField(
            value = joinText,
            onValueChange = { joinText = it },
            label = { Text("Join with a code (optional)") },
            placeholder = { Text("KQM-TRB-XAZ") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { onStart(joinText) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (joinText.isBlank()) "Go to channel ${state.channel}" else "Join")
        }
        if (state.error != null) Text(state.error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun CallScreen(
    state: WalkieViewModel.State,
    onTalk: (Boolean) -> Unit,
    onSignal: (Boolean) -> Unit,
    onOneTalkerChanged: (Boolean) -> Unit,
    onLeave: () -> Unit,
) {
    // The whole screen turns white while anyone sends Morse.
    val anyoneKeying = state.keyingPeers.isNotEmpty()
    val background = if (anyoneKeying) Color.White else Color(0xFF121212)
    val foreground = if (anyoneKeying) Color.Black else Color.White

    BackHandler(onBack = onLeave)
    KeepScreenOn()

    Column(
        modifier = Modifier.fillMaxSize().background(background).safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Channel ${state.channel}", color = foreground, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onLeave) { Text("Leave", color = foreground) }
        }

        val talkers = namesOf(state.peers, state.talkingPeers)
        when {
            state.peers.isEmpty() -> Text("Waiting for others on this channel…", color = foreground)
            talkers != null -> Text(
                "$talkers TALKING",
                color = Color.Black,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(PEER_TALKING_COLOR).padding(horizontal = 12.dp, vertical = 4.dp),
            )
            else -> Text("${state.peers.size} here", color = foreground)
        }
        PeerList(state, foreground, Modifier.heightIn(max = 140.dp))

        HoldArea(
            text = when {
                state.talking -> "TALKING…"
                state.talkBlocked -> "WAIT, SOMEONE'S TALKING"
                else -> "HOLD TO TALK"
            },
            color = when {
                state.talking -> Color(0xFF2E7D32)
                state.talkBlocked -> Color(0xFF616161)
                else -> Color(0xFF43A047)
            },
            onHold = onTalk,
            modifier = Modifier.weight(2f),
        )
        HoldArea(
            text = if (state.localOn) "SENDING…" else "HOLD FOR MORSE",
            color = if (state.localOn) Color(0xFFE0943A) else Color(0xFF3F89CA),
            onHold = onSignal,
            modifier = Modifier.weight(1f),
        )
        if (state.morseLines.isNotEmpty()) {
            Column {
                for (line in state.morseLines) Text(line, color = foreground, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("One talker at a time", color = foreground, modifier = Modifier.weight(1f))
            Switch(checked = state.oneTalkerAtATime, onCheckedChange = onOneTalkerChanged)
        }
        if (state.error != null) Text(state.error, color = MaterialTheme.colorScheme.error)
    }
}

/** Everyone else on the channel: a light for talking or Morse, the name, and the ping. */
@Composable
private fun PeerList(state: WalkieViewModel.State, foreground: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (peer in state.peers) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (dot, dotColor) = when (peer.id) {
                    in state.talkingPeers -> "●" to Color(0xFF43A047)
                    in state.keyingPeers -> "●" to Color(0xFF3F89CA)
                    else -> "○" to Color(0xFF9E9E9E)
                }
                Text(dot, color = dotColor, fontSize = 18.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    peer.name.ifBlank { "…" },
                    color = foreground,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                peer.pingMs?.let { Text("$it ms", color = Color(0xFF9E9E9E)) }
            }
        }
    }
}

/** A big button that reports true when a finger goes down on it and false when it lifts. */
@Composable
private fun HoldArea(text: String, color: Color, onHold: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val currentOnHold by rememberUpdatedState(onHold)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(color)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    currentOnHold(true)
                    tryAwaitRelease()
                    currentOnHold(false)
                })
            },
    ) {
        Text(text, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(8.dp))
    }
}

/** "Alice and Bob", or null if nobody in [ids] is here. */
private fun namesOf(peers: List<PeerInfo>, ids: Set<Int>): String? {
    val names = peers.filter { it.id in ids }.map { it.name.ifBlank { "Someone" } }
    return when (names.size) {
        0 -> null
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }
}

/** Channels go round: down from the first is the last. */
private fun wrap(channel: Int): Int = when {
    channel < Channels.FIRST -> Channels.LAST
    channel > Channels.LAST -> Channels.FIRST
    else -> channel
}

private val PEER_TALKING_COLOR = Color(0xFFA5D6A7)

/** Keeps the display on while this screen is showing, so a long conversation isn't interrupted. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
