package ai.openassistant.android.fixture

import ai.openassistant.android.ChatGptPlanClient
import ai.openassistant.android.agent.routines.JsonFileRoutineStore
import ai.openassistant.android.agent.routines.Routine
import ai.openassistant.android.agent.routines.RoutineStep
import ai.openassistant.android.agent.routines.Target
import ai.openassistant.android.ui.AppShell
import ai.openassistant.android.ui.Tab
import ai.openassistant.android.ui.agent.AgentScreen
import ai.openassistant.android.ui.auth.AuthPocScreen
import ai.openassistant.android.ui.theme.OpenAssistantTheme
import ai.openassistant.android.ui.voice.VoiceAssistantContent
import ai.openassistant.android.voice.engine.ChatTurn
import ai.openassistant.android.voice.engine.ConversationState
import ai.openassistant.android.voice.engine.VoicePhase
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Debug builds only: renders each screen with sample data so the design can be checked on a
 * device without signing in. `adb shell am start -n <pkg>/.fixture.UiGalleryActivity -e screen voice_chat`
 * (voice_idle, voice_listening, voice_chat, agent, agent_demo, signin). agent_demo replaces the
 * learned tasks on this debug install with samples.
 */
class UiGalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen") ?: "voice_idle"
        val dark = intent.getStringExtra("theme") != "light"
        val client = ChatGptPlanClient(applicationContext)
        if (screen == "agent_demo") seedRoutines()
        setContent {
            OpenAssistantTheme(dark = dark) {
                if (screen == "signin") {
                    AuthPocScreen(client = client, account = null, onAccountChanged = {}, onOpenVoice = {})
                    return@OpenAssistantTheme
                }
                var tab by rememberSaveable { mutableStateOf(if (screen.startsWith("agent")) Tab.Agent else Tab.Assistant) }
                AppShell(tab, { tab = it }) { shown ->
                    when (shown) {
                        Tab.Assistant -> VoiceAssistantContent(
                            state = sample(screen),
                            servedModel = "gpt-5",
                            permanentlyDenied = false,
                            onMic = {}, onStop = {}, onHandsFreeChange = {}, onVoiceInterruptChange = {},
                            onClear = {}, onDismissError = {}, onOpenAccount = {}, onOpenAgent = {}, onOpenAppSettings = {},
                        )
                        Tab.Agent -> AgentScreen()
                        Tab.Account -> AuthPocScreen(client = client, account = null, onAccountChanged = {}, onOpenVoice = {})
                    }
                }
            }
        }
    }

    private fun seedRoutines() {
        val store = JsonFileRoutineStore(File(File(filesDir, "agent").apply { mkdirs() }, "routines.json"))
        store.all().forEach { store.delete(it.id) }
        val wifi = Target("button", "Wi\u2011Fi", null, 500, 300)
        store.save(
            Routine(
                "demo-wifi", "open wifi settings",
                listOf(RoutineStep.OpenApp("com.android.settings", "Settings"), RoutineStep.Tap(wifi, "com.android.settings")),
                "com.android.settings", 0, verified = true, runs = 6, successes = 6,
            ),
        )
        store.save(
            Routine(
                "demo-msg", "message {1}",
                listOf(
                    RoutineStep.OpenApp("com.example.chat", "Chat"),
                    RoutineStep.Tap(Target("button", "{1}", null, 500, 400), "com.example.chat"),
                    RoutineStep.Tap(Target("button", "Send", null, 900, 900), "com.example.chat"),
                ),
                "com.example.chat", 0, examples = mapOf("1" to "mom"), hasRiskySteps = true, runs = 3, successes = 2,
            ),
        )
    }

    private fun sample(screen: String) = when (screen) {
        "voice_listening" -> ConversationState(phase = VoicePhase.Listening, inputLevel = 0.6f)
        "voice_chat" -> ConversationState(
            phase = VoicePhase.Speaking,
            turns = listOf(
                ChatTurn("What's on my calendar tomorrow?", "You have two things: a design review at 10 and lunch with Sam at 1."),
                ChatTurn("Move lunch to 2", "Done. Lunch with Sam is now at 2 PM."),
            ),
            pendingUserText = "And remind me to bring the slides",
            responseText = "Sure — I'll remind you at 9:30 tomorrow to bring the slides.",
        )
        else -> ConversationState()
    }
}
