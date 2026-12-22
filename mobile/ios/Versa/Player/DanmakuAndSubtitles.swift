import Foundation
import Observation
import SwiftUI

// MARK: - Subtitle Parser (WebVTT + SRT)

struct SubtitleCue: Equatable, Sendable, Identifiable {
    let startSec: Double
    let endSec: Double
    let text: String
    var id: String { "\(startSec)-\(endSec)-\(text.prefix(16))" }
}

enum SubtitleParser {
    /// Parses WebVTT or SubRip (.srt) text into time-sorted subtitle cues.
    static func parse(_ raw: String) -> [SubtitleCue] {
        let normalized = raw
            .replacingOccurrences(of: "\u{FEFF}", with: "")
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")

        let blocks = normalized.components(separatedBy: "\n\n")
        var cues: [SubtitleCue] = []
        cues.reserveCapacity(blocks.count)

        for block in blocks {
            let lines = block
                .split(separator: "\n", omittingEmptySubsequences: false)
                .map { String($0).trimmingCharacters(in: .whitespaces) }
                .filter { !$0.isEmpty }
            guard !lines.isEmpty else { continue }
            if lines[0].hasPrefix("WEBVTT") || lines[0].hasPrefix("NOTE") || lines[0].hasPrefix("STYLE") {
                continue
            }

            var timeIdx: Int?
            for (idx, line) in lines.enumerated() where line.contains("-->") {
                timeIdx = idx
                break
            }
            guard let tIdx = timeIdx, tIdx + 1 < lines.count else { continue }

            let timeParts = lines[tIdx].components(separatedBy: "-->")
            guard timeParts.count == 2,
                  let start = parseTimestamp(timeParts[0]),
                  let end = parseTimestamp(timeParts[1].split(separator: " ").first.map(String.init) ?? "") else {
                continue
            }
            let body = lines[(tIdx + 1)...]
                .joined(separator: "\n")
                .replacingOccurrences(of: #"<[^>]+>"#, with: "", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            if !body.isEmpty && end > start {
                cues.append(SubtitleCue(startSec: start, endSec: end, text: body))
            }
        }
        return cues.sorted { $0.startSec < $1.startSec }
    }

    static func activeText(in cues: [SubtitleCue], at seconds: Double, bilingual: Bool) -> String {
        guard !cues.isEmpty else { return "" }
        let matched = cues.filter { seconds >= $0.startSec && seconds <= $0.endSec }
        guard !matched.isEmpty else { return "" }
        let combined = matched.map(\.text).joined(separator: "\n")
        if bilingual {
            return combined
        }
        return combined.split(separator: "\n").first.map(String.init) ?? combined
    }

    static func parseTimestamp(_ raw: String) -> Double? {
        let cleaned = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: ",", with: ".")
        let parts = cleaned.split(separator: ":")
        switch parts.count {
        case 3:
            guard let h = Double(parts[0]), let m = Double(parts[1]), let s = Double(parts[2]) else { return nil }
            return h * 3600 + m * 60 + s
        case 2:
            guard let m = Double(parts[0]), let s = Double(parts[1]) else { return nil }
            return m * 60 + s
        default:
            return nil
        }
    }
}

// MARK: - Danmaku Engine & Overlay

struct ActiveDanmaku: Identifiable, Sendable {
    let id = UUID()
    let item: DanmakuItem
    let lane: Int
    let spawnedAt: Double
    let duration: Double
}

enum DanmakuFilter {
    static func shouldShow(_ item: DanmakuItem, blockedKeywords: [String], density: Double, index: Int) -> Bool {
        if item.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return false }
        let lower = item.text.lowercased()
        for kw in blockedKeywords where !kw.isEmpty {
            if lower.contains(kw.lowercased()) { return false }
        }
        let clamped = min(max(density, 0.0), 1.0)
        if clamped <= 0 { return false }
        if clamped >= 1 { return true }
        let bucket = Int(1.0 / clamped)
        return bucket <= 1 || (index % bucket == 0)
    }
}

@MainActor
@Observable
final class DanmakuController {
    private(set) var visibleItems: [ActiveDanmaku] = []
    private(set) var liveMessages: [DanmakuItem] = []

    private var vodItems: [DanmakuItem] = []
    private var fetchedSegments: Set<Int> = []
    private var lastCursorSec: Double = -1
    private var nextIndex = 0
    private var laneCount = 6
    private var liveTask: Task<Void, Never>?

    var enabled: Bool = true
    var density: Double = 1.0
    var opacity: Double = 0.85
    var fontScale: Double = 1.0
    var areaFraction: Double = 0.35
    var blockKeywords: [String] = []

    func apply(settings: VersaSettings) {
        enabled = settings.danmaku
        density = settings.danmakuDensity
        opacity = settings.danmakuOpacity
        fontScale = settings.danmakuSize
        areaFraction = settings.danmakuArea
        blockKeywords = settings.danmakuBlock
    }

    func reset() {
        liveTask?.cancel()
        liveTask = nil
        visibleItems.removeAll()
        liveMessages.removeAll()
        vodItems.removeAll()
        fetchedSegments.removeAll()
        lastCursorSec = -1
        nextIndex = 0
    }

    func configure(for info: DanmakuInfo, client: CoreClient) {
        reset()
        guard info.supported else { return }
        switch info.mode {
        case .vod:
            guard !info.endpoint.isEmpty else { return }
            fetchSegment(1, endpoint: info.endpoint, client: client)
        case .live:
            guard !info.wsEndpoint.isEmpty else { return }
            startLiveStream(wsEndpoint: info.wsEndpoint, client: client)
        case .none:
            break
        }
    }

    func tick(currentSec: Double, info: DanmakuInfo?, client: CoreClient?) {
        guard enabled else {
            if !visibleItems.isEmpty { visibleItems.removeAll() }
            return
        }
        visibleItems.removeAll { currentSec - $0.spawnedAt > $0.duration || currentSec < $0.spawnedAt - 0.5 }

        guard let info, info.supported, info.mode == .vod else { return }
        if let client, !info.endpoint.isEmpty {
            let seg = Int(currentSec / 360.0) + 1
            if !fetchedSegments.contains(seg) {
                fetchSegment(seg, endpoint: info.endpoint, client: client)
            }
        }
        if abs(currentSec - lastCursorSec) > 3.0 {
            nextIndex = vodItems.firstIndex { $0.timeSec >= currentSec } ?? vodItems.count
        }
        lastCursorSec = currentSec

        while nextIndex < vodItems.count && vodItems[nextIndex].timeSec <= currentSec {
            let item = vodItems[nextIndex]
            let idx = nextIndex
            nextIndex += 1
            guard currentSec - item.timeSec < 2.0 else { continue }
            if DanmakuFilter.shouldShow(item, blockedKeywords: blockKeywords, density: density, index: idx) {
                spawn(item, at: currentSec)
            }
        }
    }

    private func fetchSegment(_ segment: Int, endpoint: String, client: CoreClient) {
        fetchedSegments.insert(segment)
        Task { [weak self] in
            guard let items = try? await client.danmaku(endpoint: endpoint, segment: segment) else { return }
            await MainActor.run {
                guard let self else { return }
                self.vodItems.append(contentsOf: items)
                self.vodItems.sort { $0.timeSec < $1.timeSec }
            }
        }
    }

    private func startLiveStream(wsEndpoint: String, client: CoreClient) {
        liveTask = Task { [weak self] in
            guard let socket = try? client.danmakuWebSocket(wsEndpoint: wsEndpoint) else { return }
            socket.resume()
            var count = 0
            while !Task.isCancelled {
                do {
                    let msg = try await socket.receive()
                    if case .string(let text) = msg,
                       let data = text.data(using: .utf8),
                       let item = try? CoreJSON.decoder().decode(DanmakuItem.self, from: data) {
                        count += 1
                        let idx = count
                        await MainActor.run {
                            guard let self else { return }
                            self.liveMessages.append(item)
                            if self.liveMessages.count > 120 {
                                self.liveMessages.removeFirst(self.liveMessages.count - 120)
                            }
                            if self.enabled && DanmakuFilter.shouldShow(item, blockedKeywords: self.blockKeywords, density: self.density, index: idx) {
                                self.spawn(item, at: Date().timeIntervalSinceReferenceDate)
                            }
                        }
                    }
                } catch {
                    break
                }
            }
            socket.cancel(with: .normalClosure, reason: nil)
        }
    }

    private func spawn(_ item: DanmakuItem, at time: Double) {
        let lane = visibleItems.count % max(1, laneCount)
        let active = ActiveDanmaku(item: item, lane: lane, spawnedAt: time, duration: 7.0)
        visibleItems.append(active)
        if visibleItems.count > 36 {
            visibleItems.removeFirst(visibleItems.count - 36)
        }
    }
}

struct DanmakuOverlayView: View {
    let controller: DanmakuController
    let currentSec: Double

    var body: some View {
        GeometryReader { geo in
            let maxHeight = geo.size.height * max(0.15, min(controller.areaFraction, 0.85))
            ZStack(alignment: .topLeading) {
                ForEach(controller.visibleItems) { active in
                    let elapsed = max(0, currentSec - active.spawnedAt)
                    let progress = min(1.0, elapsed / active.duration)
                    let y = CGFloat(active.lane) * (24 * controller.fontScale) + 8
                    if y < maxHeight {
                        let x = active.item.mode == 5 || active.item.mode == 4
                            ? geo.size.width * 0.5
                            : geo.size.width * (1.1 - progress * 1.4)
                        Text(active.item.text)
                            .font(.system(size: 14 * controller.fontScale, weight: .semibold))
                            .foregroundStyle(Color(hexString: active.item.color) ?? .white)
                            .shadow(color: .black.opacity(0.85), radius: 2, x: 1, y: 1)
                            .opacity(controller.opacity)
                            .lineLimit(1)
                            .position(x: x, y: y)
                    }
                }
            }
            .allowsHitTesting(false)
        }
    }
}

struct SubtitleOverlayView: View {
    let text: String
    var fontScale: Double = 1.0

    var body: some View {
        if !text.isEmpty {
            Text(text)
                .font(.system(size: 15 * fontScale, weight: .medium))
                .multilineTextAlignment(.center)
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(.black.opacity(0.65), in: RoundedRectangle(cornerRadius: 8))
                .padding(.horizontal, 20)
                .allowsHitTesting(false)
        }
    }
}
