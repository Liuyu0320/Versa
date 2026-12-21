package com.versa.mobile.player

import android.content.ContextWrapper
import androidx.compose.ui.unit.dp
import com.versa.mobile.core.DanmakuItem
import com.versa.mobile.core.TvSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobilePlaybackTest {
    @Test
    fun portraitShortDramaFillsTallPhoneEdgeToEdge() {
        val vertical = 9f / 16f
        assertEquals(VideoScale.ZOOM, touchShortVideoScale(390.dp, 844.dp, vertical))
        assertEquals(VideoScale.ZOOM, touchShortVideoScale(412.dp, 915.dp, vertical))
        assertEquals(VideoScale.FIT, touchShortVideoScale(412.dp, 915.dp, 16f / 9f))
        assertEquals(VideoScale.FIT, touchShortVideoScale(412.dp, 915.dp, 1f))
        assertEquals(VideoScale.FIT, touchShortVideoScale(915.dp, 412.dp, vertical))
    }

    @Test
    fun gestureSeekBrightnessAndSwipeMath() {
        assertEquals(1, swipeStep(-80f, 44f))
        assertEquals(-1, swipeStep(80f, 44f))
        assertNull(swipeStep(20f, 44f))

        assertEquals(45, gestureHorizontalSeekDeltaSec(500f, 1000f))
        assertEquals(-45, gestureHorizontalSeekDeltaSec(-500f, 1000f))
        assertEquals(0, gestureHorizontalSeekDeltaSec(100f, 0f))

        assertEquals(0.02f, clampedBrightness(0.1f, -0.5f), 1e-4f)
        assertEquals(1.0f, clampedBrightness(0.8f, 0.5f), 1e-4f)

        assertEquals(30_000L, seekBarPosition(516f, 1_032f, 16f, 60_000L))
        assertEquals(0L, seekBarPosition(10f, 1_032f, 16f, 60_000L))
        assertEquals(60_000L, seekBarPosition(1_020f, 1_032f, 16f, 60_000L))
    }

    @Test
    fun touchLockTransitions() {
        assertEquals(TouchLock.LOCKED_ICON, TouchLock.OPEN.iconTapped())
        assertEquals(TouchLock.LOCKED, TouchLock.LOCKED_ICON.iconTimedOut())
        assertEquals(TouchLock.LOCKED_ICON, TouchLock.LOCKED.screenTapped())
        assertEquals(TouchLock.OPEN, TouchLock.LOCKED_ICON.iconTapped())
    }

    @Test
    fun danmakuAndSubtitlesParseAndSchedule() {
        val scheduler = DanmakuScheduler(laneCount = 4)
        scheduler.add(listOf(DanmakuItem(timeSec = 1.0, text = "弹幕测试", color = "#FF0000", mode = "1")))
        val active = scheduler.tick(1_200L)
        assertEquals(1, active.size)
        assertEquals("弹幕测试", active.single().text)

        val cues = SubtitleParser.parse(
            """
            WEBVTT

            00:00:01.000 --> 00:00:04.500
            Hello world
            你好世界
            """.trimIndent(),
        )
        val track = CueTrack(cues, bilingual = true)
        assertEquals(listOf("Hello world", "你好世界"), track.linesAt(2_000L, showBoth = true))
        assertEquals(listOf("Hello world"), track.linesAt(2_000L, showBoth = false))
    }

    @Test
    fun boostReturnsToPickedSpeedOnRelease() {
        val pb = PlaybackController(ContextWrapper(null), CoroutineScope(Dispatchers.Unconfined), { null }, { TvSettings() }, {})
        pb.setPlaybackSpeed(1.5f)
        pb.boost(true)
        assertEquals(2f, pb.rate)
        pb.boost(false)
        assertEquals(1.5f, pb.rate)
        pb.close()
        assertEquals(1f, pb.rate)
        assertTrue(pb.sleepRemainingSec == 0)
    }
}
