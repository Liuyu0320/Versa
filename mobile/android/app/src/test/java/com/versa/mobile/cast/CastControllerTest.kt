package com.versa.mobile.cast

import com.versa.mobile.core.CastControlRequest
import com.versa.mobile.core.CastDevice
import com.versa.mobile.core.CastStartRequest
import com.versa.mobile.core.CastStatus
import com.versa.mobile.core.CoreClient
import com.versa.mobile.core.CoreEndpoint
import com.versa.mobile.core.Mode
import com.versa.mobile.core.PlaySession
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit & HTTP protocol stress tests for Versa Mobile's all-platform TV cast layer.
 */
class CastControllerTest {

    private val sampleDevice = CastDevice(
        id = "uuid:tv-1",
        name = "客厅电视",
        location = "http://192.168.1.50:49152/desc.xml",
        controlUrl = "http://192.168.1.50:49152/av",
        serviceType = "urn:schemas-upnp-org:service:AVTransport:1",
        host = "192.168.1.50",
        renderingControlUrl = "http://192.168.1.50:49152/rc",
        renderingServiceType = "urn:schemas-upnp-org:service:RenderingControl:1",
    )

    @Test
    fun allTenPlatformsMapToExpectedMediaKind() {
        val videoModes = listOf(
            Mode.TVBOX, Mode.BILI, Mode.HONGGUO, Mode.RENREN,
            Mode.YOUTUBE, Mode.DOUYIN, Mode.TIKTOK, Mode.LIVE,
        )
        videoModes.forEach { m ->
            assertEquals("Mode ${m.id} should cast as video", "video", castMediaKindForMode(m))
        }
        assertEquals("audio", castMediaKindForMode(Mode.XIMALAYA))
        assertEquals("image", castMediaKindForMode(Mode.FANQIE, FanqieCastMode.PAGE_IMAGE))
        assertEquals("audio", castMediaKindForMode(Mode.FANQIE, FanqieCastMode.TTS_AUDIO))
        assertEquals(10, Mode.entries.size)
    }

    @Test
    fun castingSuppressesAutoPipSoOtherAppsOpenCleanly() {
        assertTrue(shouldSuppressAutoPip(castActive = true))
        assertFalse(shouldSuppressAutoPip(castActive = false))
    }

    @Test
    fun autoForwardOnlyTriggersWhenSwitchingActiveAvSession() {
        val nextSess = PlaySession(sessionId = "sess-2", source = Mode.TVBOX, id = "m1", streamUrl = "http://127.0.0.1/s/2/stream.m3u8")
        val activeCast = CastStatus(active = true, device = sampleDevice, sessionId = "sess-1", mediaKind = "video")
        assertTrue(shouldAutoForwardSessionToCast(activeCast, nextSess))

        // Same session should NOT trigger redundant re-cast
        assertFalse(shouldAutoForwardSessionToCast(activeCast.copy(sessionId = "sess-2"), nextSess))
        // Inactive cast should NOT forward
        assertFalse(shouldAutoForwardSessionToCast(CastStatus(active = false), nextSess))
        // Still-image reader cast should NOT be clobbered
        assertFalse(shouldAutoForwardSessionToCast(activeCast.copy(mediaKind = "image"), nextSess))
    }

    @Test
    fun manualTvLocationNormalizationAndTtsBounds() {
        assertEquals("", normalizeManualTvLocation("   "))
        assertEquals("http://192.168.1.50:49152/desc.xml", normalizeManualTvLocation("192.168.1.50:49152/desc.xml"))
        assertEquals("https://192.168.1.50/desc.xml", normalizeManualTvLocation("  https://192.168.1.50/desc.xml "))

        val hugeChapter = List(200) { "这是第${it}段非常长的测试小说正文内容，用于验证语音合成文本截断保护机制不会溢出系统上限。" }
        val spoken = buildTtsSpeakText("第一章 测试章节", hugeChapter, maxChars = 1000)
        assertTrue(spoken.startsWith("第一章 测试章节。"))
        assertTrue(spoken.length <= 1000)
    }

    @Test
    fun transportStateLabelsCoverAllStates() {
        assertEquals("画面显示中", transportStateLabel("STOPPED", isImage = true))
        assertEquals("正在连接电视…", transportStateLabel("CONNECTING"))
        assertEquals("电视缓冲中…", transportStateLabel("TRANSITIONING"))
        assertEquals("电视播放中", transportStateLabel("PLAYING"))
        assertEquals("电视已暂停", transportStateLabel("PAUSED_PLAYBACK"))
        assertEquals("播放已结束", transportStateLabel("STOPPED"))
        assertEquals("连接异常", transportStateLabel("ERROR"))
    }

    @Test
    fun coreClientCastEndpointsAndConcurrentStress() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer tok-cast") {
                    return MockResponse().setResponseCode(401)
                }
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    request.method == "GET" && path == "/api/v1/cast/devices" ->
                        MockResponse().setBody("""{"devices":[{"id":"uuid:tv-1","name":"客厅电视","location":"http://192.168.1.50:49152/desc.xml","controlUrl":"http://192.168.1.50:49152/av","serviceType":"urn:schemas-upnp-org:service:AVTransport:1","host":"192.168.1.50","renderingControlUrl":"http://192.168.1.50:49152/rc"}]}""")
                    request.method == "POST" && path == "/api/v1/cast/probe" ->
                        MockResponse().setBody("""{"id":"uuid:tv-1","name":"客厅电视","controlUrl":"http://192.168.1.50:49152/av","host":"192.168.1.50"}""")
                    request.method == "POST" && path == "/api/v1/cast/asset" ->
                        MockResponse().setBody("""{"assetId":"asset-abc"}""")
                    request.method == "POST" && path == "/api/v1/cast/start" ->
                        MockResponse().setBody("""{"active":true,"device":{"id":"uuid:tv-1","name":"客厅电视","controlUrl":"http://192.168.1.50:49152/av","host":"192.168.1.50"},"sessionId":"sess-1","source":"bili","title":"三体","mediaKind":"video","transportState":"PLAYING","positionSec":60,"durationSec":2400,"canVolume":true}""")
                    request.method == "POST" && path == "/api/v1/cast/control" ->
                        MockResponse().setBody("""{"active":true,"transportState":"PAUSED_PLAYBACK","positionSec":120,"volume":70}""")
                    request.method == "GET" && path == "/api/v1/cast/status" ->
                        MockResponse().setBody("""{"active":true,"transportState":"PLAYING","positionSec":125}""")
                    request.method == "POST" && path == "/api/v1/cast/stop" ->
                        MockResponse().setBody("""{"active":false,"transportState":"STOPPED"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val client = CoreClient(CoreEndpoint(apiBaseUrl = server.url("/").toString().trimEnd('/'), token = "tok-cast"))

            val devs = client.castDevices("192.168.1.42")
            assertEquals(1, devs.size)
            assertEquals("客厅电视", devs.single().name)
            assertTrue(devs.single().renderingControlUrl.isNotEmpty())

            val probed = client.castProbe("http://192.168.1.50:49152/desc.xml")
            assertEquals("uuid:tv-1", probed.id)

            val asset = client.uploadCastAsset(byteArrayOf(1, 2, 3, 4), "audio/wav")
            assertEquals("asset-abc", asset.assetId)

            val started = client.castStart(CastStartRequest(device = sampleDevice, sessionId = "sess-1", source = Mode.BILI, localIp = "192.168.1.42"))
            assertTrue(started.active)
            assertEquals("PLAYING", started.transportState)

            // Concurrent control burst stress
            val controls = (1..20).map { i ->
                async {
                    when (i % 4) {
                        0 -> client.castControl(CastControlRequest(action = "pause"))
                        1 -> client.castControl(CastControlRequest(action = "seek", positionSec = i * 10))
                        2 -> client.castControl(CastControlRequest(action = "volume", volume = i * 4))
                        else -> client.castStatus()
                    }
                }
            }.awaitAll()
            assertEquals(20, controls.size)
            assertTrue(controls.all { it.active })

            val stopped = client.castStop()
            assertFalse(stopped.active)
            assertEquals("STOPPED", stopped.transportState)
        } finally {
            server.shutdown()
        }
    }
}
