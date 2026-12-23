package com.versa.mobile.ui

import androidx.compose.ui.unit.dp
import com.versa.mobile.core.Aspect
import com.versa.mobile.core.MediaCard
import com.versa.mobile.core.Mode
import com.versa.mobile.core.ModeInfo
import com.versa.mobile.core.TvSettings
import com.versa.mobile.core.WebLoginSite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileNavigationAndBrowseTest {
    @Test
    fun phoneGridColumnsAdaptToPhoneAndTabletWidths() {
        assertEquals(2, phoneGridColumns(390.dp, Aspect.LANDSCAPE))
        assertEquals(3, phoneGridColumns(390.dp, Aspect.POSTER))
        assertEquals(3, phoneGridColumns(390.dp, Aspect.VERTICAL))
        assertEquals(3, phoneGridColumns(600.dp, Aspect.LANDSCAPE))
        assertEquals(4, phoneGridColumns(600.dp, Aspect.POSTER))
        assertEquals(4, phoneGridColumns(840.dp, Aspect.LANDSCAPE))
        assertEquals(6, phoneGridColumns(840.dp, Aspect.POSTER))
    }

    @Test
    fun nearGridEndTriggersPaginationOnlyNearBottom() {
        assertFalse(nearGridEnd(null, 30, 3))
        assertFalse(nearGridEnd(20, 30, 3))
        assertTrue(nearGridEnd(24, 30, 3))
    }

    @Test
    fun openActionRoutesEachPlatformCorrectly() {
        assertEquals(OpenAction.SHORT_FEED, openActionFor(MediaCard(Mode.DOUYIN, "1")))
        assertEquals(OpenAction.SHORT_FEED, openActionFor(MediaCard(Mode.HONGGUO, "1")))
        assertEquals(OpenAction.LIVE_PLAYER, openActionFor(MediaCard(Mode.LIVE, "1")))
        assertEquals(OpenAction.LONG_PLAYER, openActionFor(MediaCard(Mode.BILI, "BV1")))
        assertEquals(OpenAction.DETAIL, openActionFor(MediaCard(Mode.BILI, "BV1", totalEpisodes = 3)))
        assertEquals(OpenAction.DETAIL, openActionFor(MediaCard(Mode.TVBOX, "vod1")))
        assertEquals(OpenAction.DETAIL, openActionFor(MediaCard(Mode.FANQIE, "b1")))
        assertEquals(OpenAction.DETAIL, openActionFor(MediaCard(Mode.XIMALAYA, "a1")))
    }

    @Test
    fun visibilityToggleAlwaysKeepsOnePlatformEnabled() {
        val all = Mode.entries.map { ModeInfo(it) }
        assertEquals(Mode.BILI, startupMode("bili", Mode.TVBOX, all))
        assertEquals(Mode.TVBOX, startupMode("bili", Mode.TVBOX, all, setOf(Mode.BILI)))

        val hideAllButOne = TvSettings(hiddenModes = Mode.entries.drop(1), defaultMode = Mode.entries.first())
        val blocked = toggleModeVisibility(hideAllButOne, Mode.entries.first(), Mode.entries.first())
        assertTrue(blocked.blockedLastVisible)
    }

    @Test
    fun webLoginSupportsBiliDouyinTiktokFanqieXimalaya() {
        assertNotNull(WebLoginSite.forMode(Mode.BILI))
        assertNotNull(WebLoginSite.forMode(Mode.DOUYIN))
        assertNotNull(WebLoginSite.forMode(Mode.TIKTOK))
        assertNotNull(WebLoginSite.forMode(Mode.FANQIE))
        assertNotNull(WebLoginSite.forMode(Mode.XIMALAYA))
        assertNull(WebLoginSite.forMode(Mode.TVBOX))

        val bili = WebLoginSite.forMode(Mode.BILI)!!
        assertTrue(bili.useCookieHeaderObject)
        assertTrue(bili.allowsNavigation("https://passport.bilibili.com/login"))
        assertFalse(bili.allowsNavigation("https://accounts.google.com/signin"))
        assertNotNull(bili.cookiesForImport("SESSDATA=abc; bili_jct=xyz"))
        assertNull(bili.cookiesForImport("foo=bar"))
    }

    @Test
    fun apkSignatureCompatibilityAndIncompatibleStatusReporting() {
        assertTrue(signaturesCompatible(setOf("aaa"), setOf("aaa")))
        assertTrue(signaturesCompatible(emptySet(), setOf("aaa")))
        assertFalse(signaturesCompatible(setOf("aaa"), setOf("bbb")))

        val sigErr = installEventFromStatus(
            android.content.pm.PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package com.versa.mobile signatures do not match",
        ) as ApkInstallEvent.Failed
        assertTrue(sigErr.message.contains("签名"))

        val otherErr = installEventFromStatus(
            android.content.pm.PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            "INSTALL_FAILED_OLDER_SDK",
        ) as ApkInstallEvent.Failed
        assertTrue(otherErr.message.contains("INSTALL_FAILED_OLDER_SDK"))
    }

    @Test
    fun localFavoritesExportImportMergeAndThemeStylesWork() {
        assertTrue(isLoginFreeMode(Mode.TVBOX))
        assertFalse(isLoginFreeMode(Mode.BILI))
        assertEquals("TVbox", Mode.TVBOX.fallbackLabel)
        assertTrue(cloudFollowChannelsFor(Mode.BILI).any { it.first == "dynamic" })
        assertTrue(cloudFollowChannelsFor(Mode.TVBOX).isEmpty())

        val c1 = LocalFavoriteEntry(MediaCard(Mode.TVBOX, "vod-1", title = "流浪地球"), savedAtMs = 100L)
        val c2 = LocalFavoriteEntry(MediaCard(Mode.TVBOX, "vod-2", title = "三体"), savedAtMs = 200L)
        val json = LocalFavoritesCodec.encodeBackup(listOf(c1, c2), nowMs = 999L)
        val decoded = LocalFavoritesCodec.decodeBackup(json).getOrThrow()
        assertEquals(2, decoded.size)

        val (merged, added) = LocalFavoritesCodec.merge(listOf(c1), decoded)
        assertEquals(1, added)
        assertEquals(2, merged.size)
        assertEquals("vod-2", merged.first().card.id)

        assertEquals(com.versa.mobile.ui.theme.AppThemeStyle.PORCELAIN_LIGHT, com.versa.mobile.ui.theme.AppThemeStyle.fromId("porcelain_light"))
        assertEquals(com.versa.mobile.ui.theme.AppThemeStyle.SAKURA_LIGHT, com.versa.mobile.ui.theme.AppThemeStyle.fromId("sakura_light"))
        assertTrue(com.versa.mobile.ui.theme.AppThemeStyle.entries.count { it.isLight } >= 5)
        assertEquals(com.versa.mobile.ui.theme.AppThemeStyle.BILI_DARK, com.versa.mobile.ui.theme.AppThemeStyle.fromId("unknown"))
    }
}
