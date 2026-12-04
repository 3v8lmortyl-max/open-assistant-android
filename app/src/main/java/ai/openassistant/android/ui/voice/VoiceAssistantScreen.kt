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
import ai.openassistant.android.ui.theme.AppIcons
import ai.openassistant.android.ui.theme.AppTheme
import ai.openassistant.android.ui.theme.AssistantOrb
import ai.openassistant.android.ui.theme.AuroraBackground
import ai.openassistant.android.ui.theme.Brand
import ai.openassistant.android.ui.theme.BrandMark
import ai.openassistant.android.ui.theme.GlassCard
import ai.openassistant.android.ui.theme.GlassIconButton
import ai.openassistant.android.ui.theme.OrbMode
import ai.openassistant.android.ui.theme.ToggleChip
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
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
import androidx.compose.runtime.DisposableEffect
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
    val lastTiming by viewModel.lastTiming.collectAsStateWithLifecycle()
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
    // Leaving the tab (Agent, Account) stops listening and speech, as the old "Agent" button did.
    DisposableEffect(Unit) { onDispose { viewModel.stop() } }

    VoiceAssistantContent(
        state = state,
        servedModel = servedModel,
        lastTiming = lastTiming,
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
internal fun VoiceAssistantContent(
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
    /** How fast the last reply started ("instant", "1.2 s to first word"). */
    lastTiming: String? = null,
) {
    val empty = state.turns.isEmpty() && state.partialTranscript.isBlank() && state.pendingUserText.isNullOrBlank() && state.responseText.isBlank()
    AuroraBackground {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark()
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Open Assistant", style = MaterialTheme.typography.titleLarge)
                    Text(
                        listOfNotNull("ChatGPT plan", servedModel, lastTiming).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                if (state.turns.isNotEmpty() && !state.phase.isActive) {
                    GlassIconButton(AppIcons.Clear, "Clear conversation", onClear, size = 42.dp)
                }
            }

            if (empty) {
                Greeting(modifier = Modifier.weight(1f).fillMaxWidth())
            } else {
                Conversation(state = state, modifier = Modifier.weight(1f).fillMaxWidth())
            }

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

            ControlDock(state = state, large = empty, onMic = onMic, onStop = onStop, onHandsFreeChange = onHandsFreeChange, onVoiceInterruptChange = onVoiceInterruptChange)
        }
    }
}

@Composable
private fun Greeting(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("How can I help?", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Tap the orb and talk. Interrupt me any time.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ControlDock(
    state: ConversationState,
    large: Boolean,
    onMic: () -> Unit,
    onStop: () -> Unit,
    onHandsFreeChange: (Boolean) -> Unit,
    onVoiceInterruptChange: (Boolean) -> Unit,
) {
    val orbSize by animateDpAsState(if (large) 230.dp else 128.dp, tween(450), label = "orbSize")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AnimatedContent(targetState = statusText(state), transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }, label = "status") { text ->
            Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        interruptionText(state)?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, textAlign = TextAlign.Center)
        }
        // The Stop button sits on the orb's edge, so the chip row below never has to make room for it.
        Box(Modifier.size(orbSize + 24.dp), contentAlignment = Alignment.Center) {
            MicOrb(phase = state.phase, level = state.inputLevel, size = orbSize, onClick = onMic)
            androidx.compose.animation.AnimatedVisibility(
                visible = state.phase.isActive,
                modifier = Modifier.align(Alignment.BottomEnd),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
            ) {
                GlassIconButton(AppIcons.Stop, "Stop", onStop, size = 46.dp, tint = MaterialTheme.colorScheme.error)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToggleChip("Hands-free", state.handsFree, onHandsFreeChange)
            ToggleChip("Voice interrupt", state.voiceInterruptEnabled, onVoiceInterruptChange)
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

    LazyColumn(modifier = modifier, state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    val x = AppTheme.extras
    if (bubble.fromUser) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp)
            Box(
                Modifier
                    .widthIn(max = 300.dp)
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(Brand.Sky.copy(alpha = 0.9f), Brand.Violet.copy(alpha = 0.9f))))
                    .padding(horizontal = 16.dp, vertical = 11.dp),
            ) {
                Text(
                    bubble.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                    fontStyle = if (bubble.live) FontStyle.Italic else FontStyle.Normal,
                )
            }
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.padding(top = 6.dp).size(26.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Brand.Cyan, Brand.Violet))),
            )
            Spacer(Modifier.width(10.dp))
            val shape = RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 22.dp)
            Column(
                Modifier
                    .widthIn(max = 300.dp)
                    .clip(shape)
                    .background(x.glass)
                    .border(1.dp, x.glassBorder, shape)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
            ) {
                Text(bubble.text, style = MaterialTheme.typography.bodyLarge)
                if (bubble.interrupted) {
                    Text("Interrupted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
private fun MicOrb(phase: VoicePhase, level: Float, size: Dp, onClick: () -> Unit) {
    val mode = when (phase) {
        VoicePhase.Listening -> OrbMode.Listening
        VoicePhase.Processing -> OrbMode.Thinking
        VoicePhase.Speaking -> OrbMode.Speaking
        VoicePhase.Error -> OrbMode.Error
        else -> OrbMode.Idle
    }
    val description = when (phase) {
        VoicePhase.Listening -> "Finish speaking"
        VoicePhase.Processing, VoicePhase.Speaking -> "Interrupt and speak"
        else -> "Start talking"
    }
    AssistantOrb(
        mode = mode,
        level = level,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        if (phase == VoicePhase.Idle || phase == VoicePhase.Interrupted) {
            Icon(AppIcons.Mic, contentDescription = null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(size * 0.2f))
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
    GlassCard(Modifier.fillMaxWidth(), tint = MaterialTheme.colorScheme.error.copy(alpha = 0.14f), contentPadding = 14.dp) {
        Text(error.message, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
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
