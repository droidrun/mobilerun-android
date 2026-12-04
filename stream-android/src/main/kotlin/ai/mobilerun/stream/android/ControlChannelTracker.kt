// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.android

import ai.mobilerun.stream.core.PeerListener
import ai.mobilerun.stream.core.PeerTransport
import ai.mobilerun.stream.core.PeerTransportFactory
import ai.mobilerun.stream.core.PublishPeerTransport
import ai.mobilerun.stream.protocol.DataChannelSpec
import ai.mobilerun.stream.protocol.DataChannels
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the control data channel of the *current* peer is open. Events carry the generation of the
 * peer that reported them; a retired peer, a closed session or a cancelled scope can no longer change
 * the value. Checks and updates run under one lock so a late callback cannot overwrite a reset.
 */
internal class ControlChannelTracker {
    private val lock = Any()
    private var generation = 0
    private val open = MutableStateFlow(false)

    val isOpen: StateFlow<Boolean> = open.asStateFlow()

    /** Wraps [inner] so each created peer gets its own generation, retired when it closes. */
    fun track(inner: PeerTransportFactory) = PeerTransportFactory { configuration, channels, events ->
        val mine = begin()
        val listener = object : PeerListener by events {
            override fun onChannelState(channel: DataChannelSpec, open: Boolean) {
                if (channel.id == DataChannels.control.id) update(mine, open)
                events.onChannelState(channel, open)
            }
        }
        val peer = inner.create(configuration, channels, listener)
        val retiring = { retire(mine) }
        if (peer is PublishPeerTransport) RetiringPublishPeer(peer, peer, retiring) else RetiringPeer(peer, retiring)
    }

    /** The session is over: every peer so far is retired, so nothing reopens the channel. */
    fun end(): Unit = synchronized(lock) {
        generation++
        open.value = false
    }

    private fun begin(): Int = synchronized(lock) {
        generation++
        open.value = false
        generation
    }

    private fun update(peer: Int, value: Boolean): Unit = synchronized(lock) {
        if (peer == generation) open.value = value
    }

    private fun retire(peer: Int): Unit = synchronized(lock) {
        if (peer != generation) return
        generation++
        open.value = false
    }
}

// The engine finds publish support with `as? PublishPeerTransport`, so the wrapper must keep it.
private class RetiringPeer(private val peer: PeerTransport, private val retire: () -> Unit) : PeerTransport by peer {
    override fun close() {
        retire()
        peer.close()
    }
}

private class RetiringPublishPeer(
    private val peer: PeerTransport,
    publish: PublishPeerTransport,
    private val retire: () -> Unit,
) : PeerTransport by peer, PublishPeerTransport by publish {
    override fun close() {
        retire()
        peer.close()
    }
}
