import Foundation
import SwiftUI
import WebKit

/// Full-screen Hybrid WKWebView host that renders Versa's hot-reloadable Web UI
/// while delegating hardware video playback (`AVPlayer`), vertical short feeds,
/// novel TTS reading, WebView cookie login, and DLNA/AirPlay casting to native Swift.
struct HybridWebShellView: View {
    @Bindable var store: AppStore
    @State private var loadError: String?

    private var targetURL: URL? {
        let dev = store.devHotReloadURL.trimmingCharacters(in: .whitespacesAndNewlines)
        if !dev.isEmpty, let url = URL(string: dev) {
            return url
        }
        return RemoteUpdateManager.activeWebUIIndexURL()
    }

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.ignoresSafeArea()

            if let url = targetURL {
                HybridWebViewRepresentable(
                    store: store,
                    url: url,
                    reloadToken: store.webShellReloadToken,
                    onError: { msg in loadError = msg },
                    onLoaded: { loadError = nil }
                )
                .ignoresSafeArea(.container, edges: .bottom)
            } else {
                ContentUnavailableView {
                    Label("未找到内置 Web UI", systemImage: "globe.badge.chevron.backward")
                } description: {
                    Text("请配置 Windows 局域网热重载地址，或切换至纯原生界面。")
                } actions: {
                    HStack(spacing: 12) {
                        Button("配置热重载") { store.showDevHotReloadSheet = true }
                            .buttonStyle(.borderedProminent)
                        Button("切纯原生 UI") { store.useHybridWebUI = false }
                            .buttonStyle(.bordered)
                    }
                }
            }

            if let err = loadError {
                VStack(spacing: 12) {
                    Text("Web UI 加载失败")
                        .font(.headline)
                        .foregroundStyle(.white)
                    Text(err)
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.8))
                        .multilineTextAlignment(.center)
                    HStack(spacing: 10) {
                        Button("重试") {
                            loadError = nil
                            store.webShellReloadToken = UUID()
                        }
                        .buttonStyle(.borderedProminent)
                        Button("热更设置") {
                            store.showDevHotReloadSheet = true
                        }
                        .buttonStyle(.bordered)
                        Button("切纯原生") {
                            store.useHybridWebUI = false
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(20)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
                .padding(24)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            if !store.devHotReloadURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Button {
                    store.showDevHotReloadSheet = true
                } label: {
                    Label("DEV", systemImage: "bolt.fill")
                        .font(.caption2.bold())
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(.orange.opacity(0.9), in: Capsule())
                        .foregroundStyle(.white)
                }
                .padding(.top, 6)
                .padding(.trailing, 12)
            }
        }
    }
}

/// Developer sheet for configuring Windows LAN hot-reload URL and switching UI shells.
struct DevHotReloadSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Bindable var store: AppStore

    @State private var urlDraft = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("界面引擎模式") {
                    Toggle("启用热更新 Web UI 壳", isOn: $store.useHybridWebUI)
                    Text("开启后浏览/搜索/详情/设置由 Web UI 渲染，可在 Windows 上秒级热更；视频播放（AVPlayer 硬解/后台听/PiP）、DLNA/AirPlay 投屏、扫码登录仍由原生 Swift 承载。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Section("Windows 局域网秒级热重载") {
                    TextField("http://192.168.x.x:5173", text: $urlDraft)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)

                    HStack {
                        Button("保存并立即连接") {
                            store.devHotReloadURL = urlDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                            store.useHybridWebUI = true
                            store.webShellReloadToken = UUID()
                            dismiss()
                        }
                        .buttonStyle(.borderedProminent)

                        Spacer()

                        Button("恢复内置离线包", role: .destructive) {
                            urlDraft = ""
                            store.devHotReloadURL = ""
                            store.webShellReloadToken = UUID()
                            dismiss()
                        }
                    }

                    Text("在 Windows 仓库根目录运行 .\\scripts\\dev-ios-webui.ps1，将控制台打印的局域网地址填到上方即可实现保存即刷新。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Section("快捷操作") {
                    Button {
                        store.webShellReloadToken = UUID()
                        dismiss()
                    } label: {
                        Label("强制刷新当前 Web UI", systemImage: "arrow.clockwise")
                    }

                    Button {
                        store.useHybridWebUI = false
                        dismiss()
                    } label: {
                        Label("切换回纯原生 SwiftUI 界面", systemImage: "swift")
                    }
                }
            }
            .navigationTitle("开发与热更新")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { dismiss() }
                }
            }
            .onAppear {
                urlDraft = store.devHotReloadURL
            }
        }
    }
}

// MARK: - WKWebView + window.VersaNative JS Bridge

private struct HybridWebViewRepresentable: UIViewRepresentable {
    let store: AppStore
    let url: URL
    let reloadToken: UUID
    let onError: (String) -> Void
    let onLoaded: () -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(store: store, onError: onError, onLoaded: onLoaded)
    }

    func makeUIView(context: Context) -> WKWebView {
        let contentController = WKUserContentController()
        contentController.add(context.coordinator, name: "versaBridge")
        contentController.addUserScript(
            WKUserScript(source: Self.bootstrapJS(endpoint: store.client?.endpoint), injectionTime: .atDocumentStart, forMainFrameOnly: true)
        )

        let config = WKWebViewConfiguration()
        config.userContentController = contentController
        config.allowsInlineMediaPlayback = true
        config.defaultWebpagePreferences.allowsContentJavaScript = true

        let webView = WKWebView(frame: .zero, configuration: config)
        webView.isOpaque = false
        webView.backgroundColor = .black
        webView.scrollView.backgroundColor = webView.backgroundColor
        webView.navigationDelegate = context.coordinator
        context.coordinator.webView = webView
        context.coordinator.load(url: url, token: reloadToken)
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {
        context.coordinator.loadIfNeeded(url: url, token: reloadToken)
    }

    private static func bootstrapJS(endpoint: CoreEndpoint?) -> String {
        let ep = endpoint ?? CoreEndpoint()
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0.2"
        let infoDict: [String: String] = [
            "apiBaseUrl": ep.apiBaseUrl,
            "mediaBaseUrl": ep.mediaBaseUrl,
            "token": ep.token,
            "version": version,
            "webUIBuild": RemoteUpdateManager.currentWebUIBuildId(),
            "platform": "ios",
        ]
        let infoJSON = (try? JSONSerialization.data(withJSONObject: infoDict))
            .map { String(decoding: $0, as: UTF8.self) } ?? "{}"

        return """
        (function() {
          window.__VERSA_CORE__ = \(infoJSON);
          const pending = new Map();
          let seq = 1;
          window.__versaBridgeResolve = function(id, ok, payload) {
            const entry = pending.get(id);
            if (!entry) return;
            pending.delete(id);
            if (ok) entry.resolve(payload);
            else entry.reject(new Error(typeof payload === 'string' ? payload : (payload && payload.message) || 'Bridge error'));
          };
          function callNative(action, payload) {
            return new Promise((resolve, reject) => {
              const id = 'cb_' + (seq++);
              pending.set(id, { resolve, reject });
              window.webkit.messageHandlers.versaBridge.postMessage({ id, action, payload: payload || {} });
            });
          }
          window.VersaNative = {
            info: () => window.__VERSA_CORE__,
            api: (method, path, body) => callNative('api', {
              method: method || 'GET',
              path: path,
              body: body === undefined || body === null ? '' : (typeof body === 'string' ? body : JSON.stringify(body))
            }),
            openCard: (card, feedContext) => callNative('openCard', { card, feedContext: feedContext || [] }),
            playDirect: (card, routeId, episodeIndex, episodeId) => callNative('playDirect', {
              card, routeId: routeId || '', episodeIndex: episodeIndex ?? 0, episodeId: episodeId || ''
            }),
            openReader: (bookId, itemId, bookTitle) => callNative('openReader', {
              bookId, itemId: itemId || '', bookTitle: bookTitle || ''
            }),
            openAuth: (mode) => callNative('openAuth', { mode }),
            openCast: () => callNative('openCast', {}),
            openDevSettings: () => callNative('openDevSettings', {}),
            setShellMode: (mode) => callNative('setShellMode', { mode }),
            checkUpdate: () => callNative('checkUpdate', {}),
            applyWebUIUpdate: () => callNative('applyWebUIUpdate', {}),
            rollbackWebUI: () => callNative('rollbackWebUI', {}),
            openURL: (url) => callNative('openURL', { url }),
            imageUrl: (rawUrl, source) => {
              if (!rawUrl) return '';
              const c = window.__VERSA_CORE__;
              if (!c || !c.apiBaseUrl) return rawUrl;
              if (rawUrl.startsWith(c.apiBaseUrl)) {
                return rawUrl.includes('token=') ? rawUrl : rawUrl + (rawUrl.includes('?') ? '&' : '?') + 'token=' + encodeURIComponent(c.token);
              }
              return c.apiBaseUrl + '/api/v1/image?url=' + encodeURIComponent(rawUrl) + '&source=' + encodeURIComponent(source || '') + '&token=' + encodeURIComponent(c.token);
            }
          };
        })();
        """
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
        let store: AppStore
        let onError: (String) -> Void
        let onLoaded: () -> Void
        weak var webView: WKWebView?

        private var lastURL: URL?
        private var lastToken: UUID?

        init(store: AppStore, onError: @escaping (String) -> Void, onLoaded: @escaping () -> Void) {
            self.store = store
            self.onError = onError
            self.onLoaded = onLoaded
        }

        func loadIfNeeded(url: URL, token: UUID) {
            if lastURL != url || lastToken != token {
                load(url: url, token: token)
            }
        }

        func load(url: URL, token: UUID) {
            lastURL = url
            lastToken = token
            guard let webView else { return }
            if url.isFileURL {
                webView.loadFileURL(url, allowingReadAccessTo: url.deletingLastPathComponent())
            } else {
                var req = URLRequest(url: url)
                req.cachePolicy = .reloadIgnoringLocalCacheData
                webView.load(req)
            }
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            onLoaded()
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error) {
            onError(error.localizedDescription)
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: any Error) {
            onError(error.localizedDescription)
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard let body = message.body as? [String: Any],
                  let id = body["id"] as? String,
                  let action = body["action"] as? String else { return }
            let payloadObj = body["payload"] as? [String: Any] ?? [:]
            let payloadData = (try? JSONSerialization.data(withJSONObject: payloadObj)) ?? Data("{}".utf8)

            Task { @MainActor [weak self] in
                guard let self else { return }
                await self.handleBridgeCall(id: id, action: action, payloadData: payloadData)
            }
        }

        private func handleBridgeCall(id: String, action: String, payloadData: Data) async {
            let payload = (try? JSONSerialization.jsonObject(with: payloadData) as? [String: Any]) ?? [:]
            do {
                switch action {
                case "api":
                    guard let client = store.client else {
                        throw CoreError(status: 0, detail: ErrorDetail(code: "no_core", message: "内核未启动"))
                    }
                    let method = payload["method"] as? String ?? "GET"
                    let path = payload["path"] as? String ?? "/api/v1/health"
                    let bodyStr = payload["body"] as? String
                    let rawJSON = try await client.rawAPI(method: method, path: path, bodyJSON: bodyStr)
                    resolveJS(id: id, ok: true, rawJSON: rawJSON.isEmpty ? "null" : rawJSON)

                case "openCard":
                    if let cardObj = payload["card"],
                       let data = try? JSONSerialization.data(withJSONObject: cardObj),
                       let card = try? CoreJSON.decoder().decode(MediaCard.self, from: data) {
                        var ctx: [MediaCard] = []
                        if let listObj = payload["feedContext"],
                           let listData = try? JSONSerialization.data(withJSONObject: listObj),
                           let decoded = try? CoreJSON.decoder().decode([MediaCard].self, from: listData) {
                            ctx = decoded
                        }
                        store.openCard(card, feedContext: ctx)
                    }
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "playDirect":
                    if let cardObj = payload["card"],
                       let data = try? JSONSerialization.data(withJSONObject: cardObj),
                       let card = try? CoreJSON.decoder().decode(MediaCard.self, from: data) {
                        let routeId = payload["routeId"] as? String ?? ""
                        let epIdx = payload["episodeIndex"] as? Int
                        let epId = payload["episodeId"] as? String ?? ""
                        store.playCardDirectly(card, routeId: routeId, episodeIndex: epIdx, episodeId: epId)
                    }
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "openReader":
                    let bookId = payload["bookId"] as? String ?? ""
                    let itemId = payload["itemId"] as? String ?? ""
                    let title = payload["bookTitle"] as? String ?? ""
                    store.openReader(bookId: bookId, itemId: itemId, bookTitle: title)
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "openAuth":
                    if let modeRaw = payload["mode"] as? String, !modeRaw.isEmpty {
                        store.presentedAuthMode = Mode(rawValue: modeRaw)
                    }
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "openCast":
                    store.showCastSheet = true
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "openDevSettings":
                    store.showDevHotReloadSheet = true
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "setShellMode":
                    let mode = payload["mode"] as? String ?? "web"
                    store.useHybridWebUI = (mode != "native")
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "checkUpdate":
                    let status = try await RemoteUpdateManager.shared.checkForUpdates()
                    let data = try JSONEncoder().encode(status)
                    resolveJS(id: id, ok: true, rawJSON: String(decoding: data, as: UTF8.self))

                case "applyWebUIUpdate":
                    try await RemoteUpdateManager.shared.applyWebUIUpdate()
                    store.webShellReloadToken = UUID()
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "rollbackWebUI":
                    try await RemoteUpdateManager.shared.rollbackWebUI()
                    store.webShellReloadToken = UUID()
                    resolveJS(id: id, ok: true, rawJSON: "true")

                case "openURL":
                    if let urlStr = payload["url"] as? String, let target = URL(string: urlStr) {
                        await UIApplication.shared.open(target)
                    }
                    resolveJS(id: id, ok: true, rawJSON: "true")

                default:
                    resolveJS(id: id, ok: false, rawJSON: "\"unknown action: \(action)\"")
                }
            } catch {
                let escaped = (try? JSONSerialization.data(withJSONObject: [error.localizedDescription]))
                    .map { String(String(decoding: $0, as: UTF8.self).dropFirst().dropLast()) } ?? "\"error\""
                resolveJS(id: id, ok: false, rawJSON: escaped)
            }
        }

        private func resolveJS(id: String, ok: Bool, rawJSON: String) {
            let js = "window.__versaBridgeResolve && window.__versaBridgeResolve(\"\(id)\", \(ok ? "true" : "false"), \(rawJSON));"
            webView?.evaluateJavaScript(js, completionHandler: nil)
        }
    }
}
