package com.versa.tv.ui

import com.versa.tv.core.Mode
import com.versa.tv.core.ModeInfo
import com.versa.tv.core.TvSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies #414 categorized settings, platform visibility toggling, and per-platform filtering. */
class SettingsPaneTest {
    @Test
    fun settingsCategoriesCoverAllSixSections() {
        assertEquals(
            listOf("外观", "播放", "字幕", "片源", "平台", "系统"),
            SettingsCategory.entries.map { it.title },
        )
        // Verify HSV <-> Hex custom color picker math round-trips cleanly.
        assertEquals("#FF0000", hsvToHex(0f, 1f, 1f))
        assertEquals("#00FF00", hsvToHex(120f, 1f, 1f))
        assertEquals("#0000FF", hsvToHex(240f, 1f, 1f))
        val (h, s, v) = hexToHsv("#38BDF8")
        assertEquals("#38BDF8", hsvToHex(h, s, v))

        // Verify 5 light themes + sunrise-sunset auto day/night switching.
        assertEquals(5, com.versa.tv.ui.theme.CinemaDisplayProfile.lightThemes.size)
        assertTrue(com.versa.tv.ui.theme.isDaytimeHour(12, 0))
        assertFalse(com.versa.tv.ui.theme.isDaytimeHour(22, 0))
        val dayPrefs = com.versa.tv.ui.theme.TvDisplayPrefs(autoDayNight = true, isDaytimeNow = true)
        val nightPrefs = com.versa.tv.ui.theme.TvDisplayPrefs(autoDayNight = true, isDaytimeNow = false)
        assertTrue(dayPrefs.isLight)
        assertFalse(nightPrefs.isLight)

        // Verify multi-dimensional alternate source quality scoring ranks fast 4K complete sources highest.
        val fast4k = scoreAlternateSource(
            queryTitle = "沙丘",
            hitCard = com.versa.tv.core.MediaCard(Mode.TVBOX, "a", title = "沙丘", badge = "4K 蓝光"),
            det = com.versa.tv.core.Detail(
                routes = listOf(
                    com.versa.tv.core.Route("r0", "4K极速", listOf(com.versa.tv.core.Episode(0, "0", "正片"))),
                    com.versa.tv.core.Route("r1", "蓝光备用", listOf(com.versa.tv.core.Episode(0, "0", "正片"))),
                ),
            ),
            latencyMs = 350L,
            primaryEpisodes = 1,
        )
        val slowCam = scoreAlternateSource(
            queryTitle = "沙丘",
            hitCard = com.versa.tv.core.MediaCard(Mode.TVBOX, "b", title = "沙丘抢先版", badge = "TC抢先"),
            det = com.versa.tv.core.Detail(
                routes = listOf(com.versa.tv.core.Route("r0", "TC线路", listOf(com.versa.tv.core.Episode(0, "0", "抢先")))),
            ),
            latencyMs = 4500L,
            primaryEpisodes = 1,
        )
        assertTrue("4K fast source (${fast4k.first}) should outrank slow TC (${slowCam.first})", fast4k.first > slowCam.first)

        // Verify screensaver defaults (15s slideshow, FILL video scale, 30min idle, 5 images + 6 videos).
        val ssDefaults = ScreensaverPrefs()
        assertEquals(15, ssDefaults.slideshowIntervalSec)
        assertEquals(ScreensaverVideoScale.FILL, ssDefaults.videoScale)
        assertEquals(30, ssDefaults.idleTimeoutMin)
        assertEquals(5, BUILTIN_SCREENSAVER_ASSETS.count { !it.isVideo })
        assertEquals(6, BUILTIN_SCREENSAVER_ASSETS.count { it.isVideo })
        assertTrue(BUILTIN_SCREENSAVER_ASSETS.filter { it.isVideo }.all { it.hdSizeBytes in 1 until it.sizeBytes })

        // Verify global search ranking: current platform first, then highest content relevance to query.
        val ranked = rankSearchSections(
            query = "沙丘",
            currentMode = Mode.BILI,
            sections = listOf(
                com.versa.tv.core.SearchSection(
                    source = Mode.DOUYIN,
                    label = "抖音",
                    items = listOf(com.versa.tv.core.MediaCard(Mode.DOUYIN, "d1", title = "日常随拍")),
                ),
                com.versa.tv.core.SearchSection(
                    source = Mode.TVBOX,
                    label = "影视",
                    items = listOf(
                        com.versa.tv.core.MediaCard(Mode.TVBOX, "t1", title = "沙丘"),
                        com.versa.tv.core.MediaCard(Mode.TVBOX, "t2", title = "沙丘：第二部"),
                    ),
                ),
                com.versa.tv.core.SearchSection(
                    source = Mode.BILI,
                    label = "Bilibili",
                    items = listOf(com.versa.tv.core.MediaCard(Mode.BILI, "b1", title = "沙丘解说")),
                ),
            ),
        )
        assertEquals(listOf(Mode.BILI, Mode.TVBOX, Mode.DOUYIN), ranked.map { it.source })
    }

    @Test
    fun displayPrefsProfilesAndOverscanPresetsRoundTrip() {
        for (p in com.versa.tv.ui.theme.CinemaDisplayProfile.entries) {
            assertEquals(p, com.versa.tv.ui.theme.CinemaDisplayProfile.fromName(p.name))
        }
        assertEquals(com.versa.tv.ui.theme.CinemaDisplayProfile.CINEMA_GLOW, com.versa.tv.ui.theme.CinemaDisplayProfile.fromName("unknown"))
        for (o in com.versa.tv.ui.theme.OverscanPreset.entries) {
            assertEquals(o, com.versa.tv.ui.theme.OverscanPreset.fromName(o.name))
        }
        assertEquals(com.versa.tv.ui.theme.OverscanPreset.STANDARD, com.versa.tv.ui.theme.OverscanPreset.fromName(null))
        assertNull("search defaults to cross-platform global scope", SearchUi().scopeMode)
    }

    @Test
    fun hidingPlatformsFiltersPlatformSpecificSettingsAndAccountRows() {
        // All enabled: short-video settings, TikTok region, and all 9 non-TVBox accounts show.
        val allVisible = platformSettingsVisibility(emptySet())
        assertTrue(allVisible.showShortVideoQuality)
        assertTrue(allVisible.showShortVideoSkipLive)
        assertTrue(allVisible.showTikTokRegion)
        assertEquals("抖音 / TikTok", shortVideoSettingsHeader(emptySet()))
        assertEquals(Mode.entries.filter { it != Mode.TVBOX }, allVisible.accountModes)

        // Hide TikTok only: Douyin settings stay, TikTok region & TikTok account disappear.
        val noTikTok = setOf(Mode.TIKTOK)
        val visNoTikTok = platformSettingsVisibility(noTikTok)
        assertTrue(visNoTikTok.showShortVideoQuality)
        assertTrue(visNoTikTok.showShortVideoSkipLive)
        assertFalse(visNoTikTok.showTikTokRegion)
        assertEquals("抖音", shortVideoSettingsHeader(noTikTok))
        assertFalse(Mode.TIKTOK in visNoTikTok.accountModes)
        assertTrue(Mode.DOUYIN in visNoTikTok.accountModes)

        // Hide Douyin only: TikTok settings & region stay, Douyin account disappears.
        val noDouyin = setOf(Mode.DOUYIN)
        val visNoDouyin = platformSettingsVisibility(noDouyin)
        assertTrue(visNoDouyin.showShortVideoQuality)
        assertTrue(visNoDouyin.showShortVideoSkipLive)
        assertTrue(visNoDouyin.showTikTokRegion)
        assertEquals("TikTok", shortVideoSettingsHeader(noDouyin))
        assertFalse(Mode.DOUYIN in visNoDouyin.accountModes)
        assertTrue(Mode.TIKTOK in visNoDouyin.accountModes)

        // Hide both Douyin and TikTok: all short-video settings disappear.
        val noShortVideo = setOf(Mode.DOUYIN, Mode.TIKTOK)
        val visNoShort = platformSettingsVisibility(noShortVideo)
        assertFalse(visNoShort.showShortVideoQuality)
        assertFalse(visNoShort.showShortVideoSkipLive)
        assertFalse(visNoShort.showTikTokRegion)
        assertFalse(Mode.DOUYIN in visNoShort.accountModes)
        assertFalse(Mode.TIKTOK in visNoShort.accountModes)

        // Hide every account-backed platform (leaving only TVBox): account list is empty.
        val onlyTvBoxHidden = Mode.entries.filter { it != Mode.TVBOX }.toSet()
        assertTrue(platformSettingsVisibility(onlyTvBoxHidden).accountModes.isEmpty())
    }

    @Test
    fun toggleModeVisibilityBlocksLastVisibleModeAndFallsBackActiveAndDefaultMode() {
        val base = TvSettings(defaultMode = Mode.DOUYIN)

        // Hiding the currently active & default mode moves both to the first visible mode.
        val hidActive = toggleModeVisibility(base, activeMode = Mode.DOUYIN, target = Mode.DOUYIN)
        assertFalse(hidActive.blockedLastVisible)
        assertEquals(listOf(Mode.DOUYIN), hidActive.settings.hiddenModes)
        assertEquals(Mode.TVBOX, hidActive.settings.defaultMode)
        assertEquals(Mode.TVBOX, hidActive.fallbackActiveMode)

        // Hiding an inactive non-default mode leaves activeMode and defaultMode untouched.
        val hidOther = toggleModeVisibility(hidActive.settings, activeMode = Mode.TVBOX, target = Mode.TIKTOK)
        assertFalse(hidOther.blockedLastVisible)
        assertEquals(listOf(Mode.DOUYIN, Mode.TIKTOK), hidOther.settings.hiddenModes)
        assertEquals(Mode.TVBOX, hidOther.settings.defaultMode)
        assertNull(hidOther.fallbackActiveMode)

        // Re-enabling a hidden mode removes it from hiddenModes.
        val reenabled = toggleModeVisibility(hidOther.settings, activeMode = Mode.TVBOX, target = Mode.DOUYIN)
        assertFalse(reenabled.blockedLastVisible)
        assertEquals(listOf(Mode.TIKTOK), reenabled.settings.hiddenModes)
        assertNull(reenabled.fallbackActiveMode)

        // Attempting to hide the last remaining enabled platform is blocked.
        val nineHidden = Mode.entries.filter { it != Mode.BILI }
        val almostAllHidden = TvSettings(defaultMode = Mode.BILI, hiddenModes = nineHidden)
        val blocked = toggleModeVisibility(almostAllHidden, activeMode = Mode.BILI, target = Mode.BILI)
        assertTrue(blocked.blockedLastVisible)
        assertEquals(almostAllHidden, blocked.settings)
        assertNull(blocked.fallbackActiveMode)
    }

    @Test
    fun nextDefaultModeAndStartupModeSkipHiddenPlatforms() {
        val hidden = setOf(Mode.TVBOX, Mode.HONGGUO, Mode.RENREN, Mode.YOUTUBE, Mode.DOUYIN, Mode.TIKTOK, Mode.LIVE, Mode.FANQIE)
        // Only BILI and XIMALAYA are visible.
        assertEquals(Mode.XIMALAYA, nextDefaultMode(Mode.BILI, hidden))
        assertEquals(Mode.BILI, nextDefaultMode(Mode.XIMALAYA, hidden))
        assertEquals(Mode.BILI, nextDefaultMode(Mode.TVBOX, hidden))

        val allInfos = Mode.entries.map { ModeInfo(it) }
        assertEquals(Mode.BILI, startupMode(lastModeId = "tvbox", defaultMode = Mode.DOUYIN, modes = allInfos, hiddenModes = hidden))
        assertEquals(Mode.XIMALAYA, startupMode(lastModeId = "ximalaya", defaultMode = Mode.BILI, modes = allInfos, hiddenModes = hidden))
        assertEquals(Mode.XIMALAYA, startupMode(lastModeId = "tiktok", defaultMode = Mode.XIMALAYA, modes = allInfos, hiddenModes = hidden))
    }
}
