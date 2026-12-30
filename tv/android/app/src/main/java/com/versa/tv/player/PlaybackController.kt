package com.versa.tv.player

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.versa.tv.core.Aspect
import com.versa.tv.core.CoreClient
import com.versa.tv.core.CoreJson
import com.versa.tv.core.DanmakuItem
import com.versa.tv.core.DanmakuMode
import com.versa.tv.core.DanmakuPage
import com.versa.tv.core.MediaCard
import com.versa.tv.core.PlayRequest
import com.versa.tv.core.PlaySession
import com.versa.tv.core.ProgressReport
import com.versa.tv.core.StreamType
import com.versa.tv.core.SubtitleTrack
import com.versa.tv.core.TvSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Owns the single ExoPlayer. TV SoCs allow one or two hardware decoders, so [suspend] (Activity
 * onStop) releases the player and its MediaCodecs outright, and [resume] (onStart) rebuilds it at
 * the saved position without the user noticing.
 */
@OptIn(UnstableApi::class)
class PlaybackController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val client: () -> CoreClient?,
    private val settings: () -> TvSettings,
    /** Playback reached the end (or the outro to skip): the owner picks what plays next. */
    private val onEnded: () -> Unit,
) {
    var player: ExoPlayer? by mutableStateOf(null)
        private set
    var session: PlaySession? by mutableStateOf(null)
        private set
    var request: PlayRequest? by mutableStateOf(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var playWhenReady by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    /** True only when user/system explicitly paused playback (never during mid-stream buffering). */
    val isPaused: Boolean
        get() = session != null && !isPlaying && !buffering && !switching && !playWhenReady
    /** True between starting a video/episode switch and [open] receiving the resolved session (#265). */
    var switching by mutableStateOf(false)
        private set
    /** True once the active session has rendered its first video frame, or playback has advanced past it (#265). */
    var renderedFirstFrame by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set
    /** The rate the user picked; it lasts until the player closes. */
    var speed by mutableFloatStateOf(1f)
        private set
    /** A held 2× (long press, held →) plays over [speed] and hands back to it on release. */
    var boosted by mutableStateOf(false)
        private set
    internal val rate: Float get() = if (boosted) BOOST_SPEED else speed
    var videoAspect by mutableFloatStateOf(16f / 9f)
        private set
    var cues: CueTrack? by mutableStateOf(null)
        private set
    var subtitleId: String? by mutableStateOf(null)
        private set

    val danmaku = DanmakuScheduler()
    private var resumeAtMs = 0L
    private var resumePlaying = true
    private var firstFrameAnchorMs = 0L
    private var progressJob: Job? = null
    private var firstFrameJob: Job? = null
    private var subtitleJob: Job? = null
    private var liveSocket: WebSocket? = null
    private val loadedSegments = HashSet<Int>()
    private var endedFired = false

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            if (!switching) isPlaying = playing
        }
        override fun onPlayWhenReadyChanged(playWhenReadyNow: Boolean, reason: Int) {
            if (!switching) playWhenReady = playWhenReadyNow
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (switching) return
            buffering = state == Player.STATE_BUFFERING
            if (state == Player.STATE_ENDED) fireEnded()
        }
        override fun onRenderedFirstFrame() {
            onFirstFrameRendered()
        }
        override fun onPlayerError(e: PlaybackException) {
            if (!switching) error = "播放失败：${e.errorCodeName}"
        }
        override fun onVideoSizeChanged(size: VideoSize) {
            if (!switching && size.width > 0 && size.height > 0) {
                videoAspect = size.width * size.pixelWidthHeightRatio / size.height
            }
        }
    }

    /** The card the user opened; its author id and badge go into progress reports. */
    private var origin: MediaCard? = null

    /** Stops the current stream at once while the next video or episode is being resolved (#265). */
    fun prepareSwitch(targetCard: MediaCard? = null) {
        if (!switching) reportProgress()
        progressJob?.cancel()
        firstFrameJob?.cancel()
        firstFrameJob = null
        subtitleJob?.cancel()
        subtitleJob = null
        closeLive()
        danmaku.clear()
        loadedSegments.clear()
        switching = true
        renderedFirstFrame = false
        buffering = true
        error = null
        endedFired = false
        targetCard?.let { videoAspect = expectedAspectFor(it) }
        player?.let { p ->
            p.playWhenReady = false
            p.stop()
            p.clearMediaItems()
        }
        isPlaying = false
        playWhenReady = false
    }

    /** Ends a pending switch when resolving the next stream fails, keeping the error visible on stage. */
    fun failSwitch(message: String) {
        if (!switching) return
        switching = false
        buffering = false
        error = message
    }

    /** Surfaces a resolve error even if [prepareSwitch] was not called beforehand (e.g. initial play or route switch). */
    fun failResolve(message: String) {
        switching = false
        buffering = false
        isPlaying = false
        playWhenReady = false
        error = message
    }

    /** Starts [session]. [startAtSec] overrides the session's resume point (handoff, route/quality switch). */
    fun open(session: PlaySession, request: PlayRequest, startAtSec: Int? = null, origin: MediaCard? = null) {
        if (!switching) reportProgress()
        val source = runCatching { mediaSource(session) }.getOrElse { e ->
            failResolve(e.message ?: "无法创建播放源")
            return
        }
        applyOpenedState(session, request, startAtSec, origin)
        val p = player ?: build()
        prepare(p, session, source)
        loadOverlays(session)
        startProgressLoop()
        if (!renderedFirstFrame) startFirstFrameFallback(session.sessionId)
    }

    internal fun applyOpenedState(session: PlaySession, request: PlayRequest, startAtSec: Int? = null, origin: MediaCard? = null) {
        val previous = this.session
        val keepRendered = !switching &&
            renderedFirstFrame &&
            previous != null &&
            previous.source == session.source &&
            previous.id == session.id &&
            previous.currentEpisodeIndex == session.currentEpisodeIndex
        this.session = session
        this.request = request
        if (origin != null && origin.source == session.source && origin.id == session.id) this.origin = origin
        else if (this.origin?.id != session.id) this.origin = null
        switching = false
        renderedFirstFrame = keepRendered
        error = null
        endedFired = false
        videoAspect = session.aspectRatio.takeIf { it > 0f } ?: (16f / 9f)
        var start = if (session.isLive) 0 else (startAtSec ?: session.resumePositionSec)
        if (!session.isLive && settings().skipIntroOutro && session.skipIntroSec > 0 && start < session.skipIntroSec) start = session.skipIntroSec
        resumeAtMs = start * 1000L
        firstFrameAnchorMs = resumeAtMs
        resumePlaying = true
    }

    fun close() {
        if (!switching) reportProgress()
        progressJob?.cancel()
        firstFrameJob?.cancel()
        firstFrameJob = null
        subtitleJob?.cancel()
        subtitleJob = null
        closeLive()
        player?.release()
        player = null
        session = null
        request = null
        origin = null
        switching = false
        renderedFirstFrame = false
        firstFrameAnchorMs = 0L
        isPlaying = false
        playWhenReady = false
        buffering = false
        error = null
        cues = null
        subtitleId = null
        loadedSegments.clear()
        danmaku.clear()
        speed = 1f
        boosted = false
    }

    /** Activity onStop: free the decoders, remember where we were. */
    fun suspend() {
        val p = player ?: return
        if (!switching) {
            resumeAtMs = p.currentPosition
            resumePlaying = p.playWhenReady
            reportProgress()
        }
        progressJob?.cancel()
        firstFrameJob?.cancel()
        firstFrameJob = null
        subtitleJob?.cancel()
        subtitleJob = null
        closeLive()
        p.release()
        player = null
        isPlaying = false
        playWhenReady = false
        buffering = false
        renderedFirstFrame = false
    }

    /** Activity onStart: rebuild the player if a session was open. */
    fun resume() {
        val s = session ?: return
        if (player != null || switching || error != null || client() == null) return
        val source = runCatching { mediaSource(s) }.getOrElse { e ->
            error = e.message ?: "恢复播放失败"
            return
        }
        renderedFirstFrame = false
        firstFrameAnchorMs = resumeAtMs
        prepare(build(), s, source)
        if (s.danmaku.mode == DanmakuMode.LIVE && settings().danmakuEnabled) openLiveDanmaku(s)
        startProgressLoop()
        startFirstFrameFallback(s.sessionId)
    }

    internal fun onFirstFrameRendered() {
        if (switching || session == null) return
        renderedFirstFrame = true
        firstFrameJob?.cancel()
        firstFrameJob = null
    }

    internal fun checkFirstFrameFallback(isPlayingNow: Boolean, playbackState: Int, currentPositionMs: Long): Boolean {
        if (renderedFirstFrame || switching || session == null) return renderedFirstFrame
        if (!isPlayingNow || playbackState != Player.STATE_READY) return false
        if (currentPositionMs < firstFrameAnchorMs) firstFrameAnchorMs = currentPositionMs
        if (currentPositionMs - firstFrameAnchorMs >= FIRST_FRAME_FALLBACK_ADVANCE_MS) {
            onFirstFrameRendered()
            return true
        }
        return false
    }

    /** Reflects a like/collect/follow result in the open session. */
    fun updateActions(actions: com.versa.tv.core.PlayActions) {
        session = session?.copy(actions = actions)
    }

    fun togglePlayPause() { player?.let { it.playWhenReady = !it.playWhenReady } }
    fun playWhenReady(playing: Boolean) { player?.playWhenReady = playing }

    fun seekBy(seconds: Int) {
        if (session?.isLive != false) return
        val p = player ?: return
        val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val target = (p.currentPosition + seconds * 1000L).coerceIn(0, dur)
        if (target < dur - 500L) endedFired = false
        p.seekTo(target)
    }

    fun seekTo(positionMs: Long) {
        if (session?.isLive != false) return
        val duration = durationMs()
        if (duration > 0) {
            val target = positionMs.coerceIn(0, duration)
            if (target < duration - 500L) endedFired = false
            player?.seekTo(target)
        }
    }

    fun setDanmakuEnabled(enabled: Boolean) {
        val s = session ?: return
        if (!enabled) {
            closeLive()
            danmaku.clear()
            return
        }
        danmaku.density = settings().danmakuDensity
        if (!s.danmaku.supported) return
        when (s.danmaku.mode) {
            DanmakuMode.VOD -> loadSegmentFor(positionMs())
            DanmakuMode.LIVE -> if (liveSocket == null) openLiveDanmaku(s)
            DanmakuMode.NONE -> Unit
        }
    }

    fun setPlaybackSpeed(value: Float) {
        speed = value
        player?.setPlaybackSpeed(rate)
    }

    fun boost(on: Boolean) {
        boosted = on
        player?.setPlaybackSpeed(rate)
    }

    fun positionMs(): Long = player?.currentPosition ?: resumeAtMs
    fun durationMs(): Long = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: ((session?.durationSec ?: 0) * 1000L)

    fun selectSubtitle(track: SubtitleTrack?) {
        subtitleJob?.cancel()
        subtitleJob = null
        subtitleId = track?.id
        cues = null
        if (track == null) return
        val sid = session?.sessionId
        subtitleJob = scope.launch {
            val text = runCatching { client()?.subtitleText(track.url) }.getOrNull() ?: return@launch
            val parsed = withContext(Dispatchers.Default) { CueTrack(SubtitleParser.parse(text), track.bilingual) }
            if (session?.sessionId == sid && subtitleId == track.id) cues = parsed
        }
    }

    private fun build(): ExoPlayer {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        val load = DefaultLoadControl.Builder()
            // Small buffers: 1.5–2 GB boxes share memory with the Go core and the poster wall.
            .setBufferDurationsMs(12_000, 30_000, 1_500, 2_500)
            .build()
        return ExoPlayer.Builder(context, renderers)
            .setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
            .also {
                it.addListener(listener)
                it.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                player = it
            }
    }

    private fun prepare(p: ExoPlayer, s: PlaySession, source: MediaSource) {
        if (s.isLive) p.setMediaSource(source) else p.setMediaSource(source, resumeAtMs)
        p.setPlaybackSpeed(rate)
        playWhenReady = resumePlaying
        p.playWhenReady = resumePlaying
        p.prepare()
    }

    private fun mediaSource(s: PlaySession): MediaSource {
        // Streams come from the core's loopback media server: its client skips the system proxy.
        val core = checkNotNull(client()) { "core stopped" }
        val http = OkHttpDataSource.Factory(core.http).setDefaultRequestProperties(s.headers)
        val item = MediaItem.Builder().setUri(s.streamUrl).apply {
            when (s.streamKind) {
                StreamType.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                StreamType.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                StreamType.PROGRESSIVE -> Unit
            }
            if (s.isLive) setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(4_000).build())
        }.build()
        val video = when (s.streamKind) {
            StreamType.HLS -> HlsMediaSource.Factory(http).setAllowChunklessPreparation(true).createMediaSource(item)
            StreamType.DASH -> DashMediaSource.Factory(http).createMediaSource(item)
            StreamType.PROGRESSIVE -> ProgressiveMediaSource.Factory(http).createMediaSource(item)
        }
        if (s.audioUrl.isEmpty()) return video
        val audio = ProgressiveMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(s.audioUrl))
        return MergingMediaSource(true, video, audio)
    }

    private fun loadOverlays(s: PlaySession) {
        danmaku.clear()
        loadedSegments.clear()
        closeLive()
        val prefs = settings()
        danmaku.density = prefs.danmakuDensity
        if (s.danmaku.supported && prefs.danmakuEnabled) {
            when (s.danmaku.mode) {
                DanmakuMode.VOD -> loadSegmentFor(resumeAtMs)
                DanmakuMode.LIVE -> openLiveDanmaku(s)
                DanmakuMode.NONE -> Unit
            }
        }
        val track = if (prefs.subtitlesEnabled) {
            s.subtitles.firstOrNull { it.bilingual == prefs.subtitlesBilingual } ?: s.subtitles.firstOrNull()
        } else {
            null
        }
        selectSubtitle(track)
    }

    /** VOD danmaku come in 6-minute segments (`seg` = position / 360 s). */
    private fun loadSegmentFor(positionMs: Long) {
        val s = session ?: return
        if (!settings().danmakuEnabled || s.danmaku.endpoint.isEmpty()) return
        val seg = (positionMs / SEGMENT_MS).toInt()
        for (i in seg..seg + 1) {
            if (!loadedSegments.add(i)) continue
            scope.launch {
                val items = runCatching { client()?.danmaku(s.danmaku.endpoint, i) }.getOrNull() ?: run {
                    if (session?.sessionId == s.sessionId) loadedSegments.remove(i)
                    return@launch
                }
                if (session?.sessionId == s.sessionId) danmaku.add(items)
            }
        }
    }

    private fun openLiveDanmaku(s: PlaySession) {
        val c = client() ?: return
        if (s.danmaku.wsEndpoint.isEmpty() || !settings().danmakuEnabled) return
        closeLive()
        liveSocket = runCatching {
            c.danmakuSocket(s.danmaku.wsEndpoint, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val items = parseLiveFrame(text)
                    if (items.isEmpty()) return
                    scope.launch(Dispatchers.Main) {
                        if (webSocket !== liveSocket || session?.sessionId != s.sessionId || !settings().danmakuEnabled) return@launch
                        val now = SystemClock.uptimeMillis()
                        items.forEach { danmaku.pushLive(it, now) }
                    }
                }
            })
        }.getOrNull()
    }

    private fun closeLive() {
        liveSocket?.cancel()
        liveSocket = null
    }

    private fun startFirstFrameFallback(sessionId: String) {
        firstFrameJob?.cancel()
        firstFrameJob = scope.launch {
            while (isActive && !renderedFirstFrame && session?.sessionId == sessionId) {
                delay(FIRST_FRAME_POLL_MS)
                val p = player ?: continue
                if (session?.sessionId != sessionId) break
                if (checkFirstFrameFallback(p.isPlaying, p.playbackState, p.currentPosition)) break
            }
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            var ticks = 0
            while (isActive) {
                delay(1_000)
                val p = player ?: continue
                val s = session ?: continue
                if (s.danmaku.mode == DanmakuMode.VOD && s.danmaku.supported && settings().danmakuEnabled) {
                    loadSegmentFor(p.currentPosition)
                }
                // Skip the outro: treat reaching it like the end (only when actively playing & outro < duration).
                val dur = durationMs()
                val outroMs = s.skipOutroSec * 1000L
                if (!s.isLive && p.isPlaying && settings().skipIntroOutro && outroMs > 0 && dur > outroMs &&
                    p.currentPosition >= dur - outroMs
                ) fireEnded()
                if (++ticks % 15 == 0 && p.isPlaying) reportProgress()
            }
        }
    }

    private fun fireEnded() {
        if (endedFired) return
        endedFired = true
        reportProgress(finished = true)
        onEnded()
    }

    private fun reportProgress(finished: Boolean = false) {
        val s = session ?: return
        val r = request ?: return
        if (s.isLive) return
        val c = client() ?: return
        val pos = (positionMs() / 1000).toInt()
        val dur = (durationMs() / 1000).toInt()
        val base = origin ?: MediaCard(source = s.source, id = s.id)
        val card = base.copy(
            title = s.title.ifEmpty { base.title },
            subtitle = s.subtitle.ifEmpty { base.subtitle },
            author = s.author.ifEmpty { base.author },
            cover = s.cover.ifEmpty { base.cover },
            isLive = s.isLive,
            isVertical = s.isVertical || base.isVertical,
            durationSec = dur,
            progressSec = pos,
            episode = if (s.episodes.isNotEmpty()) s.currentEpisodeIndex + 1 else base.episode,
            totalEpisodes = s.episodes.size.takeIf { it > 0 } ?: base.totalEpisodes,
        )
        val report = ProgressReport(
            sessionId = s.sessionId,
            source = s.source,
            id = s.id,
            episodeIndex = r.episodeIndex.takeIf { s.episodes.isEmpty() } ?: s.currentEpisodeIndex,
            ref = s.episodes.firstOrNull { it.index == s.currentEpisodeIndex }?.ref ?: 0,
            positionSec = pos,
            durationSec = dur,
            finished = finished,
            card = card,
        )
        scope.launch {
            runCatching { c.reportProgress(report) }.onFailure { Log.w("Playback", "progress report failed: ${it.message}") }
        }
    }

    companion object {
        const val SEGMENT_MS = 360_000L
        const val BOOST_SPEED = 2f
        const val FIRST_FRAME_POLL_MS = 100L
        const val FIRST_FRAME_FALLBACK_ADVANCE_MS = 150L

        /** The rates the speed pickers offer. */
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

        /** Best-guess stage aspect while a card is resolving, before the stream reports its dimensions. */
        internal fun expectedAspectFor(card: MediaCard): Float =
            if (card.isVertical && card.aspect == Aspect.LANDSCAPE) Aspect.VERTICAL.ratio else card.aspect.ratio

        /** A live frame is one danmaku object or a `{items:[...]}` batch. */
        fun parseLiveFrame(text: String): List<DanmakuItem> =
            runCatching { listOf(CoreJson.decodeFromString(DanmakuItem.serializer(), text)) }.getOrNull()
                ?: runCatching { CoreJson.decodeFromString(DanmakuPage.serializer(), text).items }.getOrDefault(emptyList())
    }
}
