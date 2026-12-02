// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val DEVICE_STATE_STOPPED = "stopped"

internal fun isDeviceStopped(deviceState: String?): Boolean = deviceState == DEVICE_STATE_STOPPED

/**
 * Black screen with a status pill and, when allowed, a Play button. Tapping Play calls [onResume]
 * once; "Starting" shows until [deviceState] changes or [onResume] throws.
 */
@Composable
internal fun DeviceStopped(
    deviceState: String?,
    labels: StreamLabels,
    onResume: (suspend () -> Unit)?,
    showResumeButton: Boolean,
    modifier: Modifier = Modifier,
) {
    var resuming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(deviceState) { resuming = false }
    val canResume = showResumeButton && onResume != null && !resuming
    Box(modifier.fillMaxSize().background(Color.Black)) {
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (resuming) StatusPill(labels.starting) { Spinner() }
            else StatusPill(labels.stopped) { PowerIcon() }
            if (canResume) ResumeButton(labels.resume) {
                if (resuming) return@ResumeButton
                resuming = true
                scope.launch {
                    try {
                        onResume()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failed: Exception) {
                        resuming = false
                    }
                }
            }
        }
    }
}

@Composable
private fun ResumeButton(label: String, onClick: () -> Unit) {
    val t = StreamTheme.tokens
    Box(
        Modifier.size(56.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(t.primary)
            .semantics { contentDescription = label }.clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            drawPath(Path().apply {
                moveTo(size.width * .3f, size.height * .15f)
                lineTo(size.width * .85f, size.height * .5f)
                lineTo(size.width * .3f, size.height * .85f)
                close()
            }, t.primaryForeground)
        }
    }
}

@Composable
private fun PowerIcon() {
    val color = StreamTheme.tokens.mutedForeground
    Canvas(Modifier.size(14.dp)) {
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
        drawArc(color, -60f, 300f, false, topLeft = Offset(size.width * .12f, size.height * .18f),
            size = androidx.compose.ui.geometry.Size(size.width * .76f, size.height * .76f), style = stroke)
        drawLine(color, Offset(size.width * .5f, size.height * .05f), Offset(size.width * .5f, size.height * .5f),
            stroke.width, StrokeCap.Round)
    }
}
