package com.versa.mobile.player

import com.versa.mobile.core.DanmakuItem

enum class BulletKind { SCROLL, TOP, BOTTOM }

data class Bullet(
    val text: String,
    val color: Long,
    val kind: BulletKind,
    val lane: Int,
    val startMs: Long,
    val size: Int,
)

/** Pure-Kotlin lane-based danmaku scheduler for VOD and live streams. */
class DanmakuScheduler(
    laneCount: Int = 8,
    val scrollMs: Long = 7_500,
    val fixedMs: Long = 4_000,
    private val charFraction: Float = 0.028f,
) {
    private data class Entry(val timeMs: Long, val item: DanmakuItem)

    private var entries: List<Entry> = emptyList()
    private val seen = HashSet<Pair<Long, String>>()
    private var cursor = 0
    private var lastPosMs = Long.MIN_VALUE
    private val active = ArrayList<Bullet>()
    private var laneStart = LongArray(laneCount) { Long.MIN_VALUE }
    private var laneChars = IntArray(laneCount)
    private var fixedFreeAt = LongArray(laneCount) { Long.MIN_VALUE }

    var density: Float = 0.6f

    var laneCount: Int = laneCount
        set(value) {
            val v = value.coerceAtLeast(1)
            if (v == field) return
            field = v
            laneStart = LongArray(v) { Long.MIN_VALUE }
            laneChars = IntArray(v)
            fixedFreeAt = LongArray(v) { Long.MIN_VALUE }
            active.removeAll { it.lane >= v }
        }

    private val maxOnScreen: Int get() = (laneCount * 4 * density).toInt().coerceAtLeast(1)

    fun add(items: List<DanmakuItem>) {
        val fresh = items.map { Entry((it.timeSec * 1000).toLong(), it) }.filter { seen.add(it.timeMs to it.item.text) }
        if (fresh.isEmpty()) return
        entries = (entries + fresh).sortedBy { it.timeMs }
        if (lastPosMs != Long.MIN_VALUE) cursor = firstAtOrAfter(lastPosMs + 1)
    }

    fun pushLive(item: DanmakuItem, nowMs: Long) {
        entries = entries + Entry(nowMs, item)
    }

    fun clear() {
        entries = emptyList()
        seen.clear()
        reset(Long.MIN_VALUE)
    }

    fun tick(posMs: Long): List<Bullet> {
        if (lastPosMs == Long.MIN_VALUE || posMs < lastPosMs) reset(posMs)
        while (cursor < entries.size && entries[cursor].timeMs <= posMs) {
            val e = entries[cursor++]
            if (posMs - e.timeMs >= CATCH_UP_MS) continue
            place(e)
        }
        active.removeAll { posMs - it.startMs > if (it.kind == BulletKind.SCROLL) scrollMs else fixedMs }
        lastPosMs = posMs
        return active.toList()
    }

    private fun place(e: Entry) {
        if (active.size >= maxOnScreen) return
        val kind = kindOf(e.item.mode)
        val chars = e.item.text.length
        val lane = if (kind == BulletKind.SCROLL) {
            laneStart.indices.firstOrNull { scrollLaneFree(it, e.timeMs, chars) }?.also {
                laneStart[it] = e.timeMs
                laneChars[it] = chars
            }
        } else {
            val order = if (kind == BulletKind.BOTTOM) fixedFreeAt.indices.reversed() else fixedFreeAt.indices
            order.firstOrNull { fixedFreeAt[it] <= e.timeMs }?.also { fixedFreeAt[it] = e.timeMs + fixedMs }
        } ?: return
        active += Bullet(e.item.text, colorOf(e.item.color), kind, lane, e.timeMs, e.item.size)
    }

    private fun scrollLaneFree(lane: Int, atMs: Long, chars: Int): Boolean {
        val start = laneStart[lane]
        if (start == Long.MIN_VALUE) return true
        return atMs - start >= maxOf(laneHoldMs(laneChars[lane]), laneHoldMs(chars))
    }

    fun laneHoldMs(chars: Int): Long {
        val w = chars * charFraction
        return (scrollMs * w / (1f + w)).toLong() + 300
    }

    private fun reset(posMs: Long) {
        active.clear()
        laneStart.fill(Long.MIN_VALUE)
        fixedFreeAt.fill(Long.MIN_VALUE)
        cursor = if (posMs == Long.MIN_VALUE) 0 else firstAtOrAfter(posMs - CATCH_UP_MS + 1)
        lastPosMs = posMs
    }

    private fun firstAtOrAfter(ms: Long): Int {
        var lo = 0
        var hi = entries.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (entries[mid].timeMs < ms) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        const val CATCH_UP_MS = 1_000L

        fun kindOf(mode: String): BulletKind = when (mode.lowercase()) {
            "4", "bottom" -> BulletKind.BOTTOM
            "5", "top" -> BulletKind.TOP
            else -> BulletKind.SCROLL
        }

        fun colorOf(color: String): Long {
            val c = color.trim()
            val rgb = when {
                c.isEmpty() -> 0xFFFFFF
                c.startsWith("#") -> c.drop(1).toLongOrNull(16)
                c.all { it.isDigit() } -> c.toLongOrNull()
                else -> c.toLongOrNull(16)
            } ?: 0xFFFFFF
            return 0xFF000000 or (rgb and 0xFFFFFF)
        }
    }
}
