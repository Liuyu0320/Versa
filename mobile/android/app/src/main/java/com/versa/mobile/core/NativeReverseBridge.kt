package com.versa.mobile.core

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.ProxyInfo
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

internal const val DESKTOP_CHROME_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

internal enum class WebLoginSite(
    val mode: Mode,
    private val domain: String,
    val loginUrl: String,
    private val sessionCookies: Set<String>,
    val cookieUrl: String = "https://www.$domain/",
    val useCookieHeaderObject: Boolean = false,
    val mobileLoginUrl: String = loginUrl,
) {
    BILI(
        Mode.BILI,
        "bilibili.com",
        "https://passport.bilibili.com/login",
        setOf("SESSDATA"),
        cookieUrl = "https://www.bilibili.com/",
        useCookieHeaderObject = true,
        mobileLoginUrl = "https://passport.bilibili.com/h5-app/passport/login",
    ),
    DOUYIN(
        Mode.DOUYIN,
        "douyin.com",
        "https://www.douyin.com/user/self",
        setOf("sessionid"),
        mobileLoginUrl = "https://www.douyin.com/user/self",
    ),
    TIKTOK(
        Mode.TIKTOK,
        "tiktok.com",
        "https://www.tiktok.com/login",
        setOf("sessionid", "sessionid_ss", "sid_tt"),
        mobileLoginUrl = "https://www.tiktok.com/login/phone-or-email",
    ),
    FANQIE(
        Mode.FANQIE,
        "fanqienovel.com",
        "https://fanqienovel.com/main/writer/login",
        setOf(
            "sessionid",
            "sessionid_ss",
            "sid_tt",
            "sid_guard",
            "sid_ucp_v1",
            "ssid_ucp_v1",
            "tt_sessionid",
            "uid_tt",
            "uid_tt_ss",
        ),
        cookieUrl = "https://fanqienovel.com/",
        mobileLoginUrl = "https://fanqienovel.com/main/writer/login",
    ),
    XIMALAYA(
        Mode.XIMALAYA,
        "ximalaya.com",
        "https://passport.ximalaya.com/page/web/login",
        setOf("1&_token", "1%26_token", "_token"),
        mobileLoginUrl = "https://m.ximalaya.com/login",
    );

    fun allowsNavigation(url: String): Boolean {
        val target = url.toHttpUrlOrNull() ?: return false
        return target.isHttps && target.port == 443 && target.username.isEmpty() && target.password.isEmpty() &&
            (target.host == domain || target.host.endsWith(".$domain"))
    }

    fun cookiesForImport(header: String?): List<WebAuthCookie>? {
        val cookies = header.orEmpty().split(';').mapNotNull { pair ->
            val separator = pair.indexOf('=')
            if (separator < 0) return@mapNotNull null
            val name = pair.substring(0, separator).trim()
            val value = pair.substring(separator + 1).trim()
            if (name.isEmpty() || value.isEmpty()) null else WebAuthCookie(name, value)
        }
        return cookies.takeIf { it.any { cookie -> cookie.name in sessionCookies } }
    }

    companion object {
        fun forMode(mode: Mode): WebLoginSite? = entries.firstOrNull { it.mode == mode }
    }
}

/**
 * Android reverse bridge requested by the Go core:
 * pushes system HTTP proxy updates to `POST /api/v1/native/proxy` and handles
 * hidden `webview.eval` calls arriving on `WS /api/v1/native/bridge`.
 */
class NativeReverseBridge(
    private val context: Context,
    private val client: CoreClient,
    private val scope: CoroutineScope,
) {
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var lastProxy: String? = null
    private var bridgeJob: Job? = null
    private val proxyCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            publishProxy(proxyUrl(linkProperties.httpProxy))
        }
        override fun onLost(network: Network) {
            publishProxy(currentProxy(context))
        }
    }

    fun start() {
        publishProxy(currentProxy(context))
        runCatching { connectivity?.registerDefaultNetworkCallback(proxyCallback) }
        bridgeJob = scope.launch { runBridge() }
    }

    fun stop() {
        runCatching { connectivity?.unregisterNetworkCallback(proxyCallback) }
        bridgeJob?.cancel()
        Handler(Looper.getMainLooper()).post {
            webView?.destroy()
            webView = null
            pageUrl = null
        }
    }

    private fun publishProxy(proxy: String) {
        if (proxy == lastProxy) return
        lastProxy = proxy
        scope.launch { runCatching { client.reportProxy(proxy) } }
    }

    private suspend fun runBridge() {
        var attempt = 0
        while (scope.isActive) {
            val closed = CompletableDeferred<Unit>()
            val socket = client.bridgeSocket(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { attempt = 0 }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    scope.launch { webSocket.send(handle(text)) }
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                    closed.complete(Unit)
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete(Unit) }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.complete(Unit) }
            })
            try {
                closed.await()
            } finally {
                socket.cancel()
            }
            delay((1000L shl attempt++.coerceAtMost(4)).coerceAtMost(15_000L))
        }
    }

    private suspend fun handle(frame: String): String {
        val request = runCatching { CoreJson.decodeFromString(BridgeRequest.serializer(), frame) }
            .getOrElse { return CoreJson.encodeToString(BridgeResponse.serializer(), BridgeResponse("", error = "bad request frame")) }
        val response = when (request.method) {
            "webview.eval" -> runCatching {
                val params = CoreJson.decodeFromJsonElement<WebEvalParams>(request.params)
                BridgeResponse(request.id, CoreJson.encodeToJsonElement(evalInWebView(params)))
            }.getOrElse { BridgeResponse(request.id, error = it.message ?: it.toString()) }
            else -> BridgeResponse(request.id, error = "unsupported method: ${request.method}")
        }
        return CoreJson.encodeToString(BridgeResponse.serializer(), response)
    }

    private var webView: WebView? = null
    private var pageUrl: String? = null
    private var pageReady: CompletableDeferred<Unit>? = null
    private val pending = ConcurrentHashMap<String, CancellableContinuation<String>>()
    private val evalLock = Mutex()
    private var seq = 0L

    private val oldWebView: String? by lazy {
        val chrome = chromeMajor(runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault(""))
        if (chrome == null || chrome >= MIN_WEBVIEW_CHROME) {
            null
        } else {
            "当前手机 WebView 为 Chrome $chrome，版本过旧，请先升级 Android System WebView 后重试"
        }
    }

    private suspend fun evalInWebView(params: WebEvalParams): WebEvalResult = evalLock.withLock {
        withContext(Dispatchers.Main) {
            oldWebView?.let { throw IllegalStateException(it) }
            withTimeout(params.timeoutMs) {
                val view = page(params.url, params.blank)
                val value = suspendCancellableCoroutine { cont ->
                    val id = "e${++seq}"
                    pending[id] = cont
                    cont.invokeOnCancellation { pending.remove(id) }
                    view.evaluateJavascript(awaitScript(id, params.js), null)
                }
                val cookies = runCatching { CookieManager.getInstance().getCookie(params.url) }.getOrNull()
                    ?.split(";")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                WebEvalResult(value, cookies)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun page(url: String, blank: Boolean): WebView {
        val view = webView ?: try {
            WebView(context).also { v ->
                v.settings.javaScriptEnabled = true
                v.settings.domStorageEnabled = true
                v.addJavascriptInterface(object {
                    @JavascriptInterface fun done(id: String, value: String?) { pending.remove(id)?.resume(value.orEmpty()) }
                    @JavascriptInterface fun fail(id: String, message: String?) {
                        pending.remove(id)?.resumeWithException(IllegalStateException(message ?: "script failed"))
                    }
                }, JS_CALLBACK)
                v.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, finished: String?) { pageReady?.complete(Unit) }
                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) {
                            pageUrl = null
                            pageReady?.completeExceptionally(IllegalStateException("页面打不开：${error.description}"))
                        }
                    }
                }
                webView = v
            }
        } catch (t: Throwable) {
            throw IllegalStateException("系统缺少可用的 WebView：${t.message}")
        }
        val key = if (blank) "blank:$url" else url
        if (pageUrl != key) {
            val userAgent = if (WebLoginSite.entries.any { it.allowsNavigation(url) }) {
                DESKTOP_CHROME_USER_AGENT
            } else {
                WebSettings.getDefaultUserAgent(context)
            }
            if (view.settings.userAgentString != userAgent) view.settings.userAgentString = userAgent
            if (!blank && WebLoginSite.DOUYIN.allowsNavigation(url)) {
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            }
            pageUrl = key
            pageReady = CompletableDeferred()
            if (blank) {
                view.loadDataWithBaseURL(url, "<!doctype html><html><head></head><body></body></html>", "text/html", "utf-8", null)
            } else {
                view.loadUrl(url)
            }
        }
        pageReady?.await()
        return view
    }

    companion object {
        fun currentProxy(context: Context): String {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            return proxyUrl(connectivity?.defaultProxy)
        }

        fun proxyUrl(info: ProxyInfo?): String {
            val host = info?.host?.takeIf { it.isNotBlank() } ?: return ""
            return if (info.port > 0) "http://$host:${info.port}" else ""
        }

        private const val JS_CALLBACK = "__versaBridge"
        const val MIN_WEBVIEW_CHROME = 66

        fun chromeMajor(userAgent: String): Int? = Regex("""\bChrome/(\d+)\.""").find(userAgent)?.groupValues?.get(1)?.toIntOrNull()

        fun awaitScript(id: String, js: String): String {
            val expr = js.trim().trimEnd(';')
            val key = JsonPrimitive(id)
            return "Promise.resolve().then(function(){ return (\n$expr\n); }).then(" +
                "function(v){ $JS_CALLBACK.done($key, typeof v === 'string' ? v : JSON.stringify(v === undefined ? null : v)); }," +
                "function(e){ $JS_CALLBACK.fail($key, String(e && e.message || e)); });"
        }
    }
}
