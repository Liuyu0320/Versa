@preconcurrency import AVFoundation
import Foundation
import UniformTypeIdentifiers

/// Proxies AVPlayer loopback (`127.0.0.1` / `localhost` / `[::1]`) requests through
/// a dedicated `URLSession` with `connectionProxyDictionary = [:]`, preventing iOS
/// system proxy apps (Shadowrocket, Surge, Clash, Stash, Quantumult X) from
/// intercepting local `mediaserverd` media traffic.
///
/// Supports streaming byte-range progressive MP4/audio without full-file buffering,
/// plus HLS `.m3u8` playlists (rewriting embedded loopback segment/map/key URIs to
/// the custom scheme so every sub-request also bypasses system proxies).
final class LoopbackAssetResourceLoader: NSObject, AVAssetResourceLoaderDelegate, @unchecked Sendable {
    static let scheme = "versa-loopback"

    private final class PendingRequest {
        let loadingRequest: AVAssetResourceLoadingRequest
        let originalURL: URL
        let task: URLSessionDataTask
        let requestedOffset: Int64
        let requestedLength: Int64
        let requestsAllToEnd: Bool
        let isContentInfoOnly: Bool

        var isPlaylist: Bool
        var playlistData = Data()
        var receivedFromServerOffset: Int64 = 0
        var bytesDelivered: Int64 = 0
        var finished = false

        init(
            loadingRequest: AVAssetResourceLoadingRequest,
            originalURL: URL,
            task: URLSessionDataTask,
            isPlaylist: Bool,
            isContentInfoOnly: Bool,
            requestedOffset: Int64,
            requestedLength: Int64,
            requestsAllToEnd: Bool
        ) {
            self.loadingRequest = loadingRequest
            self.originalURL = originalURL
            self.task = task
            self.isPlaylist = isPlaylist
            self.isContentInfoOnly = isContentInfoOnly
            self.requestedOffset = requestedOffset
            self.requestedLength = requestedLength
            self.requestsAllToEnd = requestsAllToEnd
        }
    }

    private final class SessionDelegateProxy: NSObject, URLSessionDataDelegate, @unchecked Sendable {
        weak var owner: LoopbackAssetResourceLoader?

        func urlSession(
            _ session: URLSession,
            dataTask: URLSessionDataTask,
            didReceive response: URLResponse,
            completionHandler: @escaping (URLSession.ResponseDisposition) -> Void
        ) {
            guard let owner else {
                completionHandler(.cancel)
                return
            }
            owner.handleResponse(for: dataTask, response: response, completionHandler: completionHandler)
        }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
            owner?.handleData(for: dataTask, data: data)
        }

        func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
            owner?.handleComplete(for: task, error: error)
        }
    }

    let queue: DispatchQueue
    private let headers: [String: String]
    private let session: URLSession
    private let delegateProxy: SessionDelegateProxy
    private var activeTasks: [Int: PendingRequest] = [:]
    private var isInvalidated = false

    init(headers: [String: String] = [:]) {
        self.headers = headers
        let serialQueue = DispatchQueue(label: "com.versa.mobile.loopback-loader", qos: .userInitiated)
        self.queue = serialQueue

        let proxy = SessionDelegateProxy()
        self.delegateProxy = proxy

        let opQueue = OperationQueue()
        opQueue.maxConcurrentOperationCount = 1
        opQueue.underlyingQueue = serialQueue

        let config = CoreClient.loopbackConfiguration(.ephemeral)
        config.timeoutIntervalForRequest = 30
        config.httpMaximumConnectionsPerHost = 6
        self.session = URLSession(configuration: config, delegate: proxy, delegateQueue: opQueue)

        super.init()
        proxy.owner = self
    }

    deinit {
        session.invalidateAndCancel()
    }

    func invalidate() {
        queue.async { [weak self] in
            guard let self, !self.isInvalidated else { return }
            self.isInvalidated = true
            let pending = Array(self.activeTasks.values)
            self.activeTasks.removeAll()
            for entry in pending where !entry.finished {
                entry.finished = true
                entry.task.cancel()
            }
            self.session.invalidateAndCancel()
        }
    }

    // MARK: - Factory & URL Helpers

    static func makeAsset(
        for url: URL,
        headers: [String: String],
        forceProxyBypass: Bool
    ) -> (AVURLAsset, LoopbackAssetResourceLoader?) {
        if forceProxyBypass, isLoopbackURL(url), let customURL = customSchemeURL(from: url) {
            let asset = AVURLAsset(url: customURL)
            let loader = LoopbackAssetResourceLoader(headers: headers)
            asset.resourceLoader.setDelegate(loader, queue: loader.queue)
            return (asset, loader)
        }
        var options: [String: Any] = [:]
        if !headers.isEmpty {
            options["AVURLAssetHTTPHeaderFieldsKey"] = headers
        }
        return (AVURLAsset(url: url, options: options), nil)
    }

    static func isLoopbackURL(_ url: URL) -> Bool {
        guard let scheme = url.scheme?.lowercased(),
              scheme == "http" || scheme == Self.scheme else {
            return false
        }
        switch url.host?.lowercased() {
        case "127.0.0.1", "localhost", "::1", "[::1]":
            return true
        default:
            return false
        }
    }

    static func customSchemeURL(from url: URL) -> URL? {
        guard var components = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return nil }
        components.scheme = Self.scheme
        return components.url
    }

    static func originalLoopbackURL(from url: URL) -> URL? {
        guard url.scheme?.lowercased() == Self.scheme,
              var components = URLComponents(url: url, resolvingAgainstBaseURL: false) else {
            return nil
        }
        components.scheme = "http"
        return components.url
    }

    /// Rewrites loopback `http://127.0.0.1...`, `http://[::1]...`, and `http://localhost...`
    /// URLs inside an HLS `.m3u8` playlist to `versa-loopback://...`.
    static func rewritePlaylist(_ body: String) -> String {
        guard !body.isEmpty else { return body }
        let pattern = #"(?i)http://(127\.0\.0\.1|\[::1\]|localhost)(?=[:/]|$)"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return body }
        let range = NSRange(body.startIndex..., in: body)
        return regex.stringByReplacingMatches(in: body, range: range, withTemplate: "\(Self.scheme)://$1")
    }

    static func parseTotalLength(fromContentRange header: String?) -> Int64? {
        guard let header, let slash = header.lastIndex(of: "/") else { return nil }
        let suffix = header[header.index(after: slash)...].trimmingCharacters(in: .whitespaces)
        guard suffix != "*", let length = Int64(suffix), length >= 0 else { return nil }
        return length
    }

    private static func parseRangeStart(fromContentRange header: String?) -> Int64? {
        guard let header else { return nil }
        let trimmed = header.trimmingCharacters(in: .whitespaces)
        let prefix = "bytes "
        guard trimmed.lowercased().hasPrefix(prefix) else { return nil }
        let rest = trimmed.dropFirst(prefix.count)
        guard let dash = rest.firstIndex(of: "-") else { return nil }
        return Int64(rest[..<dash].trimmingCharacters(in: .whitespaces))
    }

    static func contentTypeUTI(mimeType: String?, url: URL) -> String {
        let cleanMime = mimeType?
            .lowercased()
            .split(separator: ";")
            .first
            .map { $0.trimmingCharacters(in: .whitespaces) }

        if let cleanMime, !cleanMime.isEmpty {
            switch cleanMime {
            case "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl":
                return UTType.m3uPlaylist.identifier
            case "video/mp2t":
                return UTType.mpeg2TransportStream.identifier
            case "video/mp4":
                return UTType.mpeg4Movie.identifier
            case "audio/mp4", "audio/x-m4a":
                return UTType.mpeg4Audio.identifier
            case "audio/mpeg":
                return UTType.mp3.identifier
            default:
                if let ut = UTType(mimeType: cleanMime) {
                    return ut.identifier
                }
            }
        }

        let ext = url.pathExtension.lowercased()
        switch ext {
        case "m3u8", "m3u": return UTType.m3uPlaylist.identifier
        case "ts": return UTType.mpeg2TransportStream.identifier
        case "m4s", "mp4": return UTType.mpeg4Movie.identifier
        case "m4a", "aac": return UTType.mpeg4Audio.identifier
        case "mp3": return UTType.mp3.identifier
        default:
            if !ext.isEmpty, let ut = UTType(filenameExtension: ext) {
                return ut.identifier
            }
            return UTType.data.identifier
        }
    }

    private static func isPlaylistResponse(mimeType: String?, url: URL) -> Bool {
        if let mime = mimeType?.lowercased(), mime.contains("mpegurl") {
            return true
        }
        let ext = url.pathExtension.lowercased()
        return ext == "m3u8" || ext == "m3u"
    }

    // MARK: - AVAssetResourceLoaderDelegate

    func resourceLoader(
        _ resourceLoader: AVAssetResourceLoader,
        shouldWaitForLoadingOfRequestedResource loadingRequest: AVAssetResourceLoadingRequest
    ) -> Bool {
        guard !isInvalidated,
              let reqURL = loadingRequest.request.url,
              let originalURL = Self.originalLoopbackURL(from: reqURL) else {
            return false
        }

        let isPlaylistHint = Self.isPlaylistResponse(mimeType: nil, url: originalURL)
        let dataRequest = loadingRequest.dataRequest
        let requestedOffset = dataRequest?.requestedOffset ?? 0
        let requestedLength = Int64(dataRequest?.requestedLength ?? 0)
        let requestsAllToEnd = dataRequest?.requestsAllDataToEndOfResource ?? false
        let isContentInfoOnly = (loadingRequest.contentInformationRequest != nil && dataRequest == nil)

        var httpReq = URLRequest(url: originalURL)
        httpReq.httpMethod = "GET"
        httpReq.cachePolicy = .reloadIgnoringLocalCacheData
        for (k, v) in headers {
            httpReq.setValue(v, forHTTPHeaderField: k)
        }
        if !isPlaylistHint {
            if isContentInfoOnly {
                httpReq.setValue("bytes=0-1", forHTTPHeaderField: "Range")
            } else if dataRequest != nil {
                if requestsAllToEnd || requestedLength <= 0 {
                    httpReq.setValue("bytes=\(requestedOffset)-", forHTTPHeaderField: "Range")
                } else {
                    let end = requestedOffset + requestedLength - 1
                    httpReq.setValue("bytes=\(requestedOffset)-\(end)", forHTTPHeaderField: "Range")
                }
            }
        }

        let task = session.dataTask(with: httpReq)
        let pending = PendingRequest(
            loadingRequest: loadingRequest,
            originalURL: originalURL,
            task: task,
            isPlaylist: isPlaylistHint,
            isContentInfoOnly: isContentInfoOnly,
            requestedOffset: requestedOffset,
            requestedLength: requestedLength,
            requestsAllToEnd: requestsAllToEnd
        )
        activeTasks[task.taskIdentifier] = pending
        task.resume()
        return true
    }

    func resourceLoader(
        _ resourceLoader: AVAssetResourceLoader,
        didCancel loadingRequest: AVAssetResourceLoadingRequest
    ) {
        for (taskId, entry) in activeTasks where entry.loadingRequest === loadingRequest {
            entry.finished = true
            entry.task.cancel()
            activeTasks.removeValue(forKey: taskId)
            break
        }
    }

    // MARK: - URLSession Streaming Bridge

    private func handleResponse(
        for task: URLSessionDataTask,
        response: URLResponse,
        completionHandler: @escaping (URLSession.ResponseDisposition) -> Void
    ) {
        guard let entry = activeTasks[task.taskIdentifier], !entry.finished else {
            completionHandler(.cancel)
            return
        }
        guard let http = response as? HTTPURLResponse else {
            finish(entry: entry, taskId: task.taskIdentifier, error: URLError(.badServerResponse))
            completionHandler(.cancel)
            return
        }
        if !(200..<300).contains(http.statusCode) {
            let err = NSError(
                domain: NSURLErrorDomain,
                code: NSURLErrorBadServerResponse,
                userInfo: [NSLocalizedDescriptionKey: "Loopback HTTP \(http.statusCode)"]
            )
            finish(entry: entry, taskId: task.taskIdentifier, error: err)
            completionHandler(.cancel)
            return
        }

        let mime = http.value(forHTTPHeaderField: "Content-Type") ?? response.mimeType
        let contentRange = http.value(forHTTPHeaderField: "Content-Range")
        let acceptRanges = http.value(forHTTPHeaderField: "Accept-Ranges")?.lowercased() ?? ""
        entry.isPlaylist = entry.isPlaylist || Self.isPlaylistResponse(mimeType: mime, url: entry.originalURL)

        if let rangeStart = Self.parseRangeStart(fromContentRange: contentRange) {
            entry.receivedFromServerOffset = rangeStart
        } else {
            entry.receivedFromServerOffset = 0
        }

        if let info = entry.loadingRequest.contentInformationRequest {
            info.contentType = Self.contentTypeUTI(mimeType: mime, url: entry.originalURL)
            info.isByteRangeAccessSupported = !entry.isPlaylist && (http.statusCode == 206 || acceptRanges.contains("bytes"))
            if !entry.isPlaylist {
                if let total = Self.parseTotalLength(fromContentRange: contentRange) {
                    info.contentLength = total
                } else if http.expectedContentLength > 0 {
                    info.contentLength = http.expectedContentLength
                }
            }
        }

        if entry.isContentInfoOnly && !entry.isPlaylist {
            finish(entry: entry, taskId: task.taskIdentifier, error: nil)
            completionHandler(.cancel)
            return
        }
        completionHandler(.allow)
    }

    private func handleData(for task: URLSessionDataTask, data: Data) {
        guard let entry = activeTasks[task.taskIdentifier], !entry.finished, !data.isEmpty else { return }
        if entry.isPlaylist {
            entry.playlistData.append(data)
            return
        }
        guard let dataRequest = entry.loadingRequest.dataRequest else { return }

        let chunkStart = entry.receivedFromServerOffset
        let chunkEnd = chunkStart + Int64(data.count)
        entry.receivedFromServerOffset = chunkEnd

        let wantStart = entry.requestedOffset + entry.bytesDelivered
        let sliceStart = max(chunkStart, wantStart)
        var sliceEnd = chunkEnd
        if !entry.requestsAllToEnd && entry.requestedLength > 0 {
            let wantEnd = entry.requestedOffset + entry.requestedLength
            sliceEnd = min(sliceEnd, wantEnd)
        }

        if sliceEnd > sliceStart {
            let low = Int(sliceStart - chunkStart)
            let high = Int(sliceEnd - chunkStart)
            let sub = data.subdata(in: low..<high)
            dataRequest.respond(with: sub)
            entry.bytesDelivered += Int64(sub.count)
        }

        if !entry.requestsAllToEnd && entry.requestedLength > 0 && entry.bytesDelivered >= entry.requestedLength {
            finish(entry: entry, taskId: task.taskIdentifier, error: nil)
            task.cancel()
        }
    }

    private func handleComplete(for task: URLSessionTask, error: (any Error)?) {
        guard let entry = activeTasks[task.taskIdentifier], !entry.finished else { return }
        if let error {
            finish(entry: entry, taskId: task.taskIdentifier, error: error)
            return
        }
        if entry.isPlaylist {
            let rawText = String(decoding: entry.playlistData, as: UTF8.self)
            let rewritten = Data(Self.rewritePlaylist(rawText).utf8)
            if let info = entry.loadingRequest.contentInformationRequest {
                info.contentType = UTType.m3uPlaylist.identifier
                info.contentLength = Int64(rewritten.count)
                info.isByteRangeAccessSupported = false
            }
            if let dataRequest = entry.loadingRequest.dataRequest {
                let offset = Int(min(Int64(rewritten.count), max(0, entry.requestedOffset)))
                let end: Int
                if entry.requestsAllToEnd || entry.requestedLength <= 0 {
                    end = rewritten.count
                } else {
                    end = min(rewritten.count, offset + Int(entry.requestedLength))
                }
                if end > offset {
                    dataRequest.respond(with: rewritten.subdata(in: offset..<end))
                }
            }
        }
        finish(entry: entry, taskId: task.taskIdentifier, error: nil)
    }

    private func finish(entry: PendingRequest, taskId: Int, error: (any Error)?) {
        guard !entry.finished else { return }
        entry.finished = true
        activeTasks.removeValue(forKey: taskId)
        if let error {
            entry.loadingRequest.finishLoading(with: error)
        } else {
            entry.loadingRequest.finishLoading()
        }
    }
}
