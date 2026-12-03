package ai.openassistant.android.ui.agent

import ai.openassistant.android.agent.action.ActionStatus
import ai.openassistant.android.agent.routines.Routine
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.AuditEntry
import ai.openassistant.android.agent.task.StepRecord
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskSnapshot
import ai.openassistant.android.agent.task.TaskState
import ai.openassistant.android.ui.theme.AppIcons
import ai.openassistant.android.ui.theme.AppTheme
import ai.openassistant.android.ui.theme.AssistantOrb
import ai.openassistant.android.ui.theme.AuroraBackground
import ai.openassistant.android.ui.theme.Brand
import ai.openassistant.android.ui.theme.GlassCard
import ai.openassistant.android.ui.theme.GlassIconButton
import ai.openassistant.android.ui.theme.GradientButton
import ai.openassistant.android.ui.theme.OrbMode
import ai.openassistant.android.ui.theme.SectionLabel
import ai.openassistant.android.ui.theme.StatusPill
import ai.openassistant.android.ui.theme.TimelineRow
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun AgentScreen(viewModel: AgentViewModel = viewModel()) {
    val task by viewModel.task.collectAsStateWithLifecycle()
    val approval by viewModel.pendingApproval.collectAsStateWithLifecycle()
    val enabled by viewModel.serviceEnabled.collectAsStateWithLifecycle()
    val audit by viewModel.auditTrail.collectAsStateWithLifecycle()
    val listening by viewModel.listening.collectAsStateWithLifecycle()
    val heard by viewModel.heard.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()
    val teach by viewModel.teach.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.listen() else viewModel.onMicrophonePermissionDenied()
    }
    var goal by rememberSaveable { mutableStateOf("") }
    var showLog by rememberSaveable { mutableStateOf(false) }
    val running = task?.state?.isTerminal == false || teach is TeachState.Recording || teach is TeachState.Testing
    // What was heard fills the box, so the user sees it (and a misheard word is visible before it matters).
    LaunchedEffect(heard) { if (heard.isNotBlank()) goal = heard }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.cancelListening() }
    // Switching tabs stops listening, as the old Back button did.
    DisposableEffect(Unit) { onDispose { viewModel.cancelListening() } }

    val onSpeak = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted || listening) viewModel.listen() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    AuroraBackground {
        LazyColumn(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(Brand.Cyan, Brand.Violet))),
                        contentAlignment = Alignment.Center,
                    ) { Icon(AppIcons.Bolt, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Agent", style = MaterialTheme.typography.headlineSmall)
                        Text("Tasks on your phone, with your approval", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill(
                        if (enabled) "Screen access" else "Access off",
                        if (enabled) AppTheme.extras.success else AppTheme.extras.warning,
                    )
                }
            }
            if (!enabled) {
                item {
                    Disclosure(onEnable = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
                }
            }
            item {
                Composer(
                    goal = goal,
                    onGoalChange = { goal = it },
                    enabled = enabled,
                    running = running,
                    listening = listening,
                    teaching = teach is TeachState.Recording,
                    waiting = task?.state == TaskState.Waiting,
                    onSpeak = onSpeak,
                    onStart = { viewModel.submit(goal) },
                    onTeach = { viewModel.startTeaching(goal.takeIf { it.isNotBlank() }) },
                    onStop = viewModel::cancel,
                    onTakeOver = viewModel::takeOver,
                    onResume = viewModel::resume,
                )
            }
            voiceError?.let { message ->
                item {
                    GlassCard(Modifier.fillMaxWidth(), tint = MaterialTheme.colorScheme.error.copy(alpha = 0.14f), contentPadding = 14.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = viewModel::dismissVoiceError) { Text("OK") }
                        }
                    }
                }
            }
            if (teach != TeachState.Idle) {
                item {
                    TeachCard(
                        teach,
                        onDone = viewModel::finishTeaching,
                        onCancel = viewModel::cancelTeaching,
                        onSaveAnyway = viewModel::saveUnsaved,
                        onDismiss = viewModel::dismissTeach,
                    )
                }
            }
            task?.let { t -> item { TaskCard(t) } }

            item {
                SectionLabel("Learned tasks") {
                    if (routines.isNotEmpty()) Text("${routines.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (routines.isEmpty()) {
                item { EmptyRoutines() }
            } else {
                items(routines, key = { it.id }) { r ->
                    RoutineCard(r, enabled = enabled && !running, onRun = { viewModel.runRoutine(r) }, onDelete = { viewModel.deleteRoutine(r) })
                }
            }

            item {
                SectionLabel("Activity") {
                    TextButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Hide log" else "Show log") }
                }
            }
            if (showLog) {
                item {
                    GlassCard(Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        if (audit.isEmpty()) {
                            Text("Nothing yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        audit.forEach { AuditRow(it) }
                    }
                }
                item {
                    TextButton(onClick = viewModel::clearMemory) {
                        Text("Forget everything the agent learned", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    approval?.let { request -> ApprovalDialog(request) { decision -> viewModel.answer(request, decision) } }
}

@Composable
private fun Composer(
    goal: String,
    onGoalChange: (String) -> Unit,
    enabled: Boolean,
    running: Boolean,
    listening: Boolean,
    teaching: Boolean,
    waiting: Boolean,
    onSpeak: () -> Unit,
    onStart: () -> Unit,
    onTeach: () -> Unit,
    onStop: () -> Unit,
    onTakeOver: () -> Unit,
    onResume: () -> Unit,
) {
    GlassCard(Modifier.fillMaxWidth().animateContentSize(), contentPadding = 14.dp) {
        TextField(
            value = goal,
            onValueChange = onGoalChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Ask me to do something… e.g. “Which Wi‑Fi am I on?”") },
            enabled = !running,
            minLines = 2,
            shape = MaterialTheme.shapes.medium,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
            textStyle = MaterialTheme.typography.bodyLarge,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // While teaching, the mic takes "done" or "cancel".
            val micEnabled = enabled && (!running || listening || teaching)
            if (listening) {
                AssistantOrb(OrbMode.Listening, 0.5f, Modifier.size(48.dp))
            }
            GlassIconButton(
                AppIcons.Mic,
                if (listening) "Finish speaking" else if (teaching) "Say done" else "Speak a task",
                onSpeak,
                enabled = micEnabled,
                tint = if (listening) Brand.Cyan else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            if (running) {
                if (waiting) {
                    GradientButton("Resume", onResume, icon = AppIcons.Play)
                } else if (!teaching) {
                    GlassIconButton(AppIcons.Hand, "Take over", onTakeOver)
                }
                GlassIconButton(AppIcons.Stop, "Stop", onStop, tint = MaterialTheme.colorScheme.error)
            } else {
                GlassIconButton(AppIcons.School, "Teach a task", onTeach, enabled = enabled, tint = Brand.Amber)
                GradientButton("Run", onStart, icon = AppIcons.Play, enabled = enabled && goal.isNotBlank())
            }
        }
        if (listening) {
            Text("Listening… tap the mic when you're done", style = MaterialTheme.typography.labelMedium, color = Brand.Cyan)
        }
    }
}

@Composable
private fun Disclosure(onEnable: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), tint = AppTheme.extras.warning.copy(alpha = 0.12f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Shield, null, tint = AppTheme.extras.warning, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text("Screen access is off", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "To do tasks for you, Open Assistant uses an Android accessibility service. While a task you start is running it reads " +
                "the text and buttons on your screen and taps, types and scrolls. The screen text is sent to your ChatGPT account only " +
                "during that task. It never reads or types passwords, asks before sending, paying, posting or deleting anything, and " +
                "shows a Stop banner whenever it is in control. When you teach it a task, it notes the buttons you tap and what you " +
                "type until you tap Done on the red Teaching banner, and keeps the learned task only on this phone. You can turn it off at any time.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GradientButton("Open accessibility settings", onEnable, Modifier.fillMaxWidth())
    }
}

@Composable
private fun TeachCard(
    teach: TeachState,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onSaveAnyway: () -> Unit,
    onDismiss: () -> Unit,
) {
    val rec = AppTheme.extras.recording
    val pulse by rememberInfiniteTransition(label = "rec").animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "recDot")
    GlassCard(
        Modifier.fillMaxWidth(),
        tint = if (teach is TeachState.Recording) rec.copy(alpha = 0.14f) else Brand.Amber.copy(alpha = 0.10f),
    ) {
        when (teach) {
            TeachState.Idle -> Unit
            TeachState.AskingName -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.School, null, tint = Brand.Amber, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Teach mode", style = MaterialTheme.typography.titleMedium)
                }
                Text("What should I call this task? Say it, or type it above and tap Teach.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
            is TeachState.Recording -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).alpha(pulse).clip(CircleShape).background(rec))
                    Spacer(Modifier.width(10.dp))
                    Text("Learning", style = MaterialTheme.typography.labelLarge, color = rec)
                    Spacer(Modifier.weight(1f))
                    Text("${teach.steps}", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(4.dp))
                    Text("steps", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("“${teach.name}”", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Do the task now, the way you always do. I only note what you tap and type; passwords are never recorded. " +
                        "Tap Done on the red banner when you've finished.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GradientButton("Done", onDone, icon = AppIcons.Check, colors = listOf(rec, Brand.Magenta))
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
            }
            is TeachState.Testing -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistantOrb(OrbMode.Thinking, 0f, Modifier.size(44.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Trying it once", style = MaterialTheme.typography.titleMedium)
                        Text("“${teach.name}”", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
            }
            is TeachState.Finished -> {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        if (teach.unsaved == null) AppIcons.Check else AppIcons.Close, null,
                        tint = if (teach.unsaved == null) AppTheme.extras.success else AppTheme.extras.warning,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(teach.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (teach.unsaved != null) TextButton(onClick = onSaveAnyway) { Text("Save anyway") }
                    TextButton(onClick = onDismiss) { Text("OK") }
                }
            }
        }
    }
}

@Composable
private fun TaskCard(t: TaskSnapshot) {
    var expanded by rememberSaveable(t.taskId) { mutableStateOf(true) }
    val (color, mode) = stateLook(t.state)
    GlassCard(Modifier.fillMaxWidth().animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistantOrb(mode, 0f, Modifier.size(46.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                StatusPill(t.state.label(), color, pulsing = !t.state.isTerminal)
                Spacer(Modifier.size(4.dp))
                Text(t.goal, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!t.state.isTerminal) LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
        Text(t.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        t.answer?.let { answer ->
            Box(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                    .background(Brush.linearGradient(listOf(Brand.Cyan.copy(alpha = 0.14f), Brand.Violet.copy(alpha = 0.14f))))
                    .padding(14.dp),
            ) { Text(answer, style = MaterialTheme.typography.bodyLarge) }
        }
        if (t.steps.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${t.steps.size} steps", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide" else "Show") }
            }
            AnimatedVisibility(expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Column {
                    t.steps.forEachIndexed { i, s -> StepRow(s, last = i == t.steps.lastIndex) }
                }
            }
        }
    }
}

@Composable
private fun StepRow(s: StepRecord, last: Boolean) {
    val x = AppTheme.extras
    val (outcome, color) = s.result?.let { r ->
        when (r.status) {
            ActionStatus.Succeeded -> "verified" to x.success
            ActionStatus.NoEffect -> "no effect" to x.warning
            else -> (r.status.name.lowercase() + (r.error?.let { ": $it" } ?: "")) to MaterialTheme.colorScheme.error
        }
    } ?: (s.note to MaterialTheme.colorScheme.outline)
    TimelineRow(color, last) {
        Text(TaskRunner.describe(s.action, null, forUser = false), style = MaterialTheme.typography.bodyMedium)
        Text(outcome, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (s.decision.thought.isNotBlank()) {
            Text(s.decision.thought, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EmptyRoutines() {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Brand.Amber.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { Icon(AppIcons.School, null, tint = Brand.Amber, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(12.dp))
            Text("Teach me once, I'll do it instantly", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "Say “Jarvis, turn on teach mode”, or tap the cap icon, then do a task once. Next time it runs without thinking. " +
                "Anything that sends, pays or deletes still asks you first.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RoutineCard(r: Routine, enabled: Boolean, onRun: () -> Unit, onDelete: () -> Unit) {
    val x = AppTheme.extras
    GlassCard(Modifier.fillMaxWidth(), contentPadding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(Brand.Cyan.copy(alpha = 0.25f), Brand.Violet.copy(alpha = 0.25f)))),
                contentAlignment = Alignment.Center,
            ) { Icon(AppIcons.Bolt, null, tint = Brand.Cyan, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name.replace(Routine.SLOT, "…"), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (r.slots.isNotEmpty()) {
                    Text("e.g. “${r.displayName()}”", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(8.dp))
            GlassIconButton(AppIcons.Play, "Run ${r.displayName()}", onRun, size = 44.dp, tint = Brand.Cyan, enabled = enabled)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MiniChip("${r.steps.size} steps", MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.runs > 0) MiniChip("${r.successes}/${r.runs} worked", if (r.successes == r.runs) x.success else x.warning)
                if (!r.verified) MiniChip("not tested", x.warning)
                if (r.hasRiskySteps) MiniChip("asks first", Brand.Amber)
            }
            GlassIconButton(AppIcons.Delete, "Delete ${r.displayName()}", onDelete, size = 36.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MiniChip(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.22f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun AuditRow(e: AuditEntry) {
    Text(
        "${e.event} ${e.risk?.let { "[$it] " } ?: ""}${e.detail}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ApprovalDialog(request: ApprovalRequest, onDecision: (ApprovalDecision) -> Unit) {
    AlertDialog(
        onDismissRequest = { onDecision(ApprovalDecision.Denied) },
        icon = { Icon(AppIcons.Shield, null, tint = Brand.Amber) },
        title = { Text("Allow this action?") },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(request.description, style = MaterialTheme.typography.titleMedium)
                Text(request.risk.reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Task: ${request.taskGoal}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                if (request.taintSources.isNotEmpty()) {
                    // E5: the step may have been suggested by text the user did not write.
                    Text(
                        "This task has read content from other apps (" +
                            request.taintSources.joinToString { it.name.lowercase() } +
                            "). Allow only if this is what you asked for.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { GradientButton("Allow", { onDecision(ApprovalDecision.Approved) }, colors = listOf(Brand.Amber, Brand.Magenta)) },
        dismissButton = {
            Row {
                TextButton(onClick = { onDecision(ApprovalDecision.TakeOver) }) { Text("I'll do it") }
                TextButton(onClick = { onDecision(ApprovalDecision.Denied) }) { Text("Don't") }
            }
        },
    )
}

@Composable
private fun stateLook(s: TaskState): Pair<Color, OrbMode> {
    val x = AppTheme.extras
    return when (s) {
        TaskState.Completed -> x.success to OrbMode.Speaking
        TaskState.Failed -> MaterialTheme.colorScheme.error to OrbMode.Error
        TaskState.Cancelled -> MaterialTheme.colorScheme.outline to OrbMode.Idle
        TaskState.AwaitingApproval, TaskState.Waiting -> x.warning to OrbMode.Idle
        TaskState.Planning, TaskState.Recovering -> Brand.Violet to OrbMode.Thinking
        else -> Brand.Cyan to OrbMode.Listening
    }
}

private fun TaskState.label() = when (this) {
    TaskState.Created -> "Starting"
    TaskState.Planning -> "Thinking"
    TaskState.Executing -> "Acting"
    TaskState.Verifying -> "Checking"
    TaskState.Recovering -> "Recovering"
    TaskState.AwaitingApproval -> "Waiting for your OK"
    TaskState.Waiting -> "Your turn"
    TaskState.Completed -> "Done"
    TaskState.Failed -> "Couldn't finish"
    TaskState.Cancelled -> "Stopped"
}
