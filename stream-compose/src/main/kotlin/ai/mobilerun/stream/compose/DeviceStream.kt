// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.compose

import ai.mobilerun.stream.android.DeviceStreamSession
import ai.mobilerun.stream.android.DeviceStreamView
import ai.mobilerun.stream.android.StreamLifecycle
import ai.mobilerun.stream.android.SystemKey
import ai.mobilerun.stream.core.InputGeometry
import ai.mobilerun.stream.core.StreamStatus
import ai.mobilerun.stream.core.VideoSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The navigation slot's immutable state and guarded action callback. */
@Immutable
public class StreamNavigationState internal constructor(
    public val canControl: Boolean,
    public val labels: StreamLabels,
    public val onAction: (SystemKey) -> Unit,
)

/** Immutable connection overlay state with a retry action. */
@Immutable
public class StreamOverlayState internal constructor(
    public val status: StreamStatus,
    public val labels: StreamLabels,
    public val retry: () -> Unit,
)

private val defaultPlaceholder: @Composable BoxScope.(StreamOverlayState) -> Unit = { state ->
    StreamStatusPill(state.labels.statusLabel(state.status), Modifier.align(Alignment.BottomStart).padding(16.dp))
}
private val defaultUnavailable: @Composable BoxScope.(StreamOverlayState) -> Unit = { state ->
    DefaultUnavailable(state.retry, state.labels)
}

/**
 * Video, connection overlay and optional navigation. The app owns session start/close.
 * Every slot has default content; set [showNavigation] to false (or pass an empty navigation lambda)
 * to omit the bar. Overlay slots receive a BoxScope for alignment. One control state blocks
 * unavailable/display-only input.
 *
 * When [deviceState] is `"stopped"` the stopped view replaces video, overlays and publish controls,
 * no input is sent and the navigation bar is hidden. The session stays host-owned: do not start it
 * while the device is stopped. [onResume] is called when the user taps Play.
 *
 * @param deviceState the device state reported by the API, or null when unknown.
 * @param onResume starts the device; "Starting" shows until [deviceState] changes or it settles
 *   (returns or throws). If the device is still stopped, Play shows again.
 * @param showNavigation false omits the built-in navigation bar.
 * @param showResumeButton false hides the Play button while the device is stopped.
 */
@Composable
public fun DeviceStream(
    session: DeviceStreamSession,
    modifier: Modifier = Modifier,
    hasControl: Boolean = true,
    labels: StreamLabels = StreamLabels(),
    observeLifecycle: Boolean = true,
    showPublishControls: Boolean = true,
    requestPublishPermissions: (suspend (ai.mobilerun.stream.core.PublishOptions) -> Unit)? = null,
    deviceState: String? = null,
    onResume: (suspend () -> Unit)? = null,
    showNavigation: Boolean = true,
    showResumeButton: Boolean = true,
    placeholder: @Composable BoxScope.(StreamOverlayState) -> Unit = defaultPlaceholder,
    unavailable: @Composable BoxScope.(StreamOverlayState) -> Unit = defaultUnavailable,
    navigationBar: @Composable (StreamNavigationState) -> Unit = {
        StreamNavigationBar(it.onAction, enabled = it.canControl, labels = it.labels)
    },
) {
    val status by session.status.collectAsState()
    val closed by session.closed.collectAsState()
    val stopped = isDeviceStopped(deviceState)
    val controlOpen by session.controlOpen.collectAsState()
    val videoSize by session.videoSize.collectAsState()
    val canControl = hasControl && !closed && status != StreamStatus.Unavailable
    val navEnabled = navigationEnabled(canControl, status, controlOpen)
    val context = LocalContext.current
    var view by remember { mutableStateOf<DeviceStreamView?>(null) }
    val navigation = remember(navEnabled, labels, view) {
        StreamNavigationState(navEnabled, labels) { if (navEnabled) view?.sendSystemKey(it) }
    }
    LaunchedEffect(session) {
        try { awaitCancellation() } finally {
            withContext(NonCancellable) { session.disconnectPublish() }
        }
    }
    DisposableEffect(session, context, observeLifecycle) {
        val lifecycle = if (observeLifecycle) StreamLifecycle(context, session) else null
        onDispose { lifecycle?.close() }
    }
    val streaming = !stopped && status == StreamStatus.Connected
    PhoneStage(
        phone = streaming,
        videoSize = videoSize ?: DEFAULT_VIDEO_SIZE,
        modifier = modifier.background(StreamTheme.tokens.background),
        navigation = { if (showNavigation && !stopped) navigationBar(navigation) },
    ) {
        val publishActivity = remember { mutableLongStateOf(0L) }
        Box(Modifier.fillMaxSize().observePublishProximity { publishActivity.longValue++ }) {
            if (stopped) {
                DeviceStopped(session, deviceState, labels, onResume, showResumeButton)
            } else {
                AndroidView(
                    factory = { DeviceStreamView(it).also { created -> view = created } },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = {
                        it.detach()
                        if (view === it) view = null
                    },
                    update = {
                        it.hasControl = canControl
                        it.attach(session)
                    },
                )
                StreamOverlay(status, labels, session::retry, placeholder, unavailable)
                SessionPublishControls(session, status, closed, showPublishControls, labels,
                    Modifier.align(Alignment.BottomCenter).padding(16.dp), requestPublishPermissions, publishActivity.longValue)
            }
        }
    }
}

/** Frame size assumed (9:20) until the first frame and after a stream change. */
internal val DEFAULT_VIDEO_SIZE = VideoSize(9, 20, 0)

/**
 * Lays out [video] above [navigation]. While [phone] the video area is the frame [videoSize] fitted
 * (by the same rule as the renderer) into the width and the height left by the navigation slot's measured
 * height, the navigation row has the video's width directly below it, and both are centered. Otherwise
 * the video fills the space the navigation slot leaves.
 */
@Composable
internal fun PhoneStage(
    phone: Boolean,
    videoSize: VideoSize,
    modifier: Modifier = Modifier,
    navigation: @Composable () -> Unit,
    video: @Composable () -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val bar = subcompose(StageSlot.Navigation, navigation)
        fun barHeightAt(width: Int) = bar.maxOfOrNull { it.maxIntrinsicHeight(width) } ?: 0
        fun freeHeightFor(barHeight: Int) = when {
            constraints.hasBoundedHeight -> (constraints.maxHeight - barHeight).coerceAtLeast(0)
            else -> Int.MAX_VALUE / 2
        }
        fun fitBelow(barHeight: Int): InputGeometry? =
            if (phone) InputGeometry.fit(constraints.maxWidth, freeHeightFor(barHeight), videoSize) else null
        // Pass 1 budgets the container width; pass 2 re-measures the row at the fitted width (D27).
        var barHeight = barHeightAt(constraints.maxWidth)
        var fitted = fitBelow(barHeight)
        if (fitted != null) {
            val atFittedWidth = barHeightAt(fitted.width.roundToInt())
            if (atFittedWidth != barHeight) {
                barHeight = atFittedWidth
                fitted = fitBelow(barHeight)
            }
        }
        val freeHeight = freeHeightFor(barHeight)
        val videoWidth = fitted?.width?.roundToInt() ?: constraints.maxWidth
        val videoHeight = fitted?.height?.roundToInt() ?: freeHeight
        val picture = subcompose(StageSlot.Video, video).map {
            it.measure(Constraints.fixed(videoWidth, videoHeight))
        }
        val row = bar.map {
            it.measure(Constraints(minWidth = videoWidth, maxWidth = videoWidth, maxHeight = barHeight))
        }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else videoWidth
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else videoHeight + barHeight
        layout(width, height) {
            val x = (width - videoWidth) / 2
            val y = (height - videoHeight - barHeight) / 2
            picture.forEach { it.place(x, y) }
            row.forEach { it.place(x, y + videoHeight) }
        }
    }
}

private enum class StageSlot { Video, Navigation }

/** Nav keys need a live stream, held control and an open control channel. */
internal fun navigationEnabled(canControl: Boolean, status: StreamStatus, controlOpen: Boolean): Boolean =
    canControl && status == StreamStatus.Connected && controlOpen

@Composable
internal fun BoxScope.StreamOverlay(
    status: StreamStatus,
    labels: StreamLabels,
    retry: () -> Unit,
    placeholder: @Composable BoxScope.(StreamOverlayState) -> Unit = defaultPlaceholder,
    unavailable: @Composable BoxScope.(StreamOverlayState) -> Unit = defaultUnavailable,
) {
    val overlay = remember(status, labels, retry) { StreamOverlayState(status, labels, retry) }
    when (status) {
        StreamStatus.Connected -> Unit
        StreamStatus.Unavailable -> Box(
            Modifier.fillMaxSize().background(StreamTheme.tokens.background),
        ) { unavailable(overlay) }
        else -> placeholder(overlay)
    }
}

@Composable
private fun BoxScope.DefaultUnavailable(retry: () -> Unit, labels: StreamLabels) {
    val tokens = StreamTheme.tokens
    Column(
        Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText(labels.unavailable, style = tokens.typography.caption.copy(color = tokens.mutedForeground))
        StreamButton(labels.retry, retry)
    }
}
