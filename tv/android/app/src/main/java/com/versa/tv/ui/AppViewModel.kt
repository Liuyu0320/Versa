package com.versa.tv.ui

import android.app.Application
import android.content.Context
import android.content.ComponentCallbacks2
import android.net.ConnectivityManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import java.net.Inet4Address
import java.net.NetworkInterface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import com.versa.tv.core.AuthStatus
import com.versa.tv.core.ChannelKind
import com.versa.tv.core.ChannelTab
import com.versa.tv.core.Comment
import com.versa.tv.core.CompanionPeer
import com.versa.tv.core.CompanionStatus
import com.versa.tv.core.CoreClient
import com.versa.tv.core.CoreEvent
import com.versa.tv.core.CoreException
import com.versa.tv.core.CoreRuntime
import com.versa.tv.core.CoreStart
import com.versa.tv.core.Detail
import com.versa.tv.core.DiskEntry
import com.versa.tv.core.ErrorAction
import com.versa.tv.core.ErrorDetail
import com.versa.tv.core.FeedPage
import com.versa.tv.core.InteractAction
import com.versa.tv.core.InteractRequest
import com.versa.tv.core.LiveGroup
import com.versa.tv.core.MediaCard
import com.versa.tv.core.Mode
import com.versa.tv.core.ModeInfo
import com.versa.tv.core.NativeCrash
import com.versa.tv.core.NativeReverseBridge
import com.versa.tv.core.PairRequest
import com.versa.tv.core.PlayRequest
import com.versa.tv.core.PlaySession
import com.versa.tv.core.QrStart
import com.versa.tv.core.ReadChapter
import com.versa.tv.core.ReadProgress
import com.versa.tv.core.SearchResponse
import com.versa.tv.core.SearchSection
import com.versa.tv.core.SourceEntry
import com.versa.tv.core.SuggestResponse
import com.versa.tv.core.ToastLevel
import com.versa.tv.core.TvPreset
import com.versa.tv.core.TvSettings
import com.versa.tv.core.TvSourceInput
import com.versa.tv.core.TvboxSources
import com.versa.tv.core.WebLoginSite
import com.versa.tv.core.episodeIndex
import com.versa.tv.image.CoverImages
import com.versa.tv.player.PlaybackController
import com.versa.tv.ui.theme.CinemaDisplayProfile
import com.versa.tv.ui.theme.OverscanPreset
import com.versa.tv.ui.theme.TvDisplayPrefs
import com.versa.tv.ui.theme.isDaytimeHour
import com.versa.tv.remote.Effect
import com.versa.tv.remote.KeyInput
import com.versa.tv.remote.KeyPhase
import com.versa.tv.remote.LongPhase
import com.versa.tv.remote.RemoteKey
import com.versa.tv.remote.ModalKind
import com.versa.tv.remote.OpenAction
import com.versa.tv.remote.RemoteMachine
import com.versa.tv.remote.RemoteState
import com.versa.tv.remote.ShortPhase
import com.versa.tv.remote.Transition
import com.versa.tv.remote.UiIntent
import com.versa.tv.remote.openActionFor
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A value fetched from the core. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: ErrorDetail) : Load<Nothing>
}

val <T> Load<T>.valueOrNull: T? get() = (this as? Load.Ready)?.value

sealed interface CoreUi {
    data object Starting : CoreUi
    data object Ready : CoreUi
    data class Missing(val reason: String) : CoreUi
    data class Failed(val message: String) : CoreUi
    /** The last start killed the process (#224); [report] is CoreRuntime.previousCrash's. */
    data class Crashed(val report: String) : CoreUi
}

/** Content panes reachable from the rail or top bar; a channel's own kind decides how [FEED] renders. */
enum class Page { FEED, SEARCH, HISTORY, SETTINGS, COMPANION }

/** Nested sub-pages inside Settings so Back steps cleanly up to the parent Settings list. */
enum class SettingsSubPage { MAIN, THEMES, SCREENSAVER, COMPANION }

/** Nested 2nd-level sub-pages inside 片源管理 so the main screen stays ultra-clean. */
enum class SourceSubPage(val title: String) {
    NONE("片源"),
    SUBSCRIPTIONS("影视订阅"),
    DISKS("网盘"),
    LIVES("直播源"),
}

/** Composite health/quality score for a TVBox subscription measured silently on startup. */
data class SourceHealth(val score: Int, val latencyMs: Long, val reachable: Boolean)

private val NORM_REGEX = Regex("[\\s\\p{P}]+")
private val WHITESPACE_REGEX = Regex("\\s+")

internal fun normalizeMediaTitle(s: String): String = s.lowercase().replace(NORM_REGEX, "")

/**
 * Ranks global search result sections:
 * 1) Active platform ([currentMode]) with results ALWAYS appears at the top;
 * 2) Remaining platforms with results are ordered by descending content relevance to [query];
 * 3) Empty or failed sections sit at the bottom.
 */
internal fun rankSearchSections(
    query: String,
    currentMode: Mode,
    sections: List<SearchSection>,
): List<SearchSection> {
    val want = normalizeMediaTitle(query)
    val tokens = query.trim().lowercase().split(WHITESPACE_REGEX).filter { it.isNotEmpty() }

    fun itemScore(card: MediaCard): Double {
        if (want.isEmpty()) return 10.0
        val title = normalizeMediaTitle(card.title)
        val rawTitle = card.title.lowercase()
        val meta = (card.author + " " + card.subtitle).lowercase()
        val base = when {
            title == want -> 100.0
            title.startsWith(want) || want.startsWith(title) -> 72.0
            title.contains(want) -> 48.0
            else -> {
                val tokenHits = tokens.count { rawTitle.contains(it) }
                if (tokenHits > 0) 20.0 + (tokenHits.toDouble() / tokens.size.coerceAtLeast(1)) * 20.0
                else {
                    val charHits = want.toSet().count { it in title }
                    if (charHits > 0) (charHits.toDouble() / want.toSet().size.coerceAtLeast(1)) * 24.0
                    else 0.0
                }
            }
        }
        val metaBonus = if (meta.contains(want) || tokens.any { it.length >= 2 && meta.contains(it) }) 12.0 else 0.0
        return base + metaBonus
    }

    fun sectionRelevance(sec: SearchSection): Double {
        if (sec.items.isEmpty()) return -1.0
        val topScores = sec.items.take(10).map(::itemScore).sortedDescending()
        val best = topScores.firstOrNull() ?: 0.0
        val avgTop5 = topScores.take(5).average()
        val countBonus = minOf(sec.items.size, 10).toDouble()
        return best * 0.60 + avgTop5 * 0.30 + countBonus * 1.0
    }

    return sections.sortedWith(
        compareByDescending<SearchSection> { it.items.isNotEmpty() }
            .thenByDescending { it.source == currentMode && it.items.isNotEmpty() }
            .thenByDescending { sectionRelevance(it) },
    )
}

/** Document picker request emitted by [AppViewModel] for [MainActivity] SAF launcher. */
enum class MediaPickerRequest { BACKGROUND_IMAGE, SCREENSAVER_IMAGE, SCREENSAVER_VIDEO }

data class FeedState(
    val load: Load<FeedPage> = Load.Loading,
    val filter: Map<String, String> = emptyMap(),
    val loadingMore: Boolean = false,
)

enum class ShortDrawerTab(val label: String) { EPISODES("选集"), RELATED("相关作品"), COMMENTS("评论") }

/** A silently discovered alternate video source ranked by multi-dimensional quality score (0..100). */
data class AltSourceOption(
    val card: MediaCard,
    val detail: Detail,
    val siteName: String,
    val score: Int,
    val latencyMs: Long,
    val qualityTag: String,
    val episodeCount: Int,
    val routeCount: Int,
)

/** Multi-dimensional source quality scorer: title accuracy (25) + latency (25) + quality/route tags (25) + completeness (25). */
internal fun scoreAlternateSource(
    queryTitle: String,
    hitCard: MediaCard,
    det: Detail,
    latencyMs: Long,
    primaryEpisodes: Int,
): Pair<Int, String> {
    val want = normalizeMediaTitle(queryTitle)
    val got = normalizeMediaTitle(det.card?.title?.ifBlank { hitCard.title } ?: hitCard.title)
    val titleScore = when {
        want.isNotEmpty() && got == want -> 25
        want.isNotEmpty() && (got.startsWith(want) || want.startsWith(got) || got.contains(want)) -> 18
        else -> 10
    }
    val speedScore = when {
        latencyMs in 1..600 -> 25
        latencyMs <= 1200 -> 20
        latencyMs <= 2200 -> 14
        latencyMs <= 4000 -> 8
        else -> 3
    }
    val signal = (det.routes.joinToString(" ") { it.name } + " " + hitCard.badge + " " + hitCard.subtitle).lowercase()
    val (qualityScore, qualityTag) = when {
        signal.contains("4k") || signal.contains("2160") -> 25 to "4K"
        signal.contains("蓝光") || signal.contains("原画") || signal.contains("hdr") || signal.contains("杜比") -> 22 to "蓝光"
        signal.contains("1080") || signal.contains("超清") || signal.contains("高码") || signal.contains("极速") || signal.contains("无广") || signal.contains("官采") -> 18 to "高清"
        signal.contains("hd") || signal.contains("720") -> 14 to "HD"
        signal.contains("抢先") || signal.contains("枪版") || signal.contains("tc") || signal.contains("ts") || signal.contains("cam") -> 4 to "抢先"
        else -> 12 to ""
    }
    val epCount = det.routes.maxOfOrNull { it.episodes.size } ?: 0
    val epScore = when {
        primaryEpisodes > 0 && epCount >= primaryEpisodes -> 15
        primaryEpisodes > 0 && epCount >= (primaryEpisodes / 2).coerceAtLeast(1) -> 10
        epCount > 0 -> 8
        else -> 0
    }
    val routeBonus = when {
        det.routes.size >= 3 -> 10
        det.routes.size == 2 -> 6
        det.routes.size == 1 -> 3
        else -> 0
    }
    val total = (titleScore + speedScore + qualityScore + epScore + routeBonus).coerceIn(1, 100)
    return total to qualityTag
}

data class DetailUi(
    val card: MediaCard,
    val load: Load<Detail> = Load.Loading,
    val routeId: String = "",
    val group: Int = 0,
    val altSources: List<AltSourceOption> = emptyList(),
    val searchingAltSources: Boolean = false,
)

/** The book open in the reader; [top] is the paragraph to scroll to once [chapter] shows ([READER_AT_END]: its last page). */
data class ReaderUi(val book: MediaCard, val chapter: Load<ReadChapter>, val top: Int = 0, val gen: Int = 0)

const val READER_AT_END = -1
const val READER_FONT_MIN = 20
const val READER_FONT_MAX = 44
const val READER_FONT_DEFAULT = 28

private fun MediaCard.reservationOnly() = extra["reservationOnly"] == JsonPrimitive(true)

/** The feed being watched. Its queue grows as more cards load. */
data class PlaybackQueue(val cards: List<MediaCard>, val index: Int, val feedKey: String?) {
    val current: MediaCard get() = cards[index]

    fun step(delta: Int): PlaybackQueue? = (index + delta).takeIf { it in cards.indices }?.let { copy(index = it) }

    fun append(items: List<MediaCard>): PlaybackQueue {
        val action = openActionFor(current)
        val playable = items.filter { !it.reservationOnly() && (action != OpenAction.LONG_PLAYER || openActionFor(it) == action) }
        return copy(cards = cards + playable)
    }
}

/** Live channels the player can step through with ↑↓, CH± or the channel list. */
data class LiveList(val groups: List<Pair<String, List<MediaCard>>>, val index: Int) {
    val flat: List<MediaCard> get() = groups.flatMap { it.second }

    /** The channel [delta] away, round past either end as a TV's channels go; null with no other channel. */
    fun step(delta: Int): Int? {
        val n = flat.size
        return if (n < 2) null else ((index + delta) % n + n) % n
    }
}

enum class KeyboardLayout { T9, LETTERS }

/**
 * The search box and its remote keyboard. Both layouts type real characters into [text]; on T9 a
 * lettered key first opens [picking], its letters and digit to choose from (#305).
 */
data class SearchUi(
    val text: String = "",
    val layout: KeyboardLayout = KeyboardLayout.T9,
    val picking: String? = null,
    /** Null searches across all platforms (Versa global search); non-null filters to one platform. */
    val scopeMode: Mode? = null,
    val suggest: SuggestResponse = SuggestResponse(),
    val submission: SearchSubmission? = null,
) {
    fun press(key: String): SearchUi =
        if (layout == KeyboardLayout.T9 && T9.options(key).isNotEmpty()) copy(picking = key) else copy(text = text + key, picking = null)

    fun pick(char: String) = copy(text = text + char, picking = null)
    fun cancelPick() = copy(picking = null)
    fun backspace() = copy(text = text.dropLast(1), picking = null)
    fun withText(value: String) = copy(text = value, picking = null)

    /** Switching layouts keeps what was typed: both type the same characters. */
    fun toggleLayout() = copy(layout = if (layout == KeyboardLayout.T9) KeyboardLayout.LETTERS else KeyboardLayout.T9, picking = null)

    /** The core answers a typed query without hot words; keep the last ones for [candidates]. */
    fun withSuggest(r: SuggestResponse) = copy(suggest = if (r.hot.isEmpty()) r.copy(hot = suggest.hot) else r)

    /** Words offered next to the keyboard: the source's suggestions, then recent and hot words matching [text]. */
    fun candidates(): List<String> =
        (suggest.suggestions + (suggest.recent + suggest.hot).filter { T9.matches(text, it) }).distinct()
}

data class SearchSubmission(
    val query: String,
    val mode: Mode?,
    val load: Load<SearchResponse> = Load.Loading,
)

data class LoginUi(val mode: Mode, val start: Load<QrStart> = Load.Loading, val message: String = "", val retry: Boolean = false)

internal data class WebLoginUi(val site: WebLoginSite, val importing: Boolean = false, val error: String = "")

data class PairUi(val peer: CompanionPeer, val code: String = "", val busy: Boolean = false, val error: String = "")

data class ToastUi(val message: String, val level: ToastLevel, val id: Long)

data class DiskUi(val sourceId: String, val sourceName: String, val path: List<String> = listOf("/"), val entries: Load<List<DiskEntry>> = Load.Loading)

data class BatchImportUi(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val succeeded: Int = 0,
    val currentName: String = "",
)

/** Video aspect / crop modes for TVs & projectors (inspired by Nova / Kodi / XGIMI). */
enum class VideoAspectMode(val label: String) {
    AUTO("自适应"),
    FILL("满屏裁切"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    CINEMA_21_9("21:9 电影"),
}

/** Living-room / projector sleep timer options. */
enum class SleepTimerMode(val label: String, val minutes: Int) {
    OFF("关闭", 0),
    END_OF_EPISODE("播完本集", -1),
    MIN_15("15 分钟", 15),
    MIN_30("30 分钟", 30),
    MIN_60("60 分钟", 60),
}

/** Extracts host (without scheme/port/path) from an http(s) URL. */
internal fun extractUrlHost(url: String): String =
    url.substringAfter("://", "").substringBefore('/').substringBeforeLast(':')

/** True when [host] is Android Emulator QEMU user-mode NAT (10.0.2.x), unreachable from phones on Wi-Fi. */
internal fun isEmulatorNatIp(host: String): Boolean = host.startsWith("10.0.2.")

/** Replaces the host portion of an http(s) URL while preserving scheme, port, path and query. */
internal fun replaceUrlHost(url: String, newHost: String): String {
    val cleanHost = newHost.trim().removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore(':')
    if (url.isBlank() || cleanHost.isBlank()) return url
    val scheme = url.substringBefore("://", "http")
    val afterScheme = url.substringAfter("://", "")
    if (afterScheme.isEmpty()) return url
    val authority = afterScheme.substringBefore('/')
    val tail = afterScheme.substringAfter('/', "")
    val portPart = if (authority.contains(':')) ":" + authority.substringAfterLast(':') else ""
    return "$scheme://$cleanHost$portPart" + if (tail.isNotEmpty()) "/$tail" else ""
}

/** Collects candidate LAN IPv4 addresses via Android ConnectivityManager + NetworkInterface (works on Android 11+ where Go netlink is restricted). */
internal fun detectAndroidLanIps(context: Context): List<String> {
    val found = linkedSetOf<String>()
    fun consider(raw: String?) {
        val ip = raw?.trim().orEmpty()
        if (ip.isEmpty() || ip.startsWith("127.") || ip.startsWith("169.254.") || ip.startsWith("198.18.") || ip.startsWith("198.19.")) return
        if (ip.count { it == '.' } != 3) return
        found += ip
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val lp = cm?.activeNetwork?.let { cm.getLinkProperties(it) }
            val ifaceName = lp?.interfaceName.orEmpty().lowercase()
            if (lp != null && !isVirtualIfaceName(ifaceName)) {
                lp.linkAddresses.forEach { la ->
                    val v4 = la.address as? Inet4Address ?: return@forEach
                    if (!v4.isLoopbackAddress && !v4.isLinkLocalAddress) consider(v4.hostAddress)
                }
            }
        }
    }
    runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()
        if (ifaces != null) {
            for (ifc in ifaces.toList()) {
                if (!ifc.isUp || ifc.isLoopback || ifc.isPointToPoint) continue
                if (isVirtualIfaceName(ifc.name.orEmpty().lowercase())) continue
                for (addr in ifc.inetAddresses.toList()) {
                    val v4 = addr as? Inet4Address ?: continue
                    if (!v4.isLoopbackAddress && !v4.isLinkLocalAddress) consider(v4.hostAddress)
                }
            }
        }
    }
    return found.sortedWith(
        compareBy<String>(
            {
                when {
                    it.startsWith("192.168.") -> 0
                    it.startsWith("172.") && (it.split('.').getOrNull(1)?.toIntOrNull() ?: 0) in 16..31 -> 1
                    it.startsWith("10.") && !isEmulatorNatIp(it) -> 2
                    isEmulatorNatIp(it) -> 4
                    else -> 3
                }
            },
            { it },
        ),
    )
}

private fun isVirtualIfaceName(name: String): Boolean {
    if (name.isEmpty() || name.startsWith("lo")) return true
    return listOf(
        "tun", "utun", "tap", "wg", "wintun", "wireguard", "tailscale", "ppp", "zt",
        "docker", "veth", "bridge", "dummy", "clash", "mihomo", "surge", "sing-box", "singbox",
    ).any { name.startsWith(it) }
}

/** A phone can open the remote's QR code only when it names the TV's LAN address, not loopback (#306). */
internal fun phoneCanReach(remoteWebUrl: String): Boolean {
    val host = extractUrlHost(remoteWebUrl)
    return host.isNotEmpty() && host != "127.0.0.1" && host != "localhost"
}

/** Error code of MyTV calls made before any subscription is added (HTTP 409). */
const val NEED_SOURCE = "need_source"

/** [AppViewModel.restoreFocusKey] value asking the page's first card to take focus once it exists. */
const val FOCUS_FIRST = "\u0000first"

internal fun startupMode(
    lastModeId: String?,
    defaultMode: Mode,
    modes: List<ModeInfo>,
    hiddenModes: Set<Mode> = emptySet(),
): Mode {
    val available = modes.map { it.id }.filter { it !in hiddenModes }.ifEmpty { modes.map { it.id } }
    return Mode.fromId(lastModeId.orEmpty())?.takeIf { it in available }
        ?: defaultMode.takeIf { it in available }
        ?: available.firstOrNull()
        ?: Mode.TVBOX
}

internal data class ModeVisibilityUpdate(
    val settings: TvSettings,
    val fallbackActiveMode: Mode? = null,
    val blockedLastVisible: Boolean = false,
)

/**
 * Toggles [target] in [settings.hiddenModes], keeping at least one platform visible and moving
 * `defaultMode` / [activeMode] to the first remaining visible platform when hidden.
 */
internal fun toggleModeVisibility(
    settings: TvSettings,
    activeMode: Mode,
    target: Mode,
): ModeVisibilityUpdate {
    val hidden = settings.hiddenModes.toMutableList()
    if (target in hidden) {
        hidden.removeAll { it == target }
        return ModeVisibilityUpdate(settings = settings.copy(hiddenModes = hidden))
    }
    val nextHidden = (hidden + target).distinct()
    val visible = ModeGroup.visibleModes(nextHidden.toSet())
    if (visible.isEmpty()) {
        return ModeVisibilityUpdate(settings = settings, blockedLastVisible = true)
    }
    val nextDefault = if (settings.defaultMode in nextHidden) visible.first() else settings.defaultMode
    val nextActive = if (activeMode in nextHidden) visible.first() else null
    return ModeVisibilityUpdate(
        settings = settings.copy(hiddenModes = nextHidden, defaultMode = nextDefault),
        fallbackActiveMode = nextActive,
    )
}

/** Builds a D-pad channel switcher list, grouping Mode.LIVE rooms by their subscription group when >1 group exists. */
internal fun liveListFor(card: MediaCard, list: List<MediaCard>): LiveList {
    val lives = list.filter { it.isLive || it.source == Mode.LIVE }
        .let { if (it.any { c -> c.source == card.source && c.id == card.id }) it else listOf(card) + it }
        .distinctBy { "${it.source.id}:${it.id}" }
    val groupNames = lives.map { it.extra["group"]?.jsonPrimitive?.contentOrNull.orEmpty() }
    val distinctNonEmpty = groupNames.filter { it.isNotEmpty() }.distinct()
    val groups = if (distinctNonEmpty.size > 1) {
        val grouped = LinkedHashMap<String, MutableList<MediaCard>>()
        lives.forEachIndexed { i, c ->
            val g = groupNames[i].ifEmpty { "其他" }
            grouped.getOrPut(g) { mutableListOf() }.add(c)
        }
        grouped.entries.map { it.key to it.value.toList() }
    } else {
        listOf("" to lives)
    }
    val flatIndex = groups.flatMap { it.second }.indexOfFirst { it.source == card.source && it.id == card.id }.coerceAtLeast(0)
    return LiveList(groups, flatIndex)
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var core by mutableStateOf<CoreUi>(CoreUi.Starting)
        private set
    var client: CoreClient? = null
        private set
    var imageLoader by mutableStateOf<ImageLoader?>(null)
        private set
    var remoteWebUrl by mutableStateOf("")
        private set
    private var bridge: NativeReverseBridge? = null

    // --- remote control ---
    var remote by mutableStateOf<RemoteState>(RemoteState.BrowseRail)
        private set
    private val _focus = MutableSharedFlow<Effect>(extraBufferCapacity = 8)
    /** [Effect.FocusRail] / [Effect.FocusContent] for the composition to act on. */
    val focusEffects: SharedFlow<Effect> = _focus
    private val _injectKeys = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Phone-remote keys (`remote.key`) the activity replays as real key events. */
    val injectKeys: SharedFlow<String> = _injectKeys
    private val _exit = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitRequests: SharedFlow<Unit> = _exit
    private var lastBackAt = 0L

    // --- browsing ---
    private val modePreferences = app.getSharedPreferences("browsing", Context.MODE_PRIVATE)
    private var channelsJob: Job? = null

    var modes by mutableStateOf(Mode.entries.map { ModeInfo(it) })
        private set
    var mode by mutableStateOf(Mode.TVBOX)
        private set
    private var groupMemory by mutableStateOf(
        ModeGroupMemory.decode(modePreferences.all["groupModes"] as? String),
    )
    var channels by mutableStateOf<Load<List<ChannelTab>>>(Load.Loading)
        private set
    var channelId by mutableStateOf<String?>(null)
        private set
    var page by mutableStateOf(Page.FEED)
        private set
    val feeds = mutableStateMapOf<String, FeedState>()
    var hero by mutableStateOf<MediaCard?>(null)
        private set
    private var heroJob: Job? = null
    /**
     * Key of the card to refocus when it is composed again ([FOCUS_FIRST]: the first card of the
     * page, for a page that is still loading). Cleared by the card that takes focus or by any key.
     */
    var restoreFocusKey by mutableStateOf<String?>(null)
    var detail by mutableStateOf<DetailUi?>(null)
        private set

    // --- cinema & projector display preferences ---
    private val displayPrefStore = app.getSharedPreferences("versa_display", Context.MODE_PRIVATE)
    var displayPrefs by mutableStateOf(
        TvDisplayPrefs(
            profile = CinemaDisplayProfile.fromName(displayPrefStore.getString("profile", null)),
            autoDayNight = displayPrefStore.getBoolean("autoDayNight", true),
            dayProfile = CinemaDisplayProfile.fromName(
                displayPrefStore.getString("dayProfile", CinemaDisplayProfile.PORCELAIN_LIGHT.name),
            ).takeIf { it.palette.isLight } ?: CinemaDisplayProfile.PORCELAIN_LIGHT,
            nightProfile = CinemaDisplayProfile.fromName(
                displayPrefStore.getString("nightProfile", CinemaDisplayProfile.CINEMA_GLOW.name),
            ).takeIf { !it.palette.isLight } ?: CinemaDisplayProfile.CINEMA_GLOW,
            isDaytimeNow = isDaytimeHour(),
            overscan = OverscanPreset.fromName(displayPrefStore.getString("overscan", null)),
            showClock = displayPrefStore.getBoolean("showClock", true),
            lowMemoryMode = displayPrefStore.getBoolean(
                "lowMemoryMode",
                Build.VERSION.SDK_INT <= Build.VERSION_CODES.LOLLIPOP_MR1,
            ),
            liquidGlass = true,
            customAccentHex = displayPrefStore.getString("customAccentHex", "").orEmpty(),
            bgImagePath = displayPrefStore.getString("bgImagePath", "").orEmpty(),
            bgGlassBlurDp = displayPrefStore.getFloat("bgGlassBlurDp", 16f).coerceIn(0f, 36f),
            bgGlassOpacity = displayPrefStore.getFloat("bgGlassOpacity", 0.60f).coerceIn(0f, 1f),
        ),
    )
        private set

    internal var settingsCategory by mutableStateOf(SettingsCategory.APPEARANCE)
    var settingsSubPage by mutableStateOf(SettingsSubPage.MAIN)
    var sourceSubPage by mutableStateOf(SourceSubPage.NONE)
    val sourceHealthMap = mutableStateMapOf<String, SourceHealth>()
    var sourceTesting by mutableStateOf(false)
        private set
    /** TVBox site keys verified unreachable or returning 0 items during background health check; hidden from 片库 & 搜索. */
    var deadTvboxSites by mutableStateOf<Set<String>>(emptySet())
        private set
    var rankedTvboxSites by mutableStateOf<List<String>>(emptyList())
        private set
    var remoteCandidateIps by mutableStateOf<List<String>>(emptyList())
        private set
    var customRemoteHost by mutableStateOf(displayPrefStore.getString("remoteCustomHost", "").orEmpty())
        private set

    /** Final QR URL shown to phones: honors user-selected LAN host, else prefers Android ConnectivityManager's real LAN IP over Go's fallback. */
    val effectiveRemoteWebUrl: String
        get() {
            val raw = remoteWebUrl
            if (raw.isBlank()) return ""
            if (customRemoteHost.isNotBlank()) return replaceUrlHost(raw, customRemoteHost)
            val rawHost = extractUrlHost(raw)
            val bestAndroidIp = remoteCandidateIps.firstOrNull { !isEmulatorNatIp(it) }
            return when {
                bestAndroidIp != null && (!phoneCanReach(raw) || isEmulatorNatIp(rawHost)) -> replaceUrlHost(raw, bestAndroidIp)
                else -> raw
            }
        }

    fun selectRemoteHost(host: String) {
        val clean = host.trim().removePrefix("http://").removePrefix("https://").substringBefore('/').substringBefore(':')
        customRemoteHost = clean
        displayPrefStore.edit().putString("remoteCustomHost", clean).apply()
        if (clean.isNotEmpty()) showToast("扫码助手地址已切换为 $clean")
    }

    fun clearCustomRemoteHost() {
        customRemoteHost = ""
        displayPrefStore.edit().remove("remoteCustomHost").apply()
        refreshRemoteUrl()
    }

    fun refreshDayNightClock() {
        val nowDay = isDaytimeHour()
        if (displayPrefs.isDaytimeNow != nowDay) {
            displayPrefs = displayPrefs.copy(isDaytimeNow = nowDay)
        }
    }

    fun updateDisplayPrefs(transform: (TvDisplayPrefs) -> TvDisplayPrefs) {
        val next = transform(displayPrefs)
        displayPrefs = next
        displayPrefStore.edit()
            .putString("profile", next.profile.name)
            .putBoolean("autoDayNight", next.autoDayNight)
            .putString("dayProfile", next.dayProfile.name)
            .putString("nightProfile", next.nightProfile.name)
            .putString("overscan", next.overscan.name)
            .putBoolean("showClock", next.showClock)
            .putBoolean("lowMemoryMode", next.lowMemoryMode)
            .putBoolean("liquidGlass", next.liquidGlass)
            .putString("customAccentHex", next.customAccentHex)
            .putString("bgImagePath", next.bgImagePath)
            .putFloat("bgGlassBlurDp", next.bgGlassBlurDp)
            .putFloat("bgGlassOpacity", next.bgGlassOpacity)
            .apply()
    }

    // --- screensaver & local wallpaper storage ---
    private val screensaverPrefStore = app.getSharedPreferences("versa_screensaver", Context.MODE_PRIVATE)
    val screensaverRepo = ScreensaverRepository(app)
    var screensaverPrefs by mutableStateOf(
        ScreensaverPrefs(
            mode = ScreensaverMode.fromName(screensaverPrefStore.getString("mode", null)),
            selectedImagePath = screensaverPrefStore.getString("selectedImagePath", "").orEmpty(),
            selectedVideoPath = screensaverPrefStore.getString("selectedVideoPath", "").orEmpty(),
            slideshowIntervalSec = screensaverPrefStore.getInt("slideshowIntervalSec", 15).coerceIn(1, 300),
            videoScale = ScreensaverVideoScale.fromName(screensaverPrefStore.getString("videoScale", null)),
            videoSoundEnabled = screensaverPrefStore.getBoolean("videoSoundEnabled", false),
            idleTimeoutMin = screensaverPrefStore.getInt("idleTimeoutMin", 30).coerceIn(0, 240),
            showTime = screensaverPrefStore.getBoolean("showTime", true),
            showDate = screensaverPrefStore.getBoolean("showDate", true),
            showLunar = screensaverPrefStore.getBoolean("showLunar", true),
            showFestival = screensaverPrefStore.getBoolean("showFestival", true),
            clockPosition = ScreensaverClockPosition.fromName(screensaverPrefStore.getString("clockPosition", null)),
            clockLayout = ScreensaverClockLayout.fromName(screensaverPrefStore.getString("clockLayout", null)),
        ),
    )
        private set
    var screensaverImages by mutableStateOf<List<ScreensaverItem>>(emptyList())
        private set
    var screensaverVideos by mutableStateOf<List<ScreensaverItem>>(emptyList())
        private set
    var screensaverActive by mutableStateOf(false)
        private set
    var screensaverDownloading by mutableStateOf(false)
        private set
    var screensaverDownloadProgress by mutableStateOf("")
        private set
    var lastInteractionMs by mutableLongStateOf(SystemClock.uptimeMillis())
        private set
    /** Optional active Back interceptor for nested UI editors (screensaver gallery, slider editing, IME). */
    var backIntercept: (() -> Boolean)? = null

    private val _mediaPickerRequests = MutableSharedFlow<MediaPickerRequest>(extraBufferCapacity = 4)
    val mediaPickerRequests: SharedFlow<MediaPickerRequest> = _mediaPickerRequests

    fun requestMediaPicker(kind: MediaPickerRequest) {
        _mediaPickerRequests.tryEmit(kind)
    }

    fun recordUserInteraction() {
        lastInteractionMs = SystemClock.uptimeMillis()
        com.versa.tv.ui.theme.FlowlightThrottle.notifyInteraction()
    }

    fun isMediaActivelyPlaying(): Boolean =
        remote is RemoteState.LongPlayer ||
            remote is RemoteState.ShortFeed ||
            remote is RemoteState.Reader ||
            playback.isPlaying ||
            screensaverDownloading ||
            screensaverPickerOpen ||
            update is UpdateUi.Downloading

    fun enterScreensaver() {
        screensaverPickerOpen = false
        screensaverActive = true
        com.versa.tv.ui.theme.FlowlightThrottle.suspended = true
    }

    fun exitScreensaver() {
        screensaverActive = false
        com.versa.tv.ui.theme.FlowlightThrottle.suspended = false
        recordUserInteraction()
    }

    fun updateScreensaverPrefs(transform: (ScreensaverPrefs) -> ScreensaverPrefs) {
        val next = transform(screensaverPrefs)
        screensaverPrefs = next
        screensaverPrefStore.edit()
            .putString("mode", next.mode.name)
            .putString("selectedImagePath", next.selectedImagePath)
            .putString("selectedVideoPath", next.selectedVideoPath)
            .putInt("slideshowIntervalSec", next.slideshowIntervalSec)
            .putString("videoScale", next.videoScale.name)
            .putBoolean("videoSoundEnabled", next.videoSoundEnabled)
            .putInt("idleTimeoutMin", next.idleTimeoutMin)
            .putBoolean("showTime", next.showTime)
            .putBoolean("showDate", next.showDate)
            .putBoolean("showLunar", next.showLunar)
            .putBoolean("showFestival", next.showFestival)
            .putString("clockPosition", next.clockPosition.name)
            .putString("clockLayout", next.clockLayout.name)
            .apply()
    }

    private var screensaverRefreshJob: Job? = null

    fun refreshScreensaverFiles() {
        screensaverRefreshJob?.cancel()
        screensaverRefreshJob = viewModelScope.launch {
            val (imgs, vids) = withContext(Dispatchers.IO) {
                screensaverRepo.listImages() to screensaverRepo.listVideos()
            }
            screensaverImages = imgs
            screensaverVideos = vids
            // Auto-pick first item if single mode selection was deleted or empty.
            val imgPaths = imgs.map { it.filePath }.toSet()
            val vidPaths = vids.map { it.filePath }.toSet()
            if (screensaverPrefs.selectedImagePath !in imgPaths) {
                updateScreensaverPrefs { it.copy(selectedImagePath = imgs.firstOrNull()?.filePath.orEmpty()) }
            }
            if (screensaverPrefs.selectedVideoPath !in vidPaths) {
                updateScreensaverPrefs { it.copy(selectedVideoPath = vids.firstOrNull()?.filePath.orEmpty()) }
            }
        }
    }

    var screensaverPickerOpen by mutableStateOf(false)
    var screensaverDownloadPercent by mutableFloatStateOf(0f)
        private set
    var screensaverDownloadTitle by mutableStateOf("")
        private set

    fun downloadSelectedScreensavers(selections: List<Pair<BuiltinScreensaverAsset, ScreensaverVideoQuality>>) {
        if (screensaverDownloading) return
        if (selections.isEmpty()) {
            showToast("请先勾选要下载的素材")
            return
        }
        screensaverDownloading = true
        screensaverDownloadPercent = 0f
        screensaverDownloadTitle = "准备下载…"
        screensaverDownloadProgress = "准备下载所选素材…"
        viewModelScope.launch {
            try {
                val (ok, total) = screensaverRepo.downloadSelected(selections) { done, tot, label, frac ->
                    viewModelScope.launch(Dispatchers.Main.immediate) {
                        screensaverDownloadPercent = frac
                        screensaverDownloadTitle = if (label.isNotEmpty()) "(${done + 1}/$tot) $label" else "下载完成"
                        screensaverDownloadProgress = if (label.isNotEmpty()) "下载中 (${done + 1}/$tot) · $label" else "下载完成"
                    }
                }
                refreshScreensaverFiles()
                showToast(
                    when {
                        total == 0 -> "所选素材均已下载"
                        ok == total -> "已下载 $ok 个屏保素材"
                        ok > 0 -> "已下载 $ok/$total 个素材（其余请检查网络后重试）"
                        else -> "下载失败，请检查网络连接后重试"
                    },
                )
            } finally {
                screensaverDownloading = false
                screensaverDownloadPercent = 0f
                screensaverDownloadTitle = ""
                screensaverDownloadProgress = ""
            }
        }
    }

    /** Uptime timestamp of the last long-press deletion; prevents accidental Back-button bounce when focus shifts on item removal. */
    var lastLongDeleteMs: Long = 0L

    fun deleteScreensaverItem(item: ScreensaverItem) {
        lastLongDeleteMs = SystemClock.uptimeMillis()
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { screensaverRepo.deleteItem(item.filePath) }
            if (deleted) {
                if (displayPrefs.bgImagePath == item.filePath) {
                    updateDisplayPrefs { it.copy(bgImagePath = "") }
                }
                refreshScreensaverFiles()
                showToast("已删除「${item.name}」")
            }
        }
    }

    fun handlePickedMediaUri(kind: MediaPickerRequest, uri: Uri) {
        viewModelScope.launch {
            when (kind) {
                MediaPickerRequest.BACKGROUND_IMAGE -> {
                    val saved = screensaverRepo.importUri(uri, screensaverRepo.bgDir, "bg", "jpg")
                    if (saved != null) {
                        updateDisplayPrefs { it.copy(bgImagePath = saved.absolutePath) }
                        showToast("已应用自定义背景壁纸")
                    } else {
                        showToast("导入背景图片失败", ToastLevel.ERROR)
                    }
                }
                MediaPickerRequest.SCREENSAVER_IMAGE -> {
                    val saved = screensaverRepo.importUri(uri, screensaverRepo.imageDir, "user", "jpg")
                    if (saved != null) {
                        refreshScreensaverFiles()
                        updateScreensaverPrefs { it.copy(selectedImagePath = saved.absolutePath) }
                        showToast("已上传屏保图片")
                    } else {
                        showToast("上传屏保图片失败", ToastLevel.ERROR)
                    }
                }
                MediaPickerRequest.SCREENSAVER_VIDEO -> {
                    val saved = screensaverRepo.importUri(uri, screensaverRepo.videoDir, "user", "mp4")
                    if (saved != null) {
                        refreshScreensaverFiles()
                        updateScreensaverPrefs { it.copy(selectedVideoPath = saved.absolutePath) }
                        showToast("已上传屏保视频")
                    } else {
                        showToast("上传屏保视频失败", ToastLevel.ERROR)
                    }
                }
            }
        }
    }

    // --- navigation back stack (terminal home = Discover / Recommend feed) ---
    private data class NavEntry(val page: Page, val mode: Mode, val channelId: String?)
    private val navHistory = ArrayDeque<NavEntry>()
    private var lastExitBackMs: Long = 0L

    private fun pushNavHistory() {
        val cur = NavEntry(page, mode, channelId)
        if (navHistory.lastOrNull() != cur) {
            navHistory.addLast(cur)
            while (navHistory.size > 20) navHistory.removeFirst()
        }
    }

    // --- playback ---
    var settings by mutableStateOf(TvSettings())
        private set
    val playback = PlaybackController(app, viewModelScope, { client }, { settings }, ::onPlaybackEnded)
    var playbackQueue by mutableStateOf<PlaybackQueue?>(null)
        private set
    var liveList by mutableStateOf<LiveList?>(null)
        private set
    private var resolveJob: Job? = null
    private var routePrefetchJob: Job? = null
    private var altSourceJob: Job? = null
    private var lastRequestedStartSec: Int = 0
    private val triedRouteIds = linkedSetOf<String>()
    private val triedAltSourceIds = linkedSetOf<String>()
    var activeAltSources by mutableStateOf<List<AltSourceOption>>(emptyList())
        private set
    var readyRouteIds by mutableStateOf<Set<String>>(emptySet())
        private set
    /** True while the LongPlayer stall/error one-click route-switch banner is visible on TVBox VOD. */
    var stallSwitchPromptActive by mutableStateOf(false)
    var playbackAlertVisible by mutableStateOf(false)
    var updatePromptDismissed by mutableStateOf(false)
    private var stallOkPressed = false
    var videoAspectMode by mutableStateOf(VideoAspectMode.AUTO)
        private set
    var sleepTimerMode by mutableStateOf(SleepTimerMode.OFF)
        private set
    var sleepRemainingMin by mutableIntStateOf(0)
        private set
    private var sleepTimerJob: Job? = null
    private var suppressingSourceToast = false
    private val prefetched = HashMap<String, PlaySession>()

    fun setVideoAspect(mode: VideoAspectMode) {
        videoAspectMode = mode
        showToast("画面比例：${mode.label}")
    }

    fun setSleepTimer(mode: SleepTimerMode) {
        sleepTimerJob?.cancel()
        sleepTimerMode = mode
        if (mode == SleepTimerMode.OFF) {
            sleepRemainingMin = 0
            showToast("已关闭睡眠定时")
            return
        }
        if (mode == SleepTimerMode.END_OF_EPISODE) {
            sleepRemainingMin = 0
            showToast("睡眠定时：播完本集后自动停止")
            return
        }
        sleepRemainingMin = mode.minutes
        showToast("睡眠定时：${mode.minutes} 分钟后自动暂停")
        sleepTimerJob = viewModelScope.launch {
            while (sleepRemainingMin > 0) {
                delay(60_000L)
                sleepRemainingMin = (sleepRemainingMin - 1).coerceAtLeast(0)
            }
            sleepTimerMode = SleepTimerMode.OFF
            playback.playWhenReady(false)
            showToast("睡眠定时已到，已自动暂停播放")
        }
    }
    var comments by mutableStateOf<Load<List<Comment>>?>(null)
        private set
    var shortDrawerTab by mutableStateOf(ShortDrawerTab.EPISODES)
        private set
    var relatedWorks by mutableStateOf<Load<List<MediaCard>>?>(null)
        private set
    private var relatedWorksForId: String? = null
    private var relatedWorksJob: Job? = null

    // --- other panes ---
    var search by mutableStateOf(SearchUi())
        private set
    var history by mutableStateOf<Load<List<MediaCard>>>(Load.Loading)
        private set
    var auth by mutableStateOf(AuthStatus())
        private set
    var login by mutableStateOf<LoginUi?>(null)
        private set
    private var loginJob: Job? = null
    internal var webLogin by mutableStateOf<WebLoginUi?>(null)
        private set
    var companion by mutableStateOf(CompanionStatus())
        private set
    var peers by mutableStateOf<Load<List<CompanionPeer>>?>(null)
        private set
    var pairing by mutableStateOf<PairUi?>(null)
        private set
    private val sourcePrefs = app.getSharedPreferences("versa_sources", Context.MODE_PRIVATE)
    var sources by mutableStateOf<Load<TvboxSources>>(Load.Loading)
        private set
    var presets by mutableStateOf<List<TvPreset>>(emptyList())
        private set
    var batchImport by mutableStateOf(BatchImportUi())
        private set
    var addingSource by mutableStateOf(false)
        private set
    var disk by mutableStateOf<DiskUi?>(null)
        private set
    var liveGroups by mutableStateOf<Load<List<LiveGroup>>>(Load.Loading)
        private set
    var toast by mutableStateOf<ToastUi?>(null)
        private set

    private var coreJob: Job? = null
    private var detailJob: Job? = null
    private var prefetchNextJob: Job? = null
    private var commentsJob: Job? = null
    private var diskJob: Job? = null

    init {
        viewModelScope.launch { ApkInstall.events.collect(::onInstallEvent) }
        refreshScreensaverFiles()
        val app = getApplication<Application>()
        // Starting again would only crash again: show why, and start on 重试.
        val dataDir = CoreRuntime.dataDir(app)
        val device = CoreRuntime.deviceLine(app)
        val crash = CoreRuntime.previousCrash(dataDir, device, nativeLines = null)
        if (crash == null) {
            startCore()
        } else {
            core = CoreUi.Crashed(crash)
            viewModelScope.launch {
                val native = NativeCrash.readCrashBuffer()
                if (core is CoreUi.Crashed) CoreRuntime.previousCrash(dataDir, device, native)?.let { core = CoreUi.Crashed(it) }
            }
        }
    }

    fun startCore() {
        if (coreJob?.isActive == true) return
        core = CoreUi.Starting
        coreJob = viewModelScope.launch {
            val app = getApplication<Application>()
            when (val r = CoreRuntime.start(app, NativeReverseBridge.currentProxy(app))) {
                is CoreStart.LibraryMissing -> core = CoreUi.Missing(r.reason)
                is CoreStart.Failed -> core = CoreUi.Failed(r.message)
                is CoreStart.Ready -> {
                    val c = CoreClient(r.endpoint)
                    client = c
                    imageLoader = CoverImages.loader(app, c)
                    remoteWebUrl = r.endpoint.remoteWebUrl
                    bridge = NativeReverseBridge(app, c, viewModelScope).also { it.start() }
                    core = CoreUi.Ready
                    launch { c.events(onConnected = { viewModelScope.launch { refreshCompanion() } }).collect(::onEvent) }
                    // Fetch settings & modes in parallel, then immediately open the initial feed
                    // (which hits the instant Go SWR disk snapshot + Coil disk cache in <50ms!).
                    val settingsJob = async { runCatching { c.settings() }.getOrDefault(TvSettings()) }
                    val modesJob = async { loadModes() }
                    settings = settingsJob.await()
                    modesJob.await()
                    val lastModeId = modePreferences.all["lastMode"] as? String
                    selectMode(startupMode(lastModeId, settings.defaultMode, modes, settings.hiddenModes.toSet()))
                    // Defer non-critical background housekeeping so first-screen posters render at full speed.
                    launch {
                        refreshHistory()
                        refreshCompanion()
                        refreshRemoteUrl()
                    }
                    launch {
                        delay(1500L)
                        checkUpdate(silent = true)
                    }
                    launch {
                        delay(4500L)
                        loadPresets()
                        autoImportDefaultSourcesIfNeeded()
                        val lastBenchMs = modePreferences.getLong("lastSourceBenchMs", 0L)
                        if (System.currentTimeMillis() - lastBenchMs > 6L * 3600_000L) {
                            autoBenchmarkAndSelectBestSource(silent = true)
                            modePreferences.edit().putLong("lastSourceBenchMs", System.currentTimeMillis()).apply()
                        }
                    }
                }
            }
        }
    }

    fun coverUrl(card: MediaCard): String {
        val c = client ?: return card.cover
        return if (card.cover.isBlank()) "" else c.imageUrl(card.cover, card.source)
    }

    fun sessionCoverUrl(session: PlaySession?): String {
        val raw = session?.cover?.takeIf { it.isNotBlank() }
            ?: playOrigin?.takeIf { session == null || (it.source == session.source && it.id == session.id) }?.cover.orEmpty()
                .ifBlank {
                    val detCard = detail?.load?.valueOrNull?.card ?: detail?.card
                    detCard?.takeIf { session == null || (it.source == session.source && it.id == session.id) }?.cover.orEmpty()
                }
        if (raw.isBlank()) return ""
        val src = session?.source ?: playOrigin?.source ?: mode
        return client?.imageUrl(raw, src) ?: raw
    }

    // ---------------------------------------------------------------- remote control

    var playerInputTick by mutableIntStateOf(0)
        private set
    private var lastLongUpDownKey: RemoteKey? = null
    private var lastLongUpDownMs: Long = 0L

    fun showPlayerChrome() {
        playerInputTick++
    }

    /** Feeds one key into the state machine; false hands it to Compose focus. */
    fun onKey(input: KeyInput): Boolean {
        if (restoreFocusKey == FOCUS_FIRST) restoreFocusKey = null
        // Handle Back uniformly across ALL Browse states (both BrowseContent AND BrowseRail)
        // so Back always steps cleanly up one level until reaching Discover / Recommend.
        if (input.key == RemoteKey.BACK && input.phase == KeyPhase.DOWN && remote is RemoteState.Browse) {
            if (navigateBack()) return true
        }
        val lp = remote as? RemoteState.LongPlayer
        // When the playback error or stall-switch dialog is visible, lock UP/DOWN,
        // let Compose handle LEFT/RIGHT/OK between the two dialog buttons, and make
        // BACK cleanly dismiss or close the player without re-triggering the dialog.
        if (lp != null && lp.phase == LongPhase.Playing && playbackAlertVisible) {
            return when (input.key) {
                RemoteKey.UP, RemoteKey.DOWN -> true
                RemoteKey.LEFT, RemoteKey.RIGHT, RemoteKey.OK -> false
                RemoteKey.BACK -> {
                    if (input.phase == KeyPhase.DOWN) {
                        playbackAlertVisible = false
                        stallSwitchPromptActive = false
                        if (playback.error != null) {
                            apply(RemoteMachine.onKey(remote, input))
                        }
                    }
                    true
                }
                else -> true
            }
        }
        if (input.key != RemoteKey.OK) stallOkPressed = false
        if (input.key != RemoteKey.UP && input.key != RemoteKey.DOWN) {
            lastLongUpDownKey = null
            lastLongUpDownMs = 0L
        }
        // Long VOD player: double-tap ↑/↓ switches previous/next episode; single-tap ↑/↓ reveals
        // Bilibili-style progress bar + bottom controls & source switcher pills.
        if (lp != null && !lp.live && (lp.phase == LongPhase.Playing || lp.phase == LongPhase.SourceBar) &&
            (input.key == RemoteKey.UP || input.key == RemoteKey.DOWN)
        ) {
            if (input.phase == KeyPhase.DOWN && input.repeat == 0) {
                showPlayerChrome()
                val now = SystemClock.uptimeMillis()
                if (lastLongUpDownKey == input.key && (now - lastLongUpDownMs) <= 450L) {
                    lastLongUpDownKey = null
                    lastLongUpDownMs = 0L
                    if (lp.phase == LongPhase.SourceBar) {
                        intent(UiIntent.CloseSourceBar)
                    }
                    run(Effect.VideoStep(if (input.key == RemoteKey.UP) -1 else +1))
                } else {
                    lastLongUpDownKey = input.key
                    lastLongUpDownMs = now
                    if (lp.phase == LongPhase.Playing) {
                        intent(UiIntent.OpenSourceBar)
                    }
                }
            }
            return true
        }
        if (remote is RemoteState.LongPlayer || remote is RemoteState.ShortFeed) showPlayerChrome()
        val prevRemote = remote
        val consumed = apply(RemoteMachine.onKey(remote, input))
        if (prevRemote == RemoteState.DetailSheet && remote != RemoteState.DetailSheet) {
            detailJob?.cancel()
            altSourceJob?.cancel()
        }
        return consumed
    }

    /**
     * Universal hierarchical Back navigation:
     * 0) Lets active local UI editors (screensaver gallery, slider edit mode, IME) consume Back first;
     * 1) Steps out of nested sub-views (Settings sub-pages, pairing pad, T9 picker, disk folder);
     * 2) Returns to the previous page in [navHistory] (or Discover feed);
     * 3) From any secondary channel (片库 / 网盘 / 直播 / 片源 / 关注), returns to the first channel (发现 / 推荐);
     * 4) Returns false only when already at the terminal home (发现 / 推荐).
     */
    fun navigateBack(): Boolean {
        if (backIntercept?.invoke() == true) return true
        when {
            page == Page.SETTINGS && settingsSubPage == SettingsSubPage.COMPANION && pairing != null -> {
                cancelPairing()
                return true
            }
            page == Page.SETTINGS && settingsSubPage != SettingsSubPage.MAIN -> {
                settingsSubPage = SettingsSubPage.MAIN
                run(Effect.FocusContent)
                return true
            }
            page == Page.SETTINGS && settingsCategory == SettingsCategory.SOURCES && sourceSubPage != SourceSubPage.NONE -> {
                sourceSubPage = SourceSubPage.NONE
                run(Effect.FocusContent)
                return true
            }
            page == Page.COMPANION && pairing != null -> {
                cancelPairing()
                return true
            }
            page == Page.SEARCH && search.picking != null -> {
                cancelPick()
                return true
            }
            page == Page.FEED && currentChannel()?.kind == ChannelKind.SOURCES && sourceSubPage != SourceSubPage.NONE -> {
                sourceSubPage = SourceSubPage.NONE
                return true
            }
            page == Page.FEED && currentChannel()?.kind == ChannelKind.DISK && disk != null -> {
                if (diskUp()) return true
            }
        }

        if (page != Page.FEED) {
            val prev = if (navHistory.isNotEmpty()) navHistory.removeLast() else null
            if (prev != null && prev.page != page) {
                page = prev.page
                if (prev.page == Page.FEED && prev.mode == mode && prev.channelId != null) {
                    channelId = prev.channelId
                }
            } else {
                page = Page.FEED
            }
            if (page != Page.SETTINGS) settingsSubPage = SettingsSubPage.MAIN
            intent(UiIntent.FocusedContent)
            run(Effect.FocusContent)
            return true
        }

        val firstChannel = channels.valueOrNull?.firstOrNull()
        if (firstChannel != null && channelId != null && channelId != firstChannel.id) {
            navHistory.clear()
            selectChannel(firstChannel, showFeed = true, recordHistory = false, allowRefresh = false)
            intent(UiIntent.FocusedContent)
            run(Effect.FocusContent)
            return true
        }

        return false
    }

    /** Number keys on remotes that have them: the pairing code, else the T9 keyboard. */
    fun onDigit(digit: String): Boolean = when {
        (page == Page.COMPANION || (page == Page.SETTINGS && settingsSubPage == SettingsSubPage.COMPANION)) && pairing != null -> {
            pairDigit(digit); true
        }
        page == Page.SEARCH && remote == RemoteState.BrowseContent -> { pressKey(digit); true }
        else -> false
    }

    fun intent(intent: UiIntent) {
        apply(RemoteMachine.onIntent(remote, intent))
    }

    private fun apply(t: Transition): Boolean {
        remote = t.state
        t.effects.forEach(::run)
        return t.consumed
    }

    private fun run(effect: Effect) {
        when (effect) {
            Effect.FocusRail -> _focus.tryEmit(effect)
            Effect.FocusContent -> {
                if (restoreFocusKey == null) restoreFocusKey = FOCUS_FIRST
                _focus.tryEmit(effect)
            }
            Effect.RequestExit -> {
                val now = SystemClock.uptimeMillis()
                if (now - lastBackAt < 2_500L) _exit.tryEmit(Unit) else showToast("再按一次返回退出 Versa TV")
                lastBackAt = now
            }
            Effect.ClosePlayer -> {
                resolveJob?.cancel()
                routePrefetchJob?.cancel()
                prefetchNextJob?.cancel()
                commentsJob?.cancel()
                sleepTimerJob?.cancel()
                sleepTimerMode = SleepTimerMode.OFF
                sleepRemainingMin = 0
                readyRouteIds = emptySet()
                playbackAlertVisible = false
                stallSwitchPromptActive = false
                stallOkPressed = false
                triedRouteIds.clear()
                triedAltSourceIds.clear()
                activeAltSources = emptyList()
                lastRequestedStartSec = 0
                relatedWorksJob?.cancel()
                playback.close()
                playbackQueue = null
                liveList = null
                comments = null
                relatedWorks = null
                relatedWorksForId = null
                shortDrawerTab = ShortDrawerTab.EPISODES
                playOrigin = null
                prefetched.clear()
                recordUserInteraction()
            }
            Effect.TogglePlayPause -> playback.togglePlayPause()
            is Effect.SetPlaying -> playback.playWhenReady(effect.playing)
            is Effect.SeekBy -> playback.seekBy(effect.seconds)
            is Effect.Boost -> playback.boost(effect.on)
            is Effect.FeedStep -> shortStep(effect.delta)
            is Effect.VideoStep -> videoStep(effect.delta)
            is Effect.ChannelStep -> liveStep(effect.delta)
            is Effect.PageStep -> turnPage(effect.delta)
            Effect.CloseReader -> closeReader()
        }
    }

    // ---------------------------------------------------------------- events

    private fun onEvent(event: CoreEvent) {
        when (event) {
            is CoreEvent.RemoteSearch -> {
                leaveOverlays()
                setSearchText(event.query.trim())
                showPage(Page.SEARCH)
                submitSearch(event.query)
                _focus.tryEmit(Effect.FocusContent)
            }
            is CoreEvent.RemoteOpen -> {
                leaveOverlays()
                openCard(MediaCard(source = event.source, id = event.id, isLive = event.source == Mode.LIVE, extra = buildJsonObject { if (event.url.isNotEmpty()) put("url", event.url) }))
            }
            is CoreEvent.SourceAdded -> {
                if (!suppressingSourceToast) {
                    showToast("已添加片源：${event.name.ifEmpty { event.kind }}")
                }
                onTvboxSourcesChanged()
            }
            is CoreEvent.ProxyUpdated -> showToast(if (event.proxyUrl.isEmpty()) "已关闭代理" else "代理已更新：${event.proxyUrl}")
            is CoreEvent.RemoteKeyPressed -> _injectKeys.tryEmit(event.key)
            is CoreEvent.Handoff -> {
                leaveOverlays()
                val label = if (event.card.source == Mode.LIVE) "正在播放直播：${event.card.title}" else "已从电脑接力：${event.card.title}"
                showToast(label)
                if (event.card.isLive || event.card.source == Mode.LIVE) {
                    val candidates = feeds.values.flatMap { it.load.valueOrNull?.items.orEmpty() }.filter { it.source == event.card.source }
                    liveList = liveListFor(event.card, candidates)
                }
                // `episode` here is the 0-based index (internal/companion Handoff); the card's is 1-based.
                val req = PlayRequest(event.card.source, event.card.id, episodeIndex = event.episode, extra = event.card.extra)
                activeAltSources = emptyList()
                triedAltSourceIds.clear()
                playOrigin = event.card
                play(req, live = event.card.isLive || event.card.source == Mode.LIVE, startAtSec = event.positionSec)
            }
            is CoreEvent.CompanionChanged -> companion = companion.copy(paired = event.paired, online = event.online, peerName = event.peerName)
            is CoreEvent.AuthUpdated -> {
                modes = modes.map { if (it.id == event.mode) it.copy(signedIn = event.signedIn, needsLogin = !event.signedIn && it.needsLogin) else it }
                if (event.signedIn) showToast("${event.mode.fallbackLabel} 已登录 ${event.account}")
                if (login?.mode == event.mode && event.signedIn) closeLogin()
                if (phoneRemoteLoginMode == event.mode && event.signedIn) closeModal()
                viewModelScope.launch { refreshAuth() }
                invalidateMode(event.mode)
            }
            is CoreEvent.Toast -> showToast(event.message, event.level)
            is CoreEvent.Unknown -> Unit
        }
    }

    /** Opens Settings directly at the requested category & sub-page (without showPage resetting subPage). */
    internal fun openSettings(category: SettingsCategory = settingsCategory, subPage: SettingsSubPage = SettingsSubPage.MAIN) {
        leaveOverlays()
        settingsCategory = category
        sourceSubPage = SourceSubPage.NONE
        showPage(Page.SETTINGS)
        settingsSubPage = subPage
        run(Effect.FocusContent)
    }

    /** MyTV has no subscription yet (`need_source`): jump directly into Settings -> 片源. */
    fun openSources() {
        openSettings(SettingsCategory.SOURCES, SettingsSubPage.MAIN)
        refreshSources()
    }

    /** Navigates out of Settings straight into TVBox's Disk or Live channel. */
    fun openTvboxChannel(kind: ChannelKind) {
        leaveOverlays()
        if (mode != Mode.TVBOX) {
            selectMode(Mode.TVBOX)
        }
        val targetId = when (kind) {
            ChannelKind.DISK -> "disk"
            ChannelKind.LIVE -> "live"
            else -> "discover"
        }
        val existing = channels.valueOrNull?.firstOrNull { it.kind == kind || it.id == targetId }
        if (existing != null) {
            selectChannel(existing, showFeed = true)
        } else {
            channelId = targetId
            page = Page.FEED
            if (kind == ChannelKind.LIVE) refreshLiveGroups() else refreshSources()
        }
        run(Effect.FocusContent)
    }

    private fun leaveOverlays() {
        // Close modals first so closing a modal over a player properly exposes & closes the player underneath.
        closeLogin()
        if (remote is RemoteState.Modal) closeModal()
        closeWebLogin()
        when (remote) {
            is RemoteState.LongPlayer, is RemoteState.ShortFeed -> intent(UiIntent.ClosePlayer)
            is RemoteState.Reader -> intent(UiIntent.CloseReader)
            else -> Unit
        }
        detailJob?.cancel()
        altSourceJob?.cancel()
        if (remote == RemoteState.DetailSheet || remote is RemoteState.ModePicker || remote is RemoteState.Browse) {
            remote = RemoteState.BrowseContent
        }
    }

    fun showToast(message: String, level: ToastLevel = ToastLevel.INFO) {
        val t = ToastUi(message, level, SystemClock.uptimeMillis())
        toast = t
        viewModelScope.launch {
            delay(3_000)
            if (toast?.id == t.id) toast = null
        }
    }

    private fun showError(e: Throwable) {
        val detail = (e as? CoreException)?.detail
        val hint = when (detail?.action) {
            ErrorAction.LOGIN -> "（到 设置 → 平台与账号 扫码登录）"
            ErrorAction.PROXY -> if (detail.code == "youtube_verification") "" else "（需要代理：手机扫码助手里填写）"
            ErrorAction.COMPANION -> "（需要桌面伴侣在线）"
            else -> if (detail?.code == NEED_SOURCE) "（MyTV → 片源，或用手机扫码助手粘贴订阅）" else ""
        }
        showToast((detail?.message ?: e.message ?: "出错了") + hint, ToastLevel.ERROR)
    }

    private fun errorOf(e: Throwable): ErrorDetail =
        (e as? CoreException)?.detail ?: ErrorDetail(code = "io", message = e.message ?: "网络错误", action = ErrorAction.RETRY)

    // ---------------------------------------------------------------- modes & feeds

    private suspend fun loadModes() {
        val c = client ?: return
        runCatching { c.modes() }.onSuccess { list -> if (list.isNotEmpty()) modes = list }
    }

    val hiddenModes: Set<Mode> get() = settings.hiddenModes.toSet()

    fun modeInfo(m: Mode = mode): ModeInfo = modes.firstOrNull { it.id == m } ?: ModeInfo(m)

    fun primaryMode(group: ModeGroup): Mode = groupMemory.primaryMode(group, mode, hiddenModes)

    fun chooseMode(m: Mode) {
        if (modes.none { it.id == m } || m in hiddenModes) return
        groupMemory = groupMemory.remember(m)
        modePreferences.edit()
            .putString("lastMode", m.id)
            .putString("groupModes", groupMemory.encode())
            .apply()
        selectMode(m)
    }

    /** Switches active mode without leaving the current pane (e.g. when hiding the active mode in Settings). */
    private fun switchActiveModeInBackground(m: Mode) {
        if (modes.none { it.id == m }) return
        groupMemory = groupMemory.remember(m)
        modePreferences.edit()
            .putString("lastMode", m.id)
            .putString("groupModes", groupMemory.encode())
            .apply()
        if (m != mode) {
            searchJob?.cancel()
            suggestJob?.cancel()
            search = search.copy(suggest = SuggestResponse(), submission = null)
            mode = m
            hero = null
            channelId = null
            loadChannels(m)
        }
    }

    fun selectMode(m: Mode) {
        groupMemory = groupMemory.remember(m)
        if (m != mode) {
            searchJob?.cancel()
            suggestJob?.cancel()
            search = search.copy(suggest = SuggestResponse(), submission = null)
            if (m == Mode.DOUYIN) douyinAutoPlayGen++
        }
        if (m != mode || channels !is Load.Ready) {
            mode = m
            hero = null
            channelId = null
            loadChannels(m)
        }
        page = Page.FEED
    }

    private fun loadChannels(m: Mode) {
        val c = client ?: return
        channelsJob?.cancel()
        channels = Load.Loading
        channelsJob = viewModelScope.launch {
            val result = runCatching { c.channels(m) }
            ensureActive()
            channels = result.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
            val list = channels.valueOrNull.orEmpty()
            if (channelId == null || list.none { it.id == channelId }) {
                val initial = if (m == Mode.DOUYIN) {
                    list.firstOrNull { it.id == "recommend" } ?: list.firstOrNull()
                } else {
                    list.firstOrNull()
                }
                initial?.let { selectChannel(it, showFeed = false) }
            }
        }
    }

    fun currentChannel(): ChannelTab? = channels.valueOrNull?.firstOrNull { it.id == channelId }

    /** Auto-play guard in ViewModel so entering Douyin 推荐 starts playback once without looping on Back. */
    private var douyinAutoPlayedGen by mutableStateOf(-1)
    var douyinAutoPlayGen by mutableStateOf(0)
        private set

    fun consumeDouyinAutoPlay(): Boolean {
        if (douyinAutoPlayedGen == douyinAutoPlayGen) return false
        douyinAutoPlayedGen = douyinAutoPlayGen
        return true
    }

    fun selectChannel(
        tab: ChannelTab,
        showFeed: Boolean = true,
        recordHistory: Boolean = true,
        allowRefresh: Boolean = true,
    ) {
        val alreadyHere = page == Page.FEED && channelId == tab.id
        if (!alreadyHere && mode == Mode.DOUYIN && tab.id == "recommend") {
            douyinAutoPlayGen++
        }
        if (!alreadyHere && recordHistory && showFeed) {
            pushNavHistory()
        }
        if (tab.kind != ChannelKind.SOURCES) sourceSubPage = SourceSubPage.NONE
        channelId = tab.id
        if (showFeed) page = Page.FEED
        hero = null
        if (alreadyHere && allowRefresh) {
            showToast("正在刷新「${tab.title}」…")
            when (tab.kind) {
                ChannelKind.SOURCES, ChannelKind.DISK -> refreshSources()
                ChannelKind.LIVE -> if (mode == Mode.TVBOX) refreshLiveGroups() else reloadFeed(forceRefresh = true)
                else -> reloadFeed(forceRefresh = true)
            }
            return
        }
        when (tab.kind) {
            ChannelKind.SOURCES -> refreshSources()
            ChannelKind.DISK -> refreshSources()
            ChannelKind.LIVE -> if (mode == Mode.TVBOX) refreshLiveGroups() else ensureFeed(mode, tab.id)
            else -> ensureFeed(mode, tab.id)
        }
    }

    fun showPage(p: Page) {
        if (p != page) pushNavHistory()
        page = p
        if (p != Page.SETTINGS) settingsSubPage = SettingsSubPage.MAIN
        when (p) {
            Page.HISTORY -> refreshHistory()
            Page.SETTINGS -> {
                settingsSubPage = SettingsSubPage.MAIN
                sourceSubPage = SourceSubPage.NONE
                viewModelScope.launch { refreshAuth() }
                viewModelScope.launch { refreshCompanion() }
                if (sources !is Load.Ready) refreshSources()
                if (update == UpdateUi.Idle) checkUpdate()
            }
            Page.COMPANION -> viewModelScope.launch { refreshCompanion() }
            Page.SEARCH -> if (search.suggest.hot.isEmpty()) loadSuggest()
            Page.FEED -> Unit
        }
    }

    fun feedKey(m: Mode, channel: String) = "${m.id}/$channel"

    private fun ensureFeed(m: Mode, channel: String) {
        val key = feedKey(m, channel)
        val st = feeds[key]
        if (st == null || st.load is Load.Failed || (m == Mode.HONGGUO && channel == "track")) {
            loadFeed(m, channel, st?.filter ?: emptyMap())
        }
    }

    fun reloadFeed(forceRefresh: Boolean = false) {
        val ch = channelId ?: return
        loadFeed(mode, ch, feeds[feedKey(mode, ch)]?.filter ?: emptyMap(), forceRefresh = forceRefresh)
    }

    fun setFilter(key: String, value: String) {
        val ch = channelId ?: return
        val prevState = feeds[feedKey(mode, ch)]
        val old = prevState?.filter ?: emptyMap()
        // Switching TVBox library site must drop stale category/sub-filter IDs from the previous site;
        // switching Douyin "我的" tab must drop stale "folder" filter from 收藏.
        val next = when (key) {
            "site" -> mapOf("site" to value)
            "tab" -> mapOf("tab" to value)
            "type" -> buildMap {
                old["site"]?.let { put("site", it) }
                put("type", value)
            }
            else -> old + (key to value)
        }
        val fallback = if (mode == Mode.TVBOX && key == "site" && prevState?.load is Load.Ready) prevState else null
        loadFeed(mode, ch, next, fallbackState = fallback)
    }

    private val feedJobs = mutableMapOf<String, Job>()

    private fun loadFeed(
        m: Mode,
        channel: String,
        filter: Map<String, String>,
        forceRefresh: Boolean = false,
        fallbackState: FeedState? = null,
    ) {
        val c = client ?: return
        val key = feedKey(m, channel)
        val pending = FeedState(Load.Loading, filter)
        if (!forceRefresh && feeds[key] == pending) return
        if (forceRefresh && m == Mode.TVBOX) deadTvboxSites = emptySet()
        feeds[key] = pending
        feedJobs.remove(key)?.cancel()
        val requestFilter = if (forceRefresh) filter + ("refresh" to "1") else filter
        feedJobs[key] = viewModelScope.launch {
            val r = runCatching { c.feed(m, channel, "", requestFilter) }
            if (feeds[key] === pending) {
                // Only blacklist a TVBox site when querying the site root (never when a sub-filter happens to be empty).
                val isSiteRootQuery = filter.keys == setOf("site")
                val failedSite = filter["site"]?.takeIf { m == Mode.TVBOX && isSiteRootQuery && it.isNotBlank() }
                val emptyPage = r.getOrNull()?.let { pg -> pg.items.isEmpty() && pg.shelves.all { it.items.isEmpty() } } == true
                if (failedSite != null && (r.isFailure || emptyPage)) {
                    deadTvboxSites = deadTvboxSites + failedSite
                    if (fallbackState != null) {
                        feeds[key] = fallbackState
                        showToast("该片源不可用，本次已隐藏并恢复原片源")
                        return@launch
                    }
                }
                feeds[key] = FeedState(r.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) }), filter)
            }
        }
    }

    /** Appends the next page for a grid or short feed, if its current request still owns the feed. */
    fun loadMore(m: Mode, channel: String) {
        val c = client ?: return
        val key = feedKey(m, channel)
        val st = feeds[key] ?: return
        val pageNow = st.load.valueOrNull ?: return
        if (!pageNow.hasMore || st.loadingMore) return
        val pending = st.copy(loadingMore = true)
        feeds[key] = pending
        viewModelScope.launch {
            val next = runCatching { c.feed(m, channel, pageNow.nextCursor, st.filter) }.getOrNull()
            if (feeds[key] !== pending) return@launch
            val merged = if (next == null) pageNow else pageNow.copy(items = pageNow.items + next.items, nextCursor = next.nextCursor, hasMore = next.hasMore)
            feeds[key] = st.copy(load = Load.Ready(merged))
            playbackQueue?.let { q -> if (q.feedKey == key && next != null) playbackQueue = q.append(next.items) }
        }
    }

    private fun invalidateMode(m: Mode) {
        feeds.keys.filter { it.startsWith("${m.id}/") }.forEach(feeds::remove)
        if (m == mode && page == Page.FEED) channelId?.let { ensureFeed(m, it) }
    }

    private fun invalidateAllModes() {
        feeds.clear()
        if (page == Page.FEED) channelId?.let { ensureFeed(mode, it) }
    }

    /** Resolves the active hero card: focused card if set, else the first recommendation of the current feed. */
    fun activeFeedHeroCard(): MediaCard? {
        hero?.let { return it }
        if (page != Page.FEED) return null
        val chId = channelId ?: return null
        val ready = feeds[feedKey(mode, chId)]?.load?.valueOrNull ?: return null
        return ready.hero
            ?: ready.shelves.firstOrNull { sh ->
                sh.items.isNotEmpty() &&
                    !sh.id.equals("history", ignoreCase = true) &&
                    !sh.id.equals("continue", ignoreCase = true) &&
                    !sh.title.contains("继续观看")
            }?.items?.firstOrNull()
            ?: ready.items.firstOrNull()
    }

    /** Card focus drives the hero header after a short settle so fast scrolling never flickers it. */
    fun onCardFocused(card: MediaCard, focusKey: String) {
        restoreFocusKey = null
        lastFocusKey = focusKey
        heroJob?.cancel()
        heroJob = viewModelScope.launch {
            delay(com.versa.tv.ui.theme.TvDims.HERO_DEBOUNCE_MS)
            hero = card
        }
    }

    private var lastFocusKey: String? = null

    // ---------------------------------------------------------------- opening things

    /** OK on a card. [list] is its row or grid, used for adjacent videos or live channels. */
    fun openCard(card: MediaCard, list: List<MediaCard> = listOf(card), feedKey: String? = null) {
        if (card.reservationOnly()) {
            showToast("这部短剧还未上线")
            return
        }
        restoreFocusKey = lastFocusKey
        when (openActionFor(card)) {
            OpenAction.DETAIL -> openDetail(card)
            OpenAction.LONG_PLAYER -> {
                val cards = list.filter { openActionFor(it) == OpenAction.LONG_PLAYER }.ifEmpty { listOf(card) }
                playbackQueue = PlaybackQueue(cards, cards.indexOf(card).coerceAtLeast(0), feedKey)
                activeAltSources = emptyList()
                triedAltSourceIds.clear()
                playOrigin = card
                play(requestFor(card), live = false)
            }
            OpenAction.LIVE_PLAYER -> {
                liveList = liveListFor(card, list)
                playOrigin = card
                play(requestFor(card), live = true)
            }
            OpenAction.SHORT_FEED -> {
                val cards = list.filterNot { it.reservationOnly() }.ifEmpty { listOf(card) }
                playbackQueue = PlaybackQueue(cards, cards.indexOf(card).coerceAtLeast(0), feedKey)
                intent(UiIntent.PlayShort)
                playQueuedCard()
            }
        }
    }

    private fun requestFor(card: MediaCard) = PlayRequest(card.source, card.id, episodeIndex = card.episodeIndex, extra = card.extra)

    internal var playOrigin by mutableStateOf<MediaCard?>(null)
        private set

    fun openDetail(card: MediaCard) {
        detailJob?.cancel()
        altSourceJob?.cancel()
        detail = DetailUi(card)
        intent(UiIntent.OpenDetail)
        fetchDetail(card)
    }

    private fun fetchDetail(card: MediaCard) {
        val c = client ?: return
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            val startedMs = SystemClock.elapsedRealtime()
            val r = runCatching { c.detail(card) }
            ensureActive()
            val elapsedMs = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
            val d = detail ?: return@launch
            if (d.card != card) return@launch
            detail = r.fold(
                { det ->
                    val primaryCard = det.card ?: card
                    val primaryEps = det.routes.maxOfOrNull { it.episodes.size } ?: 0
                    val (score, tag) = scoreAlternateSource(primaryCard.title, primaryCard, det, elapsedMs, primaryEps)
                    val primaryOpt = AltSourceOption(
                        card = primaryCard,
                        detail = det,
                        siteName = primaryCard.author.ifBlank { modeInfo(primaryCard.source).label },
                        score = score,
                        latencyMs = elapsedMs,
                        qualityTag = tag,
                        episodeCount = primaryEps,
                        routeCount = det.routes.size,
                    )
                    val supportsAlt = (primaryCard.source == Mode.TVBOX || primaryCard.source == Mode.RENREN) && !primaryCard.isLive
                    d.copy(
                        load = Load.Ready(det),
                        routeId = det.resumeRouteId.ifEmpty { det.routes.firstOrNull()?.id.orEmpty() },
                        group = 0,
                        altSources = if (supportsAlt) listOf(primaryOpt) else emptyList(),
                    )
                },
                { d.copy(load = Load.Failed(errorOf(it))) },
            )
            r.onSuccess { det ->
                val target = det.card ?: card
                if ((target.source == Mode.TVBOX || target.source == Mode.RENREN) && !target.isLive && !target.id.startsWith("remote:")) {
                    discoverAlternateSources(card, target, det)
                }
            }
        }
    }

    /**
     * Silently searches all configured TVBox sources for the same title when opening Detail,
     * evaluates each source on multiple dimensions (accuracy, latency, quality tags, episode completeness),
     * and streams ranked results progressively into [DetailUi.altSources] with highest quality first.
     */
    private fun discoverAlternateSources(anchorCard: MediaCard, primaryCard: MediaCard, primaryDetail: Detail) {
        val c = client ?: return
        val title = primaryCard.title.trim()
        val wantNorm = normalizeMediaTitle(title)
        if (wantNorm.isEmpty()) return
        altSourceJob?.cancel()
        detail = detail?.copy(searchingAltSources = true)
        val primaryEps = primaryDetail.routes.maxOfOrNull { it.episodes.size } ?: 0
        val deadSites = deadTvboxSites
        altSourceJob = viewModelScope.launch {
            var userSwitchedDetail = false
            try {
                val searchRes = withTimeoutOrNull(10_000L) {
                    runCatching { c.search(title, Mode.TVBOX) }.getOrNull()
                }
                ensureActive()
                val hits = searchRes?.sections
                    ?.flatMap { it.items }
                    ?.filter { hit ->
                        if (hit.isLive || hit.id.isBlank()) return@filter false
                        if (hit.source == primaryCard.source && hit.id == primaryCard.id) return@filter false
                        if (hit.authorId.isNotBlank() && hit.authorId in deadSites) return@filter false
                        // Strictly filter out unrelated movies so only genuine matching titles appear in alt sources.
                        val gotNorm = normalizeMediaTitle(hit.title)
                        gotNorm.isNotEmpty() && (gotNorm == wantNorm || gotNorm.startsWith(wantNorm) || wantNorm.startsWith(gotNorm) || gotNorm.contains(wantNorm))
                    }
                    ?.distinctBy { it.authorId.ifBlank { "${it.source.id}:${it.id}" } }
                    ?.take(8)
                    .orEmpty()
                if (hits.isEmpty()) return@launch
                val sem = Semaphore(4)
                hits.map { hit ->
                    async {
                        sem.withPermit {
                            val t0 = SystemClock.elapsedRealtime()
                            val det = withTimeoutOrNull(7_000L) {
                                runCatching { c.detail(hit) }.getOrNull()
                            } ?: return@withPermit
                            if (det.routes.isEmpty()) return@withPermit
                            val dt = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                            val epCount = det.routes.maxOfOrNull { it.episodes.size } ?: 0
                            val (score, tag) = scoreAlternateSource(title, hit, det, dt, primaryEps)
                            val resolvedCard = det.card ?: hit
                            val opt = AltSourceOption(
                                card = resolvedCard,
                                detail = det,
                                siteName = hit.author.ifBlank { resolvedCard.author }.ifBlank { "备用源" },
                                score = score,
                                latencyMs = dt,
                                qualityTag = tag,
                                episodeCount = epCount,
                                routeCount = det.routes.size,
                            )
                            val cur = detail ?: return@withPermit
                            if (cur.card != anchorCard) return@withPermit
                            val activeId = cur.load.valueOrNull?.card?.id
                            if (activeId != null && activeId != primaryCard.id) userSwitchedDetail = true
                            val merged = (cur.altSources.filterNot { it.card.source == opt.card.source && it.card.id == opt.card.id } + opt)
                                .sortedWith(compareByDescending<AltSourceOption> { it.score }.thenBy { it.latencyMs })
                            detail = cur.copy(altSources = merged)
                            if (remote is RemoteState.LongPlayer && playOrigin?.title == title) {
                                activeAltSources = merged
                            }
                        }
                    }
                }.awaitAll()
                // Automatically select the highest-scoring source by default while the user is still on DetailSheet.
                val cur = detail
                if (!userSwitchedDetail && remote == RemoteState.DetailSheet && cur != null && cur.card == anchorCard) {
                    val best = cur.altSources.firstOrNull()
                    val currentId = cur.load.valueOrNull?.card?.id ?: primaryCard.id
                    if (best != null && best.card.id != currentId) {
                        switchDetailToAltSource(best)
                    }
                }
            } finally {
                if (detail?.card == anchorCard) {
                    detail = detail?.copy(searchingAltSources = false)
                }
            }
        }
    }

    fun switchDetailToAltSource(alt: AltSourceOption) {
        val d = detail ?: return
        detail = d.copy(
            load = Load.Ready(alt.detail),
            routeId = alt.detail.resumeRouteId.ifEmpty { alt.detail.routes.firstOrNull()?.id.orEmpty() },
            group = 0,
        )
        showToast("已切换到「${alt.siteName}」（${alt.score}分 · ${alt.episodeCount}集）")
    }

    fun selectRoute(routeId: String) { detail = detail?.copy(routeId = routeId, group = 0) }
    fun selectEpisodeGroup(group: Int) { detail = detail?.copy(group = group) }

    fun playFromDetail(episodeIndex: Int, resume: Boolean) {
        val d = detail ?: return
        val det = d.load.valueOrNull ?: return
        val route = det.routes.firstOrNull { it.id == d.routeId } ?: det.routes.firstOrNull()
        val ep = route?.episodes?.firstOrNull { it.index == episodeIndex }
        val card = det.card ?: d.card
        if (card.source == Mode.FANQIE) return openReader(card, if (resume) "" else ep?.id.orEmpty())
        playOrigin = card
        activeAltSources = d.altSources
        triedRouteIds.clear()
        triedAltSourceIds.clear()
        triedAltSourceIds.add(card.id)
        val req = PlayRequest(card.source, card.id, routeId = route?.id.orEmpty(), episodeIndex = episodeIndex, episodeId = ep?.id.orEmpty(), extra = card.extra)
        play(req, live = card.isLive, startAtSec = if (resume) det.resumePositionSec else 0)
    }

    fun toggleDetailAction(action: InteractAction) {
        val d = detail ?: return
        val det = d.load.valueOrNull ?: return
        val card = det.card ?: d.card
        val target = when (action) {
            InteractAction.COLLECT -> !det.collected
            InteractAction.FOLLOW -> !det.followed
            else -> true
        }
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.interact(InteractRequest(card.source, card.id, action, target, card.authorId)) }
                .onSuccess { a ->
                    val cur = detail
                    val curDet = cur?.load?.valueOrNull
                    val curCard = curDet?.card ?: cur?.card
                    if (cur != null && curDet != null && curCard?.source == card.source && curCard.id == card.id) {
                        detail = cur.copy(load = Load.Ready(curDet.copy(collected = a.collected, followed = a.followed)))
                    }
                    if (card.source == Mode.FANQIE || card.source == Mode.XIMALAYA) invalidateMode(card.source)
                }
                .onFailure(::showError)
        }
    }

    /** Resolves [request] and opens it; the player layer shows right away with a spinner. */
    fun play(request: PlayRequest, live: Boolean, startAtSec: Int? = null) {
        if (remote !is RemoteState.LongPlayer) intent(UiIntent.PlayLong(live))
        resolve(request, startAtSec)
    }

    private fun resolve(request: PlayRequest, startAtSec: Int? = null) {
        val c = client ?: return
        resolveJob?.cancel()
        routePrefetchJob?.cancel()
        if (startAtSec != null) lastRequestedStartSec = startAtSec.coerceAtLeast(0)
        resolveJob = viewModelScope.launch {
            val cached = prefetched.remove(keyOf(request))
            val r = if (cached != null) Result.success(cached) else runCatching { c.play(request) }
            ensureActive()
            r.onSuccess { s ->
                if (remote is RemoteState.LongPlayer || remote is RemoteState.ShortFeed) {
                    playback.open(s, request, startAtSec, playOrigin)
                    if (s.source == Mode.TVBOX && !s.isLive && s.routes.size > 1) {
                        val activeId = s.routes.firstOrNull { it.active }?.id ?: request.routeId
                        if (activeId.isNotEmpty()) triedRouteIds.add(activeId)
                        prefetchAlternateRoutes(request, s)
                    } else {
                        readyRouteIds = emptySet()
                    }
                    if (remote is RemoteState.ShortFeed) {
                        comments = null
                        if (relatedWorksForId != s.id) {
                            relatedWorksJob?.cancel()
                            relatedWorks = null
                            relatedWorksForId = null
                            shortDrawerTab = if (s.episodes.size > 1) ShortDrawerTab.EPISODES else ShortDrawerTab.COMMENTS
                        }
                        if (s.source == Mode.HONGGUO && relatedWorksForId != s.id) {
                            loadRelatedWorks()
                        }
                        prefetchNext()
                    }
                }
            }.onFailure { e ->
                showError(e)
                playback.failResolve(errorOf(e).message)
                // Keep player open on error when alternate routes/sources are available so the user can 1-click switch.
                if (playback.session == null && !hasSwitchableSources()) intent(UiIntent.ClosePlayer)
            }
        }
    }

    /**
     * Silently pre-resolves alternate TVbox routes for the current episode so one-click
     * source switching on buffering/stall is near-instant while preserving episode & timestamp.
     */
    private fun prefetchAlternateRoutes(currentReq: PlayRequest, session: PlaySession) {
        val c = client ?: return
        val maxPrefetch = if (displayPrefs.lowMemoryMode) 3 else 6
        val alts = session.routes.filter { !it.active }.take(maxPrefetch)
        if (alts.isEmpty()) return
        routePrefetchJob?.cancel()
        readyRouteIds = emptySet()
        routePrefetchJob = viewModelScope.launch {
            delay(650)
            for (alt in alts) {
                ensureActive()
                val altReq = currentReq.copy(
                    routeId = alt.id,
                    episodeIndex = session.currentEpisodeIndex,
                    episodeId = "",
                )
                val k = keyOf(altReq)
                if (prefetched.containsKey(k)) {
                    readyRouteIds = readyRouteIds + alt.id
                    continue
                }
                val resolved = withTimeoutOrNull(10_000L) {
                    runCatching { c.play(altReq) }.getOrNull()
                }
                ensureActive()
                if (resolved != null && resolved.streamUrl.isNotBlank()) {
                    prefetched[k] = resolved
                    readyRouteIds = readyRouteIds + alt.id
                }
            }
        }
    }

    private fun keyOf(r: PlayRequest) = "${r.source.id}|${r.id}|${r.routeId}|${r.episodeIndex}|${r.quality}"

    fun switchQuality(id: String) {
        val r = playback.request ?: return
        val resumeSec = if (playback.session?.isLive == true) null else (playback.positionMs() / 1000).toInt()
        resolve(r.copy(quality = id), resumeSec)
    }

    fun switchRoute(id: String) {
        val r = playback.request ?: return
        val s = playback.session
        val curEp = s?.currentEpisodeIndex ?: r.episodeIndex
        val resumeSec = if (s?.isLive == true) {
            null
        } else {
            val livePos = (playback.positionMs() / 1000).toInt()
            if (livePos > 0) livePos else lastRequestedStartSec
        }
        val targetName = s?.routes?.firstOrNull { it.id == id }?.name.orEmpty()
        if (targetName.isNotEmpty() && resumeSec != null) {
            showToast("已切换线路「$targetName」（第 ${curEp + 1} 集 · ${formatTime(resumeSec.toLong())}）")
        }
        resolve(r.copy(routeId = id, episodeIndex = curEp, episodeId = ""), resumeSec)
    }

    fun retryCurrentPlayback() {
        val r = playback.request
        val s = playback.session
        val resumeSec = if (s?.isLive == true) null else currentResumeSec().takeIf { it > 0 }
        if (r != null) {
            resolve(r, resumeSec)
        } else {
            val origin = playOrigin ?: return
            resolve(PlayRequest(origin.source, origin.id), resumeSec)
        }
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val cur = playback.speed
        val idx = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
        val next = speeds[(idx + 1).mod(speeds.size)]
        playback.setPlaybackSpeed(next)
        showPlayerChrome()
    }

    fun stepEpisode(delta: Int) {
        run(Effect.VideoStep(delta))
    }

    /** True if the active long video has alternate same-site routes OR silently discovered cross-site sources. */
    fun hasSwitchableSources(): Boolean {
        val s = playback.session
        if (s != null && s.isLive) return false
        if ((s?.routes?.size ?: 0) > 1) return true
        val curId = playback.request?.id ?: playOrigin?.id.orEmpty()
        return activeAltSources.any { it.card.id != curId }
    }

    /** Current playback timestamp in seconds for seamless resume across source switches. */
    fun currentResumeSec(): Int {
        val livePos = (playback.positionMs() / 1000).toInt()
        return if (livePos > 0) livePos else lastRequestedStartSec
    }

    fun switchToAltSourceDuringPlayback(alt: AltSourceOption) {
        val curEp = playback.session?.currentEpisodeIndex ?: playback.request?.episodeIndex ?: 0
        val resumeSec = currentResumeSec()
        val route = alt.detail.routes.firstOrNull()
        val targetEp = route?.episodes?.firstOrNull { it.index == curEp }
            ?: route?.episodes?.getOrNull(curEp.coerceIn(0, (route.episodes.size - 1).coerceAtLeast(0)))
        val epIdx = targetEp?.index ?: 0
        playOrigin = alt.card
        triedRouteIds.clear()
        triedAltSourceIds.add(alt.card.id)
        showToast("正在切换至「${alt.siteName}」（第 ${epIdx + 1} 集 · ${formatTime(resumeSec.toLong())} 续播）")
        val req = PlayRequest(
            source = alt.card.source,
            id = alt.card.id,
            routeId = route?.id.orEmpty(),
            episodeIndex = epIdx,
            episodeId = targetEp?.id.orEmpty(),
            extra = alt.card.extra,
        )
        resolve(req, resumeSec)
    }

    /**
     * Picks the best alternate TVbox route (preferring silently pre-warmed untried same-site routes first,
     * then falling through to the highest-scored cross-site sources) while preserving episode & timestamp.
     */
    fun switchToNextAvailableRoute(): Boolean {
        val s = playback.session
        val curId = playback.request?.id ?: playOrigin?.id.orEmpty()
        if (s != null && s.routes.size > 1) {
            val activeId = s.routes.firstOrNull { it.active }?.id ?: playback.request?.routeId.orEmpty()
            if (activeId.isNotEmpty()) triedRouteIds.add(activeId)
            val untried = s.routes.filter { it.id != activeId && it.id !in triedRouteIds }
            val nextSameSite = untried.firstOrNull { it.id in readyRouteIds } ?: untried.firstOrNull()
            if (nextSameSite != null) {
                switchRoute(nextSameSite.id)
                return true
            }
        }
        val altCandidates = activeAltSources.filter { it.card.id != curId }
        val nextAlt = altCandidates.firstOrNull { it.card.id !in triedAltSourceIds }
        if (nextAlt != null) {
            switchToAltSourceDuringPlayback(nextAlt)
            return true
        }
        if (s != null && s.routes.size > 1) {
            val activeId = s.routes.firstOrNull { it.active }?.id ?: playback.request?.routeId.orEmpty()
            triedRouteIds.clear()
            if (activeId.isNotEmpty()) triedRouteIds.add(activeId)
            val next = s.routes.firstOrNull { it.id != activeId }
            if (next != null) {
                switchRoute(next.id)
                return true
            }
        }
        if (altCandidates.isNotEmpty()) {
            triedAltSourceIds.clear()
            if (curId.isNotEmpty()) triedAltSourceIds.add(curId)
            switchToAltSourceDuringPlayback(altCandidates.first())
            return true
        }
        return false
    }

    fun playEpisode(index: Int) {
        val s = playback.session ?: return
        val r = playback.request ?: return
        val ep = s.episodes.firstOrNull { it.index == index } ?: return
        routePrefetchJob?.cancel()
        readyRouteIds = emptySet()
        triedRouteIds.clear()
        playback.prepareSwitch()
        resolve(r.copy(episodeIndex = ep.index, episodeId = ep.id), 0)
    }

    private fun episodeStep(delta: Int) {
        val s = playback.session ?: return
        val pos = s.episodes.indexOfFirst { it.index == s.currentEpisodeIndex }
        val next = s.episodes.getOrNull(pos + delta)
        if (next == null) {
            showToast(if (delta > 0) "已经是最后一集" else "已经是第一集")
            return
        }
        playEpisode(next.index)
    }

    private fun onPlaybackEnded() {
        val s = playback.session ?: return
        if (sleepTimerMode == SleepTimerMode.END_OF_EPISODE) {
            sleepTimerMode = SleepTimerMode.OFF
            playback.playWhenReady(false)
            showToast("本集已播完，已按睡眠定时停止连播")
            return
        }
        when {
            remote is RemoteState.ShortFeed -> shortStep(+1)
            settings.autoplayNext && s.episodes.any { it.index > s.currentEpisodeIndex } -> episodeStep(+1)
            settings.autoplayNext && s.nextCard != null -> s.nextCard.let {
                playOrigin = it
                play(requestFor(it), live = it.isLive)
            }
        }
    }

    // --- vertical feed ---

    private fun playQueuedCard() {
        val q = playbackQueue ?: return
        playOrigin = q.current
        playback.prepareSwitch(q.current)
        resolve(queuedRequestFor(q.current))
    }

    /** A quality picked while playing a queue carries to the next card from the same source. */
    private fun queuedRequestFor(card: MediaCard): PlayRequest {
        val now = playback.request
        return requestFor(card).copy(quality = now?.quality?.takeIf { now.source == card.source }.orEmpty())
    }

    /** ↑/↓ in the vertical stage: a drama steps episodes, a feed steps videos. */
    private fun shortStep(delta: Int) {
        val s = playback.session
        if (s != null && s.episodes.size > 1) {
            episodeStep(delta)
            return
        }
        stepQueue(delta)
    }

    private fun videoStep(delta: Int) {
        val session = playback.session ?: return
        if (session.episodes.size > 1) episodeStep(delta) else stepQueue(delta)
    }

    private fun stepQueue(delta: Int) {
        val now = playbackQueue ?: return
        val q = now.step(delta)
        if (q != null) {
            playbackQueue = q
            playQueuedCard()
        }
        // Near the end, and at it too: a page that brought nothing playable (图文 are left out) or had not come
        // yet left ↓ only saying 没有更多了, with the list stuck at a card or two (#267).
        val at = q ?: now
        val key = at.feedKey
        if (key != null && (q != null || delta > 0) && at.index >= at.cards.size - 3) {
            val (m, ch) = key.split('/', limit = 2)
            Mode.fromId(m)?.let { loadMore(it, ch) }
        }
        if (q == null) {
            val more = delta > 0 && key != null && feeds[key]?.load?.valueOrNull?.hasMore == true
            showToast(if (delta < 0) "已经是第一个" else if (more) "正在加载更多…" else "没有更多了")
        }
    }

    /** Resolves the next video in the background so ↓ starts at once. */
    private fun prefetchNext() {
        val q = playbackQueue ?: return
        val next = q.cards.getOrNull(q.index + 1) ?: return
        val req = queuedRequestFor(next)
        val key = keyOf(req)
        if (prefetched.containsKey(key)) return
        val c = client ?: return
        prefetchNextJob?.cancel()
        prefetchNextJob = viewModelScope.launch {
            val res = runCatching { c.play(req) }.getOrNull() ?: return@launch
            ensureActive()
            if (remote is RemoteState.LongPlayer || remote is RemoteState.ShortFeed) {
                if (prefetched.size >= 16) prefetched.keys.firstOrNull()?.let(prefetched::remove)
                prefetched[key] = res
            }
        }
    }

    fun loadComments() {
        val s = playback.session ?: return
        val c = client ?: return
        val sid = s.sessionId
        commentsJob?.cancel()
        comments = Load.Loading
        commentsJob = viewModelScope.launch {
            val res = runCatching { c.comments(s.source, s.id) }.fold({ Load.Ready(it.items) }, { Load.Failed(errorOf(it)) })
            ensureActive()
            if (playback.session?.sessionId == sid) comments = res
        }
    }

    fun selectShortDrawerTab(tab: ShortDrawerTab) {
        shortDrawerTab = tab
        when (tab) {
            ShortDrawerTab.RELATED -> loadRelatedWorks()
            ShortDrawerTab.COMMENTS -> if (comments == null || comments is Load.Failed) loadComments()
            ShortDrawerTab.EPISODES -> Unit
        }
    }

    fun openShortDrawer(tab: ShortDrawerTab) {
        val st = remote as? RemoteState.ShortFeed ?: return
        selectShortDrawerTab(tab)
        if (st.phase == ShortPhase.SIDE_DRAWER) return
        if (st.phase != ShortPhase.FEED_PLAYING) intent(UiIntent.PickedFromList)
        onKey(KeyInput(RemoteKey.RIGHT, KeyPhase.UP))
    }

    fun openRelatedWorksDrawer() = openShortDrawer(ShortDrawerTab.RELATED)

    fun loadRelatedWorks(force: Boolean = false) {
        val s = playback.session ?: return
        if (!force && relatedWorksForId == s.id && (relatedWorks is Load.Ready || relatedWorks == Load.Loading)) return
        val cachedDetail = detail?.load?.valueOrNull
        val cachedCard = cachedDetail?.card ?: detail?.card
        if (!force && cachedDetail != null && cachedCard?.source == s.source && cachedCard.id == s.id) {
            relatedWorksForId = s.id
            relatedWorks = Load.Ready(cachedDetail.related)
            return
        }
        val c = client ?: return
        relatedWorksJob?.cancel()
        relatedWorksForId = s.id
        relatedWorks = Load.Loading
        relatedWorksJob = viewModelScope.launch {
            val res = runCatching { c.detail(MediaCard(source = s.source, id = s.id)) }
            ensureActive()
            if (relatedWorksForId != s.id) return@launch
            relatedWorks = res.fold({ Load.Ready(it.related) }, { Load.Failed(errorOf(it)) })
        }
    }

    /** Switches the active vertical drama player straight to a related version/season card (#399). */
    fun playRelatedCard(card: MediaCard) {
        if (card.reservationOnly()) {
            showToast("这部短剧还未上线")
            return
        }
        val existing = playbackQueue?.cards.orEmpty()
        val idx = existing.indexOfFirst { it.source == card.source && it.id == card.id }
        playbackQueue = if (idx >= 0) playbackQueue?.copy(index = idx) else PlaybackQueue(listOf(card), 0, null)
        playOrigin = card
        shortDrawerTab = ShortDrawerTab.EPISODES
        relatedWorksJob?.cancel()
        relatedWorks = null
        relatedWorksForId = null
        comments = null
        intent(UiIntent.PickedFromList)
        playback.prepareSwitch(card)
        resolve(queuedRequestFor(card))
    }

    fun interact(action: InteractAction) {
        val s = playback.session ?: return
        val c = client ?: return
        val current = s.actions
        val target = when (action) {
            InteractAction.LIKE -> !current.liked
            InteractAction.COLLECT -> !current.collected
            InteractAction.FOLLOW -> !current.followed
            else -> true
        }
        viewModelScope.launch {
            runCatching { c.interact(InteractRequest(s.source, s.id, action, target, authorIdOf(s))) }
                .onSuccess { a ->
                    if (playback.session?.sessionId == s.sessionId) playback.updateActions(a)
                    detail?.load?.valueOrNull?.let { det ->
                        val detCard = det.card ?: detail?.card
                        if (detCard?.source == s.source && detCard.id == s.id) {
                            detail = detail?.copy(load = Load.Ready(det.copy(collected = a.collected, followed = a.followed)))
                        }
                    }
                    if (s.source == Mode.LIVE && action == InteractAction.FOLLOW) {
                        invalidateMode(Mode.LIVE)
                        if (mode == Mode.LIVE) loadChannels(Mode.LIVE)
                    }
                    if (s.source == Mode.XIMALAYA && action == InteractAction.COLLECT) {
                        invalidateMode(Mode.XIMALAYA)
                    }
                    showToast(actionToast(s.source, action, a))
                }
                .onFailure(::showError)
        }
    }

    private fun authorIdOf(s: PlaySession): String =
        playbackQueue?.current?.takeIf { it.id == s.id }?.authorId ?: ""

    private fun actionToast(source: Mode, action: InteractAction, a: com.versa.tv.core.PlayActions) = when (action) {
        InteractAction.LIKE -> if (a.liked) "已点赞" else "已取消点赞"
        InteractAction.COLLECT -> if (source == Mode.XIMALAYA) {
            if (a.collected) "已订阅" else "已取消订阅"
        } else {
            if (a.collected) "已收藏" else "已取消收藏"
        }
        InteractAction.FOLLOW -> if (a.followed) "已关注" else "已取消关注"
        InteractAction.COIN -> "已投币"
        InteractAction.TRIPLE -> "三连成功"
    }

    // --- live ---

    fun playLiveChannel(index: Int) {
        val l = liveList ?: return
        val card = l.flat.getOrNull(index) ?: return
        liveList = l.copy(index = index)
        playOrigin = card
        resolve(requestFor(card))
    }

    /** ↑↓, CH± or a swipe on live (#352): the channel's name shows at once, before its stream resolves. */
    private fun liveStep(delta: Int) {
        val l = liveList ?: return
        val i = l.step(delta) ?: return showToast("没有别的直播可以切换")
        val card = l.flat[i]
        showToast("${i + 1}/${l.flat.size}  " + listOf(card.author, card.title).filter { it.isNotEmpty() }.joinToString(" · "))
        playLiveChannel(i)
    }

    /** MyTV live channels become cards so every live source shares one player path. */
    fun playTvboxLive(groups: List<LiveGroup>, groupIndex: Int, channelIndex: Int) {
        val asCards = groups.map { g ->
            g.name to g.channels.map { ch ->
                // The channel id is a full MyTV id (`live:` prefix); the core resolves its URLs.
                MediaCard(source = Mode.TVBOX, id = ch.id, title = ch.name, cover = ch.logo, isLive = true)
            }
        }
        val flatIndex = asCards.take(groupIndex).sumOf { it.second.size } + channelIndex
        liveList = LiveList(asCards, flatIndex)
        restoreFocusKey = lastFocusKey
        playOrigin = asCards[groupIndex].second[channelIndex]
        play(requestFor(asCards[groupIndex].second[channelIndex]), live = true)
    }

    // ---------------------------------------------------------------- search

    /** An on-screen key or a remote's number key: types it, or opens its T9 letter picker. */
    fun pressKey(key: String) = edit(search.press(key))
    fun pickLetter(char: String) = edit(search.pick(char))
    fun cancelPick() = edit(search.cancelPick())
    fun backspace() = edit(search.backspace())
    fun setSearchText(text: String) = edit(search.withText(text))
    fun clearInput() = setSearchText("")
    fun toggleKeyboard() = edit(search.toggleLayout())

    private fun edit(next: SearchUi) {
        val typed = next.text != search.text
        search = next
        if (typed) loadSuggest()
    }

    private var suggestJob: Job? = null
    private var searchJob: Job? = null

    private fun loadSuggest() {
        val c = client ?: return
        val q = search.text
        val targetMode = search.scopeMode ?: mode
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            delay(250)
            runCatching { c.suggest(q, targetMode) }.onSuccess {
                ensureActive()
                search = search.withSuggest(it)
            }
        }
    }

    fun openGlobalSearch() {
        search = search.copy(scopeMode = null)
        showPage(Page.SEARCH)
        intent(UiIntent.FocusedContent)
    }

    /** Jumps from a detail page straight into cross-source global search for the same title (FongMi style). */
    fun searchSameTitleAcrossSources(title: String) {
        val q = title.trim()
        if (q.isEmpty()) return
        leaveOverlays()
        search = search.copy(text = q, scopeMode = null, picking = null)
        showPage(Page.SEARCH)
        submitSearch(q, allSources = true)
        _focus.tryEmit(Effect.FocusContent)
    }

    fun selectSearchScope(targetMode: Mode?) {
        search = search.copy(scopeMode = targetMode)
        loadSuggest()
        val sub = search.submission
        if (sub != null && sub.query.isNotEmpty()) {
            runSearch(SearchSubmission(sub.query, targetMode))
        }
    }

    fun submitSearch(query: String, allSources: Boolean = search.scopeMode == null) {
        val q = query.trim()
        if (q.isEmpty()) return
        val targetMode = if (allSources) null else (search.scopeMode ?: mode)
        search = search.copy(scopeMode = targetMode)
        runSearch(SearchSubmission(q, targetMode))
    }

    fun retrySearch() {
        search.submission?.let { runSearch(it.copy(load = Load.Loading)) }
    }

    private fun runSearch(submission: SearchSubmission) {
        val c = client ?: return
        searchJob?.cancel()
        search = search.copy(submission = submission)
        searchJob = viewModelScope.launch {
            val result = runCatching { c.search(submission.query, submission.mode) }
            ensureActive()
            val load = result.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
            search = search.copy(submission = submission.copy(load = load))
            loadSuggest()
        }
    }

    fun deleteRecent(query: String) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.deleteRecent(query) }.onSuccess { loadSuggest() }.onFailure(::showError)
        }
    }

    // ---------------------------------------------------------------- history

    fun refreshHistory() {
        val c = client ?: return
        viewModelScope.launch { history = runCatching { c.history() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) }) }
    }

    fun deleteHistory(card: MediaCard) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.deleteHistory(card.source, card.id) }
                .onSuccess {
                    lastLongDeleteMs = SystemClock.uptimeMillis()
                    history = history.valueOrNull?.let { list -> Load.Ready(list.filterNot { it.source == card.source && it.id == card.id }) } ?: history
                    showToast("已删除「${card.title}」的观看记录")
                }
                .onFailure(::showError)
        }
    }

    // ---------------------------------------------------------------- app update (#304)

    var update by mutableStateOf<UpdateUi>(UpdateUi.Idle)
        private set
    private var updateJob: Job? = null
    private var silentUpdateInFlight = false

    fun checkUpdate(silent: Boolean = false) {
        val c = client ?: return
        if (update is UpdateUi.Checking || update is UpdateUi.Downloading || update is UpdateUi.Ready) return
        if (silent && silentUpdateInFlight) return
        if (!silent && silentUpdateInFlight) return
        if (silent) silentUpdateInFlight = true else update = UpdateUi.Checking
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            try {
                runCatching { c.checkUpdate(Build.SUPPORTED_ABIS.toList()) }
                    .onSuccess { res ->
                        ensureActive()
                        val next = checked(res)
                        update = next
                        if (silent && next is UpdateUi.Found) {
                            downloadUpdate(autoInstall = false)
                        }
                    }
                    .onFailure { e ->
                        if (e is CancellationException) throw e
                        if (!silent) {
                            update = UpdateUi.Failed("检查失败：" + errorOf(e).message)
                        }
                    }
            } finally {
                silentUpdateInFlight = false
            }
        }
    }

    /** Downloads the found release's APK, following the core's progress, then opens the installer when [autoInstall] is true. */
    fun downloadUpdate(autoInstall: Boolean = true) {
        val c = client ?: return
        val u = update.release ?: return
        if (update is UpdateUi.Downloading) return
        update = UpdateUi.Downloading(u, 0, 0)
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            var d = runCatching { c.startUpdateDownload(u.asset) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    update = if (autoInstall) UpdateUi.Failed("下载失败：" + errorOf(it).message, u) else UpdateUi.Found(u)
                    return@launch
                }
            while (true) {
                ensureActive()
                update = downloadStep(u, d)
                if (d.state != "downloading") break
                delay(500)
                d = runCatching { c.updateDownload() }
                    .getOrElse {
                        if (it is CancellationException) throw it
                        update = if (autoInstall) UpdateUi.Failed("下载失败：" + errorOf(it).message, u) else UpdateUi.Found(u)
                        return@launch
                    }
            }
            if (update is UpdateUi.Ready) {
                if (autoInstall) {
                    installUpdate()
                } else {
                    showToast("新版本 v${u.latest} 已后台下载就绪，前往「设置 → 版本与更新」一键安装")
                }
            }
        }
    }

    fun cancelUpdate() {
        val c = client ?: return
        val u = update.release ?: return
        updateJob?.cancel()
        update = UpdateUi.Found(u)
        viewModelScope.launch { runCatching { c.cancelUpdateDownload() } }
    }

    /** Opens the system installer on the checked APK, or asks for the permission Android 8 wants first. */
    fun installUpdate() {
        val r = update as? UpdateUi.Ready ?: return
        if (r.installing) return
        val app = getApplication<Application>()
        if (!ApkInstall.allowed(app)) {
            update = r.copy(needsPermission = true, installing = false)
            return
        }
        update = r.copy(needsPermission = false, installing = true)
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { ApkInstall.start(app, File(r.path)) }
            val cur = update as? UpdateUi.Ready ?: return@launch
            update = when (result) {
                ApkInstallResult.SessionCommitted -> cur
                ApkInstallResult.StartedFallback -> cur.copy(installing = false)
                is ApkInstallResult.Failed -> UpdateUi.Failed(result.message, cur.update)
            }
        }
    }

    private fun onInstallEvent(event: ApkInstallEvent) {
        val (next, notice) = applyInstallEvent(update, event)
        update = next
        if (notice != null) showToast(notice)
    }

    fun allowInstalls() {
        if (!ApkInstall.openPermissionSettings(getApplication())) showToast("请在系统设置 → 安全里允许 Versa TV 安装未知应用")
    }

    /** Back from the system page that grants the install permission: carry on installing. */
    fun onResumed() {
        recordUserInteraction()
        val r = update as? UpdateUi.Ready ?: return
        when {
            r.needsPermission && ApkInstall.allowed(getApplication()) -> installUpdate()
            r.installing && updateJob?.isActive != true -> update = r.copy(installing = false)
        }
    }

    // ---------------------------------------------------------------- settings & accounts

    fun updateSettings(transform: (TvSettings) -> TvSettings) = updateSettingsAndThen(null, transform)

    fun updateSettingsAndThen(onSaved: (() -> Unit)?, transform: (TvSettings) -> TvSettings) {
        val c = client ?: return
        val prev = settings
        val next = transform(prev)
        settings = next
        viewModelScope.launch {
            runCatching { c.saveSettings(next) }
                .onSuccess {
                    settings = it
                    onSaved?.invoke()
                }
                .onFailure {
                    if (settings == next) settings = prev
                    showError(it)
                }
        }
    }

    fun toggleModeVisibility(target: Mode) {
        val update = toggleModeVisibility(settings, mode, target)
        if (update.blockedLastVisible) {
            showToast("至少保留一个启用的平台", ToastLevel.WARN)
            return
        }
        updateSettings { update.settings }
        update.fallbackActiveMode?.let(::switchActiveModeInBackground)
    }

    private suspend fun refreshAuth() {
        val c = client ?: return
        runCatching { c.authStatus() }.onSuccess { auth = it }
    }

    fun isSignedIn(m: Mode = mode): Boolean = auth.modes[m.id]?.signedIn ?: modeInfo(m).signedIn

    fun accountName(m: Mode = mode): String = auth.modes[m.id]?.account.orEmpty()

    fun startLogin(m: Mode = mode, preferWeb: Boolean = false) {
        val c = client ?: return
        if (webLogin?.importing == true) return
        val site = if (preferWeb) WebLoginSite.forMode(m) else null
        if (site != null) {
            closeLogin()
            webLogin = WebLoginUi(site)
            return
        }
        if (!modeSupportsQrLogin(m)) {
            closeWebLogin()
            closeLogin()
            openPhoneRemote(m)
            return
        }

        closeWebLogin()
        closeLogin()
        login = LoginUi(m)
        intent(UiIntent.OpenModal(ModalKind.LOGIN))
        loginJob = viewModelScope.launch {
            val start = runCatching { c.qrStart(m) }.getOrElse {
                if (it is CancellationException) throw it
                login = login?.copy(start = Load.Failed(errorOf(it)))
                return@launch
            }
            var code = start
            login = login?.copy(start = Load.Ready(code))
            val deadline = SystemClock.uptimeMillis() + start.expiresInSec * 1000L
            var interval = start.pollIntervalSec.coerceAtLeast(2) * 1_000L
            while (SystemClock.uptimeMillis() < deadline) {
                delay(interval)
                if (SystemClock.uptimeMillis() >= deadline) break
                val poll = runCatching { c.qrPoll(m, start.sessionId) }.getOrElse {
                    if (it is CancellationException) throw it
                    null
                } ?: continue
                if (poll.slowDown) interval += 5_000
                if (poll.qrUrl.isNotEmpty()) code = code.copy(qrUrl = poll.qrUrl)
                login = login?.copy(start = Load.Ready(code), message = poll.message.ifEmpty { pollLabel(poll.status) }, retry = poll.dead)
                if (poll.done) {
                    showToast("${m.fallbackLabel} 登录成功 ${poll.account}")
                    refreshAuth()
                    loadModes()
                    invalidateMode(m)
                    closeLogin()
                    return@launch
                }
                if (poll.dead) return@launch
            }
            login = login?.copy(message = "二维码已过期", retry = true)
        }
    }

    private fun pollLabel(status: String) = when (status) {
        "scanned" -> "已扫码，请在手机上确认"
        "waiting" -> "等待扫码…"
        else -> status
    }

    fun closeLogin() {
        loginJob?.cancel()
        login = null
        if ((remote as? RemoteState.Modal)?.kind == ModalKind.LOGIN) intent(UiIntent.CloseModal)
    }

    internal fun closeWebLogin() {
        if (webLogin?.importing != true) webLogin = null
    }

    internal fun finishWebLogin(cookieHeader: String?) {
        val current = webLogin ?: return
        val c = client ?: return
        if (current.importing) return
        val cookies = current.site.cookiesForImport(cookieHeader)
        if (cookies == null) {
            webLogin = current.copy(error = "尚未检测到登录。请先在网页中完成登录和验证。")
            return
        }

        val m = current.site.mode
        webLogin = current.copy(importing = true, error = "")
        viewModelScope.launch {
            val result = runCatching { c.importAuth(m, cookies) }.getOrElse {
                if (it is CancellationException) throw it
                webLogin = current.copy(error = "无法导入登录状态，请确认已在网页中登录后重试。")
                return@launch
            }
            if (!result.signedIn) {
                webLogin = current.copy(error = "登录状态未生效，请在网页中重新登录。")
                return@launch
            }

            webLogin = null
            auth = auth.copy(modes = auth.modes + (m.id to result))
            modes = modes.map { if (it.id == m) it.copy(signedIn = true, needsLogin = false) else it }
            refreshAuth()
            loadModes()
            invalidateMode(m)
        }
    }

    var accountMode by mutableStateOf(Mode.YOUTUBE)
        private set

    fun openAccount(m: Mode) {
        accountMode = m
        intent(UiIntent.OpenModal(ModalKind.LOGOUT))
    }

    fun logout(m: Mode) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.logout(m) }.onSuccess {
                if ((remote as? RemoteState.Modal)?.kind == ModalKind.LOGOUT) closeModal()
                showToast("已退出 ${m.fallbackLabel}")
                refreshAuth()
                loadModes()
                invalidateMode(m)
            }.onFailure(::showError)
        }
    }

    var phoneRemoteLoginMode by mutableStateOf<Mode?>(null)
        private set

    fun openPhoneRemote(loginMode: Mode? = null) {
        phoneRemoteLoginMode = loginMode
        intent(UiIntent.OpenModal(ModalKind.PHONE_REMOTE))
        refreshRemoteUrl()
    }

    /** Refreshes the remote URL from Go core AND Android ConnectivityManager so LAN IP changes take effect immediately. */
    fun refreshRemoteUrl() {
        val c = client ?: return
        val appContext = getApplication<Application>().applicationContext
        viewModelScope.launch {
            val androidIps = withContext(Dispatchers.IO) { detectAndroidLanIps(appContext) }
            remoteCandidateIps = androidIps
            runCatching { c.health() }.onSuccess {
                if (it.remoteWebUrl.isNotEmpty()) remoteWebUrl = it.remoteWebUrl
            }
        }
    }
    fun closeModal() {
        phoneRemoteLoginMode = null
        intent(UiIntent.CloseModal)
    }

    // ---------------------------------------------------------------- companion

    private suspend fun refreshCompanion() {
        val c = client ?: return
        runCatching { c.companionStatus() }.onSuccess { companion = it }
    }

    /** mDNS needs a multicast lock on Android, held only while the core searches. */
    fun discoverCompanions() {
        val c = client ?: return
        peers = Load.Loading
        viewModelScope.launch {
            val appContext = getApplication<Application>().applicationContext
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = runCatching { wifi?.createMulticastLock("versa-companion")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
            try {
                peers = runCatching { c.discoverCompanions() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
            } finally {
                runCatching { lock?.release() }
            }
        }
    }

    fun beginPairing(peer: CompanionPeer) { pairing = PairUi(peer) }
    fun cancelPairing() { pairing = null }

    fun pairDigit(d: String) {
        val p = pairing ?: return
        if (p.busy) return
        val code = when (d) {
            "⌫" -> p.code.dropLast(1)
            else -> (p.code + d).take(6)
        }
        pairing = p.copy(code = code, error = "")
        if (code.length == 6) submitPairing()
    }

    private fun submitPairing() {
        val p = pairing ?: return
        val c = client ?: return
        pairing = p.copy(busy = true)
        viewModelScope.launch {
            runCatching { c.pair(PairRequest(p.peer.host, p.peer.port, p.code)) }
                .onSuccess { r ->
                    if (r.paired) {
                        pairing = null
                        showToast("已与「${r.peerName}」配对，正在同步…")
                        runCatching { c.companionSync() }
                        refreshCompanion()
                        refreshAuth()
                        loadModes()
                        invalidateAllModes()
                        refreshSources()
                    } else {
                        pairing = p.copy(code = "", busy = false, error = "配对码不对，请看电脑上的 6 位数字")
                    }
                }
                .onFailure { pairing = p.copy(code = "", busy = false, error = errorOf(it).message) }
        }
    }

    fun syncCompanion() {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.companionSync() }.onSuccess {
                showToast("已同步桌面配置、登录与观看记录")
                refreshCompanion()
                refreshAuth()
                loadModes()
                invalidateAllModes()
                refreshSources()
            }.onFailure(::showError)
        }
    }

    fun unpairCompanion() {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.unpair() }.onSuccess { showToast("已解除配对"); refreshCompanion() }.onFailure(::showError)
        }
    }

    // ---------------------------------------------------------------- MyFanqie reader

    var reader by mutableStateOf<ReaderUi?>(null)
        private set
    private val readerPrefs = app.getSharedPreferences("reader", Context.MODE_PRIVATE)
    var readerFontSp by mutableIntStateOf(readerPrefs.getInt("fontSp", READER_FONT_DEFAULT))
        private set
    private val _readerPages = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    /** Page turns for the reader's list to scroll; at a chapter's end it calls [turnChapter]. */
    val readerPages: SharedFlow<Int> = _readerPages
    /** The paragraph at the top of the reader now. */
    private var readerAt = 0
    private var readerSaveJob: Job? = null
    private var readerNext: ReadChapter? = null

    /** Opens [book] at [itemId], or where it was left when empty. */
    fun openReader(book: MediaCard, itemId: String = "") {
        intent(UiIntent.OpenReader)
        loadChapter(book, itemId, atEnd = false)
    }

    private fun loadChapter(book: MediaCard, itemId: String, atEnd: Boolean) {
        val c = client ?: return
        val gen = (reader?.gen ?: 0) + 1
        val ready = readerNext?.takeIf { itemId.isNotEmpty() && it.itemId == itemId }
        readerNext = null
        if (ready != null) return showChapter(book, ready, atEnd, gen)
        reader = ReaderUi(book, Load.Loading, gen = gen)
        viewModelScope.launch {
            val r = runCatching { c.readChapter(book.id, itemId) }
            if (reader?.gen != gen) return@launch
            r.fold({ showChapter(book, it, atEnd, gen) }, { reader = ReaderUi(book, Load.Failed(errorOf(it)), gen = gen) })
        }
    }

    private fun showChapter(book: MediaCard, ch: ReadChapter, atEnd: Boolean, gen: Int) {
        readerAt = if (atEnd) ch.paragraphs.lastIndex.coerceAtLeast(0) else ch.paragraph
        reader = ReaderUi(book, Load.Ready(ch), top = if (atEnd) READER_AT_END else ch.paragraph, gen = gen)
        saveReading()
        if (ch.nextId.isEmpty()) return
        val c = client ?: return
        viewModelScope.launch {
            val next = runCatching { c.readChapter(book.id, ch.nextId) }.getOrNull()
            if (reader?.gen == gen) readerNext = next
        }
    }

    /** A page turn from the remote or a tap; a chapter that failed to load loads again. */
    fun turnPage(delta: Int) {
        val r = reader ?: return
        when (r.chapter) {
            is Load.Ready -> _readerPages.tryEmit(delta)
            is Load.Failed -> loadChapter(r.book, "", atEnd = false)
            Load.Loading -> Unit
        }
    }

    /** Past either end of a chapter: the next one from its top, the previous from its last page. */
    fun turnChapter(delta: Int, atEnd: Boolean = delta < 0) {
        val r = reader ?: return
        val ch = r.chapter.valueOrNull ?: return
        val id = if (delta > 0) ch.nextId else ch.prevId
        if (id.isEmpty()) return showToast(if (delta > 0) "已经是最后一章了" else "已经是第一章了")
        loadChapter(r.book, id, atEnd)
    }

    /** 目录 in the reader's panel: the book's detail page, whose contents pick a chapter. */
    fun readerContents() {
        val book = reader?.book ?: return
        intent(UiIntent.CloseReader)
        openDetail(book)
    }

    /** The reader's list settled with [paragraph] on top; saved once it rests 1.5 s. */
    fun onReaderAt(paragraph: Int) {
        if (paragraph == readerAt) return
        readerAt = paragraph
        readerSaveJob?.cancel()
        readerSaveJob = viewModelScope.launch {
            delay(1_500)
            saveReading()
        }
    }

    private fun saveReading(): Job? {
        readerSaveJob?.cancel()
        val ch = reader?.chapter?.valueOrNull ?: return null
        val c = client ?: return null
        val p = ReadProgress(ch.bookId, ch.itemId, readerAt)
        return viewModelScope.launch { runCatching { c.saveReadProgress(p) } }
    }

    fun setReaderFont(delta: Int) {
        readerFontSp = (readerFontSp + delta).coerceIn(READER_FONT_MIN, READER_FONT_MAX)
        readerPrefs.edit().putInt("fontSp", readerFontSp).apply()
    }

    /** Leaving the reader: once the place is saved, the detail page and the shelves show it. */
    private fun closeReader() {
        val book = reader?.book
        val saved = saveReading()
        reader = null
        readerNext = null
        viewModelScope.launch {
            saved?.join()
            invalidateMode(Mode.FANQIE)
            refreshHistory()
            val d = detail
            if (book != null && d != null && d.card.id == book.id) fetchDetail(d.card)
        }
    }

    // ---------------------------------------------------------------- MyTV sources, presets, disks, live

    fun activeTvboxSubLabel(): String {
        val s = sources.valueOrNull ?: return ""
        val active = s.subscriptions.firstOrNull { it.id == s.activeSubId || it.active }
            ?: s.subscriptions.firstOrNull()
            ?: return ""
        return when {
            active.url.equals("builtin://all-sources", ignoreCase = true) -> "全源聚合 · ${s.subscriptions.size} 源"
            active.name.isNotBlank() -> active.name
            else -> "影视源"
        }
    }

    private suspend fun loadPresets() {
        val c = client ?: return
        runCatching { c.tvboxPresets() }.onSuccess { presets = it }
    }

    /**
     * On first launch when TVBox has zero subscriptions, automatically bootstrap
     * built-in CineFlow + 全源聚合 for instant out-of-the-box cinema playback,
     * then enrich with reachable remote built-in presets in the background.
     */
    /** Unified refresh whenever TVBox subscriptions, disks, lives, or content restrictions change. */
    fun onTvboxSourcesChanged(clearDeadSites: Boolean = true, reloadChannels: Boolean = true) {
        if (clearDeadSites) deadTvboxSites = emptySet()
        refreshSources()
        refreshLiveGroups()
        invalidateMode(Mode.TVBOX)
        invalidateMode(Mode.LIVE)
        if (reloadChannels && mode == Mode.TVBOX) loadChannels(Mode.TVBOX)
    }

    private suspend fun autoImportDefaultSourcesIfNeeded() {
        val c = client ?: return
        val cur = runCatching { c.tvboxSources() }.getOrNull() ?: return
        sources = Load.Ready(cur)
        if (cur.subscriptions.isNotEmpty() || sourcePrefs.getBoolean("auto_imported_v1", false)) return
        val list = presets.ifEmpty {
            runCatching { c.tvboxPresets() }.getOrDefault(emptyList()).also { presets = it }
        }
        if (list.isEmpty()) return

        val fastPresets = list.filter { it.url.startsWith("builtin://", ignoreCase = true) }
            .sortedBy { if (it.url.equals("builtin://all-sources", ignoreCase = true)) 1 else 0 }
        var fastAdded = 0
        suppressingSourceToast = true
        try {
            for (p in fastPresets) {
                runCatching { c.addSource(TvSourceInput(kind = "sub", name = p.name, url = p.url)) }
                    .onSuccess { fastAdded++ }
            }
        } finally {
            suppressingSourceToast = false
        }
        if (fastAdded > 0) {
            sourcePrefs.edit().putBoolean("auto_imported_v1", true).apply()
            showToast("已自动启用全源聚合")
            onTvboxSourcesChanged()
        }

        viewModelScope.launch {
            importAllPresetsInternal(silent = true)
        }
    }

    fun addPresetSource(preset: TvPreset) {
        val c = client ?: return
        if (addingSource || batchImport.running) return
        addingSource = true
        viewModelScope.launch {
            runCatching { c.addSource(TvSourceInput(kind = "sub", name = preset.name, url = preset.url)) }
                .onSuccess {
                    showToast("已导入「${preset.name}」")
                    refreshSources()
                    invalidateMode(Mode.TVBOX)
                    if (mode == Mode.TVBOX) loadChannels(Mode.TVBOX)
                }
                .onFailure(::showError)
            addingSource = false
        }
    }

    fun importAllPresets() {
        if (batchImport.running) return
        viewModelScope.launch { importAllPresetsInternal(silent = false) }
    }

    private suspend fun importAllPresetsInternal(silent: Boolean) {
        val c = client ?: return
        if (batchImport.running) return
        val allPresets = presets.ifEmpty {
            runCatching { c.tvboxPresets() }.getOrDefault(emptyList()).also { presets = it }
        }
        if (allPresets.isEmpty()) {
            if (!silent) showToast("暂无可导入的内置片源")
            return
        }
        val current = runCatching { c.tvboxSources() }.getOrNull()
        val installedUrls = current?.subscriptions.orEmpty().map { it.url.trim().lowercase() }.toSet()
        val pending = allPresets.filter { it.url.trim().lowercase() !in installedUrls }
            .sortedBy {
                when {
                    it.url.equals("builtin://cineflow", ignoreCase = true) -> 0
                    it.url.equals("builtin://all-sources", ignoreCase = true) -> 2
                    else -> 1
                }
            }
        if (pending.isEmpty()) {
            val allSub = current?.subscriptions?.firstOrNull { it.url.equals("builtin://all-sources", ignoreCase = true) }
            if (allSub != null && current.activeSubId != allSub.id) {
                runCatching { c.activateSource(allSub.id) }
                refreshSources()
                invalidateMode(Mode.TVBOX)
                if (mode == Mode.TVBOX) loadChannels(Mode.TVBOX)
            }
            if (!silent) showToast("全部内置片源均已就绪，已开启全源聚合")
            return
        }

        batchImport = BatchImportUi(
            running = true,
            done = 0,
            total = pending.size,
            succeeded = 0,
            currentName = pending.first().name,
        )
        var doneCount = 0
        var okCount = 0
        suppressingSourceToast = true
        try {
            val nonAggregate = pending.filterNot { it.url.equals("builtin://all-sources", ignoreCase = true) }
            val aggregate = pending.firstOrNull { it.url.equals("builtin://all-sources", ignoreCase = true) }
            val concurrency = if (displayPrefs.lowMemoryMode) 2 else 3

            nonAggregate.chunked(concurrency).forEach { chunk ->
                coroutineScope {
                    val jobs = chunk.map { preset ->
                        async {
                            val ok = withTimeoutOrNull(12_000L) {
                                runCatching {
                                    c.addSource(TvSourceInput(kind = "sub", name = preset.name, url = preset.url))
                                }.isSuccess
                            } == true
                            preset.name to ok
                        }
                    }
                    jobs.awaitAll().forEach { (name, ok) ->
                        doneCount++
                        if (ok) okCount++
                        batchImport = batchImport.copy(done = doneCount, succeeded = okCount, currentName = name)
                    }
                }
            }

            if (aggregate != null) {
                val ok = runCatching {
                    c.addSource(TvSourceInput(kind = "sub", name = aggregate.name, url = aggregate.url))
                }.isSuccess
                doneCount++
                if (ok) okCount++
                batchImport = batchImport.copy(done = doneCount, succeeded = okCount, currentName = aggregate.name)
            } else {
                val latest = runCatching { c.tvboxSources() }.getOrNull()
                val allSub = latest?.subscriptions?.firstOrNull { it.url.equals("builtin://all-sources", ignoreCase = true) }
                if (allSub != null) {
                    runCatching { c.activateSource(allSub.id) }
                }
            }
        } finally {
            suppressingSourceToast = false
            batchImport = BatchImportUi()
            onTvboxSourcesChanged()
        }
        if (!silent) {
            showToast(if (okCount > 0) "已导入 $okCount 套精选片源并开启全源聚合" else "未能导入新片源，请检查网络")
        }
    }

    fun refreshSources() {
        val c = client ?: return
        viewModelScope.launch {
            if (presets.isEmpty()) loadPresets()
            sources = runCatching { c.tvboxSources() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) })
        }
    }

    fun activateSource(id: String) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.activateSource(id) }.onSuccess {
                showToast("已切换片源")
                onTvboxSourcesChanged()
            }.onFailure(::showError)
        }
    }

    /**
     * Silently benchmarks all configured TVBox subscriptions in the background after app startup
     * (without blocking UI) and automatically activates the highest-quality reachable source.
     */
    fun autoBenchmarkAndSelectBestSource(silent: Boolean = true) {
        val c = client ?: return
        if (sourceTesting) return
        sourceTesting = true
        viewModelScope.launch {
            try {
                // Give initial Discover feed & posters priority before background benchmarking.
                if (silent) delay(5_000L)
                val list = runCatching { c.tvboxSources() }.getOrNull() ?: return@launch
                val subs = list.subscriptions
                if (subs.isEmpty()) return@launch
                val sem = Semaphore(2)
                val scored = withContext(Dispatchers.IO) {
                    subs.map { entry ->
                        async {
                            sem.withPermit {
                                entry to probeSubscription(entry)
                            }
                        }
                    }.awaitAll()
                }
                val reachableExternal = scored.count { (e, h) -> !e.url.startsWith("builtin://") && h.reachable }
                val finalScores = scored.map { (entry, h) ->
                    val adjusted = if (entry.url.equals("builtin://all-sources", ignoreCase = true)) {
                        // Aggregate source gets a top composite score when underlying sources are healthy.
                        val aggScore = if (reachableExternal > 0) (86 + minOf(reachableExternal * 2, 12)).coerceAtMost(98) else 72
                        h.copy(score = aggScore, reachable = true)
                    } else h
                    sourceHealthMap[entry.id] = adjusted
                    entry to adjusted
                }
                val best = finalScores
                    .filter { it.second.reachable }
                    .maxWithOrNull(compareBy<Pair<SourceEntry, SourceHealth>> { it.second.score }.thenByDescending { -it.second.latencyMs })
                    ?: return@launch
                val currentId = list.activeSubId.ifEmpty { subs.firstOrNull { it.active }?.id.orEmpty() }
                val currentHealth = finalScores.firstOrNull { it.first.id == currentId }?.second
                val shouldSwitch = currentId != best.first.id && (
                    currentHealth == null || !currentHealth.reachable || best.second.score > currentHealth.score + 5
                )
                if (shouldSwitch) {
                    runCatching { c.activateSource(best.first.id) }.onSuccess {
                        refreshSources()
                        invalidateMode(Mode.TVBOX)
                        if (!silent) showToast("已自动选用最优片源「${best.first.name}」（${best.second.score}分）")
                    }
                } else {
                    refreshSources()
                    if (!silent) showToast("测速完成 · 当前片源已是最优")
                }
                // Silently probe TVBox catalog sites so broken/empty sites are hidden from 片库 & 搜索
                probeTvboxCatalogSites(c)
            } finally {
                sourceTesting = false
            }
        }
    }

    private suspend fun probeTvboxCatalogSites(c: CoreClient) {
        val catalogPage = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(8_000L) { c.feed(Mode.TVBOX, "library") }
        }.getOrNull() ?: return
        val siteGroup = catalogPage.filters.firstOrNull { it.key == "site" } ?: return
        val opts = siteGroup.options.take(24)
        if (opts.size <= 1) return
        val sem = Semaphore(4)
        data class SiteProbe(val key: String, val ok: Boolean, val score: Int, val latencyMs: Long)
        val results = withContext(Dispatchers.IO) {
            opts.map { opt ->
                async {
                    sem.withPermit {
                        val t0 = SystemClock.elapsedRealtime()
                        val res = runCatching {
                            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                                c.feed(Mode.TVBOX, "library", filter = mapOf("site" to opt.value))
                            }
                        }.getOrNull()
                        val latency = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                        val items = res?.items.orEmpty()
                        val ok = res != null && (items.isNotEmpty() || res.shelves.any { it.items.isNotEmpty() })
                        val score = if (ok) {
                            val speedPts = (45 - (latency / 100L).toInt()).coerceIn(5, 45)
                            val countPts = items.size.coerceAtMost(24)
                            val coverPts = if (items.isNotEmpty()) {
                                (30 * items.count { it.cover.isNotBlank() }) / items.size
                            } else 10
                            speedPts + countPts + coverPts
                        } else 0
                        SiteProbe(opt.value, ok, score, latency)
                    }
                }
            }.awaitAll()
        }
        val dead = results.filterNot { it.ok }.map { it.key }.toSet()
        val ranked = results.filter { it.ok }
            .sortedWith(compareByDescending<SiteProbe> { it.score }.thenBy { it.latencyMs })
            .map { it.key }
        if (dead.size < opts.size) {
            deadTvboxSites = dead
        }
        if (ranked.isNotEmpty()) {
            rankedTvboxSites = ranked
            // If user is currently viewing 片库 on a site that just failed, seamlessly switch to the top healthy site.
            val libKey = feedKey(Mode.TVBOX, "library")
            val curSite = feeds[libKey]?.filter?.get("site")
            if (curSite != null && curSite in dead) {
                setFilter("site", ranked.first())
            }
        }
    }

    private fun probeSubscription(entry: SourceEntry): SourceHealth {
        val raw = entry.url.trim()
        if (raw.startsWith("builtin://", ignoreCase = true)) {
            val base = if (raw.equals("builtin://all-sources", ignoreCase = true)) 92 else 82
            return SourceHealth(score = base, latencyMs = 15L, reachable = true)
        }
        val t0 = SystemClock.elapsedRealtime()
        return runCatching {
            val conn = (java.net.URL(raw).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_500
                readTimeout = 3_500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12)")
            }
            try {
                val code = conn.responseCode
                val dt = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                val ok = code in 200..399
                if (!ok) return@runCatching SourceHealth(score = 0, latencyMs = dt, reachable = false)
                val speed = when {
                    dt < 400 -> 35
                    dt < 900 -> 28
                    dt < 1800 -> 20
                    dt < 3200 -> 12
                    else -> 5
                }
                val httpsBonus = if (raw.startsWith("https://", ignoreCase = true)) 10 else 4
                SourceHealth(score = (45 + speed + httpsBonus).coerceIn(1, 95), latencyMs = dt, reachable = true)
            } finally {
                conn.disconnect()
            }
        }.getOrElse {
            SourceHealth(score = 0, latencyMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L), reachable = false)
        }
    }

    fun deleteSource(id: String, kind: String) {
        val c = client ?: return
        viewModelScope.launch {
            runCatching { c.deleteSource(id, kind) }.onSuccess {
                showToast("已删除")
                sourceHealthMap.remove(id)
                if (disk?.sourceId == id) disk = null
                onTvboxSourcesChanged()
            }.onFailure(::showError)
        }
    }

    fun openDisk(sourceId: String, name: String) {
        disk = DiskUi(sourceId, name)
        listDisk()
    }

    fun retryDisk() {
        val d = disk ?: return
        disk = d.copy(entries = Load.Loading)
        listDisk()
    }

    fun diskEnter(entry: DiskEntry) {
        val d = disk ?: return
        if (entry.isDir) {
            disk = d.copy(path = d.path + entry.path, entries = Load.Loading)
            listDisk()
        } else if (entry.isVideo && entry.id.isNotEmpty()) {
            restoreFocusKey = lastFocusKey
            activeAltSources = emptyList()
            triedAltSourceIds.clear()
            playOrigin = MediaCard(source = Mode.TVBOX, id = entry.id, title = entry.name, cover = entry.cover)
            play(PlayRequest(Mode.TVBOX, entry.id), live = false)
        }
    }

    /** Back inside the disk browser goes up one folder; false at the root. */
    fun diskUp(): Boolean {
        val d = disk ?: return false
        if (d.path.size <= 1) {
            disk = null
            return true
        }
        disk = d.copy(path = d.path.dropLast(1), entries = Load.Loading)
        listDisk()
        return true
    }

    private fun listDisk() {
        val d = disk ?: return
        val c = client ?: return
        diskJob?.cancel()
        diskJob = viewModelScope.launch {
            val r = runCatching { c.diskList(d.sourceId, d.path.last()) }
            ensureActive()
            if (disk?.sourceId == d.sourceId && disk?.path == d.path) {
                disk = disk?.copy(entries = r.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) }))
            }
        }
    }

    fun refreshLiveGroups() {
        val c = client ?: return
        viewModelScope.launch { liveGroups = runCatching { c.liveGroups() }.fold({ Load.Ready(it) }, { Load.Failed(errorOf(it)) }) }
    }

    // ---------------------------------------------------------------- lifecycle

    fun onStart() = playback.resume()
    fun onStop() {
        if (screensaverActive) exitScreensaver()
        playback.suspend()
    }

    fun trimMemory(level: Int) {
        CoreRuntime.trimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) imageLoader?.memoryCache?.clear()
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) prefetched.clear()
    }

    override fun onCleared() {
        playback.close()
        bridge?.stop()
        CoreRuntime.stop()
    }
}

/** Modes with a direct QR / device-code login flow on TV; others use phone cookie import or companion sync. */
internal fun modeSupportsQrLogin(mode: Mode): Boolean =
    mode != Mode.TVBOX && mode != Mode.LIVE && mode != Mode.TIKTOK && mode != Mode.FANQIE
