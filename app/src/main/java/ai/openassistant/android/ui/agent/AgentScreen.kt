package ai.openassistant.android.ui.agent

import ai.openassistant.android.agent.action.ActionStatus
import ai.openassistant.android.agent.safety.ApprovalDecision
import ai.openassistant.android.agent.safety.ApprovalRequest
import ai.openassistant.android.agent.safety.AuditEntry
import ai.openassistant.android.agent.task.StepRecord
import ai.openassistant.android.agent.task.TaskRunner
import ai.openassistant.android.agent.task.TaskSnapshot
import ai.openassistant.android.agent.task.TaskState
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun AgentScreen(onBack: () -> Unit, viewModel: AgentViewModel = viewModel()) {
    val task by viewModel.task.collectAsStateWithLifecycle()
    val approval by viewModel.pendingApproval.collectAsStateWithLifecycle()
    val enabled by viewModel.serviceEnabled.collectAsStateWithLifecycle()
    val audit by viewModel.auditTrail.collectAsStateWithLifecycle()
    val listening by viewModel.listening.collectAsStateWithLifecycle()
    val heard by viewModel.heard.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.listen() else viewModel.onMicrophonePermissionDenied()
    }
    var goal by rememberSaveable { mutableStateOf("") }
    var showLog by rememberSaveable { mutableStateOf(false) }
    val running = task?.state?.isTerminal == false
    // What was heard fills the box, so the user sees it (and a misheard word is visible before it matters).
    LaunchedEffect(heard) { if (heard.isNotBlank()) goal = heard }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.cancelListening() }

    Surface(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("Phone agent", style = MaterialTheme.typography.titleLarge)
                        Text("Experimental · tasks you start, with your approval", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = { viewModel.cancelListening(); onBack() }) { Text("Voice") }
                }
            }
            if (!enabled) {
                item {
                    Disclosure(onEnable = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
                }
            }
            item {
                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("What should I do?") },
                    placeholder = { Text("Open settings, find Wi-Fi, and tell me which network is connected") },
                    enabled = !running,
                    minLines = 2,
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (granted || listening) viewModel.listen() else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        enabled = enabled && (!running || listening),
                    ) { Text(if (listening) "Listening… tap when done" else "Speak a task") }
                    Button(onClick = { viewModel.run(goal) }, enabled = enabled && !running && goal.isNotBlank()) { Text("Start") }
                    if (running) {
                        FilledTonalButton(onClick = viewModel::cancel) { Text("Stop") }
                        if (task?.state == TaskState.Waiting) {
                            OutlinedButton(onClick = viewModel::resume) { Text("Resume") }
                        } else {
                            OutlinedButton(onClick = viewModel::takeOver) { Text("Take over") }
                        }
                    }
                }
            }
            voiceError?.let { message ->
                item {
                    Row {
                        Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = viewModel::dismissVoiceError) { Text("OK") }
                    }
                }
            }
            task?.let { t -> item { TaskStatus(t) } }
            task?.steps?.let { steps -> items(steps, key = { it.index }) { StepRow(it) } }
            item {
                TextButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Hide activity log" else "Show activity log") }
            }
            if (showLog) {
                items(audit) { AuditRow(it) }
                item { TextButton(onClick = viewModel::clearMemory) { Text("Forget everything the agent learned") } }
            }
        }
    }

    approval?.let { request -> ApprovalDialog(request) { decision -> viewModel.answer(request, decision) } }
}

@Composable
private fun Disclosure(onEnable: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Screen access is off", style = MaterialTheme.typography.titleMedium)
            Text(
                "To do tasks for you, Open Assistant uses an Android accessibility service. While a task you start is running it reads " +
                    "the text and buttons on your screen and taps, types and scrolls. The screen text is sent to your ChatGPT account only " +
                    "during that task. It never reads or types passwords, asks before sending, paying, posting or deleting anything, and " +
                    "shows a Stop banner whenever it is in control. You can turn it off at any time.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onEnable) { Text("Open accessibility settings") }
        }
    }
}

@Composable
private fun TaskStatus(t: TaskSnapshot) {
    Card {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t.state.label(), style = MaterialTheme.typography.titleMedium)
            if (!t.state.isTerminal) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(t.message, style = MaterialTheme.typography.bodyMedium)
            t.answer?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
private fun StepRow(s: StepRecord) {
    val outcome = s.result?.let { r ->
        when (r.status) {
            ActionStatus.Succeeded -> "✓ verified"
            ActionStatus.NoEffect -> "no effect"
            else -> r.status.name.lowercase() + (r.error?.let { ": $it" } ?: "")
        }
    } ?: s.note
    Column {
        Text("${s.index}. ${TaskRunner.describe(s.action, null, forUser = false)} — $outcome", style = MaterialTheme.typography.bodyMedium)
        if (s.decision.thought.isNotBlank()) {
            Text(s.decision.thought, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun AuditRow(e: AuditEntry) {
    Text("${e.event} ${e.risk?.let { "[$it] " } ?: ""}${e.detail}", style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun ApprovalDialog(request: ApprovalRequest, onDecision: (ApprovalDecision) -> Unit) {
    AlertDialog(
        onDismissRequest = { onDecision(ApprovalDecision.Denied) },
        title = { Text("Allow this action?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(request.description, style = MaterialTheme.typography.bodyLarge)
                Text(request.risk.reason, style = MaterialTheme.typography.bodyMedium)
                Text("Task: ${request.taskGoal}", style = MaterialTheme.typography.labelSmall)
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
        confirmButton = { Button(onClick = { onDecision(ApprovalDecision.Approved) }) { Text("Allow") } },
        dismissButton = {
            Row {
                TextButton(onClick = { onDecision(ApprovalDecision.TakeOver) }) { Text("I'll do it") }
                TextButton(onClick = { onDecision(ApprovalDecision.Denied) }) { Text("Don't") }
            }
        },
    )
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
