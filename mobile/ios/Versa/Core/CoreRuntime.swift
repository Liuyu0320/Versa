import CFNetwork
import Foundation
import UIKit
#if canImport(VersaCore)
import VersaCore
#endif

/// Lifecycle state of the embedded in-process Go core (`VersaCore.xcframework`).
enum CoreRuntimeState: Sendable, Equatable {
    case stopped
    case running(CoreEndpoint)
    /// VersaCore.xcframework is not linked into this build (e.g. SwiftUI preview).
    case unavailable
    case failed(String)

    var endpoint: CoreEndpoint? {
        if case .running(let endpoint) = self { return endpoint }
        return nil
    }
}

/// Manages the embedded Go core lifecycle through its six C ABI exports:
/// `VersaCoreStart`, `VersaCoreStop`, `VersaCoreTrim`, `VersaCoreSuspend`,
/// `VersaCoreResume`, and `VersaCoreFreeString`.
actor CoreRuntime {
    static let shared = CoreRuntime()

    private let externalEndpoint: CoreEndpoint?
    private(set) var state: CoreRuntimeState = .stopped
    private var memoryWarningObserver: (any NSObjectProtocol)?
    private var healthTask: Task<CoreRuntimeState, Never>?
    private var resumeTask: Task<CoreRuntimeState, Never>?

    init(externalEndpoint: CoreEndpoint? = nil) {
        self.externalEndpoint = externalEndpoint
    }

    @discardableResult
    func start() async -> CoreRuntimeState {
        if case .running = state { return state }
        if let externalEndpoint {
            state = .running(externalEndpoint)
            await CoverImagePipeline.shared.configure(endpoint: externalEndpoint)
            return state
        }
        #if canImport(VersaCore)
        do {
            let paths = try Self.directories()
            let config = await Self.startConfig()
            let configJSON = String(decoding: try CoreJSON.encoder().encode(config), as: UTF8.self)
            let dataDir = paths.data
            let cacheDir = paths.cache
            let infoJSON: String? = await withCheckedContinuation { continuation in
                DispatchQueue.global(qos: .userInitiated).async {
                    let raw = dataDir.withCString { data in
                        cacheDir.withCString { cache in
                            configJSON.withCString { json in
                                VersaCoreStart(data, cache, json)
                            }
                        }
                    }
                    guard let raw else {
                        continuation.resume(returning: nil)
                        return
                    }
                    let text = String(cString: raw)
                    VersaCoreFreeString(raw)
                    continuation.resume(returning: text)
                }
            }
            guard let infoJSON else {
                state = .failed("内核没有返回启动信息")
                return state
            }
            let endpoint = try CoreJSON.decoder().decode(CoreEndpoint.self, from: Data(infoJSON.utf8))
            if !endpoint.error.isEmpty {
                state = .failed(endpoint.error)
            } else {
                state = .running(endpoint)
                await CoverImagePipeline.shared.configure(endpoint: endpoint)
                observeMemoryWarnings()
            }
        } catch {
            state = .failed(error.localizedDescription)
        }
        return state
        #else
        state = .unavailable
        return state
        #endif
    }

    func stop() async {
        if let memoryWarningObserver {
            NotificationCenter.default.removeObserver(memoryWarningObserver)
            self.memoryWarningObserver = nil
        }
        guard case .running = state else { return }
        #if canImport(VersaCore)
        if externalEndpoint == nil {
            VersaCoreStop()
        }
        #endif
        state = .stopped
        await CoverImagePipeline.shared.configure(endpoint: nil)
    }

    func trim(level: Int) {
        guard case .running = state, externalEndpoint == nil else { return }
        #if canImport(VersaCore)
        VersaCoreTrim(Int32(clamping: level))
        #endif
    }

    /// Drops idle upstream/loopback sockets cleanly before iOS freezes the process.
    func suspend() {
        guard case .running = state, externalEndpoint == nil else { return }
        #if canImport(VersaCore)
        VersaCoreSuspend()
        #endif
    }

    /// Probes and rebinds reclaimed loopback listeners after returning from background.
    @discardableResult
    func resume() async -> CoreRuntimeState {
        if let existing = resumeTask {
            return await existing.value
        }
        let task = Task { await self.performResume() }
        resumeTask = task
        let result = await task.value
        resumeTask = nil
        return result
    }

    /// Single-flight health probe: keeps `.running` when `/api/v1/health` responds
    /// within 1.5s, otherwise invokes `resume()` or `start()`.
    @discardableResult
    func ensureHealthy() async -> CoreRuntimeState {
        if let existing = healthTask {
            return await existing.value
        }
        let task = Task { await self.performEnsureHealthy() }
        healthTask = task
        let result = await task.value
        healthTask = nil
        return result
    }

    private func performResume() async -> CoreRuntimeState {
        if let externalEndpoint {
            state = .running(externalEndpoint)
            await CoverImagePipeline.shared.configure(endpoint: externalEndpoint)
            await CoverImagePipeline.shared.resetLoopbackSession()
            return state
        }
        #if canImport(VersaCore)
        if case .stopped = state {
            let started = await start()
            await CoverImagePipeline.shared.resetLoopbackSession()
            return started
        }
        let infoJSON: String? = await withCheckedContinuation { continuation in
            DispatchQueue.global(qos: .userInitiated).async {
                guard let raw = VersaCoreResume() else {
                    continuation.resume(returning: nil)
                    return
                }
                let text = String(cString: raw)
                VersaCoreFreeString(raw)
                continuation.resume(returning: text)
            }
        }
        guard let infoJSON else {
            state = .failed("内核没有返回恢复信息")
            return state
        }
        do {
            let endpoint = try CoreJSON.decoder().decode(CoreEndpoint.self, from: Data(infoJSON.utf8))
            if !endpoint.error.isEmpty {
                if endpoint.error.lowercased().contains("not running") {
                    state = .stopped
                    let started = await start()
                    await CoverImagePipeline.shared.resetLoopbackSession()
                    return started
                }
                state = .failed(endpoint.error)
            } else {
                state = .running(endpoint)
                await CoverImagePipeline.shared.configure(endpoint: endpoint)
                await CoverImagePipeline.shared.resetLoopbackSession()
                observeMemoryWarnings()
            }
        } catch {
            state = .failed(error.localizedDescription)
        }
        return state
        #else
        state = .unavailable
        return state
        #endif
    }

    private func performEnsureHealthy() async -> CoreRuntimeState {
        switch state {
        case .running(let endpoint):
            if await Self.probeHealth(endpoint: endpoint) {
                return .running(endpoint)
            }
            return await resume()
        case .stopped:
            return await start()
        case .failed:
            return await resume()
        case .unavailable:
            return .unavailable
        }
    }

    private static func probeHealth(endpoint: CoreEndpoint) async -> Bool {
        let trimmed = endpoint.apiBaseUrl.hasSuffix("/") ? String(endpoint.apiBaseUrl.dropLast()) : endpoint.apiBaseUrl
        guard let base = URL(string: trimmed) else { return false }
        let healthURL = base.appending(path: "api/v1/health")
        var request = URLRequest(url: healthURL)
        request.httpMethod = "GET"
        request.timeoutInterval = 1.5
        request.cachePolicy = .reloadIgnoringLocalCacheData
        if !endpoint.token.isEmpty {
            request.setValue("Bearer \(endpoint.token)", forHTTPHeaderField: "Authorization")
        }
        let config = CoreClient.loopbackConfiguration(.ephemeral)
        config.timeoutIntervalForRequest = 1.5
        config.timeoutIntervalForResource = 1.5
        let session = URLSession(configuration: config)
        defer { session.finishTasksAndInvalidate() }
        do {
            let (_, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else { return false }
            return (200..<300).contains(http.statusCode)
        } catch {
            return false
        }
    }

    private func observeMemoryWarnings() {
        guard memoryWarningObserver == nil else { return }
        memoryWarningObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: nil
        ) { [weak self] _ in
            Task {
                await CoverImagePipeline.shared.clearMemoryCache()
                await self?.trim(level: 15)
            }
        }
    }

    // MARK: - Directories & Start Config

    private static func directories() throws -> (data: String, cache: String) {
        let fm = FileManager.default
        let support = try fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
        try fm.setAttributes([.posixPermissions: 0o700], ofItemAtPath: support.path)
        let caches = try fm.url(for: .cachesDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
            .appending(path: "VersaCore", directoryHint: .isDirectory)
        try fm.createDirectory(at: caches, withIntermediateDirectories: true)
        return (support.path, caches.path)
    }

    private static let deviceIDKey = "VersaCore.deviceId"

    private static func startConfig() async -> CoreStartConfig {
        let defaults = UserDefaults.standard
        let deviceID: String
        if let saved = defaults.string(forKey: deviceIDKey), !saved.isEmpty {
            deviceID = saved
        } else {
            deviceID = UUID().uuidString.lowercased()
            defaults.set(deviceID, forKey: deviceIDKey)
        }
        let deviceName = await MainActor.run { UIDevice.current.name }
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "1.0.2"
        return CoreStartConfig(
            deviceId: deviceID,
            deviceName: deviceName,
            appVersion: version + "-ios",
            systemProxy: currentSystemProxyURL(),
            enableRemoteWeb: false
        )
    }

    /// Reads any previous Go crash dump written to Application Support/crash.log.
    static func readLastCrashLog() -> String? {
        guard let paths = try? directories() else { return nil }
        let url = URL(filePath: paths.data).appending(path: "crash.log")
        guard let text = try? String(contentsOf: url, encoding: .utf8) else { return nil }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    // MARK: - System Proxy Inspection

    nonisolated static func currentSystemProxyURL() -> String {
        guard let settings = CFNetworkCopySystemProxySettings()?.takeRetainedValue() as? [String: Any] else {
            return ""
        }
        return proxyURL(fromSystemSettings: settings)
    }

    nonisolated static func proxyURL(fromSystemSettings settings: [String: Any]) -> String {
        if let direct = extractProxyURL(from: settings) {
            return direct
        }
        if let scoped = settings["__SCOPED__"] as? [String: [String: Any]] {
            let orderedKeys = scoped.keys.sorted { lhs, rhs in
                let lhsTunnel = lhs.hasPrefix("utun") || lhs.hasPrefix("ipsec") || lhs.hasPrefix("ppp")
                let rhsTunnel = rhs.hasPrefix("utun") || rhs.hasPrefix("ipsec") || rhs.hasPrefix("ppp")
                if lhsTunnel != rhsTunnel { return lhsTunnel }
                return lhs < rhs
            }
            for key in orderedKeys {
                if let entry = scoped[key], let url = extractProxyURL(from: entry) {
                    return url
                }
            }
        }
        return ""
    }

    nonisolated private static func extractProxyURL(from settings: [String: Any]) -> String? {
        let candidates: [(enableKey: String, hostKey: String, portKey: String, scheme: String)] = [
            (kCFNetworkProxiesHTTPEnable as String, kCFNetworkProxiesHTTPProxy as String, kCFNetworkProxiesHTTPPort as String, "http"),
            ("HTTPSEnable", "HTTPSProxy", "HTTPSPort", "http"),
            ("SOCKSEnable", "SOCKSProxy", "SOCKSPort", "socks5"),
        ]
        for candidate in candidates {
            let enabled = (settings[candidate.enableKey] as? NSNumber)?.boolValue ?? false
            guard enabled, let rawHost = settings[candidate.hostKey] as? String else { continue }
            let host = rawHost.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !host.isEmpty,
                  let port = (settings[candidate.portKey] as? NSNumber)?.intValue,
                  port > 0 else {
                continue
            }
            let bracketed = host.contains(":") && !host.hasPrefix("[") ? "[\(host)]" : host
            return "\(candidate.scheme)://\(bracketed):\(port)"
        }
        return nil
    }
}
