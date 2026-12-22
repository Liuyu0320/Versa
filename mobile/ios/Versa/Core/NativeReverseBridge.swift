import Foundation
import Network
import UIKit
import WebKit

/// Sites supporting interactive WebView login and session cookie extraction.
struct WebLoginSite: Sendable, Hashable, Identifiable {
    let mode: Mode
    let domain: String
    let loginURL: String
    let sessionCookies: [String]
    let cookieURL: String
    var id: String { mode.rawValue }

    static let bili = WebLoginSite(
        mode: .bili,
        domain: "bilibili.com",
        loginURL: "https://passport.bilibili.com/login",
        sessionCookies: ["SESSDATA"],
        cookieURL: "https://www.bilibili.com/"
    )
    static let douyin = WebLoginSite(
        mode: .douyin,
        domain: "douyin.com",
        loginURL: "https://www.douyin.com/user/self",
        sessionCookies: ["sessionid", "sid_tt", "sessionid_ss"],
        cookieURL: "https://www.douyin.com/"
    )
    static let tiktok = WebLoginSite(
        mode: .tiktok,
        domain: "tiktok.com",
        loginURL: "https://www.tiktok.com/login",
        sessionCookies: ["sessionid", "sid_tt", "sessionid_ss"],
        cookieURL: "https://www.tiktok.com/"
    )
    static let fanqie = WebLoginSite(
        mode: .fanqie,
        domain: "fanqienovel.com",
        loginURL: "https://fanqienovel.com/main/writer/login",
        sessionCookies: ["sessionid", "sessionid_ss", "sid_tt", "uid_tt", "uid_tt_ss"],
        cookieURL: "https://fanqienovel.com/"
    )
    static let ximalaya = WebLoginSite(
        mode: .ximalaya,
        domain: "ximalaya.com",
        loginURL: "https://passport.ximalaya.com/page/web/login",
        sessionCookies: ["1&_token", "1%26_token", "_token"],
        cookieURL: "https://www.ximalaya.com/"
    )

    static let all: [WebLoginSite] = [.bili, .douyin, .tiktok, .fanqie, .ximalaya]

    static func forMode(_ mode: Mode) -> WebLoginSite? {
        all.first { $0.mode == mode }
    }

    func owns(cookieDomain: String) -> Bool {
        var norm = cookieDomain.lowercased()
        while norm.hasPrefix(".") { norm.removeFirst() }
        return norm == domain || norm.hasSuffix("." + domain)
    }

    func extractImportCookies(from cookies: [HTTPCookie]) -> [WebAuthCookie]? {
        let matching = cookies.filter { owns(cookieDomain: $0.domain) }
        guard matching.contains(where: { sessionCookies.contains($0.name) && !$0.value.isEmpty }) else {
            return nil
        }
        return matching.map {
            WebAuthCookie(name: $0.name, value: $0.value, domain: $0.domain, path: $0.path)
        }
    }
}

enum NativeBridgeError: LocalizedError, Equatable {
    case timeout(Int)
    case pageFailed(String)
    case webContentTerminated
    case unsupported(String)

    var errorDescription: String? {
        switch self {
        case .timeout(let ms): return "网页脚本超时（\(ms) 毫秒）"
        case .pageFailed(let reason): return "页面打不开：\(reason)"
        case .webContentTerminated: return "WebView 内容进程已重启"
        case .unsupported(let method): return "unsupported method: \(method)"
        }
    }
}

/// iOS native reverse bridge requested by `internal/core`:
/// 1. Publishes iOS system HTTP/SOCKS proxy changes (`CFNetworkCopySystemProxySettings`)
///    to `POST /api/v1/native/proxy` at startup and whenever network paths change.
/// 2. Answers `webview.eval` RPC calls arriving on `WS /api/v1/native/bridge` inside a
///    serialized hidden `WKWebView` (for Douyin / TikTok / YouTube page signing).
@MainActor
final class NativeReverseBridge: NSObject, WKNavigationDelegate {
    static let desktopUserAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15"

    private let client: CoreClient
    private let wakeup = CoreSocketWakeup()
    private var bridgeTask: Task<Void, Never>?
    private var pathMonitor: NWPathMonitor?
    private var lastProxy: String?

    private var webView: WKWebView?
    private var pageKey: String?
    private var navigationGeneration = 0
    private var pageWaiters: [CheckedContinuation<Void, any Error>] = []
    private var evalTail: Task<Void, Never>?

    var onNetworkPathChanged: (@MainActor () async -> Void)?

    init(client: CoreClient) {
        self.client = client
        super.init()
    }

    func start() {
        guard bridgeTask == nil else { return }
        publishProxy(CoreRuntime.currentSystemProxyURL())

        let monitor = NWPathMonitor()
        monitor.pathUpdateHandler = { [weak self] _ in
            let proxy = CoreRuntime.currentSystemProxyURL()
            Task { @MainActor in
                self?.publishProxy(proxy)
                await self?.onNetworkPathChanged?()
            }
        }
        monitor.start(queue: DispatchQueue(label: "com.versa.mobile.bridge.path"))
        pathMonitor = monitor

        let client = self.client
        let wakeup = self.wakeup
        bridgeTask = Task { [weak self] in
            var attempt = 0
            while !Task.isCancelled {
                do {
                    let socket = try client.bridgeWebSocket()
                    socket.resume()
                    attempt = 0
                    await MainActor.run {
                        guard let self, self.lastProxy == nil else { return }
                        self.publishProxy(CoreRuntime.currentSystemProxyURL(), force: true)
                    }
                    while !Task.isCancelled {
                        let msg = try await socket.receive()
                        if case .string(let text) = msg {
                            Task { @MainActor in
                                guard let self else { return }
                                let reply = await self.handle(text)
                                try? await socket.send(.string(reply))
                            }
                        }
                    }
                    socket.cancel(with: .normalClosure, reason: nil)
                } catch {
                    if Task.isCancelled { break }
                    let backoff = min(Double(1 << min(attempt, 4)), 15.0)
                    attempt += 1
                    await wakeup.wait(seconds: backoff)
                }
            }
        }
    }

    func reconnectNow() {
        Task { await wakeup.reconnectNow() }
        publishProxy(CoreRuntime.currentSystemProxyURL(), force: true)
    }

    func stop() {
        Task { await wakeup.reconnectNow() }
        bridgeTask?.cancel()
        bridgeTask = nil
        pathMonitor?.cancel()
        pathMonitor = nil
        lastProxy = nil
        resetWebView(failing: CancellationError())
    }

    private func publishProxy(_ proxy: String, force: Bool = false) {
        guard force || proxy != lastProxy else { return }
        lastProxy = proxy
        let client = self.client
        Task { [weak self] in
            do {
                try await client.reportProxy(proxy)
            } catch {
                await MainActor.run {
                    if self?.lastProxy == proxy { self?.lastProxy = nil }
                }
            }
        }
    }

    // MARK: - RPC Frame Handling

    func handle(_ frame: String) async -> String {
        let decoder = CoreJSON.decoder()
        guard let req = try? decoder.decode(BridgeRequest.self, from: Data(frame.utf8)) else {
            return Self.encode(BridgeReply(id: "", error: "bad request frame"))
        }
        var reply = BridgeReply(id: req.id)
        do {
            switch req.method {
            case "webview.eval":
                let paramsData = try CoreJSON.encoder().encode(req.params)
                let params = try decoder.decode(WebEvalParams.self, from: paramsData)
                let res = try await serialized { try await self.eval(params) }
                let resData = try CoreJSON.encoder().encode(res)
                reply.result = try decoder.decode(AnyJSON.self, from: resData)
            default:
                throw NativeBridgeError.unsupported(req.method)
            }
        } catch {
            reply.error = error.localizedDescription
        }
        return Self.encode(reply)
    }

    private static func encode(_ reply: BridgeReply) -> String {
        guard let data = try? CoreJSON.encoder().encode(reply) else {
            return #"{"id":"","error":"encode failed"}"#
        }
        return String(decoding: data, as: UTF8.self)
    }

    private func serialized<T: Sendable>(_ operation: @escaping @MainActor () async throws -> T) async throws -> T {
        let previous = evalTail
        let task = Task { @MainActor () async throws -> T in
            await previous?.value
            return try await operation()
        }
        evalTail = Task { _ = try? await task.value }
        return try await task.value
    }

    private func eval(_ params: WebEvalParams) async throws -> WebEvalResult {
        try await withTimeout(ms: max(params.timeoutMs, 1_000)) { @MainActor in
            var value = ""
            for attempt in 0...1 {
                let view = try await self.ensurePage(url: params.url, blank: params.blank)
                let gen = self.navigationGeneration
                do {
                    value = try await Self.evaluateScript(params.js, in: view)
                    break
                } catch {
                    if attempt == 1 || gen == self.navigationGeneration || Task.isCancelled {
                        throw error
                    }
                }
            }
            let cookies = await self.readCookies(for: params.url)
            return WebEvalResult(value: value, cookies: cookies)
        }
    }

    @MainActor
    private final class TimeoutGate<T: Sendable> {
        private var continuation: CheckedContinuation<T, any Error>?

        init(_ continuation: CheckedContinuation<T, any Error>) {
            self.continuation = continuation
        }

        @discardableResult
        func settle(_ result: Result<T, any Error>) -> Bool {
            guard let cont = continuation else { return false }
            continuation = nil
            cont.resume(with: result)
            return true
        }
    }

    private func withTimeout<T: Sendable>(ms: Int, _ operation: @escaping @MainActor () async throws -> T) async throws -> T {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<T, any Error>) in
            let gate = TimeoutGate(cont)
            let work = Task { @MainActor in
                do {
                    gate.settle(.success(try await operation()))
                } catch {
                    gate.settle(.failure(error))
                }
            }
            Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(ms))
                if gate.settle(.failure(NativeBridgeError.timeout(ms))) {
                    work.cancel()
                    self.failPageWaiters(NativeBridgeError.timeout(ms))
                }
            }
        }
    }

    private func ensurePage(url: String, blank: Bool) async throws -> WKWebView {
        let view = ensureWebView()
        let key = (blank ? "blank:" : "live:") + url
        if pageKey == key, !view.isLoading {
            return view
        }
        navigationGeneration += 1
        pageKey = nil
        guard let target = URL(string: url) else {
            throw NativeBridgeError.pageFailed("无效地址：\(url)")
        }
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, any Error>) in
            pageWaiters.append(cont)
            if blank {
                view.loadHTMLString("<!doctype html><html><head></head><body></body></html>", baseURL: target)
            } else {
                view.load(URLRequest(url: target))
            }
        }
        pageKey = key
        return view
    }

    private func ensureWebView() -> WKWebView {
        if let webView { return webView }
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        config.defaultWebpagePreferences.allowsContentJavaScript = true
        let view = WKWebView(frame: CGRect(x: 0, y: 0, width: 1280, height: 800), configuration: config)
        view.customUserAgent = Self.desktopUserAgent
        view.navigationDelegate = self
        self.webView = view
        return view
    }

    private func resetWebView(failing error: any Error) {
        webView?.stopLoading()
        webView?.navigationDelegate = nil
        webView = nil
        pageKey = nil
        failPageWaiters(error)
    }

    private func succeedPageWaiters() {
        let waiters = pageWaiters
        pageWaiters.removeAll()
        waiters.forEach { $0.resume(returning: ()) }
    }

    private func failPageWaiters(_ error: any Error) {
        let waiters = pageWaiters
        pageWaiters.removeAll()
        waiters.forEach { $0.resume(throwing: error) }
    }

    private static func evaluateScript(_ js: String, in view: WKWebView) async throws -> String {
        var expr = js.trimmingCharacters(in: .whitespacesAndNewlines)
        while expr.hasSuffix(";") { expr.removeLast() }
        let body = """
        const __v = await (\(expr));
        if (typeof __v === 'string') return __v;
        if (__v === undefined || __v === null) return '';
        return JSON.stringify(__v);
        """
        let result = try await view.callAsyncJavaScript(body, arguments: [:], in: nil, contentWorld: .page)
        if let str = result as? String { return str }
        if let num = result as? NSNumber { return num.stringValue }
        if let result, JSONSerialization.isValidJSONObject(result),
           let data = try? JSONSerialization.data(withJSONObject: result) {
            return String(decoding: data, as: UTF8.self)
        }
        return ""
    }

    private func readCookies(for rawURL: String) async -> [String] {
        guard let view = webView, let host = URL(string: rawURL)?.host?.lowercased() else { return [] }
        let store = view.configuration.websiteDataStore.httpCookieStore
        let all = await store.allCookies()
        return all.compactMap { cookie in
            var domain = cookie.domain.lowercased()
            while domain.hasPrefix(".") { domain.removeFirst() }
            guard host == domain || host.hasSuffix("." + domain) else { return nil }
            return "\(cookie.name)=\(cookie.value)"
        }
    }

    // MARK: - WKNavigationDelegate

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        succeedPageWaiters()
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error) {
        failPageWaiters(NativeBridgeError.pageFailed(error.localizedDescription))
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: any Error) {
        failPageWaiters(NativeBridgeError.pageFailed(error.localizedDescription))
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        resetWebView(failing: NativeBridgeError.webContentTerminated)
    }
}
