// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.compose

import ai.mobilerun.stream.android.DeviceStreamSession
import ai.mobilerun.stream.android.SystemKey
import ai.mobilerun.stream.core.ApprovalDecision
import ai.mobilerun.stream.core.PendingApproval
import ai.mobilerun.stream.core.StreamStatus
import ai.mobilerun.stream.core.StreamCredentials
import ai.mobilerun.stream.protocol.IceServer
import ai.mobilerun.stream.core.PeerConnectionState
import ai.mobilerun.stream.core.PeerListener
import ai.mobilerun.stream.core.PeerTransport
import ai.mobilerun.stream.core.PeerTransportFactory
import ai.mobilerun.stream.core.SignallingListener
import ai.mobilerun.stream.core.SignallingTransport
import ai.mobilerun.stream.core.SignallingTransportFactory
import ai.mobilerun.stream.core.VideoSize
import ai.mobilerun.stream.android.StreamConfig
import ai.mobilerun.stream.protocol.DataChannelSpec
import ai.mobilerun.stream.protocol.DataChannels
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.robolectric.RuntimeEnvironment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h900dp")
@OptIn(ai.mobilerun.stream.protocol.InternalStreamApi::class)
class DefaultUiTest {
    // Cross-module fixtures keep the SDK-created state's constructor internal to core.
    private fun reconnecting(attempt: Int): StreamStatus.Reconnecting =
        StreamStatus.Reconnecting::class.java.getDeclaredConstructor(Int::class.javaPrimitiveType)
            .newInstance(attempt)

    @get:Rule val compose = createComposeRule()

    @Test fun streamStatesAndRetry() {
        var status by mutableStateOf<StreamStatus>(StreamStatus.Connecting)
        var retries = 0
        compose.setContent { StreamTheme { Box {
            StreamOverlay(status, StreamLabels(connecting = "starting"), { retries++ })
        } } }
        compose.onNodeWithText("starting").assertIsDisplayed()
        compose.runOnIdle { status = reconnecting(2) }
        compose.onNodeWithText("reconnecting (2/6)").assertIsDisplayed()
        compose.runOnIdle { status = StreamStatus.Connected }
        compose.onNodeWithText("reconnecting (2/6)").assertDoesNotExist()
        compose.runOnIdle { status = StreamStatus.Unavailable }
        compose.onNodeWithText("device stream unavailable").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun customSlotsAndLabels() {
        var status by mutableStateOf<StreamStatus>(StreamStatus.Connecting)
        var retries = 0
        compose.setContent { Box {
            StreamOverlay(status, StreamLabels(connecting = "Preparing"), { retries++ },
                { state -> BasicText("Custom ${state.labels.connecting}") },
                { state -> StreamButton("Try again", state.retry) })
        } }
        compose.onNodeWithText("Custom Preparing").assertIsDisplayed()
        compose.runOnIdle { status = StreamStatus.Unavailable }
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun navigationMapsKeysAndBlocksDisplayOnly() {
        var enabled by mutableStateOf(true)
        val sent = mutableListOf<SystemKey>()
        compose.setContent { StreamNavigationBar({ sent += it }, enabled = enabled) }
        listOf("Back", "Home", "Recent").forEach { compose.onNodeWithContentDescription(it).performClick() }
        compose.runOnIdle {
            assertEquals(listOf(SystemKey.Back, SystemKey.Home, SystemKey.Recent), sent)
            enabled = false
        }
        compose.onNodeWithContentDescription("Home").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals(3, sent.size) }
    }

    @Test fun expiredAndUnknownApprovalsStillForwardDecisionsAndPendingDisables() {
        var pending by mutableStateOf(false)
        var current by mutableStateOf<PendingApproval?>(PendingApproval("one", "future_kind", emptyMap(), "invalid"))
        val sent = mutableListOf<ApprovalDecision>()
        compose.setContent { TaskApproval(current, { sent += it }, isPending = pending) }
        compose.onNodeWithText("Waiting for approval").assertIsDisplayed()
        compose.onNodeWithText("Approval expired").assertIsDisplayed()
        compose.onNodeWithText("Approve").performClick()
        compose.onNodeWithText("Deny").performClick()
        compose.runOnIdle {
            assertEquals(listOf(ApprovalDecision.Approve, ApprovalDecision.Deny), sent)
            pending = true
        }
        compose.onNodeWithText("Approve").assertIsNotEnabled()
        compose.onNodeWithText("Deny").assertIsNotEnabled()
        compose.runOnIdle { current = null }
        compose.onNodeWithText("Waiting for approval").assertDoesNotExist()
    }

    @Test fun paymentFieldsCustomActionsAndDeviceStayMounted() {
        var mounts = 0
        val card = PendingApproval("one", "payment_card", mapOf("label" to "Personal", "targetPackage" to "com.shop", "targetHost" to "shop.test"), "invalid")
        compose.setContent { TaskApproval(card, {}, labels = TaskApprovalLabels(paymentCardTitle = "Confirm"),
            device = {
                DisposableEffect(Unit) {
                    mounts++
                    onDispose { mounts-- }
                }
                BasicText("Video slot")
            },
            actions = { _ -> BasicText("Own actions") }) }
        compose.onNodeWithText("Confirm").assertIsDisplayed()
        compose.onNodeWithText("Personal").assertIsDisplayed()
        compose.onNodeWithText("shop.test").assertIsDisplayed()
        compose.onNodeWithText("Own actions").assertIsDisplayed()
        compose.onNodeWithText("Device").performClick()
        compose.onNodeWithText("Video slot").assertIsDisplayed()
        compose.onNodeWithText("Details").performClick()
        compose.runOnIdle { assertEquals(1, mounts) }
    }

    @Test
    @Config(qualifiers = "w400dp-h900dp-night")
    fun darkSystemDoesNotChangeDefaultThemeUnlessExplicitlyRequested() {
        var default = Color.Transparent
        var system = Color.Transparent
        var explicit = Color.Transparent
        compose.setContent {
            default = StreamTheme.tokens.background
            StreamTheme(followSystem = true) { system = StreamTheme.tokens.background }
            StreamTheme(StreamThemeTokens.dark()) { explicit = StreamTheme.tokens.background }
        }
        compose.runOnIdle {
            assertEquals(StreamThemeTokens.light().background, default)
            assertEquals(StreamThemeTokens.dark().background, system)
            assertEquals(StreamThemeTokens.dark().background, explicit)
        }
    }

    @Test fun deviceCompositionSurvivesSwitchesAcrossBothLayouts() {
        var width by mutableStateOf(375.dp)
        var mounted = 0
        var disposed = 0
        val card = PendingApproval("one", "payment_card",
            mapOf("label" to "Personal", "targetPackage" to "com.shop"), "invalid")
        compose.setContent {
            TaskApproval(card, {}, Modifier.requiredWidth(width), device = {
                DisposableEffect(Unit) {
                    mounted++
                    onDispose { disposed++ }
                }
                BasicText("Retained video")
            })
        }
        compose.onNodeWithText("Device").performClick()
        compose.onNodeWithText("Retained video").assertIsDisplayed()
        compose.onNodeWithText("Details").performClick()
        compose.onNodeWithText("Retained video").assertIsNotDisplayed()
        compose.runOnIdle { width = 1000.dp }
        compose.waitForIdle()
        compose.runOnIdle { width = 375.dp }
        compose.onNodeWithText("Device").performClick()
        compose.onNodeWithText("Retained video").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, mounted)
            assertEquals(0, disposed)
        }
    }

    private fun withSession(block: (DeviceStreamSession) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val session = DeviceStreamSession(RuntimeEnvironment.getApplication(),
            { StreamCredentials("wss://stream.example.test", "test") }, scope)
        try {
            block(session)
        } finally {
            session.close()
            scope.cancel()
        }
    }

    @Test fun showNavigationFalseOmitsBar() = withSession { session ->
        compose.setContent { DeviceStream(session, observeLifecycle = false, showNavigation = false) }
        compose.onNodeWithContentDescription("Home").assertDoesNotExist()
    }

    @Test fun stoppedShowsPillAndPlayWithoutNavigation() = withSession { session ->
        compose.setContent {
            DeviceStream(session, observeLifecycle = false, deviceState = "stopped", onResume = {})
        }
        compose.onNodeWithText("Device stopped").assertIsDisplayed()
        compose.onNodeWithContentDescription("Resume device").assertIsDisplayed()
        compose.onNodeWithContentDescription("Home").assertDoesNotExist()
    }

    @Test fun playResumesOnceThenStartingAndFailureRestoresPlay() = withSession { session ->
        var calls = 0
        var fail = true
        compose.setContent {
            DeviceStream(session, observeLifecycle = false, deviceState = "stopped", onResume = {
                calls++
                if (fail) throw IllegalStateException("denied")
                kotlinx.coroutines.awaitCancellation()
            })
        }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, calls) }
        compose.onNodeWithContentDescription("Resume device").assertIsDisplayed()
        compose.runOnIdle { fail = false }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.onNodeWithText("Starting").assertIsDisplayed()
        compose.onNodeWithContentDescription("Resume device").assertDoesNotExist()
        compose.onNodeWithText("Starting").performClick()
        compose.runOnIdle { assertEquals(2, calls) }
    }

    @Test fun leavingStoppedRemovesStoppedView() = withSession { session ->
        var state by mutableStateOf<String?>("stopped")
        compose.setContent {
            DeviceStream(session, observeLifecycle = false, deviceState = state, onResume = {})
        }
        compose.onNodeWithText("Device stopped").assertIsDisplayed()
        compose.runOnIdle { state = "ready" }
        compose.onNodeWithText("Device stopped").assertDoesNotExist()
        compose.onNodeWithContentDescription("Home").assertIsDisplayed()
    }

    @Test fun stoppedWithoutResumeOrFlagShowsPillOnly() = withSession { session ->
        var flag by mutableStateOf(false)
        compose.setContent {
            DeviceStream(session, observeLifecycle = false, deviceState = "stopped",
                onResume = if (flag) null else ({}), showResumeButton = false)
        }
        compose.onNodeWithText("Device stopped").assertIsDisplayed()
        compose.onNodeWithContentDescription("Resume device").assertDoesNotExist()
        compose.runOnIdle { flag = true }
        compose.onNodeWithContentDescription("Resume device").assertDoesNotExist()
    }

    @Test fun cancelledResumeBringsPlayBackAndRunsAgain() = withSession { session ->
        var calls = 0
        compose.setContent {
            DeviceStream(session, observeLifecycle = false, deviceState = "stopped", onResume = {
                calls++
                kotlinx.coroutines.withTimeout(1) { kotlinx.coroutines.awaitCancellation() }
            })
        }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Resume device")
            .fetchSemanticsNodes().isNotEmpty() && calls == 1 }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.waitUntil(5_000) { calls == 2 }
        compose.runOnIdle { assertEquals(2, calls) }
    }

    @Test fun leavingCompositionCancelsResume() = withSession { session ->
        var show by mutableStateOf(true)
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        compose.setContent {
            if (show) DeviceStream(session, observeLifecycle = false, deviceState = "stopped", onResume = {
                try { kotlinx.coroutines.awaitCancellation() } finally { cancelled.set(true) }
            })
        }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.onNodeWithText("Starting").assertIsDisplayed()
        compose.runOnIdle { show = false }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(true, cancelled.get()) }
    }

    @Test fun navigationNeedsLiveControlAndOpenChannel() {
        val live = StreamStatus.Connected
        assertEquals(true, navigationEnabled(true, live, true))
        assertEquals(false, navigationEnabled(false, live, true))
        assertEquals(false, navigationEnabled(true, StreamStatus.Connecting, true))
        assertEquals(false, navigationEnabled(true, live, false))
    }

    @Test fun resumeSettlingWhileStillStoppedBringsPlayBack() = withSession { session ->
        compose.setContent {
            DeviceStream(session, observeLifecycle = false, deviceState = "stopped", onResume = {})
        }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("Resume device")
            .fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Starting").assertDoesNotExist()
        compose.onNodeWithText("Device stopped").assertIsDisplayed()
    }

    @Test fun settleOfAnEarlierTargetIsIgnored() = withSession { first -> withSession { second ->
        var target by mutableStateOf(first)
        val calls = mutableListOf<kotlinx.coroutines.CompletableDeferred<Unit>>()
        compose.setContent {
            DeviceStream(target, observeLifecycle = false, deviceState = "stopped", onResume = {
                val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
                calls += gate
                gate.await()
            })
        }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.onNodeWithText("Starting").assertIsDisplayed()
        compose.runOnIdle { target = second }
        compose.onNodeWithContentDescription("Resume device").performClick()
        compose.onNodeWithText("Starting").assertIsDisplayed()
        compose.runOnIdle { calls[0].complete(Unit) }
        compose.waitForIdle()
        compose.onNodeWithText("Starting").assertIsDisplayed()
        compose.onNodeWithContentDescription("Resume device").assertDoesNotExist()
    } }

    private inner class Link(scope: CoroutineScope) {
        val signalling = mutableListOf<SignallingListener>()
        val peers = mutableListOf<PeerListener>()
        val controls = mutableListOf<DataChannelSpec>()
        val session = DeviceStreamSession(RuntimeEnvironment.getApplication(),
            { StreamCredentials("wss://stream.example.test", "test") }, scope, StreamConfig(),
            SignallingTransportFactory { _, listener ->
                signalling += listener
                object : SignallingTransport {
                    override fun send(text: String) = true
                    override fun close() = Unit
                }
            },
            PeerTransportFactory { _, channels, listener ->
                peers += listener
                controls += channels.first { it.id == DataChannels.control.id }
                listener.onConnectionState(PeerConnectionState.Connected)
                IdlePeer
            })

        /** Drives connection attempt [attempt] (0-based) to Connected; the control channel stays closed. */
        fun connect(attempt: Int = 0) {
            session.start()
            compose.waitUntil(5_000) { idle(); signalling.size > attempt }
            compose.runOnIdle {
                signalling[attempt].onOpen()
                signalling[attempt].onMessage("""{"type":"rtcConfiguration","rtcConfiguration":{"iceServers":[]}}""")
                signalling[attempt].onMessage("""{"type":"answer","sdp":"answer"}""")
            }
            compose.waitUntil(5_000) { idle(); peers.size > attempt && session.status.value == StreamStatus.Connected }
        }

        fun channel(attempt: Int, open: Boolean) = compose.runOnIdle { peers[attempt].onChannelState(controls[attempt], open) }

        /** Sets the frame size the renderer would report; the native track cannot run on the JVM. */
        fun frame(size: VideoSize?) {
            val media = session.javaClass.getDeclaredMethod("getMedia\$stream_android").apply { isAccessible = true }
                .invoke(session)
            @Suppress("UNCHECKED_CAST")
            val flow = media.javaClass.getDeclaredField("size").apply { isAccessible = true }
                .get(media) as kotlinx.coroutines.flow.MutableStateFlow<VideoSize?>
            flow.value = size
        }

        private fun idle() = org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    private fun withLink(block: (Link) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val link = Link(scope)
        try {
            block(link)
        } finally {
            link.session.close()
            scope.cancel()
        }
    }

    private fun navEnabled(enabled: Boolean) {
        val node = compose.onNodeWithContentDescription("Home")
        if (enabled) node.assertIsEnabled() else node.assertIsNotEnabled()
    }

    @Test fun closingSessionDisablesNavigation() = withLink { link ->
        compose.setContent { DeviceStream(link.session, observeLifecycle = false) }
        link.connect()
        link.channel(0, true)
        navEnabled(true)
        compose.runOnIdle { link.session.close() }
        listOf("Back", "Home", "Recent").forEach { compose.onNodeWithContentDescription(it).assertIsNotEnabled() }
    }

    @Test fun navigationFollowsTheControlChannel() = withLink { link ->
        compose.setContent { DeviceStream(link.session, observeLifecycle = false) }
        link.connect()
        navEnabled(false)
        link.channel(0, true)
        navEnabled(true)
        link.channel(0, false)
        navEnabled(false)
    }

    @Test fun lateEventsOfARetiredPeerDoNotChangeTheChannel() = withLink { link ->
        compose.setContent { DeviceStream(link.session, observeLifecycle = false) }
        link.connect(0)
        link.channel(0, true)
        compose.runOnIdle {
            link.peers[0].onConnectionState(PeerConnectionState.Failed)
            link.session.handleWake()
        }
        link.connect(1)
        link.channel(1, true)
        navEnabled(true)
        link.channel(0, false)
        navEnabled(true)
        link.channel(1, false)
        link.channel(0, true)
        navEnabled(false)
        compose.runOnIdle { assertEquals(false, link.session.controlOpen.value) }
    }

    @Test fun lateEventsAfterCloseDoNotReopenTheChannel() = withLink { link ->
        link.connect()
        link.channel(0, true)
        compose.runOnIdle { assertEquals(true, link.session.controlOpen.value) }
        compose.runOnIdle { link.session.close() }
        link.channel(0, true)
        compose.runOnIdle { assertEquals(false, link.session.controlOpen.value) }
    }

    @Test fun lateEventsAfterScopeCancellationDoNotReopenTheChannel() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val link = Link(scope)
        link.connect()
        link.channel(0, true)
        compose.runOnIdle { scope.cancel() }
        link.channel(0, true)
        compose.runOnIdle { assertEquals(false, link.session.controlOpen.value) }
    }

    private class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
    }

    private fun bounds(tag: String): Bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        .let { Bounds(it.left, it.top, it.right, it.bottom) }

    private val density get() = RuntimeEnvironment.getApplication().resources.displayMetrics.density

    private fun stage(size: VideoSize, phone: Boolean = true, navigation: @Composable () -> Unit) {
        compose.setContent { Box(Modifier.requiredSize(1000.dp, 800.dp).testTag("stage")) {
            PhoneStage(phone, size, navigation = navigation) { Box(Modifier.fillMaxSize().testTag("video")) }
        } }
    }

    private val defaultRow: @Composable () -> Unit = { StreamNavigationBar({}, Modifier.testTag("row")) }

    @Test fun heightLimitedVideoIsAsWideAsItsFitAndTheRowSitsBelow() {
        stage(VideoSize(360, 800, 0), navigation = defaultRow)
        val video = bounds("video")
        val row = bounds("row")
        val rowHeight = 36 * density
        assertEquals(800 * density - rowHeight, video.height, 1f)
        assertEquals(video.height * .45f, video.width, 1f)
        assertEquals(video.width, row.width, 1f)
        assertEquals(video.bottom, row.top, 1f)
        val stage = bounds("stage")
        assertEquals((stage.left + stage.right) / 2, (video.left + video.right) / 2, 1f)
    }

    @Test fun widthLimitedLandscapeVideoHasNoLetterboxBetweenVideoAndRow() {
        stage(VideoSize(1920, 1080, 0), navigation = defaultRow)
        val video = bounds("video")
        val row = bounds("row")
        assertEquals(1000 * density, video.width, 1f)
        assertEquals(1000 * density * 9 / 16, video.height, 1f)
        assertEquals(video.bottom, row.top, 1f)
        assertEquals(video.width, row.width, 1f)
        val stack = video.height + row.height
        assertEquals(bounds("stage").top + (800 * density - stack) / 2, video.top, 1f)
    }

    @Test fun tallCustomNavigationSlotIsBudgetedByItsMeasuredHeight() {
        stage(VideoSize(360, 800, 0), navigation = { Box(Modifier.fillMaxWidth().height(72.dp).testTag("row")) })
        val video = bounds("video")
        val row = bounds("row")
        assertEquals(72 * density, row.height, 1f)
        assertEquals(800 * density - 72 * density, video.height, 1f)
        assertEquals(video.height * .45f, video.width, 1f)
        assertEquals(video.width, row.width, 1f)
        assertEquals(video.bottom, row.top, 1f)
    }

    @Test fun emptyNavigationSlotReservesNothing() {
        stage(VideoSize(360, 800, 0), navigation = {})
        val video = bounds("video")
        assertEquals(800 * density, video.height, 1f)
        assertEquals(800 * density * .45f, video.width, 1f)
    }

    @Test fun nonStreamingStageFillsTheSpaceAboveTheRow() {
        stage(VideoSize(360, 800, 0), phone = false, navigation = defaultRow)
        val video = bounds("video")
        assertEquals(1000 * density, video.width, 1f)
        assertEquals(800 * density - 36 * density, video.height, 1f)
        assertEquals(1000 * density, bounds("row").width, 1f)
    }

    @Test fun navigationHeightIsMeasuredAtTheFittedWidthAndTheVideoRefitted() {
        val narrowHeight = 140.dp
        val wideHeight = 40.dp
        stage(VideoSize(360, 800, 0), navigation = {
            Layout({}, Modifier.testTag("row"), object : MeasurePolicy {
                private fun heightAt(width: Int, density: Density) =
                    with(density) { (if (width >= 500 * density.density) wideHeight else narrowHeight).roundToPx() }
                override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints):
                    MeasureResult {
                    val height = heightAt(constraints.maxWidth, this).coerceIn(constraints.minHeight, constraints.maxHeight)
                    return layout(constraints.maxWidth, height) {}
                }
                override fun IntrinsicMeasureScope.maxIntrinsicHeight(
                    measurables: List<IntrinsicMeasurable>, width: Int,
                ) = heightAt(width, this)
            })
        })
        val video = bounds("video")
        val row = bounds("row")
        assertEquals(140 * density, row.height, 1f)
        assertEquals(800 * density - 140 * density, video.height, 1f)
        assertEquals(video.height * .45f, video.width, 1f)
        assertEquals(video.bottom, row.top, 1f)
        assertEquals(bounds("stage").bottom, row.bottom, 1f)
    }

    @Test fun defaultNavigationRowKeepsAllButtonsInsideANarrowFittedWidth() {
        compose.setContent { Box(Modifier.requiredSize(1000.dp, 240.dp)) {
            PhoneStage(true, VideoSize(360, 800, 0), navigation = defaultRow) { Box(Modifier.fillMaxSize()) }
        } }
        val row = bounds("row")
        listOf("Back", "Home", "Recent").forEach { label ->
            val node = compose.onNodeWithContentDescription(label)
            node.assertHasClickAction()
            val b = node.fetchSemanticsNode().boundsInRoot
            assertEquals(true, b.left >= row.left - 0.5f && b.right <= row.right + 0.5f, "$label inside row")
        }
        assertEquals(36 * density, row.height, 1f)
    }

    @Test fun statusPillTextUsesTheThemeTypography() {
        val caption = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 23.sp)
        compose.setContent {
            StreamTheme(StreamThemeTokens.light().copy(typography = StreamTypography(caption = caption))) {
                StreamStatusPill("Connecting")
            }
        }
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Connecting").fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val style = results.single().layoutInput.style
        assertEquals(FontFamily.Monospace, style.fontFamily)
        assertEquals(23.sp, style.fontSize)
    }

    @Test fun layoutFollowsTheSizeOfTheSessionGivenToDeviceStream() = withLink { first -> withLink { second ->
        var target by mutableStateOf(first.session)
        compose.setContent { Box(Modifier.requiredSize(1000.dp, 800.dp)) {
            DeviceStream(target, observeLifecycle = false,
                navigationBar = { Box(Modifier.fillMaxWidth().height(36.dp).testTag("row")) })
        } }
        first.connect()
        second.connect()
        first.frame(VideoSize(540, 960, 0))
        compose.waitForIdle()
        val tall = (800 - 36) * density
        assertEquals(tall * .5625f, bounds("row").width, 1f)
        compose.runOnIdle { target = second.session }
        compose.waitForIdle()
        assertEquals(tall * 9f / 20f, bounds("row").width, 1f)
        second.frame(VideoSize(1920, 1080, 0))
        compose.waitForIdle()
        assertEquals(1000 * density, bounds("row").width, 1f)
    } }

    private object IdlePeer : PeerTransport {
        override val connectionState = PeerConnectionState.Connected
        override suspend fun createOffer(iceRestart: Boolean) = "offer"
        override suspend fun setRemoteAnswer(sdp: String) = Unit
        override suspend fun addRemoteCandidate(candidate: String, sdpMid: String?, sdpMLineIndex: Int?) = Unit
        override fun setIceServers(iceServers: List<IceServer>) = true
        override fun sendControl(bytes: ByteArray) = true
        override fun sendHover(bytes: ByteArray) = true
        override fun close() = Unit
    }

    @Test fun approvalErrorsHaveAssertiveLiveRegions() {
        val approval = PendingApproval("one", "future_kind", emptyMap(), "invalid")
        compose.setContent { TaskApproval(approval, {}, error = "Decision failed") }
        compose.onNodeWithText("Decision failed").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
    }

}
