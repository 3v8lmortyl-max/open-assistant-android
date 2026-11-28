package ai.openassistant.android

import ai.openassistant.android.ui.agent.AgentScreen
import ai.openassistant.android.ui.auth.AuthPocScreen
import ai.openassistant.android.ui.voice.VoiceAssistantScreen
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val client = ChatGptPlanClient(applicationContext)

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

            MaterialTheme {
                when {
                    !loaded -> Surface(modifier = Modifier.fillMaxSize()) {}
                    showVoice == true && account != null && showAgent -> {
                        AgentScreen(onBack = { showAgent = false })
                        BackHandler { showAgent = false }
                    }
                    showVoice == true && account != null ->
                        VoiceAssistantScreen(onOpenAccount = { showVoice = false }, onOpenAgent = { showAgent = true })
                    else -> {
                        AuthPocScreen(
                            client = client,
                            account = account,
                            onAccountChanged = { account = it },
                            onOpenVoice = { showVoice = true },
                        )
                        BackHandler(enabled = account != null) { showVoice = true }
                    }
                }
            }
        }
    }
}
