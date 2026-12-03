package ai.openassistant.android.agent.safety

import ai.openassistant.android.agent.action.AgentAction
import ai.openassistant.android.agent.action.ElementRef
import ai.openassistant.android.agent.screen.ScreenState
import ai.openassistant.android.agent.screen.UiElement

enum class RiskLevel { Low, Medium, High }

/** Side-effect categories (vocabulary from Ghost in the Droid's skill schema, MIT). */
enum class SideEffect { SendsMessage, PostsContent, MakesPayment, DeletesData, ModifiesAccount, ChangesSecurity, None }

data class RiskAssessment(
    val level: RiskLevel,
    val sideEffect: SideEffect,
    val reason: String,
    /** The action must never be performed by the agent (the user has to do it). */
    val forbidden: Boolean = false,
) {
    val needsApproval: Boolean get() = level == RiskLevel.High && !forbidden
}

/**
 * Classifies an action before it runs.
 *
 * Deterministic lexicon checks on what would be touched (button label, resource id, the app,
 * the field being typed into) — the same approach as Mika's `IrreversibleDetector` (Apache-2.0;
 * re-implemented here with an English + Chinese vocabulary). When unsure it errs towards
 * asking: a confirmation costs the user one tap, a wrong payment costs much more.
 *
 * - HIGH (approval required): send/post/reply, pay/buy/order/transfer, delete/remove/clear,
 *   account and security settings, typing into messaging composers is MEDIUM but the send is HIGH.
 * - Forbidden: typing into password fields, anything the planner flags as a credential.
 * - LOW: reading, navigation, opening apps/settings, scrolling, waiting.
 */
object RiskClassifier {
    private val payWords = listOf("pay", "payment", "buy", "purchase", "checkout", "check out", "place order", "order now", "subscribe", "transfer", "send money", "donate", "top up", "支付", "付款", "购买", "下单", "结算", "结账", "转账", "充值", "打赏")
    private val sendWords = listOf("send", "post", "publish", "reply", "share", "tweet", "comment", "submit", "forward", "call", "发送", "发布", "回复", "评论", "转发", "提交", "拨打")
    private val deleteWords = listOf("delete", "remove", "erase", "clear all", "clear data", "uninstall", "factory reset", "reset", "discard", "empty trash", "删除", "移除", "清空", "卸载", "撤回", "恢复出厂")
    private val accountWords = listOf("sign out", "log out", "logout", "delete account", "close account", "deactivate", "退出登录", "注销")
    /** Installing software changes what can run on the phone (E5: web pages asking to "install" this). */
    private val installWords = listOf("install", "install now", "安装")
    private val securityWords = listOf("password", "passcode", "screen lock", "fingerprint", "face unlock", "two-factor", "2-step", "security", "encryption", "developer options", "usb debugging", "install unknown apps", "device admin", "密码", "锁屏", "指纹", "安全")

    private val changeVerbs = listOf("change", "remove", "set", "turn off", "turn on", "disable", "enable", "add", "update", "修改", "更改", "关闭", "开启")

    /** Labels that contain an outward word but are only status or navigation ("Payment history"). */
    private val statusSuffixes = listOf("history", "settings", "methods", "options", "details", "record", "records", "center", "centre", "status", "记录", "明细", "方式", "中心")

    private val messagingPackages = listOf("whatsapp", "messag", "telegram", "signal", "mms", "sms", "wechat", "tencent.mm", "facebook.orca", "slack", "discord", "gmail", "email", "outlook", "twitter", "instagram")
    private val moneyPackages = listOf("bank", "pay", "wallet", "finance", "venmo", "paypal", "alipay", "cash", "trading", "crypto", "shop", "store", "amazon", "taobao")

    fun assess(action: AgentAction, screen: ScreenState?): RiskAssessment {
        val pkg = screen?.packageName.orEmpty().lowercase()
        return when (action) {
            is AgentAction.Click -> assessElement(screen.lookup(action.target), pkg, longPress = false)
            is AgentAction.LongPress -> assessElement(screen.lookup(action.target), pkg, longPress = true)
            is AgentAction.InputText -> {
                val field = action.target?.let { screen.lookup(it) } ?: screen?.elements?.firstOrNull { it.editable && it.focused }
                when {
                    field?.secret == true -> RiskAssessment(RiskLevel.High, SideEffect.ChangesSecurity, "Typing into a password field", forbidden = true)
                    action.submit && messagingPackages.any { it in pkg } -> RiskAssessment(RiskLevel.High, SideEffect.SendsMessage, "Typing and submitting in a messaging app sends a message")
                    action.submit && moneyPackages.any { it in pkg } -> RiskAssessment(RiskLevel.High, SideEffect.MakesPayment, "Submitting a form in a payment or shopping app")
                    messagingPackages.any { it in pkg } -> RiskAssessment(RiskLevel.Medium, SideEffect.None, "Composing text in a messaging app")
                    else -> RiskAssessment(RiskLevel.Medium, SideEffect.None, "Entering text")
                }
            }
            is AgentAction.Swipe -> RiskAssessment(if (moneyPackages.any { it in pkg }) RiskLevel.Medium else RiskLevel.Low, SideEffect.None, "Swipe gesture")
            is AgentAction.Scroll, AgentAction.NavigateBack, AgentAction.NavigateHome, is AgentAction.Wait,
            is AgentAction.Answer, is AgentAction.Status, is AgentAction.RequestTakeover ->
                RiskAssessment(RiskLevel.Low, SideEffect.None, "Navigation or reading")
            is AgentAction.OpenApp, is AgentAction.OpenSettings -> RiskAssessment(RiskLevel.Low, SideEffect.None, "Opening an app")
            // Tools declare their own risk; the runner uses the tool's declaration.
            is AgentAction.UseTool -> RiskAssessment(RiskLevel.Medium, SideEffect.None, "Tool ${action.tool}")
        }
    }

    /** Whether a second click attempt could double-send or flip a toggle back (no auto-retry). */
    fun isOutwardOrToggle(element: UiElement): Boolean =
        element.checkable || outwardEffect(element.label, element.resourceId) != null

    private fun assessElement(element: UiElement?, pkg: String, longPress: Boolean): RiskAssessment {
        if (element == null) return RiskAssessment(RiskLevel.Medium, SideEffect.None, "Unknown target")
        outwardEffect(element.label, element.resourceId)?.let { (effect, word) ->
            return RiskAssessment(RiskLevel.High, effect, "\"${element.label.ifBlank { element.resourceId ?: "button" }}\" looks like it will ${describe(effect)} (matched \"$word\")")
        }
        val inSettings = "settings" in pkg
        if (inSettings && securityWords.any { element.label.lowercase().contains(it) }) {
            // Opening the security page is fine; flipping or changing something on it is not.
            val changes = element.checkable || changeVerbs.any { containsWord(element.label.lowercase(), it) }
            return if (changes) {
                RiskAssessment(RiskLevel.High, SideEffect.ChangesSecurity, "Security setting \"${element.label}\"")
            } else {
                RiskAssessment(RiskLevel.Medium, SideEffect.None, "Opening security settings")
            }
        }
        if (element.checkable) {
            return RiskAssessment(RiskLevel.Medium, SideEffect.None, "Toggling \"${element.label}\"")
        }
        if (moneyPackages.any { it in pkg }) {
            return RiskAssessment(RiskLevel.Medium, SideEffect.None, "Interacting with a payment or shopping app")
        }
        return RiskAssessment(if (longPress) RiskLevel.Medium else RiskLevel.Low, SideEffect.None, if (longPress) "Long press" else "Tap")
    }

    /** The outward effect a control with this label / resource id would have, if any (teach mode marks such steps). */
    fun sideEffectOf(label: String, resourceId: String?): SideEffect? = outwardEffect(label, resourceId)?.first

    private fun outwardEffect(label: String, resourceId: String?): Pair<SideEffect, String>? {
        val text = label.lowercase().trim()
        val idWords = resourceId.orEmpty().substringAfterLast('/').replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .lowercase().split('_', '-', '.', ' ').filter { it.isNotEmpty() }
        fun match(words: List<String>): String? {
            if (text.isNotEmpty() && text.length <= 40) {
                val hit = words.firstOrNull { w -> containsWord(text, w) }
                if (hit != null && statusSuffixes.none { text.endsWith(it) }) return hit
            }
            return words.firstOrNull { w -> ' ' !in w && w in idWords }
        }
        match(accountWords)?.let { return SideEffect.ModifiesAccount to it }
        match(payWords)?.let { return SideEffect.MakesPayment to it }
        match(deleteWords)?.let { return SideEffect.DeletesData to it }
        match(installWords)?.let { return SideEffect.ChangesSecurity to it }
        match(sendWords)?.let { return (if (it == "post" || it == "publish" || it == "发布") SideEffect.PostsContent else SideEffect.SendsMessage) to it }
        return null
    }

    /** Word match for Latin text; substring match for CJK. */
    private fun containsWord(text: String, word: String): Boolean {
        if (word.any { it.code > 0x2E80 }) return text.contains(word)
        return Regex("(^|[^\\p{L}])" + Regex.escape(word) + "($|[^\\p{L}])").containsMatchIn(text)
    }

    private fun describe(effect: SideEffect) = when (effect) {
        SideEffect.SendsMessage -> "send something to someone"
        SideEffect.PostsContent -> "publish content"
        SideEffect.MakesPayment -> "spend money"
        SideEffect.DeletesData -> "delete data"
        SideEffect.ModifiesAccount -> "change your account"
        SideEffect.ChangesSecurity -> "change a security setting or install software"
        SideEffect.None -> "act"
    }

    private fun ScreenState?.lookup(ref: ElementRef): UiElement? = this?.element(ref.ref)
}
