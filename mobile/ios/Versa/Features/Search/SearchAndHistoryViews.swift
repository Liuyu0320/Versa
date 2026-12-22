import SwiftUI

struct SearchView: View {
    @Bindable var store: AppStore

    @State private var query = ""
    @State private var selectedScope: Mode? = nil // nil = global cross-platform search
    @State private var suggest = SuggestResponse()
    @State private var sections: [SearchSection] = []
    @State private var isSearching = false
    @State private var hasSearched = false

    var body: some View {
        VStack(spacing: 0) {
            scopePicker

            if isSearching {
                VStack(spacing: 12) {
                    ProgressView()
                    Text("正在并发检索…")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if hasSearched {
                resultsList
            } else {
                suggestionsBody
            }
        }
        .background(store.palette.background.ignoresSafeArea())
        .navigationTitle("全局搜索")
        .searchable(text: $query, prompt: "搜索影视、短视频、直播、小说、听书…")
        .onSubmit(of: .search) {
            Task { await performSearch() }
        }
        .onChange(of: query) { _, newValue in
            if newValue.trimmingCharacters(in: .whitespaces).isEmpty {
                hasSearched = false
                sections = []
            }
            Task { await refreshSuggestions() }
        }
        .onChange(of: store.pendingSearchQuery) { _, pending in
            guard !pending.isEmpty else { return }
            query = pending
            store.pendingSearchQuery = ""
            Task { await performSearch() }
        }
        .task {
            if !store.pendingSearchQuery.isEmpty {
                query = store.pendingSearchQuery
                store.pendingSearchQuery = ""
                await performSearch()
            } else {
                await refreshSuggestions()
            }
        }
    }

    private var scopePicker: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                scopePill(title: "全部平台", selected: selectedScope == nil) {
                    selectedScope = nil
                    if hasSearched { Task { await performSearch() } }
                }
                ForEach(store.modes.filter { !store.hiddenModeSet.contains($0.id) }) { info in
                    scopePill(title: info.label, selected: selectedScope == info.id) {
                        selectedScope = info.id
                        if hasSearched { Task { await performSearch() } }
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
        }
    }

    private func scopePill(title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(selected ? .semibold : .regular))
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(Capsule().fill(selected ? store.palette.accent : Color.white.opacity(0.08)))
                .foregroundStyle(selected ? .white : .primary)
        }
        .buttonStyle(.plain)
    }

    private var suggestionsBody: some View {
        List {
            if !suggest.suggestions.isEmpty {
                Section("搜索建议") {
                    ForEach(suggest.suggestions, id: \.self) { term in
                        Button {
                            query = term
                            Task { await performSearch() }
                        } label: {
                            Label(term, systemImage: "magnifyingglass")
                        }
                    }
                }
            }

            if !suggest.recent.isEmpty {
                Section {
                    ForEach(suggest.recent, id: \.self) { term in
                        Button {
                            query = term
                            Task { await performSearch() }
                        } label: {
                            Label(term, systemImage: "clock")
                        }
                        .swipeActions {
                            Button(role: .destructive) {
                                Task {
                                    try? await store.client?.deleteRecentSearch(query: term)
                                    await refreshSuggestions()
                                }
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                } header: {
                    HStack {
                        Text("最近搜索")
                        Spacer()
                        Button("清空") {
                            Task {
                                try? await store.client?.deleteRecentSearch()
                                await refreshSuggestions()
                            }
                        }
                        .font(.caption)
                    }
                }
            }

            if !suggest.hot.isEmpty {
                Section("热门搜索") {
                    ForEach(suggest.hot, id: \.self) { term in
                        Button {
                            query = term
                            Task { await performSearch() }
                        } label: {
                            Label(term, systemImage: "flame.fill")
                                .foregroundStyle(.orange)
                        }
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
    }

    private var resultsList: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 20) {
                let nonEmpty = sections.filter { !$0.items.isEmpty || !$0.error.isEmpty }
                if nonEmpty.isEmpty {
                    ContentUnavailableView("没有找到相关结果", systemImage: "magnifyingglass")
                        .padding(.top, 48)
                } else {
                    ForEach(nonEmpty) { sec in
                        VStack(alignment: .leading, spacing: 10) {
                            HStack(spacing: 8) {
                                ModeIconView(mode: sec.source, size: 22)
                                Text(sec.label)
                                    .font(.headline)
                                Spacer()
                                if !sec.items.isEmpty {
                                    Text("\(sec.items.count) 条")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }

                            if !sec.error.isEmpty && sec.items.isEmpty {
                                Text(sec.error)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            } else {
                                ScrollView(.horizontal, showsIndicators: false) {
                                    LazyHStack(alignment: .top, spacing: 12) {
                                        ForEach(sec.items, id: \.stableKey) { item in
                                            MediaCardTile(card: item) {
                                                store.openCard(item, feedContext: sec.items)
                                            }
                                            .frame(width: item.aspect == .landscape ? 196 : 124)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .padding()
        }
    }

    private func refreshSuggestions() async {
        guard let client = store.client else { return }
        if let res = try? await client.suggest(query: query, mode: selectedScope ?? store.currentMode) {
            suggest = res
        }
    }

    private func performSearch() async {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let client = store.client else { return }
        isSearching = true
        hasSearched = true
        defer { isSearching = false }
        if let resp = try? await client.search(query: trimmed, mode: selectedScope) {
            sections = resp.sections
        }
    }
}

struct HistoryView: View {
    @Bindable var store: AppStore
    @State private var showClearConfirm = false

    var body: some View {
        Group {
            if store.history.isEmpty {
                ContentUnavailableView(
                    "暂无观看历史",
                    systemImage: "clock.arrow.circlepath",
                    description: Text("你在各平台播放的视频、剧集与有声书都会自动汇聚在这里方便续播。")
                )
            } else {
                List {
                    ForEach(store.history, id: \.stableKey) { item in
                        Button {
                            store.openCard(item)
                        } label: {
                            HStack(spacing: 12) {
                                CoverImageView(url: item.cover, source: item.source, cornerRadius: 8)
                                    .frame(width: 96, height: 60)

                                VStack(alignment: .leading, spacing: 4) {
                                    Text(item.title.isEmpty ? "未命名" : item.title)
                                        .font(.subheadline.weight(.medium))
                                        .lineLimit(2)
                                        .foregroundStyle(.primary)

                                    HStack(spacing: 6) {
                                        ModeIconView(mode: item.source, size: 15)
                                        Text(item.source.fallbackLabel)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                        if item.episode > 0 {
                                            Text("第 \(item.episode) 集")
                                                .font(.caption2)
                                                .foregroundStyle(.secondary)
                                        }
                                        if item.progressSec > 0 {
                                            Text("看到 \(PlaybackMath.formatTime(Double(item.progressSec)))")
                                                .font(.caption2.monospacedDigit())
                                                .foregroundStyle(.blue)
                                        }
                                    }
                                }
                                Spacer()
                            }
                            .padding(.vertical, 2)
                        }
                        .buttonStyle(.plain)
                        .swipeActions {
                            Button(role: .destructive) {
                                Task { await store.deleteHistoryItem(item) }
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                }
                .listStyle(.plain)
                .refreshable {
                    await store.refreshHistory()
                }
            }
        }
        .background(store.palette.background.ignoresSafeArea())
        .navigationTitle("最近观看")
        .toolbar {
            if !store.history.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("清空", role: .destructive) {
                        showClearConfirm = true
                    }
                }
            }
        }
        .confirmationDialog("确定清空全部观看历史吗？", isPresented: $showClearConfirm, titleVisibility: .visible) {
            Button("清空全部历史", role: .destructive) {
                Task { await store.clearAllHistory() }
            }
        }
        .task {
            await store.refreshHistory()
        }
    }
}
