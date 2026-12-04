// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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

// Fixed like the navigation row: the stopped screen is black whatever StreamTheme says.
private val stoppedPillColors = StatusPillColors(
    background = Color.Black.copy(alpha = .8f),
    border = Color.White.copy(alpha = .15f),
    content = Color.White.copy(alpha = .7f),
)

internal fun isDeviceStopped(deviceState: String?): Boolean = deviceState == DEVICE_STATE_STOPPED

/**
 * Black screen with a status pill and, when allowed, a Play button. Tapping Play calls [onResume]
 * once; "Starting" shows until [deviceState] changes or [onResume] settles (returns or throws).
 * The resume state belongs to [target]: a settle from a resume started for an earlier target is ignored.
 */
@Composable
internal fun DeviceStopped(
    target: Any,
    deviceState: String?,
    labels: StreamLabels,
    onResume: (suspend () -> Unit)?,
    showResumeButton: Boolean,
    modifier: Modifier = Modifier,
) {
    val resumeState = remember(target) { mutableStateOf(false) }
    val resuming by resumeState
    val scope = rememberCoroutineScope()
    LaunchedEffect(target, deviceState) { resumeState.value = false }
    val canResume = showResumeButton && onResume != null && !resuming
    Box(modifier.fillMaxSize().background(Color.Black)) {
        val pillModifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
        if (resuming) {
            StatusPill(labels.starting, pillModifier, stoppedPillColors) { Spinner(it) }
        } else {
            StatusPill(labels.stopped, pillModifier, stoppedPillColors) { PowerIcon(it) }
        }
        if (canResume) ResumeButton(labels.resume, Modifier.align(Alignment.Center)) {
            resumeState.value = true
            scope.launch {
                try {
                    onResume()
                } catch (failed: Exception) {
                    if (failed is CancellationException) throw failed
                } finally {
                    // Writes the state of the target that started this resume, not the current one.
                    resumeState.value = false
                }
            }
        }
    }
}

@Composable
private fun ResumeButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(56.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Color.White)
            .semantics { contentDescription = label }.clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            drawPath(Path().apply {
                moveTo(size.width * .3f, size.height * .15f)
                lineTo(size.width * .85f, size.height * .5f)
                lineTo(size.width * .3f, size.height * .85f)
                close()
            }, Color.Black)
        }
    }
}

@Composable
private fun PowerIcon(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
        drawArc(color, -60f, 300f, false, topLeft = Offset(size.width * .12f, size.height * .18f),
            size = androidx.compose.ui.geometry.Size(size.width * .76f, size.height * .76f), style = stroke)
        drawLine(color, Offset(size.width * .5f, size.height * .05f), Offset(size.width * .5f, size.height * .5f),
            stroke.width, StrokeCap.Round)
    }
}
