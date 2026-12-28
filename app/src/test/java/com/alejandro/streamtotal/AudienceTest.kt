package com.alejandro.streamtotal

import org.json.JSONObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudienceTest {
    @Test fun leavingAlertsRejectsLateResourcesAndReleasesOnlyOnce() {
        val trial = ChatTrial()
        val log = mutableListOf<String>()
        val end = trial.attach({ assertTrue(trial.disposed); log += "feed" }, { log += "player" })
        trial.dispose()
        end()
        trial.dispose()
        trial.attach({ log += "lateFeed" }, { log += "latePlayer" })()
        assertEquals(listOf("feed","player","lateFeed","latePlayer"), log)
    }

    @Test fun returnCodeOmitsSecrets() {
        val cause = IllegalStateException("secret https://example.org/private")
        cause.stackTrace = arrayOf(StackTraceElement("com.alejandro.streamtotal.MainActivityKt",
            "example", "MainActivity.kt", 321))
        assertEquals("G54-IllegalStateException-MainActivity-321",
            ReturnDiagnostic.code(RuntimeException("secret",cause)))
    }

    @Test fun leavingAlertsStopsChatBeforeGamingEvenIfNetworkCleanupFails() {
        val events = mutableListOf<String>()
        val trial = ChatTrial()
        val timeout = trial.attach(
            { events += "feed"; throw IllegalStateException("socket closed") },
            { events += "voice" }
        )
        trial.stop()
        events += "gaming"
        timeout()
        trial.stop()
        assertEquals(listOf("feed", "voice", "gaming"), events)
    }

    @Test fun staleTrialTimeoutCannotCloseNextPlayer() {
        val trial = ChatTrial()
        var stopped = 0
        val first = trial.attach({}, { stopped++ })
        val second = trial.attach({}, { stopped++ })
        first()
        assertEquals(1, stopped)
        second()
        trial.stop()
        assertEquals(2, stopped)
    }

    @Test fun channelCanVerifyAndSafeStartIsTemporary() {
        val saved = AlertOptions(enabled = true, readChat = true, checkVideo = true,
            youtube = "@AleFF", googleKey = "example", gameChat = true)
        assertEquals("@AleFF", youtubeTarget(saved.youtube)?.handle)
        assertEquals(VideoCheck.CHECKING, checkSetup(saved))
        val safe = gamingAlerts(saved, true)
        assertFalse(safe.enabled)
        assertEquals(VideoCheck.OFF, checkSetup(safe))
        assertSame(saved, gamingAlerts(saved, false))
        assertTrue(saved.enabled && saved.gameChat && saved.readChat)
    }

    @Test fun recognizeOnlyYoutubeVideoLinks() {
        val id = "A1b2C3d4_E-"
        listOf(id, "https://youtu.be/$id?t=2", "https://www.youtube.com/watch?v=$id&x=y",
            "https://youtube.com/live/$id?si=xyz").forEach { assertEquals(id,videoId(it)) }
        assertNull(videoId("https://notyoutube.com/watch?v=$id"))
        assertNull(videoId("https://youtube.com/@channel"))
    }

    @Test fun distinguishRealPaidEventsFromText() {
        val item = JSONObject("""{"id":"sample","authorDetails":{"displayName":"Ana"},"snippet":{"type":"superChatEvent","superChatDetails":{"amountDisplayString":"3 USD","userComment":"Hola"}}}""")
        val event = requireNotNull(youtubeEvent(item))
        assertTrue(event.support)
        assertEquals("3 USD",event.amount)
        assertEquals("Hola",event.message)
        assertTrue(event.words().contains("Ana"))
        item.getJSONObject("snippet").put("type","textMessageEvent").put("displayMessage","donated 100")
        assertFalse(requireNotNull(youtubeEvent(item)).support)
        val fb = facebookEvent(JSONObject("""{"id":"fb-id","message":"Super Chat 100","from":{"name":"Luis"}}"""))
        assertFalse(requireNotNull(fb).support)
    }

    @Test fun tipsNeedApprovalAndSuccessfulStatus() {
        val row = JSONObject("""{"type":"message","topic":"channel.tips","data":{"_id":"a","approved":"allowed","status":"success","donation":{"user":{"username":"Camila","email":"private@example.org"},"amount":5.9,"currency":"usd","message":"Saludos"}}}""")
        val tip = requireNotNull(elementsEvent(row))
        assertEquals("5.90 USD",tip.amount)
        assertFalse(tip.words().contains("@"))
        row.getJSONObject("data").put("approved","pending")
        assertNull(elementsEvent(row))
        row.getJSONObject("data").put("approved","allowed").put("status","failed")
        assertNull(elementsEvent(row))
    }

    @Test fun contributionsPrecedeChatAndNoRepeats() {
        val queue = AlertQueue(AlertOptions(readChat=true,blocked="ocultar"))
        val chat = AudienceEvent("yt:1","YouTube","Carla","!voz Buen partido")
        assertTrue(queue.add(chat))
        assertFalse(queue.add(chat))
        assertFalse(queue.add(chat.copy(id="2",message="mensaje sin comando")))
        assertFalse(queue.add(chat.copy(id="3",message="!voz https://example.org")))
        assertFalse(queue.add(chat.copy(id="4",message="!voz OCULTAR")))
        assertTrue(queue.add(chat.copy(id="paid",message="ocultar",support=true)))
        val first = requireNotNull(queue.next())
        assertTrue(first.support)
        assertEquals("",first.message)
        assertEquals("Buen partido",queue.next()?.message)
        assertNull(queue.next())
    }

    @Test fun chatDefaultsToOffAndDeletedMessagesAreRemoved() {
        val text = AudienceEvent("fb:2","Facebook","Juan","!voz Bien")
        assertFalse(AlertQueue(AlertOptions()).add(text))
        val q = AlertQueue(AlertOptions(showChat=true))
        assertTrue(q.add(text))
        q.remove(text.id)
        assertNull(q.next())
        assertFalse(q.add(text))
    }

    @Test fun mixerPreservesUnrelatedBytesAndClampsBothChannels() {
        val mx = AlertMixer()
        val bytes = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(7).putShort(30000).putShort(30000).putInt(9)
        mx.play(shortArrayOf(28000))
        mx.mix(bytes.array(),4,4)
        assertEquals(32767,bytes.getShort(4).toInt())
        assertEquals(32767,bytes.getShort(6).toInt())
        assertEquals(7,bytes.getInt(0))
        assertEquals(9,bytes.getInt(8))
        val dry = ByteArray(32) { 7 }
        assertArrayEquals(dry.copyOf(),mx.process(dry))
    }

    @Test fun resampleSpeechAndHonorMute() {
        val b = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(40).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(22050).putInt(44100).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(4).putShort(0).putShort(8000)
        val pcm = samples(b.array())
        assertArrayEquals(shortArrayOf(0,4000,8000,8000),pcm)
        assertTrue(soundtrack(shortArrayOf(),pcm,0).all { it.toInt() == 0 })
    }

    @Test fun acceptsOnlyYoutubeChannelsAndVideoLinks() {
        val handle = YouTubeTarget(handle = "@Mi_Canal")
        assertEquals(handle, youtubeTarget("@Mi_Canal"))
        assertEquals(handle, youtubeTarget("https://www.youtube.com/@Mi_Canal/live?x=3"))
        val id = "UC" + "a".repeat(22)
        assertEquals(YouTubeTarget(channel=id), youtubeTarget("https://youtube.com/channel/$id"))
        assertEquals(YouTubeTarget(video="a1b2c3d4e5f"),youtubeTarget("https://youtu.be/a1b2c3d4e5f"))
        assertNull(youtubeTarget("https://notyoutube.com/@Mi_Canal"))
        assertNull(youtubeTarget("@Mi Canal"))
        assertNull(youtubeTarget("https://youtube.com/@Mi_Canal/videos"))
    }

    @Test fun automaticLiveDiscoveryDoesNotReplayOrReadDeletedMessages() = runBlocking {
        val calls = mutableListOf<String>()
        val alerts = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var page = 0
        val chat = YouTubeChat(YouTubeTarget(handle="@Test"), { method, params ->
            calls.add(method)
            when (method) {
                "channels" -> {
                    assertEquals("@Test",params["forHandle"])
                    JSONObject("""{"items":[{"id":"UC1"}]}""")
                }
                "search" -> {
                    assertEquals("UC1",params["channelId"])
                    assertEquals("live",params["eventType"])
                    assertEquals("video",params["type"])
                    JSONObject("""{"items":[{"id":{"videoId":"v"}}]}""")
                }
                "videos" -> JSONObject("""{"items":[{"id":"v","snippet":{"channelId":"UC1"},"liveStreamingDetails":{"activeLiveChatId":"C"}}]}""")
                "liveChat/messages" -> {
                    assertEquals("C",params["liveChatId"])
                    when(page++) {
                        0 -> JSONObject("""{"nextPageToken":"A","pollingIntervalMillis":12000,"items":[{"id":"old","snippet":{"type":"textMessageEvent","displayMessage":"before"}}]}""")
                        else -> {
                            assertEquals("A",params["pageToken"])
                            JSONObject("""{"nextPageToken":"B","items":[
                              {"id":"1","snippet":{"type":"textMessageEvent","displayMessage":"!voz hola"}},
                              {"id":"2","snippet":{"type":"textMessageEvent","displayMessage":"deleted"}},
                              {"id":"2","snippet":{"type":"tombstone"}}]}""")
                        }
                    }
                }
                else -> error("unexpected request")
            }
        }, { alerts.add(it.message) }, { removed.add(it) }, {})
        assertEquals(12000L,chat.step())
        assertTrue(alerts.isEmpty())
        assertEquals(7000L,chat.step())
        assertEquals(listOf("!voz hola"),alerts)
        assertEquals(listOf("yt:2"),removed)
        assertEquals(listOf("channels","search","videos","liveChat/messages","liveChat/messages"),calls)
    }

    @Test fun ambiguousOrMissingChannelBroadcastIsBounded() = runBlocking {
        for (multiple in listOf(true,false)) {
            var calls = 0
            val target = YouTubeTarget(channel="UC1")
            var now = 0L
            val lookup = YouTubeLookup(target) { now }
            val chat = YouTubeChat(target, { method, _ ->
                assertEquals("search",method)
                calls++
                if (multiple) JSONObject("""{"items":[{},{}]}""") else JSONObject("""{"items":[]}""")
            }, {}, {}, {}, lookup)
            val failure = runCatching { repeat(7) { now += chat.step() } }.exceptionOrNull()
            assertTrue(failure is YouTubeStop)
            assertEquals(if (multiple) 1 else 6, calls)
        }
    }

    @Test fun quotaAndThrottlingAreDifferent() = runBlocking {
        var failure = apiError(403, """{"error":{"errors":[{"reason":"rateLimitExceeded"}]}}""")
        val chat = YouTubeChat(YouTubeTarget(video="v"), { method, _ ->
            assertEquals("videos",method)
            throw failure
        }, {}, {}, {})
        assertEquals(15000L,chat.step())
        assertEquals(30000L,chat.step())
        failure = apiError(403, """{"error":{"errors":[{"reason":"quotaExceeded"}]}}""")
        val stop = runCatching { chat.step() }.exceptionOrNull() as YouTubeStop
        assertTrue(stop.hint.contains("Cuota"))
        failure = apiError(400, """{"error":{"details":[{"reason":"API_KEY_INVALID"}]}}""")
        assertTrue((runCatching { chat.step() }.exceptionOrNull() as YouTubeStop).hint.contains("Clave"))
    }

    @Test fun youtubeGiftsAndMembershipsAreNotChatOrDuplicatePayments() {
        val row = JSONObject("""{"id":"g","authorDetails":{"displayName":"Luz"},"snippet":{"type":"giftEvent","giftDetails":{"giftName":"Flor","comboCount":3,"jewelsAmount":10}}}""")
        val gift = requireNotNull(youtubeEvent(row))
        assertTrue(gift.support)
        assertEquals("Flor × 3",gift.message)
        assertEquals("10 joyas",gift.amount)
        val queue = AlertQueue(AlertOptions())
        assertTrue(queue.add(gift))
        row.getJSONObject("snippet").getJSONObject("giftDetails").put("comboCount",4)
        assertFalse(queue.add(requireNotNull(youtubeEvent(row))))
        row.getJSONObject("snippet").put("type","membershipGiftingEvent")
        assertNull(youtubeEvent(row))
        row.getJSONObject("snippet").put("membershipGiftingDetails", JSONObject().put("giftMembershipsCount",5))
        assertTrue(requireNotNull(youtubeEvent(row)).words().contains("5 membresías"))
        row.getJSONObject("snippet").put("type","giftMembershipReceivedEvent")
        assertNull(youtubeEvent(row))
    }
}
