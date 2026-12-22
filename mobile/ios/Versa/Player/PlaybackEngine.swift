@preconcurrency import AVFoundation
@preconcurrency import AVKit
@preconcurrency import MediaPlayer
import Observation
import SwiftUI
import UIKit

/// Pure playback timing and rate rules shared across players (unit-tested in VersaTests).
enum PlaybackMath {
    static func startPosition(resumeSec: Int, skipIntroSec: Int, skipIntro: Bool, isLive: Bool) -> Int {
        guard !isLive else { return 0 }
        let resume = max(0, resumeSec)
        if skipIntro, skipIntroSec > 0, resume < skipIntroSec { return skipIntroSec }
        return resume
    }

    static func reachedOutro(positionSec: Double, durationSec: Double, skipOutroSec: Int, skipOutro: Bool, isLive: Bool) -> Bool {
        guard !isLive, skipOutro, skipOutroSec > 0, durationSec > Double(skipOutroSec) else { return false }
        return positionSec >= durationSec - Double(skipOutroSec)
    }

    static func clampedSeconds(_ value: Double, durationSec: Double) -> Int {
        guard value.isFinite, value > 0 else { return 0 }
        guard durationSec.isFinite, durationSec > 0 else { return Int(value) }
        return Int(min(value, durationSec))
    }

    static func clampedRate(_ rate: Float) -> Float {
        min(max(rate, 0.5), 2.0)
    }

    static func clampedBoostRate(_ rate: Float) -> Float {
        min(max(rate, 0.5), 4.0)
    }

    /// Live and HLS streams MUST keep `automaticallyWaitsToMinimizeStalling = true` in AVPlayer;
    /// disabling stall-wait on live FLV-fMP4 HLS streams causes AVPlayer to stall after frame 1.
    static func shouldWaitToMinimizeStalling(isShortForm: Bool, isLive: Bool, isHLS: Bool) -> Bool {
        !isShortForm || isLive || isHLS
    }

    static func formatTime(_ sec: Double) -> String {
        guard sec.isFinite, sec > 0 else { return "00:00" }
        let total = Int(sec)
        let h = total / 3600
        let m = (total % 3600) / 60
        let s = total % 60
        if h > 0 {
            return String(format: "%d:%02d:%02d", h, m, s)
        }
        return String(format: "%02d:%02d", m, s)
    }
}

enum SleepTimerOption: Int, CaseIterable, Identifiable, Sendable {
    case off = 0
    case endOfEpisode = -1
    case min15 = 15
    case min30 = 30
    case min60 = 60
    case min90 = 90
    case min120 = 120

    var id: Int { rawValue }

    var label: String {
        switch self {
        case .off: return "关闭"
        case .endOfEpisode: return "播完本集"
        case .min15: return "15 分钟"
        case .min30: return "30 分钟"
        case .min60: return "60 分钟"
        case .min90: return "90 分钟"
        case .min120: return "120 分钟"
        }
    }
}

enum PlaybackPhase: Equatable, Sendable {
    case idle
    case resolving
    case buffering
    case playing
    case paused
    case failed(String)
}

/// UIKit view backed directly by `AVPlayerLayer` for zero-copy hardware video rendering.
final class PlayerVideoUIView: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isUserInteractionEnabled = false
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }
}

/// SwiftUI wrapper around `PlayerVideoUIView` sharing the engine's `AVPlayerLayer`.
struct PlayerVideoSurface: UIViewRepresentable {
    let engine: PlaybackEngine
    var videoGravity: AVLayerVideoGravity = .resizeAspect

    func makeUIView(context: Context) -> PlayerVideoUIView {
        let view = engine.videoView
        view.playerLayer.videoGravity = videoGravity
        return view
    }

    func updateUIView(_ uiView: PlayerVideoUIView, context: Context) {
        if uiView.playerLayer.videoGravity != videoGravity {
            uiView.playerLayer.videoGravity = videoGravity
        }
    }
}

/// Manages one hardware-accelerated `AVPlayer` stream with loopback proxy bypass,
/// PiP, background audio, lock-screen NowPlaying controls, sleep timer, and progress sync.
@MainActor
@Observable
final class PlaybackEngine: NSObject {
    static let progressReportInterval: TimeInterval = 5

    private static var backgroundActiveIDs: Set<ObjectIdentifier> = []
    static var hasActiveBackgroundPlayback: Bool { !backgroundActiveIDs.isEmpty }

    @ObservationIgnored nonisolated let player = AVPlayer()
    @ObservationIgnored let videoView = PlayerVideoUIView()

    private(set) var phase: PlaybackPhase = .idle
    private(set) var isPlaying = false
    private(set) var isBuffering = false
    private(set) var isReadyForDisplay = false
    private(set) var currentSec: Double = 0
    private(set) var durationSec: Double = 0
    private(set) var videoSize: CGSize = .zero
    private(set) var errorMessage: String?
    private(set) var session: PlaySession?
    private(set) var activeCard: MediaCard?

    var rate: Float = 1.0 {
        didSet { applyRate() }
    }
    var temporaryBoostRate: Float? = nil {
        didSet { applyRate() }
    }
    var isMuted: Bool = false {
        didSet { player.isMuted = isMuted }
    }
    var isShortForm: Bool = false {
        didSet { applyStallingPolicy() }
    }
    var allowsAutomaticPiP: Bool = false {
        didSet { configurePiP() }
    }
    var continuesInBackground: Bool = false {
        didSet {
            player.audiovisualBackgroundPlaybackPolicy = continuesInBackground ? .continuesIfPossible : .automatic
            syncBackgroundRegistration()
        }
    }
    var sleepTimer: SleepTimerOption = .off {
        didSet { rescheduleSleepTimer() }
    }
    private(set) var sleepRemainingSec: Int = 0
    var skipIntroOutro: Bool = true
    var forceLoopbackBypass: Bool = true

    var onEnded: (() -> Void)?
    var onProgressSaved: ((ProgressReport) -> Void)?

    private weak var client: CoreClient?
    private var resourceLoader: LoopbackAssetResourceLoader?
    private var pipController: AVPictureInPictureController?
    private var observations: [NSKeyValueObservation] = []
    private var itemObservations: [NSKeyValueObservation] = []
    private nonisolated(unsafe) var timeObserver: Any?
    private nonisolated(unsafe) var endObserver: NSObjectProtocol?
    private nonisolated(unsafe) var interruptionObserver: NSObjectProtocol?
    private var loadTask: Task<Void, Never>?
    private var sleepTask: Task<Void, Never>?
    private var generation = 0
    private var pendingStartSec: Int?
    private var lastReportDate = Date.distantPast
    private var endedFired = false
    private var retriedWithBypass = false

    override init() {
        super.init()
        videoView.playerLayer.player = player
        player.actionAtItemEnd = .pause
        setupPlayerObservers()
        configureAudioSession()
        configureRemoteCommands()
    }

    deinit {
        if let timeObserver {
            player.removeTimeObserver(timeObserver)
        }
        if let endObserver {
            NotificationCenter.default.removeObserver(endObserver)
        }
        if let interruptionObserver {
            NotificationCenter.default.removeObserver(interruptionObserver)
        }
    }

    func attach(client: CoreClient) {
        self.client = client
    }

    func load(
        card: MediaCard,
        routeId: String = "",
        episodeIndex: Int? = nil,
        episodeId: String = "",
        quality: String = "",
        autoPlay: Bool = true
    ) {
        guard let client else {
            phase = .failed("内核尚未就绪")
            errorMessage = "内核尚未就绪"
            return
        }
        generation += 1
        let myGen = generation
        loadTask?.cancel()
        activeCard = card
        errorMessage = nil
        endedFired = false
        retriedWithBypass = false
        isReadyForDisplay = false
        phase = .resolving
        isBuffering = true

        let epIndex = episodeIndex ?? card.episodeIndex
        let req = PlayRequest(
            source: card.source,
            id: card.id,
            routeId: routeId,
            episodeIndex: epIndex,
            episodeId: episodeId,
            quality: quality,
            extra: card.extra
        )

        loadTask = Task { [weak self] in
            guard let self else { return }
            do {
                let resolved = try await client.play(req)
                guard !Task.isCancelled, self.generation == myGen else { return }
                self.attachSession(resolved, card: card, autoPlay: autoPlay)
            } catch {
                guard !Task.isCancelled, self.generation == myGen else { return }
                let msg = error.localizedDescription
                self.phase = .failed(msg)
                self.errorMessage = msg
                self.isBuffering = false
                self.isPlaying = false
            }
        }
    }

    func attachSession(_ newSession: PlaySession, card: MediaCard, autoPlay: Bool = true) {
        releaseCurrentItem(reportFinalProgress: true)
        session = newSession
        activeCard = card
        errorMessage = nil
        endedFired = false
        isReadyForDisplay = false
        durationSec = Double(max(0, newSession.durationSec))
        currentSec = 0

        if newSession.isAudioOnly {
            continuesInBackground = true
        }

        guard let streamURL = newSession.effectiveURL else {
            phase = .failed("未解析到可播放地址")
            errorMessage = "未解析到可播放地址"
            isBuffering = false
            return
        }

        let shouldBypass = forceLoopbackBypass || !CoreRuntime.currentSystemProxyURL().isEmpty
        let (asset, loader) = LoopbackAssetResourceLoader.makeAsset(
            for: streamURL,
            headers: newSession.headers,
            forceProxyBypass: shouldBypass
        )
        resourceLoader = loader

        let item = AVPlayerItem(asset: asset)
        item.preferredForwardBufferDuration = isShortForm ? 3.0 : 20.0
        player.replaceCurrentItem(with: item)
        applyStallingPolicy()
        observeItem(item)

        let startSec = PlaybackMath.startPosition(
            resumeSec: newSession.resumePositionSec,
            skipIntroSec: newSession.skipIntroSec,
            skipIntro: skipIntroOutro,
            isLive: newSession.isLive
        )
        pendingStartSec = startSec > 0 ? startSec : nil
        phase = .buffering
        isBuffering = true
        updateNowPlaying(title: newSession.title, subtitle: newSession.author, duration: durationSec, elapsed: Double(startSec), playing: autoPlay)

        if autoPlay {
            play()
        }
    }

    func play() {
        activateAudioSession()
        isPlaying = true
        applyRate()
        syncBackgroundRegistration()
        updateNowPlayingPlaybackState()
    }

    func pause() {
        isPlaying = false
        player.pause()
        if case .playing = phase { phase = .paused }
        syncBackgroundRegistration()
        reportProgressIfNeeded(force: true, finished: false)
        updateNowPlayingPlaybackState()
    }

    func togglePlayPause() {
        if isPlaying { pause() } else { play() }
    }

    func seek(to seconds: Double) {
        guard let session, !session.isLive else { return }
        let clamped = max(0, durationSec > 0 ? min(seconds, durationSec) : seconds)
        let target = CMTime(seconds: clamped, preferredTimescale: 600)
        currentSec = clamped
        player.seek(to: target, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor in
                self?.updateNowPlayingPlaybackState()
            }
        }
    }

    func seekBy(delta seconds: Double) {
        seek(to: currentSec + seconds)
    }

    func stop() {
        generation += 1
        loadTask?.cancel()
        loadTask = nil
        sleepTask?.cancel()
        sleepTask = nil
        sleepTimer = .off
        releaseCurrentItem(reportFinalProgress: true)
        session = nil
        activeCard = nil
        phase = .idle
        isPlaying = false
        isBuffering = false
        isReadyForDisplay = false
        currentSec = 0
        durationSec = 0
        errorMessage = nil
        syncBackgroundRegistration()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    func startPiPIfPossible() {
        configurePiP()
        guard let pipController, pipController.isPictureInPicturePossible else { return }
        if pipController.isPictureInPictureActive {
            pipController.stopPictureInPicture()
        } else {
            pipController.startPictureInPicture()
        }
    }

    var isPiPSupported: Bool {
        AVPictureInPictureController.isPictureInPictureSupported()
    }

    // MARK: - Internal Helpers

    private func releaseCurrentItem(reportFinalProgress: Bool) {
        if reportFinalProgress {
            reportProgressIfNeeded(force: true, finished: false)
        }
        itemObservations.removeAll()
        if let endObserver {
            NotificationCenter.default.removeObserver(endObserver)
            self.endObserver = nil
        }
        player.pause()
        player.replaceCurrentItem(with: nil)
        resourceLoader?.invalidate()
        resourceLoader = nil
    }

    private func applyRate() {
        guard isPlaying else { return }
        let effective: Float = (session?.isLive == true)
            ? 1.0
            : (temporaryBoostRate.map(PlaybackMath.clampedBoostRate) ?? PlaybackMath.clampedRate(rate))
        if player.automaticallyWaitsToMinimizeStalling {
            player.rate = effective
        } else {
            player.playImmediately(atRate: effective)
        }
    }

    private func applyStallingPolicy() {
        let isLive = session?.isLive == true
        let isHLS = session?.streamKind == .hls
        player.automaticallyWaitsToMinimizeStalling = PlaybackMath.shouldWaitToMinimizeStalling(
            isShortForm: isShortForm,
            isLive: isLive,
            isHLS: isHLS
        )
    }

    private func configurePiP() {
        guard allowsAutomaticPiP, AVPictureInPictureController.isPictureInPictureSupported() else {
            pipController = nil
            return
        }
        if pipController == nil {
            let pip = AVPictureInPictureController(playerLayer: videoView.playerLayer)
            pip?.canStartPictureInPictureAutomaticallyFromInline = true
            pipController = pip
        }
    }

    private func configureAudioSession() {
        let audio = AVAudioSession.sharedInstance()
        try? audio.setCategory(.playback, mode: .moviePlayback, options: [.allowAirPlay, .allowBluetoothA2DP])
        interruptionObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: audio,
            queue: .main
        ) { [weak self] note in
            guard let info = note.userInfo,
                  let typeRaw = info[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: typeRaw) else { return }
            let optionsRaw = info[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
            Task { @MainActor [weak self] in
                guard let self else { return }
                switch type {
                case .began:
                    self.player.pause()
                case .ended:
                    if AVAudioSession.InterruptionOptions(rawValue: optionsRaw).contains(.shouldResume), self.isPlaying {
                        self.play()
                    }
                @unknown default:
                    break
                }
            }
        }
    }

    private func activateAudioSession() {
        try? AVAudioSession.sharedInstance().setActive(true)
    }

    private func configureRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.play() }
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.pause() }
            return .success
        }
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.togglePlayPause() }
            return .success
        }
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let pos = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime else { return .commandFailed }
            Task { @MainActor in self?.seek(to: pos) }
            return .success
        }
    }

    private func setupPlayerObservers() {
        let layerObs = videoView.playerLayer.observe(\.isReadyForDisplay, options: [.new]) { [weak self] layer, _ in
            let ready = layer.isReadyForDisplay
            Task { @MainActor [weak self] in
                self?.isReadyForDisplay = ready
            }
        }
        let statusObs = player.observe(\.timeControlStatus, options: [.new]) { [weak self] player, _ in
            let status = player.timeControlStatus
            Task { @MainActor [weak self] in
                guard let self else { return }
                switch status {
                case .playing:
                    self.isBuffering = false
                    self.phase = .playing
                case .waitingToPlayAtSpecifiedRate:
                    self.isBuffering = true
                    if self.isPlaying { self.phase = .buffering }
                case .paused:
                    self.isBuffering = false
                    if !self.isPlaying, self.session != nil { self.phase = .paused }
                @unknown default:
                    break
                }
                self.syncBackgroundRegistration()
            }
        }
        observations = [layerObs, statusObs]

        timeObserver = player.addPeriodicTimeObserver(
            forInterval: CMTime(seconds: 0.5, preferredTimescale: 600),
            queue: .main
        ) { [weak self] time in
            let secs = time.seconds
            Task { @MainActor [weak self] in
                guard let self, secs.isFinite, secs >= 0 else { return }
                self.currentSec = secs
                if let session = self.session {
                    if PlaybackMath.reachedOutro(
                        positionSec: secs,
                        durationSec: self.durationSec,
                        skipOutroSec: session.skipOutroSec,
                        skipOutro: self.skipIntroOutro,
                        isLive: session.isLive
                    ) {
                        self.triggerEnded()
                        return
                    }
                }
                self.reportProgressIfNeeded(force: false, finished: false)
            }
        }
    }

    private func observeItem(_ item: AVPlayerItem) {
        itemObservations.removeAll()
        let statusObs = item.observe(\.status, options: [.new]) { [weak self] item, _ in
            let status = item.status
            let errMsg = item.error?.localizedDescription
            let dur = item.duration.seconds
            let size = item.presentationSize
            Task { @MainActor [weak self] in
                guard let self else { return }
                switch status {
                case .readyToPlay:
                    if dur.isFinite, dur > 0 { self.durationSec = dur }
                    if size.width > 0 && size.height > 0 { self.videoSize = size }
                    if let start = self.pendingStartSec, start > 0 {
                        self.pendingStartSec = nil
                        self.seek(to: Double(start))
                    }
                    if self.isPlaying { self.applyRate() }
                case .failed:
                    if !self.retriedWithBypass, !self.forceLoopbackBypass,
                       let s = self.session, let card = self.activeCard,
                       let u = s.effectiveURL, LoopbackAssetResourceLoader.isLoopbackURL(u) {
                        self.retriedWithBypass = true
                        self.forceLoopbackBypass = true
                        self.attachSession(s, card: card, autoPlay: self.isPlaying)
                        return
                    }
                    let msg = errMsg ?? "视频流播放失败"
                    self.phase = .failed(msg)
                    self.errorMessage = msg
                    self.isBuffering = false
                case .unknown:
                    break
                @unknown default:
                    break
                }
            }
        }
        let sizeObs = item.observe(\.presentationSize, options: [.new]) { [weak self] item, _ in
            let size = item.presentationSize
            Task { @MainActor [weak self] in
                if size.width > 0 && size.height > 0 {
                    self?.videoSize = size
                }
            }
        }
        itemObservations = [statusObs, sizeObs]

        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.triggerEnded()
            }
        }
    }

    private func triggerEnded() {
        guard !endedFired else { return }
        endedFired = true
        reportProgressIfNeeded(force: true, finished: true)
        if sleepTimer == .endOfEpisode {
            sleepTimer = .off
            pause()
            return
        }
        onEnded?()
    }

    private func reportProgressIfNeeded(force: Bool, finished: Bool) {
        guard let client, let session, let card = activeCard, !session.isLive else { return }
        let now = Date()
        guard force || now.timeIntervalSince(lastReportDate) >= Self.progressReportInterval else { return }
        lastReportDate = now
        let pos = PlaybackMath.clampedSeconds(currentSec, durationSec: durationSec)
        let dur = max(session.durationSec, Int(durationSec.isFinite ? durationSec : 0))
        let report = ProgressReport(
            sessionId: session.sessionId,
            source: session.source,
            id: session.id,
            episodeIndex: session.currentEpisodeIndex,
            ref: card.ref,
            positionSec: pos,
            durationSec: dur,
            finished: finished,
            card: card
        )
        onProgressSaved?(report)
        Task {
            try? await client.reportProgress(report)
        }
    }

    private func rescheduleSleepTimer() {
        sleepTask?.cancel()
        sleepTask = nil
        sleepRemainingSec = 0
        guard sleepTimer.rawValue > 0 else { return }
        sleepRemainingSec = sleepTimer.rawValue * 60
        sleepTask = Task { [weak self] in
            while let self, !Task.isCancelled, self.sleepRemainingSec > 0 {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled else { break }
                self.sleepRemainingSec -= 1
            }
            guard let self, !Task.isCancelled else { return }
            self.sleepTimer = .off
            self.pause()
        }
    }

    private func syncBackgroundRegistration() {
        let oid = ObjectIdentifier(self)
        if continuesInBackground && isPlaying {
            Self.backgroundActiveIDs.insert(oid)
        } else {
            Self.backgroundActiveIDs.remove(oid)
        }
    }

    private func updateNowPlaying(title: String, subtitle: String, duration: Double, elapsed: Double, playing: Bool) {
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: title,
            MPMediaItemPropertyArtist: subtitle,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: elapsed,
            MPNowPlayingInfoPropertyPlaybackRate: playing ? Double(rate) : 0.0,
        ]
        if duration > 0 {
            info[MPMediaItemPropertyPlaybackDuration] = duration
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func updateNowPlayingPlaybackState() {
        guard var info = MPNowPlayingInfoCenter.default().nowPlayingInfo else { return }
        info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = currentSec
        info[MPNowPlayingInfoPropertyPlaybackRate] = isPlaying ? Double(rate) : 0.0
        if durationSec > 0 {
            info[MPMediaItemPropertyPlaybackDuration] = durationSec
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}
