package ai.openassistant.android

import ai.openassistant.android.agent.task.TaskState
import ai.openassistant.android.ui.agent.AgentScreen
import ai.openassistant.android.ui.agent.AgentViewModel
import ai.openassistant.android.ui.voice.VoiceViewModel
import ai.openassistant.android.ui.auth.AuthPocScreen
import ai.openassistant.android.ui.voice.VoiceAssistantScreen
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import ai.openassistant.android.ui.AppShell
import ai.openassistant.android.ui.Tab
import ai.openassistant.android.ui.theme.AppTheme
import ai.openassistant.android.ui.theme.OpenAssistantTheme
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    // The same instances the screens get from viewModel(): one per activity.
    private val voice: VoiceViewModel by viewModels()
    private val agent: AgentViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val client = ChatGptPlanClient(applicationContext)
        // One brain: the voice assistant hands phone tasks to the agent.
        voice.attachAgent(agent)

        setContent {
            var account by remember { mutableStateOf<ConnectedAccount?>(null) }
            var loaded by remember { mutableStateOf(false) }
            // Saved so rotation keeps the user on the screen they chose.
            var showVoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
            var showAgent by rememberSaveable { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                account = runCatching { client.connectedAccount() }.getOrNull()
                loaded = true
                if (showVoice == null) showVoice = account != null
            }

            OpenAssistantTheme {
                val signedIn = account
                when {
                    !loaded -> Box(Modifier.fillMaxSize().background(AppTheme.extras.backgroundBottom))
                    signedIn == null -> AuthPocScreen(
                        client = client,
                        account = account,
                        onAccountChanged = { account = it },
                        onOpenVoice = { showVoice = true },
                    )
                    else -> {
                        // A task started by voice runs in other apps; bring the Agent tab forward
                        // when it needs the user (an approval, or a pause they must resume).
                        LaunchedEffect(Unit) {
                            agent.task
                                .map { it?.state == TaskState.AwaitingApproval || it?.state == TaskState.Waiting }
                                .distinctUntilChanged()
                                .filter { it }
                                .collect {
                                    showVoice = true
                                    showAgent = true
                                }
                        }
                        val tab = when {
                            showVoice != true -> Tab.Account
                            showAgent -> Tab.Agent
                            else -> Tab.Assistant
                        }
                        AppShell(tab = tab, onTab = { t ->
                            showVoice = t != Tab.Account
                            showAgent = t == Tab.Agent
                        }) { shown ->
                            when (shown) {
                                Tab.Assistant -> VoiceAssistantScreen(onOpenAccount = { showVoice = false }, onOpenAgent = { showAgent = true })
                                Tab.Agent -> AgentScreen()
                                Tab.Account -> AuthPocScreen(
                                    client = client,
                                    account = account,
                                    onAccountChanged = { account = it },
                                    onOpenVoice = { showVoice = true },
                                )
                            }
                        }
                        // Back from Agent or Account returns to the assistant, as before.
                        BackHandler(enabled = tab != Tab.Assistant) {
                            showVoice = true
                            showAgent = false
                        }
                    }
                }
            }
        }
    }
}
