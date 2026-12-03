package ai.openassistant.android.ui

import ai.openassistant.android.ui.theme.AppIcons
import ai.openassistant.android.ui.theme.AppTheme
import ai.openassistant.android.ui.theme.Brand
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

enum class Tab(val label: String, val icon: ImageVector) {
    Assistant("Assistant", AppIcons.Sparkle),
    Agent("Agent", AppIcons.Bolt),
    Account("Account", AppIcons.Person),
}

/** The signed-in shell: the current tab's screen above a floating glass tab bar. */
@Composable
fun AppShell(tab: Tab, onTab: (Tab) -> Unit, content: @Composable (Tab) -> Unit) {
    val x = AppTheme.extras
    Column(Modifier.fillMaxSize().background(x.backgroundBottom)) {
        // The tab bar pads for the navigation bar, so screens above it must not pad for it again.
        Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "tab",
            ) { content(it) }
        }
        TabBar(tab, onTab)
    }
}

@Composable
private fun TabBar(selected: Tab, onTab: (Tab) -> Unit) {
    val x = AppTheme.extras
    Box(
        Modifier.fillMaxWidth().background(x.backgroundBottom).navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(64.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(x.glass)
                .border(1.dp, x.glassBorder, RoundedCornerShape(32.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { t ->
                // The selected tab widens to fit its label; the others shrink to icons.
                val w by animateFloatAsState(if (t == selected) 1.9f else 1f, spring(stiffness = 500f), label = "tabWeight")
                TabItem(t, t == selected, Modifier.weight(w)) { onTab(t) }
            }
        }
    }
}

@Composable
private fun TabItem(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val glow by animateFloatAsState(if (selected) 1f else 0f, spring(stiffness = 400f), label = "tabGlow")
    val content = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier.fillMaxSize()
            .clip(RoundedCornerShape(26.dp))
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClickLabel = tab.label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = glow; scaleX = 0.85f + 0.15f * glow }
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.horizontalGradient(listOf(Brand.Cyan.copy(alpha = 0.22f), Brand.Violet.copy(alpha = 0.26f)))),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(tab.icon, null, tint = if (selected) Brand.Cyan else content, modifier = Modifier.size(20.dp))
            if (selected) {
                Text(tab.label, style = MaterialTheme.typography.labelLarge, color = content, modifier = Modifier.padding(start = 6.dp), maxLines = 1, softWrap = false)
            }
        }
    }
}
