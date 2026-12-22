import SwiftUI
import UIKit

extension Color {
    init?(hexString: String) {
        var hex = hexString.trimmingCharacters(in: .whitespacesAndNewlines)
        if hex.hasPrefix("#") { hex.removeFirst() }
        guard hex.count == 6 || hex.count == 8, let value = UInt64(hex, radix: 16) else { return nil }
        if hex.count == 6 {
            let r = Double((value >> 16) & 0xFF) / 255.0
            let g = Double((value >> 8) & 0xFF) / 255.0
            let b = Double(value & 0xFF) / 255.0
            self.init(red: r, green: g, blue: b)
        } else {
            let a = Double((value >> 24) & 0xFF) / 255.0
            let r = Double((value >> 16) & 0xFF) / 255.0
            let g = Double((value >> 8) & 0xFF) / 255.0
            let b = Double(value & 0xFF) / 255.0
            self.init(red: r, green: g, blue: b, opacity: a)
        }
    }
}

struct VersaPalette {
    let background: Color
    let surface: Color
    let elevated: Color
    let accent: Color

    static func forSettings(_ settings: VersaSettings, accentHex: String) -> VersaPalette {
        let accent = Color(hexString: accentHex) ?? Color.blue
        if settings.oledBlack || settings.theme == "oled" {
            return VersaPalette(
                background: .black,
                surface: Color(white: 0.08),
                elevated: Color(white: 0.14),
                accent: accent
            )
        }
        if settings.theme == "light" {
            return VersaPalette(
                background: Color(.systemGroupedBackground),
                surface: Color(.secondarySystemGroupedBackground),
                elevated: Color(.tertiarySystemGroupedBackground),
                accent: accent
            )
        }
        return VersaPalette(
            background: Color(red: 0.05, green: 0.07, blue: 0.11),
            surface: Color(red: 0.09, green: 0.12, blue: 0.18),
            elevated: Color(red: 0.14, green: 0.18, blue: 0.26),
            accent: accent
        )
    }
}

/// Platform badge icon that renders bundled PNG icons for built-in modes and
/// falls back cleanly to SF Symbols for future plugin/extension modes.
struct ModeIconView: View {
    let mode: Mode
    var accentHex: String? = nil
    var size: CGFloat = 28

    var body: some View {
        if let name = mode.assetIconName, UIImage(named: name) != nil {
            Image(name)
                .resizable()
                .scaledToFit()
                .frame(width: size, height: size)
                .clipShape(RoundedRectangle(cornerRadius: size * 0.24, style: .continuous))
        } else {
            ZStack {
                RoundedRectangle(cornerRadius: size * 0.24, style: .continuous)
                    .fill((Color(hexString: accentHex ?? mode.fallbackAccentHex) ?? .blue).gradient)
                Image(systemName: mode.sfSymbolFallback)
                    .font(.system(size: size * 0.5, weight: .semibold))
                    .foregroundStyle(.white)
            }
            .frame(width: size, height: size)
        }
    }
}

/// Async cover image backed by `CoverImagePipeline` (memory + disk cache, HEIC + loopback bypass).
struct CoverImageView: View {
    let url: String
    let source: Mode
    var cornerRadius: CGFloat = 10

    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Rectangle()
                .fill(
                    LinearGradient(
                        colors: [Color.white.opacity(0.08), Color.white.opacity(0.03)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
            if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
                    .transition(.opacity.animation(.easeIn(duration: 0.18)))
            } else {
                Image(systemName: source.sfSymbolFallback)
                    .font(.title3)
                    .foregroundStyle(.white.opacity(0.22))
            }
        }
        .clipped()
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .task(id: url) {
            image = await CoverImagePipeline.shared.image(for: url, source: source)
        }
    }
}

/// Reusable card tile for Shelves, Grids, Search Results, and History.
struct MediaCardTile: View {
    let card: MediaCard
    var aspectOverride: Aspect? = nil
    var onTap: () -> Void

    private var ratio: CGFloat {
        (aspectOverride ?? card.aspect).ratio
    }

    var body: some View {
        Button(action: onTap) {
            VStack(alignment: .leading, spacing: 6) {
                ZStack(alignment: .bottomLeading) {
                    Color.clear
                        .aspectRatio(ratio, contentMode: .fit)
                        .overlay {
                            CoverImageView(url: card.cover, source: card.source, cornerRadius: 10)
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                    // Top-left live / score pill & top-right badge pill
                    VStack {
                        HStack(spacing: 4) {
                            if card.isLive {
                                Label("直播", systemImage: "dot.radiowaves.left.and.right")
                                    .font(.system(size: 10, weight: .bold))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 3)
                                    .background(.red.opacity(0.9), in: Capsule())
                                    .foregroundStyle(.white)
                            } else if !card.score.isEmpty {
                                Text(card.score)
                                    .font(.system(size: 10, weight: .bold))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 3)
                                    .background(.orange.opacity(0.9), in: Capsule())
                                    .foregroundStyle(.white)
                            }
                            Spacer()
                            if !card.badge.isEmpty {
                                Text(card.badge)
                                    .font(.system(size: 10, weight: .semibold))
                                    .lineLimit(1)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 3)
                                    .background(.black.opacity(0.68), in: Capsule())
                                    .foregroundStyle(.white)
                            }
                        }
                        .padding(6)
                        Spacer()

                        if card.durationSec > 0 && !card.isLive {
                            HStack {
                                Spacer()
                                Text(PlaybackMath.formatTime(Double(card.durationSec)))
                                    .font(.system(size: 10, weight: .medium).monospacedDigit())
                                    .padding(.horizontal, 5)
                                    .padding(.vertical, 2)
                                    .background(.black.opacity(0.68), in: RoundedRectangle(cornerRadius: 4))
                                    .foregroundStyle(.white)
                            }
                            .padding(6)
                        }
                    }

                    if card.durationSec > 0 && card.progressSec > 0 {
                        let frac = min(1.0, Double(card.progressSec) / Double(card.durationSec))
                        GeometryReader { geo in
                            VStack {
                                Spacer()
                                ZStack(alignment: .leading) {
                                    Rectangle().fill(.white.opacity(0.25))
                                    Rectangle().fill(.blue).frame(width: geo.size.width * frac)
                                }
                                .frame(height: 3)
                            }
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                }

                Text(card.title.isEmpty ? "未命名" : card.title)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.primary)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)

                let meta = [card.author, card.subtitle].filter { !$0.isEmpty }.joined(separator: " · ")
                if !meta.isEmpty {
                    Text(meta)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
