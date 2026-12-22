package com.versa.mobile.ui

import com.versa.mobile.core.Mode

/** Top-level platform groups matching Versa's desktop organization for the 10 core platforms. */
enum class ModeGroup(
    val title: String,
    val modes: List<Mode>,
) {
    SHORT_VIDEO("短视频 · 短剧", listOf(Mode.DOUYIN, Mode.HONGGUO, Mode.TIKTOK)),
    VIDEO_VOD("影视 · 视频", listOf(Mode.TVBOX, Mode.BILI, Mode.YOUTUBE, Mode.RENREN)),
    LIVE_HUB("聚合直播", listOf(Mode.LIVE)),
    READ_LISTEN("阅读 · 听书", listOf(Mode.FANQIE, Mode.XIMALAYA));

    fun visibleModes(hidden: Set<Mode> = emptySet()): List<Mode> =
        if (hidden.isEmpty()) modes else modes.filter { it !in hidden }

    fun siblingOf(mode: Mode, hidden: Set<Mode> = emptySet()): Mode? =
        visibleModes(hidden).firstOrNull { it != mode }

    companion object {
        private val byMode: Map<Mode, ModeGroup> = buildMap {
            for (group in ModeGroup.entries) {
                for (mode in group.modes) put(mode, group)
            }
        }

        fun of(mode: Mode): ModeGroup = byMode.getValue(mode)

        fun visibleGroups(hidden: Set<Mode> = emptySet()): List<ModeGroup> =
            if (hidden.isEmpty()) entries else entries.filter { it.visibleModes(hidden).isNotEmpty() }

        fun visibleModes(hidden: Set<Mode> = emptySet()): List<Mode> =
            if (hidden.isEmpty()) Mode.entries else Mode.entries.filter { it !in hidden }
    }
}
