package com.versa.mobile.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.versa.mobile.core.CompanionPeer
import com.versa.mobile.core.DESKTOP_CHROME_USER_AGENT
import com.versa.mobile.core.Mode
import com.versa.mobile.core.WebLoginSite
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors
import kotlinx.coroutines.delay
import java.net.URLEncoder

private const val MOBILE_CHROME_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
private const val OFF_SITE_LOGIN = "不支持在内置窗口跳转第三方 OAuth，请直接使用手机号验证码、账号密码或扫码登录。"

/**
 * Unified 4-path mobile login center:
 *  1) One-tap official App DeepLink confirmation (no self-screen QR scanning!) / YouTube Chrome Custom Tab
 *  2) Native phone number input -> clean full-screen SMS verification flow (auto-fill phone & auto-sync cookies)
 *  3) Desktop Companion 1-scan sync for ALL platforms at once
 *  4) Full-screen immersive WebView login (auto-strip "download app" banners) or direct Cookie import
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginHubSheet(vm: MobileViewModel) {
    val mode = vm.loginHubMode ?: return
    val info = vm.modeInfo(mode)
    val accent = LocalAccent.current
    val hasQr = modeSupportsQrLogin(mode)
    val hasWeb = WebLoginSite.forMode(mode) != null
    var phone by remember(mode) { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = vm::closeLoginHub,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VersaColors.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "登录 ${info.label}",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = VersaColors.text,
            )
            Text(
                "选择最顺手的手机端登录方式，支持自动同步账号与关注列表。",
                style = MaterialTheme.typography.bodySmall,
                color = VersaColors.textDim,
            )

            // Path 1: One-tap Official App login (kept prominently at the top for ALL QR-capable platforms!)
            if (hasQr) {
                val isYouTube = mode == Mode.YOUTUBE
                LoginPathCard(
                    icon = if (isYouTube) Icons.Outlined.OpenInNew else Icons.Outlined.QrCode2,
                    tint = accent,
                    badge = "推荐",
                    title = if (isYouTube) "Google 账号 / Chrome 一键授权" else "一键打开 ${info.label} App 登录",
                    subtitle = when {
                        isYouTube -> "自动复制 8 位授权码并拉起 Chrome 标签页，直接用手机已登录的 Google 账号授权"
                        mode == Mode.BILI -> "免扫屏幕：直接拉起哔哩哔哩 App 确认页，点确认后自动返回"
                        mode == Mode.DOUYIN -> "自动保存官方二维码到相册并直达抖音「扫一扫」，点相册选中即可确认登录"
                        else -> "自动保存官方二维码并一键打开 ${info.label} App，在扫一扫选相册或直接确认登录"
                    },
                    onClick = { vm.startQrLogin(mode) },
                )
            }

            // Path 2 & 3: Explicit Phone SMS login + Account/Password login (mobile-adapted full-screen UI)
            if (hasWeb) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = VersaColors.surfaceCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(14.dp)),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = VersaColors.systemBlue, modifier = Modifier.size(20.dp))
                            Text("手机号验证码登录", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = VersaColors.text)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it.filter { ch -> ch.isDigit() || ch == '+' }.take(15) },
                                placeholder = { Text("输入手机号（自动填入）") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = { vm.openWebLogin(mode, prefillPhone = phone, smsFirst = true) },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(52.dp),
                            ) {
                                Text("去验证")
                            }
                        }
                        Text(
                            "已深度适配手机端输入与认证弹窗，验证通过后自动同步并关闭。",
                            style = MaterialTheme.typography.labelSmall,
                            color = VersaColors.textDim,
                        )
                    }
                }

                LoginPathCard(
                    icon = Icons.Outlined.Language,
                    tint = VersaColors.systemIndigo,
                    badge = "账号密码",
                    title = "账号密码登录",
                    subtitle = "使用 ${info.label} 账号/邮箱与密码登录，已适配手机端输入框大小与键盘滚动",
                    onClick = { vm.openWebLogin(mode, prefillPhone = "", smsFirst = false) },
                )
            }

            // Path 4: Desktop Companion one-scan sync + Cookie import
            LoginPathCard(
                icon = Icons.Outlined.Devices,
                tint = VersaColors.ok,
                badge = if (vm.companion.online) "已在线" else "全平台",
                title = "桌面伴侣一键同步全部平台",
                subtitle = "电脑版已登录抖音/B站/YouTube/TikTok？连上桌面伴侣 1 秒同步所有账号",
                onClick = {
                    vm.closeLoginHub()
                    vm.companionSheetOpen = true
                },
            )

            OutlinedButton(
                onClick = { vm.openCookieImport(mode) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("手动导入 Cookie")
            }
        }
    }
}

@Composable
private fun LoginPathCard(
    icon: ImageVector,
    tint: Color,
    badge: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = VersaColors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, VersaColors.glassBorder, RoundedCornerShape(14.dp)),
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = RoundedCornerShape(11.dp), color = tint.copy(alpha = 0.16f), modifier = Modifier.size(40.dp)) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = VersaColors.text)
                    if (badge.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(6.dp), color = tint.copy(alpha = 0.18f)) {
                            Text(badge, style = MaterialTheme.typography.labelSmall, color = tint, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                        }
                    }
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
            }
        }
    }
}

/**
 * Full-screen mobile-first WebView login (Path 3 & Path 4):
 * - Edge-to-edge full screen with imePadding() so soft keyboards never cover buttons.
 * - Defaults to Mobile Chrome User-Agent with 1-tap Desktop toggle.
 * - Injects clean JS to hide "open/download app" popups and prefill phone number when coming from SMS path.
 * - Automatically polls CookieManager and imports credentials the instant login succeeds!
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginDialog(vm: MobileViewModel) {
    val login = vm.webLogin ?: return
    val site = login.site
    key(site) {
        var pageError by remember { mutableStateOf("") }
        var desktopUa by remember { mutableStateOf(false) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
        var autoTriggered by remember { mutableStateOf(false) }

        // Automatically detect login cookies so mobile users don't have to hunt for a submit button.
        LaunchedEffect(site, login.importing) {
            while (!login.importing && !autoTriggered) {
                delay(1_600)
                val raw = runCatching { CookieManager.getInstance().getCookie(site.cookieUrl) }.getOrNull()
                if (!raw.isNullOrBlank() && site.cookiesForImport(raw) != null) {
                    autoTriggered = true
                    vm.finishWebLogin(raw)
                    break
                }
            }
        }

        Dialog(
            onDismissRequest = vm::closeWebLogin,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(VersaColors.surface)
                    .safeDrawingPadding()
                    .imePadding(),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = vm::closeWebLogin) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "关闭", tint = VersaColors.text)
                    }
                    Text(
                        if (login.smsFirst) "短信登录 · ${vm.modeInfo(site.mode).label}" else "手机登录 · ${vm.modeInfo(site.mode).label}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = VersaColors.text,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        desktopUa = !desktopUa
                        webViewRef?.let { wv ->
                            wv.settings.userAgentString = if (desktopUa) DESKTOP_CHROME_USER_AGENT else MOBILE_CHROME_USER_AGENT
                            wv.settings.useWideViewPort = desktopUa
                            wv.settings.loadWithOverviewMode = desktopUa
                            wv.settings.textZoom = if (desktopUa) 100 else 108
                            wv.loadUrl(if (desktopUa) site.loginUrl else site.mobileLoginUrl)
                        }
                    }) {
                        Text(if (desktopUa) "手机适配" else "电脑版")
                    }
                    TextButton(onClick = { vm.openCookieImport(site.mode) }) {
                        Text("Cookie")
                    }
                }
                CupertinoHairline()
                AndroidView<View>(
                    factory = { context ->
                        val view = runCatching { WebView(context) }.getOrElse {
                            pageError = "当前设备没有可用的 WebView。"
                            null
                        }
                        view?.apply {
                            webViewRef = this
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = MOBILE_CHROME_USER_AGENT
                            // Mobile-first viewport: keep inputs large & touch-friendly instead of zooming out a 1280px desktop page.
                            settings.useWideViewPort = false
                            settings.loadWithOverviewMode = false
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.textZoom = 108
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    if (!request.isForMainFrame || site.allowsNavigation(request.url.toString())) return false
                                    pageError = OFF_SITE_LOGIN
                                    return true
                                }
                                override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                    if (!site.allowsNavigation(url)) {
                                        view.stopLoading()
                                        pageError = OFF_SITE_LOGIN
                                    } else {
                                        pageError = ""
                                    }
                                }
                                override fun onPageFinished(view: WebView, url: String) {
                                    if (!desktopUa) {
                                        injectMobileLoginHelperJs(view, login.prefillPhone, login.smsFirst)
                                    }
                                    if (!autoTriggered && !login.importing) {
                                        val raw = runCatching { CookieManager.getInstance().getCookie(site.cookieUrl) }.getOrNull()
                                        if (!raw.isNullOrBlank() && site.cookiesForImport(raw) != null) {
                                            autoTriggered = true
                                            vm.finishWebLogin(raw)
                                        }
                                    }
                                }
                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                    if (request.isForMainFrame) pageError = "登录页加载失败，请检查网络或右上角切换手机适配/电脑版重试。"
                                }
                            }
                            loadUrl(site.mobileLoginUrl)
                        } ?: View(context)
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onRelease = { v ->
                        webViewRef = null
                        if (v is WebView) {
                            v.stopLoading()
                            v.webViewClient = WebViewClient()
                            v.destroy()
                        }
                    },
                )
                val msg = login.error.ifEmpty { pageError }
                if (msg.isNotEmpty()) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                }
                CupertinoHairline()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (login.importing) {
                        Text("检测到登录凭证，正在同步…", style = MaterialTheme.typography.bodyMedium, color = LocalAccent.current)
                    } else {
                        TextButton(onClick = { vm.closeWebLogin(); vm.companionSheetOpen = true }) { Text("伴侣同步") }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = vm::closeWebLogin) { Text("取消") }
                        Button(
                            onClick = {
                                val cookies = runCatching { CookieManager.getInstance().getCookie(site.cookieUrl) }.getOrNull()
                                vm.finishWebLogin(cookies)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                        ) { Text("已完成，同步") }
                    }
                }
            }
        }
    }
}

/**
 * Adapts desktop/hybrid web login pages & verification modals cleanly to phone screens:
 *  - Ensures responsive mobile viewport meta tag so forms never overflow horizontally
 *  - Enlarges input fields (16px font, >= 44px touch height) and buttons for easy thumb typing
 *  - Constrains login/captcha modals within 100vw and centers them
 *  - Smoothly scrolls focused inputs into the visible area when the Android keyboard opens
 *  - Strips "Open / Download App" banners, selects SMS/Password tab when detectable, and prefills phone
 */
private fun injectMobileLoginHelperJs(view: WebView, prefillPhone: String, smsFirst: Boolean) {
    val safePhone = prefillPhone.filter { it.isDigit() || it == '+' }
    val wantSms = if (smsFirst) "true" else "false"
    val js = """
        (function() {
          try {
            var vp = document.querySelector('meta[name="viewport"]');
            if (!vp) {
              vp = document.createElement('meta');
              vp.name = 'viewport';
              document.head && document.head.appendChild(vp);
            }
            vp.content = 'width=device-width, initial-scale=1.0, maximum-scale=3.0, user-scalable=yes';

            var style = document.getElementById('versa-login-helper-css');
            if (!style) {
              style = document.createElement('style');
              style.id = 'versa-login-helper-css';
              style.innerHTML = [
                'html, body { max-width: 100vw !important; overflow-x: hidden !important; -webkit-text-size-adjust: 100% !important; }',
                '[class*="open-app"],[class*="openApp"],[class*="download-app"],[class*="downloadBanner"],[class*="launch-app"],[class*="guide-download"]{display:none !important;}',
                '[class*="login"],[class*="Login"],[class*="passport"],[class*="modal"],[class*="Modal"],[class*="dialog"],[class*="Dialog"],[class*="captcha"],[class*="verify"]{max-width: 96vw !important; box-sizing: border-box !important;}',
                'form { max-width: 100% !important; box-sizing: border-box !important; }',
                'input[type="text"], input[type="tel"], input[type="password"], input[type="email"], input[type="number"], input:not([type]) { font-size: 16px !important; min-height: 44px !important; line-height: 1.4 !important; box-sizing: border-box !important; }',
                'button, [role="button"] { min-height: 40px; touch-action: manipulation; }'
              ].join('\n');
              document.head && document.head.appendChild(style);
            }

            if (!window.__versaFocusHooked) {
              window.__versaFocusHooked = true;
              document.addEventListener('focusin', function(e) {
                if (e.target && (e.target.tagName === 'INPUT' || e.target.tagName === 'TEXTAREA')) {
                  setTimeout(function() {
                    try { e.target.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (_) {}
                  }, 260);
                }
              }, true);
            }

            var wantSms = $wantSms;
            var targets = wantSms ? ['验证码登录', '短信登录', '手机登录'] : ['密码登录', '账号密码', '账密登录'];
            var tabs = document.querySelectorAll('a, button, span, div, li');
            for (var t = 0; t < tabs.length; t++) {
              var txt = (tabs[t].innerText || '').trim();
              if (txt.length > 0 && txt.length <= 8 && targets.indexOf(txt) >= 0) {
                if (!tabs[t].dataset.versaClicked) {
                  tabs[t].dataset.versaClicked = '1';
                  tabs[t].click();
                }
                break;
              }
            }

            var phone = "$safePhone";
            if (phone.length >= 6) {
              setTimeout(function() {
                var inputs = document.querySelectorAll('input[type="tel"], input[name*="phone"], input[name*="mobile"], input[placeholder*="手机"], input[placeholder*="号"]');
                for (var i = 0; i < inputs.length; i++) {
                  var el = inputs[i];
                  if (!el.value) {
                    var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                    setter.call(el, phone);
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                    break;
                  }
                }
              }, 300);
            }
          } catch (e) {}
        })();
    """.trimIndent()
    runCatching { view.evaluateJavascript(js, null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrLoginSheet(vm: MobileViewModel) {
    val login = vm.qrLogin ?: return
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val modeLabel = vm.modeInfo(login.mode).label
    ModalBottomSheet(
        onDismissRequest = vm::closeQrLogin,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VersaColors.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("登录 $modeLabel", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = VersaColors.text)
            when (val s = login.start) {
                Load.Loading -> Text("正在获取授权信息…", color = VersaColors.textDim)
                is Load.Failed -> Text(s.error.message, color = VersaColors.danger, textAlign = TextAlign.Center)
                is Load.Ready -> {
                    val q = s.value
                    val link = q.qrUrl.ifEmpty { q.verificationUrl }
                    val isDeviceCodeFlow = q.userCode.isNotEmpty() && q.verificationUrl.isNotEmpty()

                    // Path 2: YouTube / Device-code flow -> 1-tap copy code + launch Chrome Custom Tab!
                    if (isDeviceCodeFlow) {
                        Text("设备授权码", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                        Text(
                            q.userCode,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = LocalAccent.current,
                        )
                        Button(
                            onClick = {
                                copyToClipboard(context, "Versa Auth Code", q.userCode)
                                vm.showToast("已复制授权码 ${q.userCode}，请在浏览器粘贴并确认")
                                openInChromeCustomTab(context, q.verificationUrl, uriHandler)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text("复制激活码并打开浏览器授权", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Path 1: One-tap Official App login (kept for ALL QR-capable platforms!)
                    // - Bilibili: jumps directly into Bilibili's confirmation screen via bilibili://
                    // - Douyin / Hongguo / Ximalaya / Renren: saves decoded real QR PNG to gallery AND launches
                    //   the official App (Douyin tries snssdk1128://scan scanner directly!) in one tap.
                    if (link.isEmpty() && !isDeviceCodeFlow && !login.retry) {
                        Text("正在生成 $modeLabel 官方二维码，请稍候…", style = MaterialTheme.typography.bodyMedium, color = VersaColors.textDim)
                    }
                    if (link.isNotEmpty() && !login.retry) {
                        if (!isDeviceCodeFlow) {
                            Button(
                                onClick = {
                                    if (login.mode == Mode.BILI && link.startsWith("https://", ignoreCase = true)) {
                                        val launched = launchOfficialAppAuth(context, login.mode, link)
                                        if (launched) {
                                            vm.showToast("已打开 $modeLabel App，点击确认后切回 Versa 即可")
                                        } else {
                                            val saved = saveQrToGallery(context, link, "versa_login_${login.mode.id}.png")
                                            val opened = launchOfficialAppScannerOrHome(context, login.mode)
                                            vm.showToast(
                                                if (saved && opened) "二维码已存相册并打开 $modeLabel，在扫一扫选相册即可"
                                                else "已保存二维码到相册，打开 $modeLabel 扫一扫选相册即可",
                                            )
                                        }
                                    } else {
                                        val saved = saveQrToGallery(context, link, "versa_login_${login.mode.id}.png")
                                        val opened = launchOfficialAppScannerOrHome(context, login.mode)
                                        vm.showToast(
                                            when {
                                                saved && opened -> "已保存二维码并打开 $modeLabel，点「相册」选中刚保存的二维码即可登录"
                                                saved -> "已保存二维码到相册，打开 $modeLabel「扫一扫 → 相册」识别即可"
                                                opened -> "已打开 $modeLabel，请扫码或截图识别登录"
                                                else -> "未检测到本机安装 $modeLabel App，请用另一台设备扫码或改用手机号/密码登录"
                                            },
                                        )
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("一键打开 $modeLabel App 登录", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        QrCodeImage(link, 200.dp)
                    }
                    Text(
                        when {
                            isDeviceCodeFlow -> "点上方按钮会自动复制授权码并打开 Chrome，用 Google 账号确认后自动返回"
                            login.mode == Mode.BILI -> "点击「一键打开」直达哔哩哔哩确认页，确认后自动返回登录"
                            else -> "点击「一键打开」会自动保存官方二维码并拉起 $modeLabel，在扫一扫选相册第一张即可确认"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = VersaColors.textDim,
                        textAlign = TextAlign.Center,
                    )
                    Text(login.message.ifEmpty { "等待确认…" }, style = MaterialTheme.typography.bodyMedium, color = VersaColors.text)
                }
            }
            if (WebLoginSite.forMode(login.mode) != null) {
                OutlinedButton(
                    onClick = { vm.openWebLogin(login.mode, smsFirst = false) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("改用手机号验证码 / 账号密码登录")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (login.retry || login.start is Load.Failed) {
                    Button(
                        onClick = { vm.startQrLogin(login.mode) },
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                    ) { Text("刷新") }
                }
                OutlinedButton(onClick = { vm.closeQrLogin(); vm.companionSheetOpen = true }) { Text("伴侣同步") }
                OutlinedButton(onClick = { vm.openCookieImport(login.mode) }) { Text("Cookie") }
                OutlinedButton(onClick = vm::closeQrLogin) { Text("关闭") }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

/** Opens URL inside Chrome Custom Tabs (so Google/YouTube uses the phone's signed-in Chrome session). */
private fun openInChromeCustomTab(context: Context, url: String, fallback: androidx.compose.ui.platform.UriHandler) {
    val launched = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Standard Chrome Custom Tabs protocol extra — no extra androidx.browser dependency required.
            val extras = Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }
            putExtras(extras)
            putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!launched) {
        runCatching { fallback.openUri(url) }
    }
}

private fun officialPackagesFor(mode: Mode): List<String> = when (mode) {
    Mode.BILI -> listOf("tv.danmaku.bili", "com.bilibili.app.in", "com.bilibili.app.blue")
    Mode.DOUYIN -> listOf("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite")
    Mode.TIKTOK -> listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
    Mode.XIMALAYA -> listOf("com.ximalaya.ting.android")
    Mode.FANQIE -> listOf("com.dragon.read")
    Mode.HONGGUO -> listOf("com.phoenix.read")
    else -> emptyList()
}

/** Tries to jump straight into the official App's confirmation screen using its deep-link scheme. */
private fun launchOfficialAppAuth(context: Context, mode: Mode, qrUrl: String): Boolean {
    val encoded = runCatching { URLEncoder.encode(qrUrl, "UTF-8") }.getOrDefault(qrUrl)
    val deepLinks = when (mode) {
        Mode.BILI -> listOf("bilibili://browser/?url=$encoded", qrUrl)
        Mode.DOUYIN -> listOf("snssdk1128://webview?url=$encoded", qrUrl)
        Mode.XIMALAYA -> listOf("iting://open?msg_type=14&url=$encoded", qrUrl)
        Mode.TIKTOK -> listOf(qrUrl)
        else -> listOf(qrUrl)
    }
    val pkgs = officialPackagesFor(mode)
    for (pkg in pkgs) {
        for (dl in deepLinks) {
            val ok = runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(dl)).apply {
                    `package` = pkg
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
    }
    return false
}

/**
 * Tries to open the official App's QR scanner screen directly (e.g. Douyin `snssdk1128://scan`),
 * falling back cleanly to launching the official App home screen.
 */
private fun launchOfficialAppScannerOrHome(context: Context, mode: Mode): Boolean {
    val scanSchemes = when (mode) {
        Mode.DOUYIN -> listOf("snssdk1128://scan", "snssdk1128://qrcode/scan")
        Mode.BILI -> listOf("bilibili://qrcode")
        else -> emptyList()
    }
    val pkgs = officialPackagesFor(mode)
    for (pkg in pkgs) {
        for (scheme in scanSchemes) {
            val ok = runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(scheme)).apply {
                    `package` = pkg
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
    }
    return launchOfficialAppHome(context, mode)
}

private fun launchOfficialAppHome(context: Context, mode: Mode): Boolean {
    val pm = context.packageManager
    for (pkg in officialPackagesFor(mode)) {
        val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
        val ok = runCatching {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            true
        }.getOrDefault(false)
        if (ok) return true
    }
    return false
}

private fun saveQrToGallery(context: Context, content: String, fileName: String): Boolean = runCatching {
    val bmp = decodeOrGenerateQrBitmap(content, 600) ?: return false
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Versa")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    resolver.openOutputStream(uri)?.use { out ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
    } ?: return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    true
}.getOrDefault(false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CookieImportSheet(vm: MobileViewModel) {
    val ui = vm.cookieImport ?: return
    var cookieText by remember(ui.mode) { mutableStateOf("") }
    var livePlatform by remember(ui.mode) { mutableStateOf("huya") }

    ModalBottomSheet(
        onDismissRequest = vm::closeCookieImport,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VersaColors.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("导入 ${vm.modeInfo(ui.mode).label} Cookie", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
            if (ui.mode == Mode.LIVE) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = livePlatform == "huya", onClick = { livePlatform = "huya" }, label = { Text("虎牙") })
                    FilterChip(selected = livePlatform == "douyu", onClick = { livePlatform = "douyu" }, label = { Text("斗鱼") })
                }
            }
            OutlinedTextField(
                value = cookieText,
                onValueChange = { cookieText = it },
                label = { Text("粘贴浏览器 Cookie 字符串或 JSON") },
                minLines = 4,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            if (ui.error.isNotEmpty()) {
                Text(ui.error, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger)
            }
            Button(
                onClick = { vm.submitCookieImport(cookieText, livePlatform) },
                enabled = !ui.busy && cookieText.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text(if (ui.busy) "正在校验并保存…" else "导入登录")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxyConfigSheet(vm: MobileViewModel) {
    if (!vm.proxyDialogOpen) return
    var text by remember(vm.settings.proxyUrl) { mutableStateOf(vm.settings.proxyUrl) }

    ModalBottomSheet(
        onDismissRequest = { vm.proxyDialogOpen = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VersaColors.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("网络与海外代理", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
            Text(
                "用于 YouTube、TikTok 等平台访问。留空表示跟随手机系统 VPN / Wi-Fi 代理。",
                style = MaterialTheme.typography.bodySmall,
                color = VersaColors.textDim,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("代理地址（如 http://127.0.0.1:7890 或 socks5://...）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { vm.saveProxy("") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("跟随系统") }
                Button(
                    onClick = { vm.saveProxy(text) },
                    colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("保存") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompanionSheet(vm: MobileViewModel) {
    if (!vm.companionSheetOpen) return
    val c = vm.companion
    var manualAddr by remember { mutableStateOf("") }
    var manualErr by remember { mutableStateOf("") }
    var pairCode by remember(vm.pairing?.peer) { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = { vm.companionSheetOpen = false; vm.cancelPairing() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VersaColors.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("桌面 / NAS 伴侣同步", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
            Text(
                "连接电脑端 Versa 的伴侣服务后，可一键同步全部平台登录态、TVBox 订阅与观看记录。",
                style = MaterialTheme.typography.bodySmall,
                color = VersaColors.textDim,
            )
            Surface(shape = RoundedCornerShape(14.dp), color = VersaColors.surfaceCard, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatusDot(if (c.online) VersaColors.ok else if (c.paired) VersaColors.warn else VersaColors.textFaint)
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                c.online -> "已连接 ${c.peerName}"
                                c.paired -> "已配对 ${c.peerName}（当前离线）"
                                else -> "未配对"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = VersaColors.text,
                        )
                        if (c.lastSyncAt.isNotEmpty()) {
                            Text("上次同步：${c.lastSyncAt}", style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                        }
                    }
                    if (c.paired) {
                        Button(onClick = vm::syncCompanion, colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current)) { Text("同步") }
                        OutlinedButton(onClick = vm::unpairCompanion) { Text("解绑") }
                    }
                }
            }

            val pairing = vm.pairing
            if (pairing != null) {
                Text("与「${pairing.peer.name.ifBlank { pairing.peer.host }}」配对", style = MaterialTheme.typography.titleMedium, color = VersaColors.text)
                OutlinedTextField(
                    value = pairCode,
                    onValueChange = { pairCode = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("输入电脑端显示的 6 位数字配对码") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (pairing.error.isNotEmpty()) Text(pairing.error, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = vm::cancelPairing, modifier = Modifier.weight(1f)) { Text("取消") }
                    Button(
                        onClick = { vm.submitPairing(pairCode) },
                        enabled = !pairing.busy && pairCode.length == 6,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                        modifier = Modifier.weight(1f),
                    ) { Text(if (pairing.busy) "配对中…" else "确认配对") }
                }
            } else {
                Button(
                    onClick = vm::discoverCompanions,
                    colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (vm.peers == Load.Loading) "正在扫描局域网…" else "扫描局域网电脑")
                }
                when (val p = vm.peers) {
                    is Load.Ready -> {
                        if (p.value.isEmpty()) {
                            Text("暂未自动发现电脑，可在下方手动输入 IP:端口。", style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                        } else {
                            p.value.forEach { peer ->
                                Surface(
                                    onClick = { vm.beginPairing(peer) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = VersaColors.surfaceCard,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column {
                                            Text(peer.name.ifBlank { peer.host }, style = MaterialTheme.typography.titleSmall, color = VersaColors.text)
                                            Text("${peer.host}:${peer.port}", style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                                        }
                                        Text("配对", style = MaterialTheme.typography.labelLarge, color = LocalAccent.current)
                                    }
                                }
                            }
                        }
                    }
                    is Load.Failed -> Text(p.error.message, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger)
                    else -> Unit
                }
                OutlinedTextField(
                    value = manualAddr,
                    onValueChange = { manualAddr = it; manualErr = "" },
                    label = { Text("手动输入电脑地址（如 192.168.1.10:43220）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (manualErr.isNotEmpty()) Text(manualErr, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger)
                OutlinedButton(
                    onClick = {
                        val trimmed = manualAddr.trim().removePrefix("http://").removePrefix("https://").substringBefore('/')
                        val host = trimmed.substringBefore(':').trim()
                        val port = trimmed.substringAfter(':', "43220").toIntOrNull()
                        if (host.isEmpty() || port == null || port !in 1..65535) {
                            manualErr = "地址格式不正确，请输入 IP 或 IP:端口"
                        } else {
                            vm.beginPairing(CompanionPeer(name = host, host = host, port = port))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("使用手动地址配对") }
            }
        }
    }
}
