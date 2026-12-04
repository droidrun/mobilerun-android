// Copyright 2026 Mobilerun
// SPDX-License-Identifier: Apache-2.0

package ai.mobilerun.stream.compose

import ai.mobilerun.stream.core.StreamStatus
import androidx.compose.ui.graphics.Color
import org.junit.Test
import kotlin.test.assertEquals

class ThemeLabelsTest {
    // Cross-module fixtures keep the SDK-created state's constructor internal to core.
    private fun reconnecting(attempt: Int, afterDrop: Boolean = false): StreamStatus.Reconnecting =
        StreamStatus.Reconnecting::class.java
            .getDeclaredConstructor(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            .newInstance(attempt, afterDrop)

    @Test fun reactLightTokens() {
        val t = StreamThemeTokens.light()
        assertEquals(listOf(0xFFFFFFFF, 0xFF0A0A0A, 0xFFFFFFFF, 0xFF0A0A0A, 0xFFF5F5F5, 0xFF737373,
            0xFFE5E5E5, 0xFFA1A1A1, 0xFF171717, 0xFFFAFAFA, 0xFFF5F5F5, 0xFF171717, 0xFFE7000B).map(::Color),
            listOf(t.background, t.foreground, t.card, t.cardForeground, t.muted, t.mutedForeground,
                t.border, t.ring, t.primary, t.primaryForeground, t.accent, t.accentForeground, t.destructive))
    }
    @Test fun reactDarkTokens() {
        val t = StreamThemeTokens.dark()
        assertEquals(listOf(0xFF0A0A0A, 0xFFFAFAFA, 0xFF171717, 0xFFFAFAFA, 0xFF262626, 0xFFA1A1A1,
            0xFF737373, 0xFFFAFAFA, 0xFF171717, 0xFF262626, 0xFFFAFAFA, 0xFFFF6467).map(::Color),
            listOf(t.background, t.foreground, t.card, t.cardForeground, t.muted, t.mutedForeground,
                t.ring, t.primary, t.primaryForeground, t.accent, t.accentForeground, t.destructive))
        assertEquals(Color.White.copy(alpha = .1f), t.border)
        assertEquals(Color.Red, t.copy(primary = Color.Red).primary)
    }
    @Test fun reconnectTakesPrecedenceOverDeviceState() {
        val labels = StreamLabels()
        assertEquals("starting", labels.copy(connecting = "starting").statusLabel(StreamStatus.Connecting))
        assertEquals("connecting", labels.statusLabel(StreamStatus.Connecting))
        assertEquals("reconnecting", labels.statusLabel(reconnecting(1)))
        assertEquals("reconnecting (2/6)", labels.statusLabel(reconnecting(2)))
        assertEquals("Recover 3", labels.copy(reconnectingAttempt = "Recover {attempt}").statusLabel(reconnecting(3)))
    }
    @Test fun disconnectedLabelShowsOnlyForTheFirstReconnectAfterADrop() {
        val labels = StreamLabels()
        assertEquals("disconnected", labels.statusLabel(reconnecting(1, afterDrop = true)))
        assertEquals("Lost", labels.copy(disconnected = "Lost").statusLabel(reconnecting(1, afterDrop = true)))
        assertEquals("reconnecting", labels.copy(disconnected = "Lost").statusLabel(reconnecting(1)))
        assertEquals("reconnecting (2/6)", labels.statusLabel(reconnecting(2, afterDrop = true)))
        assertEquals(labels, StreamLabels(connecting = "connecting"))
        assertEquals(false, labels == labels.copy(disconnected = "x"))
    }
    @Test fun approvalEnglishDefaultsMatchReact() {
        val t = TaskApprovalLabels()
        assertEquals(listOf("Approve payment", "Waiting for approval", "Card", "App", "Domain", "{time} left", "Approval expired",
            "Approve", "Deny", "Approval view", "Details", "Device"),
            listOf(t.paymentCardTitle, t.waiting, t.card, t.app, t.domain, t.timeLeft, t.expired, t.approve, t.deny, t.viewSwitch, t.details, t.device))
    }
    @Test fun stoppedLabelsDefaultsAndOverrides() {
        val labels = StreamLabels()
        assertEquals(listOf("Resume device", "Device stopped", "Starting"),
            listOf(labels.resume, labels.stopped, labels.starting))
        val custom = labels.copy(resume = "Go", stopped = "Off", starting = "Booting")
        assertEquals(listOf("Go", "Off", "Booting"), listOf(custom.resume, custom.stopped, custom.starting))
    }
    @Test fun oldPositionalShapeKeepsFieldMeanings() {
        val labels = StreamLabels("c", "rc", "ra", "u", "retry", "back", "home", "recent", "Lost")
        assertEquals(listOf("c", "recent", "Lost", "Microphone"),
            listOf(labels.connecting, labels.recent, labels.disconnected, labels.microphone))
        val copied = labels.copy("c2", "rc2", "ra2", "u2", "retry2", "back2", "home2", "recent2", "Gone")
        assertEquals(listOf("c2", "recent2", "Gone", "Device stopped"),
            listOf(copied.connecting, copied.recent, copied.disconnected, copied.stopped))
    }
}
