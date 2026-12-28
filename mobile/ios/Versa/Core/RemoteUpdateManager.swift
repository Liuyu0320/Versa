import CryptoKit
import Foundation

struct RemoteWebUIFile: Codable, Sendable {
    var path: String
    var url: String
    var sha256: String
}

struct RemoteWebUIManifest: Codable, Sendable {
    var version: String
    var buildId: String
    var publishedAt: String
    var notes: String
    var mirrors: [String]?
    var files: [RemoteWebUIFile]
}

struct RemoteUpdateStatus: Codable, Sendable {
    var repo: String
    var currentAppVersion: String
    var latestAppVersion: String
    var appUpdateAvailable: Bool
    var currentWebUIBuild: String
    var latestWebUIBuild: String
    var webUIUpdateAvailable: Bool
    var usingRemoteWebUI: Bool
    var releaseNotes: String
    var ipaDownloadUrl: String
}

private struct GitHubReleaseResponse: Decodable {
    struct Asset: Decodable {
        let name: String
        let browser_download_url: String
    }
    let tag_name: String?
    let name: String?
    let body: String?
    let html_url: String?
    let assets: [Asset]?
}

/// Manages GitHub Releases remote update checks (both OTA Web UI hot-updates and
/// native IPA shell version detection) with China-mainland concurrent CDN mirror
/// racing, SHA-256 verification, and atomic swap.
actor RemoteUpdateManager {
    static let shared = RemoteUpdateManager()

    static let defaultRepo = "Liuyu0320/Versa"
    private static let repoKey = "Versa.updateRepo"

    private static let defaultMirrors: [String] = [
        "https://edgeone.gh-proxy.org/",
        "https://gh-proxy.com/",
        "https://gh-proxy.org/",
        "https://hk.gh-proxy.com/",
        "https://ghproxy.cn/",
        "https://wget.la/",
        "https://ghproxy.net/",
    ]

    private var cachedManifest: RemoteWebUIManifest?

    nonisolated static var githubRepo: String {
        get {
            let saved = UserDefaults.standard.string(forKey: repoKey)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return saved.isEmpty ? defaultRepo : saved
        }
        set {
            UserDefaults.standard.set(newValue.trimmingCharacters(in: .whitespacesAndNewlines), forKey: repoKey)
        }
    }

    nonisolated static var appVersion: String {
        (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String) ?? "1.0.2"
    }

    nonisolated static func remoteWebUIDirectory() -> URL {
        let fm = FileManager.default
        let base = (try? fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true))
            ?? fm.temporaryDirectory
        return base.appendingPathComponent("Versa/WebUI-Remote", isDirectory: true)
    }

    nonisolated static func activeWebUIIndexURL() -> URL? {
        let remoteIndex = remoteWebUIDirectory().appendingPathComponent("index.html")
        if FileManager.default.fileExists(atPath: remoteIndex.path) {
            return remoteIndex
        }
        return Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "WebUI")
    }

    nonisolated static func isUsingRemoteWebUI() -> Bool {
        let remoteIndex = remoteWebUIDirectory().appendingPathComponent("index.html")
        return FileManager.default.fileExists(atPath: remoteIndex.path)
    }

    nonisolated static func currentWebUIBuildId() -> String {
        let remoteManifest = remoteWebUIDirectory().appendingPathComponent("webui-manifest.json")
        if let data = try? Data(contentsOf: remoteManifest),
           let decoded = try? JSONDecoder().decode(RemoteWebUIManifest.self, from: data),
           !decoded.buildId.isEmpty {
            return decoded.buildId
        }
        if let bundled = Bundle.main.url(forResource: "webui-manifest", withExtension: "json", subdirectory: "WebUI"),
           let data = try? Data(contentsOf: bundled),
           let decoded = try? JSONDecoder().decode(RemoteWebUIManifest.self, from: data),
           !decoded.buildId.isEmpty {
            return decoded.buildId
        }
        return "bundled-\(appVersion)"
    }

    private func fetchManifestViaMirrors(repo: String, currentApp: String) async -> RemoteWebUIManifest? {
        let raw = "https://raw.githubusercontent.com/\(repo)/main/releases/ios-webui.json"
        var candidates: [String] = Self.defaultMirrors.map { $0 + raw }
        candidates.append("https://jsd.onmicrosoft.cn/gh/\(repo)@main/releases/ios-webui.json")
        candidates.append("https://fastly.jsdelivr.net/gh/\(repo)@main/releases/ios-webui.json")
        candidates.append("https://cdn.jsdelivr.net/gh/\(repo)@main/releases/ios-webui.json")
        candidates.append(raw)

        return await withTaskGroup(of: RemoteWebUIManifest?.self) { group in
            for urlStr in candidates {
                group.addTask {
                    guard let url = URL(string: urlStr) else { return nil }
                    var req = URLRequest(url: url)
                    req.timeoutInterval = 8
                    req.cachePolicy = .reloadIgnoringLocalCacheData
                    req.setValue("Versa-iOS/\(currentApp)", forHTTPHeaderField: "User-Agent")
                    guard let (data, resp) = try? await URLSession.shared.data(for: req),
                          let http = resp as? HTTPURLResponse,
                          (200..<300).contains(http.statusCode),
                          let decoded = try? JSONDecoder().decode(RemoteWebUIManifest.self, from: data),
                          !decoded.files.isEmpty else {
                        return nil
                    }
                    return decoded
                }
            }
            for await result in group {
                if let valid = result {
                    group.cancelAll()
                    return valid
                }
            }
            return nil
        }
    }

    func checkForUpdates() async throws -> RemoteUpdateStatus {
        let repo = Self.githubRepo
        let currentApp = Self.appVersion
        let currentBuild = Self.currentWebUIBuildId()
        let usingRemote = Self.isUsingRemoteWebUI()

        // Channel 1: fast concurrent domestic CDN manifest race (releases/ios-webui.json).
        var fetchedManifest = await fetchManifestViaMirrors(repo: repo, currentApp: currentApp)

        // Channel 2: GitHub Releases API fallback (also discovers native .ipa asset).
        var release: GitHubReleaseResponse?
        if let apiURL = URL(string: "https://api.github.com/repos/\(repo)/releases/tags/ios-latest") {
            var req = URLRequest(url: apiURL)
            req.timeoutInterval = fetchedManifest != nil ? 4 : 15
            req.cachePolicy = .reloadIgnoringLocalCacheData
            req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
            req.setValue("Versa-iOS/\(currentApp)", forHTTPHeaderField: "User-Agent")
            if let (data, resp) = try? await URLSession.shared.data(for: req),
               let http = resp as? HTTPURLResponse,
               (200..<300).contains(http.statusCode) {
                release = try? JSONDecoder().decode(GitHubReleaseResponse.self, from: data)
            }
        }

        let assets = release?.assets ?? []
        if fetchedManifest == nil {
            let manifestURLString = assets.first(where: { $0.name == "webui-manifest.json" })?.browser_download_url
                ?? "https://github.com/\(repo)/releases/download/ios-latest/webui-manifest.json"
            if let mURL = URL(string: manifestURLString) {
                var mReq = URLRequest(url: mURL)
                mReq.timeoutInterval = 15
                mReq.cachePolicy = .reloadIgnoringLocalCacheData
                mReq.setValue("Versa-iOS/\(currentApp)", forHTTPHeaderField: "User-Agent")
                if let (mData, mResp) = try? await URLSession.shared.data(for: mReq),
                   let http = mResp as? HTTPURLResponse,
                   (200..<300).contains(http.statusCode) {
                    fetchedManifest = try? JSONDecoder().decode(RemoteWebUIManifest.self, from: mData)
                }
            }
        }
        self.cachedManifest = fetchedManifest

        let ipaAsset = assets.first(where: { $0.name.hasSuffix(".ipa") })
        let latestApp = Self.extractVersion(from: ipaAsset?.name) ?? fetchedManifest?.version ?? currentApp
        let appNewer = Self.compareVersions(latestApp, currentApp) > 0

        let latestBuild = fetchedManifest?.buildId ?? currentBuild
        let webUINewer = fetchedManifest != nil && !latestBuild.isEmpty && latestBuild != currentBuild

        let notes = [fetchedManifest?.notes, release?.body]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first(where: { !$0.isEmpty }) ?? ""

        return RemoteUpdateStatus(
            repo: repo,
            currentAppVersion: currentApp,
            latestAppVersion: latestApp,
            appUpdateAvailable: appNewer,
            currentWebUIBuild: currentBuild,
            latestWebUIBuild: latestBuild,
            webUIUpdateAvailable: webUINewer,
            usingRemoteWebUI: usingRemote,
            releaseNotes: notes,
            ipaDownloadUrl: ipaAsset?.browser_download_url ?? release?.html_url ?? "https://github.com/\(repo)/releases/tag/ios-latest"
        )
    }

    private func downloadVerifiedFile(_ file: RemoteWebUIFile, mirrors: [String]) async throws -> Data {
        var candidates: [String] = []
        if !file.sha256.isEmpty {
            let pool = (mirrors.isEmpty ? Self.defaultMirrors : mirrors)
            for m in pool {
                let prefix = m.hasSuffix("/") ? m : (m + "/")
                candidates.append(prefix + file.url)
            }
        }
        candidates.append(file.url)

        var lastErr: Error = NSError(domain: "VersaUpdate", code: 3, userInfo: [NSLocalizedDescriptionKey: "下载失败：\(file.path)"])
        for urlStr in candidates {
            guard let url = URL(string: urlStr) else { continue }
            var req = URLRequest(url: url)
            req.timeoutInterval = 20
            req.cachePolicy = .reloadIgnoringLocalCacheData
            do {
                let (data, resp) = try await URLSession.shared.data(for: req)
                guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
                    continue
                }
                if !file.sha256.isEmpty {
                    let digest = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
                    guard digest.lowercased() == file.sha256.lowercased() else {
                        lastErr = NSError(domain: "VersaUpdate", code: 4, userInfo: [NSLocalizedDescriptionKey: "文件校验失败：\(file.path)"])
                        continue
                    }
                }
                return data
            } catch {
                lastErr = error
            }
        }
        throw lastErr
    }

    func applyWebUIUpdate() async throws {
        if cachedManifest == nil {
            _ = try await checkForUpdates()
        }
        guard let manifest = cachedManifest, !manifest.files.isEmpty else {
            throw NSError(domain: "VersaUpdate", code: 1, userInfo: [NSLocalizedDescriptionKey: "未获取到远程 Web UI 清单"])
        }

        let fm = FileManager.default
        let remoteDir = Self.remoteWebUIDirectory()
        let parentDir = remoteDir.deletingLastPathComponent()
        try fm.createDirectory(at: parentDir, withIntermediateDirectories: true)

        let stagingDir = parentDir.appendingPathComponent("WebUI-Staging-\(UUID().uuidString)", isDirectory: true)
        try fm.createDirectory(at: stagingDir, withIntermediateDirectories: true)
        defer { try? fm.removeItem(at: stagingDir) }

        let mirrors = manifest.mirrors ?? Self.defaultMirrors
        for file in manifest.files {
            guard !file.path.isEmpty,
                  !file.path.contains(".."),
                  !file.path.hasPrefix("/") else {
                throw NSError(domain: "VersaUpdate", code: 2, userInfo: [NSLocalizedDescriptionKey: "无效的文件路径：\(file.path)"])
            }
            let data = try await downloadVerifiedFile(file, mirrors: mirrors)
            let dst = stagingDir.appendingPathComponent(file.path)
            try fm.createDirectory(at: dst.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: dst, options: .atomic)
        }

        let manifestData = try JSONEncoder().encode(manifest)
        try manifestData.write(to: stagingDir.appendingPathComponent("webui-manifest.json"), options: .atomic)

        if fm.fileExists(atPath: remoteDir.path) {
            try fm.removeItem(at: remoteDir)
        }
        try fm.moveItem(at: stagingDir, to: remoteDir)
    }

    func rollbackWebUI() throws {
        let fm = FileManager.default
        let remoteDir = Self.remoteWebUIDirectory()
        if fm.fileExists(atPath: remoteDir.path) {
            try fm.removeItem(at: remoteDir)
        }
    }

    private static func extractVersion(from filename: String?) -> String? {
        guard let name = filename else { return nil }
        let pattern = #"(\d+\.\d+\.\d+)"#
        guard let regex = try? NSRegularExpression(pattern: pattern),
              let match = regex.firstMatch(in: name, range: NSRange(name.startIndex..., in: name)),
              let range = Range(match.range(at: 1), in: name) else {
            return nil
        }
        return String(name[range])
    }

    private static func compareVersions(_ lhs: String, _ rhs: String) -> Int {
        let a = lhs.split(separator: ".").compactMap { Int($0) }
        let b = rhs.split(separator: ".").compactMap { Int($0) }
        let count = max(a.count, b.count)
        for i in 0..<count {
            let av = i < a.count ? a[i] : 0
            let bv = i < b.count ? b[i] : 0
            if av != bv { return av < bv ? -1 : 1 }
        }
        return 0
    }
}
