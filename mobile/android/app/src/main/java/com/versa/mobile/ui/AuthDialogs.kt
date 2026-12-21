package com.versa.mobile.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.versa.mobile.core.CompanionPeer
import com.versa.mobile.core.DESKTOP_CHROME_USER_AGENT
import com.versa.mobile.core.Mode
import com.versa.mobile.ui.theme.LocalAccent
import com.versa.mobile.ui.theme.VersaColors

private const val OFF_SITE_LOGIN = "不支持在内置窗口跳转第三方 OAuth，请直接使用手机号、账号密码或扫码登录。"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginDialog(vm: MobileViewModel) {
    val login = vm.webLogin ?: return
    val site = login.site
    key(site) {
        var pageError by remember { mutableStateOf("") }
        Dialog(onDismissRequest = vm::closeWebLogin, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                Modifier
                    .fillMaxWidth(0.96f)
                    .fillMaxHeight(0.92f)
                    .background(VersaColors.surface, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("网页登录 · ${vm.modeInfo(site.mode).label}", style = MaterialTheme.typography.titleLarge, color = VersaColors.text)
                    TextButton(onClick = { vm.openCookieImport(site.mode) }) {
                        Text("改用 Cookie")
                    }
                }
                Text("在下方网页登录完成后，点击右下角「完成登录」自动同步凭证。", style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim)
                AndroidView<View>(
                    factory = { context ->
                        val view = runCatching { WebView(context) }.getOrElse {
                            pageError = "当前设备没有可用的 WebView。"
                            null
                        }
                        view?.apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.userAgentString = DESKTOP_CHROME_USER_AGENT
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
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
                                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                    if (request.isForMainFrame) pageError = "登录页加载失败，请关闭重试或检查网络。"
                                }
                            }
                            loadUrl(site.loginUrl)
                        } ?: View(context)
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onRelease = { v ->
                        if (v is WebView) {
                            v.stopLoading()
                            v.webViewClient = WebViewClient()
                            v.destroy()
                        }
                    },
                )
                val msg = login.error.ifEmpty { pageError }
                if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall, color = VersaColors.danger)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                    if (login.importing) {
                        Text("正在导入登录状态…", style = MaterialTheme.typography.bodyMedium, color = VersaColors.textDim)
                    } else {
                        OutlinedButton(onClick = vm::closeWebLogin) { Text("取消") }
                        Button(
                            onClick = {
                                val cookies = runCatching { CookieManager.getInstance().getCookie(site.cookieUrl) }.getOrNull()
                                vm.finishWebLogin(cookies)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                        ) { Text("完成登录") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrLoginSheet(vm: MobileViewModel) {
    val login = vm.qrLogin ?: return
    val uriHandler = LocalUriHandler.current
    ModalBottomSheet(
        onDismissRequest = vm::closeQrLogin,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = VersaColors.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("登录 ${vm.modeInfo(login.mode).label}", style = MaterialTheme.typography.headlineSmall, color = VersaColors.text)
            when (val s = login.start) {
                Load.Loading -> Text("正在获取登录码…", color = VersaColors.textDim)
                is Load.Failed -> Text(s.error.message, color = VersaColors.danger, textAlign = TextAlign.Center)
                is Load.Ready -> {
                    val q = s.value
                    val link = q.qrUrl.ifEmpty { q.verificationUrl }
                    if (link.isNotEmpty() && !login.retry) {
                        QrCodeImage(link, 200.dp)
                    }
                    if (q.userCode.isNotEmpty()) {
                        Text("设备授权码", style = MaterialTheme.typography.labelMedium, color = VersaColors.textDim)
                        Text(q.userCode, style = MaterialTheme.typography.headlineMedium, color = LocalAccent.current)
                    }
                    if (q.verificationUrl.isNotEmpty()) {
                        OutlinedButton(onClick = { runCatching { uriHandler.openUri(q.verificationUrl) } }) {
                            Text("在浏览器中打开授权页")
                        }
                    }
                    Text(q.hint.ifEmpty { "使用对应 App 扫码或打开上方授权页完成登录" }, style = MaterialTheme.typography.bodySmall, color = VersaColors.textDim, textAlign = TextAlign.Center)
                    Text(login.message.ifEmpty { "等待确认…" }, style = MaterialTheme.typography.bodyMedium, color = VersaColors.text)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (login.retry || login.start is Load.Failed) {
                    Button(
                        onClick = { vm.startQrLogin(login.mode) },
                        colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current),
                    ) { Text("刷新") }
                }
                OutlinedButton(onClick = { vm.openCookieImport(login.mode) }) { Text("粘贴 Cookie") }
                OutlinedButton(onClick = vm::closeQrLogin) { Text("关闭") }
            }
        }
    }
}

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
