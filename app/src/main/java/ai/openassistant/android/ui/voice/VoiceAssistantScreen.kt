package ai.openassistant.android.ui.voice

import ai.openassistant.android.voice.engine.ChatTurn
import ai.openassistant.android.voice.engine.ConversationState
import ai.openassistant.android.voice.engine.VoiceError
import ai.openassistant.android.voice.engine.VoicePhase
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun VoiceAssistantScreen(
    onOpenAccount: () -> Unit,
    onOpenAgent: () -> Unit = {},
    viewModel: VoiceViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val servedModel by viewModel.servedModel.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var permanentlyDenied by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            permanentlyDenied = context.findActivity()?.let {
                !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO)
            } ?: false
        }
        viewModel.onPermissionResult(granted)
    }
    val requestMic = {
        if (context.hasMicPermission()) {
            viewModel.onMicPressed(hasPermission = true)
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onAppBackgrounded() }

    VoiceAssistantContent(
        state = state,
        servedModel = servedModel,
        permanentlyDenied = permanentlyDenied,
        onMic = requestMic,
        onStop = viewModel::stop,
        onHandsFreeChange = viewModel::setHandsFree,
        onVoiceInterruptChange = viewModel::setVoiceInterrupt,
        onClear = viewModel::clearConversation,
        onDismissError = viewModel::dismissError,
        onOpenAccount = onOpenAccount,
        onOpenAgent = { viewModel.stop(); onOpenAgent() },
        onOpenAppSettings = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            )
        },
    )
}

@Composable
private fun VoiceAssistantContent(
    state: ConversationState,
    servedModel: String?,
    permanentlyDenied: Boolean,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onHandsFreeChange: (Boolean) -> Unit,
    onVoiceInterruptChange: (Boolean) -> Unit,
    onClear: () -> Unit,
    onDismissError: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenAgent: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Open Assistant", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Using ChatGPT plan" + (servedModel?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (state.turns.isNotEmpty() && !state.phase.isActive) {
                    TextButton(onClick = onClear) { Text("Clear") }
                }
                TextButton(onClick = onOpenAgent) { Text("Agent") }
                TextButton(onClick = onOpenAccount) { Text("Account") }
            }

            Conversation(state = state, modifier = Modifier.weight(1f).fillMaxWidth())

            state.error?.let { error ->
                ErrorCard(
                    error = error,
                    permanentlyDenied = permanentlyDenied,
                    onRetry = onMic,
                    onDismiss = onDismissError,
                    onOpenAccount = onOpenAccount,
                    onOpenAppSettings = onOpenAppSettings,
                )
            }

            Text(
                text = statusText(state),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            interruptionText(state)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Switch(checked = state.handsFree, onCheckedChange = onHandsFreeChange)
                    Text("Hands-free", style = MaterialTheme.typography.labelSmall)
                }
                MicButton(phase = state.phase, level = state.inputLevel, onClick = onMic)
                Column(modifier = Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledTonalButton(onClick = onStop, enabled = state.phase.isActive) { Text("Stop") }
                    Switch(checked = state.voiceInterruptEnabled, onCheckedChange = onVoiceInterruptChange)
                    Text("Voice interrupt", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun Conversation(state: ConversationState, modifier: Modifier) {
    val listState = rememberLazyListState()
    val liveUser = when (state.phase) {
        VoicePhase.Listening -> state.partialTranscript.takeIf { it.isNotBlank() }
        else -> state.pendingUserText
    }
    val liveAssistant = state.responseText.takeIf { it.isNotBlank() }
    val itemCount = state.turns.size + (if (liveUser != null) 1 else 0) + (if (liveAssistant != null) 1 else 0)

    LaunchedEffect(itemCount, state.responseText.length, state.partialTranscript.length) {
        if (itemCount > 0) listState.animateScrollToItem(itemCount - 1)
    }

    if (itemCount == 0) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                "Tap the microphone and start talking.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(modifier = modifier, state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(state.turns.flatMap(::bubblesFor)) { bubble -> MessageBubble(bubble) }
        if (liveUser != null) {
            item(key = "live-user") {
                MessageBubble(Bubble(liveUser, fromUser = true, live = state.phase == VoicePhase.Listening))
            }
        }
        if (liveAssistant != null) {
            item(key = "live-assistant") { MessageBubble(Bubble(liveAssistant, fromUser = false, live = true)) }
        }
    }
}

private data class Bubble(val text: String, val fromUser: Boolean, val live: Boolean = false, val interrupted: Boolean = false)

private fun bubblesFor(turn: ChatTurn): List<Bubble> = buildList {
    add(Bubble(turn.user, fromUser = true))
    if (turn.assistant.isNotBlank()) add(Bubble(turn.assistant, fromUser = false, interrupted = turn.interrupted))
}

@Composable
private fun MessageBubble(bubble: Bubble) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = if (bubble.fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (bubble.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    bubble.text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = if (bubble.live && bubble.fromUser) FontStyle.Italic else FontStyle.Normal,
                )
                if (bubble.interrupted) {
                    Text("Interrupted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
private fun MicButton(phase: VoicePhase, level: Float, onClick: () -> Unit) {
    val ringScale by animateFloatAsState(
        targetValue = if (phase == VoicePhase.Listening) 1f + 0.35f * level else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "micLevel",
    )
    val colors = MaterialTheme.colorScheme
    val (ring, core, content) = when (phase) {
        VoicePhase.Listening -> Triple(colors.primary.copy(alpha = 0.25f), colors.primary, colors.onPrimary)
        VoicePhase.Speaking -> Triple(colors.tertiary.copy(alpha = 0.25f), colors.tertiary, colors.onTertiary)
        VoicePhase.Processing -> Triple(colors.secondary.copy(alpha = 0.2f), colors.secondary, colors.onSecondary)
        else -> Triple(Color.Transparent, colors.primaryContainer, colors.onPrimaryContainer)
    }
    val description = when (phase) {
        VoicePhase.Listening -> "Finish speaking"
        VoicePhase.Processing, VoicePhase.Speaking -> "Interrupt and speak"
        else -> "Start talking"
    }
    Box(modifier = Modifier.size(132.dp), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.size(112.dp).scale(ringScale).clip(CircleShape).background(ring))
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(core)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            if (phase == VoicePhase.Processing) {
                CircularProgressIndicator(color = content, modifier = Modifier.size(40.dp))
            } else {
                Icon(MicIcon, contentDescription = null, tint = content, modifier = Modifier.size(44.dp))
            }
        }
    }
}

@Composable
private fun ErrorCard(
    error: VoiceError,
    permanentlyDenied: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(error.message, color = MaterialTheme.colorScheme.onErrorContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (error.kind) {
                    VoiceError.Kind.MicrophonePermission -> if (permanentlyDenied) {
                        TextButton(onClick = onOpenAppSettings) { Text("Open settings") }
                    } else {
                        TextButton(onClick = onRetry) { Text("Allow microphone") }
                    }
                    VoiceError.Kind.AuthRequired -> TextButton(onClick = onOpenAccount) { Text("Reconnect") }
                    VoiceError.Kind.RecognitionUnavailable -> Unit
                    else -> TextButton(onClick = onRetry) { Text("Try again") }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

private fun statusText(state: ConversationState): String = when (state.phase) {
    VoicePhase.Idle -> if (state.turns.isEmpty()) "Ready" else "Tap to continue"
    VoicePhase.Listening -> "Listening…"
    VoicePhase.Processing -> "Thinking…"
    VoicePhase.Speaking -> "Speaking…"
    VoicePhase.Interrupted -> "Interrupted"
    VoicePhase.Error -> "Something went wrong"
}

private fun interruptionText(state: ConversationState): String? {
    if (state.voiceInterruptEnabled && !state.voiceInterruptAvailable && state.phase.isActive) {
        return "Voice interrupt paused for this reply — tap the mic to interrupt"
    }
    val m = state.lastInterruption ?: return null
    return if (m.falseTrigger) {
        "Last interruption: no speech heard, reply resumed"
    } else {
        "Last interruption: speech stopped in ${m.stopLatencyMs} ms" +
            (m.cancelLatencyMs?.let { ", request cancelled after $it ms" } ?: "")
    }
}

private fun Context.hasMicPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Material "mic" glyph (Apache 2.0), built locally to avoid the large icons artifact. */
private val MicIcon: ImageVector = ImageVector.Builder(
    name = "Mic", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
).addPath(
    pathData = PathParser().parsePathString(
        "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
            "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28" +
            "c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"
    ).toNodes(),
    fill = SolidColor(Color.Black),
).build()
