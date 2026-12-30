package com.versa.tv.ui

import androidx.compose.runtime.Immutable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Immutable
data class ScreensaverDateSnapshot(
    val timeText: String,
    val dateText: String,
    val weekdayText: String,
    val lunarText: String,
    val festivalText: String,
)

/**
 * Pure-Kotlin Chinese Lunar calendar + 24 Solar Terms + Traditional/Public Festivals calculator (1900–2100).
 * Zero external dependencies, compatible with Android 5.1 (API 22+).
 */
object ChineseCalendar {
    // Bit-encoded lunar year data for 1900..2100 (standard astronomical table):
    // bit 0..3: leap month (0 = none), bit 4..15: 12 months (1 = 30 days, 0 = 29 days), bit 16: leap month days (1 = 30, 0 = 29).
    private val LUNAR_INFO = intArrayOf(
        0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0, 0x09ad0, 0x055d2,
        0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540, 0x0d6a0, 0x0ada2, 0x095b0, 0x14977,
        0x04970, 0x0a4b0, 0x0b4b5, 0x06a50, 0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970,
        0x06566, 0x0d4a0, 0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
        0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2, 0x0a950, 0x0b557,
        0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573, 0x052b0, 0x0a9a8, 0x0e950, 0x06aa0,
        0x0aea6, 0x0ab50, 0x04b60, 0x0aae4, 0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0,
        0x096d0, 0x04dd5, 0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
        0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46, 0x0ab60, 0x09570,
        0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58, 0x055c0, 0x0ab60, 0x096d5, 0x092e0,
        0x0c960, 0x0d954, 0x0d4a0, 0x0da50, 0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5,
        0x0a950, 0x0b4a0, 0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
        0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260, 0x0ea65, 0x0d530,
        0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0, 0x1d0b6, 0x0d250, 0x0d520, 0x0dd45,
        0x0b5a0, 0x056d0, 0x055b2, 0x049b0, 0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0,
        0x14b63, 0x09370, 0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0,
        0x0a2e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0, 0x0a6d0, 0x055d4,
        0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50, 0x055a0, 0x0aba4, 0x0a5b0, 0x052b0,
        0x0b273, 0x06930, 0x07337, 0x06aa0, 0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160,
        0x0e968, 0x0d520, 0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252,
        0x0d520,
    )

    private val LUNAR_MONTHS = arrayOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊")
    private val LUNAR_DAYS = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
    )

    private val SOLAR_TERMS = arrayOf(
        "小寒", "大寒", "立春", "雨水", "惊蛰", "春分",
        "清明", "谷雨", "立夏", "小满", "芒种", "夏至",
        "小暑", "大暑", "立秋", "处暑", "白露", "秋分",
        "寒露", "霜降", "立冬", "小雪", "大雪", "冬至",
    )

    // 21st-century (2000–2099) solar term C constants for ShouXing formula: int(Y*D + C) - L
    private val TERM_C_21 = doubleArrayOf(
        5.4055, 20.12, 3.87, 18.73, 5.63, 20.646,
        4.81, 20.1, 5.52, 21.04, 5.678, 21.37,
        7.108, 22.83, 7.5, 23.13, 7.646, 23.042,
        8.318, 23.438, 7.438, 22.36, 7.18, 21.94,
    )

    private val SOLAR_FESTIVALS = mapOf(
        101 to "元旦",
        214 to "情人节",
        308 to "妇女节",
        312 to "植树节",
        501 to "劳动节",
        504 to "青年节",
        601 to "儿童节",
        701 to "建党节",
        801 to "建军节",
        910 to "教师节",
        1001 to "国庆节",
        1224 to "平安夜",
        1225 to "圣诞节",
    )

    private val LUNAR_FESTIVALS = mapOf(
        101 to "春节",
        115 to "元宵节",
        202 to "龙抬头",
        505 to "端午节",
        707 to "七夕",
        715 to "中元节",
        815 to "中秋节",
        909 to "重阳节",
        1208 to "腊八节",
        1223 to "小年",
    )

    private fun leapMonth(y: Int): Int = LUNAR_INFO[y - 1900] and 0xf
    private fun leapDays(y: Int): Int = if (leapMonth(y) != 0) if ((LUNAR_INFO[y - 1900] and 0x10000) != 0) 30 else 29 else 0
    private fun monthDays(y: Int, m: Int): Int = if ((LUNAR_INFO[y - 1900] and (0x10000 shr m)) != 0) 30 else 29
    private fun yearDays(y: Int): Int {
        var sum = 348
        var i = 0x8000
        while (i > 0x8) {
            if ((LUNAR_INFO[y - 1900] and i) != 0) sum += 1
            i = i shr 1
        }
        return sum + leapDays(y)
    }

    private data class LunarDate(val year: Int, val month: Int, val day: Int, val isLeap: Boolean, val monthLen: Int)

    private fun toLunar(year: Int, month: Int, day: Int): LunarDate? {
        if (year !in 1900..2100) return null
        val base = Calendar.getInstance().apply {
            clear()
            set(1900, Calendar.JANUARY, 31)
        }
        val target = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
        }
        var offset = ((target.timeInMillis - base.timeInMillis) / 86_400_000L).toInt()
        if (offset < 0) return null

        var lYear = 1900
        while (lYear < 2100 && offset > 0) {
            val d = yearDays(lYear)
            if (offset < d) break
            offset -= d
            lYear++
        }
        val leap = leapMonth(lYear)
        var isLeap = false
        var lMonth = 1
        var mLen = 30
        while (lMonth <= 12 && offset >= 0) {
            mLen = if (leap > 0 && lMonth == leap + 1 && !isLeap) {
                lMonth--
                isLeap = true
                leapDays(lYear)
            } else {
                monthDays(lYear, lMonth)
            }
            if (offset < mLen) break
            offset -= mLen
            if (isLeap && lMonth == leap) isLeap = false
            lMonth++
        }
        return LunarDate(lYear, lMonth.coerceIn(1, 12), (offset + 1).coerceIn(1, 30), isLeap, mLen)
    }

    private fun solarTermOf(year: Int, month: Int, day: Int): String {
        if (year !in 2000..2099) return ""
        val y = year % 100
        val idx1 = (month - 1) * 2
        val idx2 = idx1 + 1
        fun termDay(idx: Int): Int {
            val leapAdj = if (idx < 2) (y - 1) / 4 else y / 4
            return (y * 0.2422 + TERM_C_21[idx]).toInt() - leapAdj
        }
        return when (day) {
            termDay(idx1) -> SOLAR_TERMS[idx1]
            termDay(idx2) -> SOLAR_TERMS[idx2]
            else -> ""
        }
    }

    fun snapshot(now: Date = Date()): ScreensaverDateSnapshot {
        val cal = Calendar.getInstance().apply { time = now }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val weekNames = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
        val weekday = weekNames[(cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]
        val dateText = "${month}月${day}日"

        val lunar = toLunar(year, month, day)
        val lunarText = if (lunar != null) {
            val prefix = if (lunar.isLeap) "闰" else ""
            "农历$prefix${LUNAR_MONTHS[lunar.month - 1]}月${LUNAR_DAYS[lunar.day - 1]}"
        } else ""

        val tags = mutableListOf<String>()
        if (lunar != null && !lunar.isLeap) {
            if (lunar.month == 12 && lunar.day == lunar.monthLen) {
                tags += "除夕"
            } else {
                LUNAR_FESTIVALS[lunar.month * 100 + lunar.day]?.let { tags += it }
            }
        }
        val term = solarTermOf(year, month, day)
        if (term.isNotEmpty() && term !in tags) tags += term
        SOLAR_FESTIVALS[month * 100 + day]?.let { if (it !in tags) tags += it }

        return ScreensaverDateSnapshot(
            timeText = timeFmt.format(now),
            dateText = dateText,
            weekdayText = weekday,
            lunarText = lunarText,
            festivalText = tags.joinToString(" · "),
        )
    }
}
