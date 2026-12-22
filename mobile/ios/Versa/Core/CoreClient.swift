import Foundation
import UIKit

/// Typed error returned by the local Go core HTTP API.
struct CoreError: LocalizedError, Sendable, Equatable {
    let status: Int
    let detail: ErrorDetail

    var errorDescription: String? {
        detail.message.isEmpty ? "HTTP \(status)" : detail.message
    }
}

/// Wakeup signal that lets foreground/network transitions immediately interrupt
/// WebSocket reconnect backoff sleeps.
actor CoreSocketWakeup {
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func wait(seconds: TimeInterval) async {
        await withTaskGroup(of: Void.self) { group in
            group.addTask {
                try? await Task.sleep(for: .seconds(seconds))
            }
            group.addTask {
                await self.registerWaiter()
            }
            await group.next()
            group.cancelAll()
        }
    }

    private func registerWaiter() async {
        await withCheckedContinuation { (cont: CheckedContinuation<Void, Never>) in
            waiters.append(cont)
        }
    }

    func reconnectNow() {
        let pending = waiters
        waiters.removeAll()
        for cont in pending {
            cont.resume()
        }
    }
}

/// Typed client for the embedded Go core's loopback HTTP & WebSocket API (`127.0.0.1`).
/// All requests bypass iOS system proxies (`connectionProxyDictionary = [:]`) and
/// transparently recover via `CoreRuntime.ensureHealthy()` if iOS reclaimed loopback sockets.
final class CoreClient: @unchecked Sendable {
    private let lock = NSLock()
    private var _endpoint: CoreEndpoint
    private var _session: URLSession
    private let runtime: CoreRuntime?

    var endpoint: CoreEndpoint {
        lock.withLock { _endpoint }
    }

    init(endpoint: CoreEndpoint, runtime: CoreRuntime? = .shared) {
        self._endpoint = endpoint
        self._session = URLSession(configuration: Self.loopbackConfiguration(.ephemeral))
        self.runtime = runtime
    }

    deinit {
        lock.withLock { _session }.invalidateAndCancel()
    }

    func updateEndpoint(_ endpoint: CoreEndpoint) {
        let oldSession: URLSession = lock.withLock {
            _endpoint = endpoint
            let old = _session
            _session = URLSession(configuration: Self.loopbackConfiguration(.ephemeral))
            return old
        }
        oldSession.finishTasksAndInvalidate()
    }

    func resetLoopbackSession() {
        let oldSession: URLSession = lock.withLock {
            let old = _session
            _session = URLSession(configuration: Self.loopbackConfiguration(.ephemeral))
            return old
        }
        oldSession.finishTasksAndInvalidate()
    }

    /// URLSessionConfiguration that strictly bypasses iOS VPN / HTTP system proxies
    /// so loopback requests to `127.0.0.1` never get hijacked by Shadowrocket/Surge/Clash.
    nonisolated static func loopbackConfiguration(_ base: URLSessionConfiguration) -> URLSessionConfiguration {
        let cfg = (base.copy() as? URLSessionConfiguration) ?? .ephemeral
        cfg.connectionProxyDictionary = [:]
        cfg.timeoutIntervalForRequest = 45
        cfg.timeoutIntervalForResource = 120
        cfg.waitsForConnectivity = false
        cfg.httpMaximumConnectionsPerHost = 12
        return cfg
    }

    func isCoreURL(_ url: URL) -> Bool {
        let ep = endpoint
        guard let api = URL(string: ep.apiBaseUrl) else { return false }
        return url.host == api.host && url.port == api.port
    }

    func imageURL(for raw: String, source: Mode) -> URL? {
        guard !raw.isEmpty, let parsed = URL(string: raw) else { return nil }
        if isCoreURL(parsed) { return parsed }
        return buildURL(
            v1("image"),
            query: [
                URLQueryItem(name: "url", value: raw),
                URLQueryItem(name: "source", value: source.rawValue),
            ]
        )
    }

    // MARK: - Health & Updates

    func health() async throws -> Health {
        try await request("GET", v1("health"))
    }

    func checkUpdate() async throws -> TVUpdate {
        try await request("GET", v1("update"))
    }

    func updateDownload() async throws -> TVDownload {
        try await request("GET", v1("update", "download"))
    }

    func startUpdateDownload(asset: String) async throws -> TVDownload {
        try await request("POST", v1("update", "download"), body: ["asset": asset])
    }

    func cancelUpdateDownload() async throws -> TVDownload {
        try await request("DELETE", v1("update", "download"))
    }

    // MARK: - Modes & Browsing

    func modes() async throws -> [ModeInfo] {
        let resp: ModesResponse = try await request("GET", v1("modes"))
        return resp.modes
    }

    func channels(mode: Mode) async throws -> [ChannelTab] {
        let resp: ChannelsResponse = try await request("GET", v1("modes", mode.rawValue, "channels"))
        return resp.channels
    }

    func feed(mode: Mode, channel: String, cursor: String = "", filter: [String: String] = [:]) async throws -> FeedPage {
        try await request(
            "GET",
            v1("modes", mode.rawValue, "feed"),
            query: [
                URLQueryItem(name: "channel", value: channel),
                URLQueryItem(name: "cursor", value: cursor),
                URLQueryItem(name: "filter", value: Self.encodeFilter(filter)),
            ]
        )
    }

    func detail(card: MediaCard) async throws -> Detail {
        let siteKey = card.extra["siteKey"]?.stringValue ?? ""
        let extraStr: String
        if card.extra.isEmpty {
            extraStr = ""
        } else if let data = try? CoreJSON.encoder().encode(card.extra) {
            extraStr = String(decoding: data, as: UTF8.self)
        } else {
            extraStr = ""
        }
        return try await request(
            "GET",
            v1("modes", card.source.rawValue, "detail"),
            query: [
                URLQueryItem(name: "id", value: card.id),
                URLQueryItem(name: "siteKey", value: siteKey),
                URLQueryItem(name: "extra", value: extraStr),
            ]
        )
    }

    func comments(mode: Mode, id: String, cursor: String = "") async throws -> CommentPage {
        try await request(
            "GET",
            v1("modes", mode.rawValue, "comments"),
            query: [
                URLQueryItem(name: "id", value: id),
                URLQueryItem(name: "cursor", value: cursor),
            ]
        )
    }

    // MARK: - Search

    func search(query: String, mode: Mode?, cursor: String = "") async throws -> SearchResponse {
        try await request(
            "GET",
            v1("search"),
            query: [
                URLQueryItem(name: "q", value: query),
                URLQueryItem(name: "mode", value: mode?.rawValue ?? "all"),
                URLQueryItem(name: "cursor", value: cursor),
            ]
        )
    }

    func suggest(query: String, mode: Mode) async throws -> SuggestResponse {
        try await request(
            "GET",
            v1("search", "suggest"),
            query: [
                URLQueryItem(name: "q", value: query),
                URLQueryItem(name: "mode", value: mode.rawValue),
            ]
        )
    }

    func deleteRecentSearch(query: String = "") async throws {
        try await requestVoid(
            "DELETE",
            v1("search", "recent"),
            query: [URLQueryItem(name: "q", value: query)]
        )
    }

    // MARK: - Playback, Danmaku & Subtitles

    func play(_ req: PlayRequest) async throws -> PlaySession {
        try await request("POST", v1("play"), body: req)
    }

    func reportProgress(_ report: ProgressReport) async throws {
        try await requestVoid("POST", v1("play", "progress"), body: report)
    }

    func interact(_ req: InteractRequest) async throws -> PlayActions {
        try await request("POST", v1("play", "interact"), body: req)
    }

    func danmaku(endpoint pathOrURL: String, segment: Int) async throws -> [DanmakuItem] {
        guard let resolved = resolve(pathOrURL),
              var comps = URLComponents(url: resolved, resolvingAgainstBaseURL: true) else {
            return []
        }
        var items = comps.queryItems ?? []
        items.removeAll { $0.name == "seg" }
        items.append(URLQueryItem(name: "seg", value: String(segment)))
        comps.queryItems = items
        guard let finalURL = comps.url else { return [] }
        let page: DanmakuPage = try await executeDecoded("GET", url: finalURL, rawBody: nil)
        return page.items
    }

    func subtitleText(from pathOrURL: String) async throws -> String {
        guard let resolved = resolve(pathOrURL) else { return "" }
        let data = try await executeRaw("GET", url: resolved, rawBody: nil)
        return String(decoding: data, as: UTF8.self)
    }

    func danmakuWebSocket(wsEndpoint: String) throws -> URLSessionWebSocketTask {
        guard let resolved = resolve(wsEndpoint) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效的弹幕地址"))
        }
        return makeWebSocketTask(url: resolved)
    }

    // MARK: - Hub History

    func history(limit: Int = 80) async throws -> [MediaCard] {
        let resp: HistoryResponse = try await request(
            "GET",
            v1("hub", "history"),
            query: [URLQueryItem(name: "limit", value: String(limit))]
        )
        return resp.items
    }

    func deleteHistory(source: Mode, id: String) async throws {
        try await requestVoid(
            "DELETE",
            v1("hub", "history"),
            query: [
                URLQueryItem(name: "source", value: source.rawValue),
                URLQueryItem(name: "id", value: id),
            ]
        )
    }

    func clearHistory(source: Mode? = nil) async throws {
        var q: [URLQueryItem] = []
        if let source { q.append(URLQueryItem(name: "source", value: source.rawValue)) }
        try await requestVoid("DELETE", v1("hub", "history"), query: q)
    }

    // MARK: - TVBox Sources, Presets, Disk & Live

    func tvboxSources() async throws -> TVBoxSources {
        try await request("GET", v1("tvbox", "sources"))
    }

    func tvboxPresets() async throws -> [TVPreset] {
        let resp: TVPresetsResponse = try await request("GET", v1("tvbox", "presets"))
        return resp.presets
    }

    func addSource(_ input: TVSourceInput) async throws -> TVSourceAdded {
        try await request("POST", v1("tvbox", "sources"), body: input)
    }

    func deleteSource(id: String, kind: String) async throws {
        try await requestVoid(
            "DELETE",
            v1("tvbox", "sources", id),
            query: [URLQueryItem(name: "kind", value: kind)]
        )
    }

    func activateSource(id: String) async throws {
        let empty: [String: String] = [:]
        try await requestVoid("POST", v1("tvbox", "sources", id, "activate"), body: empty)
    }

    func diskList(sourceId: String, path: String) async throws -> [DiskEntry] {
        let resp: DiskListing = try await request(
            "GET",
            v1("tvbox", "disk", "list"),
            query: [
                URLQueryItem(name: "sourceId", value: sourceId),
                URLQueryItem(name: "path", value: path),
            ]
        )
        return resp.entries
    }

    func liveGroups() async throws -> [LiveGroup] {
        let resp: LiveGroups = try await request("GET", v1("tvbox", "live", "groups"))
        return resp.groups
    }

    // MARK: - Fanqie Reader

    func readChapter(book: String, item: String = "") async throws -> ReadChapter {
        try await request(
            "GET",
            v1("fanqie", "chapter"),
            query: [
                URLQueryItem(name: "book", value: book),
                URLQueryItem(name: "item", value: item),
            ]
        )
    }

    func saveReadProgress(_ progress: ReadProgress) async throws {
        try await requestVoid("POST", v1("fanqie", "progress"), body: progress)
    }

    // MARK: - Auth

    func authStatus() async throws -> AuthStatus {
        try await request("GET", v1("auth", "status"))
    }

    func qrStart(mode: Mode) async throws -> QRStart {
        let empty: [String: String] = [:]
        return try await request("POST", v1("auth", mode.rawValue, "qr", "start"), body: empty)
    }

    func qrPoll(mode: Mode, sessionId: String) async throws -> QRPoll {
        try await request(
            "GET",
            v1("auth", mode.rawValue, "qr", "poll"),
            query: [URLQueryItem(name: "sessionId", value: sessionId)]
        )
    }

    func importAuth(mode: Mode, cookies: [WebAuthCookie]) async throws -> AuthModeStatus {
        try await request("POST", v1("auth", mode.rawValue, "import"), body: cookies)
    }

    func importAuthRaw(mode: Mode, rawText: String) async throws -> AuthModeStatus {
        guard let url = buildURL(v1("auth", mode.rawValue, "import")) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无法构造认证地址"))
        }
        return try await executeDecoded("POST", url: url, rawBody: Data(rawText.utf8))
    }

    func logout(mode: Mode) async throws {
        let empty: [String: String] = [:]
        try await requestVoid("POST", v1("auth", mode.rawValue, "logout"), body: empty)
    }

    // MARK: - Settings & Native Proxy

    func settings() async throws -> VersaSettings {
        try await request("GET", v1("settings"))
    }

    func saveSettings(_ settings: VersaSettings) async throws -> VersaSettings {
        try await request("PUT", v1("settings"), body: settings)
    }

    func reportProxy(_ proxyUrl: String) async throws {
        try await requestVoid("POST", v1("native", "proxy"), body: ProxyUpdate(proxyUrl: proxyUrl))
    }

    // MARK: - Desktop Companion

    func discoverCompanions() async throws -> [CompanionPeer] {
        let resp: CompanionPeers = try await request("GET", v1("companion", "discover"))
        return resp.peers
    }

    func pair(_ req: PairRequest) async throws -> PairResult {
        try await request("POST", v1("companion", "pair"), body: req)
    }

    func companionStatus() async throws -> CompanionStatus {
        try await request("GET", v1("companion", "status"))
    }

    func companionSync() async throws {
        let empty: [String: String] = [:]
        try await requestVoid("POST", v1("companion", "sync"), body: empty)
    }

    func unpair() async throws {
        try await requestVoid("DELETE", v1("companion", "pair"))
    }

    // MARK: - LAN TV Cast (DLNA / UPnP)

    func castDevices(localIp: String = "") async throws -> [CastDevice] {
        var q: [URLQueryItem] = []
        if !localIp.isEmpty { q.append(URLQueryItem(name: "localIp", value: localIp)) }
        let resp: CastDevicesResponse = try await request("GET", v1("cast", "devices"), query: q)
        return resp.devices
    }

    func castProbe(location: String) async throws -> CastDevice {
        try await request("POST", v1("cast", "probe"), body: CastProbeRequest(location: location))
    }

    func castStatus() async throws -> CastStatus {
        try await request("GET", v1("cast", "status"))
    }

    func uploadCastAsset(data: Data, contentType: String) async throws -> CastAssetResponse {
        guard let url = buildURL(v1("cast", "asset")) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效投屏资源地址"))
        }
        return try await executeDecoded("POST", url: url, rawBody: data, contentType: contentType)
    }

    func castStart(_ req: CastStartRequest) async throws -> CastStatus {
        try await request("POST", v1("cast", "start"), body: req)
    }

    func castControl(_ req: CastControlRequest) async throws -> CastStatus {
        try await request("POST", v1("cast", "control"), body: req)
    }

    func castStop() async throws -> CastStatus {
        let empty: [String: String] = [:]
        return try await request("POST", v1("cast", "stop"), body: empty)
    }

    // MARK: - Raw Bridge Proxy for Hybrid Web UI

    /// Executes an arbitrary `/api/v1/*` request on behalf of the Hybrid Web UI
    /// through the loopback-only, proxy-bypassed `URLSession`.
    func rawAPI(method: String, path: String, bodyJSON: String? = nil) async throws -> String {
        guard let url = resolve(path) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效请求路径：\(path)"))
        }
        let bodyData = bodyJSON.flatMap { $0.isEmpty ? nil : Data($0.utf8) }
        let data = try await executeRaw(method.uppercased(), url: url, rawBody: bodyData)
        return String(decoding: data, as: UTF8.self)
    }

    // MARK: - WebSockets

    func eventsWebSocket() throws -> URLSessionWebSocketTask {
        guard let url = buildURL(v1("events")) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效事件流地址"))
        }
        return makeWebSocketTask(url: url)
    }

    func bridgeWebSocket() throws -> URLSessionWebSocketTask {
        guard let url = buildURL(v1("native", "bridge")) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效反向桥地址"))
        }
        return makeWebSocketTask(url: url)
    }

    private func makeWebSocketTask(url: URL) -> URLSessionWebSocketTask {
        let ep = endpoint
        var comps = URLComponents(url: url, resolvingAgainstBaseURL: true)
        if comps?.scheme == "http" { comps?.scheme = "ws" }
        if comps?.scheme == "https" { comps?.scheme = "wss" }
        let wsURL = comps?.url ?? url
        var req = URLRequest(url: wsURL)
        if !ep.token.isEmpty {
            req.setValue("Bearer \(ep.token)", forHTTPHeaderField: "Authorization")
        }
        let session = lock.withLock { _session }
        return session.webSocketTask(with: req)
    }

    // MARK: - Plumbing

    private func v1(_ segments: String...) -> [String] {
        ["api", "v1"] + segments
    }

    private func buildURL(_ pathSegments: [String], query: [URLQueryItem] = []) -> URL? {
        let ep = endpoint
        let trimmed = ep.apiBaseUrl.hasSuffix("/") ? String(ep.apiBaseUrl.dropLast()) : ep.apiBaseUrl
        guard var url = URL(string: trimmed) else { return nil }
        for seg in pathSegments {
            url.append(component: seg)
        }
        guard var comps = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return url }
        if !query.isEmpty {
            comps.queryItems = query
        }
        return comps.url
    }

    private func resolve(_ pathOrURL: String) -> URL? {
        if pathOrURL.hasPrefix("http://") || pathOrURL.hasPrefix("https://") || pathOrURL.hasPrefix("ws://") || pathOrURL.hasPrefix("wss://") {
            return URL(string: pathOrURL)
        }
        let trimmed = endpoint.apiBaseUrl.hasSuffix("/") ? String(endpoint.apiBaseUrl.dropLast()) : endpoint.apiBaseUrl
        guard let base = URL(string: trimmed) else { return nil }
        return URL(string: pathOrURL, relativeTo: base)?.absoluteURL
    }

    private func request<T: Decodable>(
        _ method: String,
        _ pathSegments: [String],
        query: [URLQueryItem] = []
    ) async throws -> T {
        guard let url = buildURL(pathSegments, query: query) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效请求地址"))
        }
        return try await executeDecoded(method, url: url, rawBody: nil)
    }

    private func request<B: Encodable, T: Decodable>(
        _ method: String,
        _ pathSegments: [String],
        query: [URLQueryItem] = [],
        body: B
    ) async throws -> T {
        guard let url = buildURL(pathSegments, query: query) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效请求地址"))
        }
        let encoded = try CoreJSON.encoder().encode(body)
        return try await executeDecoded(method, url: url, rawBody: encoded)
    }

    private func requestVoid(
        _ method: String,
        _ pathSegments: [String],
        query: [URLQueryItem] = []
    ) async throws {
        guard let url = buildURL(pathSegments, query: query) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效请求地址"))
        }
        _ = try await executeRaw(method, url: url, rawBody: nil)
    }

    private func requestVoid<B: Encodable>(
        _ method: String,
        _ pathSegments: [String],
        query: [URLQueryItem] = [],
        body: B
    ) async throws {
        guard let url = buildURL(pathSegments, query: query) else {
            throw CoreError(status: 0, detail: ErrorDetail(code: "bad_url", message: "无效请求地址"))
        }
        let encoded = try CoreJSON.encoder().encode(body)
        _ = try await executeRaw(method, url: url, rawBody: encoded)
    }

    private func executeDecoded<T: Decodable>(
        _ method: String,
        url: URL,
        rawBody: Data?,
        contentType: String = "application/json; charset=utf-8"
    ) async throws -> T {
        let data = try await executeRaw(method, url: url, rawBody: rawBody, contentType: contentType)
        let payload = data.isEmpty ? Data("{}".utf8) : data
        return try CoreJSON.decoder().decode(T.self, from: payload)
    }

    private func executeRaw(
        _ method: String,
        url: URL,
        rawBody: Data?,
        contentType: String = "application/json; charset=utf-8",
        allowRetry: Bool = true
    ) async throws -> Data {
        var req = URLRequest(url: url)
        req.httpMethod = method
        let ep = endpoint
        if isCoreURL(url), !ep.token.isEmpty {
            req.setValue("Bearer \(ep.token)", forHTTPHeaderField: "Authorization")
        }
        if let rawBody {
            req.httpBody = rawBody
            req.setValue(contentType, forHTTPHeaderField: "Content-Type")
        } else if method != "GET" {
            req.httpBody = Data()
        }

        let session = lock.withLock { _session }
        do {
            let (data, response) = try await session.data(for: req)
            guard let http = response as? HTTPURLResponse else {
                throw CoreError(status: 0, detail: ErrorDetail(code: "io", message: "未收到内核响应"))
            }
            if !(200..<300).contains(http.statusCode) {
                let decoded = (try? CoreJSON.decoder().decode(ErrorBody.self, from: data))?.error
                let detail = (decoded?.message.isEmpty == false)
                    ? decoded!
                    : ErrorDetail(code: decoded?.code ?? "http_\(http.statusCode)", message: "HTTP \(http.statusCode)", action: decoded?.action ?? .none)
                throw CoreError(status: http.statusCode, detail: detail)
            }
            return data
        } catch let err as CoreError {
            throw err
        } catch {
            if allowRetry, let runtime, isLoopbackTransportError(error) {
                if case .running(let fresh) = await runtime.ensureHealthy() {
                    let oldBase = ep.apiBaseUrl
                    updateEndpoint(fresh)
                    let retriedURL = rewriteBaseURL(url, from: oldBase, to: fresh.apiBaseUrl) ?? url
                    return try await executeRaw(method, url: retriedURL, rawBody: rawBody, contentType: contentType, allowRetry: false)
                }
            }
            throw error
        }
    }

    private func isLoopbackTransportError(_ error: any Error) -> Bool {
        let ns = error as NSError
        guard ns.domain == NSURLErrorDomain else { return false }
        switch ns.code {
        case NSURLErrorCannotConnectToHost,
             NSURLErrorNetworkConnectionLost,
             NSURLErrorNotConnectedToInternet,
             NSURLErrorTimedOut,
             NSURLErrorCannotFindHost:
            return true
        default:
            return false
        }
    }

    private func rewriteBaseURL(_ url: URL, from oldBase: String, to newBase: String) -> URL? {
        let oldTrimmed = oldBase.hasSuffix("/") ? String(oldBase.dropLast()) : oldBase
        let newTrimmed = newBase.hasSuffix("/") ? String(newBase.dropLast()) : newBase
        guard url.absoluteString.hasPrefix(oldTrimmed) else { return nil }
        return URL(string: newTrimmed + url.absoluteString.dropFirst(oldTrimmed.count))
    }

    static func encodeFilter(_ filter: [String: String]) -> String {
        filter
            .filter { !$0.value.isEmpty }
            .sorted { $0.key < $1.key }
            .compactMap { key, value in
                guard let k = key.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
                      let v = value.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) else { return nil }
                return "\(k)=\(v)"
            }
            .joined(separator: "&")
    }
}

// MARK: - Event Stream Loop

actor CoreEventStream {
    private let client: CoreClient
    private let wakeup = CoreSocketWakeup()
    private var task: Task<Void, Never>?

    init(client: CoreClient) {
        self.client = client
    }

    func start(onEvent: @escaping @Sendable (CoreEvent) async -> Void) {
        guard task == nil else { return }
        let client = self.client
        let wakeup = self.wakeup
        task = Task {
            var attempt = 0
            while !Task.isCancelled {
                do {
                    let socket = try client.eventsWebSocket()
                    socket.resume()
                    attempt = 0
                    while !Task.isCancelled {
                        let msg = try await socket.receive()
                        if case .string(let text) = msg {
                            await onEvent(CoreEvent.parse(text))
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

    func reconnectNow() async {
        await wakeup.reconnectNow()
    }

    func stop() {
        task?.cancel()
        task = nil
    }
}

// MARK: - Cover Image Cache Pipeline

/// Memory + disk image loader routed through the core's `/api/v1/image` proxy
/// with native HEIC support and loopback proxy bypass.
actor CoverImagePipeline {
    static let shared = CoverImagePipeline()

    private let memoryCache = NSCache<NSString, UIImage>()
    private var endpoint: CoreEndpoint?
    private var session: URLSession
    private var inFlight: [URL: Task<UIImage?, Never>] = [:]

    init() {
        memoryCache.countLimit = 180
        memoryCache.totalCostLimit = 48 * 1024 * 1024
        let cfg = CoreClient.loopbackConfiguration(.default)
        cfg.urlCache = URLCache(memoryCapacity: 16 * 1024 * 1024, diskCapacity: 96 * 1024 * 1024)
        cfg.requestCachePolicy = .returnCacheDataElseLoad
        self.session = URLSession(configuration: cfg)
    }

    func configure(endpoint: CoreEndpoint?) {
        self.endpoint = endpoint
    }

    func resetLoopbackSession() {
        session.finishTasksAndInvalidate()
        let cfg = CoreClient.loopbackConfiguration(.default)
        cfg.urlCache = URLCache(memoryCapacity: 16 * 1024 * 1024, diskCapacity: 96 * 1024 * 1024)
        cfg.requestCachePolicy = .returnCacheDataElseLoad
        self.session = URLSession(configuration: cfg)
    }

    func clearMemoryCache() {
        memoryCache.removeAllObjects()
    }

    func image(for rawURL: String, source: Mode) async -> UIImage? {
        guard !rawURL.isEmpty else { return nil }
        guard let targetURL = resolvedURL(raw: rawURL, source: source) else { return nil }
        let cacheKey = targetURL.absoluteString as NSString
        if let cached = memoryCache.object(forKey: cacheKey) {
            return cached
        }
        if let existing = inFlight[targetURL] {
            return await existing.value
        }

        let currentEndpoint = self.endpoint
        let currentSession = self.session
        let task = Task<UIImage?, Never> {
            var req = URLRequest(url: targetURL)
            req.setValue("image/heic,image/heif,image/webp,image/jpeg,image/png,*/*", forHTTPHeaderField: "Accept")
            if let ep = currentEndpoint, !ep.token.isEmpty, targetURL.absoluteString.hasPrefix(ep.apiBaseUrl) {
                req.setValue("Bearer \(ep.token)", forHTTPHeaderField: "Authorization")
            }
            guard let (data, resp) = try? await currentSession.data(for: req),
                  let http = resp as? HTTPURLResponse,
                  (200..<300).contains(http.statusCode),
                  let img = UIImage(data: data) else {
                return nil
            }
            return img
        }
        inFlight[targetURL] = task
        let img = await task.value
        inFlight.removeValue(forKey: targetURL)
        if let img {
            let cost = Int(img.size.width * img.size.height * img.scale * img.scale * 4)
            memoryCache.setObject(img, forKey: cacheKey, cost: max(cost, 1))
        }
        return img
    }

    private func resolvedURL(raw: String, source: Mode) -> URL? {
        guard let parsed = URL(string: raw) else { return nil }
        guard let ep = endpoint, !ep.apiBaseUrl.isEmpty else { return parsed }
        if raw.hasPrefix(ep.apiBaseUrl) { return parsed }
        let trimmed = ep.apiBaseUrl.hasSuffix("/") ? String(ep.apiBaseUrl.dropLast()) : ep.apiBaseUrl
        guard var comps = URLComponents(string: trimmed + "/api/v1/image") else { return parsed }
        comps.queryItems = [
            URLQueryItem(name: "url", value: raw),
            URLQueryItem(name: "source", value: source.rawValue),
        ]
        return comps.url ?? parsed
    }
}
