package com.versa.mobile.cast

import com.versa.mobile.core.CastDevice
import com.versa.mobile.core.CastStatus
import com.versa.mobile.core.Mode
import com.versa.mobile.core.PlaySession

/** How Fanqie Novel chapters are cast to a DLNA TV. */
enum class FanqieCastMode(val label: String, val subtitle: String) {
    PAGE_IMAGE("大字画面投屏", "高清护眼排版投到电视，100% 离线可用"),
    TTS_AUDIO("语音听书投屏", "系统语音合成后在电视端连续朗读"),
}

/** UI state for the Cast device picker, remote sheet, and active TV session. */
data class CastUiState(
    val status: CastStatus = CastStatus(),
    val devices: List<CastDevice> = emptyList(),
    val scanning: Boolean = false,
    val scanError: String = "",
    val busy: Boolean = false,
    val pickerOpen: Boolean = false,
    val remoteOpen: Boolean = false,
    val fanqieMode: FanqieCastMode = FanqieCastMode.PAGE_IMAGE,
    val fanqieCastingChapter: Boolean = false,
) {
    val active: Boolean get() = status.active
    val isPlaying: Boolean get() = status.transportState == "PLAYING" || status.transportState == "TRANSITIONING"
    val deviceName: String get() = status.device?.name.orEmpty().ifBlank { "智能电视" }
}

/**
 * Suppresses auto Picture-in-Picture when the user leaves Versa while actively
 * casting to a TV, so switching to WeChat/Browser/Games is completely unobstructed.
 */
internal fun shouldSuppressAutoPip(castActive: Boolean): Boolean = castActive

/**
 * Decides whether opening a new [PlaySession] should automatically push the new
 * stream to the already-connected TV (e.g. switching episode, quality, route,
 * live channel, or swiping to the next short video while casting).
 */
internal fun shouldAutoForwardSessionToCast(
    castStatus: CastStatus,
    newSession: PlaySession,
): Boolean {
    if (!castStatus.active || castStatus.device == null) return false
    if (castStatus.mediaKind == "image") return false
    if (castStatus.sessionId == newSession.sessionId) return false
    return true
}

/** Human-readable transport state label for the Cast Remote UI. */
internal fun transportStateLabel(state: String, isImage: Boolean = false): String = when {
    isImage -> "画面显示中"
    state == "CONNECTING" -> "正在连接电视…"
    state == "TRANSITIONING" -> "电视缓冲中…"
    state == "PLAYING" -> "电视播放中"
    state == "PAUSED_PLAYBACK" -> "电视已暂停"
    state == "STOPPED" || state == "NO_MEDIA_PRESENT" -> "播放已结束"
    state == "ERROR" -> "连接异常"
    else -> "已连接"
}

/** Normalizes a manually typed TV UPnP description URL (adds http:// if omitted). */
internal fun normalizeManualTvLocation(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        trimmed
    } else {
        "http://$trimmed"
    }
}

/** Builds clean TTS speech text bounded to [maxChars] so Android TextToSpeech never overflows. */
internal fun buildTtsSpeakText(
    chapterTitle: String,
    paragraphs: List<String>,
    maxChars: Int = 3500,
): String {
    val limit = maxChars.coerceAtLeast(100)
    val sb = StringBuilder()
    val cleanTitle = chapterTitle.trim()
    if (cleanTitle.isNotEmpty()) {
        sb.append(cleanTitle).append("。\n")
    }
    for (p in paragraphs) {
        val clean = p.trim()
        if (clean.isEmpty()) continue
        if (sb.length + clean.length + 2 > limit) {
            val remaining = limit - sb.length
            if (remaining > 20) {
                sb.append(clean.take(remaining))
            }
            break
        }
        sb.append(clean).append('\n')
    }
    return sb.toString().trim()
}

/** Determines the DLNA media kind for a given [Mode]. */
internal fun castMediaKindForMode(mode: Mode, fanqieMode: FanqieCastMode = FanqieCastMode.PAGE_IMAGE): String = when (mode) {
    Mode.XIMALAYA -> "audio"
    Mode.FANQIE -> if (fanqieMode == FanqieCastMode.TTS_AUDIO) "audio" else "image"
    else -> "video"
}
