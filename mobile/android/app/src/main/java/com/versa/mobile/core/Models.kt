package com.versa.mobile.core

import androidx.annotation.DrawableRes
import com.versa.mobile.R
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject

/** Shared JSON configuration for every boundary with the Go core (verified by ContractJsonTest). */
val CoreJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
    encodeDefaults = true
}

private val EmptyExtra = JsonObject(emptyMap())

@Serializable
enum class Mode(
    val fallbackName: String,
    val fallbackLabel: String,
    val fallbackAccent: Long,
    val vertical: Boolean,
    @DrawableRes val icon: Int,
) {
    @SerialName("tvbox") TVBOX("TVbox", "TVbox", 0xFFFB7299, false, R.drawable.mode_tvbox),
    @SerialName("bili") BILI("Bilibili", "哔哩哔哩", 0xFFFB7299, false, R.drawable.mode_bili),
    @SerialName("hongguo") HONGGUO("红果", "红果短剧", 0xFFFF4D4F, true, R.drawable.mode_hongguo),
    @SerialName("renren") RENREN("Renren", "人人视频", 0xFF00B2FF, false, R.drawable.mode_renren),
    @SerialName("youtube") YOUTUBE("YouTube", "YouTube", 0xFFFF0033, false, R.drawable.mode_youtube),
    @SerialName("douyin") DOUYIN("抖音", "抖音", 0xFFFE2C55, true, R.drawable.mode_douyin),
    @SerialName("tiktok") TIKTOK("TikTok", "TikTok", 0xFF25F4EE, true, R.drawable.mode_tiktok),
    @SerialName("live") LIVE("Live", "聚合直播", 0xFF10B981, false, R.drawable.mode_live),
    @SerialName("fanqie") FANQIE("番茄", "番茄小说", 0xFFFA541C, false, R.drawable.mode_fanqie),
    @SerialName("ximalaya") XIMALAYA("喜马拉雅", "喜马拉雅", 0xFFF86442, false, R.drawable.mode_ximalaya);

    val id: String get() = name.lowercase()

    companion object {
        fun fromId(id: String): Mode? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
data class ModeInfo(
    val id: Mode,
    val name: String = id.fallbackName,
    val label: String = id.fallbackLabel,
    val accentColor: String = "",
    val isVertical: Boolean = id.vertical,
    val ready: Boolean = true,
    val signedIn: Boolean = false,
    val needsLogin: Boolean = false,
    val needsProxy: Boolean = false,
)

@Serializable
data class ModesResponse(val modes: List<ModeInfo> = emptyList())

@Serializable
enum class Aspect(val ratio: Float) {
    @SerialName("16:9") LANDSCAPE(16f / 9f),
    @SerialName("2:3") POSTER(2f / 3f),
    @SerialName("3:4") PORTRAIT(3f / 4f),
    @SerialName("9:16") VERTICAL(9f / 16f),
}

@Serializable
enum class CoverFormat { @SerialName("auto") AUTO, @SerialName("heic") HEIC }

@Serializable
data class MediaCard(
    val source: Mode,
    val id: String,
    val title: String = "",
    val subtitle: String = "",
    val author: String = "",
    val authorId: String = "",
    val cover: String = "",
    val coverFormat: CoverFormat = CoverFormat.AUTO,
    val aspect: Aspect = Aspect.LANDSCAPE,
    val badge: String = "",
    val score: String = "",
    val durationSec: Int = 0,
    val progressSec: Int = 0,
    val episode: Int = 0,
    val totalEpisodes: Int = 0,
    val ref: Long = 0,
    val isLive: Boolean = false,
    val isVertical: Boolean = false,
    val watchedAt: String? = null,
    val extra: JsonObject = EmptyExtra,
)

@Serializable
enum class ChannelKind {
    @SerialName("shelves") SHELVES,
    @SerialName("grid") GRID,
    @SerialName("short_feed") SHORT_FEED,
    @SerialName("live") LIVE,
    @SerialName("mine") MINE,
    @SerialName("sources") SOURCES,
    @SerialName("disk") DISK,
}

@Serializable
data class ChannelTab(val id: String, val title: String, val kind: ChannelKind = ChannelKind.SHELVES)

@Serializable
data class ChannelsResponse(val channels: List<ChannelTab> = emptyList())

@Serializable
data class FilterOption(val value: String, val label: String)

@Serializable
data class FilterGroup(val key: String, val label: String, val options: List<FilterOption> = emptyList())

@Serializable
data class Shelf(
    val id: String,
    val title: String,
    val aspect: Aspect = Aspect.LANDSCAPE,
    val items: List<MediaCard> = emptyList(),
    val hasMore: Boolean = false,
    val cursor: String = "",
)

@Serializable
data class FeedPage(
    val hero: MediaCard? = null,
    val shelves: List<Shelf> = emptyList(),
    val items: List<MediaCard> = emptyList(),
    val filters: List<FilterGroup> = emptyList(),
    val nextCursor: String = "",
    val hasMore: Boolean = false,
)

@Serializable
data class Episode(
    val index: Int,
    val id: String = "",
    val title: String = "",
    val ref: Long = 0,
    val durationSec: Int = 0,
    val url: String = "",
    val extra: JsonObject = EmptyExtra,
)

@Serializable
data class Route(val id: String, val name: String = "", val episodes: List<Episode> = emptyList())

/** Reads a card that may be a placeholder `{}` as null. */
object OptionalCardSerializer : KSerializer<MediaCard?> {
    override val descriptor = JsonObject.serializer().descriptor
    override fun deserialize(decoder: Decoder): MediaCard? {
        val obj = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: return null
        if ("source" !in obj || "id" !in obj) return null
        return runCatching { decoder.json.decodeFromJsonElement(MediaCard.serializer(), obj) }.getOrNull()
    }
    override fun serialize(encoder: Encoder, value: MediaCard?) {
        val json = (encoder as JsonEncoder).json
        encoder.encodeJsonElement(value?.let { json.encodeToJsonElement(MediaCard.serializer(), it) } ?: JsonObject(emptyMap()))
    }
}

@Serializable
data class Detail(
    @Serializable(with = OptionalCardSerializer::class)
    val card: MediaCard? = null,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val year: String = "",
    val area: String = "",
    val actors: List<String> = emptyList(),
    val routes: List<Route> = emptyList(),
    val resumeRouteId: String = "",
    val resumeEpisodeIndex: Int = 0,
    val resumePositionSec: Int = 0,
    val related: List<MediaCard> = emptyList(),
    val canCollect: Boolean = false,
    val collected: Boolean = false,
    val canFollow: Boolean = false,
    val followed: Boolean = false,
)

@Serializable
data class PlayRequest(
    val source: Mode,
    val id: String,
    val routeId: String = "",
    val episodeIndex: Int = 0,
    val episodeId: String = "",
    val quality: String = "",
    val extra: JsonObject = EmptyExtra,
)

enum class StreamType { HLS, DASH, PROGRESSIVE }

@Serializable
data class QualityOption(val id: String, val label: String = id, val active: Boolean = false)

@Serializable
data class RouteOption(val id: String, val name: String = id, val active: Boolean = false)

@Serializable
enum class SubtitleFormat { @SerialName("vtt") VTT, @SerialName("srt") SRT }

@Serializable
data class SubtitleTrack(
    val id: String,
    val label: String = id,
    val lang: String = "",
    val url: String = "",
    val format: SubtitleFormat = SubtitleFormat.VTT,
    val bilingual: Boolean = false,
)

@Serializable
enum class DanmakuMode { @SerialName("vod") VOD, @SerialName("live") LIVE, @SerialName("none") NONE }

@Serializable
data class DanmakuInfo(
    val supported: Boolean = false,
    val mode: DanmakuMode = DanmakuMode.NONE,
    val endpoint: String = "",
    val wsEndpoint: String = "",
)

@Serializable
data class PlayActions(
    val canLike: Boolean = false,
    val liked: Boolean = false,
    val canCollect: Boolean = false,
    val collected: Boolean = false,
    val canFollow: Boolean = false,
    val followed: Boolean = false,
    val likeCount: Long = 0,
    val commentCount: Long = 0,
)

@Serializable
data class PlaySession(
    val sessionId: String,
    val source: Mode,
    val id: String,
    val title: String = "",
    val subtitle: String = "",
    val author: String = "",
    val cover: String = "",
    val isLive: Boolean = false,
    val isVertical: Boolean = false,
    val aspectRatio: Float = 16f / 9f,
    val streamUrl: String,
    val streamType: String = "",
    val headers: Map<String, String> = emptyMap(),
    val audioUrl: String = "",
    val durationSec: Int = 0,
    val resumePositionSec: Int = 0,
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
    val qualities: List<QualityOption> = emptyList(),
    val routes: List<RouteOption> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    val currentEpisodeIndex: Int = 0,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val danmaku: DanmakuInfo = DanmakuInfo(),
    val actions: PlayActions = PlayActions(),
    val nextCard: MediaCard? = null,
) {
    val streamKind: StreamType
        get() = when (streamType.lowercase()) {
            "hls", "m3u8" -> StreamType.HLS
            "dash", "mpd" -> StreamType.DASH
            "mp4", "progressive", "flv", "mkv", "ts", "m4a", "mp3", "aac" -> StreamType.PROGRESSIVE
            else -> {
                val path = streamUrl.substringBefore('?').lowercase()
                when {
                    path.endsWith(".m3u8") -> StreamType.HLS
                    path.endsWith(".mpd") -> StreamType.DASH
                    else -> StreamType.PROGRESSIVE
                }
            }
        }
}

@Serializable
data class ProgressReport(
    val sessionId: String,
    val source: Mode,
    val id: String,
    val episodeIndex: Int = 0,
    val ref: Long = 0,
    val positionSec: Int,
    val durationSec: Int,
    val finished: Boolean = false,
    val card: MediaCard,
)

@Serializable
enum class InteractAction {
    @SerialName("like") LIKE,
    @SerialName("collect") COLLECT,
    @SerialName("follow") FOLLOW,
    @SerialName("coin") COIN,
    @SerialName("triple") TRIPLE,
}

@Serializable
data class InteractRequest(
    val source: Mode,
    val id: String,
    val action: InteractAction,
    val on: Boolean = true,
    val authorId: String = "",
)

@Serializable
data class Comment(
    val id: String,
    val author: String = "",
    val avatar: String = "",
    val text: String = "",
    val timeText: String = "",
    val likeCount: Long = 0,
    val replyCount: Long = 0,
)

@Serializable
data class CommentPage(val items: List<Comment> = emptyList(), val nextCursor: String = "", val hasMore: Boolean = false)

@Serializable
data class SearchSection(
    val source: Mode,
    val label: String = source.fallbackLabel,
    val items: List<MediaCard> = emptyList(),
    val error: String = "",
)

@Serializable
data class SearchResponse(val sections: List<SearchSection> = emptyList())

@Serializable
data class SuggestResponse(
    val suggestions: List<String> = emptyList(),
    val hot: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
)

@Serializable
data class DanmakuItem(
    val timeSec: Double = 0.0,
    val text: String,
    val color: String = "",
    val mode: String = "",
    val size: Int = 25,
)

val MediaCard.episodeIndex: Int get() = (episode - 1).coerceAtLeast(0)

@Serializable
data class DanmakuPage(val items: List<DanmakuItem> = emptyList())

@Serializable
data class HistoryResponse(val items: List<MediaCard> = emptyList())

@Serializable
data class SourceEntry(
    val id: String,
    val name: String = "",
    val url: String = "",
    val kind: String = "",
    val active: Boolean = false,
)

@Serializable
data class TvboxSources(
    val subscriptions: List<SourceEntry> = emptyList(),
    val disks: List<SourceEntry> = emptyList(),
    val lives: List<SourceEntry> = emptyList(),
    val activeSubId: String = "",
    val tmdbKey: String = "",
    val skippedType3: List<String> = emptyList(),
)

@Serializable
data class TvSourceInput(
    val kind: String,
    val name: String = "",
    val url: String = "",
    val type: String = "",
    val username: String = "",
    val password: String = "",
    val token: String = "",
)

@Serializable
data class TvSourceAdded(
    val id: String = "",
    val kind: String = "",
    val name: String = "",
)

@Serializable
data class TvPreset(
    val name: String,
    val url: String,
)

@Serializable
data class TvPresetsResponse(
    val presets: List<TvPreset> = emptyList(),
)

@Serializable
data class DiskEntry(
    val id: String = "",
    val cover: String = "",
    val name: String,
    val path: String,
    val isDir: Boolean = false,
    val size: Long = 0,
    val isVideo: Boolean = false,
    val url: String = "",
)

@Serializable
data class DiskListing(val entries: List<DiskEntry> = emptyList())

@Serializable
data class LiveChannel(
    val id: String,
    val name: String,
    val logo: String = "",
    val urls: List<String> = emptyList(),
    val group: String = "",
)

@Serializable
data class LiveGroup(val name: String, val channels: List<LiveChannel> = emptyList())

@Serializable
data class LiveGroups(val groups: List<LiveGroup> = emptyList())

@Serializable
data class ReadChapter(
    val bookId: String,
    val bookTitle: String = "",
    val itemId: String,
    val title: String = "",
    val index: Int = 0,
    val total: Int = 0,
    val prevId: String = "",
    val nextId: String = "",
    val paragraphs: List<String> = emptyList(),
    val paragraph: Int = 0,
    val locked: Boolean = false,
    val notice: String = "",
)

@Serializable
data class ReadProgress(val bookId: String, val itemId: String, val paragraph: Int)

@Serializable
data class DouyinCommentPostReq(val videoId: String, val text: String, val replyId: String = "")

@Serializable
data class DouyinChatMsg(
    val mine: Boolean = false,
    val tip: Boolean = false,
    val senderName: String = "",
    val senderAvatar: String = "",
    val text: String = "",
    val timeText: String = "",
    val shareVideoId: String = "",
    val shareTitle: String = "",
    val shareCover: String = "",
    val stickerUrl: String = "",
)

@Serializable
data class DouyinComment(
    val id: String = "",
    val author: String = "",
    val authorId: String = "",
    val avatar: String = "",
    val text: String = "",
    val replyTo: String = "",
    val timeText: String = "",
    val likeCount: Long = 0,
    val replyCount: Long = 0,
    val liked: Boolean = false,
    val pics: List<String> = emptyList(),
)

@Serializable
data class DouyinCommentLikeReq(
    val videoId: String,
    val commentId: String,
    val reply: Boolean = false,
    val liked: Boolean = true,
)

@Serializable
data class DouyinVideoActionReq(
    val videoId: String,
    val on: Boolean = true,
)

@Serializable
data class DouyinChat(
    val id: String = "",
    val shortId: Long = 0,
    val group: Boolean = false,
    val peerId: String = "",
    val peerName: String = "",
    val peerAvatar: String = "",
    val lastText: String = "",
    val lastTime: String = "",
    val messages: List<DouyinChatMsg> = emptyList(),
)

@Serializable
data class DouyinChatSendReq(
    val chatId: String,
    val shortId: Long = 0,
    val group: Boolean = false,
    val text: String,
)

@Serializable
data class DouyinShareFriend(
    val id: String = "",
    val name: String = "",
    val avatar: String = "",
    val group: Boolean = false,
)

@Serializable
data class DouyinShareSendReq(
    val videoId: String,
    val targetId: String,
    val targetName: String = "",
    val group: Boolean = false,
)

@Serializable
data class DouyinProfile(
    val secUid: String = "",
    val name: String = "",
    val avatar: String = "",
    val signature: String = "",
    val handle: String = "",
    val place: String = "",
    val followers: Int = 0,
    val following: Int = 0,
    val liked: Int = 0,
    val works: Int = 0,
    val followStatus: Int = 0,
    val posts: List<MediaCard> = emptyList(),
    val nextCursor: String = "",
)

@Serializable
data class DouyinUserCard(
    val secUid: String = "",
    val name: String = "",
    val avatar: String = "",
    val handle: String = "",
    val signature: String = "",
    val followers: Int = 0,
    val works: Int = 0,
    val followStatus: Int = 0,
)

@Serializable
data class DouyinFolder(
    val id: String = "",
    val name: String = "",
    val cover: String = "",
)

@Serializable
data class DouyinCreateFolderReq(val name: String)

@Serializable
data class DouyinPutFolderReq(
    val videoId: String,
    val folderId: String,
    val folderName: String = "",
    val selectedIds: List<String> = emptyList(),
)

@Serializable
data class AuthModeStatus(val signedIn: Boolean = false, val account: String = "", val needsLogin: Boolean = false)

@Serializable
data class AuthStatus(val modes: Map<String, AuthModeStatus> = emptyMap())

@Serializable
data class QrStart(
    val sessionId: String,
    val qrUrl: String = "",
    val userCode: String = "",
    val verificationUrl: String = "",
    val expiresInSec: Int = 180,
    val pollIntervalSec: Int = 2,
    val hint: String = "",
)

@Serializable
data class QrPoll(
    val status: String = "waiting",
    val account: String = "",
    val message: String = "",
    val qrUrl: String = "",
    val slowDown: Boolean = false,
) {
    val done: Boolean get() = status == "confirmed" || status == "success" || status == "ok"
    val dead: Boolean get() = status == "expired" || status == "failed" || status == "canceled"
}

@Serializable
data class TvSettings(
    val theme: String = "dark",
    @SerialName("oledBlack") val oledPureBlack: Boolean = false,
    val proxyUrl: String = "",
    val skipLive: Boolean = false,
    @SerialName("autoNext") val autoplayNext: Boolean = true,
    @SerialName("danmaku") val danmakuEnabled: Boolean = true,
    val danmakuDensity: Float = 0.6f,
    @SerialName("danmakuSize") val danmakuFontScale: Float = 1.0f,
    val danmakuOpacity: Float = 0.85f,
    val danmakuArea: Float = 0.35f,
    val danmakuBlock: List<String> = emptyList(),
    @SerialName("subtitles") val subtitlesEnabled: Boolean = true,
    @SerialName("subtitleBilingual") val subtitlesBilingual: Boolean = true,
    @SerialName("subtitleSize") val subtitleFontScale: Float = 1.0f,
    val skipIntroOutro: Boolean = true,
    val tiktokRegion: String = "US",
    val defaultMode: Mode = Mode.TVBOX,
    val preferredQuality: String = "",
    val hiddenModes: List<Mode> = emptyList(),
    val newModesDisabled: Boolean = false,
    val knownModes: List<Mode> = emptyList(),
    val shareTVSources: Boolean = true,
    val contentRestrict: Boolean = true,
)

@Serializable
data class Health(
    val ok: Boolean = false,
    val version: String = "",
    val remoteWebUrl: String = "",
    val companionOnline: Boolean = false,
)

@Serializable
data class TvUpdate(
    val current: String = "",
    val latest: String = "",
    val newer: Boolean = false,
    val notes: String = "",
    val asset: String = "",
)

@Serializable
data class TvDownload(
    val state: String = "",
    val asset: String = "",
    val done: Long = 0,
    val total: Long = 0,
    val path: String = "",
    val error: String = "",
)

@Serializable
data class CompanionPeer(
    val id: String = "",
    val name: String = "",
    val host: String,
    val port: Int,
    @SerialName("ver") val version: String = "",
)

@Serializable
data class CompanionPeers(val peers: List<CompanionPeer> = emptyList())

@Serializable
data class PairRequest(val host: String, val port: Int, val code: String)

@Serializable
data class PairResult(val paired: Boolean = false, val peerId: String = "", val peerName: String = "")

@Serializable
data class CompanionStatus(
    val paired: Boolean = false,
    val online: Boolean = false,
    val peerId: String = "",
    val peerName: String = "",
    val capabilities: List<String> = emptyList(),
    val lastSyncAt: String = "",
)

@Serializable
data class ProxyUpdate(val proxyUrl: String)

// --- LAN TV Cast (DLNA / UPnP) ---

@Serializable
data class CastDevice(
    val id: String = "",
    val name: String = "",
    val location: String = "",
    val controlUrl: String = "",
    val serviceType: String = "",
    val host: String = "",
    val renderingControlUrl: String = "",
    val renderingServiceType: String = "",
    val manufacturer: String = "",
    val modelName: String = "",
)

@Serializable
data class CastDevicesResponse(val devices: List<CastDevice> = emptyList())

@Serializable
data class CastProbeRequest(val location: String)

@Serializable
data class CastAssetResponse(val assetId: String = "")

@Serializable
data class CastStartRequest(
    val device: CastDevice,
    val sessionId: String = "",
    val assetId: String = "",
    val mediaUrl: String = "",
    val source: Mode? = null,
    val title: String = "",
    val subtitle: String = "",
    val cover: String = "",
    val mediaKind: String = "",
    val positionSec: Int = 0,
    val durationSec: Int = 0,
    val isLive: Boolean = false,
    val localIp: String = "",
)

@Serializable
data class CastControlRequest(
    val action: String,
    val positionSec: Int = 0,
    val volume: Int = 0,
    val muted: Boolean = false,
)

@Serializable
data class CastStatus(
    val active: Boolean = false,
    val device: CastDevice? = null,
    val sessionId: String = "",
    val source: Mode? = null,
    val title: String = "",
    val subtitle: String = "",
    val cover: String = "",
    val mediaKind: String = "",
    val transportState: String = "",
    val positionSec: Int = 0,
    val durationSec: Int = 0,
    val volume: Int = 0,
    val muted: Boolean = false,
    val canVolume: Boolean = false,
    val isLive: Boolean = false,
    val ended: Boolean = false,
    val error: String = "",
    val mediaUrl: String = "",
)

@Serializable
data class ErrorDetail(val code: String = "", val message: String = "", val action: ErrorAction = ErrorAction.NONE)

@Serializable
data class ErrorBody(val error: ErrorDetail = ErrorDetail())

@Serializable
enum class ErrorAction {
    @SerialName("none") NONE,
    @SerialName("login") LOGIN,
    @SerialName("proxy") PROXY,
    @SerialName("companion") COMPANION,
    @SerialName("retry") RETRY,
}

@Serializable
data class CoreStartConfig(
    val deviceId: String,
    val deviceName: String,
    val appVersion: String,
    val systemProxy: String = "",
    val enableRemoteWeb: Boolean = false,
    val apiPort: Int = 0,
    val remotePort: Int = 0,
)

@Serializable
data class CoreEndpoint(
    val apiBaseUrl: String = "",
    val mediaBaseUrl: String = "",
    val remoteWebUrl: String = "",
    val token: String = "",
    val error: String = "",
)
