import Foundation
import Observation
import SwiftUI

enum MainTab: String, CaseIterable, Identifiable {
    case browse = "浏览"
    case search = "搜索"
    case history = "历史"
    case settings = "设置"

    var id: String { rawValue }

    var icon: String {
        switch self {
        case .browse: return "square.grid.2x2.fill"
        case .search: return "magnifyingglass"
        case .history: return "clock.arrow.circlepath"
        case .settings: return "gearshape.fill"
        }
    }
}

struct ShortFeedLaunch: Identifiable, Equatable {
    let id = UUID()
    var mode: Mode
    var cards: [MediaCard]
    var startIndex: Int
    var channelId: String
    var nextCursor: String
    var hasMore: Bool
}

struct ReaderLaunch: Identifiable, Equatable {
    let id = UUID()
    var bookId: String
    var itemId: String
    var bookTitle: String
}

struct LongPlayerLaunch: Identifiable, Equatable {
    let id = UUID()
    var card: MediaCard
    var routeId: String = ""
    var episodeIndex: Int? = nil
    var episodeId: String = ""
}

/// Root reactive state container for Versa iOS (`@Observable` on `@MainActor`),
/// coordinating the embedded Go core, event stream, native WKWebView reverse bridge,
/// AVPlayer playback engine, Danmaku/Subtitle engines, and DLNA/AirPlay casting.
@MainActor
@Observable
final class AppStore {
    static let shared = AppStore()

    // MARK: - Core Lifecycle State

    private(set) var runtimeState: CoreRuntimeState = .stopped
    private(set) var client: CoreClient?
    private var eventStream: CoreEventStream?
    private var reverseBridge: NativeReverseBridge?

    // MARK: - Shared Engines

    let player = PlaybackEngine()
    let danmaku = DanmakuController()
    let cast = CastManager()

    // MARK: - Navigation & Mode State

    var selectedTab: MainTab = .browse
    private(set) var modes: [ModeInfo] = Mode.allBuiltins.map { ModeInfo(id: $0) }
    var currentMode: Mode = .tvbox
    private(set) var channels: [ChannelTab] = []
    var selectedChannelId: String = ""
    var activeFilters: [String: String] = [:]

    // MARK: - Browse Feed State

    private(set) var feed = FeedPage()
    private(set) var isFeedLoading = false
    private(set) var isLoadingMore = false
    private(set) var feedError: String?
    private(set) var feedErrorAction: ErrorAction = .none

    // MARK: - Domain Stores

    private(set) var settings = VersaSettings()
    private(set) var authStatus = AuthStatus()
    private(set) var companionStatus = CompanionStatus()
    private(set) var history: [MediaCard] = []
    private(set) var tvboxSources = TVBoxSources()
    private(set) var tvboxPresets: [TVPreset] = []
    private(set) var liveGroups: [LiveGroup] = []
    private(set) var updateInfo: TVUpdate?
    private(set) var lastCrashLog: String?

    // MARK: - Presented Sheets & Modals

    var showModeDeck = false
    var showCastSheet = false
    var showDevHotReloadSheet = false
    var useHybridWebUI: Bool = UserDefaults.standard.object(forKey: "Versa.useHybridWebUI") as? Bool ?? true {
        didSet { UserDefaults.standard.set(useHybridWebUI, forKey: "Versa.useHybridWebUI") }
    }
    var devHotReloadURL: String = UserDefaults.standard.string(forKey: "Versa.devHotReloadURL") ?? "" {
        didSet { UserDefaults.standard.set(devHotReloadURL, forKey: "Versa.devHotReloadURL") }
    }
    var webShellReloadToken = UUID()
    var presentedDetailCard: MediaCard?
    var presentedLongPlayer: LongPlayerLaunch?
    var presentedShortFeed: ShortFeedLaunch?
    var presentedReader: ReaderLaunch?
    var presentedAuthMode: Mode?
    var pendingSearchQuery: String = ""
    var toastMessage: String?

    private var toastTask: Task<Void, Never>?
    private var feedLoadTask: Task<Void, Never>?

    var currentModeInfo: ModeInfo {
        modes.first { $0.id == currentMode } ?? ModeInfo(id: currentMode)
    }

    var hiddenModeSet: Set<Mode> {
        Set(settings.hiddenModes)
    }

    var visibleModeGroups: [(ModeGroup, [ModeInfo])] {
        ModeGroup.groupedModes(from: modes, hidden: hiddenModeSet)
    }

    var palette: VersaPalette {
        VersaPalette.forSettings(settings, accentHex: currentModeInfo.accentColor)
    }

    var preferredColorScheme: ColorScheme? {
        switch settings.theme {
        case "light": return .light
        case "dark", "oled": return .dark
        default: return nil
        }
    }

    // MARK: - Boot & App Lifecycle

    func boot() async {
        guard case .stopped = runtimeState else { return }
        lastCrashLog = CoreRuntime.readLastCrashLog()
        let state = await CoreRuntime.shared.start()
        runtimeState = state
        guard case .running(let endpoint) = state else { return }

        let coreClient = CoreClient(endpoint: endpoint)
        self.client = coreClient
        player.attach(client: coreClient)
        cast.attach(client: coreClient)

        let bridge = NativeReverseBridge(client: coreClient)
        bridge.onNetworkPathChanged = { [weak self] in
            await self?.refreshAfterNetworkChange()
        }
        bridge.start()
        self.reverseBridge = bridge

        let stream = CoreEventStream(client: coreClient)
        await stream.start { [weak self] event in
            await self?.handleCoreEvent(event)
        }
        self.eventStream = stream

        await loadInitialData()
    }

    func handleDidEnterBackground() {
        if !PlaybackEngine.hasActiveBackgroundPlayback && player.isPlaying {
            player.pause()
        }
        guard !PlaybackEngine.hasActiveBackgroundPlayback && !cast.status.active else { return }
        Task {
            await CoreRuntime.shared.suspend()
        }
    }

    func handleWillEnterForeground() {
        guard case .running = runtimeState else { return }
        Task {
            let freshState = await CoreRuntime.shared.resume()
            runtimeState = freshState
            if case .running(let ep) = freshState {
                client?.updateEndpoint(ep)
                reverseBridge?.reconnectNow()
                await eventStream?.reconnectNow()
                await cast.refreshStatus()
            }
        }
    }

    private func refreshAfterNetworkChange() async {
        guard case .running = runtimeState else { return }
        client?.resetLoopbackSession()
        await cast.refreshStatus()
    }

    // MARK: - Initial & Mode Loading

    func loadInitialData() async {
        guard let client else { return }
        async let loadedSettings = try? client.settings()
        async let loadedModes = try? client.modes()
        async let loadedAuth = try? client.authStatus()
        async let loadedCompanion = try? client.companionStatus()
        async let loadedHistory = try? client.history(limit: 80)

        if let s = await loadedSettings {
            applySettingsLocally(s)
        }
        if let m = await loadedModes, !m.isEmpty {
            modes = m
        }
        if let a = await loadedAuth {
            authStatus = a
        }
        if let c = await loadedCompanion {
            companionStatus = c
        }
        if let h = await loadedHistory {
            history = h
        }

        let preferred = settings.defaultMode
        if !hiddenModeSet.contains(preferred), modes.contains(where: { $0.id == preferred }) {
            currentMode = preferred
        } else if let firstVisible = modes.first(where: { !hiddenModeSet.contains($0.id) }) {
            currentMode = firstVisible.id
        }
        await selectMode(currentMode)

        // Android-parity startup: auto-bootstrap built-in + community TVBox sources on first launch,
        // and silently check for Web UI / IPA updates in the background.
        Task { await autoImportDefaultSourcesIfNeeded() }
        Task { await silentStartupUpdateCheck() }
    }

    func autoImportDefaultSourcesIfNeeded() async {
        guard let client else { return }
        await refreshTVBoxSources()
        let key = "Versa.tvboxAutoImportedV1"
        guard tvboxSources.subscriptions.isEmpty, !UserDefaults.standard.bool(forKey: key) else { return }
        UserDefaults.standard.set(true, forKey: key)
        guard !tvboxPresets.isEmpty else { return }

        let fastPresets = tvboxPresets
            .filter { $0.url.lowercased().hasPrefix("builtin://") }
            .sorted { a, _ in !a.url.lowercased().contains("all-sources") }
        var fastAdded = 0
        for p in fastPresets {
            if (try? await client.addSource(TVSourceInput(kind: "sub", name: p.name, url: p.url))) != nil {
                fastAdded += 1
            }
        }
        if fastAdded > 0 {
            await refreshTVBoxSources()
            if currentMode == .tvbox {
                await selectMode(.tvbox)
            }
        }
        await importAllTVBoxPresets(silent: true)
    }

    func importAllTVBoxPresets(silent: Bool = false) async {
        guard let client else { return }
        if tvboxPresets.isEmpty {
            await refreshTVBoxSources()
        }
        let installed = Set(tvboxSources.subscriptions.map { $0.url.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() })
        let pending = tvboxPresets.filter { !installed.contains($0.url.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()) }
        var okCount = 0
        let nonAgg = pending.filter { $0.url.lowercased() != "builtin://all-sources" }
        let agg = pending.first { $0.url.lowercased() == "builtin://all-sources" }
        for p in nonAgg {
            if (try? await client.addSource(TVSourceInput(kind: "sub", name: p.name, url: p.url))) != nil {
                okCount += 1
            }
        }
        if let agg {
            if (try? await client.addSource(TVSourceInput(kind: "sub", name: agg.name, url: agg.url))) != nil {
                okCount += 1
            }
        } else if let allSub = tvboxSources.subscriptions.first(where: { $0.url.lowercased() == "builtin://all-sources" }),
                  tvboxSources.activeSubId != allSub.id {
            try? await client.activateSource(id: allSub.id)
        }
        await refreshTVBoxSources()
        if currentMode == .tvbox {
            await selectMode(.tvbox)
        }
        if !silent {
            showToast(okCount > 0 ? "已导入 \(okCount) 套片源并开启全源聚合" : "全部内置片源已就绪")
        }
    }

    func silentStartupUpdateCheck() async {
        // 1. Silent Web UI hot-update (seamless on next load / idle reload)
        if let status = try? await RemoteUpdateManager.shared.checkForUpdates(),
           status.webUIUpdateAvailable {
            try? await RemoteUpdateManager.shared.applyWebUIUpdate()
        }
        // 2. Silent native IPA version check via Go core CDN manifest
        if let client, let info = try? await client.checkUpdate(), info.newer {
            updateInfo = info
        }
    }

    func selectMode(_ mode: Mode) async {
        currentMode = mode
        selectedChannelId = ""
        activeFilters = [:]
        feed = FeedPage()
        feedError = nil
        feedErrorAction = .none
        channels = []
        guard let client else { return }

        isFeedLoading = true
        do {
            let loadedChannels = try await client.channels(mode: mode)
            channels = loadedChannels
            if let first = loadedChannels.first {
                selectedChannelId = first.id
                await loadChannel(first, refresh: true)
            } else {
                isFeedLoading = false
            }
        } catch let err as CoreError {
            isFeedLoading = false
            feedError = err.detail.message
            feedErrorAction = err.detail.action
        } catch {
            isFeedLoading = false
            feedError = error.localizedDescription
            feedErrorAction = .retry
        }
    }

    func selectChannel(_ tab: ChannelTab) async {
        selectedChannelId = tab.id
        activeFilters = [:]
        await loadChannel(tab, refresh: true)
    }

    func updateFilter(key: String, value: String) async {
        if value.isEmpty {
            activeFilters.removeValue(forKey: key)
        } else {
            activeFilters[key] = value
        }
        guard let tab = channels.first(where: { $0.id == selectedChannelId }) else { return }
        await loadChannel(tab, refresh: true)
    }

    func refreshCurrentFeed() async {
        guard let tab = channels.first(where: { $0.id == selectedChannelId }) else {
            await selectMode(currentMode)
            return
        }
        await loadChannel(tab, refresh: true)
    }

    func loadChannel(_ tab: ChannelTab, refresh: Bool) async {
        guard let client else { return }
        feedLoadTask?.cancel()
        if refresh {
            isFeedLoading = true
            feedError = nil
            feedErrorAction = .none
        }

        if tab.kind == .sources {
            await refreshTVBoxSources()
            isFeedLoading = false
            return
        }
        if tab.kind == .live && currentMode == .tvbox {
            await refreshLiveGroups()
        }

        let mode = currentMode
        let filters = activeFilters
        let task = Task {
            do {
                let page = try await client.feed(mode: mode, channel: tab.id, cursor: "", filter: filters)
                guard !Task.isCancelled, self.currentMode == mode, self.selectedChannelId == tab.id else { return }
                self.feed = page
                self.isFeedLoading = false
                self.feedError = nil
                self.feedErrorAction = .none
            } catch let err as CoreError {
                guard !Task.isCancelled else { return }
                self.isFeedLoading = false
                self.feedError = err.detail.message
                self.feedErrorAction = err.detail.action
            } catch {
                guard !Task.isCancelled else { return }
                self.isFeedLoading = false
                self.feedError = error.localizedDescription
                self.feedErrorAction = .retry
            }
        }
        feedLoadTask = task
        await task.value
    }

    func loadMoreFeedIfNeeded() async {
        guard let client,
              !isFeedLoading,
              !isLoadingMore,
              feed.hasMore,
              !feed.nextCursor.isEmpty else { return }
        isLoadingMore = true
        defer { isLoadingMore = false }
        do {
            let next = try await client.feed(
                mode: currentMode,
                channel: selectedChannelId,
                cursor: feed.nextCursor,
                filter: activeFilters
            )
            var merged = feed
            let existingIDs = Set(merged.items.map(\.stableKey))
            let newItems = next.items.filter { !existingIDs.contains($0.stableKey) }
            merged.items.append(contentsOf: newItems)
            merged.nextCursor = next.nextCursor
            merged.hasMore = next.hasMore && !next.nextCursor.isEmpty
            feed = merged
        } catch {
            showToast(error.localizedDescription)
        }
    }

    // MARK: - Smart Card Routing

    func openCard(_ card: MediaCard, feedContext: [MediaCard] = []) {
        switch card.source {
        case .fanqie:
            presentedDetailCard = card
        case .douyin, .tiktok:
            if card.isLive {
                presentedLongPlayer = LongPlayerLaunch(card: card)
            } else {
                let list = feedContext.isEmpty ? [card] : feedContext
                let idx = list.firstIndex(where: { $0.stableKey == card.stableKey }) ?? 0
                presentedShortFeed = ShortFeedLaunch(
                    mode: card.source,
                    cards: list,
                    startIndex: idx,
                    channelId: selectedChannelId,
                    nextCursor: feed.nextCursor,
                    hasMore: feed.hasMore
                )
            }
        case .live:
            presentedLongPlayer = LongPlayerLaunch(card: card)
        case .hongguo:
            if card.totalEpisodes > 1 || card.aspect == .poster || card.aspect == .portrait {
                presentedDetailCard = card
            } else {
                let list = feedContext.isEmpty ? [card] : feedContext
                let idx = list.firstIndex(where: { $0.stableKey == card.stableKey }) ?? 0
                presentedShortFeed = ShortFeedLaunch(
                    mode: .hongguo,
                    cards: list,
                    startIndex: idx,
                    channelId: selectedChannelId,
                    nextCursor: feed.nextCursor,
                    hasMore: feed.hasMore
                )
            }
        default:
            if card.isLive {
                presentedLongPlayer = LongPlayerLaunch(card: card)
            } else {
                presentedDetailCard = card
            }
        }
    }

    func playCardDirectly(_ card: MediaCard, routeId: String = "", episodeIndex: Int? = nil, episodeId: String = "") {
        if card.source == .hongguo && card.isVertical {
            var launchCard = card
            if let epIdx = episodeIndex { launchCard.episode = epIdx + 1 }
            presentedShortFeed = ShortFeedLaunch(
                mode: .hongguo,
                cards: [launchCard],
                startIndex: 0,
                channelId: selectedChannelId,
                nextCursor: "",
                hasMore: false
            )
            return
        }
        presentedLongPlayer = LongPlayerLaunch(
            card: card,
            routeId: routeId,
            episodeIndex: episodeIndex,
            episodeId: episodeId
        )
    }

    func openReader(bookId: String, itemId: String = "", bookTitle: String = "") {
        presentedReader = ReaderLaunch(bookId: bookId, itemId: itemId, bookTitle: bookTitle)
    }

    // MARK: - Settings, Auth, History, TVBox, Companion, Updates

    func saveSettings(_ updated: VersaSettings) async {
        guard let client else { return }
        do {
            let saved = try await client.saveSettings(updated)
            applySettingsLocally(saved)
            if hiddenModeSet.contains(currentMode),
               let fallback = modes.first(where: { !hiddenModeSet.contains($0.id) }) {
                await selectMode(fallback.id)
            }
        } catch {
            showToast("保存设置失败：\(error.localizedDescription)")
        }
    }

    private func applySettingsLocally(_ s: VersaSettings) {
        settings = s
        player.skipIntroOutro = s.skipIntroOutro
        danmaku.apply(settings: s)
    }

    func refreshAuthStatus() async {
        guard let client else { return }
        if let status = try? await client.authStatus() {
            authStatus = status
        }
        if let updatedModes = try? await client.modes(), !updatedModes.isEmpty {
            modes = updatedModes
        }
    }

    func logout(mode: Mode) async {
        guard let client else { return }
        do {
            try await client.logout(mode: mode)
            await refreshAuthStatus()
            showToast("已退出 \(mode.fallbackLabel) 登录")
        } catch {
            showToast(error.localizedDescription)
        }
    }

    func refreshHistory() async {
        guard let client else { return }
        if let items = try? await client.history(limit: 100) {
            history = items
        }
    }

    func deleteHistoryItem(_ card: MediaCard) async {
        guard let client else { return }
        do {
            try await client.deleteHistory(source: card.source, id: card.id)
            history.removeAll { $0.stableKey == card.stableKey }
        } catch {
            showToast(error.localizedDescription)
        }
    }

    func clearAllHistory() async {
        guard let client else { return }
        do {
            try await client.clearHistory()
            history.removeAll()
            showToast("已清空观看历史")
        } catch {
            showToast(error.localizedDescription)
        }
    }

    func refreshTVBoxSources() async {
        guard let client else { return }
        async let src = try? client.tvboxSources()
        async let pre = try? client.tvboxPresets()
        if let s = await src { tvboxSources = s }
        if let p = await pre { tvboxPresets = p }
    }

    func refreshLiveGroups() async {
        guard let client else { return }
        if let groups = try? await client.liveGroups() {
            liveGroups = groups
        }
    }

    func refreshCompanionStatus() async {
        guard let client else { return }
        if let status = try? await client.companionStatus() {
            companionStatus = status
        }
    }

    func checkForUpdate() async {
        guard let client else { return }
        do {
            updateInfo = try await client.checkUpdate()
            if let info = updateInfo, !info.newer {
                showToast("当前已是最新版本 v\(info.current)")
            }
        } catch {
            showToast(error.localizedDescription)
        }
    }

    func showToast(_ message: String) {
        toastMessage = message
        toastTask?.cancel()
        toastTask = Task {
            try? await Task.sleep(for: .seconds(2.8))
            guard !Task.isCancelled else { return }
            toastMessage = nil
        }
    }

    // MARK: - Core WebSocket Events

    private func handleCoreEvent(_ event: CoreEvent) async {
        switch event {
        case .authUpdated(let mode, let signedIn, let account):
            await refreshAuthStatus()
            if signedIn {
                showToast("\(mode.fallbackLabel) 登录成功" + (account.isEmpty ? "" : "（\(account)）"))
                if presentedAuthMode == mode {
                    presentedAuthMode = nil
                }
                if currentMode == mode {
                    await refreshCurrentFeed()
                }
            }
        case .companionStatus(let paired, let online, let peerName):
            companionStatus.paired = paired
            companionStatus.online = online
            if !peerName.isEmpty { companionStatus.peerName = peerName }
        case .handoff(let card, _, _):
            openCard(card)
        case .remoteSearch(let query, _):
            pendingSearchQuery = query
            selectedTab = .search
        case .remoteOpen(let source, let id, _):
            openCard(MediaCard(source: source, id: id))
        case .sourceAdded(_, let name):
            await refreshTVBoxSources()
            showToast("已添加片源：\(name)")
        case .proxyUpdated(let proxyUrl):
            settings.proxyUrl = proxyUrl
            showToast(proxyUrl.isEmpty ? "代理已清除" : "代理已更新")
        case .toast(let message, _):
            showToast(message)
        case .castState(let status):
            cast.applyEvent(status)
        case .remoteKey, .unknown:
            break
        }
    }
}
