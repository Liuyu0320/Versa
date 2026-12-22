import SwiftUI

struct DetailView: View {
    @Environment(\.dismiss) private var dismiss
    @Bindable var store: AppStore
    let card: MediaCard

    @State private var detail: Detail?
    @State private var isLoading = true
    @State private var errorMessage: String?
    @State private var selectedRouteId = ""
    @State private var isCollected = false
    @State private var isFollowed = false

    private var activeRoute: Route? {
        guard let detail else { return nil }
        return detail.routes.first { $0.id == selectedRouteId } ?? detail.routes.first
    }

    private var resolvedCard: MediaCard {
        detail?.card ?? card
    }

    var body: some View {
        ScrollView {
            if isLoading {
                VStack(spacing: 12) {
                    ProgressView()
                    Text("正在获取详情与剧集…")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, minHeight: 320)
            } else if let errorMessage {
                ContentUnavailableView {
                    Label("详情加载失败", systemImage: "exclamationmark.triangle")
                } description: {
                    Text(errorMessage)
                } actions: {
                    Button("重试") { Task { await loadDetail() } }
                        .buttonStyle(.borderedProminent)
                }
                .padding(.top, 40)
            } else if let detail {
                VStack(alignment: .leading, spacing: 18) {
                    headerSection(detail)
                    actionBar(detail)
                    if !detail.description.isEmpty {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("简介")
                                .font(.headline)
                            Text(detail.description)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                    }
                    if !detail.routes.isEmpty {
                        episodesSection(detail)
                    }
                    if !detail.related.isEmpty {
                        relatedSection(detail.related)
                    }
                }
                .padding()
            }
        }
        .background(store.palette.background.ignoresSafeArea())
        .navigationTitle(resolvedCard.title.isEmpty ? "详情" : resolvedCard.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("关闭") { dismiss() }
            }
        }
        .task(id: card.stableKey) {
            await loadDetail()
        }
    }

    private func headerSection(_ detail: Detail) -> some View {
        HStack(alignment: .top, spacing: 14) {
            CoverImageView(url: resolvedCard.cover, source: resolvedCard.source, cornerRadius: 12)
                .frame(width: 112, height: resolvedCard.aspect == .landscape ? 76 : 156)

            VStack(alignment: .leading, spacing: 6) {
                Text(resolvedCard.title)
                    .font(.title3.bold())
                    .lineLimit(3)

                let metaParts = [detail.year, detail.area, resolvedCard.score.isEmpty ? "" : "评分 \(resolvedCard.score)"]
                    .filter { !$0.isEmpty }
                if !metaParts.isEmpty {
                    Text(metaParts.joined(separator: " · "))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                if !resolvedCard.author.isEmpty {
                    Text(resolvedCard.author)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }

                if !detail.tags.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            ForEach(detail.tags.prefix(6), id: \.self) { tag in
                                Text(tag)
                                    .font(.caption2)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(Color.white.opacity(0.08), in: Capsule())
                            }
                        }
                    }
                }
            }
        }
    }

    private func actionBar(_ detail: Detail) -> some View {
        HStack(spacing: 10) {
            Button {
                startPrimaryPlayback(detail)
            } label: {
                let label = card.source == .fanqie
                    ? "开始阅读"
                    : (detail.resumeEpisodeIndex > 0 ? "续播第 \(detail.resumeEpisodeIndex + 1) 集" : "立即播放")
                Label(label, systemImage: card.source == .fanqie ? "book.fill" : "play.fill")
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
            }
            .buttonStyle(.borderedProminent)

            if detail.canCollect {
                Button {
                    Task { await toggleInteract(.collect, current: isCollected) }
                } label: {
                    Image(systemName: isCollected ? "star.fill" : "star")
                        .padding(10)
                }
                .buttonStyle(.bordered)
                .tint(isCollected ? .yellow : .primary)
            }

            if detail.canFollow {
                Button {
                    Task { await toggleInteract(.follow, current: isFollowed) }
                } label: {
                    Image(systemName: isFollowed ? "heart.fill" : "heart")
                        .padding(10)
                }
                .buttonStyle(.bordered)
                .tint(isFollowed ? .pink : .primary)
            }
        }
    }

    private func episodesSection(_ detail: Detail) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(card.source == .fanqie ? "章节目录" : "选集 / 线路")
                    .font(.headline)
                Spacer()
                if let eps = activeRoute?.episodes {
                    Text("共 \(eps.count) \(card.source == .fanqie ? "章" : "集")")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            if detail.routes.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(detail.routes) { route in
                            let selected = route.id == (activeRoute?.id ?? "")
                            Button {
                                selectedRouteId = route.id
                            } label: {
                                Text(route.name)
                                    .font(.caption.weight(selected ? .semibold : .regular))
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 6)
                                    .background(Capsule().fill(selected ? store.palette.accent : Color.white.opacity(0.08)))
                                    .foregroundStyle(selected ? .white : .primary)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }

            if let route = activeRoute {
                if card.source == .fanqie {
                    LazyVStack(alignment: .leading, spacing: 6) {
                        ForEach(route.episodes.prefix(200)) { ep in
                            Button {
                                dismiss()
                                store.openReader(bookId: resolvedCard.id, itemId: ep.id, bookTitle: resolvedCard.title)
                            } label: {
                                HStack {
                                    Text(ep.displayTitle)
                                        .font(.subheadline)
                                        .lineLimit(1)
                                    Spacer()
                                    Image(systemName: "chevron.right")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                                .padding(.horizontal, 12)
                                .padding(.vertical, 10)
                                .background(store.palette.surface, in: RoundedRectangle(cornerRadius: 10))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                } else {
                    let cols = [GridItem(.adaptive(minimum: 82, maximum: 140), spacing: 8)]
                    LazyVGrid(columns: cols, spacing: 8) {
                        ForEach(route.episodes) { ep in
                            let isResume = ep.index == detail.resumeEpisodeIndex && route.id == detail.resumeRouteId
                            Button {
                                dismiss()
                                store.playCardDirectly(resolvedCard, routeId: route.id, episodeIndex: ep.index, episodeId: ep.id)
                            } label: {
                                Text(ep.displayTitle)
                                    .font(.caption.weight(isResume ? .bold : .medium))
                                    .lineLimit(1)
                                    .frame(maxWidth: .infinity)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 10)
                                    .background(
                                        RoundedRectangle(cornerRadius: 8)
                                            .fill(isResume ? store.palette.accent.opacity(0.25) : store.palette.surface)
                                    )
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 8)
                                            .stroke(isResume ? store.palette.accent : .clear, lineWidth: 1)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    private func relatedSection(_ items: [MediaCard]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("相关推荐")
                .font(.headline)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(items, id: \.stableKey) { rel in
                        MediaCardTile(card: rel) {
                            dismiss()
                            store.openCard(rel, feedContext: items)
                        }
                        .frame(width: rel.aspect == .landscape ? 180 : 116)
                    }
                }
            }
        }
    }

    private func loadDetail() async {
        guard let client = store.client else { return }
        isLoading = true
        errorMessage = nil
        do {
            let loaded = try await client.detail(card: card)
            detail = loaded
            selectedRouteId = loaded.resumeRouteId.isEmpty ? (loaded.routes.first?.id ?? "") : loaded.resumeRouteId
            isCollected = loaded.collected
            isFollowed = loaded.followed
            isLoading = false
        } catch {
            errorMessage = error.localizedDescription
            isLoading = false
        }
    }

    private func startPrimaryPlayback(_ detail: Detail) {
        dismiss()
        if card.source == .fanqie {
            let ep = activeRoute?.episodes.first(where: { $0.index == detail.resumeEpisodeIndex }) ?? activeRoute?.episodes.first
            store.openReader(bookId: resolvedCard.id, itemId: ep?.id ?? "", bookTitle: resolvedCard.title)
            return
        }
        let routeId = activeRoute?.id ?? detail.resumeRouteId
        let ep = activeRoute?.episodes.first(where: { $0.index == detail.resumeEpisodeIndex }) ?? activeRoute?.episodes.first
        store.playCardDirectly(
            resolvedCard,
            routeId: routeId,
            episodeIndex: ep?.index ?? detail.resumeEpisodeIndex,
            episodeId: ep?.id ?? ""
        )
    }

    private func toggleInteract(_ action: InteractAction, current: Bool) async {
        guard let client = store.client else { return }
        do {
            let updated = try await client.interact(
                InteractRequest(source: resolvedCard.source, id: resolvedCard.id, authorId: resolvedCard.authorId, action: action, on: !current)
            )
            isCollected = updated.collected
            isFollowed = updated.followed
        } catch {
            store.showToast(error.localizedDescription)
        }
    }
}
