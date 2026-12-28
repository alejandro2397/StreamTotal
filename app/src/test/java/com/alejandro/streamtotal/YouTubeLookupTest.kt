package com.alejandro.streamtotal

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class YouTubeLookupTest {
    private fun video(channel: String, withChat: Boolean = true): JSONObject {
        val data = JSONObject("""{"items":[{"id":"AbcD123_xyz","snippet":{"liveBroadcastContent":"live"},
            "status":{"privacyStatus":"public"},"statistics":{"likeCount":"3"},
            "liveStreamingDetails":{"actualStartTime":"2026-12-28T12:00:00Z","concurrentViewers":"12"}}]}""")
        val item = data.getJSONArray("items").getJSONObject(0)
        item.getJSONObject("snippet").put("channelId",channel)
        if (withChat) item.getJSONObject("liveStreamingDetails").put("activeLiveChatId","chat")
        return data
    }

    @Test fun channelChatAndCountsUseOneLookupAndDoNotReplay() = runBlocking {
        val target = requireNotNull(youtubeTarget("https://www.youtube.com/@Example/live"))
        var now = 0L
        val lookup = YouTubeLookup(target) { now }
        val calls = mutableListOf<String>()
        val messages = mutableListOf<String>()
        val get: suspend (String,Map<String,String>) -> JSONObject = { path, args ->
            calls += path
            when (path) {
                "channels" -> JSONObject("""{"items":[{"id":"UC1"}]}""")
                "search" -> JSONObject("""{"items":[{"id":{"videoId":"AbcD123_xyz"}}]}""")
                "videos" -> {
                    assertTrue(args.getValue("fields").contains("activeLiveChatId"))
                    assertTrue(args.getValue("fields").contains("channelId"))
                    video("UC1")
                }
                else -> {
                    assertEquals("chat",args["liveChatId"])
                    JSONObject("""{"nextPageToken":"p","items":[{"id":"a","snippet":{"type":"textMessageEvent","displayMessage":"hola"}}]}""")
                }
            }
        }
        val chat = YouTubeChat(target, get, { messages += it.message }, {}, {}, lookup)
        chat.step()
        assertTrue(messages.isEmpty())
        assertEquals(YouTubeCounts(12,3), checkBroadcast(lookup,get).counts)
        chat.step()
        assertEquals(listOf("hola"),messages)
        now += 20_000
        assertEquals(VideoCheck.PUBLIC,checkBroadcast(lookup,get).check)
        assertEquals(listOf("channels","search","videos","liveChat/messages","liveChat/messages","videos"),calls)
    }

    @Test fun shortWaitAndReconnectionDoNotWasteSearches() = runBlocking {
        var now = 0L
        val lookup = YouTubeLookup(YouTubeTarget(channel="UC1")) { now }
        var calls = 0
        repeat(3) {
            val result = checkBroadcast(lookup) { _, _ -> calls++; JSONObject("""{"items":[]}""") }
            assertEquals(VideoCheck.SEARCHING,result.check)
        }
        assertEquals(1,calls)
        now += 20_000
        val found = checkBroadcast(lookup) { method, _ ->
            if (method == "search") JSONObject("""{"items":[{"id":{"videoId":"AbcD123_xyz"}}]}""") else video("UC1",false)
        }
        assertEquals(12L,found.counts?.viewers)
    }

    @Test fun channelMismatchAndAmbiguityNeverSupplyNumbers() = runBlocking {
        for (several in listOf(true,false)) {
            val result = checkBroadcast(YouTubeLookup(YouTubeTarget(channel="UC1"))) { path, _ ->
                if (path == "videos") video("UC2")
                else if (several) JSONObject("""{"items":[{},{}]}""")
                else JSONObject("""{"items":[{"id":{"videoId":"AbcD123_xyz"}}]}""")
            }
            assertEquals(VideoCheck.SELECTION,result.check)
            assertNull(result.counts)
        }
    }

    @Test fun actionableApiFailureAndDelayedViewerCount() = runBlocking {
        val error = checkBroadcast(YouTubeLookup(YouTubeTarget(video="AbcD123_xyz"))) { _,_ ->
            throw ApiError(403,"quotaExceeded")
        }
        assertTrue(error.detail.contains("Cuota"))
        val state = GamingState(running=true, bitrate=5L, outputs=listOf(OutputState("YouTube","ok",5L)),publication=VideoCheck.PUBLIC)
        assertEquals("◉ —",viewerBadge(state))
        assertEquals("◉ 0",viewerBadge(state.copy(counts=YouTubeCounts(0,4))))
        assertEquals("◉ 12",viewerBadge(state.copy(counts=YouTubeCounts(12,null))))
        assertEquals("…",viewerBadge(state.copy(bitrate=0)))
    }

    @Test fun quickSetupShowsRegularChatWithoutEnablingSpeech() {
        val saved = AlertOptions(youtube="@Example",googleKey="test",blocked="blocked")
        val tools = saved.withLiveTools()
        assertTrue(tools.enabled && tools.gameChat && tools.checkVideo && tools.silentChat)
        assertFalse(tools.readChat)
        val queue = AlertQueue(tools)
        assertTrue(queue.add(AudienceEvent("yt:1","YouTube","A","hola")))
        assertFalse(requireNotNull(queue.next()).allowSpeech)
        assertFalse(queue.add(AudienceEvent("yt:2","YouTube","B","blocked")))
        assertEquals(VideoCheck.OFF,checkSetup(gamingAlerts(tools,true)))
    }
}
