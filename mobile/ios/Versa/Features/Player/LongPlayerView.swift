import AVFoundation
import SwiftUI

struct LongPlayerView: View {
    @Environment(\.dismiss) private var dismiss
    @Bindable var store: AppStore
    let launch: LongPlayerLaunch

    @State private var showControls = true
    @State private var isFullscreen = false
    @State private var fillVideo = false
    @State private var selectedSection = 0 // 0 info/episodes, 1 comments / live chat
    @State private var subtitleCues: [SubtitleCue] = []
    @State private var selectedSubtitleId: String = ""
    @State private var showQualityMenu = false
    @State private var showSleepMenu = false
    @State private var activeRouteId = ""
    @State private var activeEpisodeIndex = 0
    @State private var activeQuality = ""
    @State private var comments: [Comment] = []
    @State private var commentsLoading = false
    @State private var hideTask: Task<Void, Never>?

    private var session: PlaySession? { store.player.session }

    private var activeSubtitleText: String {
        guard store.settings.subtitles, !selectedSubtitleId.isEmpty else { return "" }
        return SubtitleParser.activeText(
            in: subtitleCues,
            at: store.player.currentSec,
            bilingual: store.settings.subtitleBilingual
        )
    }

    var body: some View {
        GeometryReader { geo in
            let isLandscape = geo.size.width > geo.size.height
            let expanded = isFullscreen || isLandscape

            ZStack {
                store.palette.background.ignoresSafeArea()

                if session?.isAudioOnly == true {
                    audioStageView
                } else if expanded {
                    videoStage
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .ignoresSafeArea()
                } else {
                    VStack(spacing: 0) {
                        videoStage
                            .aspectRatio(16.0 / 9.0, contentMode: .fit)
                        belowVideoTabs
                    }
                }
            }
        }
        .statusBarHidden(isFullscreen)
        .onAppear {
            activeRouteId = launch.routeId
            activeEpisodeIndex = launch.episodeIndex ?? launch.card.episodeIndex
            store.player.isShortForm = false
            store.player.allowsAutomaticPiP = true
            store.player.onEnded = { playNextEpisodeIfAvailable() }
            store.player.load(
                card: launch.card,
                routeId: launch.routeId,
                episodeIndex: launch.episodeIndex,
                episodeId: launch.episodeId,
                autoPlay: true
            )
            scheduleControlsAutoHide()
        }
        .onDisappear {
            hideTask?.cancel()
            store.danmaku.reset()
            store.player.onEnded = nil
            if !store.player.continuesInBackground && session?.isAudioOnly != true {
                store.player.stop()
            }
        }
        .onChange(of: store.player.session?.sessionId) { _, _ in
            guard let s = store.player.session, let client = store.client else { return }
            activeEpisodeIndex = s.currentEpisodeIndex
            store.danmaku.configure(for: s.danmaku, client: client)
            if let firstSub = s.subtitles.first {
                selectedSubtitleId = firstSub.id
                Task { await loadSubtitle(firstSub) }
            } else {
                selectedSubtitleId = ""
                subtitleCues = []
            }
            if !s.isLive {
                Task { await loadComments() }
            }
        }
        .onChange(of: store.player.currentSec) { _, sec in
            store.danmaku.tick(currentSec: sec, info: session?.danmaku, client: store.client)
        }
        .confirmationDialog("定时关闭", isPresented: $showSleepMenu, titleVisibility: .visible) {
            ForEach(SleepTimerOption.allCases) { opt in
                Button(opt.label + (store.player.sleepTimer == opt ? " ✓" : "")) {
                    store.player.sleepTimer = opt
                    store.showToast(opt == .off ? "已关闭定时停止" : "定时关闭：\(opt.label)")
                }
            }
        }
        .confirmationDialog("画质切换", isPresented: $showQualityMenu, titleVisibility: .visible) {
            ForEach(session?.qualities ?? []) { q in
                Button(q.label + (q.active ? " ✓" : "")) {
                    activeQuality = q.id
                    reloadStream(quality: q.id)
                }
            }
        }
    }

    private var videoStage: some View {
        ZStack {
            Color.black

            PlayerVideoSurface(
                engine: store.player,
                videoGravity: fillVideo ? .resizeAspectFill : .resizeAspect
            )

            if store.danmaku.enabled {
                DanmakuOverlayView(
                    controller: store.danmaku,
                    currentSec: session?.isLive == true
                        ? Date().timeIntervalSinceReferenceDate
                        : store.player.currentSec
                )
            }

            VStack {
                Spacer()
                SubtitleOverlayView(text: activeSubtitleText, fontScale: store.settings.subtitleSize)
                    .padding(.bottom, showControls ? 54 : 16)
            }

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
                    Button("重试播放") {
                        reloadStream(quality: activeQuality)
                    }
                    .buttonStyle(.borderedProminent)
                }
                .padding()
                .background(.black.opacity(0.75), in: RoundedRectangle(cornerRadius: 12))
            }

            Color.clear
                .contentShape(Rectangle())
                .onTapGesture {
                    withAnimation(.easeInOut(duration: 0.2)) {
                        showControls.toggle()
                    }
                    if showControls { scheduleControlsAutoHide() }
                }
                .onTapGesture(count: 2) {
                    store.player.togglePlayPause()
                }

            if showControls {
                playerOverlayHUD
                    .transition(.opacity)
            }
        }
    }

    private var playerOverlayHUD: some View {
        VStack {
            // Top HUD bar
            HStack(spacing: 12) {
                Button {
                    if isFullscreen {
                        isFullscreen = false
                    } else {
                        dismiss()
                    }
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.headline.bold())
                        .foregroundStyle(.white)
                        .padding(8)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(session?.title.isEmpty == false ? session!.title : launch.card.title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.white)
                        .lineLimit(1)
                    if let sub = session?.subtitle, !sub.isEmpty {
                        Text(sub)
                            .font(.caption2)
                            .foregroundStyle(.white.opacity(0.75))
                            .lineLimit(1)
                    }
                }

                Spacer()

                if store.player.isPiPSupported {
                    Button {
                        store.player.startPiPIfPossible()
                    } label: {
                        Image(systemName: "pip.enter")
                            .foregroundStyle(.white)
                    }
                }

                Button {
                    store.showCastSheet = true
                } label: {
                    Image(systemName: store.cast.status.active ? "tv.fill" : "tv")
                        .foregroundStyle(store.cast.status.active ? .cyan : .white)
                }

                AirPlayRoutePicker(tintColor: .white, activeTintColor: .systemCyan)
                    .frame(width: 28, height: 28)

                Menu {
                    if let qualities = session?.qualities, !qualities.isEmpty {
                        Button { showQualityMenu = true } label: {
                            Label("画质选择", systemImage: "4k.tv")
                        }
                    }
                    Menu("倍速 (\(String(format: "%.2g×", store.player.rate)))") {
                        ForEach([0.5, 0.75, 1.0, 1.25, 1.5, 2.0] as [Float], id: \.self) { r in
                            Button(String(format: "%.2g×", r)) { store.player.rate = r }
                        }
                    }
                    Button {
                        store.danmaku.enabled.toggle()
                    } label: {
                        Label(store.danmaku.enabled ? "关闭弹幕" : "开启弹幕", systemImage: "text.bubble")
                    }
                    if let subs = session?.subtitles, !subs.isEmpty {
                        Menu("字幕") {
                            Button("关闭字幕") { selectedSubtitleId = "" }
                            ForEach(subs) { sub in
                                Button(sub.label) {
                                    selectedSubtitleId = sub.id
                                    Task { await loadSubtitle(sub) }
                                }
                            }
                        }
                    }
                    Button {
                        fillVideo.toggle()
                    } label: {
                        Label(fillVideo ? "画面：适应" : "画面：铺满", systemImage: "aspectratio")
                    }
                    Button {
                        store.player.continuesInBackground.toggle()
                        store.showToast(store.player.continuesInBackground ? "已开启后台听视频" : "已关闭后台听视频")
                    } label: {
                        Label(store.player.continuesInBackground ? "关闭后台听" : "开启后台听", systemImage: "headphones")
                    }
                    Button {
                        showSleepMenu = true
                    } label: {
                        Label("定时关闭：\(store.player.sleepTimer.label)", systemImage: "moon.zzz")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .foregroundStyle(.white)
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 10)
            .padding(.bottom, 16)
            .background(LinearGradient(colors: [.black.opacity(0.75), .clear], startPoint: .top, endPoint: .bottom))

            Spacer()

            // Bottom HUD bar
            HStack(spacing: 12) {
                Button {
                    store.player.togglePlayPause()
                    scheduleControlsAutoHide()
                } label: {
                    Image(systemName: store.player.isPlaying ? "pause.fill" : "play.fill")
                        .font(.title3)
                        .foregroundStyle(.white)
                }

                if session?.isLive == true {
                    Label("直播中", systemImage: "circle.fill")
                        .font(.caption.bold())
                        .foregroundStyle(.red)
                    Spacer()
                } else {
                    Text(PlaybackMath.formatTime(store.player.currentSec))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.white)
                    Slider(
                        value: Binding(
                            get: { store.player.currentSec },
                            set: { store.player.seek(to: $0) }
                        ),
                        in: 0...max(1, store.player.durationSec)
                    )
                    .tint(store.palette.accent)
                    Text(PlaybackMath.formatTime(store.player.durationSec))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.white.opacity(0.85))
                }

                Button {
                    isFullscreen.toggle()
                } label: {
                    Image(systemName: isFullscreen ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right")
                        .foregroundStyle(.white)
                }
            }
            .padding(.horizontal, 14)
            .padding(.top, 16)
            .padding(.bottom, 10)
            .background(LinearGradient(colors: [.clear, .black.opacity(0.8)], startPoint: .top, endPoint: .bottom))
        }
    }

    private var belowVideoTabs: some View {
        VStack(spacing: 0) {
            Picker("", selection: $selectedSection) {
                Text("详情与选集").tag(0)
                Text(session?.isLive == true ? "实时弹幕" : "评论").tag(1)
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)

            if selectedSection == 0 {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(session?.title.isEmpty == false ? session!.title : launch.card.title)
                                .font(.headline)
                            let author = session?.author.isEmpty == false ? session!.author : launch.card.author
                            if !author.isEmpty {
                                Text(author)
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                            }
                        }

                        if let routes = session?.routes, routes.count > 1 {
                            VStack(alignment: .leading, spacing: 8) {
                                Text("换源线路")
                                    .font(.subheadline.weight(.semibold))
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 8) {
                                        ForEach(routes) { route in
                                            Button {
                                                activeRouteId = route.id
                                                reloadStream(routeId: route.id)
                                            } label: {
                                                Text(route.name)
                                                    .font(.caption.weight(route.active ? .bold : .regular))
                                                    .padding(.horizontal, 12)
                                                    .padding(.vertical, 6)
                                                    .background(Capsule().fill(route.active ? store.palette.accent : store.palette.surface))
                                                    .foregroundStyle(route.active ? .white : .primary)
                                            }
                                            .buttonStyle(.plain)
                                        }
                                    }
                                }
                            }
                        }

                        if let episodes = session?.episodes, !episodes.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                Text("选集（\(episodes.count)）")
                                    .font(.subheadline.weight(.semibold))
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 84, maximum: 140), spacing: 8)], spacing: 8) {
                                    ForEach(episodes) { ep in
                                        let active = ep.index == activeEpisodeIndex
                                        Button {
                                            activeEpisodeIndex = ep.index
                                            reloadStream(episodeIndex: ep.index, episodeId: ep.id)
                                        } label: {
                                            Text(ep.displayTitle)
                                                .font(.caption.weight(active ? .bold : .regular))
                                                .lineLimit(1)
                                                .frame(maxWidth: .infinity)
                                                .padding(.horizontal, 8)
                                                .padding(.vertical, 9)
                                                .background(
                                                    RoundedRectangle(cornerRadius: 8)
                                                        .fill(active ? store.palette.accent.opacity(0.24) : store.palette.surface)
                                                )
                                                .overlay(
                                                    RoundedRectangle(cornerRadius: 8)
                                                        .stroke(active ? store.palette.accent : .clear, lineWidth: 1)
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
            } else if session?.isLive == true {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 8) {
                        if store.danmaku.liveMessages.isEmpty {
                            Text("等待实时弹幕…")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                                .padding()
                        } else {
                            ForEach(Array(store.danmaku.liveMessages.enumerated()), id: \.offset) { _, msg in
                                Text(msg.text)
                                    .font(.subheadline)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(store.palette.surface, in: RoundedRectangle(cornerRadius: 8))
                            }
                        }
                    }
                    .padding()
                }
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 12) {
                        if commentsLoading {
                            ProgressView().frame(maxWidth: .infinity).padding()
                        } else if comments.isEmpty {
                            Text("暂无评论")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                                .padding()
                        } else {
                            ForEach(comments) { c in
                                VStack(alignment: .leading, spacing: 4) {
                                    HStack {
                                        Text(c.author.isEmpty ? "匿名用户" : c.author)
                                            .font(.caption.weight(.semibold))
                                        Spacer()
                                        Text(c.timeText)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    }
                                    Text(c.text)
                                        .font(.subheadline)
                                }
                                .padding(10)
                                .background(store.palette.surface, in: RoundedRectangle(cornerRadius: 10))
                            }
                        }
                    }
                    .padding()
                }
            }
        }
    }

    private var audioStageView: some View {
        VStack(spacing: 24) {
            HStack {
                Button { dismiss() } label: {
                    Image(systemName: "chevron.down")
                        .font(.title3.bold())
                        .padding(10)
                }
                Spacer()
                Text("后台音频播放")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.secondary)
                Spacer()
                AirPlayRoutePicker(tintColor: .label, activeTintColor: .systemBlue)
                    .frame(width: 30, height: 30)
            }
            .padding(.horizontal)

            CoverImageView(url: session?.cover ?? launch.card.cover, source: launch.card.source, cornerRadius: 24)
                .frame(width: 240, height: 240)
                .shadow(color: .black.opacity(0.45), radius: 24, y: 12)

            VStack(spacing: 6) {
                Text(session?.title ?? launch.card.title)
                    .font(.title3.bold())
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                Text(session?.author ?? launch.card.author)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 24)

            VStack(spacing: 6) {
                Slider(
                    value: Binding(
                        get: { store.player.currentSec },
                        set: { store.player.seek(to: $0) }
                    ),
                    in: 0...max(1, store.player.durationSec)
                )
                .tint(store.palette.accent)
                HStack {
                    Text(PlaybackMath.formatTime(store.player.currentSec))
                    Spacer()
                    Text(PlaybackMath.formatTime(store.player.durationSec))
                }
                .font(.caption.monospacedDigit())
                .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 28)

            HStack(spacing: 32) {
                Button { store.player.seekBy(delta: -15) } label: {
                    Image(systemName: "gobackward.15").font(.title2)
                }
                Button { store.player.togglePlayPause() } label: {
                    Image(systemName: store.player.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                        .font(.system(size: 62))
                }
                Button { store.player.seekBy(delta: 15) } label: {
                    Image(systemName: "goforward.15").font(.title2)
                }
            }

            HStack(spacing: 24) {
                Button { showSleepMenu = true } label: {
                    Label(store.player.sleepTimer == .off ? "定时" : store.player.sleepTimer.label, systemImage: "moon.zzz")
                        .font(.caption)
                }
                Menu {
                    ForEach([0.75, 1.0, 1.25, 1.5, 2.0] as [Float], id: \.self) { r in
                        Button(String(format: "%.2g×", r)) { store.player.rate = r }
                    }
                } label: {
                    Label(String(format: "%.2g×", store.player.rate), systemImage: "gauge.with.needle")
                        .font(.caption)
                }
                Button { store.showCastSheet = true } label: {
                    Label("投屏", systemImage: "tv")
                        .font(.caption)
                }
            }

            if let episodes = session?.episodes, episodes.count > 1 {
                List(episodes) { ep in
                    Button {
                        activeEpisodeIndex = ep.index
                        reloadStream(episodeIndex: ep.index, episodeId: ep.id)
                    } label: {
                        HStack {
                            Text(ep.displayTitle)
                                .fontWeight(ep.index == activeEpisodeIndex ? .bold : .regular)
                            Spacer()
                            if ep.index == activeEpisodeIndex {
                                Image(systemName: "waveform").foregroundStyle(store.palette.accent)
                            }
                        }
                    }
                }
                .listStyle(.plain)
            } else {
                Spacer()
            }
        }
        .padding(.top, 12)
    }

    private func reloadStream(
        routeId: String? = nil,
        episodeIndex: Int? = nil,
        episodeId: String = "",
        quality: String? = nil
    ) {
        store.player.load(
            card: launch.card,
            routeId: routeId ?? activeRouteId,
            episodeIndex: episodeIndex ?? activeEpisodeIndex,
            episodeId: episodeId,
            quality: quality ?? activeQuality,
            autoPlay: true
        )
    }

    private func playNextEpisodeIfAvailable() {
        guard store.settings.autoNext, let s = session else { return }
        if s.currentEpisodeIndex + 1 < s.episodes.count {
            let nextEp = s.episodes[s.currentEpisodeIndex + 1]
            activeEpisodeIndex = nextEp.index
            reloadStream(episodeIndex: nextEp.index, episodeId: nextEp.id)
        }
    }

    private func loadSubtitle(_ track: SubtitleTrack) async {
        guard let client = store.client, !track.url.isEmpty else { return }
        if let raw = try? await client.subtitleText(from: track.url) {
            subtitleCues = SubtitleParser.parse(raw)
        }
    }

    private func loadComments() async {
        guard let client = store.client else { return }
        commentsLoading = true
        defer { commentsLoading = false }
        if let page = try? await client.comments(mode: launch.card.source, id: launch.card.id) {
            comments = page.items
        }
    }

    private func scheduleControlsAutoHide() {
        hideTask?.cancel()
        hideTask = Task {
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled else { return }
            if store.player.isPlaying {
                withAnimation(.easeInOut(duration: 0.25)) {
                    showControls = false
                }
            }
        }
    }
}

struct CommentsSheetView: View {
    @Environment(\.dismiss) private var dismiss
    let store: AppStore
    let mode: Mode
    let itemId: String

    @State private var comments: [Comment] = []
    @State private var isLoading = true

    var body: some View {
        NavigationStack {
            Group {
                if isLoading {
                    ProgressView()
                } else if comments.isEmpty {
                    ContentUnavailableView("暂无评论", systemImage: "bubble.left")
                } else {
                    List(comments) { c in
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Text(c.author.isEmpty ? "用户" : c.author)
                                    .font(.caption.weight(.semibold))
                                Spacer()
                                Text(c.timeText)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            Text(c.text)
                                .font(.subheadline)
                            if c.likeCount > 0 {
                                Label("\(c.likeCount)", systemImage: "hand.thumbsup")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                    .listStyle(.plain)
                }
            }
            .navigationTitle("评论")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { dismiss() }
                }
            }
            .task {
                isLoading = true
                if let page = try? await store.client?.comments(mode: mode, id: itemId) {
                    comments = page.items
                }
                isLoading = false
            }
        }
    }
}
