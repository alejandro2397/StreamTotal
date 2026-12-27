package com.alejandro.streamtotal

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import com.pedro.encoder.Frame

class GamingTest {
    @Test fun androidSuccessRequiresCaptureData() {
        assertTrue(captureGranted(-1, true))
        assertFalse(captureGranted(-1, false))
        assertFalse(captureGranted(0, true))
        assertFalse(captureGranted(0, false))
    }

    @Test fun videoProfilesUseBitsPerSecondAndSelectedFps() {
        assertEquals(VideoProfile(640, 360, 1_050_000, 24), gamingProfile("360p"))
        assertEquals(VideoProfile(854, 480, 1_500_000, 30), gamingProfile("480p"))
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

    @Test fun twoPlatformsKeepIndependentStatusAndClock() {
        val yt = OutputState("YouTube", "enviando", 1_500_000)
        val tk = OutputState("TikTok", "enviando", 1_400_000)
        val down = OutputState("TikTok", "reintento 1/6")
        val failed = OutputState("YouTube", "revisa la clave", ended = true)
        val both = combineOutputs(listOf(yt, tk), GamingState(), 100L)
        assertEquals(2_900_000L, both.bitrate)
        val one = combineOutputs(listOf(yt, down), both, 200L)
        assertTrue(one.sending)
        assertEquals(100L, one.startedAt)
        assertEquals(yt.rate, one.bitrate)
        assertTrue(combineOutputs(listOf(failed, tk), both, 300L).sending)
        val retrying = combineOutputs(listOf(failed, down), one, 400L)
        assertTrue(retrying.running)
        assertFalse(retrying.sending)
        assertEquals(0L, retrying.startedAt)
        assertFalse(combineOutputs(listOf(failed, down.copy(ended = true)), retrying, 500L).running)
    }

    @Test fun singleDestinationNeverUsesAnInactiveSecondKey() {
        val primary = "rtmps://a.rtmps.youtube.com:443/live2/test"
        val second = buildRtmpEndpoint("rtmps://push.example.org:443/live/", "test2?session=rev-9&token=demo")
        assertEquals("rtmps://push.example.org:443/live/test2?session=rev-9&token=demo", second)
        assertEquals(listOf(primary), streamTargets(primary, second, false))
        assertEquals(listOf(primary, second), streamTargets(primary, second, true))
        assertTrue(streamTargets(primary, "", true).isEmpty())
        assertTrue(streamTargets(primary, primary, true).isEmpty())
        assertEquals("YouTube", destinationLabel(primary, 0))
        assertEquals("TikTok", destinationLabel("rtmps://live.tiktok.com/live/fake", 1))
        assertEquals("Destino 2", destinationLabel(second, 1))
    }

    @Test fun congestionCutsRateAndRecoveryIsGradual() {
        val rate = UploadRate(2_000_000, true)
        assertEquals(1_500_000, rate.target)
        assertEquals(1_125_000, rate.sample(true, true))
        repeat(10) { rate.sample(true, true) }
        assertEquals(700_000, rate.target)
        repeat(12) { rate.sample(false, false) }
        repeat(19) { rate.sample(false, true) }
        assertEquals(700_000, rate.target)
        assertEquals(775_000, rate.sample(false, true))
        repeat(300) { rate.sample(false, true) }
        assertEquals(2_000_000, rate.target)
    }

    @Test fun backoffIsBounded() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 8000L, 8000L, null), (0..6).map { retryDelayMs(it) })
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

    @Test fun dockStaysOnScreenAfterRotationAndExpansion() {
        for ((w,h) in listOf(720 to 330, 320 to 720, 280 to 230, 248 to 224)) {
            for (size in listOf(48 to 48, 248 to 224)) {
                for (x in listOf(-100, w+50)) for (y in listOf(-150,h/2,h+50)) {
                    val pos = DockPosition.released(w,h,x,y)
                    val (left,top) = pos.place(w,h,size.first,size.second,6)
                    assertTrue(left >= 0 && left + size.first <= w)
                    assertTrue(top >= 0 && top + size.second <= h)
                    assertEquals(x > 0,pos.right)
                }
            }
        }
        val where = DockPosition.released(800,360,100,180)
        assertEquals(6 to 156,where.place(800,360,48,48,6))
        assertEquals(6 to 68,where.place(800,360,248,224,6))
    }

    @Test fun outgoingMuteSilencesGameAndChimeOnlyInsideFrame() {
        val mixer = AlertMixer()
        val data = ByteArray(12) { 45 }
        mixer.muteOutput = true
        mixer.play(shortArrayOf(15000,12000))
        mixer.mixOutput(data,2,8)
        assertArrayEquals(byteArrayOf(45,45,0,0,0,0,0,0,0,0,45,45), data)
        mixer.muteOutput = false
        val next = ByteArray(8) { 35 }
        mixer.mixOutput(next,0,next.size)
        assertArrayEquals(ByteArray(8) { 35 },next)
    }

    @Test fun cornerCommentsCanWorkWithoutSpeechAndStillUseFilters() {
        val q = AlertQueue(AlertOptions(gameChat=true,commandOnly=false,blocked="spam"))
        assertTrue(q.add(AudienceEvent("yt:a","YouTube","Ale","Buen partido")))
        assertFalse(q.add(AudienceEvent("yt:b","YouTube","Ale","Spam")))
        assertEquals("Buen partido",q.next()?.message)
        assertNull(q.next())
    }

    @Test fun publicationRequiresCurrentPublicVideoNotJustAnActiveChat() {
        val id = "AbcD123_xyz"
        val row = JSONObject("""{"id":"$id","snippet":{"liveBroadcastContent":"live"},"status":{"privacyStatus":"public"},
            "liveStreamingDetails":{"activeLiveChatId":"chat"}}""")
        val page = JSONObject().put("items", org.json.JSONArray().put(row))
        assertEquals(VideoCheck.MISSING,videoCheck(JSONObject(),id))
        assertEquals(VideoCheck.UNKNOWN,videoCheck(page,id))
        val timing = row.getJSONObject("liveStreamingDetails")
        timing.put("actualStartTime","2026-12-25T23:00:00Z")
        assertEquals(VideoCheck.PUBLIC,videoCheck(page,id))
        assertEquals(VideoCheck.UNKNOWN,videoCheck(page,"different"))
        row.getJSONObject("status").put("privacyStatus","unlisted")
        assertEquals(VideoCheck.UNLISTED,videoCheck(page,id))
        row.getJSONObject("status").put("privacyStatus","private")
        assertEquals(VideoCheck.PRIVATE,videoCheck(page,id))
        row.getJSONObject("status").put("privacyStatus","public")
        row.getJSONObject("snippet").put("liveBroadcastContent","upcoming")
        assertEquals(VideoCheck.UPCOMING,videoCheck(page,id))
        row.getJSONObject("snippet").put("liveBroadcastContent","live")
        timing.put("actualEndTime","2026-12-25T23:09:07Z")
        assertEquals(VideoCheck.ENDED,videoCheck(page,id))
    }

    @Test fun rateIsNeverPublicationAndStaleSamplesExpire() {
        val output = OutputState("YouTube","enviando",1_600_000)
        val state = combineOutputs(listOf(output),GamingState(),200L)
        assertEquals("ENVIANDO",state.headline)
        for (check in VideoCheck.values()) {
            assertEquals(check == VideoCheck.PUBLIC, state.copy(publication = check).confirmed)
        }
        assertEquals(output,output.expireRate(7999))
        val expired = output.expireRate(8000)
        val down = combineOutputs(listOf(expired),state,8300)
        assertFalse(down.sending)
        assertNull(down.publication)
        assertEquals("SIN DATOS",down.headline)
        val partial = combineOutputs(listOf(expired,OutputState("TikTok","enviando",50)),state,8500)
        assertFalse(partial.copy(publication=VideoCheck.PUBLIC).confirmed)
        assertEquals("PARCIAL",partial.headline)
        assertFalse(state.copy(outputs=listOf(output,output),publication=VideoCheck.PUBLIC).confirmed)
        val stopped = state.copy(retries=2,droppedFrames=15,publication=VideoCheck.PUBLIC).stopped("Fin")
        assertTrue(stopped.status.contains("Reintentos 2"))
        assertTrue(stopped.status.contains("descartados 15"))
        assertFalse(stopped.confirmed)
    }

    @Test fun monitorIsOptionalAndDoesNotUseAChannelAsVideo() {
        val options = AlertOptions(youtube = "https://www.youtube.com/live/AbcD123_xyz?si=test")
        assertEquals(VideoCheck.OFF,checkSetup(options))
        assertEquals(VideoCheck.NEED_KEY,checkSetup(options.copy(checkVideo=true)))
        val ready = options.copy(checkVideo=true,googleKey="test")
        assertEquals(VideoCheck.CHECKING,checkSetup(ready))
        assertEquals(VideoCheck.NEED_LINK,checkSetup(ready.copy(youtube="@canal")))
        assertEquals(VideoCheck.NEED_LINK,checkSetup(ready.copy(youtube="rtmps://example.org/live2/invalid")))
    }

    @Test fun pressureRespondsToMediaLossOrSustainedQueueButIgnoresBriefPeaks() {
        val pressure = UploadPressure()
        assertFalse(pressure.sample(50_000,1_500_000,false,false))
        assertFalse(pressure.sample(0,1_500_000,false,false))
        assertFalse(pressure.sample(50_000,1_500_000,false,false))
        assertTrue(pressure.sample(50_000,1_500_000,false,false))
        assertTrue(pressure.sample(0,1_500_000,true,false))
        assertTrue(pressure.sample(0,1_500_000,false,true))
        assertTrue(pressure.sample(100_000,1_500_000,false,false))
    }

    @Test fun lightProfileReducesPixelRateAndRecoversOnlyAfterQuietPeriod() {
        val light = gamingProfile("360p")
        val regular = gamingProfile("480p")
        assertTrue(light.width * light.height * light.fps < regular.width * regular.height * regular.fps)
        val rate = UploadRate(light.bitrate,false)
        repeat(30) { rate.sample(true,true) }
        assertEquals(480_000,rate.target)
        repeat(19) { rate.sample(false,true) }
        assertEquals(480_000,rate.target)
        assertEquals(555_000,rate.sample(false,true))
        repeat(300) { rate.sample(false,true) }
        assertEquals(light.bitrate,rate.target)
    }

    @Test fun markersKeepFirstOriginAndRejectOfflineOrAccidentalDoubleTaps() {
        val journal = BroadcastLog(gamingProfile("360p"))
        val live = GamingState(running = true,bitrate = 1_000_000)
        journal.mark(500)
        assertNull(journal.finish(500))
        journal.update(live,1_000)
        journal.mark(6_000)
        journal.mark(7_000)
        journal.update(live.copy(bitrate = 0),9_000)
        journal.mark(11_000)
        journal.update(live.copy(retries = 2),15_000)
        journal.mark(17_000)
        val report = requireNotNull(journal.finish(19_000))
        assertEquals(listOf(5L,16L), report.marks)
        assertEquals(18L,report.seconds)
        assertEquals(2,report.retries)
        assertTrue(report.strained)
        assertEquals(report,BroadcastReview.decode(report.encode()))
        assertTrue(report.timestamps().contains("00:00:16"))
        assertNull(BroadcastReview.decode("corrupt"))
        assertNull(BroadcastReview.decode(null))
    }

    @Test fun fpsSamplesAreIndependentOfDestinationsAndQuietScreensAreNotNetworkLoss() {
        val journal = BroadcastLog(gamingProfile("480p"))
        val live = GamingState(running = true,bitrate = 1_000_000)
        journal.fps(1)
        repeat(30) { journal.update(live,it.toLong()) }
        repeat(5) { journal.fps(14) }
        repeat(10) { journal.fps(30) }
        val report = requireNotNull(journal.finish(20_000))
        assertEquals(15,report.samples)
        assertTrue(report.lowFps)
        assertFalse(report.strained)
        journal.update(live.copy(audioDrops=1),21_000)
        assertTrue(requireNotNull(journal.finish(22_000)).strained)
    }

    @Test fun reviewLimitsMarkersAndNeverStoresProviderText() {
        val journal = BroadcastLog(gamingProfile("480p"))
        journal.update(GamingState("private",true,100_000L,outputs=listOf(OutputState("hidden"))),0)
        repeat(40) { journal.mark(it*4000L) }
        val review = requireNotNull(journal.finish(200_000))
        assertEquals(30,review.marks.size)
        assertFalse("private" in review.encode())
        assertFalse("hidden" in review.encode())
    }

    @Test fun outputMeterSupportsBothChannelsFrameBoundsAndMute() {
        val mixer = AlertMixer()
        val pcm = byteArrayOf(-1,127,0,0,0,-128,-1,127)
        mixer.mixOutput(pcm,2,4)
        assertEquals(32768,mixer.takePeak())
        assertEquals(0,mixer.takePeak())
        mixer.muteOutput = true
        mixer.mixOutput(pcm,2,4)
        assertEquals(0,mixer.takePeak())
        assertEquals(0,peak16(pcm,2,4))
        assertEquals(32767,peak16(pcm,0,2))
        assertEquals(0,peak16(pcm,0,1))
        assertEquals(0f,gain(-1),0f)
        assertEquals(1f,gain(113),0f)
        assertEquals(.35f,gain(35),.001f)
    }

    @Test fun silentChatIsOptInAndVoiceCommandStillUsesModeration() {
        val options = AlertOptions(showChat=true,readChat=true,blocked="prohibido")
        val regular = AudienceEvent("1","YouTube","Ale","Hola")
        assertFalse(AlertQueue(options).add(regular))
        assertFalse(AlertQueue(options.copy(showChat=false,silentChat=true)).add(regular))
        val q = AlertQueue(options.copy(silentChat=true))
        assertTrue(q.add(regular))
        assertTrue(q.add(regular.copy(id="2",message="!VOZ Dale")))
        assertFalse(q.add(regular.copy(id="3",message="prohibido")))
        assertFalse(requireNotNull(q.next()).allowSpeech)
        val command = requireNotNull(q.next())
        assertTrue(command.allowSpeech)
        assertEquals("Dale",command.message)
    }

    @Test fun staleCommentsExpireButSupportKeepsPriority() {
        var now = 0L
        val q = AlertQueue(AlertOptions(gameChat=true,commandOnly=false)) { now }
        val chat = AudienceEvent("1","YouTube","Luz","Vamos")
        assertTrue(q.add(chat))
        assertTrue(q.add(chat.copy(id="2",support=true)))
        now = 14_999L
        assertFalse(q.add(chat.copy(id="duplicate")))
        now = 15_000L
        assertTrue(q.add(chat.copy(id="3")))
        assertTrue(requireNotNull(q.next()).support)
        assertEquals("3",q.next()?.id)
        assertNull(q.next())
    }

    @Test fun countersFollowTheSelectedActiveVideoAndHandleAbsentValues() {
        val id = "AbcD123_xyz"
        val row = JSONObject("""{"id":"$id","snippet":{"liveBroadcastContent":"live"},
            "status":{"privacyStatus":"public"},"liveStreamingDetails":{"actualStartTime":"time","concurrentViewers":"328"},
            "statistics":{"likeCount":"0","viewCount":"9000"}}""")
        val page = JSONObject().put("items", org.json.JSONArray().put(row))
        assertEquals(YouTubeCounts(328L,0L),videoSnapshot(page,id).counts)
        assertNull(videoSnapshot(page,"wrong").counts)
        row.getJSONObject("status").put("privacyStatus","unlisted")
        val details = row.getJSONObject("liveStreamingDetails")
        details.remove("concurrentViewers")
        row.getJSONObject("statistics").put("likeCount","4500000000")
        assertEquals(YouTubeCounts(null,4500000000L),videoSnapshot(page,id).counts)
        details.put("concurrentViewers","-1")
        row.remove("statistics")
        assertEquals(YouTubeCounts(null,null),videoSnapshot(page,id).counts)
        details.put("actualEndTime","time")
        assertNull(videoSnapshot(page,id).counts)
        val query = videoQuery(id)
        assertTrue(query.getValue("part").contains("statistics"))
        assertTrue(query.getValue("fields").contains("concurrentViewers"))
        assertTrue(query.getValue("fields").contains("statistics/likeCount"))
    }

    @Test fun countsClearWhenYoutubeStopsEvenIfAnotherDestinationIsSending() {
        val live = GamingState(running=true,bitrate=100,counts=YouTubeCounts(5,2))
        val partial = combineOutputs(listOf(OutputState("YouTube"),OutputState("Otro","enviando",100)),live,99)
        assertFalse(partial.youtubeSending)
        assertNull(partial.counts)
        assertNull(live.stopped("Fin").counts)
    }

    @Test fun anonymousIncreasesAreGroupedAndNeverBackfilledAfterReconnect() {
        val likes = LikeProgress()
        assertNull(likes.sample(20))
        assertNull(likes.sample(20))
        val first = requireNotNull(likes.sample(21))
        assertEquals(LikeThanks.TOTAL,first.thanks)
        assertFalse(first.support)
        assertEquals("¡Gracias por tu like!",first.words())
        assertNull(likes.sample(20))
        assertNull(likes.sample(21))
        assertNull(likes.sample(null))
        assertNull(likes.sample(30))
        val batch = requireNotNull(likes.sample(35))
        assertEquals("¡Gracias por sus likes!",batch.words())
        assertNotEquals(first.id,batch.id)
        assertNull(likes.sample(35))
    }

    @Test fun nameRequiresExplicitYoutubeCommandAndComesFromAuthor() {
        val row = JSONObject("""{"id":"123","authorDetails":{"displayName":"@Carlos"},
            "snippet":{"type":"textMessageEvent","authorChannelId":"channel","displayMessage":"!LIKE"}}""")
        val event = requireNotNull(youtubeEvent(row))
        assertFalse(AlertQueue(AlertOptions()).add(event))
        val q = AlertQueue(AlertOptions(thankNamed=true,blocked="spam"))
        assertFalse(q.add(event.copy(id="fb:5",kind="Facebook")))
        assertFalse(q.add(event.copy(id="yt:6",message="!like Carlos")))
        assertFalse(q.add(event.copy(id="yt:7",author="Spam")))
        assertFalse(q.add(event.copy(id="yt:8",chatAuthorId="")))
        assertTrue(q.add(event))
        assertFalse(q.add(event.copy(id="yt:9",author="otro")))
        val named = requireNotNull(q.next())
        assertEquals("Carlos, gracias por tu like.",named.words())
        assertFalse(named.support)
        assertEquals("",named.chatAuthorId)
        assertTrue(q.add(event.copy(id="yt:10",chatAuthorId="different")))
        q.remove("yt:10")
        assertNull(q.next())
    }

    @Test fun namedThanksSuppressNearbyAggregatesAndPaidMessagesKeepPriority() {
        var now = 100L
        val q = AlertQueue(AlertOptions(thankNamed=true,thankTotals=true)) { now }
        val event = AudienceEvent("yt:chat","YouTube","Luis","!like",chatAuthorId="channel")
        val tracker = LikeProgress()
        tracker.sample(1)
        assertTrue(q.add(requireNotNull(tracker.sample(2))))
        assertTrue(q.add(event))
        assertFalse(q.add(requireNotNull(tracker.sample(3))))
        assertTrue(q.add(event.copy(id="yt:paid",support=true,kind="Super Chat")))
        assertTrue(requireNotNull(q.next()).support)
        assertEquals(LikeThanks.NAMED, q.next()?.thanks)
        assertNull(q.next())
        now += 30_000
        assertTrue(q.add(requireNotNull(tracker.sample(4))))
    }

    @Test fun likeMelodyDucksWhenVoiceEntersAndRespectsVolume() {
        val tune = ShortArray(SAMPLE_RATE) { 1000 }
        val voice = shortArrayOf(2000)
        val mix = soundtrack(tune,voice,100,like=true)
        assertEquals(660,mix.first().toInt())
        assertEquals(2200,mix[SAMPLE_RATE*35/100].toInt())
        assertTrue(soundtrack(tune,voice,0,like=true).isEmpty())
        assertArrayEquals(voice,soundtrack(shortArrayOf(),voice,100,like=true))
    }

    @Test fun gamingAudioKeepsEveryByteWithSmallCodecBuffersAndShortTails() {
        for (size in listOf(4, 2048, 4096, 4100, 8192, 12288, 17884, 32768)) {
            val data = ByteArray(size + 16) { (it * 37 + it / 211).toByte() }
            val original = Frame(data,8,size,1_700_001L)
            val queue = mutableListOf<Frame>()
            sendGamingPcm(original) { queue.add(it) }
            val written = java.io.ByteArrayOutputStream()
            for (frame in queue) {
                assertTrue(frame.size in 4..4096 && frame.size % 4 == 0)
                assertEquals(original.timeStamp + (written.size()/4)*1_000_000L/44100,frame.timeStamp)
                // Same limited write behavior as RootEncoder's BaseEncoder.processInput.
                written.write(frame.buffer,frame.offset,minOf(4096,frame.size))
            }
            assertArrayEquals(data.copyOfRange(8,size+8),written.toByteArray())
            assertEquals(8,original.offset)
            assertEquals(size,original.size)
        }
    }

    @Test fun invalidPcmDoesNotReachTheEncoder() {
        val data = ByteArray(32)
        for (frame in listOf(Frame(data,0,0,0L), Frame(data,-1,4,0L),
            Frame(data,1,32,0L),Frame(data,0,3,0L))) {
            sendGamingPcm(frame) { fail("Invalid buffer") }
        }
    }

    @Test fun captureDelaysAreMeasuredAgainstPcmDurationAndSurviveSaving() {
        val stats = AudioCadence()
        val log = BroadcastLog(gamingProfile("360p"))
        log.update(GamingState(running=true,bitrate=1234),0)
        val original = requireNotNull(log.finish(2000))
        stats.record(8192,0)
        stats.record(8192,46440)
        stats.record(16384,139320)
        stats.record(4096,162540)
        assertEquals(0,stats.includeIn(original).capturePauses)
        stats.record(4096,335760)
        val review = stats.includeIn(original)
        assertEquals(1,review.capturePauses)
        assertEquals(150L,review.longestDelayMs)
        assertEquals(16384,review.largestRead)
        assertFalse(review.strained)
        assertEquals(0L,review.audio)
        assertEquals(review,BroadcastReview.decode(review.encode()))
        val legacy = JSONObject(review.encode())
        listOf("capturePauses","longestDelayMs","largestRead").forEach { legacy.remove(it) }
        assertEquals(original,BroadcastReview.decode(legacy.toString()))
    }

    @Test fun alertsRestoreBothStereoChannelsGraduallyAcrossReads() {
        val mixer = AlertMixer()
        val sound = ShortArray(8192)
        mixer.play(sound)
        val data = java.nio.ByteBuffer.allocate(sound.size*4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        repeat(sound.size*2) { data.putShort(10000) }
        for (i in 0 until sound.size*4 step 4096) mixer.mixOutput(data.array(),i,4096)
        assertEquals(10000,data.getShort(0).toInt())
        assertEquals(10000,data.getShort(data.capacity()-4).toInt())
        assertTrue(data.getShort(4096).toInt() in 5199..5201)
        for (i in 4 until data.capacity() step 4) {
            assertEquals(data.getShort(i),data.getShort(i+2))
            assertTrue(kotlin.math.abs(data.getShort(i) - data.getShort(i-4)) <= 11)
        }
    }
}
