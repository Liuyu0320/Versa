import SwiftUI

struct MainShellView: View {
    @Bindable var store: AppStore
    @Environment(\.horizontalSizeClass) private var hSizeClass

    var body: some View {
        ZStack(alignment: .bottom) {
            contentForRuntime

            if let toast = store.toastMessage {
                Text(toast)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(.ultraThinMaterial, in: Capsule())
                    .overlay(Capsule().stroke(.white.opacity(0.15), lineWidth: 1))
                    .shadow(color: .black.opacity(0.35), radius: 10, y: 4)
                    .padding(.bottom, 76)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .zIndex(99)
            }
        }
        .animation(.spring(duration: 0.28), value: store.toastMessage)
        .sheet(isPresented: $store.showModeDeck) {
            ModeDeckSheet(store: store)
                .presentationDetents([.medium, .large])
                .presentationDragIndicator(.visible)
        }
        .sheet(item: $store.presentedDetailCard) { card in
            NavigationStack {
                DetailView(store: store, card: card)
            }
        }
        .sheet(item: $store.presentedAuthMode) { mode in
            AuthLoginSheet(store: store, mode: mode)
        }
        .sheet(isPresented: $store.showCastSheet) {
            CastControlSheet(
                cast: store.cast,
                activeSession: store.player.session,
                currentPositionSec: Int(store.player.currentSec)
            )
        }
        .sheet(isPresented: $store.showDevHotReloadSheet) {
            DevHotReloadSheet(store: store)
        }
        .fullScreenCover(item: $store.presentedLongPlayer) { launch in
            LongPlayerView(store: store, launch: launch)
        }
        .fullScreenCover(item: $store.presentedShortFeed) { launch in
            ShortFeedView(store: store, launch: launch)
        }
        .fullScreenCover(item: $store.presentedReader) { launch in
            NovelReaderView(store: store, launch: launch)
        }
    }

    @ViewBuilder
    private var contentForRuntime: some View {
        switch store.runtimeState {
        case .stopped:
            VStack(spacing: 16) {
                ProgressView()
                    .controlSize(.large)
                Text("正在启动 Versa 原生内核…")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(store.palette.background.ignoresSafeArea())

        case .failed(let message):
            ContentUnavailableView {
                Label("内核启动失败", systemImage: "exclamationmark.triangle.fill")
            } description: {
                Text(message)
            } actions: {
                Button("重试启动") {
                    Task { await store.boot() }
                }
                .buttonStyle(.borderedProminent)
            }

        case .unavailable:
            ContentUnavailableView(
                "未链接 VersaCore.xcframework",
                systemImage: "shippingbox",
                description: Text("请先运行 scripts/build-ios-core.sh 生成 VersaCore.xcframework 后再编译。")
            )

        case .running:
            if store.useHybridWebUI {
                HybridWebShellView(store: store)
                    .safeAreaInset(edge: .bottom) {
                        floatingStatusBar
                    }
            } else if hSizeClass == .regular {
                iPadShell
            } else {
                iPhoneShell
            }
        }
    }

    private var iPhoneShell: some View {
        TabView(selection: $store.selectedTab) {
            NavigationStack {
                BrowseView(store: store)
            }
            .tabItem { Label(MainTab.browse.rawValue, systemImage: MainTab.browse.icon) }
            .tag(MainTab.browse)

            NavigationStack {
                SearchView(store: store)
            }
            .tabItem { Label(MainTab.search.rawValue, systemImage: MainTab.search.icon) }
            .tag(MainTab.search)

            NavigationStack {
                HistoryView(store: store)
            }
            .tabItem { Label(MainTab.history.rawValue, systemImage: MainTab.history.icon) }
            .tag(MainTab.history)

            NavigationStack {
                SettingsView(store: store)
            }
            .tabItem { Label(MainTab.settings.rawValue, systemImage: MainTab.settings.icon) }
            .tag(MainTab.settings)
        }
        .tint(store.palette.accent)
        .safeAreaInset(edge: .bottom) {
            floatingStatusBar
        }
    }

    private var iPadShell: some View {
        NavigationSplitView {
            List {
                Section("导航") {
                    ForEach(MainTab.allCases) { tab in
                        Button {
                            store.selectedTab = tab
                        } label: {
                            Label(tab.rawValue, systemImage: tab.icon)
                                .fontWeight(store.selectedTab == tab ? .semibold : .regular)
                        }
                        .listRowBackground(store.selectedTab == tab ? store.palette.accent.opacity(0.18) : Color.clear)
                    }
                }

                ForEach(store.visibleModeGroups, id: \.0) { group, items in
                    Section(group.title) {
                        ForEach(items) { info in
                            Button {
                                store.selectedTab = .browse
                                Task { await store.selectMode(info.id) }
                            } label: {
                                HStack(spacing: 10) {
                                    ModeIconView(mode: info.id, accentHex: info.accentColor, size: 22)
                                    Text(info.label)
                                    Spacer()
                                    if info.signedIn {
                                        Circle().fill(.green).frame(width: 7, height: 7)
                                    }
                                }
                            }
                            .listRowBackground(
                                store.selectedTab == .browse && store.currentMode == info.id
                                    ? store.palette.accent.opacity(0.18)
                                    : Color.clear
                            )
                        }
                    }
                }
            }
            .navigationTitle("Versa")
        } detail: {
            NavigationStack {
                switch store.selectedTab {
                case .browse: BrowseView(store: store)
                case .search: SearchView(store: store)
                case .history: HistoryView(store: store)
                case .settings: SettingsView(store: store)
                }
            }
            .safeAreaInset(edge: .bottom) {
                floatingStatusBar
            }
        }
        .tint(store.palette.accent)
    }

    @ViewBuilder
    private var floatingStatusBar: some View {
        VStack(spacing: 6) {
            if store.cast.status.active, let dev = store.cast.status.device {
                HStack(spacing: 10) {
                    Image(systemName: "tv.fill")
                        .foregroundStyle(.blue)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("投屏至 \(dev.name)")
                            .font(.caption.bold())
                        Text(store.cast.status.title.isEmpty ? store.cast.status.transportState : store.cast.status.title)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    Button {
                        Task { await store.cast.togglePlayPause() }
                    } label: {
                        Image(systemName: store.cast.status.transportState.uppercased() == "PLAYING" ? "pause.fill" : "play.fill")
                            .padding(6)
                    }
                    Button {
                        Task { await store.cast.stopCast() }
                    } label: {
                        Image(systemName: "xmark")
                            .padding(6)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 14))
                .padding(.horizontal, 12)
                .onTapGesture {
                    store.showCastSheet = true
                }
            }

            if let session = store.player.session,
               session.isAudioOnly || store.player.continuesInBackground,
               store.presentedLongPlayer == nil {
                HStack(spacing: 10) {
                    CoverImageView(url: session.cover, source: session.source, cornerRadius: 8)
                        .frame(width: 38, height: 38)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(session.title)
                            .font(.caption.weight(.semibold))
                            .lineLimit(1)
                        Text(session.author.isEmpty ? session.source.fallbackLabel : session.author)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    Button {
                        store.player.togglePlayPause()
                    } label: {
                        Image(systemName: store.player.isPlaying ? "pause.fill" : "play.fill")
                            .font(.body)
                            .padding(8)
                    }
                    Button {
                        store.player.stop()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.caption)
                            .padding(8)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 14))
                .padding(.horizontal, 12)
                .onTapGesture {
                    if let card = store.player.activeCard {
                        store.presentedLongPlayer = LongPlayerLaunch(card: card)
                    }
                }
            }
        }
        .padding(.bottom, 4)
    }
}

/// Grouped platform switcher matching Versa desktop's categorized mode menu.
struct ModeDeckSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Bindable var store: AppStore

    private let columns = [GridItem(.adaptive(minimum: 84, maximum: 112), spacing: 12)]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    ForEach(store.visibleModeGroups, id: \.0) { group, items in
                        VStack(alignment: .leading, spacing: 10) {
                            Text(group.title)
                                .font(.footnote.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .padding(.horizontal, 4)

                            LazyVGrid(columns: columns, spacing: 12) {
                                ForEach(items) { info in
                                    let isSelected = info.id == store.currentMode
                                    Button {
                                        dismiss()
                                        Task { await store.selectMode(info.id) }
                                    } label: {
                                        VStack(spacing: 8) {
                                            ZStack(alignment: .topTrailing) {
                                                ModeIconView(mode: info.id, accentHex: info.accentColor, size: 42)
                                                if info.signedIn {
                                                    Circle()
                                                        .fill(.green)
                                                        .frame(width: 9, height: 9)
                                                        .overlay(Circle().stroke(.black.opacity(0.6), lineWidth: 1))
                                                        .offset(x: 2, y: -2)
                                                }
                                            }
                                            Text(info.label)
                                                .font(.caption.weight(isSelected ? .bold : .medium))
                                                .lineLimit(1)
                                        }
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 10)
                                        .background(
                                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                                .fill(isSelected ? (Color(hexString: info.accentColor) ?? .blue).opacity(0.18) : Color(.secondarySystemGroupedBackground))
                                        )
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                                .stroke(isSelected ? (Color(hexString: info.accentColor) ?? .blue) : .clear, lineWidth: 1.5)
                                        )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                    }
                }
                .padding()
            }
            .navigationTitle("切换平台")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                }
            }
        }
    }
}
