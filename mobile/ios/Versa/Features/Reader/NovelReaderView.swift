@preconcurrency import AVFoundation
import Observation
import SwiftUI

enum ReaderTheme: String, CaseIterable, Identifiable {
    case paper = "纸白"
    case sepia = "护眼"
    case dark = "暗夜"
    case oled = "纯黑"

    var id: String { rawValue }

    var background: Color {
        switch self {
        case .paper: return Color(red: 0.98, green: 0.98, blue: 0.96)
        case .sepia: return Color(red: 0.94, green: 0.90, blue: 0.81)
        case .dark: return Color(red: 0.09, green: 0.10, blue: 0.13)
        case .oled: return .black
        }
    }

    var foreground: Color {
        switch self {
        case .paper: return Color(white: 0.12)
        case .sepia: return Color(red: 0.24, green: 0.19, blue: 0.12)
        case .dark: return Color(white: 0.86)
        case .oled: return Color(white: 0.78)
        }
    }
}

/// Native iOS `AVSpeechSynthesizer` reader for hands-free listening inside Fanqie Novel.
@MainActor
@Observable
final class NovelTTSController: NSObject, AVSpeechSynthesizerDelegate {
    private let synthesizer = AVSpeechSynthesizer()
    private(set) var isSpeaking = false
    private(set) var activeParagraphIndex: Int = 0
    var speechRate: Float = AVSpeechUtteranceDefaultSpeechRate

    private var paragraphs: [String] = []
    var onChapterFinished: (() -> Void)?

    override init() {
        super.init()
        synthesizer.delegate = self
    }

    func start(paragraphs: [String], from index: Int = 0) {
        stop()
        self.paragraphs = paragraphs
        guard index < paragraphs.count else { return }
        activeParagraphIndex = index
        isSpeaking = true
        speakCurrent()
    }

    func stop() {
        isSpeaking = false
        synthesizer.stopSpeaking(at: .immediate)
    }

    private func speakCurrent() {
        guard isSpeaking, activeParagraphIndex < paragraphs.count else {
            isSpeaking = false
            onChapterFinished?()
            return
        }
        let text = paragraphs[activeParagraphIndex].trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty {
            activeParagraphIndex += 1
            speakCurrent()
            return
        }
        let utterance = AVSpeechUtterance(string: text)
        utterance.voice = AVSpeechSynthesisVoice(language: "zh-CN")
        utterance.rate = speechRate
        synthesizer.speak(utterance)
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        Task { @MainActor in
            guard self.isSpeaking else { return }
            self.activeParagraphIndex += 1
            self.speakCurrent()
        }
    }
}

struct NovelReaderView: View {
    @Environment(\.dismiss) private var dismiss
    let store: AppStore
    let launch: ReaderLaunch

    @State private var chapter: ReadChapter?
    @State private var isLoading = true
    @State private var errorMessage: String?
    @State private var showHUD = true
    @State private var fontSize: Double = 19
    @State private var lineSpacing: Double = 10
    @State private var theme: ReaderTheme = .dark
    @State private var tts = NovelTTSController()

    var body: some View {
        ZStack {
            theme.background.ignoresSafeArea()

            if isLoading {
                ProgressView("加载章节…")
                    .tint(theme.foreground)
                    .foregroundStyle(theme.foreground)
            } else if let errorMessage {
                ContentUnavailableView {
                    Label("章节加载失败", systemImage: "book.closed")
                } description: {
                    Text(errorMessage)
                } actions: {
                    HStack {
                        Button("重试") { Task { await loadChapter(itemId: chapter?.itemId ?? launch.itemId) } }
                            .buttonStyle(.borderedProminent)
                        Button("返回") { dismiss() }
                            .buttonStyle(.bordered)
                    }
                }
            } else if let chapter {
                ScrollView {
                    VStack(alignment: .leading, spacing: lineSpacing + 6) {
                        Text(chapter.title.isEmpty ? launch.bookTitle : chapter.title)
                            .font(.title2.bold())
                            .foregroundStyle(theme.foreground)
                            .padding(.top, 52)
                            .padding(.bottom, 8)

                        if !chapter.notice.isEmpty {
                            Text(chapter.notice)
                                .font(.caption)
                                .padding(10)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(Color.orange.opacity(0.18), in: RoundedRectangle(cornerRadius: 8))
                                .foregroundStyle(theme.foreground)
                        }

                        ForEach(Array(chapter.paragraphs.enumerated()), id: \.offset) { idx, para in
                            Text("　　" + para)
                                .font(.system(size: fontSize))
                                .lineSpacing(lineSpacing)
                                .foregroundStyle(
                                    tts.isSpeaking && tts.activeParagraphIndex == idx
                                        ? Color.orange
                                        : theme.foreground
                                )
                        }

                        HStack(spacing: 14) {
                            Button {
                                guard !chapter.prevId.isEmpty else { return }
                                Task { await loadChapter(itemId: chapter.prevId) }
                            } label: {
                                Label("上一章", systemImage: "chevron.left")
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                            }
                            .buttonStyle(.bordered)
                            .disabled(chapter.prevId.isEmpty)

                            Button {
                                guard !chapter.nextId.isEmpty else { return }
                                Task { await loadChapter(itemId: chapter.nextId) }
                            } label: {
                                Label("下一章", systemImage: "chevron.right")
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(chapter.nextId.isEmpty)
                        }
                        .padding(.top, 24)
                        .padding(.bottom, 72)
                    }
                    .padding(.horizontal, 20)
                }
                .onTapGesture {
                    withAnimation(.easeInOut(duration: 0.2)) {
                        showHUD.toggle()
                    }
                }
            }

            if showHUD {
                readerHUD
            }
        }
        .onAppear {
            tts.onChapterFinished = {
                if let next = chapter?.nextId, !next.isEmpty {
                    Task {
                        await loadChapter(itemId: next)
                        if let paras = chapter?.paragraphs, !paras.isEmpty {
                            tts.start(paragraphs: paras, from: 0)
                        }
                    }
                }
            }
        }
        .onDisappear {
            tts.stop()
        }
        .task {
            await loadChapter(itemId: launch.itemId)
        }
    }

    private var readerHUD: some View {
        VStack {
            HStack {
                Button { dismiss() } label: {
                    Image(systemName: "chevron.left")
                        .font(.headline.bold())
                        .padding(8)
                }
                VStack(alignment: .leading, spacing: 1) {
                    Text(chapter?.bookTitle.isEmpty == false ? chapter!.bookTitle : launch.bookTitle)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                    if let c = chapter, c.total > 0 {
                        Text("第 \(c.index + 1) / \(c.total) 章")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }
                Spacer()
                Button {
                    if tts.isSpeaking {
                        tts.stop()
                    } else if let paras = chapter?.paragraphs, !paras.isEmpty {
                        tts.start(paragraphs: paras, from: 0)
                    }
                } label: {
                    Label(tts.isSpeaking ? "停止朗读" : "听书", systemImage: tts.isSpeaking ? "stop.circle.fill" : "headphones")
                        .font(.caption.weight(.semibold))
                }
                .buttonStyle(.bordered)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(.ultraThinMaterial)

            Spacer()

            VStack(spacing: 12) {
                HStack(spacing: 10) {
                    Text("字号")
                        .font(.caption)
                    Button("A-") { fontSize = max(14, fontSize - 2) }.buttonStyle(.bordered)
                    Text("\(Int(fontSize))").font(.caption.monospacedDigit())
                    Button("A+") { fontSize = min(32, fontSize + 2) }.buttonStyle(.bordered)
                    Spacer()
                    ForEach(ReaderTheme.allCases) { t in
                        Button {
                            theme = t
                        } label: {
                            Circle()
                                .fill(t.background)
                                .frame(width: 24, height: 24)
                                .overlay(Circle().stroke(theme == t ? Color.blue : Color.gray.opacity(0.4), lineWidth: theme == t ? 2.5 : 1))
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(.ultraThinMaterial)
        }
    }

    private func loadChapter(itemId: String) async {
        guard let client = store.client else { return }
        tts.stop()
        isLoading = true
        errorMessage = nil
        do {
            let loaded = try await client.readChapter(book: launch.bookId, item: itemId)
            chapter = loaded
            isLoading = false
            try? await client.saveReadProgress(ReadProgress(bookId: loaded.bookId, itemId: loaded.itemId, paragraph: 0))
        } catch {
            errorMessage = error.localizedDescription
            isLoading = false
        }
    }
}
