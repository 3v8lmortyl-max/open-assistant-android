package ai.openassistant.android.ui.auth

import ai.openassistant.android.AvailableModel
import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.auth.RevokeOutcome
import ai.openassistant.android.ConnectedAccount
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * The ChatGPT plan authentication POC screen, moved verbatim out of MainActivity. Sign-in,
 * model discovery and the inference verification still call [ChatGptPlanClient] exactly
 * as before; only the account state is hoisted so the voice screen can use it.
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

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Open Assistant", style = MaterialTheme.typography.headlineMedium)
                Text("ChatGPT plan authentication POC", style = MaterialTheme.typography.titleMedium)
                Text(status, style = MaterialTheme.typography.bodyLarge)

                if (account == null) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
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
                    ) {
                        Text(if (busy) "Waiting for authorization…" else "Continue with ChatGPT")
                    }
                } else {
                    Text("Account: ${account?.email}")
                    Text("Plan usage: enabled only after explicit consent and scope verification.")
                    Button(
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
                        Text("First available model: ${models.first().displayName}")
                        Button(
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
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onOpenVoice
                    ) { Text("Open voice assistant") }

                    Button(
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
                    ) { Text("Sign out") }
                }

                if (result.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Verification response", style = MaterialTheme.typography.titleMedium)
                    Text(result)
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    "POC only. Requests run on this device. No API key is used. Do not share this account's plan with other users.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
