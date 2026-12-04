package ai.openassistant.android.voice.brain

import ai.openassistant.android.agent.quick.QuickCommands
import ai.openassistant.android.agent.quick.QuickExecutor
import ai.openassistant.android.agent.quick.QuickOutcome
import ai.openassistant.android.voice.model.ChatMessage
import ai.openassistant.android.voice.model.ConversationModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile

/** The part of the agent the voice assistant can hand work to. */
interface PhoneAgent {
    /** Sentences only the agent understands: teach-mode commands, the name it asked for, a taught routine. */
    fun claims(text: String): Boolean

    /**
     * Starts [text] as a phone task and returns what to say right now ("On it."). The agent says
     * the task's result itself when it finishes, possibly while another app is in front.
     */
    fun start(text: String): String
}

/** How one turn was handled; for timing logs. */
enum class Route { Agent, Quick, Chat, ChatToAgent }

/**
 * One brain for voice: every sentence is either answered or acted on.
 *
 * 1. Sentences the agent claims (teach mode, taught routines) go to the agent.
 * 2. [QuickCommands] (timer, flashlight, open an app…) run at once with no model call.
 * 3. Clear phone tasks ("text Mum on WhatsApp") go to the agent.
 * 4. Everything else streams from [chat]. If the model starts its reply with [ACT_MARKER] (it is
 *    told to for phone tasks), the request is cancelled and the sentence goes to the agent.
 *
 * Cold and cancellable like any [ConversationModel]: nothing runs until the flow is collected.
 */
class AssistantBrain(
    private val chat: ConversationModel,
    private val quick: QuickExecutor,
    private val onRoute: (Route) -> Unit = {},
) : ConversationModel {
    @Volatile var agent: PhoneAgent? = null

    override suspend fun warmUp() = chat.warmUp()

    override fun streamReply(messages: List<ChatMessage>): Flow<String> = flow {
        val text = messages.lastOrNull { it.role == ChatMessage.Role.User }?.text.orEmpty()
        val agent = agent

        if (agent != null && agent.claims(text)) {
            onRoute(Route.Agent)
            emit(agent.start(text).ifBlank { OK })
            return@flow
        }
        QuickCommands.parse(text)?.let { command ->
            when (val outcome = quick.run(command)) {
                is QuickOutcome.Done -> { onRoute(Route.Quick); emit(outcome.reply); return@flow }
                is QuickOutcome.Failed -> { onRoute(Route.Quick); emit(outcome.reply); return@flow }
                QuickOutcome.NotHandled -> Unit
            }
        }
        if (agent != null && IntentRouter.isPhoneTask(text)) {
            onRoute(Route.Agent)
            emit(agent.start(text).ifBlank { OK })
            return@flow
        }

        // Hold back the first characters only while they could still be the marker.
        val held = StringBuilder()
        var passing = false
        var handOff = false
        emitAll(
            chat.streamReply(messages).transformWhile { delta ->
                if (passing) {
                    emit(delta)
                    return@transformWhile true
                }
                held.append(delta)
                val start = held.trimStart().toString()
                when {
                    start.startsWith(ACT_MARKER) -> { handOff = true; false } // stops the request
                    ACT_MARKER.startsWith(start) -> true
                    else -> { passing = true; emit(held.toString()); true }
                }
            },
        )
        when {
            handOff -> {
                onRoute(Route.ChatToAgent)
                emit(agent?.start(text)?.ifBlank { OK } ?: NO_AGENT)
            }
            else -> {
                onRoute(Route.Chat)
                if (!passing && held.isNotBlank()) emit(held.toString())
            }
        }
    }

    companion object {
        const val ACT_MARKER = "[[DO]]"
        private const val OK = "Okay."
        private const val NO_AGENT = "I can't do things on the phone from here yet. Open the Agent tab and ask me there."

        /** Added to the voice model's instructions so it can hand phone tasks back. */
        const val ACT_INSTRUCTION =
            " You can also operate this phone for the user. If the user asks you to do something on the phone " +
                "(open or use an app, send a message, call someone, change a setting, play something, find something in an app), " +
                "reply with exactly $ACT_MARKER and nothing else. Answer questions and conversation yourself."
    }
}

/**
 * Recognises sentences that are clearly a request to operate the phone, so they go to the agent
 * without first asking the chat model. Deliberately narrow: an unclear sentence is left to the
 * model, which can still hand it over.
 */
object IntentRouter {
    private const val APPS =
        "whatsapp|telegram|signal|messenger|instagram|facebook|snapchat|tiktok|youtube|spotify|gmail|email|chrome|maps|google maps|" +
            "uber|lyft|netflix|amazon|twitter|x|linkedin|slack|teams|zoom|discord|calendar|contacts|photos|gallery|camera|settings|play store|clock|notes|keep"

    private val patterns = listOf(
        // Messaging and calling people (names need the contacts or the app's UI).
        Regex("^(?:send(?! me\\b)|text|message|msg|whatsapp|email|e-mail|dm|reply to|respond to|call|ring|phone|facetime|video call|voice call) \\S.*"),
        // Toggles and modes beyond the flashlight.
        Regex("^(?:turn|switch) (?:on|off) .+|^(?:turn|switch) .+ (?:on|off)$|^(?:enable|disable|activate|deactivate) .+"),
        Regex("^(?:open|launch) .+"),
        Regex("^(?:play|pause|resume|skip|shuffle) .*\\b(?:music|song|songs|track|playlist|album|video|podcast|radio|audiobook|$APPS)\\b.*"),
        Regex("^(?:pause|resume|skip|next song|previous song|next track|stop the music|stop music)$"),
        Regex("^take (?:a |an )?(?:screenshot|screen shot|photo|picture|selfie|video)\\b.*"),
        Regex("^(?:search|look up|find|look for) .+ (?:on|in) (?:the )?(?:$APPS)\\b.*"),
        Regex("^(?:check|read|show me|show|open) (?:my |the )?(?:latest |last |new |unread )?(?:messages|texts|emails|email|inbox|notifications|missed calls|calendar|schedule|photos|downloads)\\b.*"),
        Regex("^(?:add|create|make|delete|remove) (?:a |an |the |my )?(?:note|event|calendar event|meeting|contact|playlist|reminder|alarm)\\b.*"),
        Regex("^(?:connect|disconnect|pair|unpair)(?: to| from)? .+"),
        Regex("^(?:install|uninstall|update|download) .+"),
        Regex("^(?:book|order|buy|post|share|upload|tweet) .+"),
        Regex("^(?:go back|go home|go to the home screen|scroll (?:up|down)|tap .+|click .+|press .+)$"),
    )

    private val leading = listOf("hey jarvis", "ok jarvis", "okay jarvis", "jarvis", "please", "can you", "could you", "would you", "will you", "i want you to", "go and", "just")

    fun isPhoneTask(text: String): Boolean {
        var s = text.lowercase().replace(Regex("[^\\p{L}\\p{N}' -]+"), " ").replace(Regex("\\s+"), " ").trim()
        var changed = true
        while (changed) {
            changed = false
            for (p in leading) if (s.startsWith("$p ")) { s = s.removePrefix(p).trim(); changed = true }
        }
        // Questions about how to do something are for the chat model to answer.
        if (Regex("^(?:how|what|why|when|where|who|which|is|are|do|does|should|tell me)\\b").containsMatchIn(s)) return false
        return patterns.any { it.matches(s) }
    }
}
