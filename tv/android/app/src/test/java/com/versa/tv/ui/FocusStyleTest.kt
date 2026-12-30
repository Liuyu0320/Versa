package com.versa.tv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.versa.tv.core.Mode
import com.versa.tv.ui.theme.TvColors
import org.junit.Assert.assertTrue
import org.junit.Test

/** The focused item reads from 2–3 m on a dark TV in every mode (#311). */
class FocusStyleTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    /** The ring sits on the dark UI past a gap: a mode's accent (MyTV violet 4.8:1, 红果 red 6.4:1) fails this. */
    @Test
    fun focusRingStandsOutFromTheDarkUi() {
        for (bg in listOf(TvColors.ground, TvColors.surface, TvColors.surfaceHigh)) {
            val c = contrast(TvColors.focusRing, bg)
            assertTrue("focus ring on $bg: $c:1", c >= 7f)
        }
    }

    /** Around a focused tab or episode that is also selected, the ring still reads in every mode. */
    @Test
    fun focusRingStandsOutFromEverySelectedTint() {
        for (mode in Mode.entries) {
            val tint = Color(mode.fallbackAccent).copy(alpha = 0.5f).compositeOver(TvColors.ground)
            val c = contrast(TvColors.focusRing, tint)
            assertTrue("focus ring on ${mode.name}'s selected tint: $c:1", c >= 4.5f)
        }
    }

    @Test
    fun focusedFillIsLighterThanEveryRestingSurface() {
        for (bg in listOf(TvColors.ground, TvColors.surface, TvColors.surfaceHigh)) {
            val c = contrast(TvColors.focusFill, bg)
            assertTrue("focus fill on $bg: $c:1", c >= 1.5f)
        }
    }

    @Test
    fun everyCinemaProjectorProfileMaintainsHighContrastFocus() {
        for (profile in com.versa.tv.ui.theme.CinemaDisplayProfile.entries) {
            val prefs = com.versa.tv.ui.theme.TvDisplayPrefs(profile = profile, autoDayNight = false)
            for (bg in listOf(prefs.groundColor, prefs.surfaceColor, prefs.surfaceHighColor)) {
                val ring = contrast(prefs.focusRingColor, bg)
                assertTrue("${profile.name} ring on $bg: $ring:1", ring >= 7f)
                val fill = contrast(prefs.focusFillColor, bg)
                assertTrue("${profile.name} fill on $bg: $fill:1", fill >= 1.25f)
            }
        }
        assertTrue(validRating("8.9") == "8.9")
        assertTrue(validRating("0.0") == null)
        assertTrue(validRating("0") == null)
        assertTrue(validRating("") == null)
    }
}
