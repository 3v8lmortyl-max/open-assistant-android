package ai.openassistant.android.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The app's backdrop: a vertical night gradient with two slowly drifting aurora glows. */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val x = AppTheme.extras
    val drift by rememberInfiniteTransition(label = "aurora").animateFloat(
        0f, 1f, infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift",
    )
    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(x.backgroundTop, x.backgroundBottom))),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                Brush.radialGradient(listOf(x.auroraA, Color.Transparent), center = Offset(w * (0.15f + 0.2f * drift), h * 0.08f), radius = w * 0.9f),
                radius = w * 0.9f, center = Offset(w * (0.15f + 0.2f * drift), h * 0.08f),
            )
            drawCircle(
                Brush.radialGradient(listOf(x.auroraB, Color.Transparent), center = Offset(w * (0.95f - 0.25f * drift), h * 0.42f), radius = w * 0.85f),
                radius = w * 0.85f, center = Offset(w * (0.95f - 0.25f * drift), h * 0.42f),
            )
        }
        content()
    }
}

/** A translucent "glass" panel with a hairline border. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    tint: Color? = null,
    contentPadding: Dp = 18.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val x = AppTheme.extras
    Column(
        modifier
            .clip(shape)
            .background(tint ?: x.glass)
            .border(1.dp, if (tint != null) tint.copy(alpha = 0.35f) else x.glassBorder, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** Brand gradient pill: the primary action of a screen. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    colors: List<Color> = listOf(Brand.Cyan, Brand.Violet),
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .height(52.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(Brush.horizontalGradient(colors))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Round icon button on glass. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    background: Color? = null,
    enabled: Boolean = true,
) {
    val x = AppTheme.extras
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(background ?: x.glass)
            .border(1.dp, x.glassBorder, CircleShape)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(size * 0.46f))
    }
}

/** Small rounded status chip with a coloured dot. */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier, pulsing: Boolean = false) {
    val pulse by rememberInfiniteTransition(label = "pill").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "dot",
    )
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).alpha(if (pulsing) pulse else 1f).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

/** Tappable toggle chip ("Hands-free"). */
@Composable
fun ToggleChip(text: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (checked) c.primary.copy(alpha = 0.18f) else AppTheme.extras.glass, label = "chipBg")
    val fg by animateColorAsState(if (checked) c.primary else c.onSurfaceVariant, label = "chipFg")
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, if (checked) c.primary.copy(alpha = 0.45f) else AppTheme.extras.glassBorder, RoundedCornerShape(50))
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (checked) {
            Icon(AppIcons.Check, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = SectionLabelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Gradient-filled brand mark used in headers. */
@Composable
fun BrandMark(size: Dp = 36.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(Brush.linearGradient(listOf(Brand.Cyan, Brand.Violet))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AppIcons.Sparkle, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.56f))
    }
}

enum class OrbMode { Idle, Listening, Thinking, Speaking, Error }

/**
 * The assistant's "presence": a glowing sphere of drifting colour blobs. It breathes when idle,
 * swells with the voice level while listening, swirls faster while thinking and sends out rings
 * while speaking.
 */
@Composable
fun AssistantOrb(mode: OrbMode, level: Float, modifier: Modifier = Modifier, center: @Composable BoxScope.() -> Unit = {}) {
    val transition = rememberInfiniteTransition(label = "orb")
    val spin by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (mode == OrbMode.Thinking) 2_400 else 9_000, easing = LinearEasing)),
        label = "spin",
    )
    val breath by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(2_400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath",
    )
    val ripple by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearEasing)), label = "ripple")
    val voice by animateFloatAsState(if (mode == OrbMode.Listening) level.coerceIn(0f, 1f) else 0f, tween(110), label = "voice")

    val palette = when (mode) {
        OrbMode.Idle -> listOf(Brand.Cyan, Brand.Sky, Brand.Violet)
        OrbMode.Listening -> listOf(Brand.Cyan, Brand.Mint, Brand.Sky)
        OrbMode.Thinking -> listOf(Brand.Violet, Brand.Magenta, Brand.Sky)
        OrbMode.Speaking -> listOf(Brand.Mint, Brand.Cyan, Brand.Violet)
        OrbMode.Error -> listOf(Brand.Red, Brand.Magenta, Brand.Amber)
    }
    val c0 by animateColorAsState(palette[0], tween(600), label = "c0")
    val c1 by animateColorAsState(palette[1], tween(600), label = "c1")
    val c2 by animateColorAsState(palette[2], tween(600), label = "c2")
    val dark = AppTheme.extras.dark

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2
            val cy = size.height / 2
            val base = size.minDimension / 2 * 0.58f
            val r = base * (1f + 0.04f * breath + 0.22f * voice)
            val c = Offset(cx, cy)

            // Glow.
            drawCircle(Brush.radialGradient(listOf(c0.copy(alpha = 0.45f), c2.copy(alpha = 0.12f), Color.Transparent), c, r * 1.75f), r * 1.75f, c)

            // Speaking: rings travelling outwards.
            if (mode == OrbMode.Speaking) {
                for (k in 0..1) {
                    val p = (ripple + k * 0.5f) % 1f
                    drawCircle(c0.copy(alpha = 0.5f * (1f - p)), r * (1.05f + 0.55f * p), c, style = Stroke(width = 2.dp.toPx()))
                }
            }

            // Rotating halo.
            rotate(spin * 360f, c) {
                drawCircle(
                    Brush.sweepGradient(listOf(c0, Color.Transparent, c2, Color.Transparent, c0), c),
                    r * 1.12f, c, style = Stroke(width = 2.5.dp.toPx()),
                )
            }

            // Core sphere.
            drawCircle(
                Brush.radialGradient(
                    listOf(if (dark) Color(0xFF1A2350) else Color(0xFFE8ECFF), if (dark) Color(0xFF0A0F24) else Color(0xFFCAD3FF)),
                    Offset(cx - r * 0.3f, cy - r * 0.35f), r * 1.4f,
                ),
                r, c,
            )
            // Drifting colour blobs inside the sphere, added together for a luminous mix.
            val blobs = listOf(c0, c1, c2)
            for ((i, col) in blobs.withIndex()) {
                val a = (spin + i / 3f) * 2f * PI.toFloat()
                val wobble = r * (0.22f + 0.10f * sin(a * 2f + breath * PI.toFloat()) + 0.25f * voice)
                val bc = Offset(cx + cos(a) * wobble, cy + sin(a) * wobble)
                drawCircle(
                    Brush.radialGradient(listOf(col.copy(alpha = 0.85f), col.copy(alpha = 0f)), bc, r * 0.85f),
                    r * 0.85f, bc, blendMode = if (dark) BlendMode.Plus else BlendMode.SrcOver,
                )
            }
            // Specular highlight.
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), Offset(cx - r * 0.35f, cy - r * 0.42f), r * 0.45f),
                r * 0.45f, Offset(cx - r * 0.35f, cy - r * 0.42f),
            )
            // Rim.
            drawCircle(Color.White.copy(alpha = if (dark) 0.10f else 0.5f), r, c, style = Stroke(width = 1.dp.toPx()))
        }
        CompositionLocalProvider(LocalContentColor provides Color.White) { center() }
    }
}

/** Vertical timeline row: a dot on a rail, then content. */
@Composable
fun TimelineRow(color: Color, last: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Row(modifier.fillMaxWidth()) {
        Column(Modifier.width(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(5.dp))
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            if (!last) {
                Box(Modifier.width(2.dp).height(34.dp).background(MaterialTheme.colorScheme.outlineVariant))
            }
        }
        Column(Modifier.weight(1f).padding(start = 8.dp, bottom = if (last) 0.dp else 6.dp), content = content)
    }
}

