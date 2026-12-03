// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.android

import ai.mobilerun.stream.core.DevicePublishCapabilities
import ai.mobilerun.stream.core.PublishKind
import ai.mobilerun.stream.core.PublishOptions
import ai.mobilerun.stream.core.PublishState
import ai.mobilerun.stream.core.PeerListener
import ai.mobilerun.stream.core.PeerTransportFactory
import ai.mobilerun.stream.core.ReconnectPolicy
import ai.mobilerun.stream.core.SignallingTransportFactory
import ai.mobilerun.stream.core.StreamCredentialsProvider
import ai.mobilerun.stream.core.StreamError
import ai.mobilerun.stream.core.StreamSessionEngine
import ai.mobilerun.stream.core.StreamStats
import ai.mobilerun.stream.core.StreamStatus
import ai.mobilerun.stream.core.VideoSize
import ai.mobilerun.stream.core.serialDispatcher
import ai.mobilerun.stream.protocol.DataChannelSpec
import ai.mobilerun.stream.protocol.DataChannels
import ai.mobilerun.stream.protocol.InternalStreamApi
import ai.mobilerun.stream.protocol.SignallingTiming
import android.content.Context
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A live stream session to one Mobilerun cloud device: signalling WebSocket plus WebRTC, with the
 * same protocol as `@mobilerun/react`; input routing follows conformance v0.2.0.
 *
 * The session connects on [start], reports its progress in [status], exposes the received video
 * through the Android view. Input mapping and channel sends are handled by the view. When the
 * connection drops it rebuilds itself with exponential backoff and asks the
 * [credentials] provider for fresh credentials. After [ReconnectPolicy.MAX_ATTEMPTS] failed attempts
 * it reports
 * [StreamStatus.Unavailable] until [retry] or [handleWake] is called. Every failed attempt is also
 * reported on [errors] with a reason. It has no Android lifecycle coupling: the
 * app decides when to [start] and [close].
 *
 * **Threading.** Pass a [scope] on a background dispatcher (for example `Dispatchers.Default`): the
 * connection setup is a few milliseconds of native calls that should not run on the main thread.
 * All members may be called from any thread. The session ends, releasing everything on its own
 * serial context, when [close] is called or [scope] is cancelled.
 *
 * **Process-wide WebRTC state.** All sessions share one libwebrtc `PeerConnectionFactory` and one
 * `EglBase`, created on first use and kept for the life of the process. [close] releases a session's
 * peer connection, data channels and tracks, not those two.
 *
 * @param context any context; only the application context is kept.
 * @param credentials where the stream is and how to open it, see [StreamCredentialsProvider].
 * @param config options.
 * @param scope scope that bounds the session's lifetime and provides its dispatcher.
 */
public class DeviceStreamSession internal constructor(
    context: Context,
    credentials: StreamCredentialsProvider,
    scope: CoroutineScope,
    config: StreamConfig,
    signalling: SignallingTransportFactory,
    private val peers: PeerTransportFactory? = null,
    logger: ai.mobilerun.stream.core.StreamLogger? = null,
    private val prewarm: (Context) -> Unit = WebRtcRuntime::prewarm,
) {
    /** Creates a session with internal transport seams. */
    @InternalStreamApi
    public constructor(
        context: Context,
        credentials: StreamCredentialsProvider,
        scope: CoroutineScope,
        config: StreamConfig,
        signalling: SignallingTransportFactory,
        peers: PeerTransportFactory? = null,
        logger: ai.mobilerun.stream.core.StreamLogger? = null,
    ) : this(context, credentials, scope, config, signalling, peers, logger, WebRtcRuntime::prewarm)

    /** Creates a session; nothing happens until [start]. */
    public constructor(
        context: Context,
        credentials: StreamCredentialsProvider,
        scope: CoroutineScope,
        config: StreamConfig = StreamConfig(),
    ) : this(
        context,
        credentials,
        scope,
        config,
        OkHttpSignallingTransportFactory(defaultHttpClient),
    )

    private val appContext = context.applicationContext
    private val sessionJob = SupervisorJob(scope.coroutineContext[Job])
    private val serial = serialDispatcher(scope)
    private val worker = CoroutineScope(scope.coroutineContext + serial + sessionJob)
    private val visible = MutableStateFlow(true)
    private val mutableClosed = MutableStateFlow(false)
    /** Session disposal state used by the default UI. */
    @InternalStreamApi
    public val closed: StateFlow<Boolean> = mutableClosed.asStateFlow()
    private val mutableControlOpen = MutableStateFlow(false)
    /** Whether the control data channel of the current connection is open; used by the default UI. */
    @InternalStreamApi
    public val controlOpen: StateFlow<Boolean> = mutableControlOpen.asStateFlow()
    @Volatile private var activePeer: WebRtcPeerTransport? = null
    internal val media = StreamMedia(config.muted)
    private val nativePeers = WebRtcPeerTransportFactory(
        { WebRtcRuntime.factory(appContext) }, media, config.videoCodec, appContext, config.publishCapabilities)
    private val engine = StreamSessionEngine(
        scope = worker,
        credentials = credentials,
        signalling = { target, listener ->
            media.beginAttempt()
            signalling.open(target, listener)
        },
        peers = trackControlChannel(peers ?: PeerTransportFactory { configuration, channels, listener ->
            nativePeers.create(configuration, channels, listener).also {
                activePeer = it
                if (isClosed) activePeer = null
            }
        }),
        publishCapabilities = config.publishCapabilities,
        logger = logger,
        warn = { Log.w(LOG_TAG, it) },
    )

    private val sampler = StreamStatsSampler(worker, engine.status, visible) { parser ->
        activePeer?.sampleStats(parser)
    }

    // A new peer starts with the control channel closed; its listener reports the real state.
    private fun trackControlChannel(inner: PeerTransportFactory) = PeerTransportFactory { configuration, channels, events ->
        mutableControlOpen.value = false
        inner.create(configuration, channels, object : PeerListener by events {
            override fun onChannelState(channel: DataChannelSpec, open: Boolean) {
                if (channel.id == DataChannels.control.id) mutableControlOpen.value = open
                events.onChannelState(channel, open)
            }
        })
    }

    internal val isClosed: Boolean get() = closed.value || !sessionJob.isActive

    init {
        worker.launch(Dispatchers.Main.immediate) {
            val lifecycle = ProcessLifecycleOwner.get().lifecycle
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) engine.setVisible(false)
                if (event == Lifecycle.Event.ON_START) engine.setVisible(true)
            }
            lifecycle.addObserver(observer)
            try { awaitCancellation() } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { lifecycle.removeObserver(observer) }
            }
        }
        sessionJob.invokeOnCompletion {
            mutableClosed.value = true
            activePeer = null
        }
    }

    /** Device support snapshot; this never grants permission to publish. */
    public val publishCapabilities: DevicePublishCapabilities? = config.publishCapabilities

    /** Camera sender support verified in this connection's first offer. */
    public val cameraPublishSupported: Boolean get() = activePeer?.publishKinds?.contains(PublishKind.Video) == true

    /** Local media progress, independent of the viewer connection. */
    public val publishState: StateFlow<PublishState> get() = engine.publishState

    /** Host must obtain RECORD_AUDIO (and CAMERA for video) before calling. Never prompts itself. */
    public suspend fun startPublish(options: PublishOptions): PublishState = engine.startPublish(options)

    /** Runs the host permission flow only after server acceptance, before checking grants/capture. */
    @InternalStreamApi
    public suspend fun startPublishWithPermissions(options: PublishOptions, requestPermissions: suspend () -> Unit): PublishState =
        engine.startPublish(options) { withContext(Dispatchers.Main.immediate) { requestPermissions() } }

    /** Viewer removal/replacement ends publication with a disconnected state and error. */
    @InternalStreamApi
    public suspend fun disconnectPublish(): Unit = engine.disconnectPublish()

    /** Idempotent local teardown; viewing and downstream mute remain unchanged. */
    public suspend fun stopPublish(): Unit = engine.stopPublish()

    /** The connection status. */
    public val status: StateFlow<StreamStatus> get() = engine.status

    /**
     * One [StreamError] per failed connection attempt: the reason, the attempt number and whether
     * the session stopped retrying. Hot with no replay; collect it before [start] to see every error.
     */
    public val errors: SharedFlow<StreamError> get() = engine.errors

    /** Size and rotation of the received video; `null` until the first frame and while reconnecting. */
    public val videoSize: StateFlow<VideoSize?> get() = media.videoSize

    /** One-second inbound-video samples while connected, visible and collected; null otherwise. */
    public val stats: StateFlow<StreamStats?> = sampler.stats

    /**
     * The received video track for a renderer; `null` while there is none. It changes with every
     * reconnect; the attached view detaches the old track before attaching its replacement.
     */
    internal val videoTrack: StateFlow<VideoTrack?> get() = media.videoTrack

    /** The EGL context that renderers must be initialised with to show [videoTrack] without copies. */
    internal val eglBaseContext: EglBase.Context get() = WebRtcRuntime.eglBase.eglBaseContext

    /** Starts connecting. Does nothing if already started or closed. */
    public fun start() {
        if (isClosed) return
        if (peers == null) prewarm(appContext)
        engine.start()
    }

    /** Starts a new cycle after [StreamStatus.Unavailable]; otherwise does nothing. */
    public fun retry(): Unit = engine.retry()

    /** Pauses keep-alive messages while the host is hidden; does not end the session. */
    public fun setVisible(visible: Boolean) {
        this.visible.value = visible
        engine.setVisible(visible)
    }

    /** Retries a pending recovery immediately, or revives an unavailable session. Never starts a closed session. */
    public fun handleWake(): Unit = engine.handleWake()

    /** Releases the connection, channels and video. A closed session cannot be restarted. */
    public fun close() {
        mutableClosed.value = true
        mutableControlOpen.value = false
        activePeer = null
        sampler.close()
        engine.close()
        sessionJob.cancel()
    }

    /** Silences or enables the device audio. */
    public fun setMuted(muted: Boolean): Unit = media.setMuted(muted)

    /**
     * Sends [bytes], a control message such as `ControlMessages.touch(...)`, on the control channel.
     * Returns `false`, dropping them, if the channel is not open.
     */
    @InternalStreamApi
    public fun sendControl(bytes: ByteArray): Boolean = engine.sendControl(bytes)

    /**
     * Sends [bytes], a hover message, on the hover channel only, never on the control channel.
     * Returns `false`, dropping them, if the channel is not open.
     */
    @InternalStreamApi
    public fun sendHover(bytes: ByteArray): Boolean = engine.sendHover(bytes)

    /** Asks the device to open [url]: sent now if the connection is up, otherwise when it is. */
    public fun openUrl(url: String): Unit = engine.openUrl(url)

    /**
     * Takes a screenshot of the device.
     *
     * @return the image bytes, normally PNG.
     * @throws ai.mobilerun.stream.core.StreamNotConnectedException if the signalling socket is not open.
     * @throws ai.mobilerun.stream.core.StreamDisconnectedException if the connection ended while waiting.
     * @throws ai.mobilerun.stream.core.ScreenshotFailedException if the device could not take it.
     * @throws ai.mobilerun.stream.core.ScreenshotTimeoutException if no reply arrived within [timeout].
     */
    public suspend fun screenshot(
        timeout: Duration = SignallingTiming.SCREENSHOT_TIMEOUT_MS.milliseconds,
    ): ByteArray = engine.screenshot(timeout)

    private companion object {
        const val LOG_TAG = "MobilerunStream"
        val defaultHttpClient: OkHttpClient by lazy { OkHttpClient() }
    }
}
