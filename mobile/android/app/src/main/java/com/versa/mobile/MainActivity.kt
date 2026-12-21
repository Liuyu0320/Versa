package com.versa.mobile

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.versa.mobile.cast.CastForegroundService
import com.versa.mobile.cast.shouldSuppressAutoPip
import com.versa.mobile.ui.AppRoot
import com.versa.mobile.ui.LocalEnterPip
import com.versa.mobile.ui.MobileViewModel
import com.versa.mobile.ui.OverlayRoute
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MobileViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalEnterPip provides ::enterVideoPip) {
                BackHandler { vm.onBack() }
                AppRoot(vm)
            }
        }
        lifecycleScope.launch { vm.exitRequests.collect { finish() } }
        handleCastIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCastIntent(intent)
    }

    private fun handleCastIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(CastForegroundService.EXTRA_OPEN_CAST_REMOTE, false) == true) {
            intent.removeExtra(CastForegroundService.EXTRA_OPEN_CAST_REMOTE)
            vm.openCastRemote()
        }
    }

    @Suppress("DEPRECATION")
    private fun configureEdgeToEdge() {
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            show(WindowInsetsCompat.Type.statusBars())
        }
    }

    private fun enterVideoPip() {
        val top = vm.topOverlay
        if ((top !is OverlayRoute.LongPlayer && top != OverlayRoute.ShortFeed) || vm.playback.isAudioSession) return
        val aspect = vm.playback.videoAspect.coerceIn(0.45f, 2.35f)
        val num = (aspect * 1000).toInt().coerceAtLeast(1)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(num, 1000))
            .build()
        runCatching { enterPictureInPictureMode(params) }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (shouldSuppressAutoPip(vm.cast.active)) return
        if (vm.playback.isPlaying && !vm.playback.isAudioSession &&
            (vm.topOverlay is OverlayRoute.LongPlayer || vm.topOverlay == OverlayRoute.ShortFeed)
        ) {
            enterVideoPip()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.inPictureInPicture = isInPictureInPictureMode
    }

    override fun onStart() {
        super.onStart()
        vm.onStart()
    }

    override fun onResume() {
        super.onResume()
        vm.onResumed()
    }

    override fun onStop() {
        vm.onStop(isInPictureInPictureMode)
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        vm.trimMemory(level)
    }
}
