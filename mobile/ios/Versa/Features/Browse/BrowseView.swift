import SwiftUI

struct BrowseView: View {
    @Bindable var store: AppStore
    @Environment(\.horizontalSizeClass) private var hSizeClass

    private var selectedTab: ChannelTab? {
        store.channels.first { $0.id == store.selectedChannelId }
    }

    var body: some View {
        VStack(spacing: 0) {
            if !store.channels.isEmpty {
                channelStrip
            }

            if selectedTab?.kind == .sources {
                TVBoxSourcesView(store: store)
            } else if selectedTab?.kind == .disk {
                TVBoxDiskBrowserView(store: store)
            } else if selectedTab?.kind == .live && store.currentMode == .tvbox && !store.liveGroups.isEmpty {
                TVBoxLiveChannelsView(store: store)
            } else {
                feedBody
            }
        }
        .background(store.palette.background.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button {
                    store.showModeDeck = true
                } label: {
                    HStack(spacing: 8) {
                        ModeIconView(mode: store.currentMode, accentHex: store.currentModeInfo.accentColor, size: 24)
                        Text(store.currentModeInfo.label)
                            .font(.headline)
                        Image(systemName: "chevron.down")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(.secondary)
                    }
                }
                .buttonStyle(.plain)
            }

            ToolbarItemGroup(placement: .topBarTrailing) {
                if store.currentMode == .tvbox {
                    Button {
                        if let tab = store.channels.first(where: { $0.kind == .sources }) {
                            Task { await store.selectChannel(tab) }
                        }
                    } label: {
                        Image(systemName: "antenna.radiowaves.left.and.right")
                    }
                }

                Button {
                    store.presentedAuthMode = store.currentMode
                } label: {
                    let signed = store.authStatus.modes[store.currentMode.rawValue]?.signedIn == true
                    Image(systemName: signed ? "person.crop.circle.badge.checkmark" : "person.crop.circle")
                        .foregroundStyle(signed ? .green : .primary)
                }

                Button {
                    store.selectedTab = .search
                } label: {
                    Image(systemName: "magnifyingglass")
                }
            }
        }
    }

    private var channelStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(store.channels) { tab in
                    let active = tab.id == store.selectedChannelId
                    Button {
                        Task { await store.selectChannel(tab) }
                    } label: {
                        Text(tab.title)
                            .font(.subheadline.weight(active ? .semibold : .regular))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 7)
                            .background(
                                Capsule().fill(active ? store.palette.accent : Color.white.opacity(0.08))
                            )
                            .foregroundStyle(active ? .white : .primary)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
        }
    }

    @ViewBuilder
    private var feedBody: some View {
        if store.isFeedLoading && store.feed.items.isEmpty && store.feed.shelves.isEmpty {
            VStack(spacing: 12) {
                ProgressView()
                Text("加载 \(store.currentModeInfo.label)…")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if let err = store.feedError, store.feed.items.isEmpty && store.feed.shelves.isEmpty {
            ContentUnavailableView {
                Label("加载失败", systemImage: "wifi.exclamationmark")
            } description: {
                Text(err)
            } actions: {
                HStack(spacing: 12) {
                    if store.feedErrorAction == .login {
                        Button("登录账号") {
                            store.presentedAuthMode = store.currentMode
                        }
                        .buttonStyle(.borderedProminent)
                    } else if store.feedErrorAction == .proxy {
                        Button("配置代理") {
                            store.selectedTab = .settings
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    Button("重试") {
                        Task { await store.refreshCurrentFeed() }
                    }
                    .buttonStyle(.bordered)
                }
            }
        } else {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 18) {
                    if !store.feed.filters.isEmpty {
                        filterSection
                    }

                    if let hero = store.feed.hero {
                        heroBanner(hero)
                    }

                    ForEach(store.feed.shelves) { shelf in
                        shelfSection(shelf)
                    }

                    if !store.feed.items.isEmpty {
                        itemsGridSection
                    }

                    if store.isLoadingMore {
                        HStack {
                            Spacer()
                            ProgressView()
                            Spacer()
                        }
                        .padding(.vertical, 12)
                    } else if store.feed.hasMore {
                        Color.clear
                            .frame(height: 1)
                            .onAppear {
                                Task { await store.loadMoreFeedIfNeeded() }
                            }
                    }
                }
                .padding(.horizontal, 14)
                .padding(.bottom, 28)
            }
            .refreshable {
                await store.refreshCurrentFeed()
            }
        }
    }

    private var filterSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(store.feed.filters) { group in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        Text(group.label)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .padding(.trailing, 4)
                        ForEach(group.options, id: \.self) { opt in
                            let selected = (store.activeFilters[group.key] ?? "") == opt.value
                            Button {
                                Task { await store.updateFilter(key: group.key, value: opt.value) }
                            } label: {
                                Text(opt.label)
                                    .font(.caption)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 5)
                                    .background(
                                        Capsule().fill(selected ? store.palette.accent.opacity(0.24) : Color.white.opacity(0.07))
                                    )
                                    .foregroundStyle(selected ? store.palette.accent : .primary)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    private func heroBanner(_ hero: MediaCard) -> some View {
        Button {
            store.openCard(hero, feedContext: store.feed.items)
        } label: {
            ZStack(alignment: .bottomLeading) {
                CoverImageView(url: hero.cover, source: hero.source, cornerRadius: 16)
                    .frame(height: hSizeClass == .regular ? 280 : 196)
                    .frame(maxWidth: .infinity)
                LinearGradient(
                    colors: [.clear, .black.opacity(0.85)],
                    startPoint: .center,
                    endPoint: .bottom
                )
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                VStack(alignment: .leading, spacing: 4) {
                    if !hero.badge.isEmpty {
                        Text(hero.badge)
                            .font(.caption2.bold())
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(store.palette.accent, in: Capsule())
                            .foregroundStyle(.white)
                    }
                    Text(hero.title)
                        .font(.title3.bold())
                        .foregroundStyle(.white)
                        .lineLimit(2)
                    if !hero.subtitle.isEmpty {
                        Text(hero.subtitle)
                            .font(.caption)
                            .foregroundStyle(.white.opacity(0.8))
                            .lineLimit(1)
                    }
                }
                .padding(14)
            }
        }
        .buttonStyle(.plain)
    }

    private func shelfSection(_ shelf: Shelf) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(shelf.title)
                    .font(.headline)
                Spacer()
                Text("\(shelf.items.count) 项")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 12) {
                    let cardWidth: CGFloat = shelf.aspect == .landscape ? 210 : 126
                    ForEach(shelf.items, id: \.stableKey) { item in
                        MediaCardTile(card: item, aspectOverride: shelf.aspect) {
                            store.openCard(item, feedContext: shelf.items)
                        }
                        .frame(width: cardWidth)
                    }
                }
            }
        }
    }

    private var itemsGridSection: some View {
        let firstAspect = store.feed.items.first?.aspect ?? (store.currentModeInfo.isVertical ? .vertical : .landscape)
        let isPortrait = firstAspect != .landscape
        let colCount: Int = {
            if hSizeClass == .regular { return isPortrait ? 5 : 4 }
            return isPortrait ? 3 : 2
        }()
        let cols = Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: colCount)

        return LazyVGrid(columns: cols, spacing: 16) {
            ForEach(store.feed.items, id: \.stableKey) { item in
                MediaCardTile(card: item) {
                    store.openCard(item, feedContext: store.feed.items)
                }
            }
        }
    }
}
