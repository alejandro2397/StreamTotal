package com.alejandro.streamtotal

import org.junit.Assert.*
import org.junit.Test

class GamingTest {
    @Test fun androidSuccessRequiresCaptureData() {
        assertTrue(captureGranted(-1, true))
        assertFalse(captureGranted(-1, false))
        assertFalse(captureGranted(0, true))
        assertFalse(captureGranted(0, false))
    }

    @Test fun videoProfilesUseBitsPerSecondAtThirtyFps() {
        assertEquals(VideoProfile(854, 480, 2_000_000, 30), gamingProfile("480p"))
        assertEquals(VideoProfile(1280, 720, 3_500_000, 30), gamingProfile("720p"))
        assertEquals(VideoProfile(1920, 1080, 5_500_000, 30), gamingProfile("1080p"))
        assertEquals(gamingProfile("720p"), gamingProfile(null))
    }

    @Test fun migrateOldYoutubeAddressesAndAppendKeyOnce() {
        val base = "rtmps://a.rtmps.youtube.com:443/live2"
        for (server in listOf("rtmp://a.rtmp.youtube.com/live2/", "rtmps://a.rtmp.youtube.com:443/live2",
                "rtmps://a.rtmps.youtube.com/live2", base, "$base/test-key")) {
            assertEquals("$base/test-key", buildRtmpEndpoint(server, " test-key "))
        }
        assertEquals("", buildRtmpEndpoint("$base/wrong", "test-key"))
        assertEquals("", buildRtmpEndpoint(base, ""))
        assertEquals("", buildRtmpEndpoint(base, "$base/test-key"))
        assertEquals("rtmps://example.org/app/key", buildRtmpEndpoint("rtmps://example.org/app/", "key"))
    }

    @Test fun clockStartsOnTrafficAndStaleTrafficCannotRestartStoppedSession() {
        val waiting = GamingState("Conectado", true)
        assertFalse(waiting.live)
        assertFalse(waiting.traffic(0, 20).live)
        val live = waiting.traffic(2_000_000, 50)
        assertTrue(live.live)
        assertEquals(50L, live.traffic(1_000_000, 70).startedAt)
        assertEquals(0L, live.traffic(0, 80).startedAt)
        assertFalse(GamingState().traffic(2_000_000, 100).live)
    }

    @Test fun retryOnlyNetworkErrorsAndKeepPrivateDetailsOutOfMessages() {
        assertTrue(classifyFailure("No response from server").retryable)
        for (error in listOf("Endpoint malformed", "NetStream.Publish.BadName",
                "NetConnection.Connect.Rejected", "SSLHandshakeException", "unauthorized")) {
            val failure = classifyFailure("$error private-key")
            assertFalse(failure.retryable)
            assertFalse(failure.message.contains("private-key"))
        }
    }
}
