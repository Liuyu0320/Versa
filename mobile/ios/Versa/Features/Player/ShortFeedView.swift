import AVFoundation
import SwiftUI

struct ShortFeedView: View {
    @Environment(\.dismiss) private var dismiss
    @Bindable var store: AppStore
    let launch: ShortFeedLaunch

    @State private var cards: [MediaCard] = []
    @State private var currentCardKey: String?
    @State private var nextCursor: String = ""
    @State private var hasMore: Bool = false
    @State private var isLoadingMore = false
    @State private var isCleanMode = false
    @State private var showComments = false
    @State private var showEpisodes = false
    @State private var isBoosting = false
    @State private var actions = PlayActions()
    @State private var currentEpisodeIndex = 0

    private var currentIndex: Int {
        guard let key = currentCardKey else { return 0 }
        return cards.firstIndex { $0.stableKey == key } ?? 0
    }

    private var currentCard: MediaCard? {
        guard currentIndex >= 0 && currentIndex < cards.count else { return nil }
        return cards[currentIndex]
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            ScrollView(.vertical) {
                LazyVStack(spacing: 0) {
                    ForEach(cards, id: \.stableKey) { card in
                        shortPage(for: card)
                            .containerRelativeFrame([.horizontal, .vertical])
                            .id(card.stableKey)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging)
            .scrollIndicators(.hidden)
            .scrollPosition(id: $currentCardKey)
            .ignoresSafeArea()

            // Top bar with light gradient scrim to keep status bar legible
            VStack {
                LinearGradient(
                    colors: [.black.opacity(0.55), .clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 108)
                .allowsHitTesting(false)
                Spacer()
            }
            .ignoresSafeArea()

            VStack {
                topBar
                Spacer()
            }

            if isBoosting {
                VStack {
                    Text("2.0× 倍速播放中")
                        .font(.caption.bold())
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(.black.opacity(0.7), in: Capsule())
                        .foregroundStyle(.white)
                        .padding(.top, 56)
                    Spacer()
                }
                .allowsHitTesting(false)
            }
        }
        .statusBarHidden(false)
        .sheet(isPresented: $showComments) {
            if let card = currentCard {
                CommentsSheetView(store: store, mode: card.source, itemId: card.id)
                    .presentationDetents([.medium, .large])
            }
        }
        .sheet(isPresented: $showEpisodes) {
            shortEpisodeSheet
                .presentationDetents([.medium, .large])
        }
        .onAppear {
            cards = launch.cards
            nextCursor = launch.nextCursor
            hasMore = launch.hasMore
            let safeIdx = min(max(0, launch.startIndex), max(0, cards.count - 1))
            if !cards.isEmpty {
                currentCardKey = cards[safeIdx].stableKey
            }
            store.player.isShortForm = true
            store.player.allowsAutomaticPiP = false
            store.player.onEnded = { handleVideoEnded() }
            if let card = currentCard {
                playCurrent(card, episodeIndex: card.episodeIndex)
            }
        }
        .onDisappear {
            store.player.isShortForm = false
            store.player.temporaryBoostRate = nil
            store.player.onEnded = nil
            if !store.player.continuesInBackground {
                store.player.stop()
            }
        }
        .onChange(of: currentCardKey) { _, _ in
            guard let card = currentCard else { return }
            currentEpisodeIndex = card.episodeIndex
            playCurrent(card, episodeIndex: card.episodeIndex)
            if currentIndex >= cards.count - 2 {
                Task { await loadMoreShortCards() }
            }
        }
        .onChange(of: store.player.session?.actions) { _, newActions in
            if let newActions { actions = newActions }
        }
    }

    private func shortPage(for card: MediaCard) -> some View {
        let isActive = card.stableKey == currentCardKey
        let isVerticalVideo = card.isVertical || store.player.videoSize.height >= store.player.videoSize.width

        return ZStack {
            CoverImageView(url: card.cover, source: card.source, cornerRadius: 0)
                .ignoresSafeArea()
                .opacity(isActive && store.player.isReadyForDisplay ? 0 : 1)

            if isActive {
                PlayerVideoSurface(
                    engine: store.player,
                    videoGravity: isVerticalVideo ? .resizeAspectFill : .resizeAspect
                )
                .ignoresSafeArea()

                if store.player.isBuffering {
                    ProgressView()
                        .tint(.white)
                        .controlSize(.large)
                }

                if let err = store.player.errorMessage {
                    VStack(spacing: 10) {
                        Text(err)
                            .font(.subheadline)
                            .foregroundStyle(.white)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 24)
                        Button("重试") {
                            playCurrent(card, episodeIndex: currentEpisodeIndex)
                        }
                        .buttonStyle(.borderedProminent)
                    }
                }

                if !store.player.isPlaying && store.player.errorMessage == nil && !store.player.isBuffering {
                    Image(systemName: "play.fill")
                        .font(.system(size: 54))
                        .foregroundStyle(.white.opacity(0.85))
                        .shadow(color: .black.opacity(0.5), radius: 8)
                }
            }

            // Gesture surface: tap to toggle play/pause, long-press for 2x boost
            Color.clear
                .contentShape(Rectangle())
                .onTapGesture {
                    guard isActive else { return }
                    store.player.togglePlayPause()
                }
                .onLongPressGesture(minimumDuration: 0.35, pressing: { pressing in
                    guard isActive else { return }
                    isBoosting = pressing
                    store.player.temporaryBoostRate = pressing ? 2.0 : nil
                }, perform: {})

            if !isCleanMode {
                overlayControls(for: card, isActive: isActive)
            }
        }
    }

    private var topBar: some View {
        HStack {
            Button {
                dismiss()
            } label: {
                Image(systemName: "chevron.left")
                    .font(.headline.weight(.semibold))
                    .foregroundStyle(.white)
                    .padding(10)
                    .background(.black.opacity(0.42), in: Circle())
            }

            Spacer()

            HStack(spacing: 10) {
                Button {
                    isCleanMode.toggle()
                } label: {
                    Image(systemName: isCleanMode ? "eye.fill" : "eye.slash")
                        .font(.subheadline)
                        .foregroundStyle(.white)
                        .padding(9)
                        .background(.black.opacity(0.42), in: Circle())
                }

                Button {
                    store.showCastSheet = true
                } label: {
                    Image(systemName: "tv")
                        .font(.subheadline)
                        .foregroundStyle(.white)
                        .padding(9)
                        .background(.black.opacity(0.42), in: Circle())
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.top, 8)
    }

    private func overlayControls(for card: MediaCard, isActive: Bool) -> some View {
        VStack {
            Spacer()
            HStack(alignment: .bottom, spacing: 12) {
                VStack(alignment: .leading, spacing: 6) {
                    if !card.author.isEmpty {
                        Text("@\(card.author)")
                            .font(.headline)
                            .foregroundStyle(.white)
                            .shadow(color: .black.opacity(0.6), radius: 3)
                    }
                    Text(store.player.session?.title.isEmpty == false && isActive ? store.player.session!.title : card.title)
                        .font(.subheadline)
                        .foregroundStyle(.white.opacity(0.95))
                        .lineLimit(3)
                        .shadow(color: .black.opacity(0.6), radius: 3)

                    if let session = store.player.session, isActive, session.episodes.count > 1 {
                        Button {
                            showEpisodes = true
                        } label: {
                            Label("第 \(session.currentEpisodeIndex + 1)/\(session.episodes.count) 集 · 选集", systemImage: "list.bullet")
                                .font(.caption.weight(.semibold))
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(.black.opacity(0.55), in: Capsule())
                                .foregroundStyle(.white)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                VStack(spacing: 18) {
                    if actions.canLike || card.source == .douyin || card.source == .tiktok {
                        railButton(
                            icon: actions.liked ? "heart.fill" : "heart",
                            label: actions.likeCount > 0 ? "\(actions.likeCount)" : "赞",
                            tint: actions.liked ? .pink : .white
                        ) {
                            Task { await sendInteract(.like, on: !actions.liked, card: card) }
                        }
                    }

                    railButton(
                        icon: "bubble.right.fill",
                        label: actions.commentCount > 0 ? "\(actions.commentCount)" : "评论"
                    ) {
                        showComments = true
                    }

                    if actions.canCollect {
                        railButton(
                            icon: actions.collected ? "star.fill" : "star",
                            label: "收藏",
                            tint: actions.collected ? .yellow : .white
                        ) {
                            Task { await sendInteract(.collect, on: !actions.collected, card: card) }
                        }
                    }

                    railButton(
                        icon: store.player.continuesInBackground ? "headphones.circle.fill" : "headphones",
                        label: "后台听",
                        tint: store.player.continuesInBackground ? .cyan : .white
                    ) {
                        store.player.continuesInBackground.toggle()
                        store.showToast(store.player.continuesInBackground ? "已开启后台听视频" : "已关闭后台听视频")
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.bottom, 14)

            if isActive && store.player.durationSec > 0 {
                Slider(
                    value: Binding(
                        get: { store.player.currentSec },
                        set: { store.player.seek(to: $0) }
                    ),
                    in: 0...max(1, store.player.durationSec)
                )
                .tint(.white)
                .padding(.horizontal, 14)
                .padding(.bottom, 16)
            }
        }
        .background(
            LinearGradient(
                colors: [.clear, .clear, .black.opacity(0.7)],
                startPoint: .top,
                endPoint: .bottom
            )
            .allowsHitTesting(false)
        )
    }

    private func railButton(icon: String, label: String, tint: Color = .white, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.title2)
                    .foregroundStyle(tint)
                    .shadow(color: .black.opacity(0.6), radius: 3)
                Text(label)
                    .font(.caption2.weight(.medium))
                    .foregroundStyle(.white)
            }
        }
        .buttonStyle(.plain)
    }

    private var shortEpisodeSheet: some View {
        NavigationStack {
            let episodes = store.player.session?.episodes ?? []
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 68), spacing: 8)], spacing: 8) {
                    ForEach(episodes) { ep in
                        let active = ep.index == (store.player.session?.currentEpisodeIndex ?? currentEpisodeIndex)
                        Button {
                            showEpisodes = false
                            currentEpisodeIndex = ep.index
                            if let card = currentCard {
                                playCurrent(card, episodeIndex: ep.index, episodeId: ep.id)
                            }
                        } label: {
                            Text("\(ep.index + 1)")
                                .font(.subheadline.weight(active ? .bold : .regular))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(active ? Color.red : Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 8))
                                .foregroundStyle(active ? .white : .primary)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding()
            }
            .navigationTitle("选集")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { showEpisodes = false }
                }
            }
        }
    }

    private func playCurrent(_ card: MediaCard, episodeIndex: Int, episodeId: String = "") {
        store.player.load(card: card, episodeIndex: episodeIndex, episodeId: episodeId, autoPlay: true)
    }

    private func handleVideoEnded() {
        guard store.settings.autoNext else { return }
        if let session = store.player.session,
           session.currentEpisodeIndex + 1 < session.episodes.count,
           let card = currentCard {
            let nextEp = session.episodes[session.currentEpisodeIndex + 1]
            currentEpisodeIndex = nextEp.index
            playCurrent(card, episodeIndex: nextEp.index, episodeId: nextEp.id)
            return
        }
        let nextIdx = currentIndex + 1
        if nextIdx < cards.count {
            withAnimation {
                currentCardKey = cards[nextIdx].stableKey
            }
        } else {
            store.player.seek(to: 0)
            store.player.play()
        }
    }

    private func sendInteract(_ action: InteractAction, on: Bool, card: MediaCard) async {
        guard let client = store.client else { return }
        do {
            actions = try await client.interact(
                InteractRequest(source: card.source, id: card.id, authorId: card.authorId, action: action, on: on)
            )
        } catch {
            store.showToast(error.localizedDescription)
        }
    }

    private func loadMoreShortCards() async {
        guard let client = store.client, !isLoadingMore, hasMore, !nextCursor.isEmpty else { return }
        isLoadingMore = true
        defer { isLoadingMore = false }
        if let page = try? await client.feed(mode: launch.mode, channel: launch.channelId, cursor: nextCursor) {
            let existing = Set(cards.map(\.stableKey))
            cards.append(contentsOf: page.items.filter { !existing.contains($0.stableKey) })
            nextCursor = page.nextCursor
            hasMore = page.hasMore && !page.nextCursor.isEmpty
        }
    }
}
