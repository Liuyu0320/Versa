import Foundation
import SwiftUI

/// Shared JSON codecs matching internal/core wire format.
enum CoreJSON {
    static func decoder() -> JSONDecoder {
        JSONDecoder()
    }

    static func encoder() -> JSONEncoder {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.withoutEscapingSlashes]
        return encoder
    }
}

/// Type-safe JSON value for dynamic `extra` / `params` / `payload` wire maps.
enum AnyJSON: Hashable, Sendable, Codable {
    case null
    case bool(Bool)
    case int(Int64)
    case double(Double)
    case string(String)
    case array([AnyJSON])
    case object([String: AnyJSON])

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            self = .null
        } else if let b = try? container.decode(Bool.self) {
            self = .bool(b)
        } else if let i = try? container.decode(Int64.self) {
            self = .int(i)
        } else if let d = try? container.decode(Double.self) {
            self = .double(d)
        } else if let s = try? container.decode(String.self) {
            self = .string(s)
        } else if let arr = try? container.decode([AnyJSON].self) {
            self = .array(arr)
        } else if let obj = try? container.decode([String: AnyJSON].self) {
            self = .object(obj)
        } else {
            self = .null
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .null:
            try container.encodeNil()
        case .bool(let b):
            try container.encode(b)
        case .int(let i):
            try container.encode(i)
        case .double(let d):
            try container.encode(d)
        case .string(let s):
            try container.encode(s)
        case .array(let arr):
            try container.encode(arr)
        case .object(let obj):
            try container.encode(obj)
        }
    }

    var stringValue: String? {
        switch self {
        case .string(let s): return s
        case .int(let i): return String(i)
        case .double(let d): return String(d)
        case .bool(let b): return b ? "true" : "false"
        default: return nil
        }
    }

    var objectValue: [String: AnyJSON]? {
        if case .object(let obj) = self { return obj }
        return nil
    }
}

// MARK: - Extensible Platform Mode

/// Extensible mode identifier: known built-in platforms carry local fallback
/// metadata & icons, while any future Go core mode/plugin decodes seamlessly.
struct Mode: RawRepresentable, Hashable, Codable, Sendable, Identifiable {
    let rawValue: String
    var id: String { rawValue }

    init(rawValue: String) {
        self.rawValue = rawValue.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = try container.decode(String.self)
        self.init(rawValue: raw)
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(rawValue)
    }

    static let tvbox = Mode(rawValue: "tvbox")
    static let bili = Mode(rawValue: "bili")
    static let hongguo = Mode(rawValue: "hongguo")
    static let renren = Mode(rawValue: "renren")
    static let youtube = Mode(rawValue: "youtube")
    static let douyin = Mode(rawValue: "douyin")
    static let tiktok = Mode(rawValue: "tiktok")
    static let live = Mode(rawValue: "live")
    static let fanqie = Mode(rawValue: "fanqie")
    static let ximalaya = Mode(rawValue: "ximalaya")

    static let allBuiltins: [Mode] = [
        .tvbox, .bili, .hongguo, .renren, .youtube,
        .douyin, .tiktok, .live, .fanqie, .ximalaya,
    ]

    var fallbackName: String {
        switch self {
        case .tvbox: return "TVbox"
        case .bili: return "Bilibili"
        case .hongguo: return "红果"
        case .renren: return "Renren"
        case .youtube: return "YouTube"
        case .douyin: return "抖音"
        case .tiktok: return "TikTok"
        case .live: return "Live"
        case .fanqie: return "番茄"
        case .ximalaya: return "喜马拉雅"
        default: return rawValue.uppercased()
        }
    }

    var fallbackLabel: String {
        switch self {
        case .tvbox: return "影视"
        case .bili: return "哔哩哔哩"
        case .hongguo: return "红果短剧"
        case .renren: return "人人视频"
        case .youtube: return "YouTube"
        case .douyin: return "抖音"
        case .tiktok: return "TikTok"
        case .live: return "聚合直播"
        case .fanqie: return "番茄小说"
        case .ximalaya: return "喜马拉雅"
        default: return rawValue
        }
    }

    var fallbackAccentHex: String {
        switch self {
        case .tvbox: return "#0EA5E9"
        case .bili: return "#FB7299"
        case .hongguo: return "#FF4D4F"
        case .renren: return "#00B2FF"
        case .youtube: return "#FF0033"
        case .douyin: return "#FE2C55"
        case .tiktok: return "#25F4EE"
        case .live: return "#10B981"
        case .fanqie: return "#FA541C"
        case .ximalaya: return "#F86442"
        default: return "#3B82F6"
        }
    }

    var isVerticalDefault: Bool {
        self == .douyin || self == .hongguo || self == .tiktok
    }

    var isAudioOnlyDefault: Bool {
        self == .ximalaya
    }

    var assetIconName: String? {
        switch self {
        case .tvbox: return "mode_tvbox"
        case .bili: return "mode_bili"
        case .hongguo: return "mode_hongguo"
        case .renren: return "mode_renren"
        case .youtube: return "mode_youtube"
        case .douyin: return "mode_douyin"
        case .tiktok: return "mode_tiktok"
        case .live: return "mode_live"
        case .fanqie: return "mode_fanqie"
        case .ximalaya: return "mode_ximalaya"
        default: return nil
        }
    }

    var sfSymbolFallback: String {
        switch self {
        case .tvbox: return "film"
        case .bili: return "tv"
        case .hongguo: return "play.rectangle.on.rectangle"
        case .renren: return "popcorn"
        case .youtube: return "play.rectangle.fill"
        case .douyin: return "music.note"
        case .tiktok: return "waveform"
        case .live: return "dot.radiowaves.left.and.right"
        case .fanqie: return "book.fill"
        case .ximalaya: return "headphones"
        default: return "square.grid.2x2.fill"
        }
    }
}

enum ModeGroup: String, CaseIterable, Identifiable, Sendable {
    case shortVideo = "短视频 · 短剧"
    case videoVOD = "影视 · 视频"
    case liveHub = "聚合直播"
    case readListen = "阅读 · 听书"
    case extensions = "扩展平台"

    var id: String { rawValue }
    var title: String { rawValue }

    var builtinModes: [Mode] {
        switch self {
        case .shortVideo: return [.douyin, .hongguo, .tiktok]
        case .videoVOD: return [.tvbox, .bili, .youtube, .renren]
        case .liveHub: return [.live]
        case .readListen: return [.fanqie, .ximalaya]
        case .extensions: return []
        }
    }

    static func group(for mode: Mode) -> ModeGroup {
        for group in [ModeGroup.shortVideo, .videoVOD, .liveHub, .readListen] {
            if group.builtinModes.contains(mode) { return group }
        }
        return .extensions
    }

    static func groupedModes(from available: [ModeInfo], hidden: Set<Mode>) -> [(ModeGroup, [ModeInfo])] {
        let visible = available.filter { !hidden.contains($0.id) }
        var buckets: [ModeGroup: [ModeInfo]] = [:]
        for info in visible {
            let group = group(for: info.id)
            buckets[group, default: []].append(info)
        }
        return ModeGroup.allCases.compactMap { group in
            guard let items = buckets[group], !items.isEmpty else { return nil }
            return (group, items)
        }
    }
}

// MARK: - Runtime & Health

struct CoreStartConfig: Codable, Sendable, Equatable {
    var deviceId: String
    var deviceName: String
    var appVersion: String
    var systemProxy: String = ""
    var enableRemoteWeb: Bool = false
    var apiPort: Int = 0
    var remotePort: Int = 0
}

struct CoreEndpoint: Codable, Sendable, Equatable {
    var apiBaseUrl: String = ""
    var mediaBaseUrl: String = ""
    var remoteWebUrl: String = ""
    var token: String = ""
    var error: String = ""

    init(apiBaseUrl: String = "", mediaBaseUrl: String = "", remoteWebUrl: String = "", token: String = "", error: String = "") {
        self.apiBaseUrl = apiBaseUrl
        self.mediaBaseUrl = mediaBaseUrl
        self.remoteWebUrl = remoteWebUrl
        self.token = token
        self.error = error
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        apiBaseUrl = try c.decodeIfPresent(String.self, forKey: .apiBaseUrl) ?? ""
        mediaBaseUrl = try c.decodeIfPresent(String.self, forKey: .mediaBaseUrl) ?? ""
        remoteWebUrl = try c.decodeIfPresent(String.self, forKey: .remoteWebUrl) ?? ""
        token = try c.decodeIfPresent(String.self, forKey: .token) ?? ""
        error = try c.decodeIfPresent(String.self, forKey: .error) ?? ""
    }
}

struct Health: Codable, Sendable, Equatable {
    var ok: Bool = false
    var version: String = ""
    var remoteWebUrl: String = ""
    var companionOnline: Bool = false

    init(ok: Bool = false, version: String = "", remoteWebUrl: String = "", companionOnline: Bool = false) {
        self.ok = ok
        self.version = version
        self.remoteWebUrl = remoteWebUrl
        self.companionOnline = companionOnline
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        ok = try c.decodeIfPresent(Bool.self, forKey: .ok) ?? false
        version = try c.decodeIfPresent(String.self, forKey: .version) ?? ""
        remoteWebUrl = try c.decodeIfPresent(String.self, forKey: .remoteWebUrl) ?? ""
        companionOnline = try c.decodeIfPresent(Bool.self, forKey: .companionOnline) ?? false
    }
}

enum ErrorAction: String, Codable, Sendable {
    case none
    case login
    case proxy
    case companion
    case retry

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self)) ?? "none"
        self = ErrorAction(rawValue: raw) ?? .none
    }
}

struct ErrorDetail: Codable, Sendable, Equatable {
    var code: String = ""
    var message: String = ""
    var action: ErrorAction = .none

    init(code: String = "", message: String = "", action: ErrorAction = .none) {
        self.code = code
        self.message = message
        self.action = action
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        code = try c.decodeIfPresent(String.self, forKey: .code) ?? ""
        message = try c.decodeIfPresent(String.self, forKey: .message) ?? ""
        action = try c.decodeIfPresent(ErrorAction.self, forKey: .action) ?? .none
    }
}

struct ErrorBody: Codable, Sendable, Equatable {
    var error: ErrorDetail = ErrorDetail()

    init(error: ErrorDetail = ErrorDetail()) { self.error = error }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        error = try c.decodeIfPresent(ErrorDetail.self, forKey: .error) ?? ErrorDetail()
    }
}

// MARK: - Modes, Feeds & Details

struct ModeInfo: Codable, Sendable, Equatable, Identifiable {
    var id: Mode
    var name: String
    var label: String
    var accentColor: String
    var isVertical: Bool
    var ready: Bool
    var signedIn: Bool
    var needsLogin: Bool
    var needsProxy: Bool

    init(
        id: Mode,
        name: String? = nil,
        label: String? = nil,
        accentColor: String? = nil,
        isVertical: Bool? = nil,
        ready: Bool = true,
        signedIn: Bool = false,
        needsLogin: Bool = false,
        needsProxy: Bool = false
    ) {
        self.id = id
        self.name = name ?? id.fallbackName
        self.label = label ?? id.fallbackLabel
        self.accentColor = accentColor ?? id.fallbackAccentHex
        self.isVertical = isVertical ?? id.isVerticalDefault
        self.ready = ready
        self.signedIn = signedIn
        self.needsLogin = needsLogin
        self.needsProxy = needsProxy
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let id = try c.decode(Mode.self, forKey: .id)
        self.id = id
        self.name = try c.decodeIfPresent(String.self, forKey: .name) ?? id.fallbackName
        self.label = try c.decodeIfPresent(String.self, forKey: .label) ?? id.fallbackLabel
        self.accentColor = try c.decodeIfPresent(String.self, forKey: .accentColor) ?? id.fallbackAccentHex
        self.isVertical = try c.decodeIfPresent(Bool.self, forKey: .isVertical) ?? id.isVerticalDefault
        self.ready = try c.decodeIfPresent(Bool.self, forKey: .ready) ?? true
        self.signedIn = try c.decodeIfPresent(Bool.self, forKey: .signedIn) ?? false
        self.needsLogin = try c.decodeIfPresent(Bool.self, forKey: .needsLogin) ?? false
        self.needsProxy = try c.decodeIfPresent(Bool.self, forKey: .needsProxy) ?? false
    }
}

struct ModesResponse: Codable, Sendable, Equatable {
    var modes: [ModeInfo] = []

    init(modes: [ModeInfo] = []) { self.modes = modes }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        modes = try c.decodeIfPresent([ModeInfo].self, forKey: .modes) ?? []
    }
}

enum Aspect: String, Codable, Sendable {
    case landscape = "16:9"
    case poster = "2:3"
    case portrait = "3:4"
    case vertical = "9:16"

    var ratio: CGFloat {
        switch self {
        case .landscape: return 16.0 / 9.0
        case .poster: return 2.0 / 3.0
        case .portrait: return 3.0 / 4.0
        case .vertical: return 9.0 / 16.0
        }
    }

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self)) ?? "16:9"
        self = Aspect(rawValue: raw) ?? .landscape
    }
}

enum CoverFormat: String, Codable, Sendable {
    case auto
    case heic

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self)) ?? "auto"
        self = CoverFormat(rawValue: raw) ?? .auto
    }
}

struct MediaCard: Codable, Sendable, Hashable, Identifiable {
    var source: Mode
    var id: String
    var title: String = ""
    var subtitle: String = ""
    var author: String = ""
    var authorId: String = ""
    var cover: String = ""
    var coverFormat: CoverFormat = .auto
    var aspect: Aspect = .landscape
    var badge: String = ""
    var score: String = ""
    var durationSec: Int = 0
    var progressSec: Int = 0
    var episode: Int = 0
    var totalEpisodes: Int = 0
    var ref: Int64 = 0
    var isLive: Bool = false
    var isVertical: Bool = false
    var watchedAt: String? = nil
    var extra: [String: AnyJSON] = [:]

    var episodeIndex: Int { max(0, episode - 1) }

    var stableKey: String { "\(source.rawValue):\(id)" }

    init(
        source: Mode,
        id: String,
        title: String = "",
        subtitle: String = "",
        author: String = "",
        authorId: String = "",
        cover: String = "",
        coverFormat: CoverFormat = .auto,
        aspect: Aspect = .landscape,
        badge: String = "",
        score: String = "",
        durationSec: Int = 0,
        progressSec: Int = 0,
        episode: Int = 0,
        totalEpisodes: Int = 0,
        ref: Int64 = 0,
        isLive: Bool = false,
        isVertical: Bool = false,
        watchedAt: String? = nil,
        extra: [String: AnyJSON] = [:]
    ) {
        self.source = source
        self.id = id
        self.title = title
        self.subtitle = subtitle
        self.author = author
        self.authorId = authorId
        self.cover = cover
        self.coverFormat = coverFormat
        self.aspect = aspect
        self.badge = badge
        self.score = score
        self.durationSec = durationSec
        self.progressSec = progressSec
        self.episode = episode
        self.totalEpisodes = totalEpisodes
        self.ref = ref
        self.isLive = isLive
        self.isVertical = isVertical
        self.watchedAt = watchedAt
        self.extra = extra
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        source = try c.decode(Mode.self, forKey: .source)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        subtitle = try c.decodeIfPresent(String.self, forKey: .subtitle) ?? ""
        author = try c.decodeIfPresent(String.self, forKey: .author) ?? ""
        authorId = try c.decodeIfPresent(String.self, forKey: .authorId) ?? ""
        cover = try c.decodeIfPresent(String.self, forKey: .cover) ?? ""
        coverFormat = try c.decodeIfPresent(CoverFormat.self, forKey: .coverFormat) ?? .auto
        aspect = try c.decodeIfPresent(Aspect.self, forKey: .aspect) ?? .landscape
        badge = try c.decodeIfPresent(String.self, forKey: .badge) ?? ""
        score = try c.decodeIfPresent(String.self, forKey: .score) ?? ""
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec) ?? 0
        progressSec = try c.decodeIfPresent(Int.self, forKey: .progressSec) ?? 0
        episode = try c.decodeIfPresent(Int.self, forKey: .episode) ?? 0
        totalEpisodes = try c.decodeIfPresent(Int.self, forKey: .totalEpisodes) ?? 0
        ref = try c.decodeIfPresent(Int64.self, forKey: .ref) ?? 0
        isLive = try c.decodeIfPresent(Bool.self, forKey: .isLive) ?? false
        isVertical = try c.decodeIfPresent(Bool.self, forKey: .isVertical) ?? false
        watchedAt = try c.decodeIfPresent(String.self, forKey: .watchedAt)
        extra = try c.decodeIfPresent([String: AnyJSON].self, forKey: .extra) ?? [:]
    }
}

enum ChannelKind: String, Codable, Sendable {
    case shelves
    case grid
    case shortFeed = "short_feed"
    case live
    case mine
    case sources
    case disk

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self)) ?? "shelves"
        self = ChannelKind(rawValue: raw) ?? .shelves
    }
}

struct ChannelTab: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var title: String
    var kind: ChannelKind = .shelves

    init(id: String, title: String, kind: ChannelKind = .shelves) {
        self.id = id
        self.title = title
        self.kind = kind
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? id
        kind = try c.decodeIfPresent(ChannelKind.self, forKey: .kind) ?? .shelves
    }
}

struct ChannelsResponse: Codable, Sendable, Equatable {
    var channels: [ChannelTab] = []

    init(channels: [ChannelTab] = []) { self.channels = channels }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        channels = try c.decodeIfPresent([ChannelTab].self, forKey: .channels) ?? []
    }
}

struct FilterOption: Codable, Sendable, Equatable, Hashable {
    var value: String
    var label: String
}

struct FilterGroup: Codable, Sendable, Equatable, Identifiable {
    var key: String
    var label: String
    var options: [FilterOption] = []
    var id: String { key }

    init(key: String, label: String, options: [FilterOption] = []) {
        self.key = key
        self.label = label
        self.options = options
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = try c.decode(String.self, forKey: .key)
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? key
        options = try c.decodeIfPresent([FilterOption].self, forKey: .options) ?? []
    }
}

struct Shelf: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var title: String
    var aspect: Aspect = .landscape
    var items: [MediaCard] = []
    var hasMore: Bool = false
    var cursor: String = ""

    init(id: String, title: String, aspect: Aspect = .landscape, items: [MediaCard] = [], hasMore: Bool = false, cursor: String = "") {
        self.id = id
        self.title = title
        self.aspect = aspect
        self.items = items
        self.hasMore = hasMore
        self.cursor = cursor
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        aspect = try c.decodeIfPresent(Aspect.self, forKey: .aspect) ?? .landscape
        items = try c.decodeIfPresent([MediaCard].self, forKey: .items) ?? []
        hasMore = try c.decodeIfPresent(Bool.self, forKey: .hasMore) ?? false
        cursor = try c.decodeIfPresent(String.self, forKey: .cursor) ?? ""
    }
}

struct FeedPage: Codable, Sendable, Equatable {
    var hero: MediaCard? = nil
    var shelves: [Shelf] = []
    var items: [MediaCard] = []
    var filters: [FilterGroup] = []
    var nextCursor: String = ""
    var hasMore: Bool = false

    init(hero: MediaCard? = nil, shelves: [Shelf] = [], items: [MediaCard] = [], filters: [FilterGroup] = [], nextCursor: String = "", hasMore: Bool = false) {
        self.hero = hero
        self.shelves = shelves
        self.items = items
        self.filters = filters
        self.nextCursor = nextCursor
        self.hasMore = hasMore
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        hero = try? c.decodeIfPresent(MediaCard.self, forKey: .hero)
        shelves = try c.decodeIfPresent([Shelf].self, forKey: .shelves) ?? []
        items = try c.decodeIfPresent([MediaCard].self, forKey: .items) ?? []
        filters = try c.decodeIfPresent([FilterGroup].self, forKey: .filters) ?? []
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor) ?? ""
        hasMore = try c.decodeIfPresent(Bool.self, forKey: .hasMore) ?? false
    }
}

struct Episode: Codable, Sendable, Hashable, Identifiable {
    var index: Int
    var id: String = ""
    var title: String = ""
    var ref: Int64 = 0
    var durationSec: Int = 0
    var url: String = ""
    var extra: [String: AnyJSON] = [:]

    var displayTitle: String {
        title.isEmpty ? "第 \(index + 1) 集" : title
    }

    init(index: Int, id: String = "", title: String = "", ref: Int64 = 0, durationSec: Int = 0, url: String = "", extra: [String: AnyJSON] = [:]) {
        self.index = index
        self.id = id
        self.title = title
        self.ref = ref
        self.durationSec = durationSec
        self.url = url
        self.extra = extra
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        index = try c.decodeIfPresent(Int.self, forKey: .index) ?? 0
        let rawId = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        id = rawId.isEmpty ? "ep-\(index)" : rawId
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        ref = try c.decodeIfPresent(Int64.self, forKey: .ref) ?? 0
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec) ?? 0
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? ""
        extra = try c.decodeIfPresent([String: AnyJSON].self, forKey: .extra) ?? [:]
    }
}

struct Route: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var name: String = ""
    var episodes: [Episode] = []

    init(id: String, name: String = "", episodes: [Episode] = []) {
        self.id = id
        self.name = name
        self.episodes = episodes
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? id
        episodes = try c.decodeIfPresent([Episode].self, forKey: .episodes) ?? []
    }
}

struct Detail: Codable, Sendable, Equatable {
    var card: MediaCard? = nil
    var description: String = ""
    var tags: [String] = []
    var year: String = ""
    var area: String = ""
    var actors: [String] = []
    var routes: [Route] = []
    var resumeRouteId: String = ""
    var resumeEpisodeIndex: Int = 0
    var resumePositionSec: Int = 0
    var related: [MediaCard] = []
    var canCollect: Bool = false
    var collected: Bool = false
    var canFollow: Bool = false
    var followed: Bool = false

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        // Tolerate empty `{}` placeholder card objects gracefully.
        if let decoded = try? c.decodeIfPresent(MediaCard.self, forKey: .card), !decoded.id.isEmpty {
            card = decoded
        } else {
            card = nil
        }
        description = try c.decodeIfPresent(String.self, forKey: .description) ?? ""
        tags = try c.decodeIfPresent([String].self, forKey: .tags) ?? []
        year = try c.decodeIfPresent(String.self, forKey: .year) ?? ""
        area = try c.decodeIfPresent(String.self, forKey: .area) ?? ""
        actors = try c.decodeIfPresent([String].self, forKey: .actors) ?? []
        routes = try c.decodeIfPresent([Route].self, forKey: .routes) ?? []
        resumeRouteId = try c.decodeIfPresent(String.self, forKey: .resumeRouteId) ?? ""
        resumeEpisodeIndex = try c.decodeIfPresent(Int.self, forKey: .resumeEpisodeIndex) ?? 0
        resumePositionSec = try c.decodeIfPresent(Int.self, forKey: .resumePositionSec) ?? 0
        related = try c.decodeIfPresent([MediaCard].self, forKey: .related) ?? []
        canCollect = try c.decodeIfPresent(Bool.self, forKey: .canCollect) ?? false
        collected = try c.decodeIfPresent(Bool.self, forKey: .collected) ?? false
        canFollow = try c.decodeIfPresent(Bool.self, forKey: .canFollow) ?? false
        followed = try c.decodeIfPresent(Bool.self, forKey: .followed) ?? false
    }
}

struct Comment: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var author: String = ""
    var avatar: String = ""
    var text: String = ""
    var timeText: String = ""
    var likeCount: Int64 = 0
    var replyCount: Int64 = 0

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        author = try c.decodeIfPresent(String.self, forKey: .author) ?? ""
        avatar = try c.decodeIfPresent(String.self, forKey: .avatar) ?? ""
        text = try c.decodeIfPresent(String.self, forKey: .text) ?? ""
        timeText = try c.decodeIfPresent(String.self, forKey: .timeText) ?? ""
        likeCount = try c.decodeIfPresent(Int64.self, forKey: .likeCount) ?? 0
        replyCount = try c.decodeIfPresent(Int64.self, forKey: .replyCount) ?? 0
    }
}

struct CommentPage: Codable, Sendable, Equatable {
    var items: [Comment] = []
    var nextCursor: String = ""
    var hasMore: Bool = false

    init(items: [Comment] = [], nextCursor: String = "", hasMore: Bool = false) {
        self.items = items
        self.nextCursor = nextCursor
        self.hasMore = hasMore
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = try c.decodeIfPresent([Comment].self, forKey: .items) ?? []
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor) ?? ""
        hasMore = try c.decodeIfPresent(Bool.self, forKey: .hasMore) ?? false
    }
}

// MARK: - Playback, Danmaku & Subtitles

struct PlayRequest: Codable, Sendable, Equatable {
    var source: Mode
    var id: String
    var routeId: String = ""
    var episodeIndex: Int = 0
    var episodeId: String = ""
    var quality: String = ""
    var extra: [String: AnyJSON] = [:]
}

enum StreamKind: Sendable, Equatable {
    case hls
    case dash
    case progressive
}

struct QualityOption: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var label: String = ""
    var active: Bool = false

    init(id: String, label: String = "", active: Bool = false) {
        self.id = id
        self.label = label.isEmpty ? id : label
        self.active = active
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? id
        active = try c.decodeIfPresent(Bool.self, forKey: .active) ?? false
    }
}

struct RouteOption: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var name: String = ""
    var active: Bool = false

    init(id: String, name: String = "", active: Bool = false) {
        self.id = id
        self.name = name.isEmpty ? id : name
        self.active = active
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? id
        active = try c.decodeIfPresent(Bool.self, forKey: .active) ?? false
    }
}

enum SubtitleFormat: String, Codable, Sendable {
    case vtt
    case srt

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self))?.lowercased() ?? "vtt"
        self = SubtitleFormat(rawValue: raw) ?? .vtt
    }
}

struct SubtitleTrack: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var label: String = ""
    var lang: String = ""
    var url: String = ""
    var format: SubtitleFormat = .vtt
    var bilingual: Bool = false

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? id
        lang = try c.decodeIfPresent(String.self, forKey: .lang) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? ""
        format = try c.decodeIfPresent(SubtitleFormat.self, forKey: .format) ?? .vtt
        bilingual = try c.decodeIfPresent(Bool.self, forKey: .bilingual) ?? false
    }
}

enum DanmakuMode: String, Codable, Sendable {
    case vod
    case live
    case none

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self))?.lowercased() ?? "none"
        self = DanmakuMode(rawValue: raw) ?? .none
    }
}

struct DanmakuInfo: Codable, Sendable, Equatable {
    var supported: Bool = false
    var mode: DanmakuMode = .none
    var endpoint: String = ""
    var wsEndpoint: String = ""

    init(supported: Bool = false, mode: DanmakuMode = .none, endpoint: String = "", wsEndpoint: String = "") {
        self.supported = supported
        self.mode = mode
        self.endpoint = endpoint
        self.wsEndpoint = wsEndpoint
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        supported = try c.decodeIfPresent(Bool.self, forKey: .supported) ?? false
        mode = try c.decodeIfPresent(DanmakuMode.self, forKey: .mode) ?? .none
        endpoint = try c.decodeIfPresent(String.self, forKey: .endpoint) ?? ""
        wsEndpoint = try c.decodeIfPresent(String.self, forKey: .wsEndpoint) ?? ""
    }
}

struct PlayActions: Codable, Sendable, Equatable {
    var canLike: Bool = false
    var liked: Bool = false
    var canCollect: Bool = false
    var collected: Bool = false
    var canFollow: Bool = false
    var followed: Bool = false
    var likeCount: Int64 = 0
    var commentCount: Int64 = 0

    init(
        canLike: Bool = false, liked: Bool = false, canCollect: Bool = false, collected: Bool = false,
        canFollow: Bool = false, followed: Bool = false, likeCount: Int64 = 0, commentCount: Int64 = 0
    ) {
        self.canLike = canLike
        self.liked = liked
        self.canCollect = canCollect
        self.collected = collected
        self.canFollow = canFollow
        self.followed = followed
        self.likeCount = likeCount
        self.commentCount = commentCount
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        canLike = try c.decodeIfPresent(Bool.self, forKey: .canLike) ?? false
        liked = try c.decodeIfPresent(Bool.self, forKey: .liked) ?? false
        canCollect = try c.decodeIfPresent(Bool.self, forKey: .canCollect) ?? false
        collected = try c.decodeIfPresent(Bool.self, forKey: .collected) ?? false
        canFollow = try c.decodeIfPresent(Bool.self, forKey: .canFollow) ?? false
        followed = try c.decodeIfPresent(Bool.self, forKey: .followed) ?? false
        likeCount = try c.decodeIfPresent(Int64.self, forKey: .likeCount) ?? 0
        commentCount = try c.decodeIfPresent(Int64.self, forKey: .commentCount) ?? 0
    }
}

struct PlaySession: Codable, Sendable, Equatable {
    var sessionId: String
    var source: Mode
    var id: String
    var title: String = ""
    var subtitle: String = ""
    var author: String = ""
    var cover: String = ""
    var isLive: Bool = false
    var isVertical: Bool = false
    var aspectRatio: Double = 16.0 / 9.0
    var streamUrl: String
    var streamType: String = ""
    var headers: [String: String] = [:]
    var audioUrl: String = ""
    var durationSec: Int = 0
    var resumePositionSec: Int = 0
    var skipIntroSec: Int = 0
    var skipOutroSec: Int = 0
    var qualities: [QualityOption] = []
    var routes: [RouteOption] = []
    var episodes: [Episode] = []
    var currentEpisodeIndex: Int = 0
    var subtitles: [SubtitleTrack] = []
    var danmaku: DanmakuInfo = DanmakuInfo()
    var actions: PlayActions = PlayActions()
    var nextCard: MediaCard? = nil

    var effectiveURL: URL? {
        let candidate = streamUrl.isEmpty ? audioUrl : streamUrl
        return URL(string: candidate)
    }

    var streamKind: StreamKind {
        switch streamType.lowercased() {
        case "hls", "m3u8": return .hls
        case "dash", "mpd": return .dash
        case "mp4", "progressive", "flv", "mkv", "ts", "m4a", "mp3", "aac": return .progressive
        default:
            let path = streamUrl.components(separatedBy: "?").first?.lowercased() ?? ""
            if path.hasSuffix(".m3u8") || path.hasSuffix(".m3u") { return .hls }
            if path.hasSuffix(".mpd") { return .dash }
            return .progressive
        }
    }

    var isAudioOnly: Bool {
        source == .ximalaya || (streamUrl.isEmpty && !audioUrl.isEmpty)
    }

    init(
        sessionId: String,
        source: Mode,
        id: String,
        title: String = "",
        subtitle: String = "",
        author: String = "",
        cover: String = "",
        isLive: Bool = false,
        isVertical: Bool = false,
        aspectRatio: Double = 16.0 / 9.0,
        streamUrl: String,
        streamType: String = "",
        headers: [String: String] = [:],
        audioUrl: String = "",
        durationSec: Int = 0,
        resumePositionSec: Int = 0,
        skipIntroSec: Int = 0,
        skipOutroSec: Int = 0,
        qualities: [QualityOption] = [],
        routes: [RouteOption] = [],
        episodes: [Episode] = [],
        currentEpisodeIndex: Int = 0,
        subtitles: [SubtitleTrack] = [],
        danmaku: DanmakuInfo = DanmakuInfo(),
        actions: PlayActions = PlayActions(),
        nextCard: MediaCard? = nil
    ) {
        self.sessionId = sessionId
        self.source = source
        self.id = id
        self.title = title
        self.subtitle = subtitle
        self.author = author
        self.cover = cover
        self.isLive = isLive
        self.isVertical = isVertical
        self.aspectRatio = aspectRatio
        self.streamUrl = streamUrl
        self.streamType = streamType
        self.headers = headers
        self.audioUrl = audioUrl
        self.durationSec = durationSec
        self.resumePositionSec = resumePositionSec
        self.skipIntroSec = skipIntroSec
        self.skipOutroSec = skipOutroSec
        self.qualities = qualities
        self.routes = routes
        self.episodes = episodes
        self.currentEpisodeIndex = currentEpisodeIndex
        self.subtitles = subtitles
        self.danmaku = danmaku
        self.actions = actions
        self.nextCard = nextCard
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        sessionId = try c.decode(String.self, forKey: .sessionId)
        source = try c.decode(Mode.self, forKey: .source)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        subtitle = try c.decodeIfPresent(String.self, forKey: .subtitle) ?? ""
        author = try c.decodeIfPresent(String.self, forKey: .author) ?? ""
        cover = try c.decodeIfPresent(String.self, forKey: .cover) ?? ""
        isLive = try c.decodeIfPresent(Bool.self, forKey: .isLive) ?? false
        isVertical = try c.decodeIfPresent(Bool.self, forKey: .isVertical) ?? false
        aspectRatio = try c.decodeIfPresent(Double.self, forKey: .aspectRatio) ?? (16.0 / 9.0)
        streamUrl = try c.decodeIfPresent(String.self, forKey: .streamUrl) ?? ""
        streamType = try c.decodeIfPresent(String.self, forKey: .streamType) ?? ""
        headers = try c.decodeIfPresent([String: String].self, forKey: .headers) ?? [:]
        audioUrl = try c.decodeIfPresent(String.self, forKey: .audioUrl) ?? ""
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec) ?? 0
        resumePositionSec = try c.decodeIfPresent(Int.self, forKey: .resumePositionSec) ?? 0
        skipIntroSec = try c.decodeIfPresent(Int.self, forKey: .skipIntroSec) ?? 0
        skipOutroSec = try c.decodeIfPresent(Int.self, forKey: .skipOutroSec) ?? 0
        qualities = try c.decodeIfPresent([QualityOption].self, forKey: .qualities) ?? []
        routes = try c.decodeIfPresent([RouteOption].self, forKey: .routes) ?? []
        episodes = try c.decodeIfPresent([Episode].self, forKey: .episodes) ?? []
        currentEpisodeIndex = try c.decodeIfPresent(Int.self, forKey: .currentEpisodeIndex) ?? 0
        subtitles = try c.decodeIfPresent([SubtitleTrack].self, forKey: .subtitles) ?? []
        danmaku = try c.decodeIfPresent(DanmakuInfo.self, forKey: .danmaku) ?? DanmakuInfo()
        actions = try c.decodeIfPresent(PlayActions.self, forKey: .actions) ?? PlayActions()
        nextCard = try? c.decodeIfPresent(MediaCard.self, forKey: .nextCard)
    }
}

struct ProgressReport: Codable, Sendable, Equatable {
    var sessionId: String
    var source: Mode
    var id: String
    var episodeIndex: Int = 0
    var ref: Int64 = 0
    var positionSec: Int
    var durationSec: Int
    var finished: Bool = false
    var card: MediaCard
}

enum InteractAction: String, Codable, Sendable {
    case like
    case collect
    case follow
    case coin
    case triple
}

struct InteractRequest: Codable, Sendable, Equatable {
    var source: Mode
    var id: String
    var authorId: String = ""
    var action: InteractAction
    var on: Bool = true
}

struct DanmakuItem: Codable, Sendable, Equatable, Identifiable {
    var id: String { "\(timeSec)-\(mode)-\(text)" }
    var timeSec: Double = 0
    var text: String
    var color: String = "#FFFFFF"
    var mode: Int = 1 // 1 scroll, 4 bottom, 5 top
    var size: Int = 25

    init(timeSec: Double = 0, text: String, color: String = "#FFFFFF", mode: Int = 1, size: Int = 25) {
        self.timeSec = timeSec
        self.text = text
        self.color = color
        self.mode = mode
        self.size = size
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        timeSec = try c.decodeIfPresent(Double.self, forKey: .timeSec) ?? 0
        text = try c.decodeIfPresent(String.self, forKey: .text) ?? ""
        color = try c.decodeIfPresent(String.self, forKey: .color) ?? "#FFFFFF"
        if let m = try? c.decode(Int.self, forKey: .mode) {
            mode = m
        } else if let s = try? c.decode(String.self, forKey: .mode), let m = Int(s) {
            mode = m
        } else {
            mode = 1
        }
        size = try c.decodeIfPresent(Int.self, forKey: .size) ?? 25
    }
}

struct DanmakuPage: Codable, Sendable, Equatable {
    var items: [DanmakuItem] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = try c.decodeIfPresent([DanmakuItem].self, forKey: .items) ?? []
    }
}

// MARK: - Search & History

struct SearchSection: Codable, Sendable, Equatable, Identifiable {
    var source: Mode
    var label: String
    var items: [MediaCard] = []
    var error: String = ""
    var nextCursor: String = ""
    var id: String { source.rawValue }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let src = try c.decode(Mode.self, forKey: .source)
        source = src
        label = try c.decodeIfPresent(String.self, forKey: .label) ?? src.fallbackLabel
        items = try c.decodeIfPresent([MediaCard].self, forKey: .items) ?? []
        error = try c.decodeIfPresent(String.self, forKey: .error) ?? ""
        nextCursor = try c.decodeIfPresent(String.self, forKey: .nextCursor) ?? ""
    }
}

struct SearchResponse: Codable, Sendable, Equatable {
    var sections: [SearchSection] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        sections = try c.decodeIfPresent([SearchSection].self, forKey: .sections) ?? []
    }
}

struct SuggestResponse: Codable, Sendable, Equatable {
    var suggestions: [String] = []
    var hot: [String] = []
    var recent: [String] = []

    init(suggestions: [String] = [], hot: [String] = [], recent: [String] = []) {
        self.suggestions = suggestions
        self.hot = hot
        self.recent = recent
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        suggestions = try c.decodeIfPresent([String].self, forKey: .suggestions) ?? []
        hot = try c.decodeIfPresent([String].self, forKey: .hot) ?? []
        recent = try c.decodeIfPresent([String].self, forKey: .recent) ?? []
    }
}

struct HistoryResponse: Codable, Sendable, Equatable {
    var items: [MediaCard] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        items = try c.decodeIfPresent([MediaCard].self, forKey: .items) ?? []
    }
}

// MARK: - TVBox Sources, Presets, Disks & Live

struct SourceEntry: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var name: String = ""
    var url: String = ""
    var kind: String = ""
    var active: Bool = false

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? ""
        active = try c.decodeIfPresent(Bool.self, forKey: .active) ?? false
    }
}

struct TVBoxSources: Codable, Sendable, Equatable {
    var subscriptions: [SourceEntry] = []
    var disks: [SourceEntry] = []
    var lives: [SourceEntry] = []
    var activeSubId: String = ""
    var tmdbKey: String = ""
    var skippedType3: [String] = []

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        subscriptions = try c.decodeIfPresent([SourceEntry].self, forKey: .subscriptions) ?? []
        disks = try c.decodeIfPresent([SourceEntry].self, forKey: .disks) ?? []
        lives = try c.decodeIfPresent([SourceEntry].self, forKey: .lives) ?? []
        activeSubId = try c.decodeIfPresent(String.self, forKey: .activeSubId) ?? ""
        tmdbKey = try c.decodeIfPresent(String.self, forKey: .tmdbKey) ?? ""
        skippedType3 = try c.decodeIfPresent([String].self, forKey: .skippedType3) ?? []
    }
}

struct TVSourceInput: Codable, Sendable, Equatable {
    var kind: String // sub | disk | live | tmdb
    var name: String = ""
    var url: String = ""
    var type: String = "" // openlist | webdav
    var username: String = ""
    var password: String = ""
    var token: String = ""
}

struct TVSourceAdded: Codable, Sendable, Equatable {
    var id: String = ""
    var kind: String = ""
    var name: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
    }
}

struct TVPreset: Codable, Sendable, Equatable, Identifiable {
    var name: String
    var url: String
    var id: String { url }
}

struct TVPresetsResponse: Codable, Sendable, Equatable {
    var presets: [TVPreset] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        presets = try c.decodeIfPresent([TVPreset].self, forKey: .presets) ?? []
    }
}

struct DiskEntry: Codable, Sendable, Equatable, Identifiable {
    var id: String = ""
    var cover: String = ""
    var name: String
    var path: String
    var isDir: Bool = false
    var size: Int64 = 0
    var isVideo: Bool = false
    var url: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? path
        cover = try c.decodeIfPresent(String.self, forKey: .cover) ?? ""
        isDir = try c.decodeIfPresent(Bool.self, forKey: .isDir) ?? false
        size = try c.decodeIfPresent(Int64.self, forKey: .size) ?? 0
        isVideo = try c.decodeIfPresent(Bool.self, forKey: .isVideo) ?? false
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? ""
    }
}

struct DiskListing: Codable, Sendable, Equatable {
    var entries: [DiskEntry] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        entries = try c.decodeIfPresent([DiskEntry].self, forKey: .entries) ?? []
    }
}

struct LiveChannel: Codable, Sendable, Equatable, Identifiable {
    var id: String
    var name: String
    var logo: String = ""
    var urls: [String] = []
    var group: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        logo = try c.decodeIfPresent(String.self, forKey: .logo) ?? ""
        urls = try c.decodeIfPresent([String].self, forKey: .urls) ?? []
        group = try c.decodeIfPresent(String.self, forKey: .group) ?? ""
    }
}

struct LiveGroup: Codable, Sendable, Equatable, Identifiable {
    var name: String
    var channels: [LiveChannel] = []
    var id: String { name }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        channels = try c.decodeIfPresent([LiveChannel].self, forKey: .channels) ?? []
    }
}

struct LiveGroups: Codable, Sendable, Equatable {
    var groups: [LiveGroup] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        groups = try c.decodeIfPresent([LiveGroup].self, forKey: .groups) ?? []
    }
}

// MARK: - Fanqie Reader

struct ReadChapter: Codable, Sendable, Equatable {
    var bookId: String
    var bookTitle: String = ""
    var itemId: String
    var title: String = ""
    var index: Int = 0
    var total: Int = 0
    var prevId: String = ""
    var nextId: String = ""
    var paragraphs: [String] = []
    var paragraph: Int = 0
    var locked: Bool = false
    var notice: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bookId = try c.decode(String.self, forKey: .bookId)
        bookTitle = try c.decodeIfPresent(String.self, forKey: .bookTitle) ?? ""
        itemId = try c.decode(String.self, forKey: .itemId)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        index = try c.decodeIfPresent(Int.self, forKey: .index) ?? 0
        total = try c.decodeIfPresent(Int.self, forKey: .total) ?? 0
        prevId = try c.decodeIfPresent(String.self, forKey: .prevId) ?? ""
        nextId = try c.decodeIfPresent(String.self, forKey: .nextId) ?? ""
        paragraphs = try c.decodeIfPresent([String].self, forKey: .paragraphs) ?? []
        paragraph = try c.decodeIfPresent(Int.self, forKey: .paragraph) ?? 0
        locked = try c.decodeIfPresent(Bool.self, forKey: .locked) ?? false
        notice = try c.decodeIfPresent(String.self, forKey: .notice) ?? ""
    }
}

struct ReadProgress: Codable, Sendable, Equatable {
    var bookId: String
    var itemId: String
    var paragraph: Int
}

// MARK: - Auth

struct AuthModeStatus: Codable, Sendable, Equatable {
    var signedIn: Bool = false
    var account: String = ""
    var canQr: Bool = false
    var canImport: Bool = false

    init(signedIn: Bool = false, account: String = "", canQr: Bool = false, canImport: Bool = false) {
        self.signedIn = signedIn
        self.account = account
        self.canQr = canQr
        self.canImport = canImport
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        signedIn = try c.decodeIfPresent(Bool.self, forKey: .signedIn) ?? false
        account = try c.decodeIfPresent(String.self, forKey: .account) ?? ""
        canQr = try c.decodeIfPresent(Bool.self, forKey: .canQr) ?? false
        canImport = try c.decodeIfPresent(Bool.self, forKey: .canImport) ?? false
    }
}

struct AuthStatus: Codable, Sendable, Equatable {
    var modes: [String: AuthModeStatus] = [:]

    init(modes: [String: AuthModeStatus] = [:]) { self.modes = modes }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        modes = try c.decodeIfPresent([String: AuthModeStatus].self, forKey: .modes) ?? [:]
    }
}

struct QRStart: Codable, Sendable, Equatable {
    var sessionId: String
    var qrUrl: String = ""
    var userCode: String = ""
    var verificationUrl: String = ""
    var expiresInSec: Int = 180
    var pollIntervalSec: Int = 2
    var hint: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        sessionId = try c.decode(String.self, forKey: .sessionId)
        qrUrl = try c.decodeIfPresent(String.self, forKey: .qrUrl) ?? ""
        userCode = try c.decodeIfPresent(String.self, forKey: .userCode) ?? ""
        verificationUrl = try c.decodeIfPresent(String.self, forKey: .verificationUrl) ?? ""
        expiresInSec = try c.decodeIfPresent(Int.self, forKey: .expiresInSec) ?? 180
        pollIntervalSec = try c.decodeIfPresent(Int.self, forKey: .pollIntervalSec) ?? 2
        hint = try c.decodeIfPresent(String.self, forKey: .hint) ?? ""
    }
}

struct QRPoll: Codable, Sendable, Equatable {
    var status: String = "waiting"
    var account: String = ""
    var message: String = ""
    var qrUrl: String = ""
    var slowDown: Bool = false

    var isDone: Bool { status == "confirmed" || status == "success" || status == "ok" }
    var isDead: Bool { status == "expired" || status == "failed" || status == "canceled" }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        status = try c.decodeIfPresent(String.self, forKey: .status) ?? "waiting"
        account = try c.decodeIfPresent(String.self, forKey: .account) ?? ""
        message = try c.decodeIfPresent(String.self, forKey: .message) ?? ""
        qrUrl = try c.decodeIfPresent(String.self, forKey: .qrUrl) ?? ""
        slowDown = try c.decodeIfPresent(Bool.self, forKey: .slowDown) ?? false
    }
}

struct WebAuthCookie: Codable, Sendable, Equatable {
    var name: String
    var value: String
    var domain: String = ""
    var path: String = "/"
}

// MARK: - Settings & Updates

struct VersaSettings: Codable, Sendable, Equatable {
    var theme: String = "dark"
    var proxyUrl: String = ""
    var skipLive: Bool = false
    var autoNext: Bool = true
    var danmaku: Bool = true
    var danmakuDensity: Double = 1.0
    var danmakuSize: Double = 1.0
    var danmakuOpacity: Double = 0.85
    var danmakuArea: Double = 0.35
    var danmakuBlock: [String] = []
    var subtitles: Bool = true
    var subtitleBilingual: Bool = true
    var subtitleSize: Double = 1.0
    var oledBlack: Bool = false
    var skipIntroOutro: Bool = true
    var tiktokRegion: String = "US"
    var defaultMode: Mode = .tvbox
    var preferredQuality: String = ""
    var hiddenModes: [Mode] = []
    var newModesDisabled: Bool = false
    var knownModes: [Mode] = []
    var shareTVSources: Bool = true
    var contentRestrict: Bool = true

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        theme = try c.decodeIfPresent(String.self, forKey: .theme) ?? "dark"
        proxyUrl = try c.decodeIfPresent(String.self, forKey: .proxyUrl) ?? ""
        skipLive = try c.decodeIfPresent(Bool.self, forKey: .skipLive) ?? false
        autoNext = try c.decodeIfPresent(Bool.self, forKey: .autoNext) ?? true
        danmaku = try c.decodeIfPresent(Bool.self, forKey: .danmaku) ?? true
        danmakuDensity = try c.decodeIfPresent(Double.self, forKey: .danmakuDensity) ?? 1.0
        danmakuSize = try c.decodeIfPresent(Double.self, forKey: .danmakuSize) ?? 1.0
        danmakuOpacity = try c.decodeIfPresent(Double.self, forKey: .danmakuOpacity) ?? 0.85
        danmakuArea = try c.decodeIfPresent(Double.self, forKey: .danmakuArea) ?? 0.35
        danmakuBlock = try c.decodeIfPresent([String].self, forKey: .danmakuBlock) ?? []
        subtitles = try c.decodeIfPresent(Bool.self, forKey: .subtitles) ?? true
        subtitleBilingual = try c.decodeIfPresent(Bool.self, forKey: .subtitleBilingual) ?? true
        subtitleSize = try c.decodeIfPresent(Double.self, forKey: .subtitleSize) ?? 1.0
        oledBlack = try c.decodeIfPresent(Bool.self, forKey: .oledBlack) ?? false
        skipIntroOutro = try c.decodeIfPresent(Bool.self, forKey: .skipIntroOutro) ?? true
        tiktokRegion = try c.decodeIfPresent(String.self, forKey: .tiktokRegion) ?? "US"
        defaultMode = try c.decodeIfPresent(Mode.self, forKey: .defaultMode) ?? .tvbox
        preferredQuality = try c.decodeIfPresent(String.self, forKey: .preferredQuality) ?? ""
        hiddenModes = try c.decodeIfPresent([Mode].self, forKey: .hiddenModes) ?? []
        newModesDisabled = try c.decodeIfPresent(Bool.self, forKey: .newModesDisabled) ?? false
        knownModes = try c.decodeIfPresent([Mode].self, forKey: .knownModes) ?? []
        shareTVSources = try c.decodeIfPresent(Bool.self, forKey: .shareTVSources) ?? true
        contentRestrict = try c.decodeIfPresent(Bool.self, forKey: .contentRestrict) ?? true
    }
}

struct TVUpdate: Codable, Sendable, Equatable {
    var current: String = ""
    var latest: String = ""
    var newer: Bool = false
    var notes: String = ""
    var asset: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        current = try c.decodeIfPresent(String.self, forKey: .current) ?? ""
        latest = try c.decodeIfPresent(String.self, forKey: .latest) ?? ""
        newer = try c.decodeIfPresent(Bool.self, forKey: .newer) ?? false
        notes = try c.decodeIfPresent(String.self, forKey: .notes) ?? ""
        asset = try c.decodeIfPresent(String.self, forKey: .asset) ?? ""
    }
}

struct TVDownload: Codable, Sendable, Equatable {
    var state: String = ""
    var asset: String = ""
    var done: Int64 = 0
    var total: Int64 = 0
    var path: String = ""
    var error: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        state = try c.decodeIfPresent(String.self, forKey: .state) ?? ""
        asset = try c.decodeIfPresent(String.self, forKey: .asset) ?? ""
        done = try c.decodeIfPresent(Int64.self, forKey: .done) ?? 0
        total = try c.decodeIfPresent(Int64.self, forKey: .total) ?? 0
        path = try c.decodeIfPresent(String.self, forKey: .path) ?? ""
        error = try c.decodeIfPresent(String.self, forKey: .error) ?? ""
    }
}

struct ProxyUpdate: Codable, Sendable, Equatable {
    var proxyUrl: String
}

// MARK: - Companion

struct CompanionPeer: Codable, Sendable, Equatable, Identifiable {
    var id: String = ""
    var name: String = ""
    var host: String
    var port: Int
    var ver: String = ""

    init(id: String = "", name: String = "", host: String, port: Int, ver: String = "") {
        self.id = id.isEmpty ? "\(host):\(port)" : id
        self.name = name
        self.host = host
        self.port = port
        self.ver = ver
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        host = try c.decode(String.self, forKey: .host)
        port = try c.decode(Int.self, forKey: .port)
        let rawId = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        id = rawId.isEmpty ? "\(host):\(port)" : rawId
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? host
        ver = try c.decodeIfPresent(String.self, forKey: .ver) ?? ""
    }
}

struct CompanionPeers: Codable, Sendable, Equatable {
    var peers: [CompanionPeer] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        peers = try c.decodeIfPresent([CompanionPeer].self, forKey: .peers) ?? []
    }
}

struct PairRequest: Codable, Sendable, Equatable {
    var host: String
    var port: Int
    var code: String
}

struct PairResult: Codable, Sendable, Equatable {
    var paired: Bool = false
    var peerId: String = ""
    var peerName: String = ""

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        paired = try c.decodeIfPresent(Bool.self, forKey: .paired) ?? false
        peerId = try c.decodeIfPresent(String.self, forKey: .peerId) ?? ""
        peerName = try c.decodeIfPresent(String.self, forKey: .peerName) ?? ""
    }
}

struct CompanionStatus: Codable, Sendable, Equatable {
    var paired: Bool = false
    var online: Bool = false
    var peerId: String = ""
    var peerName: String = ""
    var capabilities: [String] = []
    var lastSyncAt: String = ""

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        paired = try c.decodeIfPresent(Bool.self, forKey: .paired) ?? false
        online = try c.decodeIfPresent(Bool.self, forKey: .online) ?? false
        peerId = try c.decodeIfPresent(String.self, forKey: .peerId) ?? ""
        peerName = try c.decodeIfPresent(String.self, forKey: .peerName) ?? ""
        capabilities = try c.decodeIfPresent([String].self, forKey: .capabilities) ?? []
        lastSyncAt = try c.decodeIfPresent(String.self, forKey: .lastSyncAt) ?? ""
    }
}

// MARK: - LAN TV Cast (DLNA / UPnP)

struct CastDevice: Codable, Sendable, Equatable, Identifiable {
    var id: String = ""
    var name: String = ""
    var location: String = ""
    var controlUrl: String = ""
    var serviceType: String = ""
    var host: String = ""
    var renderingControlUrl: String = ""
    var renderingServiceType: String = ""
    var manufacturer: String = ""
    var modelName: String = ""

    init(
        id: String = "", name: String = "", location: String = "", controlUrl: String = "",
        serviceType: String = "", host: String = "", renderingControlUrl: String = "",
        renderingServiceType: String = "", manufacturer: String = "", modelName: String = ""
    ) {
        self.id = id.isEmpty ? location : id
        self.name = name
        self.location = location
        self.controlUrl = controlUrl
        self.serviceType = serviceType
        self.host = host
        self.renderingControlUrl = renderingControlUrl
        self.renderingServiceType = renderingServiceType
        self.manufacturer = manufacturer
        self.modelName = modelName
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        location = try c.decodeIfPresent(String.self, forKey: .location) ?? ""
        let rawId = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        id = rawId.isEmpty ? location : rawId
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        controlUrl = try c.decodeIfPresent(String.self, forKey: .controlUrl) ?? ""
        serviceType = try c.decodeIfPresent(String.self, forKey: .serviceType) ?? ""
        host = try c.decodeIfPresent(String.self, forKey: .host) ?? ""
        renderingControlUrl = try c.decodeIfPresent(String.self, forKey: .renderingControlUrl) ?? ""
        renderingServiceType = try c.decodeIfPresent(String.self, forKey: .renderingServiceType) ?? ""
        manufacturer = try c.decodeIfPresent(String.self, forKey: .manufacturer) ?? ""
        modelName = try c.decodeIfPresent(String.self, forKey: .modelName) ?? ""
    }
}

struct CastDevicesResponse: Codable, Sendable, Equatable {
    var devices: [CastDevice] = []

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        devices = try c.decodeIfPresent([CastDevice].self, forKey: .devices) ?? []
    }
}

struct CastProbeRequest: Codable, Sendable, Equatable {
    var location: String
}

struct CastAssetResponse: Codable, Sendable, Equatable {
    var assetId: String = ""
}

struct CastStartRequest: Codable, Sendable, Equatable {
    var device: CastDevice
    var sessionId: String = ""
    var assetId: String = ""
    var mediaUrl: String = ""
    var source: Mode? = nil
    var title: String = ""
    var subtitle: String = ""
    var cover: String = ""
    var mediaKind: String = ""
    var positionSec: Int = 0
    var durationSec: Int = 0
    var isLive: Bool = false
    var localIp: String = ""
}

struct CastControlRequest: Codable, Sendable, Equatable {
    var action: String // pause | resume | seek | volume | mute
    var positionSec: Int = 0
    var volume: Int = 0
    var muted: Bool = false
}

struct CastStatus: Codable, Sendable, Equatable {
    var active: Bool = false
    var device: CastDevice? = nil
    var sessionId: String = ""
    var source: Mode? = nil
    var title: String = ""
    var subtitle: String = ""
    var cover: String = ""
    var mediaKind: String = ""
    var transportState: String = ""
    var positionSec: Int = 0
    var durationSec: Int = 0
    var volume: Int = 0
    var muted: Bool = false
    var canVolume: Bool = false
    var isLive: Bool = false
    var ended: Bool = false
    var error: String = ""
    var mediaUrl: String = ""

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        active = try c.decodeIfPresent(Bool.self, forKey: .active) ?? false
        device = try c.decodeIfPresent(CastDevice.self, forKey: .device)
        sessionId = try c.decodeIfPresent(String.self, forKey: .sessionId) ?? ""
        if let rawSrc = try c.decodeIfPresent(String.self, forKey: .source), !rawSrc.isEmpty {
            source = Mode(rawValue: rawSrc)
        } else {
            source = nil
        }
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        subtitle = try c.decodeIfPresent(String.self, forKey: .subtitle) ?? ""
        cover = try c.decodeIfPresent(String.self, forKey: .cover) ?? ""
        mediaKind = try c.decodeIfPresent(String.self, forKey: .mediaKind) ?? ""
        transportState = try c.decodeIfPresent(String.self, forKey: .transportState) ?? ""
        positionSec = try c.decodeIfPresent(Int.self, forKey: .positionSec) ?? 0
        durationSec = try c.decodeIfPresent(Int.self, forKey: .durationSec) ?? 0
        volume = try c.decodeIfPresent(Int.self, forKey: .volume) ?? 0
        muted = try c.decodeIfPresent(Bool.self, forKey: .muted) ?? false
        canVolume = try c.decodeIfPresent(Bool.self, forKey: .canVolume) ?? false
        isLive = try c.decodeIfPresent(Bool.self, forKey: .isLive) ?? false
        ended = try c.decodeIfPresent(Bool.self, forKey: .ended) ?? false
        error = try c.decodeIfPresent(String.self, forKey: .error) ?? ""
        mediaUrl = try c.decodeIfPresent(String.self, forKey: .mediaUrl) ?? ""
    }
}

// MARK: - WebSocket Events & Native Reverse Bridge

enum ToastLevel: String, Codable, Sendable {
    case info
    case warn
    case error

    init(from decoder: Decoder) throws {
        let raw = (try? decoder.singleValueContainer().decode(String.self)) ?? "info"
        self = ToastLevel(rawValue: raw) ?? .info
    }
}

enum CoreEvent: Sendable, Equatable {
    case remoteSearch(query: String, mode: String)
    case remoteOpen(source: Mode, id: String, url: String)
    case sourceAdded(kind: String, name: String)
    case proxyUpdated(proxyUrl: String)
    case remoteKey(key: String)
    case handoff(card: MediaCard, positionSec: Int, episode: Int)
    case companionStatus(paired: Bool, online: Bool, peerName: String)
    case authUpdated(mode: Mode, signedIn: Bool, account: String)
    case toast(message: String, level: ToastLevel)
    case castState(CastStatus)
    case unknown(type: String)

    private struct RawFrame: Decodable {
        let type: String
        let payload: AnyJSON?
    }

    private struct RemoteSearchPayload: Decodable { let query: String; let mode: String? }
    private struct RemoteOpenPayload: Decodable { let source: Mode; let id: String; let url: String? }
    private struct SourceAddedPayload: Decodable { let kind: String?; let name: String? }
    private struct ProxyUpdatedPayload: Decodable { let proxyUrl: String? }
    private struct RemoteKeyPayload: Decodable { let key: String }
    private struct HandoffPayload: Decodable { let card: MediaCard; let positionSec: Int?; let episode: Int? }
    private struct CompanionPayload: Decodable { let paired: Bool?; let online: Bool?; let peerName: String? }
    private struct AuthUpdatedPayload: Decodable { let mode: Mode; let signedIn: Bool?; let account: String? }
    private struct ToastPayload: Decodable { let message: String; let level: ToastLevel? }

    static func parse(_ text: String) -> CoreEvent {
        let decoder = CoreJSON.decoder()
        guard let data = text.data(using: .utf8),
              let frame = try? decoder.decode(RawFrame.self, from: data) else {
            return .unknown(type: "malformed")
        }
        let payloadData = (try? CoreJSON.encoder().encode(frame.payload ?? .object([:]))) ?? Data("{}".utf8)
        switch frame.type {
        case "remote.search":
            if let p = try? decoder.decode(RemoteSearchPayload.self, from: payloadData) {
                return .remoteSearch(query: p.query, mode: p.mode ?? "all")
            }
        case "remote.open":
            if let p = try? decoder.decode(RemoteOpenPayload.self, from: payloadData) {
                return .remoteOpen(source: p.source, id: p.id, url: p.url ?? "")
            }
        case "remote.source_added":
            if let p = try? decoder.decode(SourceAddedPayload.self, from: payloadData) {
                return .sourceAdded(kind: p.kind ?? "", name: p.name ?? "")
            }
        case "remote.proxy_updated":
            if let p = try? decoder.decode(ProxyUpdatedPayload.self, from: payloadData) {
                return .proxyUpdated(proxyUrl: p.proxyUrl ?? "")
            }
        case "remote.key":
            if let p = try? decoder.decode(RemoteKeyPayload.self, from: payloadData) {
                return .remoteKey(key: p.key)
            }
        case "companion.handoff":
            if let p = try? decoder.decode(HandoffPayload.self, from: payloadData) {
                return .handoff(card: p.card, positionSec: p.positionSec ?? 0, episode: p.episode ?? 0)
            }
        case "companion.status":
            if let p = try? decoder.decode(CompanionPayload.self, from: payloadData) {
                return .companionStatus(paired: p.paired ?? false, online: p.online ?? false, peerName: p.peerName ?? "")
            }
        case "auth.updated":
            if let p = try? decoder.decode(AuthUpdatedPayload.self, from: payloadData) {
                return .authUpdated(mode: p.mode, signedIn: p.signedIn ?? false, account: p.account ?? "")
            }
        case "toast":
            if let p = try? decoder.decode(ToastPayload.self, from: payloadData) {
                return .toast(message: p.message, level: p.level ?? .info)
            }
        case "cast.state":
            if let status = try? decoder.decode(CastStatus.self, from: payloadData) {
                return .castState(status)
            }
        default:
            break
        }
        return .unknown(type: frame.type)
    }
}

struct BridgeRequest: Codable, Sendable, Equatable {
    var id: String
    var method: String
    var params: AnyJSON = .object([:])

    init(id: String, method: String, params: AnyJSON = .object([:])) {
        self.id = id
        self.method = method
        self.params = params
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        method = try c.decodeIfPresent(String.self, forKey: .method) ?? ""
        params = try c.decodeIfPresent(AnyJSON.self, forKey: .params) ?? .object([:])
    }
}

struct BridgeReply: Codable, Sendable, Equatable {
    var id: String
    var result: AnyJSON? = nil
    var error: String = ""

    init(id: String, result: AnyJSON? = nil, error: String = "") {
        self.id = id
        self.result = result
        self.error = error
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        result = try c.decodeIfPresent(AnyJSON.self, forKey: .result)
        error = try c.decodeIfPresent(String.self, forKey: .error) ?? ""
    }
}

struct WebEvalParams: Codable, Sendable, Equatable {
    var url: String = "about:blank"
    var js: String = ""
    var timeoutMs: Int = 15_000
    var blank: Bool = false

    init(url: String = "about:blank", js: String = "", timeoutMs: Int = 15_000, blank: Bool = false) {
        self.url = url
        self.js = js
        self.timeoutMs = timeoutMs
        self.blank = blank
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        url = try c.decodeIfPresent(String.self, forKey: .url) ?? "about:blank"
        js = try c.decodeIfPresent(String.self, forKey: .js) ?? ""
        timeoutMs = try c.decodeIfPresent(Int.self, forKey: .timeoutMs) ?? 15_000
        blank = try c.decodeIfPresent(Bool.self, forKey: .blank) ?? false
    }
}

struct WebEvalResult: Codable, Sendable, Equatable {
    var value: String = ""
    var cookies: [String] = []
}
