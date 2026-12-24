package com.versa.mobile.core

import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies every JSON wire fixture generated from Go's internal/core structs
 * decodes cleanly into Versa Mobile's Kotlin models without drift.
 */
class ContractJsonTest {
    private val fixtures: JsonObject by lazy {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "internal/core/testdata/contract_fixtures.json") }
            .first { it.exists() }
        CoreJson.parseToJsonElement(file.readText()).jsonObject
    }

    private fun raw(key: String): String =
        (fixtures[key] ?: error("missing fixture $key")).toString()

    private fun <T> fixture(key: String, s: KSerializer<T>): T =
        CoreJson.decodeFromString(s, raw(key))

    @Test
    fun startCoreConfigAndResult() {
        val cfg = fixture("startCoreConfig", CoreStartConfig.serializer())
        assertEquals("android-tv-uuid", cfg.deviceId)
        val reencoded = CoreJson.parseToJsonElement(CoreJson.encodeToString(CoreStartConfig.serializer(), cfg)) as JsonObject
        assertEquals(fixtures["startCoreConfig"]!!.jsonObject.keys, reencoded.keys)

        val ready = CoreRuntime.parse(raw("startCoreResult"))
        assertTrue(ready is CoreStart.Ready)
        val endpoint: CoreEndpoint = (ready as CoreStart.Ready).endpoint
        assertEquals("http://127.0.0.1:43210", endpoint.apiBaseUrl)
        assertTrue(CoreRuntime.parse("""{"error":"bind: address in use"}""") is CoreStart.Failed)
    }

    @Test
    fun errorBodyAndDomainModels() {
        val e: ErrorDetail = fixture("errorBody", ErrorBody.serializer()).error
        assertEquals("need_login", e.code)
        assertEquals(ErrorAction.LOGIN, e.action)

        val mode = fixture("modeInfo", ModeInfo.serializer())
        assertEquals(Mode.TVBOX, mode.id)
        val modes = fixture("modesResponse", ModesResponse.serializer()).modes
        assertEquals(listOf(Mode.TVBOX, Mode.LIVE), modes.map { it.id })

        val card = fixture("mediaCard", MediaCard.serializer())
        assertEquals(Mode.BILI, card.source)
        assertEquals(Aspect.LANDSCAPE, card.aspect)

        val channels: List<ChannelTab> = fixture("channelsResponse", ChannelsResponse.serializer()).channels
        assertEquals(listOf(ChannelKind.SHELVES, ChannelKind.LIVE), channels.map { it.kind })

        val feed = fixture("feedPage", FeedPage.serializer())
        assertNull(feed.hero)
        assertEquals(Aspect.POSTER, feed.shelves.single().aspect)

        val detail = fixture("detail", Detail.serializer())
        assertEquals("BV1xx411c7mD", detail.card!!.id)
        assertTrue(detail.canCollect)
        assertNull(CoreJson.decodeFromString(Detail.serializer(), """{"card":{},"routes":[]}""").card)
    }

    @Test
    fun playbackSocialAndSearchModels() {
        val req = fixture("playRequest", PlayRequest.serializer())
        assertEquals(Mode.BILI, req.source)
        val session = fixture("playSession", PlaySession.serializer())
        assertEquals(StreamType.HLS, session.streamKind)
        assertEquals(DanmakuMode.VOD, session.danmaku.mode)
        val actions: PlayActions = session.actions
        assertEquals(1234L, actions.likeCount)
        assertEquals(session, CoreJson.decodeFromString(PlaySession.serializer(), CoreJson.encodeToString(PlaySession.serializer(), session)))

        val progress = fixture("progressReport", ProgressReport.serializer())
        assertEquals(145, progress.positionSec)

        val interact = fixture("interaction", InteractRequest.serializer())
        assertEquals(InteractAction.LIKE, interact.action)

        val comments = fixture("commentPage", CommentPage.serializer())
        assertEquals("c1", comments.items.single().id)

        val search = fixture("searchResponse", SearchResponse.serializer())
        assertEquals(Mode.BILI, search.sections.single().source)

        val suggest = fixture("suggestResponse", SuggestResponse.serializer())
        assertEquals(listOf("三体"), suggest.suggestions)

        val danmaku: DanmakuItem = fixture("danmakuPage", DanmakuPage.serializer()).items.single()
        assertEquals("前方高能", danmaku.text)

        val qrStart = fixture("qrStart", QrStart.serializer())
        assertEquals(5, qrStart.pollIntervalSec)

        val qrPoll = fixture("qrPoll", QrPoll.serializer())
        assertTrue(qrPoll.slowDown)
    }

    @Test
    fun healthUpdateSourcesReaderAuthAndCompanionModels() {
        val health = fixture("health", Health.serializer())
        assertTrue(health.ok)

        val update = fixture("tvUpdate", TvUpdate.serializer())
        assertTrue(update.newer)
        val download = fixture("tvDownload", TvDownload.serializer())
        assertEquals("ready", download.state)

        val history = fixture("historyResponse", HistoryResponse.serializer())
        assertEquals("BV1xx411c7mD", history.items.single().id)

        val sources = fixture("tvboxSources", TvboxSources.serializer())
        assertEquals("sub-1", sources.activeSubId)

        // Mobile-specific direct TVBox source management models
        val sourceIn = TvSourceInput(kind = "sub", name = "全源聚合", url = "builtin://all-sources")
        val encodedIn = CoreJson.encodeToString(TvSourceInput.serializer(), sourceIn)
        assertEquals(sourceIn, CoreJson.decodeFromString(TvSourceInput.serializer(), encodedIn))

        val added = CoreJson.decodeFromString(TvSourceAdded.serializer(), """{"id":"s1","kind":"sub","name":"全源聚合"}""")
        assertEquals("s1", added.id)

        val presetsResp = CoreJson.decodeFromString(
            TvPresetsResponse.serializer(),
            """{"presets":[{"name":"全源聚合","url":"builtin://all-sources"}]}""",
        )
        val preset: TvPreset = presetsResp.presets.single()
        assertEquals("builtin://all-sources", preset.url)

        val disk = fixture("diskListing", DiskListing.serializer())
        val entry: DiskEntry = disk.entries.single()
        assertTrue(entry.isVideo)

        val lives = fixture("liveGroups", LiveGroups.serializer())
        val group: LiveGroup = lives.groups.single()
        assertEquals("CCTV1", group.channels.single().name)

        val auth = fixture("authStatus", AuthStatus.serializer())
        val biliAuth: AuthModeStatus = auth.modes["bili"]!!
        assertTrue(biliAuth.signedIn)

        val chapter = fixture("readChapter", ReadChapter.serializer())
        assertEquals(listOf("落雪了。", "天黑了。"), chapter.paragraphs)
        val readProgress = fixture("readProgress", ReadProgress.serializer())
        assertEquals(chapter.bookId, readProgress.bookId)

        val proxy = fixture("proxyUpdate", ProxyUpdate.serializer())
        assertEquals("http://127.0.0.1:7890", proxy.proxyUrl)

        val peers = fixture("companionPeers", CompanionPeers.serializer())
        val peer: CompanionPeer = peers.peers.single()
        assertEquals("peer-1", peer.id)

        val pairReq = fixture("pairRequest", PairRequest.serializer())
        assertEquals("123456", pairReq.code)
        assertTrue(fixture("pairResult", PairResult.serializer()).paired)
        assertTrue(fixture("companionStatus", CompanionStatus.serializer()).online)

        // Douyin social / comment / chat / share / author profile models
        val postedComment = CoreJson.decodeFromString(Comment.serializer(), """{"id":"c1","author":"u","text":"赞"}""")
        assertEquals("c1", postedComment.id)
        val dyComment = CoreJson.decodeFromString(DouyinComment.serializer(), """{"id":"c2","author":"u","text":"[赞]","pics":["/api/v1/image?x=1"]}""")
        assertEquals(1, dyComment.pics.size)
        val cReq = DouyinCommentPostReq("v1", "不错", "r1")
        assertEquals(cReq, CoreJson.decodeFromString(DouyinCommentPostReq.serializer(), CoreJson.encodeToString(DouyinCommentPostReq.serializer(), cReq)))
        val chat = CoreJson.decodeFromString(DouyinChat.serializer(), """{"id":"ch1","peerName":"好友","messages":[{"text":"hi"}]}""")
        assertEquals("好友", chat.peerName)
        val sf = CoreJson.decodeFromString(DouyinShareFriend.serializer(), """{"id":"u1","name":"群聊","group":true}""")
        assertTrue(sf.group)
        val sReq = DouyinShareSendReq("v1", "u1", "群聊", true)
        assertEquals(sReq, CoreJson.decodeFromString(DouyinShareSendReq.serializer(), CoreJson.encodeToString(DouyinShareSendReq.serializer(), sReq)))
        val prof = CoreJson.decodeFromString(DouyinProfile.serializer(), """{"secUid":"sec1","name":"创作者","followers":100}""")
        assertEquals(100, prof.followers)
        val folder = CoreJson.decodeFromString(DouyinFolder.serializer(), """{"id":"f1","name":"学习","cover":""}""")
        assertEquals("学习", folder.name)
        val cfReq = DouyinCreateFolderReq("新文件夹")
        assertEquals(cfReq, CoreJson.decodeFromString(DouyinCreateFolderReq.serializer(), CoreJson.encodeToString(DouyinCreateFolderReq.serializer(), cfReq)))
        val pfReq = DouyinPutFolderReq("v1", "f1", "学习", listOf("f1"))
        assertEquals(pfReq, CoreJson.decodeFromString(DouyinPutFolderReq.serializer(), CoreJson.encodeToString(DouyinPutFolderReq.serializer(), pfReq)))
        val clReq = DouyinCommentLikeReq("v1", "c1", false, true)
        assertEquals(clReq, CoreJson.decodeFromString(DouyinCommentLikeReq.serializer(), CoreJson.encodeToString(DouyinCommentLikeReq.serializer(), clReq)))
        val vaReq = DouyinVideoActionReq("v1", true)
        assertEquals(vaReq, CoreJson.decodeFromString(DouyinVideoActionReq.serializer(), CoreJson.encodeToString(DouyinVideoActionReq.serializer(), vaReq)))
        val csReq = DouyinChatSendReq("ch1", 12L, false, "你好")
        assertEquals(csReq, CoreJson.decodeFromString(DouyinChatSendReq.serializer(), CoreJson.encodeToString(DouyinChatSendReq.serializer(), csReq)))
        val uCard = CoreJson.decodeFromString(DouyinUserCard.serializer(), """{"secUid":"u1","name":"博主","followers":99}""")
        assertEquals(99, uCard.followers)
    }

    @Test
    fun settingsRoundTripAndEvents() {
        val core = fixtures["settings"]!!.jsonObject
        val s = CoreJson.decodeFromString(TvSettings.serializer(), core.toString())
        val back = CoreJson.parseToJsonElement(CoreJson.encodeToString(TvSettings.serializer(), s)) as JsonObject
        assertEquals(core.keys, back.keys)

        assertEquals(CoreEvent.RemoteSearch("三体", "all"), CoreEvent.parse(raw("eventRemoteSearch")))
        assertEquals(
            CoreEvent.AuthUpdated(Mode.BILI, true, "u"),
            CoreEvent.parse("""{"type":"auth.updated","payload":{"mode":"bili","signedIn":true,"account":"u"}}"""),
        )
        assertTrue(CoreEvent.parse("""{"type":"unknown.x","payload":{}}""") is CoreEvent.Unknown)

        val req = fixture("bridgeRequest", BridgeRequest.serializer())
        assertEquals("webview.eval", req.method)
        val resp = fixture("bridgeReply", BridgeResponse.serializer())
        assertEquals("2", (resp.result as JsonObject)["value"]!!.jsonPrimitive.content)

        val script = NativeReverseBridge.awaitScript("e1", "1+1")
        assertTrue(script.contains("__versaBridge.done(\"e1\""))
        assertFalse(script.contains("eval("))
    }

    @Test
    fun castModelsAndEventsRoundTrip() {
        val dev = CastDevice(
            id = "uuid:tv-living",
            name = "客厅电视",
            location = "http://192.168.1.50:49152/desc.xml",
            controlUrl = "http://192.168.1.50:49152/av",
            serviceType = "urn:schemas-upnp-org:service:AVTransport:1",
            host = "192.168.1.50",
            renderingControlUrl = "http://192.168.1.50:49152/rc",
            renderingServiceType = "urn:schemas-upnp-org:service:RenderingControl:1",
            manufacturer = "Sony",
            modelName = "Bravia",
        )
        val devicesResp = CoreJson.decodeFromString(
            CastDevicesResponse.serializer(),
            """{"devices":[${CoreJson.encodeToString(CastDevice.serializer(), dev)}]}""",
        )
        assertEquals(dev, devicesResp.devices.single())

        val probeReq = CastProbeRequest(location = dev.location)
        assertEquals(probeReq, CoreJson.decodeFromString(CastProbeRequest.serializer(), CoreJson.encodeToString(CastProbeRequest.serializer(), probeReq)))

        val assetResp = CoreJson.decodeFromString(CastAssetResponse.serializer(), """{"assetId":"asset-1234"}""")
        assertEquals("asset-1234", assetResp.assetId)

        val startReq = CastStartRequest(
            device = dev,
            sessionId = "sess-1",
            source = Mode.BILI,
            title = "测试视频",
            mediaKind = "video",
            positionSec = 120,
            localIp = "192.168.1.42",
        )
        assertEquals(startReq, CoreJson.decodeFromString(CastStartRequest.serializer(), CoreJson.encodeToString(CastStartRequest.serializer(), startReq)))

        val ctrlReq = CastControlRequest(action = "seek", positionSec = 300, volume = 50, muted = false)
        assertEquals(ctrlReq, CoreJson.decodeFromString(CastControlRequest.serializer(), CoreJson.encodeToString(CastControlRequest.serializer(), ctrlReq)))

        val status = CastStatus(
            active = true,
            device = dev,
            sessionId = "sess-1",
            source = Mode.BILI,
            title = "测试视频",
            mediaKind = "video",
            transportState = "PLAYING",
            positionSec = 120,
            durationSec = 1800,
            volume = 45,
            canVolume = true,
        )
        val statusJson = CoreJson.encodeToString(CastStatus.serializer(), status)
        assertEquals(status, CoreJson.decodeFromString(CastStatus.serializer(), statusJson))

        val ev = CoreEvent.parse("""{"type":"cast.state","payload":$statusJson}""")
        assertTrue(ev is CoreEvent.CastState)
        assertEquals(status, (ev as CoreEvent.CastState).status)
    }
}
