// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.compose

import ai.mobilerun.stream.android.SystemKey
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun Spinner(color: Color = StreamTheme.tokens.mutedForeground) {
    val angle = rememberInfiniteTransition().animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
    )
    Canvas(Modifier.size(14.dp).rotate(angle.value)) {
        drawArc(color, 0f, 270f, false, style = Stroke(2.dp.toPx()))
    }
}

/** Fixed pill colours for chrome that must not follow [StreamTheme]. */
internal class StatusPillColors(val background: Color, val border: Color, val content: Color)

/** Spinner and label in a standalone pill; the host chooses its corner placement. */
@Composable
public fun StreamStatusPill(label: String, modifier: Modifier = Modifier) {
    StatusPill(label, modifier) { Spinner(it) }
}

@Composable
internal fun StatusPill(
    label: String,
    modifier: Modifier = Modifier,
    colors: StatusPillColors? = null,
    leading: @Composable (Color) -> Unit,
) {
    val t = StreamTheme.tokens
    val background = colors?.background ?: t.card.copy(alpha = .8f)
    val border = colors?.border ?: t.border
    val content = colors?.content ?: t.mutedForeground
    Row(
        modifier.clip(RoundedCornerShape(50)).background(background)
            .border(1.dp, border, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        leading(content)
        BasicText(label, style = t.typography.caption.copy(color = content))
    }
}

@Composable
internal fun StreamButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    pending: Boolean = false,
) {
    val t = StreamTheme.tokens
    val shape = RoundedCornerShape(t.radius * .75f)
    Row(
        modifier.alpha(if (enabled) 1f else .5f).defaultMinSize(minHeight = 48.dp).clip(shape)
            .background(if (primary) t.primary else t.background)
            .border(1.dp, t.border, shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pending) Spinner()
        BasicText(label, style = t.typography.body.copy(
            color = if (primary) t.primaryForeground else t.foreground,
        ))
    }
}

/** Height of the default navigation row: 28dp buttons with 4dp padding above and below. */
internal val NAVIGATION_ROW_HEIGHT = 36.dp

private val navigationBarBackground = Color.Black.copy(alpha = .95f)
private val navigationIconTint = Color.White.copy(alpha = .55f)
private val navigationIconDisabledTint = Color.White.copy(alpha = .3f)
private val navigationPressedBackground = Color.White.copy(alpha = .1f)

/** Back/Home/Recent icon actions (Android codes 4/3/187). The caller owns sending and control access. */
@Composable
public fun StreamNavigationBar(
    onAction: (SystemKey) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    labels: StreamLabels = StreamLabels(),
) {
    Row(
        modifier.fillMaxWidth().background(navigationBarBackground)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val buttons = listOf(
            SystemKey.Back to labels.back, SystemKey.Home to labels.home, SystemKey.Recent to labels.recent,
        )
        buttons.forEach { (key, label) -> NavigationButton(key, label, enabled, onAction) }
    }
}

@Composable
private fun NavigationButton(key: SystemKey, label: String, enabled: Boolean, onAction: (SystemKey) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background = if (pressed && enabled) navigationPressedBackground else Color.Transparent
    Box(
        Modifier.size(28.dp).clip(CircleShape).background(background).semantics { contentDescription = label }
            .clickable(interaction, null, enabled = enabled, role = Role.Button) { onAction(key) },
        contentAlignment = Alignment.Center,
    ) { NavigationIcon(key, if (enabled) navigationIconTint else navigationIconDisabledTint) }
}

@Composable
private fun NavigationIcon(key: SystemKey, color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (key) {
            SystemKey.Back -> drawPath(Path().apply {
                moveTo(size.width * .65f, size.height * .1f)
                lineTo(size.width * .25f, size.height * .5f)
                lineTo(size.width * .65f, size.height * .9f)
            }, color, style = stroke)
            SystemKey.Home -> drawCircle(color, radius = size.minDimension * .4f, style = stroke)
            SystemKey.Recent -> drawRoundRect(color, Offset(size.width * .12f, size.height * .12f),
                androidx.compose.ui.geometry.Size(size.width * .76f, size.height * .76f),
                CornerRadius(size.width * .12f), style = stroke)
        }
    }
}
