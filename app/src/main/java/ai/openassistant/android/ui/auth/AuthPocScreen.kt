package ai.openassistant.android.ui.auth

import ai.openassistant.android.AvailableModel
import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.auth.RevokeOutcome
import ai.openassistant.android.ConnectedAccount
import ai.openassistant.android.ui.theme.AppIcons
import ai.openassistant.android.ui.theme.AppTheme
import ai.openassistant.android.ui.theme.AssistantOrb
import ai.openassistant.android.ui.theme.AuroraBackground
import ai.openassistant.android.ui.theme.Brand
import ai.openassistant.android.ui.theme.BrandMark
import ai.openassistant.android.ui.theme.GlassCard
import ai.openassistant.android.ui.theme.GradientButton
import ai.openassistant.android.ui.theme.OrbMode
import ai.openassistant.android.ui.theme.SectionLabel
import ai.openassistant.android.ui.theme.StatusPill
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The ChatGPT plan account screen. Sign-in, model discovery, the inference and web search
 * checks and sign-out call [ChatGptPlanClient] exactly as before; only the visuals changed.
 */
@Composable
fun AuthPocScreen(
    client: ChatGptPlanClient,
    account: ConnectedAccount?,
    onAccountChanged: (ConnectedAccount?) -> Unit,
    onOpenVoice: () -> Unit,
) {
    val context = LocalContext.current
    var models by remember { mutableStateOf<List<AvailableModel>>(emptyList()) }
    var status by remember { mutableStateOf("Not connected") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(account) {
        if (account != null && status == "Not connected") {
            status = "Connected. Refresh models to continue."
        }
    }

    AuroraBackground {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark()
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Open Assistant", style = MaterialTheme.typography.titleLarge)
                    Text("ChatGPT plan authentication POC", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }

            if (account == null) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AssistantOrb(if (busy) OrbMode.Thinking else OrbMode.Idle, 0f, Modifier.size(200.dp))
                    Text("Your phone, by voice", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Text(
                        "Talk to ChatGPT hands-free and let it do tasks on your phone. Connect the ChatGPT plan you already have.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    StatusLine(status, busy)
                }
                GradientButton(
                    text = if (busy) "Waiting for authorization…" else "Continue with ChatGPT",
                    modifier = Modifier.fillMaxWidth(),
                    icon = AppIcons.Link,
                    enabled = !busy,
                    onClick = {
                        busy = true
                        status = "Opening secure ChatGPT authorization…"
                        result = ""
                        scope.launch {
                            runCatching {
                                client.signIn { authUrl ->
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                                }
                            }.onSuccess {
                                onAccountChanged(it)
                                status = "ChatGPT plan permission verified."
                            }.onFailure {
                                status = it.message ?: "Sign-in failed."
                            }
                            busy = false
                        }
                    }
                )
            } else {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Brand.Cyan, Brand.Violet))),
                            contentAlignment = Alignment.Center,
                        ) { Icon(AppIcons.Person, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(26.dp)) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Account: ${account?.email}", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            StatusPill("Connected", AppTheme.extras.success)
                        }
                    }
                    Text(
                        "Plan usage: enabled only after explicit consent and scope verification.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    StatusLine(status, busy)
                }

                GradientButton(
                    text = "Open voice assistant",
                    modifier = Modifier.fillMaxWidth(),
                    icon = AppIcons.Mic,
                    onClick = onOpenVoice
                )

                SectionLabel("Checks")
                GlassCard(Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = {
                            busy = true
                            status = "Discovering models…"
                            scope.launch {
                                runCatching { client.listModels() }
                                    .onSuccess {
                                        models = it
                                        status = "Model discovery succeeded (${it.size} models)."
                                    }
                                    .onFailure { status = it.message ?: "Model discovery failed." }
                                busy = false
                            }
                        }
                    ) { Text("Discover available models") }

                    if (models.isNotEmpty()) {
                        Text(
                            "First available model: ${models.first().displayName}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = {
                                busy = true
                                status = "Sending one plan-billed verification request…"
                                scope.launch {
                                    runCatching { client.verifyInference() }
                                        .onSuccess {
                                            result = it
                                            status = "Inference succeeded using ChatGPT plan."
                                        }
                                        .onFailure { status = it.message ?: "Inference failed." }
                                    busy = false
                                }
                            }
                        ) { Text("Run inference verification") }
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = {
                                busy = true
                                status = "Testing web search on your ChatGPT plan…"
                                scope.launch {
                                    runCatching { client.verifyWebSearch() }
                                        .onSuccess {
                                            result = it
                                            status = "Web search test finished."
                                        }
                                        .onFailure { status = "Web search test failed: " + (it.message ?: "unknown error") }
                                    busy = false
                                }
                            }
                        ) { Text("Test web search") }
                    }
                }

                if (result.isNotBlank()) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text("Verification response", style = MaterialTheme.typography.titleMedium)
                        Text(result, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                SectionLabel("Account")
                GlassCard(Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://chatgpt.com/#settings/Usage")
                                )
                            )
                        }
                    ) { Text("Manage ChatGPT usage") }

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = {
                            busy = true
                            status = "Signing out…"
                            scope.launch {
                                val outcome = runCatching { client.signOut() }.getOrNull()
                                models = emptyList()
                                result = ""
                                onAccountChanged(null)
                                status = when (outcome) {
                                    RevokeOutcome.Revoked -> "Signed out. ChatGPT confirmed the session was revoked."
                                    RevokeOutcome.NotSupported -> "Signed out on this device. The server offered no revocation for this sign-in."
                                    else -> "Signed out on this device, but ChatGPT could not confirm the revocation. You can also remove access in your ChatGPT settings."
                                }
                                busy = false
                            }
                        }
                    ) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
                }
            }

            if (account == null && result.isNotBlank()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Verification response", style = MaterialTheme.typography.titleMedium)
                    Text(result, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                "POC only. Requests run on this device. No API key is used. Do not share this account's plan with other users.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun StatusLine(status: String, busy: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(8.dp).clip(CircleShape)
                .background(if (busy) Brand.Cyan else MaterialTheme.colorScheme.outline),
        )
        Spacer(Modifier.width(8.dp))
        Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

